package com.audioeq.audio

import android.content.Context
import android.content.SharedPreferences
import android.hardware.display.DisplayManager
import android.media.audiofx.DynamicsProcessing
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.Surface
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

object HyperOsSpeakerBalanceHook {

    private const val PREFS_NAME = "hyperos_speaker_balance_hook"
    private const val KEY_ENABLED = "speaker_balance_enabled"
    private const val KEY_MODE = "speaker_balance_mode"
    private const val KEY_SWAP_LR = "speaker_balance_swap_lr"
    private const val KEY_AUTO_ROTATE = "speaker_balance_auto_rotate"
    private const val KEY_DELTA_SCALE = "speaker_balance_delta_scale"

    enum class Mode(val id: String) {
        DOLBY_MINUS_MISOUND("dolby_minus_misound"),
        DOLBY_ONLY("dolby_only");

        companion object {
            fun fromId(raw: String?): Mode =
                entries.firstOrNull { it.id == raw } ?: DOLBY_MINUS_MISOUND
        }
    }

    data class Config(
        val enabled: Boolean = false,
        val mode: Mode = Mode.DOLBY_MINUS_MISOUND,
        val swapChannels: Boolean = false,
        val autoRotate: Boolean = true,
        val deltaScale: Float = 1.0f
    )

    data class DeviceCompatibilityInfo(
        val manufacturer: String,
        val model: String,
        val device: String,
        val isHyperOs: Boolean,
        val isPocoF7Onyx: Boolean
    )

    private data class AppliedSnapshot(
        val config: Config,
        val rotation: Int,
        val cutoffs: FloatArray,
        val leftBands: FloatArray,
        val rightBands: FloatArray,
        val leftInputGain: Float,
        val rightInputGain: Float
    ) {
        fun matches(
            otherConfig: Config,
            otherRotation: Int,
            otherCutoffs: FloatArray,
            otherLeft: FloatArray,
            otherRight: FloatArray,
            otherInL: Float,
            otherInR: Float
        ): Boolean {
            if (config != otherConfig || rotation != otherRotation) return false
            if (abs(leftInputGain - otherInL) >= 0.01f || abs(rightInputGain - otherInR) >= 0.01f) {
                return false
            }
            if (!cutoffs.contentEquals(otherCutoffs)) return false
            if (!leftBands.contentEquals(otherLeft) || !rightBands.contentEquals(otherRight)) return false
            return true
        }
    }

    // Net (L - R) dB: Dolby default_internal_speaker - MiSound FIR (ch0 - ch1)
    private val dolbyMinusMiSoundDeltaLR = listOf(
        47f to -0.44f,
        141f to -0.46f,
        234f to -1.45f,
        328f to -2.13f,
        469f to -3.20f,
        656f to -4.02f,
        844f to -3.72f,
        1031f to -2.81f,
        1313f to -2.48f,
        1688f to -2.08f,
        2250f to -6.47f,
        3000f to -4.77f,
        3750f to -0.96f,
        4688f to -8.24f,
        5813f to -8.81f,
        7125f to -0.87f,
        9000f to -1.27f,
        11250f to -5.12f,
        13875f to -0.62f,
        19688f to 0.00f
    )

    // Pure Dolby default_internal_speaker / speaker_landscape (L - R) dB
    private val dolbyOnlyDefaultDeltaLR = listOf(
        47f to -0.12f,
        328f to 1.12f,
        469f to 1.62f,
        2250f to -4.69f,
        3000f to -2.50f,
        3750f to 1.19f,
        4688f to -3.19f,
        5813f to -1.81f,
        7125f to -0.88f,
        9000f to -1.25f,
        11250f to -5.12f,
        13875f to -0.62f
    )

    private val spatializer90DeltaLR = listOf(
        47f to -0.12f,
        469f to 0.19f,
        3000f to -2.62f,
        4688f to -1.88f,
        5813f to -1.81f,
        7125f to -0.88f,
        9000f to -1.25f,
        11250f to -5.12f,
        13875f to -0.62f
    )

    private val spatializer270DeltaLR = listOf(
        234f to 0.69f,
        328f to -0.50f,
        656f to 1.69f,
        844f to 1.31f,
        1031f to 2.25f,
        1313f to 0.06f,
        3000f to 0.38f,
        3750f to 2.50f,
        4688f to -0.06f,
        5813f to -1.38f,
        9000f to 6.94f,
        11250f to -1.12f,
        13875f to -3.69f,
        19688f to -1.00f
    )

