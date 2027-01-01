package com.audioeq

import android.content.Context
import android.view.Surface
import androidx.test.core.app.ApplicationProvider
import com.audioeq.audio.HyperOsSpeakerBalanceHook
import com.audioeq.audio.HyperOsSpeakerBalanceHook.Config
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
        assertTrue(defaultCfg.autoRotate)
        assertFalse(defaultCfg.swapChannels)
        assertEquals(1.0f, defaultCfg.deltaScale, 0.001f)

        assertFalse(HyperOsSpeakerBalanceHook.isActiveFor(sessionEnabled = true, isSpeakerRoute = true))

        HyperOsSpeakerBalanceHook.updateConfig(context) { it.copy(enabled = true) }
        assertTrue(HyperOsSpeakerBalanceHook.isActiveFor(sessionEnabled = true, isSpeakerRoute = true))
        assertFalse(HyperOsSpeakerBalanceHook.isActiveFor(sessionEnabled = true, isSpeakerRoute = false))
        assertFalse(HyperOsSpeakerBalanceHook.isActiveFor(sessionEnabled = false, isSpeakerRoute = true))
    }

    @Test
    fun `xiaomi sound curve boosts bottom speaker without cutting earpiece`() {
        val cutoffs = floatArrayOf(47f, 2250f, 5813f, 19688f)
        val baseL = floatArrayOf(2.0f, 0.0f, -1.0f, 1.5f)
        val baseR = floatArrayOf(2.0f, 0.0f, -1.0f, 1.5f)

        val (outL, outR) = HyperOsSpeakerBalanceHook.computePerChannelPreEqGains(
            bandCutoffs = cutoffs,
            baseLeftBands = baseL,
            baseRightBands = baseR,
            config = Config(enabled = true),
            rotation = Surface.ROTATION_0
        )

        assertEquals(2.0f, outL[0], 0.01f)
        assertEquals(0.0f, outL[1], 0.01f)
        assertEquals(-1.0f, outL[2], 0.01f)
        assertEquals(1.5f, outL[3], 0.01f)

        assertEquals(2.0f + 0.44f, outR[0], 0.01f)
        assertEquals(6.47f, outR[1], 0.01f)
        assertEquals(-1.0f + 8.81f, outR[2], 0.01f)
        assertEquals(1.5f, outR[3], 0.01f)

        val (scaledSwapL, scaledSwapR) = HyperOsSpeakerBalanceHook.computePerChannelPreEqGains(
            bandCutoffs = cutoffs,
            baseLeftBands = baseL,
            baseRightBands = baseR,
            config = Config(
                enabled = true,
                swapChannels = true,
                deltaScale = 0.5f
            ),
            rotation = Surface.ROTATION_0
        )

        assertEquals(-1.0f + (8.81f * 0.5f), scaledSwapL[2], 0.01f)
        assertEquals(-1.0f, scaledSwapR[2], 0.01f)
    }

    @Test
    fun `rotation 90 uses landscape curve and 270 flips channel without cutting earpiece`() {
        val cutoffs = floatArrayOf(469f, 3000f, 4688f, 5813f)
        val baseL = floatArrayOf(0f, 0f, 0f, 0f)
        val baseR = floatArrayOf(0f, 0f, 0f, 0f)

        val (rot90L, rot90R) = HyperOsSpeakerBalanceHook.computePerChannelPreEqGains(
            bandCutoffs = cutoffs,
            baseLeftBands = baseL,
            baseRightBands = baseR,
            config = Config(enabled = true, autoRotate = true),
            rotation = Surface.ROTATION_90
        )

        assertEquals(0.0f, rot90L[0], 0.01f)
        assertEquals(0.0f, rot90L[2], 0.01f)
        assertEquals(4.63f, rot90R[0], 0.01f)
        assertEquals(4.89f, rot90R[1], 0.01f)
        assertEquals(6.93f, rot90R[2], 0.01f)
        assertEquals(8.81f, rot90R[3], 0.01f)

        val (rot270L, rot270R) = HyperOsSpeakerBalanceHook.computePerChannelPreEqGains(
            bandCutoffs = cutoffs,
            baseLeftBands = baseL,
            baseRightBands = baseR,
            config = Config(enabled = true, autoRotate = true),
            rotation = Surface.ROTATION_270
        )

        assertEquals(4.63f, rot270L[0], 0.01f)
        assertEquals(4.89f, rot270L[1], 0.01f)
        assertEquals(6.93f, rot270L[2], 0.01f)
        assertEquals(8.81f, rot270L[3], 0.01f)
        assertEquals(0.0f, rot270R[0], 0.01f)
        assertEquals(0.0f, rot270R[3], 0.01f)

        val (lockedL, lockedR) = HyperOsSpeakerBalanceHook.computePerChannelPreEqGains(
            bandCutoffs = cutoffs,
            baseLeftBands = baseL,
            baseRightBands = baseR,
            config = Config(enabled = true, autoRotate = false),
            rotation = Surface.ROTATION_270
        )
        assertEquals(0.0f, lockedL[0], 0.01f)
        assertEquals(3.20f, lockedR[0], 0.01f)
        assertEquals(8.24f, lockedR[2], 0.01f)
    }

    @Test
    fun `safe input gain preserves engine gain without cutting earpiece`() {
        val (flatL, flatR) = HyperOsSpeakerBalanceHook.computeSafeInputGains(
            baseLeftInputGain = 0f,
            baseRightInputGain = 0f,
            config = Config(enabled = true, deltaScale = 1.0f)
        )
        assertEquals(0.0f, flatL, 0.01f)
        assertEquals(0.0f, flatR, 0.01f)

        val (balancedL, balancedR) = HyperOsSpeakerBalanceHook.computeSafeInputGains(
            baseLeftInputGain = 1.0f,
            baseRightInputGain = -1.0f,
            config = Config(enabled = true, deltaScale = 1.0f)
        )
        assertEquals(1.0f, balancedL, 0.01f)
        assertEquals(-1.0f, balancedR, 0.01f)

        val (clampedL, clampedR) = HyperOsSpeakerBalanceHook.computeSafeInputGains(
            baseLeftInputGain = 8.0f,
            baseRightInputGain = -15.0f,
            config = Config(enabled = true, deltaScale = 1.0f)
        )
        assertEquals(6.0f, clampedL, 0.01f)
        assertEquals(-12.0f, clampedR, 0.01f)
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
                autoRotate = false,
                swapChannels = true,
                deltaScale = 0.75f
            )
        }
        assertEquals(1, callbackCount)

        HyperOsSpeakerBalanceHook.detachEngineCallback(owner)
        HyperOsSpeakerBalanceHook.updateConfig(context) { it.copy(deltaScale = 0.65f) }
        assertEquals(1, callbackCount)

        val savedPrefs = context.getSharedPreferences("hyperos_speaker_balance_hook", Context.MODE_PRIVATE)
        assertTrue(savedPrefs.getBoolean("speaker_balance_enabled", false))
        assertFalse(savedPrefs.getBoolean("speaker_balance_auto_rotate", true))
        assertTrue(savedPrefs.getBoolean("speaker_balance_swap_lr", false))
        assertEquals(0.65f, savedPrefs.getFloat("speaker_balance_delta_scale", 0f), 0.001f)
    }

    @Test
    fun `live engine status and peak boost preview track route and active state`() {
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

        val preview0 = HyperOsSpeakerBalanceHook.formatPeakBoostPreview(
            Config(enabled = true, autoRotate = true),
            rotation = Surface.ROTATION_0
        )
        assertTrue(preview0.contains("+8.8 dB R"))
        assertTrue(preview0.contains("5.8 kHz"))
        assertTrue(preview0.contains("L untouched"))

        val preview270 = HyperOsSpeakerBalanceHook.formatPeakBoostPreview(
            Config(enabled = true, autoRotate = true),
            rotation = Surface.ROTATION_270
        )
        assertTrue(preview270.contains("+8.8 dB L"))
        assertTrue(preview270.contains("R untouched"))
    }
}
