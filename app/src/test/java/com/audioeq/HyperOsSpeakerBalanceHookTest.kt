package com.audioeq

import android.content.Context
import android.view.Surface
import androidx.test.core.app.ApplicationProvider
import com.audioeq.audio.HyperOsSpeakerBalanceHook
import com.audioeq.audio.HyperOsSpeakerBalanceHook.Config
import com.audioeq.audio.HyperOsSpeakerBalanceHook.Mode
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [36])
class HyperOsSpeakerBalanceHookTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    @Before
    fun setUp() {
        HyperOsSpeakerBalanceHook.resetForTesting(context)
    }

    @After
    fun tearDown() {
        HyperOsSpeakerBalanceHook.resetForTesting(null)
    }

    @Test
    fun `hook stays inactive by default and resets cleanly off speaker route`() {
        val defaultCfg = HyperOsSpeakerBalanceHook.config.value
        assertFalse(defaultCfg.enabled)
        assertEquals(Mode.DOLBY_MINUS_MISOUND, defaultCfg.mode)
        assertFalse(defaultCfg.swapChannels)
        assertTrue(defaultCfg.autoRotate)
        assertEquals(1.0f, defaultCfg.deltaScale, 0.001f)

        assertFalse(HyperOsSpeakerBalanceHook.isActiveFor(sessionEnabled = true, isSpeakerRoute = true))

        HyperOsSpeakerBalanceHook.updateConfig(context) { it.copy(enabled = true) }
        assertTrue(HyperOsSpeakerBalanceHook.isActiveFor(sessionEnabled = true, isSpeakerRoute = true))
        assertFalse(HyperOsSpeakerBalanceHook.isActiveFor(sessionEnabled = true, isSpeakerRoute = false))
        assertFalse(HyperOsSpeakerBalanceHook.isActiveFor(sessionEnabled = false, isSpeakerRoute = true))
    }

    @Test
    fun `dolby minus misound curve applies subtractive only attenuation with swap and scale`() {
        val cutoffs = floatArrayOf(47f, 2250f, 5813f, 19688f)
        val baseL = floatArrayOf(2.0f, 0.0f, -1.0f, 1.5f)
        val baseR = floatArrayOf(2.0f, 0.0f, -1.0f, 1.5f)

        val (outL, outR) = HyperOsSpeakerBalanceHook.computePerChannelPreEqGains(
            bandCutoffs = cutoffs,
            baseLeftBands = baseL,
            baseRightBands = baseR,
            rotation = Surface.ROTATION_0,
            config = Config(enabled = true, mode = Mode.DOLBY_MINUS_MISOUND)
        )

        assertEquals(2.0f - 0.44f, outL[0], 0.01f)
        assertEquals(-6.47f, outL[1], 0.01f)
        assertEquals(-1.0f - 8.81f, outL[2], 0.01f)
        assertEquals(1.5f, outL[3], 0.01f)

        assertEquals(2.0f, outR[0], 0.01f)
        assertEquals(0.0f, outR[1], 0.01f)
        assertEquals(-1.0f, outR[2], 0.01f)
        assertEquals(1.5f, outR[3], 0.01f)

        val (scaledSwapL, scaledSwapR) = HyperOsSpeakerBalanceHook.computePerChannelPreEqGains(
            bandCutoffs = cutoffs,
            baseLeftBands = baseL,
            baseRightBands = baseR,
            rotation = Surface.ROTATION_0,
            config = Config(
                enabled = true,
                mode = Mode.DOLBY_MINUS_MISOUND,
                swapChannels = true,
                deltaScale = 0.5f
            )
        )

        assertEquals(-1.0f, scaledSwapL[2], 0.01f)
        assertEquals(-1.0f - (8.81f * 0.5f), scaledSwapR[2], 0.01f)
    }

    @Test
    fun `dolby only mode switches profiles by display rotation when auto rotate enabled`() {
        val cutoffs = floatArrayOf(469f, 9000f)
        val flat = floatArrayOf(0f, 0f)

        val (rot0L, rot0R) = HyperOsSpeakerBalanceHook.computePerChannelPreEqGains(
            bandCutoffs = cutoffs,
            baseLeftBands = flat,
            baseRightBands = flat,
            rotation = Surface.ROTATION_0,
            config = Config(enabled = true, mode = Mode.DOLBY_ONLY, autoRotate = true)
        )
        assertEquals(0f, rot0L[0], 0.01f)
        assertEquals(-1.62f, rot0R[0], 0.01f)
        assertEquals(-1.25f, rot0L[1], 0.01f)
        assertEquals(0f, rot0R[1], 0.01f)

        val (rot270L, rot270R) = HyperOsSpeakerBalanceHook.computePerChannelPreEqGains(
            bandCutoffs = cutoffs,
            baseLeftBands = flat,
            baseRightBands = flat,
            rotation = Surface.ROTATION_270,
            config = Config(enabled = true, mode = Mode.DOLBY_ONLY, autoRotate = true)
        )
        assertEquals(0f, rot270L[1], 0.01f)
        assertEquals(-6.94f, rot270R[1], 0.01f)

        val (lockedL, lockedR) = HyperOsSpeakerBalanceHook.computePerChannelPreEqGains(
            bandCutoffs = cutoffs,
            baseLeftBands = flat,
            baseRightBands = flat,
            rotation = Surface.ROTATION_270,
            config = Config(enabled = true, mode = Mode.DOLBY_ONLY, autoRotate = false)
        )
        assertEquals(rot0L[1], lockedL[1], 0.01f)
        assertEquals(rot0R[1], lockedR[1], 0.01f)
    }

    @Test
    fun `safe input gain prevents double headroom subtraction and preserves balance`() {
        val flat = floatArrayOf(0f, 0f)
        val (flatL, flatR) = HyperOsSpeakerBalanceHook.computeSafeInputGains(
            baseLeftBands = flat,
            baseRightBands = flat,
            baseLeftInputGain = 0f,
            baseRightInputGain = 0f
        )
        assertEquals(-1.5f, flatL, 0.01f)
        assertEquals(-1.5f, flatR, 0.01f)

        val boosted = floatArrayOf(5.0f, 2.0f)
        val (noPreL, noPreR) = HyperOsSpeakerBalanceHook.computeSafeInputGains(
            baseLeftBands = boosted,
            baseRightBands = boosted,
            baseLeftInputGain = 0f,
            baseRightInputGain = 0f
        )
        assertEquals(-6.5f, noPreL, 0.01f)
        assertEquals(-6.5f, noPreR, 0.01f)

        val (alreadyPreampL, alreadyPreampR) = HyperOsSpeakerBalanceHook.computeSafeInputGains(
            baseLeftBands = boosted,
            baseRightBands = boosted,
            baseLeftInputGain = -5.0f,
            baseRightInputGain = -5.0f
        )
        assertEquals(-6.5f, alreadyPreampL, 0.01f)
        assertEquals(-6.5f, alreadyPreampR, 0.01f)

        val (balancedL, balancedR) = HyperOsSpeakerBalanceHook.computeSafeInputGains(
            baseLeftBands = flat,
            baseRightBands = flat,
            baseLeftInputGain = 0f,
            baseRightInputGain = -2.0f
        )
        assertEquals(-1.5f, balancedL, 0.01f)
        assertEquals(-3.5f, balancedR, 0.01f)
    }

    @Test
    fun `config persists and engine callback triggers and detaches cleanly`() {
        var callbackCount = 0
        val owner = Any()
        HyperOsSpeakerBalanceHook.attachEngineCallback(owner, context) {
            callbackCount++
        }

        HyperOsSpeakerBalanceHook.updateConfig(context) {
            it.copy(
                enabled = true,
                mode = Mode.DOLBY_ONLY,
                swapChannels = true,
                autoRotate = false,
                deltaScale = 0.75f
            )
        }
        assertEquals(1, callbackCount)

        HyperOsSpeakerBalanceHook.detachEngineCallback(owner)
        HyperOsSpeakerBalanceHook.updateConfig(context) { it.copy(deltaScale = 0.65f) }
        assertEquals(1, callbackCount)

        val savedPrefs = context.getSharedPreferences("hyperos_speaker_balance_hook", Context.MODE_PRIVATE)
        assertTrue(savedPrefs.getBoolean("speaker_balance_enabled", false))
        assertEquals(Mode.DOLBY_ONLY.id, savedPrefs.getString("speaker_balance_mode", null))
        assertTrue(savedPrefs.getBoolean("speaker_balance_swap_lr", false))
        assertFalse(savedPrefs.getBoolean("speaker_balance_auto_rotate", true))
        assertEquals(0.65f, savedPrefs.getFloat("speaker_balance_delta_scale", 0f), 0.001f)
    }

    @Test
    fun `live engine status and peak preview track route and active state`() {
        assertEquals("Waiting for audio engine", HyperOsSpeakerBalanceHook.lastEngineStatus.value)

        HyperOsSpeakerBalanceHook.updateConfig(context) { it.copy(enabled = true) }
        HyperOsSpeakerBalanceHook.updateSpeakerRouteState(isSpeakerRoute = false)
        assertEquals("Bypassed (non-speaker route)", HyperOsSpeakerBalanceHook.lastEngineStatus.value)

        HyperOsSpeakerBalanceHook.updateSpeakerRouteState(isSpeakerRoute = true)
        HyperOsSpeakerBalanceHook.noteNoDpSession(hasNativeEq = true)
        assertEquals(
            "Legacy 5-band FX active (requires DynamicsProcessing)",
            HyperOsSpeakerBalanceHook.lastEngineStatus.value
        )

        HyperOsSpeakerBalanceHook.noteEngineInactive("Master EQ is turned off")
        assertEquals("Master EQ is turned off", HyperOsSpeakerBalanceHook.lastEngineStatus.value)

        val preview = HyperOsSpeakerBalanceHook.formatPeakCutPreview(
            Config(enabled = true, mode = Mode.DOLBY_MINUS_MISOUND),
            Surface.ROTATION_0
        )
        assertTrue(preview.contains("-8.8 dB L"))
        assertTrue(preview.contains("5.8 kHz"))
    }
}