    private val lock = Any()
    @Volatile
    private var initialized = false
    private var appContext: Context? = null
    private var prefs: SharedPreferences? = null

    private var activeCallbackOwner: Any? = null
    private var onReapplyNeeded: (() -> Unit)? = null
    private var registeredDisplayManager: DisplayManager? = null
    private var displayListener: DisplayManager.DisplayListener? = null

    private val appliedSnapshots = ConcurrentHashMap<Int, AppliedSnapshot>()

    private val _config = MutableStateFlow(Config())
    val config: StateFlow<Config> = _config.asStateFlow()

    private val _activeRotation = MutableStateFlow(Surface.ROTATION_0)
    val activeRotation: StateFlow<Int> = _activeRotation.asStateFlow()

    private val _lastSpeakerRouteActive = MutableStateFlow(true)
    val lastSpeakerRouteActive: StateFlow<Boolean> = _lastSpeakerRouteActive.asStateFlow()

    fun ensureInitialized(context: Context) {
        synchronized(lock) {
            if (initialized && appContext != null) return
            val appCtx = context.applicationContext ?: context
            appContext = appCtx
            val sp = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs = sp
            _config.value = Config(
                enabled = sp.getBoolean(KEY_ENABLED, false),
                mode = Mode.fromId(sp.getString(KEY_MODE, Mode.DOLBY_MINUS_MISOUND.id)),
                swapChannels = sp.getBoolean(KEY_SWAP_LR, false),
                autoRotate = sp.getBoolean(KEY_AUTO_ROTATE, true),
                deltaScale = sp.getFloat(KEY_DELTA_SCALE, 1.0f).coerceIn(0.5f, 1.0f)
            )
            _activeRotation.value = readDefaultDisplayRotation(appCtx)
            initialized = true
        }
    }

    fun updateConfig(context: Context, transform: (Config) -> Config) {
        ensureInitialized(context)
        val callback: (() -> Unit)?
        synchronized(lock) {
            val raw = transform(_config.value)
            val sanitized = raw.copy(deltaScale = raw.deltaScale.coerceIn(0.5f, 1.0f))
            _config.value = sanitized
            prefs?.edit()
                ?.putBoolean(KEY_ENABLED, sanitized.enabled)
                ?.putString(KEY_MODE, sanitized.mode.id)
                ?.putBoolean(KEY_SWAP_LR, sanitized.swapChannels)
                ?.putBoolean(KEY_AUTO_ROTATE, sanitized.autoRotate)
                ?.putFloat(KEY_DELTA_SCALE, sanitized.deltaScale)
                ?.apply()
            callback = onReapplyNeeded
        }
        callback?.invoke()
    }

    fun attachEngineCallback(owner: Any, context: Context, reapplyCallback: () -> Unit) {
        ensureInitialized(context)
        val appCtx = context.applicationContext ?: context
        synchronized(lock) {
            activeCallbackOwner = owner
            onReapplyNeeded = reapplyCallback
            unregisterDisplayListenerLocked()
            val dm = appCtx.getSystemService(DisplayManager::class.java)
            if (dm != null) {
                _activeRotation.value = readDefaultDisplayRotation(appCtx)
                val listener = object : DisplayManager.DisplayListener {
                    override fun onDisplayAdded(displayId: Int) = Unit
                    override fun onDisplayRemoved(displayId: Int) = Unit
                    override fun onDisplayChanged(displayId: Int) {
                        if (displayId != Display.DEFAULT_DISPLAY) return
                        val nextRot = readDefaultDisplayRotation(appCtx)
                        if (nextRot != _activeRotation.value) {
                            _activeRotation.value = nextRot
                            val cfg = _config.value
                            if (cfg.enabled && cfg.autoRotate && cfg.mode == Mode.DOLBY_ONLY) {
                                onReapplyNeeded?.invoke()
                            }
                        }
                    }
                }
                val handler = Handler(Looper.getMainLooper())
                runCatching { dm.registerDisplayListener(listener, handler) }
                    .onSuccess {
                        registeredDisplayManager = dm
                        displayListener = listener
                    }
            }
        }
    }

    fun detachEngineCallback(owner: Any) {
        synchronized(lock) {
            if (activeCallbackOwner !== owner) return
            activeCallbackOwner = null
            onReapplyNeeded = null
            unregisterDisplayListenerLocked()
            appliedSnapshots.clear()
        }
    }

