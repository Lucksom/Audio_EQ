package com.audioeq.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.audioeq.R
import com.audioeq.audio.AudioEngineController
import com.audioeq.audio.AudioProfile
import com.audioeq.audio.AutoEq
import com.audioeq.audio.AutoEqEntry
import com.audioeq.audio.AutoEqKind
import com.audioeq.audio.AutoEqMapper
import com.audioeq.audio.AutoEqParser
import com.audioeq.audio.AutoEqRepo
import com.audioeq.audio.AutoEqRepository
import com.audioeq.audio.DeviceDiagnostics
import com.audioeq.audio.Dsp
import com.audioeq.audio.DspReferenceMonitor
import com.audioeq.audio.EnhancerConfig
import com.audioeq.audio.EnhancerDsp
import com.audioeq.audio.EqualizerNotificationHelper
import com.audioeq.audio.IndexEntry
import com.audioeq.audio.MusicAppTracker
import com.audioeq.data.EqRepository
import com.audioeq.data.GitHubUpdateChecker
import com.audioeq.data.GitHubUpdateState
import com.audioeq.model.EngineMode
import com.audioeq.model.EqBand
import com.audioeq.model.EqConstants
import com.audioeq.model.EqPreset
import com.audioeq.model.HeadphoneProfile
import com.audioeq.model.LegacyGlobalMixMode
import com.audioeq.model.OperatingMode
import com.audioeq.model.OutputRoute
import com.audioeq.model.PersonalHearingCurve
import com.audioeq.model.RouteMemoryProfile
import com.audioeq.shizuku.ShizukuManager
import com.audioeq.shizuku.ShizukuState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class EqUiState(
    /** false only for the placeholder before stored settings are combined; never sent to the engine */
    val isLoaded: Boolean = false,
    val engineMode: EngineMode = EngineMode.LEGACY,
    val operatingMode: OperatingMode = OperatingMode.LEGACY_TIER2_DP,
    val masterEnabled: Boolean = true,
    val activeRoute: OutputRoute = OutputRoute.SPEAKER,
    val activeDeviceKey: String = "speaker:builtin",
    val connectedProductName: String? = null,
    val currentPresetId: String = "flat",
    val activePresetName: String = "Flat",
    val presets: List<EqPreset> = emptyList(),
    val bands: List<EqBand> = emptyList(),
    val rightBands: List<EqBand> = emptyList(),
    val isEqEnabled: Boolean = true,
    val isAbCompare: Boolean = false,
    val editingRightChannel: Boolean = false,
    val intensity: Float = 1.0f,
    val ceilingDb: Float = 0.0f,
    val effectiveGainsDb: List<Float> = emptyList(),
    val splitLREnabled: Boolean = false,
    val balanceDb: Float = 0f,
    val preampDb: Float = 0f,
    val autoGainEnabled: Boolean = false,
    val limiterEnabled: Boolean = true,
    val limiterCeilingDb: Float = -0.3f,
    val highPassHz: Float = 0f,
    val iso226Enabled: Boolean = false,
    val midSideWidth: Float = 1.0f,
    val vocalPresenceBoost: Float = 0.0f,
    val headphoneProfileId: String = "none",
    val headphoneStrength: Float = 0.8f,
    val headphoneFullRange: Boolean = false,
    val headphoneTrimmedDb: Float = 0f,
    val tiltBassDb: Float = 0f,
    val tiltTrebleDb: Float = 0f,
    val headphoneProfiles: List<HeadphoneProfile> = emptyList(),
    val autoEqIndex: List<AutoEqEntry> = emptyList(),
    val suggestedAutoEqEntry: AutoEqEntry? = null,
    val autoEqClipped: Boolean = false,
    val autoEqUseTenBandSliders: Boolean = false,
    val autoEqCatalog: List<IndexEntry> = emptyList(),
    val autoEqLoading: Boolean = false,
    val autoEqRateLimited: Boolean = false,
    val autoEqOffline: Boolean = false,
    val speakerCalEnabled: Boolean = false,
    val speakerCalStrength: Float = 0.7f,
    val speakerMeas31Db: List<Float> = emptyList(),
    val speakerCorrection31Db: List<Float> = emptyList(),
    val isCalibratingSpeaker: Boolean = false,
    val calibrationProgress: Float = 0f,
    val calibrationStatusText: String = "",
    val hearingCurve: PersonalHearingCurve = PersonalHearingCurve(),
    val enhancerConfig: EnhancerConfig = EnhancerConfig(),
    val liveSpectrum31: List<Float> = emptyList(),
    val gainReduction6: List<Float> = emptyList(),
    val diagnostics: DeviceDiagnostics = DeviceDiagnostics(),
    val shizukuState: ShizukuState = ShizukuState.NOT_RUNNING,
    val shizukuPrivilege: String = "",
    val compatibility10Band: Boolean = false,
    val transientMode: Boolean = false,
    val usbBitPerfectEnabled: Boolean = false,
    val musicOnlyTrackingEnabled: Boolean = true,
    val selectedMusicPackages: Set<String> = emptySet(),
    val legacyGlobalMixMode: LegacyGlobalMixMode = LegacyGlobalMixMode.AUTO,
    val themeMode: String = "light",
    val seedHex: String = "#9A3412",
    val isSeedFromWallpaper: Boolean = false,
    val useKnobs: Boolean = false,
    val stftFrameDurationMs: Float = 40.0f,
    val appLanguage: String = "system",
    val showSavePresetDialog: Boolean = false,
    val showRootWarningDialog: Boolean = false,
    val showSystemEqWarningDialog: Boolean = false,
    val showCalibrationSheet: Boolean = false,
    val showSettingsSheet: Boolean = false,
    val statusBannerMessage: String? = null,
    val githubRepo: String = "",
    val githubUpdateState: GitHubUpdateState = GitHubUpdateState.Idle
)

class EqViewModel(application: Application) : AndroidViewModel(application) {

    companion object {
        internal const val PREFS_ONBOARDING = "audio_eq_onboarding"
        internal const val KEY_SYSTEM_EQ_WARNING_ACK = "system_eq_warning_ack"
    }

    private val onboardingPrefs = application.getSharedPreferences(
        PREFS_ONBOARDING,
        android.content.Context.MODE_PRIVATE
    )
    private val repository = EqRepository(application)
    val shizukuManager = ShizukuManager(application)
    val autoEqRepository = AutoEqRepository(application)
    private val autoEqRepo = AutoEqRepo(application)
    val dspMonitor = DspReferenceMonitor(viewModelScope)

    private val _autoEqIndex = MutableStateFlow<List<AutoEqEntry>>(emptyList())
    private val _suggestedAutoEqEntry = MutableStateFlow<AutoEqEntry?>(null)
    private val _autoEqClipped = MutableStateFlow(false)
    private val _autoEqUseTenBandSliders = MutableStateFlow(false)
    @Volatile
    private var pendingDesiredMode: EngineMode? = null

    val engineController = AudioEngineController.obtain(
        context = application,
        shizukuManager = shizukuManager,
        scope = viewModelScope,
        onRouteChanged = { route, devKey, prodName ->
            repository.switchOutputRoute(route, devKey)
            val currentEnh = repository.enhancerConfig.value
            if (currentEnh.profile != AudioProfile.OFF) {
                val adapted = EnhancerDsp.applyProfileForRoute(currentEnh, currentEnh.profile, route)
                repository.updateEnhancerConfig { adapted }
                val spec = EnhancerDsp.resolveEndpointSpec(currentEnh.profile, route, adapted.deepBassEnabled)
                repository.updateCurrentRouteProfile { it.copy(limiterCeilingDb = spec.peakCeilingDb) }
            }
            if (route == OutputRoute.SPEAKER) {
                _suggestedAutoEqEntry.value = null
            } else if (!prodName.isNullOrBlank()) {
                val savedHpId = repository.currentRouteProfile.value.headphoneProfileId
                if (savedHpId == "none") {
                    val matched = autoEqRepository.matchDevice(_autoEqIndex.value, prodName)
                    _suggestedAutoEqEntry.value = matched
                } else {
                    _suggestedAutoEqEntry.value = null
                }
            }
        }
    )

    private val _autoEqCatalog = MutableStateFlow<List<IndexEntry>>(emptyList())
    private val _autoEqLoading = MutableStateFlow(false)
    private val _autoEqRateLimited = MutableStateFlow(false)
    private val _autoEqOffline = MutableStateFlow(false)

    private val _speakerMeas31 = MutableStateFlow<List<Float>>(emptyList())
    private val _speakerCorr31 = MutableStateFlow<List<Float>>(emptyList())
    private val _isCalibratingSpeaker = MutableStateFlow(false)
    private val _calibrationProgress = MutableStateFlow(0f)
    private val _calibrationStatus = MutableStateFlow("")

    private val _showSavePresetDialog = MutableStateFlow(false)
    private val _showRootWarningDialog = MutableStateFlow(false)
    private val _showSystemEqWarningDialog = MutableStateFlow(
        !onboardingPrefs.getBoolean(KEY_SYSTEM_EQ_WARNING_ACK, false)
    )
    private val _showCalibrationSheet = MutableStateFlow(false)
    private val _showSettingsSheet = MutableStateFlow(false)

    private val _statusBanner = MutableStateFlow<String?>(
        com.audioeq.ui.l10n.L10n.localizedContext(
            application,
            repository.appLanguage.value
        ).getString(R.string.banner_disable_system_eq_tip)
    )
    private val _githubUpdateState = MutableStateFlow<GitHubUpdateState>(GitHubUpdateState.Idle)
    private val _isEqEnabled = MutableStateFlow(true)
    private val _isAbCompare = MutableStateFlow(false)
    private val _editingRightChannel = MutableStateFlow(false)