    private fun unregisterDisplayListenerLocked() {
        val dm = registeredDisplayManager
        val listener = displayListener
        if (dm != null && listener != null) {
            runCatching { dm.unregisterDisplayListener(listener) }
        }
        registeredDisplayManager = null
        displayListener = null
    }

    private fun readDefaultDisplayRotation(context: Context): Int {
        return runCatching {
            context.getSystemService(DisplayManager::class.java)
                ?.getDisplay(Display.DEFAULT_DISPLAY)
                ?.rotation
                ?: Surface.ROTATION_0
        }.getOrDefault(Surface.ROTATION_0)
    }

    fun updateSpeakerRouteState(isSpeakerRoute: Boolean) {
        if (_lastSpeakerRouteActive.value != isSpeakerRoute) {
            _lastSpeakerRouteActive.value = isSpeakerRoute
        }
    }

    fun isActiveFor(sessionEnabled: Boolean, isSpeakerRoute: Boolean): Boolean {
        return _config.value.enabled && sessionEnabled && isSpeakerRoute
    }

    fun clearSessionIfNeeded(sessionId: Int): Boolean {
        return appliedSnapshots.remove(sessionId) != null
    }

    fun onSessionDetached(sessionId: Int) {
        appliedSnapshots.remove(sessionId)
    }

    fun applyToSession(
        dp: DynamicsProcessing,
        sessionId: Int,
        bandCutoffs: FloatArray,
        baseLeftBands: FloatArray,
        baseRightBands: FloatArray,
        baseLeftInputGain: Float,
        baseRightInputGain: Float
    ) {
        val cfg = _config.value
        val rotation = _activeRotation.value
        val prev = appliedSnapshots[sessionId]
        if (prev != null && prev.matches(
                otherConfig = cfg,
                otherRotation = rotation,
                otherCutoffs = bandCutoffs,
                otherLeft = baseLeftBands,
                otherRight = baseRightBands,
                otherInL = baseLeftInputGain,
                otherInR = baseRightInputGain
            )
        ) {
            return
        }

        val (outL, outR) = computePerChannelPreEqGains(
            bandCutoffs = bandCutoffs,
            baseLeftBands = baseLeftBands,
            baseRightBands = baseRightBands,
            rotation = rotation,
            config = cfg
        )
        for (i in bandCutoffs.indices) {
            val fc = bandCutoffs[i]
            dp.setPreEqBandByChannelIndex(0, i, DynamicsProcessing.EqBand(true, fc, outL[i]))
            dp.setPreEqBandByChannelIndex(1, i, DynamicsProcessing.EqBand(true, fc, outR[i]))
        }

        val (safeLeftGain, safeRightGain) = computeSafeInputGains(
            baseLeftBands = baseLeftBands,
            baseRightBands = baseRightBands,
            baseLeftInputGain = baseLeftInputGain,
            baseRightInputGain = baseRightInputGain
        )
        dp.setInputGainbyChannel(0, safeLeftGain)
        dp.setInputGainbyChannel(1, safeRightGain)

        val antiDistortionLimiter = DynamicsProcessing.Limiter(
            true,
            true,
            0,
            2.0f,
            60.0f,
            10.0f,
            -1.0f,
            0.0f
        )
        dp.setLimiterAllChannelsTo(antiDistortionLimiter)

        appliedSnapshots[sessionId] = AppliedSnapshot(
            config = cfg,
            rotation = rotation,
            cutoffs = bandCutoffs.copyOf(),
            leftBands = baseLeftBands.copyOf(),
            rightBands = baseRightBands.copyOf(),
            leftInputGain = baseLeftInputGain,
            rightInputGain = baseRightInputGain
        )
    }

    internal fun computePerChannelPreEqGains(
        bandCutoffs: FloatArray,
        baseLeftBands: FloatArray,
        baseRightBands: FloatArray,
        rotation: Int,
        config: Config
    ): Pair<FloatArray, FloatArray> {
        val deltas = when {
            config.mode == Mode.DOLBY_MINUS_MISOUND -> dolbyMinusMiSoundDeltaLR
            config.autoRotate && rotation == Surface.ROTATION_90 -> spatializer90DeltaLR
            config.autoRotate && rotation == Surface.ROTATION_270 -> spatializer270DeltaLR
            else -> dolbyOnlyDefaultDeltaLR
        }

        val outL = FloatArray(bandCutoffs.size)
        val outR = FloatArray(bandCutoffs.size)
        val scale = config.deltaScale.coerceIn(0.5f, 1.0f)

        for (i in bandCutoffs.indices) {
            val fc = bandCutoffs[i]
            val baseL = baseLeftBands.getOrElse(i) { 0f }
            val baseR = baseRightBands.getOrElse(i) { baseL }
            val nearest = if (fc > 0f) deltas.minByOrNull { abs(it.first - fc) } else null
            val rawDelta = if (nearest != null && abs(nearest.first - fc) / fc <= 0.35f) {
                nearest.second * scale
            } else {
                0f
            }
            val deltaLR = if (config.swapChannels) -rawDelta else rawDelta

            outL[i] = if (deltaLR < 0f) {
                (baseL + deltaLR).coerceIn(-15f, 15f)
            } else {
                baseL.coerceIn(-15f, 15f)
            }
            outR[i] = if (deltaLR > 0f) {
                (baseR - deltaLR).coerceIn(-15f, 15f)
            } else {
                baseR.coerceIn(-15f, 15f)
            }
        }
        return outL to outR
    }

    /**
     * Ensures at least (-maxPositiveBoost - 1.5 dB) input headroom to prevent clipping against
     * MiSound's loudness boost without double-subtracting preamp cuts already applied by the engine.
     */
    internal fun computeSafeInputGains(
        baseLeftBands: FloatArray,
        baseRightBands: FloatArray,
        baseLeftInputGain: Float,
        baseRightInputGain: Float
    ): Pair<Float, Float> {
        var maxPositiveBoost = 0f
        for (i in baseLeftBands.indices) {
            val l = baseLeftBands[i].coerceAtLeast(0f)
            val r = baseRightBands.getOrElse(i) { 0f }.coerceAtLeast(0f)
            if (l > maxPositiveBoost) maxPositiveBoost = l
            if (r > maxPositiveBoost) maxPositiveBoost = r
        }
        val targetCeiling = -maxPositiveBoost - 1.5f
        val currentMaxInput = maxOf(baseLeftInputGain, baseRightInputGain)
        val extraCut = (targetCeiling - currentMaxInput).coerceAtMost(0f)
        val safeL = (baseLeftInputGain + extraCut).coerceIn(-12.0f, 6.0f)
        val safeR = (baseRightInputGain + extraCut).coerceIn(-12.0f, 6.0f)
        return safeL to safeR
    }

    fun getDeviceCompatibilityInfo(): DeviceCompatibilityInfo {
        val manufacturer = Build.MANUFACTURER.orEmpty()
        val model = Build.MODEL.orEmpty()
        val device = Build.DEVICE.orEmpty()
        val hyperOsProp = readSystemProperty("ro.mi.os.version.name")
        val miuiProp = readSystemProperty("ro.miui.ui.version.name")
        val isHyperOs = hyperOsProp.isNotBlank() ||
            miuiProp.isNotBlank() ||
            Build.DISPLAY.orEmpty().contains("OS", ignoreCase = false) &&
            (manufacturer.equals("Xiaomi", ignoreCase = true) ||
                manufacturer.equals("POCO", ignoreCase = true) ||
                manufacturer.equals("Redmi", ignoreCase = true))
        val isOnyx = device.equals("onyx", ignoreCase = true) ||
            device.equals("onyx_in", ignoreCase = true)
        return DeviceCompatibilityInfo(
            manufacturer = manufacturer,
            model = model,
            device = device,
            isHyperOs = isHyperOs,
            isPocoF7Onyx = isOnyx
        )
    }

    private fun readSystemProperty(key: String): String {
        return runCatching {
            val cls = Class.forName("android.os.SystemProperties")
            val get = cls.getMethod("get", String::class.java, String::class.java)
            get.invoke(null, key, "") as? String ?: ""
        }.getOrDefault("")
    }

    internal fun resetForTesting(context: Context? = null) {
        synchronized(lock) {
            unregisterDisplayListenerLocked()
            activeCallbackOwner = null
            onReapplyNeeded = null
            appliedSnapshots.clear()
            prefs?.edit()?.clear()?.commit()
            _config.value = Config()
            _activeRotation.value = Surface.ROTATION_0
            _lastSpeakerRouteActive.value = true
            initialized = false
            prefs = null
            appContext = null
            if (context != null) {
                ensureInitialized(context)
            }
        }
    }
}