    private val flow1A = combine(
        repository.engineMode,
        repository.masterEnabled,
        repository.activeRoute,
        repository.activeDeviceKey
    ) { mode, enabled, route, devKey ->
        Intermediate1A(mode, enabled, route, devKey)
    }

    private val flow1B = combine(
        repository.presets,
        repository.currentRouteProfile,
        repository.hearingCurve,
        repository.enhancerConfig,
        repository.customHeadphoneProfiles
    ) { presets, profile, hearing, enhancer, customHp ->
        Intermediate1B(presets, profile, hearing, enhancer, customHp)
    }

    private val flow1C = combine(
        _isEqEnabled,
        _isAbCompare,
        _editingRightChannel,
        repository.deviceIntensity
    ) { eq, ab, er, int ->
        Intermediate1C(eq, ab, er, int)
    }

    private val flowP1 = combine(flow1A, flow1B, flow1C) { a, b, c ->
        val bands = EqConstants.TEN_BAND_FREQUENCIES_HZ.indices.map { i ->
            EqBand(
                index = i,
                frequencyHz = EqConstants.TEN_BAND_FREQUENCIES_HZ[i],
                label = EqConstants.TEN_BAND_LABELS[i],
                gainDb = b.profile.bandGainsDb.getOrElse(i) { 0f }
            )
        }
        val rightBands = EqConstants.TEN_BAND_FREQUENCIES_HZ.indices.map { i ->
            EqBand(
                index = i,
                frequencyHz = EqConstants.TEN_BAND_FREQUENCIES_HZ[i],
                label = EqConstants.TEN_BAND_LABELS[i],
                gainDb = b.profile.rightBandGainsDb.getOrElse(i) { 0f }
            )
        }
        PartialUiState1(
            engineMode = a.engineMode,
            masterEnabled = a.masterEnabled,
            activeRoute = a.activeRoute,
            activeDeviceKey = a.activeDeviceKey,
            presets = b.presets,
            profile = b.profile,
            bands = bands,
            rightBands = rightBands,
            hearingCurve = b.hearingCurve,
            enhancerConfig = b.enhancerConfig,
            isEqEnabled = c.isEqEnabled,
            isAbCompare = c.isAbCompare,
            editingRightChannel = c.editingRightChannel,
            intensity = c.intensity,
            customHeadphoneProfiles = b.customHeadphoneProfiles
        )
    }

    private val flowP2 = combine(
        engineController.diagnostics,
        engineController.liveSpectrum31,
        engineController.gainReduction6,
        shizukuManager.state,
        shizukuManager.privilegeSummary
    ) { diag, spec, gr, sState, sPriv ->
        PartialUiState2(
            diagnostics = diag,
            liveSpectrum31 = spec,
            gainReduction6 = gr,
            shizukuState = sState,
            shizukuPrivilege = sPriv
        )
    }

    private val flow3A = combine(
        repository.selectedMusicPackages,
        repository.compatibility10Band,
        repository.transientMode,
        repository.usbBitPerfectEnabled,
        repository.legacyGlobalMixMode
    ) { pkgs, compat10, trans, usb, legacyMix ->
        Intermediate3A(pkgs, compat10, trans, usb, legacyMix)
    }

    private val flow3B = combine(
        repository.themeMode,
        repository.seedHex,
        repository.wallpaperExtractActive,
        repository.musicOnlyTracking,
        repository.useKnobs
    ) { theme, seed, wall, musicOnly, knobs ->
        Intermediate3B(theme, seed, wall, musicOnly, knobs)
    }

    private val flowP3 = combine(
        flow3A,
        flow3B,
        repository.stftFrameDurationMs,
        repository.appLanguage
    ) { a, b, stftMs, lang ->
        PartialUiState3(
            selectedMusicPackages = a.selectedMusicPackages,
            compatibility10Band = a.compatibility10Band,
            transientMode = a.transientMode,
            usbBitPerfectEnabled = a.usbBitPerfectEnabled,
            legacyGlobalMixMode = a.legacyGlobalMixMode,
            musicOnlyTrackingEnabled = b.musicOnlyTrackingEnabled,
            themeMode = b.themeMode,
            seedHex = b.seedHex,
            isSeedFromWallpaper = b.isSeedFromWallpaper,
            useKnobs = b.useKnobs,
            stftFrameDurationMs = stftMs,
            appLanguage = lang
        )
    }

    private val flow4A = combine(
        _autoEqCatalog,
        _autoEqLoading,
        _autoEqRateLimited,
        _autoEqOffline
    ) { cat, loading, rateLim, offline ->
        Intermediate4A(cat, loading, rateLim, offline)
    }

    private val flow4B = combine(
        _speakerMeas31,
        _speakerCorr31,
        _isCalibratingSpeaker,
        _calibrationProgress
    ) { meas, corr, isCal, prog ->
        Intermediate4B(meas, corr, isCal, prog)
    }

    private val flow4C = combine(
        _autoEqIndex,
        _suggestedAutoEqEntry,
        _autoEqClipped,
        _autoEqUseTenBandSliders
    ) { idx, sug, clip, useSliders ->
        Intermediate4C(idx, sug, clip, useSliders)
    }

    private val flowP4 = combine(flow4A, flow4B, flow4C) { a, b, c ->
        PartialUiState4(
            autoEqCatalog = a.autoEqCatalog,
            autoEqLoading = a.autoEqLoading,
            autoEqRateLimited = a.autoEqRateLimited,
            autoEqOffline = a.autoEqOffline,
            speakerMeas31Db = b.speakerMeas31Db,
            speakerCorrection31Db = b.speakerCorrection31Db,
            isCalibratingSpeaker = b.isCalibratingSpeaker,
            calibrationProgress = b.calibrationProgress,
            autoEqIndex = c.autoEqIndex,
            suggestedAutoEqEntry = c.suggestedAutoEqEntry,
            autoEqClipped = c.autoEqClipped,
            autoEqUseTenBandSliders = c.autoEqUseTenBandSliders
        )
    }

    private val flow5A = combine(
        _calibrationStatus,
        _showSavePresetDialog,
        _showRootWarningDialog,
        _showSystemEqWarningDialog
    ) { calStat, saveD, rootD, sysEqD ->
        Intermediate5A(calStat, saveD, rootD, sysEqD)
    }

    private val flow5B = combine(
        _showCalibrationSheet,
        _showSettingsSheet,
        _statusBanner,
        repository.githubRepo,
        _githubUpdateState
    ) { calS, setS, banner, ghRepo, ghUpdate ->
        Intermediate5B(calS, setS, banner, ghRepo, ghUpdate)
    }

    private val flowP5 = combine(flow5A, flow5B) { a, b ->
        PartialUiState5(
            calibrationStatusText = a.calibrationStatusText,
            showSavePresetDialog = a.showSavePresetDialog,
            showRootWarningDialog = a.showRootWarningDialog,
            showSystemEqWarningDialog = a.showSystemEqWarningDialog,
            showCalibrationSheet = b.showCalibrationSheet,
            showSettingsSheet = b.showSettingsSheet,
            statusBannerMessage = b.statusBannerMessage,
            githubRepo = b.githubRepo,
            githubUpdateState = b.githubUpdateState
        )
    }

    val uiState: StateFlow<EqUiState> = combine(
        flowP1,
        flowP2,
        flowP3,
        flowP4,
        flowP5
    ) { p1, p2, p3, p4, p5 ->
        val allHp = EqConstants.BUILT_IN_HEADPHONE_PROFILES + p1.customHeadphoneProfiles
        val selHp = allHp.find { it.id == p1.profile.headphoneProfileId }
        val trimmed = if (selHp != null && selHp.peqFilters.isNotEmpty()) {
            AutoEq.computeTrimmedDb(selHp.peqFilters, p1.profile.headphoneFullRange).toFloat()
        } else {
            0f
        }
        val activePresetName = p1.presets.find { it.id == p1.profile.presetId }?.name ?: "Flat"
        val sliderGains = if (p1.editingRightChannel) p1.rightBands.map { it.gainDb } else p1.bands.map { it.gainDb }
        val tilt31 = AutoEq.computeTiltCurve31(
            bassDb = p1.profile.tiltBassDb.toDouble(),
            trebleDb = p1.profile.tiltTrebleDb.toDouble()
        )
        val contour10 = if (p1.profile.iso226ContourEnabled) {
            Dsp.contour(10.0 / 15.0)
        } else {
            DoubleArray(10)
        }
        val hpCorr31 = if (selHp != null && selHp.id != "none") {
            Dsp.computeHeadphoneCorrection31(
                profile = selHp,
                strength = p1.profile.headphoneCorrectionStrength.toDouble(),
                fullRange = p1.profile.headphoneFullRange,
                tiltBassDb = 0.0,
                tiltTrebleDb = 0.0
            )
        } else {
            DoubleArray(31)
        }
        val baseWithTone10 = EqConstants.FREQ_10_BAND.indices.map { i ->
            val eqGain = if (p1.isEqEnabled) sliderGains.getOrElse(i) { 0f } * p1.intensity else 0f
            val fHz = EqConstants.FREQ_10_BAND[i].toDouble()
            val nearestIdx = EqConstants.BAND_FREQUENCIES_31.indices.minByOrNull {
                kotlin.math.abs(EqConstants.BAND_FREQUENCIES_31[it] - fHz)
            } ?: 0
            val tiltAtBand = tilt31.getOrElse(nearestIdx) { 0.0 }.toFloat()
            val hpAtBand = hpCorr31.getOrElse(nearestIdx) { 0.0 }.toFloat()
            val contourAtBand = contour10.getOrElse(i) { 0.0 }.toFloat()
            (eqGain + tiltAtBand + hpAtBand + contourAtBand).coerceIn(-12.0f, 12.0f)
        }
        val effectiveGains = if (!p1.masterEnabled || p1.isAbCompare) {
            List(10) { 0f }
        } else {
            baseWithTone10
        }
        val computedCeilingDb = if (!p1.masterEnabled || p1.isAbCompare) {
            0.0f
        } else {
            val maxPositiveGain = (effectiveGains.maxOrNull() ?: 0f).coerceAtLeast(0f)
            val virtualBassLoad = if (p1.enhancerConfig.virtualBassEnabled) 0.7f else 0f
            (maxPositiveGain * 0.52f + virtualBassLoad + trimmed * 0.35f)
                .coerceIn(0f, 9.0f)
        }

        EqUiState(
            isLoaded = true,
            engineMode = p1.engineMode,
            operatingMode = p2.diagnostics.operatingMode,
            masterEnabled = p1.masterEnabled,
            activeRoute = p1.activeRoute,
            activeDeviceKey = p1.activeDeviceKey,
            connectedProductName = p2.diagnostics.connectedProductName,
            currentPresetId = p1.profile.presetId,
            activePresetName = activePresetName,
            presets = p1.presets,
            bands = p1.bands,
            rightBands = p1.rightBands,
            isEqEnabled = p1.isEqEnabled,
            isAbCompare = p1.isAbCompare,
            editingRightChannel = p1.editingRightChannel,
            intensity = p1.intensity,
            ceilingDb = computedCeilingDb,
            effectiveGainsDb = effectiveGains,
            splitLREnabled = p1.profile.splitLREnabled,
            balanceDb = p1.profile.balanceDb,
            preampDb = p1.profile.preampDb,
            autoGainEnabled = p1.profile.autoGainEnabled,
            limiterEnabled = p1.profile.limiterEnabled,
            limiterCeilingDb = p1.profile.limiterCeilingDb,
            highPassHz = p1.profile.subBassHighPassHz,
            iso226Enabled = p1.profile.iso226ContourEnabled,
            midSideWidth = p1.profile.midSideWidth,
            vocalPresenceBoost = p1.profile.vocalPresenceBoost,
            headphoneProfileId = p1.profile.headphoneProfileId,
            headphoneStrength = p1.profile.headphoneCorrectionStrength,
            headphoneFullRange = p1.profile.headphoneFullRange,
            headphoneTrimmedDb = trimmed,
            tiltBassDb = p1.profile.tiltBassDb,
            tiltTrebleDb = p1.profile.tiltTrebleDb,
            headphoneProfiles = allHp,
            autoEqIndex = p4.autoEqIndex,
            suggestedAutoEqEntry = p4.suggestedAutoEqEntry,
            autoEqClipped = p4.autoEqClipped,
            autoEqUseTenBandSliders = p4.autoEqUseTenBandSliders,
            autoEqCatalog = p4.autoEqCatalog,
            autoEqLoading = p4.autoEqLoading,
            autoEqRateLimited = p4.autoEqRateLimited,
            autoEqOffline = p4.autoEqOffline,
            speakerCalEnabled = p1.profile.speakerCalibrationEnabled,
            speakerCalStrength = p1.profile.speakerCalStrength,
            speakerMeas31Db = p4.speakerMeas31Db,
            speakerCorrection31Db = p4.speakerCorrection31Db,
            isCalibratingSpeaker = p4.isCalibratingSpeaker,
            calibrationProgress = p4.calibrationProgress,
            calibrationStatusText = p5.calibrationStatusText,
            hearingCurve = p1.hearingCurve,
            enhancerConfig = p1.enhancerConfig,
            liveSpectrum31 = p2.liveSpectrum31,
            gainReduction6 = p2.gainReduction6,
            diagnostics = p2.diagnostics,
            shizukuState = p2.shizukuState,
            shizukuPrivilege = p2.shizukuPrivilege,
            compatibility10Band = p3.compatibility10Band,
            transientMode = p3.transientMode,
            usbBitPerfectEnabled = p3.usbBitPerfectEnabled,
            musicOnlyTrackingEnabled = p3.musicOnlyTrackingEnabled,
            selectedMusicPackages = p3.selectedMusicPackages,
            legacyGlobalMixMode = p3.legacyGlobalMixMode,
            themeMode = p3.themeMode,
            seedHex = p3.seedHex,
            isSeedFromWallpaper = p3.isSeedFromWallpaper,
            useKnobs = p3.useKnobs,
            stftFrameDurationMs = p3.stftFrameDurationMs,
            appLanguage = p3.appLanguage,
            showSavePresetDialog = p5.showSavePresetDialog,
            showRootWarningDialog = p5.showRootWarningDialog,
            showSystemEqWarningDialog = p5.showSystemEqWarningDialog,
            showCalibrationSheet = p5.showCalibrationSheet,
            showSettingsSheet = p5.showSettingsSheet,
            statusBannerMessage = p5.statusBannerMessage,
            githubRepo = p5.githubRepo,
            githubUpdateState = p5.githubUpdateState
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, EqUiState())

    init {
        loadStoredSpeakerCalibration(repository.activeRoute.value)
        refreshAutoEqCatalog(forceRefresh = false)

        viewModelScope.launch(Dispatchers.IO) {
            val loadedIndex = autoEqRepository.loadIndex(forceRefresh = false)
            if (loadedIndex.isNotEmpty()) {
                _autoEqIndex.value = loadedIndex
            }
            val prodName = engineController.diagnostics.value.connectedProductName
            val route = repository.activeRoute.value
            if (route != OutputRoute.SPEAKER && !prodName.isNullOrBlank()) {
                val savedHpId = repository.currentRouteProfile.value.headphoneProfileId
                if (savedHpId == "none") {
                    _suggestedAutoEqEntry.value = autoEqRepository.matchDevice(_autoEqIndex.value, prodName)
                }
            }
        }

        viewModelScope.launch(Dispatchers.IO) {
            shizukuManager.refreshStatus()
            val savedMode = repository.engineMode.value
            if (savedMode == EngineMode.ROOT) {
                val rootOk = shizukuManager.verifyRootAccess(timeoutMs = 6000L)
                if (rootOk) {
                    shizukuManager.ensureBoundAndGrantPermissions()
                }
            } else if (savedMode == EngineMode.ADB_SHIZUKU && shizukuManager.state.value == ShizukuState.READY) {
                if (shizukuManager.isShizukuRunningAsRoot()) {
                    shizukuManager.verifyRootAccess(timeoutMs = 3000L)
                }
                shizukuManager.ensureBoundAndGrantPermissions()
            }
            engineController.triggerImmediateSessionSync()
        }

        viewModelScope.launch(Dispatchers.IO) {
            var previousShizukuState = shizukuManager.state.value
            if (previousShizukuState == ShizukuState.READY) {
                shizukuManager.ensureBoundAndGrantPermissions()
            }
            shizukuManager.state.collect { newState ->
                val transitionToReady = newState == ShizukuState.READY &&
                    (previousShizukuState != ShizukuState.READY || pendingDesiredMode != null)
                if (transitionToReady) {
                    applyShizukuReadyState()
                }
                previousShizukuState = newState
            }
        }

        viewModelScope.launch {
            // Skip the default placeholder: pushing it would briefly switch a running engine to
            // Legacy mode with a flat curve (audible glitch when reopening the app).
            uiState.filter { it.isLoaded }.collect { state ->
                val allHp = repository.getAllHeadphoneProfiles()
                val selHp = allHp.find { it.id == state.headphoneProfileId }
                val effectiveBands = if (state.isEqEnabled) state.bands.map { it.gainDb * state.intensity } else List(state.bands.size) { 0f }
                val effectiveRightBands = if (state.isEqEnabled) state.rightBands.map { it.gainDb * state.intensity } else List(state.rightBands.size) { 0f }
                engineController.applyDspState(
                    mode = state.engineMode,
                    masterEnabled = state.masterEnabled,
                    bandGainsDb = effectiveBands,
                    rightBandGainsDb = effectiveRightBands,
                    splitLREnabled = state.splitLREnabled,
                    balanceDb = state.balanceDb,
                    preampDb = state.preampDb,
                    autoGainEnabled = state.autoGainEnabled,
                    limiterEnabled = state.limiterEnabled,
                    limiterCeilingDb = state.limiterCeilingDb,
                    subBassHighPassHz = state.highPassHz,
                    iso226ContourEnabled = state.iso226Enabled,
                    midSideWidth = state.midSideWidth,
                    vocalPresenceBoost = state.vocalPresenceBoost,
                    headphoneProfile = selHp,
                    headphoneCorrectionStrength = state.headphoneStrength,
                    headphoneFullRange = state.headphoneFullRange,
                    tiltBassDb = state.tiltBassDb,
                    tiltTrebleDb = state.tiltTrebleDb,
                    speakerCalibrationEnabled = state.speakerCalEnabled,
                    speakerCalStrength = state.speakerCalStrength,
                    speakerCorrection31Db = state.speakerCorrection31Db,
                    hearingCurve = state.hearingCurve,
                    enhancerConfig = state.enhancerConfig,
                    compatibility10Band = state.compatibility10Band,
                    transientMode = state.transientMode,
                    usbBitPerfectEnabled = state.usbBitPerfectEnabled,
                    abxBypassCurve = state.isAbCompare,
                    activeRoute = state.activeRoute,
                    musicOnlyTracking = state.musicOnlyTrackingEnabled,
                    legacyGlobalMixMode = state.legacyGlobalMixMode,
                    stftFrameDurationMs = state.stftFrameDurationMs
                )
                EqualizerNotificationHelper.updateOrCancelPersistentNotification(
                    context = getApplication(),
                    masterEnabled = state.masterEnabled,
                    presetName = state.activePresetName,
                    profileTitle = "",
                    routeLabel = state.activeRoute.label,
                    engineShortTitle = state.engineMode.shortTitle,
                    musicSummary = when {
                        state.engineMode == EngineMode.LEGACY -> "Universal (All Audio)"
                        state.musicOnlyTrackingEnabled -> state.diagnostics.trackedMusicSummary
                        else -> "All Audio Sessions"
                    }
                )
            }
        }
    }

    private fun loadStoredSpeakerCalibration(route: OutputRoute) {
        val stored = repository.loadSpeakerCalibration(route.id)
        if (stored != null) {
            _speakerMeas31.value = stored.first
            _speakerCorr31.value = stored.second
        } else {
            _speakerMeas31.value = emptyList()
            _speakerCorr31.value = emptyList()
        }
    }

    fun toggleMaster(enabled: Boolean) {
        repository.setMasterEnabled(enabled)
    }

    fun selectPreset(preset: EqPreset) {
        repository.applyPreset(preset)
        repository.updateCurrentRouteProfile {
            it.copy(
                preampDb = if (it.limiterEnabled) 0f else preset.recommendedPreampDb,
                subBassHighPassHz = preset.recommendedHighPassHz
            )
        }
    }

    fun updateBandGain(index: Int, gainDb: Float, isRight: Boolean = false) {
        repository.updateBandGain(index, gainDb, editRightChannel = isRight)
    }

    fun flattenBands() {
        repository.flattenBands()
    }

    fun updatePreamp(preampDb: Float) {
        repository.updateCurrentRouteProfile { it.copy(preampDb = preampDb.coerceIn(-12f, 6f)) }
    }

    fun toggleAutoGain(enabled: Boolean) {
        repository.updateCurrentRouteProfile { it.copy(autoGainEnabled = enabled) }
    }

    fun toggleLimiter(enabled: Boolean) {
        repository.updateCurrentRouteProfile { it.copy(limiterEnabled = enabled) }
    }

    fun updateLimiterCeiling(ceilingDb: Float) {
        repository.updateCurrentRouteProfile { it.copy(limiterCeilingDb = ceilingDb.coerceIn(-6f, 0f)) }
    }

    fun updateHighPassHz(cutoffHz: Float) {
        repository.updateCurrentRouteProfile { it.copy(subBassHighPassHz = cutoffHz.coerceIn(0f, 200f)) }
    }

    fun toggleIso226(enabled: Boolean) {
        repository.updateCurrentRouteProfile { it.copy(iso226ContourEnabled = enabled) }
    }

    fun updateMidSideWidth(width: Float) {
        repository.updateCurrentRouteProfile { it.copy(midSideWidth = width.coerceIn(0.5f, 2.0f)) }
    }

    fun updateVocalPresence(boost: Float) {
        repository.updateCurrentRouteProfile { it.copy(vocalPresenceBoost = boost.coerceIn(0f, 1f)) }
    }

    fun setSplitLREnabled(enabled: Boolean) {
        repository.updateCurrentRouteProfile {
            it.copy(
                splitLREnabled = enabled,
                rightBandGainsDb = if (enabled && it.rightBandGainsDb.all { g -> g == 0f }) it.bandGainsDb else it.rightBandGainsDb
            )
        }
    }

    fun updateBalanceDb(balanceDb: Float) {
        repository.updateCurrentRouteProfile { it.copy(balanceDb = balanceDb.coerceIn(-6f, 6f)) }
    }

    fun setAutoEqUseTenBandSliders(enabled: Boolean) {
        _autoEqUseTenBandSliders.value = enabled
    }

    fun dismissSuggestedAutoEq() {
        _suggestedAutoEqEntry.value = null
    }

    private fun resetAllEffectsForAutoEq() {
        _isEqEnabled.value = true
        _isAbCompare.value = false
        repository.setDeviceIntensity(1.0f)
        repository.updateEnhancerConfig { EnhancerConfig() }
        val curHearing = repository.hearingCurve.value
        if (curHearing.enabled) {
            repository.updateHearingCurve(curHearing.copy(enabled = false))
        }
    }

    fun clearAutoEqProfile() {
        _autoEqClipped.value = false
        repository.updateCurrentRouteProfile {
            val wasFixedBand = it.headphoneProfileId.startsWith("autoeq_fb_")
            it.copy(
                presetId = if (wasFixedBand) "flat" else it.presetId,
                bandGainsDb = if (wasFixedBand) List(10) { 0f } else it.bandGainsDb,
                rightBandGainsDb = if (wasFixedBand) List(10) { 0f } else it.rightBandGainsDb,
                headphoneProfileId = "none",
                preampDb = 0f
            )
        }
        _statusBanner.value = "Cleared AutoEq profile"
    }

    fun refreshAutoEqDatabase() {
        if (_autoEqLoading.value) return
        _autoEqLoading.value = true
        viewModelScope.launch {
            try {
                val updated = autoEqRepository.refreshIndex { status ->
                    _statusBanner.value = status
                }
                if (updated.isNotEmpty()) {
                    _autoEqIndex.value = updated
                    _statusBanner.value = "Updated AutoEq database (${updated.size} profiles)"
                }
            } catch (e: Exception) {
                _statusBanner.value = "AutoEq update failed: ${e.message ?: "offline"}"
            } finally {
                _autoEqLoading.value = false
            }
        }
    }

    fun applyAutoEqEntry(
        entry: AutoEqEntry,
        useTenBandSliders: Boolean = _autoEqUseTenBandSliders.value
    ) {
        _suggestedAutoEqEntry.value = null
        viewModelScope.launch {
            _autoEqLoading.value = true
            try {
                resetAllEffectsForAutoEq()
                if (useTenBandSliders) {
                    val fixedText = autoEqRepository.fetch(entry, AutoEqKind.FIXED_BAND)
                    val p = AutoEqParser.parseParametric(fixedText)
                    val t = AutoEqMapper.fixedBandToTenBand(p)
                    _autoEqClipped.value = t.clipped
                    val gainsFloat = t.gainsDb.map { it.toFloat().coerceIn(-12f, 12f) }
                    val safeId = "autoeq_fb_" + autoEqRepository.normalize(entry.name).take(24)
                    val profile = HeadphoneProfile(
                        id = safeId,
                        name = entry.name,
                        source = entry.source,
                        rig = entry.form,
                        earphoneCategory = categoryFromForm(entry.form),
                        peqFilters = emptyList(),
                        graphicPoints = emptyList(),
                        correction31Db = List(31) { 0f }
                    )
                    repository.registerCustomHeadphoneProfile(profile)
                    repository.updateCurrentRouteProfile {
                        it.copy(
                            presetId = "custom",
                            headphoneProfileId = safeId,
                            headphoneCorrectionStrength = 1.0f,
                            headphoneFullRange = false,
                            bandGainsDb = gainsFloat,
                            rightBandGainsDb = gainsFloat,
                            splitLREnabled = false,
                            balanceDb = 0f,
                            preampDb = t.preampDb.toFloat().coerceIn(-12f, 6f),
                            tiltBassDb = 0f,
                            tiltTrebleDb = 0f,
                            iso226ContourEnabled = false,
                            speakerCalibrationEnabled = false,
                            subBassHighPassHz = 0f,
                            midSideWidth = 1.0f,
                            vocalPresenceBoost = 0f
                        )
                    }
                    val clipNote = if (t.clipped) " (±12 dB band limit clamped)" else ""
                    _statusBanner.value = "Applied ${entry.name} (${entry.source}) FixedBandEQ to 10 sliders · Preamp ${String.format("%.1f", t.preampDb)} dB$clipNote"
                } else {
                    val paramText = autoEqRepository.fetch(entry, AutoEqKind.PARAMETRIC)
                    val p = AutoEqParser.parseParametric(paramText)
                    val safePreamp = AutoEqMapper.safePreampDb(p)
                    val dpBands = AutoEqMapper.toDynamicsBands(p)
                    _autoEqClipped.value = p.filters.any { kotlin.math.abs(AutoEqMapper.responseDb(p, it.fc)) > AutoEqMapper.MAX_GAIN_DB }
                    val safeId = "autoeq_peq_" + autoEqRepository.normalize(entry.name).take(24)
                    val profile = HeadphoneProfile(
                        id = safeId,
                        name = entry.name,
                        source = entry.source,
                        rig = entry.form,
                        earphoneCategory = categoryFromForm(entry.form),
                        peqFilters = p.filters.map { it.toPeqFilter() },
                        graphicPoints = emptyList(),
                        correction31Db = dpBands.map { it.gainDb },
                        rawText = paramText
                    )
                    repository.registerCustomHeadphoneProfile(profile)
                    repository.updateCurrentRouteProfile {
                        it.copy(
                            presetId = "flat",
                            headphoneProfileId = safeId,
                            headphoneCorrectionStrength = 1.0f,
                            headphoneFullRange = false,
                            bandGainsDb = List(10) { 0f },
                            rightBandGainsDb = List(10) { 0f },
                            splitLREnabled = false,
                            balanceDb = 0f,
                            preampDb = safePreamp.toFloat().coerceIn(-12f, 6f),
                            tiltBassDb = 0f,
                            tiltTrebleDb = 0f,
                            iso226ContourEnabled = false,
                            speakerCalibrationEnabled = false,
                            subBassHighPassHz = 0f,
                            midSideWidth = 1.0f,
                            vocalPresenceBoost = 0f
                        )
                    }
                    val opMode = engineController.diagnostics.value.operatingMode
                    val modeDesc = when {
                        repository.engineMode.value == EngineMode.ROOT -> "Root Exact Biquads"
                        opMode == OperatingMode.LEGACY_TIER1_EQ -> "Legacy 5-Band Native EQ (Low accuracy)"
                        else -> "31-Band DynamicsProcessing"
                    }
                    _statusBanner.value = "Applied ${entry.name} (${entry.source}) via $modeDesc · Preamp ${String.format("%.1f", safePreamp)} dB"
                }
            } catch (e: Exception) {
                _statusBanner.value = "Could not apply AutoEq for ${entry.name}: ${e.message ?: "parse error"}"
            } finally {
                _autoEqLoading.value = false
            }
        }
    }

    private fun categoryFromForm(form: String): String {
        val lower = form.lowercase()
        return when {
            lower.contains("in-ear") || lower.contains("iem") -> "Earphones"
            lower.contains("earbud") || lower.contains("tws") -> "Earbuds"
            else -> "Headphones"
        }
    }

    fun selectHeadphoneProfile(profileId: String) {
        if (profileId == "none") {
            clearAutoEqProfile()
            return
        }
        val allHp = repository.getAllHeadphoneProfiles()
        val sel = allHp.find { it.id == profileId }
        if (sel != null) {
            resetAllEffectsForAutoEq()
            val safePreamp = if (sel.peqFilters.isNotEmpty()) {
                val autoProf = AutoEqMapper.fromPeqFilters(sel.peqFilters)
                AutoEqMapper.safePreampDb(autoProf).toFloat().coerceIn(-12f, 6f)
            } else {
                repository.currentRouteProfile.value.preampDb
            }
            repository.updateCurrentRouteProfile {
                it.copy(
                    presetId = "flat",
                    headphoneProfileId = profileId,
                    headphoneCorrectionStrength = 1.0f,
                    headphoneFullRange = false,
                    bandGainsDb = List(10) { 0f },
                    rightBandGainsDb = List(10) { 0f },
                    splitLREnabled = false,
                    balanceDb = 0f,
                    preampDb = safePreamp,
                    tiltBassDb = 0f,
                    tiltTrebleDb = 0f,
                    iso226ContourEnabled = false,
                    speakerCalibrationEnabled = false,
                    subBassHighPassHz = 0f,
                    midSideWidth = 1.0f,
                    vocalPresenceBoost = 0f
                )
            }
            _statusBanner.value = "Applied AutoEq: ${sel.name} (${sel.source}) · Preamp ${String.format("%.1f", safePreamp)} dB"
        }
    }

    fun updateHeadphoneStrength(strength: Float) {
        repository.updateCurrentRouteProfile { it.copy(headphoneCorrectionStrength = strength.coerceIn(0f, 1f)) }
    }

    fun setHeadphoneFullRange(enabled: Boolean) {
        repository.updateCurrentRouteProfile { it.copy(headphoneFullRange = enabled) }
    }

    fun updateTiltBassDb(db: Float) {
        repository.updateCurrentRouteProfile { it.copy(tiltBassDb = db.coerceIn(-6f, 6f)) }
    }

    fun updateTiltTrebleDb(db: Float) {
        repository.updateCurrentRouteProfile { it.copy(tiltTrebleDb = db.coerceIn(-4f, 4f)) }
    }

    fun toggleSpeakerCalibration(enabled: Boolean) {
        repository.updateCurrentRouteProfile { it.copy(speakerCalibrationEnabled = enabled) }
    }

    fun updateSpeakerCalStrength(strength: Float) {
        repository.updateCurrentRouteProfile { it.copy(speakerCalStrength = strength.coerceIn(0f, 1f)) }
    }

    fun runSpeakerSelfCalibration() {
        if (_isCalibratingSpeaker.value) return
        _isCalibratingSpeaker.value = true
        _calibrationProgress.value = 0.05f
        _calibrationStatus.value = "Starting log sweep calibration…"

        viewModelScope.launch {
            val res = dspMonitor.runSpeakerSelfCalibration(getApplication()) { prog, status ->
                _calibrationProgress.value = prog
                _calibrationStatus.value = status
            }
            _isCalibratingSpeaker.value = false
            if (res.success) {
                _speakerMeas31.value = res.measured31Db
                _speakerCorr31.value = res.correction31Db
                val route = repository.activeRoute.value
                repository.saveSpeakerCalibration(route.id, res.measured31Db, res.correction31Db)
                repository.updateCurrentRouteProfile { it.copy(speakerCalibrationEnabled = true) }
                _statusBanner.value = "Speaker calibrated: ${res.statusMessage}"
            } else {
                _statusBanner.value = res.statusMessage
            }
        }
    }

    fun resetSpeakerCalibration() {
        val route = repository.activeRoute.value
        repository.clearSpeakerCalibration(route.id)
        _speakerMeas31.value = emptyList()
        _speakerCorr31.value = emptyList()
        repository.updateCurrentRouteProfile { it.copy(speakerCalibrationEnabled = false) }
    }

    fun setHearingCurveEnabled(enabled: Boolean) {
        val current = repository.hearingCurve.value
        repository.updateHearingCurve(current.copy(enabled = enabled))
    }

    fun updateHearingCurveBand(isRight: Boolean, index: Int, boostDb: Float) {
        val current = repository.hearingCurve.value
        val clamped = boostDb.coerceIn(-6f, 12f)
        if (isRight) {
            val list = current.rightEarBoostDb.toMutableList()
            if (index in list.indices) {
                list[index] = clamped
                repository.updateHearingCurve(current.copy(rightEarBoostDb = list))
            }
        } else {
            val list = current.leftEarBoostDb.toMutableList()
            if (index in list.indices) {
                list[index] = clamped
                repository.updateHearingCurve(current.copy(leftEarBoostDb = list))
            }
        }
    }

    fun playHearingTestTone(index: Int, isRight: Boolean) {
        val freqs = EqConstants.HEARING_TEST_FREQUENCIES_HZ
        if (index in freqs.indices) {
            dspMonitor.playHearingTone(freqs[index], isRight)
        }
    }

    fun selectAudioProfile(profile: AudioProfile) {
        val route = repository.activeRoute.value
        repository.updateEnhancerConfig { cur ->
            EnhancerDsp.applyProfileForRoute(cur, profile, route)
        }
        val spec = EnhancerDsp.resolveEndpointSpec(
            profile = profile,
            route = route,
            deepBassOverride = repository.enhancerConfig.value.deepBassEnabled
        )
        repository.updateCurrentRouteProfile { it.copy(limiterCeilingDb = spec.peakCeilingDb) }
        if (profile != AudioProfile.OFF) {
            _statusBanner.value = "${profile.label} profile adapted for ${spec.endpointName} (PEAK=${spec.peakQ8}, VOLMAX=${spec.volmaxQ4})"
        }
    }

    fun setAudioProfile(profile: AudioProfile = AudioProfile.OFF) {
        selectAudioProfile(profile)
    }

    fun setDeepBassEnabled(enabled: Boolean) {
        repository.updateEnhancerConfig { cur ->
            cur.copy(
                deepBassEnabled = enabled
            )
        }
    }

    fun setDialogueEnabled(enabled: Boolean) {
        repository.updateEnhancerConfig { cur ->
            val nextAmt = if (enabled && cur.dialogueAmount <= 0) 2 else cur.dialogueAmount
            cur.copy(
                dialogueEnhancerEnabled = enabled,
                dialogueAmount = nextAmt
            )
        }
    }

    fun setDialogueEnhancerEnabled(enabled: Boolean) {
        setDialogueEnabled(enabled)
    }

    fun setDialogueAmount(amount: Int) {
        val clamped = amount.coerceIn(0, 16)
        repository.updateEnhancerConfig {
            it.copy(
                dialogueEnhancerEnabled = clamped > 0,
                dialogueAmount = clamped
            )
        }
    }

    fun updateDialogueAmount(amount: Int) {
        setDialogueAmount(amount)
    }

    fun setBassEnabled(enabled: Boolean) {
        repository.updateEnhancerConfig { cur ->
            val nextDb = if (enabled && cur.bassBoostDb < 0.1f) 3.0f else cur.bassBoostDb
            cur.copy(
                bassEnabled = enabled,
                bassBoostDb = nextDb,
                subwooferEnabled = if (enabled) false else cur.subwooferEnabled
            )
        }
    }

    fun setBassEnhancerEnabled(enabled: Boolean) {
        setBassEnabled(enabled)
    }

    fun setBassBoostDb(db: Float) {
        val clamped = db.coerceIn(0f, 6f)
        val active = clamped > 0.05f
        repository.updateEnhancerConfig { cur ->
            cur.copy(
                bassEnabled = active,
                bassBoostDb = clamped,
                subwooferEnabled = if (active) false else cur.subwooferEnabled
            )
        }
    }

    fun setVirtualBassEnabled(enabled: Boolean) {
        repository.updateEnhancerConfig { cur ->
            val nextStr = if (enabled && cur.virtualBassStrength < 0.02f) 0.15f else cur.virtualBassStrength
            cur.copy(
                virtualBassEnabled = enabled,
                virtualBassStrength = nextStr
            )
        }
    }

    fun setVirtualBassStrength(strength: Float) {
        val clamped = strength.coerceIn(0f, 1f)
        repository.updateEnhancerConfig { cur ->
            cur.copy(
                virtualBassEnabled = clamped > 0.02f,
                virtualBassStrength = clamped
            )
        }
    }

    fun setSurroundEnabled(enabled: Boolean) {
        repository.updateEnhancerConfig { cur ->
            val nextWidth = if (enabled && cur.surroundWidth < 0.02f) 0.15f else cur.surroundWidth
            cur.copy(
                surroundEnabled = enabled,
                surroundWidth = nextWidth
            )
        }
    }

    fun setSurroundWidth(width: Float) {
        val clamped = width.coerceIn(0f, 1f)
        repository.updateEnhancerConfig { cur ->
            cur.copy(
                surroundEnabled = clamped > 0.02f,
                surroundWidth = clamped
            )
        }
    }

    fun setSubwooferEnabled(enabled: Boolean) {
        repository.updateEnhancerConfig { cur ->
            val nextIntensity = if (enabled && cur.subwooferIntensity < 0.02f) 0.65f else cur.subwooferIntensity
            val nextSubOct = if (enabled && cur.subwooferSubOctaveMix < 0.01f) 0.25f else cur.subwooferSubOctaveMix
            cur.copy(
                subwooferEnabled = enabled,
                subwooferIntensity = nextIntensity,
                subwooferSubOctaveMix = nextSubOct,
                bassEnabled = if (enabled) false else cur.bassEnabled
            )
        }
    }

    fun setSubwooferIntensity(intensity: Float) {
        val clamped = intensity.coerceIn(0f, 1.5f)
        val active = clamped > 0.02f
        repository.updateEnhancerConfig { cur ->
            cur.copy(
                subwooferEnabled = active,
                subwooferIntensity = clamped,
                bassEnabled = if (active) false else cur.bassEnabled
            )
        }
    }

    fun setSubwooferSubOctaveMix(mix: Float) {
        val clamped = mix.coerceIn(0f, 0.6f)
        repository.updateEnhancerConfig { cur ->
            cur.copy(
                subwooferSubOctaveMix = clamped
            )
        }
    }

    fun setSubwooferAutoLoudness(enabled: Boolean) {
        repository.updateEnhancerConfig { cur ->
            cur.copy(
                subwooferAutoLoudness = enabled
            )
        }
    }

    fun setSubwooferCrossoverHz(hz: Float) {
        val clamped = hz.coerceIn(55f, 120f)
        repository.updateEnhancerConfig { cur ->
            cur.copy(
                subwooferCrossoverHz = clamped
            )
        }
    }

    fun resetEnhancers() {
        repository.updateEnhancerConfig {
            EnhancerConfig()
        }
    }

    fun refreshAutoEqCatalog(forceRefresh: Boolean = false) {
        if (_autoEqLoading.value) return
        _autoEqLoading.value = true
        viewModelScope.launch {
            val res = autoEqRepo.loadIndex(forceRefresh)
            _autoEqLoading.value = false
            _autoEqRateLimited.value = res.isRateLimited
            _autoEqOffline.value = res.fromCache
            if (res.entries.isNotEmpty()) {
                _autoEqCatalog.value = res.entries
            }
        }
    }

    fun selectAutoEqCatalogEntry(entry: IndexEntry) {
        applyAutoEqEntry(
            AutoEqEntry(
                name = entry.name,
                source = entry.source ?: "oratory1990",
                form = entry.rig ?: "over-ear",
                path = entry.relPath
            ),
            useTenBandSliders = _autoEqUseTenBandSliders.value
        )
    }

    fun importCustomAutoEqText(name: String, rawText: String) {
        val cleanName = name.trim().ifEmpty { "Imported PEQ" }
        val peq = AutoEq.parsePeq(rawText)
        val geq = if (peq.isEmpty()) AutoEq.parseGraphicEq(rawText) else emptyList()
        if (peq.isEmpty() && geq.isEmpty()) {
            _statusBanner.value = "No valid ParametricEQ or GraphicEQ lines found."
            return
        }
        val safeId = "import_" + System.currentTimeMillis().toString().takeLast(6)
        val corr31 = if (peq.isNotEmpty()) {
            AutoEq.peqToCorrection31(peq).map { it.toFloat() }
        } else {
            AutoEq.graphicToCorrection31(geq).map { it.toFloat() }
        }
        val safePreamp = if (peq.isNotEmpty()) {
            val autoProf = AutoEqMapper.fromPeqFilters(peq, peq.preamp)
            AutoEqMapper.safePreampDb(autoProf).toFloat().coerceIn(-12f, 6f)
        } else {
            repository.currentRouteProfile.value.preampDb
        }
        val profile = HeadphoneProfile(
            id = safeId,
            name = cleanName,
            source = "Custom Import",
            rig = "User Text",
            peqFilters = peq,
            graphicPoints = geq,
            correction31Db = corr31,
            isApproximation = peq.isEmpty(),
            license = "User Content"
        )
        repository.registerCustomHeadphoneProfile(profile)
        repository.updateCurrentRouteProfile {
            it.copy(
                headphoneProfileId = profile.id,
                preampDb = safePreamp
            )
        }
        _statusBanner.value = "Imported & applied: $cleanName (Preamp ${String.format("%.1f", safePreamp)} dB)"
    }

    fun exportActiveCorrectionText(): String {
        val s = uiState.value
        val selHp = s.headphoneProfiles.find { it.id == s.headphoneProfileId }
        return if (selHp != null && selHp.peqFilters.isNotEmpty()) {
            AutoEq.exportToParametricEqText(
                profileName = selHp.name,
                preampDb = s.preampDb.toDouble(),
                filters = selHp.peqFilters
            )
        } else {
            val combined = Dsp.compute31BandTargets(
                userGains10 = DoubleArray(10) { s.bands[it].gainDb.toDouble() },
                cal31 = DoubleArray(31) { s.speakerCorrection31Db.getOrElse(it) { 0f }.toDouble() },
                hpFc = s.highPassHz.toDouble(),
                iso226On = s.iso226Enabled,
                volIdx = 10,
                volMax = 15
            )
            AutoEq.export31ToGraphicEqText(combined)
        }
    }

    fun selectMode(mode: EngineMode) {
        pendingDesiredMode = mode
        when (mode) {
            EngineMode.ROOT -> {
                if (!repository.rootWarningAccepted.value && !shizukuManager.isRootAvailable()) {
                    _showRootWarningDialog.value = true
                } else {
                    verifyAndActivateRootMode()
                }
            }
            EngineMode.ADB_SHIZUKU -> {
                repository.setEngineMode(EngineMode.ADB_SHIZUKU)
                shizukuManager.refreshStatus()
                when (shizukuManager.state.value) {
                    ShizukuState.READY -> {
                        pendingDesiredMode = null
                        viewModelScope.launch(Dispatchers.IO) {
                            shizukuManager.ensureBoundAndGrantPermissions()
                            engineController.triggerImmediateSessionSync()
                            _statusBanner.value = "ADB / Shizuku applied — ${shizukuManager.privilege()} active"
                        }
                    }
                    ShizukuState.NEEDS_PERMISSION,
                    ShizukuState.DENIED_PERMANENTLY -> {
                        _statusBanner.value = "Applying Shizuku permission — please allow prompt"
                        shizukuManager.requestPermission()
                        engineController.triggerImmediateSessionSync()
                    }
                    ShizukuState.NOT_RUNNING -> {
                        _statusBanner.value = "Shizuku service is not running — tap 'Open Shizuku App' to start it"
                        engineController.triggerImmediateSessionSync()
                    }
                    ShizukuState.NOT_INSTALLED -> {
                        _statusBanner.value = "Shizuku is not installed — tap 'Install Shizuku' or grant DUMP via ADB"
                        engineController.triggerImmediateSessionSync()
                    }
                    else -> {
                        engineController.triggerImmediateSessionSync()
                    }
                }
            }
            EngineMode.LEGACY -> {
                pendingDesiredMode = null
                repository.setEngineMode(EngineMode.LEGACY)
                engineController.triggerImmediateSessionSync()
                _statusBanner.value = "Legacy mode active"
            }
        }
    }

    private fun applyShizukuReadyState() {
        val currentMode = repository.engineMode.value
        val desired = pendingDesiredMode
        val shouldUpdateMode = desired != null || currentMode != EngineMode.LEGACY
        if (shouldUpdateMode) {
            val wantRoot = desired == EngineMode.ROOT ||
                currentMode == EngineMode.ROOT ||
                shizukuManager.isShizukuRunningAsRoot()
            if (wantRoot && shizukuManager.verifyRootAccess(timeoutMs = 5000L)) {
                pendingDesiredMode = null
                repository.setEngineMode(EngineMode.ROOT)
                shizukuManager.ensureBoundAndGrantPermissions()
                engineController.triggerImmediateSessionSync()
                _statusBanner.value = "Shizuku Root (${shizukuManager.privilege()}) applied — Root engine active"
            } else {
                pendingDesiredMode = null
                repository.setEngineMode(EngineMode.ADB_SHIZUKU)
                shizukuManager.ensureBoundAndGrantPermissions()
                engineController.triggerImmediateSessionSync()
                _statusBanner.value = "Shizuku permission applied — ${shizukuManager.privilege()} active"
            }
        } else {
            shizukuManager.ensureBoundAndGrantPermissions()
            engineController.triggerImmediateSessionSync()
        }
    }

    fun confirmRootWarning() {
        repository.setRootWarningAccepted(true)
        _showRootWarningDialog.value = false
        verifyAndActivateRootMode()
    }

    private fun verifyAndActivateRootMode() {
        _statusBanner.value = "Applying Root (su) permission…"
        viewModelScope.launch(Dispatchers.IO) {
            shizukuManager.refreshStatus()
            val rootGranted = shizukuManager.verifyRootAccess(timeoutMs = 10_000L)
            if (rootGranted) {
                pendingDesiredMode = null
                repository.setEngineMode(EngineMode.ROOT)
                shizukuManager.ensureBoundAndGrantPermissions()
                engineController.triggerImmediateSessionSync()
                _statusBanner.value = "Root (${shizukuManager.privilege()}) applied — Root engine active"
            } else if (shizukuManager.state.value == ShizukuState.NEEDS_PERMISSION ||
                shizukuManager.state.value == ShizukuState.DENIED_PERMANENTLY
            ) {
                repository.setEngineMode(EngineMode.ROOT)
                shizukuManager.requestPermission()
                _statusBanner.value = "Waiting for Shizuku / Root (su) permission…"
            } else if (shizukuManager.hasPreviousRootGrant()) {
                repository.setEngineMode(EngineMode.ROOT)
                engineController.triggerImmediateSessionSync()
                _statusBanner.value = "Root mode active — awaiting su response (standard EQ active)"
            } else {
                val fallback = if (shizukuManager.state.value == ShizukuState.READY) {
                    EngineMode.ADB_SHIZUKU
                } else {
                    EngineMode.LEGACY
                }
                repository.setEngineMode(fallback)
                engineController.triggerImmediateSessionSync()
                _statusBanner.value = "Root (su) not detected — using ${fallback.shortTitle} (${shizukuManager.privilege()})"
            }
        }
    }

    fun onAppResumed() {
        viewModelScope.launch(Dispatchers.IO) {
            MusicAppTracker.isNotificationListenerEnabled(getApplication())
            shizukuManager.refreshStatus()
            if (repository.engineMode.value == EngineMode.ROOT && !shizukuManager.isRootAvailable()) {
                shizukuManager.verifyRootAccess(timeoutMs = 5000L)
            }
            if (shizukuManager.state.value == ShizukuState.READY) {
                if (pendingDesiredMode != null) {
                    applyShizukuReadyState()
                } else {
                    shizukuManager.ensureBoundAndGrantPermissions()
                    engineController.triggerImmediateSessionSync()
                }
            } else {
                engineController.triggerImmediateSessionSync()
            }
        }
    }

    fun dismissRootWarningAndFallback() {
        pendingDesiredMode = null
        _showRootWarningDialog.value = false
        val fallback = if (shizukuManager.state.value == ShizukuState.READY) {
            EngineMode.ADB_SHIZUKU
        } else {
            EngineMode.LEGACY
        }
        repository.setEngineMode(fallback)
        engineController.triggerImmediateSessionSync()
    }

    fun handleShizukuAction() {
        shizukuManager.refreshStatus()
        if (repository.engineMode.value == EngineMode.ROOT && !shizukuManager.isRootAvailable()) {
            pendingDesiredMode = EngineMode.ROOT
            verifyAndActivateRootMode()
            return
        }
        when (shizukuManager.state.value) {
            ShizukuState.NEEDS_PERMISSION,
            ShizukuState.DENIED_PERMANENTLY -> {
                pendingDesiredMode = if (repository.engineMode.value == EngineMode.ROOT) {
                    EngineMode.ROOT
                } else {
                    EngineMode.ADB_SHIZUKU
                }
                _statusBanner.value = "Opening Shizuku permission prompt…"
                shizukuManager.requestPermission()
            }
            ShizukuState.NOT_RUNNING -> {
                pendingDesiredMode = EngineMode.ADB_SHIZUKU
                _statusBanner.value = "Opening Shizuku app…"
                shizukuManager.launchShizukuApp()
            }
            ShizukuState.NOT_INSTALLED -> {
                _statusBanner.value = "Opening Shizuku download page…"
                shizukuManager.openPlayStoreForShizuku()
            }
            ShizukuState.READY -> {
                viewModelScope.launch(Dispatchers.IO) {
                    if (shizukuManager.isShizukuRunningAsRoot() && repository.engineMode.value == EngineMode.ROOT) {
                        shizukuManager.verifyRootAccess()
                        shizukuManager.ensureBoundAndGrantPermissions()
                        engineController.triggerImmediateSessionSync()
                        _statusBanner.value = "Shizuku Root (${shizukuManager.privilege()}) active & synced"
                    } else {
                        pendingDesiredMode = null
                        repository.setEngineMode(EngineMode.ADB_SHIZUKU)
                        shizukuManager.ensureBoundAndGrantPermissions()
                        engineController.triggerImmediateSessionSync()
                        _statusBanner.value = "Shizuku (${shizukuManager.privilege()}) connected & active"
                    }
                }
            }
            else -> shizukuManager.refreshStatus()
        }
    }

    fun toggleMusicPackage(pkg: String) {
        repository.toggleMusicPackage(pkg)
        engineController.triggerImmediateSessionSync()
    }

    fun addCustomMusicPackage(pkg: String) {
        val trimmed = pkg.trim().lowercase()
        if (trimmed.isNotEmpty()) {
            val current = repository.selectedMusicPackages.value.toMutableSet()
            current.add(trimmed)
            repository.setSelectedMusicPackages(current)
            engineController.triggerImmediateSessionSync()
            _statusBanner.value = "Added $trimmed to music packages whitelist"
        }
    }

    fun clearSelectedMusicPackages() {
        repository.clearSelectedMusicPackages()
        engineController.triggerImmediateSessionSync()
        _statusBanner.value = "Music filter cleared — auto-detecting all media players"
    }

    fun setLegacyGlobalMixMode(mode: LegacyGlobalMixMode) {
        repository.setLegacyGlobalMixMode(mode)
    }

    fun setCompatibility10Band(enabled: Boolean) {
        repository.setCompatibility10Band(enabled)
    }

    fun setTransientMode(enabled: Boolean) {
        repository.setTransientMode(enabled)
    }

    fun setUsbBitPerfectEnabled(enabled: Boolean) {
        repository.setUsbBitPerfectEnabled(enabled)
    }

    fun toggleBluetoothAbsoluteVolume(disabled: Boolean) {
        engineController.setBluetoothAbsoluteVolumeDisabled(disabled)
    }

    fun setMusicOnlyTrackingEnabled(enabled: Boolean) {
        repository.setMusicOnlyTracking(enabled)
        engineController.triggerImmediateSessionSync()
    }

    fun openNotificationAccessSettings() {
        MusicAppTracker.openNotificationAccessSettings(getApplication())
    }

    fun refreshNotificationAndSessions() {
        MusicAppTracker.isNotificationListenerEnabled(getApplication())
        engineController.triggerImmediateSessionSync()
        val s = uiState.value
        EqualizerNotificationHelper.updateOrCancelPersistentNotification(
            context = getApplication(),
            masterEnabled = s.masterEnabled,
            presetName = s.activePresetName,
            profileTitle = "",
            routeLabel = s.activeRoute.label,
            engineShortTitle = s.engineMode.shortTitle,
            musicSummary = when {
                s.engineMode == EngineMode.LEGACY -> "Universal (All Audio)"
                s.musicOnlyTrackingEnabled -> s.diagnostics.trackedMusicSummary
                else -> "All Audio Sessions"
            }
        )
    }

    fun setThemeMode(mode: String) {
        repository.setThemeMode(mode)
    }

    fun setAppLanguage(language: String) {
        val currentBanner = _statusBanner.value
        val app = getApplication<Application>()
        val isDefaultTipBanner = currentBanner != null && listOf("system", "en", "de").any { code ->
            com.audioeq.ui.l10n.L10n.localizedContext(app, code)
                .getString(R.string.banner_disable_system_eq_tip) == currentBanner
        }
        repository.setAppLanguage(language)
        if (isDefaultTipBanner) {
            _statusBanner.value = com.audioeq.ui.l10n.L10n
                .localizedContext(app, repository.appLanguage.value)
                .getString(R.string.banner_disable_system_eq_tip)
        }
        refreshNotificationAndSessions()
    }

    fun setUseKnobs(enabled: Boolean) {
        repository.setUseKnobs(enabled)
    }

    fun setStftFrameDurationMs(ms: Float) {
        repository.setStftFrameDurationMs(ms)
    }

    fun setSeedHex(hex: String, fromWallpaper: Boolean = false) {
        repository.setSeedHex(hex, fromWallpaper)
    }

    fun setGithubRepo(repoInput: String) {
        repository.setGithubRepo(repoInput)
        if (_githubUpdateState.value is GitHubUpdateState.RepoNotConfigured) {
            _githubUpdateState.value = GitHubUpdateState.Idle
        }
    }

    fun checkForGithubUpdates(repoOverride: String? = null) {
        val candidate = (repoOverride ?: repository.githubRepo.value).trim()
        val normalized = GitHubUpdateChecker.normalizeRepoSlug(candidate)
        if (normalized == null) {
            _githubUpdateState.value = GitHubUpdateState.RepoNotConfigured
            return
        }
        if (normalized != repository.githubRepo.value) {
            repository.setGithubRepo(normalized)
        }
        _githubUpdateState.value = GitHubUpdateState.Checking
        viewModelScope.launch(Dispatchers.IO) {
            val result = GitHubUpdateChecker.checkLatestRelease(
                repoSlug = normalized,
                currentVersion = com.audioeq.BuildConfig.VERSION_NAME
            )
            _githubUpdateState.value = result
        }
    }

    fun openSavePresetDialog() {
        _showSavePresetDialog.value = true
    }

    fun dismissSavePresetDialog() {
        _showSavePresetDialog.value = false
    }

    fun saveCustomPreset(name: String) {
        val s = uiState.value
        repository.saveNewCustomPreset(
            name = name,
            gainsDb = s.bands.map { it.gainDb },
            preampDb = s.preampDb,
            highPassHz = s.highPassHz
        )
        _showSavePresetDialog.value = false
    }

    /** Overwrites an existing custom preset with the current curve (no new preset is created). */
    fun overwriteCustomPreset(presetId: String, newName: String? = null) {
        val s = uiState.value
        val ok = repository.overwriteCustomPreset(
            presetId = presetId,
            name = newName,
            gainsDb = s.bands.map { it.gainDb },
            preampDb = s.preampDb,
            highPassHz = s.highPassHz
        )
        val name = repository.presets.value.firstOrNull { it.id == presetId }?.name ?: "preset"
        _statusBanner.value = if (ok) "Updated preset \"$name\"" else "Could not update preset"
        _showSavePresetDialog.value = false
    }

    fun exportSettings(uri: android.net.Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            _statusBanner.value = try {
                val json = repository.exportSettingsJson(com.audioeq.BuildConfig.VERSION_NAME)
                val out = getApplication<Application>().contentResolver.openOutputStream(uri, "wt")
                    ?: throw java.io.IOException("Cannot open file for writing")
                out.use { it.write(json.toByteArray(Charsets.UTF_8)) }
                "Settings exported"
            } catch (e: Exception) {
                "Export failed: ${e.message ?: e.javaClass.simpleName}"
            }
        }
    }

    /** Restores a backup and restarts the app so every component reloads the imported state. */
    fun importSettings(uri: android.net.Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val app = getApplication<Application>()
            try {
                val json = app.contentResolver.openInputStream(uri)?.use { input ->
                    // backups are a few KB; refuse anything absurdly large
                    val bytes = input.readBytes()
                    require(bytes.size <= 5 * 1024 * 1024) { "File is too large for a settings backup." }
                    String(bytes, Charsets.UTF_8)
                } ?: throw java.io.IOException("Cannot open file")
                val result = repository.importSettingsJson(json)
                val msg = "Imported ${result.customPresets} presets, " +
                    "${result.tableRows} profile entries, ${result.preferences} settings – restarting…"
                kotlinx.coroutines.withContext(Dispatchers.Main) {
                    android.widget.Toast.makeText(app, com.audioeq.ui.l10n.L10n.tr(app, msg), android.widget.Toast.LENGTH_LONG).show()
                }
                kotlinx.coroutines.delay(1200)
                restartApp(app)
            } catch (e: Exception) {
                _statusBanner.value = "Import failed: ${e.message ?: e.javaClass.simpleName}"
            }
        }
    }

    private fun restartApp(app: Application) {
        val launch = app.packageManager.getLaunchIntentForPackage(app.packageName) ?: return
        launch.addFlags(
            android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK
        )
        app.startActivity(launch)
        android.os.Process.killProcess(android.os.Process.myPid())
    }

    fun openCalibrationSheet() {
        _showCalibrationSheet.value = true
    }

    fun dismissCalibrationSheet() {
        _showCalibrationSheet.value = false
    }

    fun openSettingsSheet() {
        _showSettingsSheet.value = true
    }

    fun dismissSettingsSheet() {
        _showSettingsSheet.value = false
    }

    fun dismissBanner() {
        _statusBanner.value = null
    }

    fun attachExternalAudioSession(sessionId: Int) {
        engineController.attachExternalAudioSession(sessionId)
    }

    fun setMasterEnabled(enabled: Boolean) {
        toggleMaster(enabled)
    }

    fun selectPreset(id: String) {
        repository.presets.value.firstOrNull { it.id == id }?.let { selectPreset(it) }
    }

    fun deleteCustomPreset(presetId: String) {
        repository.deleteCustomPreset(presetId)
    }

    fun setEqEnabled(enabled: Boolean) {
        _isEqEnabled.value = enabled
    }

    fun setEditingRightChannel(isRight: Boolean) {
        _editingRightChannel.value = isRight
    }

    fun setIntensity(value: Float) {
        repository.setDeviceIntensity(value)
    }

    fun setTiltBassDb(value: Float) {
        updateTiltBassDb(value)
    }

    fun setTiltTrebleDb(value: Float) {
        updateTiltTrebleDb(value)
    }

    fun setIso226Enabled(enabled: Boolean) {
        toggleIso226(enabled)
    }

    fun setAbCompare(enabled: Boolean) {
        _isAbCompare.value = enabled
    }

    fun setShowSettingsSheet(show: Boolean) {
        _showSettingsSheet.value = show
    }

    fun setShowSavePresetDialog(show: Boolean) {
        _showSavePresetDialog.value = show
    }

    fun setShowCalibrationSheet(show: Boolean) {
        _showCalibrationSheet.value = show
    }

    fun dismissStatusBanner() {
        dismissBanner()
    }

    fun acknowledgeSystemEqWarning() {
        onboardingPrefs.edit().putBoolean(KEY_SYSTEM_EQ_WARNING_ACK, true).apply()
        _showSystemEqWarningDialog.value = false
    }

    override fun onCleared() {
        super.onCleared()
        if (!repository.masterEnabled.value) {
            engineController.release()
        }
        dspMonitor.release()
    }

    private data class Intermediate1A(
        val engineMode: EngineMode,
        val masterEnabled: Boolean,
        val activeRoute: OutputRoute,
        val activeDeviceKey: String
    )

    private data class Intermediate1B(
        val presets: List<EqPreset>,
        val profile: RouteMemoryProfile,
        val hearingCurve: PersonalHearingCurve,
        val enhancerConfig: EnhancerConfig,
        val customHeadphoneProfiles: List<HeadphoneProfile> = emptyList()
    )

    private data class Intermediate1C(
        val isEqEnabled: Boolean,
        val isAbCompare: Boolean,
        val editingRightChannel: Boolean,
        val intensity: Float
    )

    private data class Intermediate3A(
        val selectedMusicPackages: Set<String>,
        val compatibility10Band: Boolean,
        val transientMode: Boolean,
        val usbBitPerfectEnabled: Boolean,
        val legacyGlobalMixMode: LegacyGlobalMixMode
    )

    private data class Intermediate3B(
        val themeMode: String,
        val seedHex: String,
        val isSeedFromWallpaper: Boolean,
        val musicOnlyTrackingEnabled: Boolean,
        val useKnobs: Boolean
    )

    private data class Intermediate4A(
        val autoEqCatalog: List<IndexEntry>,
        val autoEqLoading: Boolean,
        val autoEqRateLimited: Boolean,
        val autoEqOffline: Boolean
    )

    private data class Intermediate4B(
        val speakerMeas31Db: List<Float>,
        val speakerCorrection31Db: List<Float>,
        val isCalibratingSpeaker: Boolean,
        val calibrationProgress: Float
    )

    private data class Intermediate4C(
        val autoEqIndex: List<AutoEqEntry>,
        val suggestedAutoEqEntry: AutoEqEntry?,
        val autoEqClipped: Boolean,
        val autoEqUseTenBandSliders: Boolean
    )

    private data class Intermediate5A(
        val calibrationStatusText: String,
        val showSavePresetDialog: Boolean,
        val showRootWarningDialog: Boolean,
        val showSystemEqWarningDialog: Boolean
    )

    private data class Intermediate5B(
        val showCalibrationSheet: Boolean,
        val showSettingsSheet: Boolean,
        val statusBannerMessage: String?,
        val githubRepo: String,
        val githubUpdateState: GitHubUpdateState
    )

    private data class PartialUiState1(
        val engineMode: EngineMode,
        val masterEnabled: Boolean,
        val activeRoute: OutputRoute,
        val activeDeviceKey: String,
        val presets: List<EqPreset>,
        val profile: RouteMemoryProfile,
        val bands: List<EqBand>,
        val rightBands: List<EqBand>,
        val hearingCurve: PersonalHearingCurve,
        val enhancerConfig: EnhancerConfig,
        val isEqEnabled: Boolean,
        val isAbCompare: Boolean,
        val editingRightChannel: Boolean,
        val intensity: Float,
        val customHeadphoneProfiles: List<HeadphoneProfile> = emptyList()
    )

    private data class PartialUiState2(
        val diagnostics: DeviceDiagnostics,
        val liveSpectrum31: List<Float>,
        val gainReduction6: List<Float>,
        val shizukuState: ShizukuState,
        val shizukuPrivilege: String
    )

    private data class PartialUiState3(
        val selectedMusicPackages: Set<String>,
        val compatibility10Band: Boolean,
        val transientMode: Boolean,
        val usbBitPerfectEnabled: Boolean,
        val legacyGlobalMixMode: LegacyGlobalMixMode,
        val musicOnlyTrackingEnabled: Boolean,
        val themeMode: String,
        val seedHex: String,
        val isSeedFromWallpaper: Boolean,
        val useKnobs: Boolean,
        val stftFrameDurationMs: Float = 40.0f,
        val appLanguage: String = "system"
    )

    private data class PartialUiState4(
        val autoEqCatalog: List<IndexEntry>,
        val autoEqLoading: Boolean,
        val autoEqRateLimited: Boolean,
        val autoEqOffline: Boolean,
        val speakerMeas31Db: List<Float>,
        val speakerCorrection31Db: List<Float>,
        val isCalibratingSpeaker: Boolean,
        val calibrationProgress: Float,
        val autoEqIndex: List<AutoEqEntry>,
        val suggestedAutoEqEntry: AutoEqEntry?,
        val autoEqClipped: Boolean,
        val autoEqUseTenBandSliders: Boolean
    )

    private data class PartialUiState5(
        val calibrationStatusText: String,
        val showSavePresetDialog: Boolean,
        val showRootWarningDialog: Boolean,
        val showSystemEqWarningDialog: Boolean,
        val showCalibrationSheet: Boolean,
        val showSettingsSheet: Boolean,
        val statusBannerMessage: String?,
        val githubRepo: String,
        val githubUpdateState: GitHubUpdateState
    )
}
