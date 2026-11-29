package com.audioeq

import com.audioeq.audio.AudioProfile
import com.audioeq.audio.AutoEq
import com.audioeq.audio.AutoEqManager
import com.audioeq.audio.Dsp
import com.audioeq.audio.DspV4Engine
import com.audioeq.audio.EnhancerConfig
import com.audioeq.audio.EnhancerDsp
import com.audioeq.audio.Enhancers
import com.audioeq.audio.MasterEqEngine
import com.audioeq.audio.MidSideProcessor
import com.audioeq.model.EqConstants
import com.audioeq.model.EqMode
import com.audioeq.model.HeadphoneProfile
import com.audioeq.model.OutputRoute
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class AudioEqUnitTest {

    @Test
    fun verifyAllModeBandCountsAndMonotonicFrequencies() {
        for (mode in EqMode.entries) {
            val freqs = EqConstants.frequenciesForMode(mode)
            assertEquals("Band count mismatch for $mode", mode.bandCount, freqs.size)
            for (i in 0 until freqs.size - 1) {
                assertTrue(
                    "Frequencies must be strictly increasing in $mode",
                    freqs[i] < freqs[i + 1]
                )
            }
        }
    }

    @Test
    fun verifyResampleCurvePreservesFlatAndEndpoints() {
        val flat10 = List(10) { 0f }
        val resampled64 = EqConstants.resampleCurve(
            EqConstants.FREQ_10_BAND,
            flat10,
            EqConstants.FREQ_64_BAND
        )
        assertEquals(64, resampled64.size)
        assertTrue(resampled64.all { abs(it) < 0.001f })

        val ramp10 = List(10) { idx -> -6f + idx * 1.5f }
        val resampled32 = EqConstants.resampleCurve(
            EqConstants.FREQ_10_BAND,
            ramp10,
            EqConstants.FREQ_32_BAND
        )
        assertEquals(32, resampled32.size)
        assertTrue(resampled32.first() <= resampled32.last())
    }

    @Test
    fun verifyNineSpecificationPresetsAndExactGains() {
        val presets = EqConstants.BUILT_IN_PRESETS
        assertEquals(9, presets.size)
        val expectedIds = listOf(
            "flat", "rock", "jazz", "pop", "classical",
            "hip_hop", "blues", "electronic", "metal"
        )
        assertEquals(expectedIds, presets.map { it.id })

        val rock = presets.first { it.id == "rock" }
        assertEquals(
            listOf(4.0f, 1.0f, -2.0f, -0.25f, 0.0f, -2.0f, 0.0f, -2.0f, 0.5f, 4.0f),
            rock.gainsDb
        )

        val classical = presets.first { it.id == "classical" }
        assertEquals(
            listOf(0.0f, 0.0f, 0.0f, 0.0f, 0.5f, 3.0f, 1.0f, 6.0f, 2.0f, 6.0f),
            classical.gainsDb
        )

        val metal = presets.first { it.id == "metal" }
        assertEquals(
            listOf(2.0f, 0.0f, 0.0f, -1.25f, -1.0f, -4.0f, 0.0f, 0.0f, 0.0f, 0.0f),
            metal.gainsDb
        )
    }

    @Test
    fun verifyEndpointSpecificProfileAdaptationAcrossRoutes() {
        val dynSpk = EnhancerDsp.resolveEndpointSpec(AudioProfile.DYNAMIC, OutputRoute.SPEAKER)
        assertTrue(dynSpk.virtualBassAuto)
        assertEquals(240, dynSpk.peakQ8)
        assertEquals(24, dynSpk.volmaxQ4)
        assertEquals(5, dynSpk.deAmount)
        assertTrue(dynSpk.virtualizerEnabled)

        val dynHp = EnhancerDsp.resolveEndpointSpec(AudioProfile.DYNAMIC, OutputRoute.HEADPHONES)
        assertFalse(dynHp.virtualBassAuto)
        assertEquals(256, dynHp.peakQ8)
        assertEquals(38, dynHp.volmaxQ4)
        assertTrue(dynHp.virtualizerEnabled)

        val dynBt = EnhancerDsp.resolveEndpointSpec(AudioProfile.DYNAMIC, OutputRoute.BLUETOOTH)
        assertFalse(dynBt.virtualBassAuto)
        assertTrue(dynBt.deEnabled)
        assertEquals(5, dynBt.deAmount)
        assertTrue(dynBt.virtualizerEnabled)
        assertEquals(256, dynBt.peakQ8)
        assertEquals(38, dynBt.volmaxQ4)

        val vidSpk = EnhancerDsp.resolveEndpointSpec(AudioProfile.VIDEO, OutputRoute.SPEAKER)
        assertTrue(vidSpk.virtualBassAuto)
        assertEquals(8, vidSpk.deAmount)
        assertEquals(241, vidSpk.peakQ8)
        assertEquals(40, vidSpk.volmaxQ4)
        assertTrue(vidSpk.virtualizerEnabled)

        val vidHp = EnhancerDsp.resolveEndpointSpec(AudioProfile.VIDEO, OutputRoute.HEADPHONES)
        assertFalse(vidHp.virtualBassAuto)
        assertEquals(8, vidHp.deAmount)
        assertEquals(256, vidHp.peakQ8)
        assertEquals(48, vidHp.volmaxQ4)
        assertEquals(2.2f, vidHp.volmaxMakeupDb, 0.001f)
        assertTrue(vidHp.virtualizerEnabled)

        val vidBt = EnhancerDsp.resolveEndpointSpec(AudioProfile.VIDEO, OutputRoute.BLUETOOTH)
        assertTrue(vidBt.deEnabled)
        assertEquals(8, vidBt.deAmount)
        assertTrue(vidBt.virtualizerEnabled)
        assertTrue(vidBt.virtualizerWidth >= 0.6f)

        val musSpk = EnhancerDsp.resolveEndpointSpec(AudioProfile.MUSIC, OutputRoute.SPEAKER)
        assertTrue(musSpk.virtualBassAuto)
        assertEquals(34, musSpk.volmaxQ4)
        assertEquals(241, musSpk.peakQ8)

        val voiceBt = EnhancerDsp.resolveEndpointSpec(AudioProfile.VOICE, OutputRoute.BLUETOOTH)
        assertTrue(voiceBt.deEnabled)
        assertEquals(11, voiceBt.deAmount)
        assertFalse(voiceBt.virtualizerEnabled)
    }

    @Test
    fun verifyDeepBassZeroHzLowShelfVersusNormal47HzPeaking() {
        assertEquals(47, EnhancerDsp.IEQ_FREQS_20[0])
        assertEquals(0, EnhancerDsp.IEQ_FREQS_20_DEEP_BASS[0])
        for (i in 1..9) {
            assertEquals(EnhancerDsp.IEQ_FREQS_20[i - 1], EnhancerDsp.IEQ_FREQS_20_DEEP_BASS[i])
        }
        for (i in 10..19) {
            assertEquals(EnhancerDsp.IEQ_FREQS_20[i], EnhancerDsp.IEQ_FREQS_20_DEEP_BASS[i])
        }

        val normal47 = EnhancerDsp.computeNormal47HzPeaking31(gainDb = 4.5, sampleRate = 48000.0)
        val deepBass = EnhancerDsp.computeDeepBassCurve31(
            config = EnhancerConfig(deepBassEnabled = true, bassEnabled = true, bassBoostDb = 4.5f),
            sampleRate = 48000.0
        )
        assertTrue(
            "Deep Bass 0 Hz DC Low-Shelf must preserve higher 20 Hz sub-bass than Normal 47 Hz Peaking filter",
            deepBass[0] > normal47[0] + 1.5
        )
    }

    @Test
    fun verify10To20BandLogarithmicInterpolationAndQ4Registers() {
        val rock10 = EqConstants.BUILT_IN_PRESETS.first { it.id == "rock" }.gainsDb
            .map { it.toDouble() }
            .toDoubleArray()
        val interp20 = EnhancerDsp.interpolate10To20Logarithmic(rock10, deepBass = false)
        assertEquals(20, interp20.size)
        val q4 = EnhancerDsp.toQ4RegisterValues(interp20)
        assertEquals(20, q4.size)
        assertEquals(64, q4.last())
    }

    @Test
    fun verifyAutoEqAppliesAccuratelyAcrossEarphonesEarbudsAndHeadphones() {
        val categories = EqConstants.BUILT_IN_HEADPHONE_PROFILES.map { it.earphoneCategory }.toSet()
        assertTrue(categories.contains("Earphones"))
        assertTrue(categories.contains("Earbuds"))
        assertTrue(categories.contains("Headphones"))

        val hd650 = EqConstants.BUILT_IN_HEADPHONE_PROFILES.find { it.id == "hd650" }
        assertTrue("HD 650 profile must exist in built-ins", hd650 != null)
        val hd650Curve = Dsp.computeHeadphoneCorrection31(
            profile = hd650,
            strength = 0.8,
            fullRange = false,
            tiltBassDb = 0.0,
            tiltTrebleDb = 0.0
        )
        assertEquals(31, hd650Curve.size)
        assertTrue("HD 650 correction must apply non-zero gains", hd650Curve.any { abs(it) > 0.5 })

        val blessing3 = EqConstants.BUILT_IN_HEADPHONE_PROFILES.find { it.id == "blessing_3" }
        assertTrue("Moondrop Blessing 3 earphone profile must exist", blessing3 != null)
        val blessingCurve = Dsp.computeHeadphoneCorrection31(blessing3, strength = 1.0)
        assertEquals(31, blessingCurve.size)
        assertTrue("Earphone correction must apply non-zero gains", blessingCurve.any { abs(it) > 0.5 })

        val airpodsPro2 = EqConstants.BUILT_IN_HEADPHONE_PROFILES.find { it.id == "airpods_pro_2" }
        assertTrue("AirPods Pro 2 earbud profile must exist", airpodsPro2 != null)
        val airpodsCurve = Dsp.computeHeadphoneCorrection31(airpodsPro2, strength = 1.0)
        assertEquals(31, airpodsCurve.size)
        assertTrue("Earbud correction must apply non-zero gains", airpodsCurve.any { abs(it) > 0.5 })

        val geqProfile = HeadphoneProfile(
            id = "custom_geq",
            name = "Custom GraphicEQ",
            source = "AutoEq",
            rig = "HMS II.3",
            peqFilters = emptyList(),
            graphicPoints = listOf(
                20.0 to 3.0,
                100.0 to 2.5,
                1000.0 to 0.0,
                3000.0 to 4.0,
                10000.0 to 1.5
            ),
            correction31Db = List(31) { 0f }
        )
        val geqCurve = Dsp.computeHeadphoneCorrection31(geqProfile, strength = 1.0)
        assertEquals(31, geqCurve.size)
        assertTrue("GraphicEQ profile must produce non-zero correction", geqCurve.any { abs(it) > 0.5 })
    }

    @Test
    fun verifySubwooferCrossoverAndCoreParameters() {
        val lowLpfCfg = EnhancerConfig(
            subwooferEnabled = true,
            subwooferIntensity = 1.0f,
            subwooferSubOctaveMix = 0.35f,
            subwooferAutoLoudness = true,
            subwooferCrossoverHz = 55.0f
        )
        val highLpfCfg = lowLpfCfg.copy(
            subwooferCrossoverHz = 120.0f
        )
        val lowCurve = EnhancerDsp.computeSubwooferCurve31(lowLpfCfg)
        val highCurve = EnhancerDsp.computeSubwooferCurve31(highLpfCfg)

        assertTrue("40 Hz port peak must deliver strong sub-bass lift within +10.2 dB ceiling", lowCurve[3] in 6.0..10.2)
        assertTrue("120 Hz Low-Pass Crossover must boost 80-125 Hz more than 55 Hz crossover", highCurve[6] > lowCurve[6] + 1.5)
        assertTrue("120 Hz Low-Pass Crossover must boost 100 Hz more than 55 Hz crossover", highCurve[7] > lowCurve[7] + 1.5)
    }

    @Test
    fun verifyMidSideProcessorProcessesPcmCleanly() {
        val processor = MidSideProcessor(48000)
        processor.updateParameters(
            width = 1.35f,
            vocalBoost = 0.4f,
            sampleRate = 48000
        )

        val pcm = ShortArray(256) { idx ->
            if (idx % 2 == 0) 8000.toShort() else (-6000).toShort()
        }
        processor.processInterleavedPcm16(pcm, pcm.size)
        assertTrue("Processed PCM must contain non-zero samples", pcm.any { it.toInt() != 0 })
    }

    @Test
    fun verifyAutoEqRbjBiquadTaperAndParsers() {
        val peqText = """
            Preamp: -5.4 dB
            Filter 1: ON LSC Fc 105 Hz Gain 5.8 dB Q 0.70
            Filter 2: ON PK Fc 1850 Hz Gain 2.4 dB Q 1.41
            Filter 3: ON HSC Fc 9500 Hz Gain -2.2 dB Q 0.71
        """.trimIndent()
        val parsed = AutoEqManager.parseParametricEq(peqText)
        assertEquals(-5.4, parsed.preamp, 0.001)
        assertEquals(3, parsed.filters.size)
        assertEquals("LSC", parsed.filters[0].type)
        assertEquals("PK", parsed.filters[1].type)
        assertEquals("HSC", parsed.filters[2].type)

        val autoProfile = com.audioeq.audio.AutoEqParser.parseParametric(peqText)
        assertEquals(-5.4, autoProfile.preampDb, 0.001)
        assertEquals(3, autoProfile.filters.size)
        val dpBands = com.audioeq.audio.AutoEqMapper.toDynamicsBands(autoProfile)
        assertEquals(31, dpBands.size)
        assertTrue(com.audioeq.audio.AutoEqMapper.safePreampDb(autoProfile) <= -5.4)

        val fixedText = """
            Preamp: -4.2 dB
            Filter 1: ON PK Fc 31 Hz Gain 4.0 dB Q 1.41
            Filter 2: ON PK Fc 62 Hz Gain 3.0 dB Q 1.41
            Filter 3: ON PK Fc 125 Hz Gain 1.5 dB Q 1.41
            Filter 4: ON PK Fc 250 Hz Gain -1.0 dB Q 1.41
            Filter 5: ON PK Fc 500 Hz Gain 0.0 dB Q 1.41
            Filter 6: ON PK Fc 1000 Hz Gain 1.0 dB Q 1.41
            Filter 7: ON PK Fc 2000 Hz Gain 2.0 dB Q 1.41
            Filter 8: ON PK Fc 4000 Hz Gain 2.5 dB Q 1.41
            Filter 9: ON PK Fc 8000 Hz Gain -1.5 dB Q 1.41
            Filter 10: ON PK Fc 16000 Hz Gain 1.0 dB Q 1.41
        """.trimIndent()
        val fixedProf = com.audioeq.audio.AutoEqParser.parseParametric(fixedText)
        val tenBand = com.audioeq.audio.AutoEqMapper.fixedBandToTenBand(fixedProf)
        assertEquals(10, tenBand.gainsDb.size)
        assertEquals(4.0, tenBand.gainsDb[0], 0.001)
        assertFalse(tenBand.clipped)
    }

    @Test
    fun verifyDspV4EngineAndEnhancersSection15And17() {
        val gains = FloatArray(10) { idx -> if (idx < 3) 6.0f else 1.5f }
        val qs = FloatArray(10) { 1.41f }
        val autoPreamp = DspV4Engine.computeAutoPreamp(
            bandFreqs = DspV4Engine.STANDARD_10_BAND_HZ,
            bandGains = gains,
            bandQs = qs,
            bassGainDb = 4.0f,
            extraCeilingDb = -1.0f
        )
        assertTrue("Auto preamp should be negative to prevent clipping", autoPreamp < -5.0f)

        val (dlgL, dlgR) = Enhancers.computeDialoguePreEqOffsets(
            bandFreqs = DspV4Engine.STANDARD_10_BAND_HZ,
            enabled = true,
            amount = 0.8f,
            virtualizerStrength = 500
        )
        assertEquals(10, dlgL.size)
        assertEquals(10, dlgR.size)
        assertTrue("1-4 kHz speech band should be boosted", dlgL[6] > 1.5f)
    }

    @Test
    fun verifyBassEnhancerScalesCleanlyAndNeverSuppressesMidsOrTreble() {
        val maxBassCfg = EnhancerConfig(
            bassEnabled = true,
            bassBoostDb = 6.0f,
            virtualBassEnabled = true,
            virtualBassStrength = 0.6f
        )
        val bass31 = EnhancerDsp.computeBassEnhancer31(maxBassCfg)
        assertEquals(31, bass31.size)
        assertTrue("Bass Enhancer 31-band curve must stay within safe bounds", bass31.all { it in -1.5..9.0 })
        assertTrue("Bass Enhancer at 6.0 dB must deliver strong punch in 40-63 Hz zone", bass31[3] >= 6.5 && bass31[5] >= 8.0)
        for (i in 17 until 31) {
            assertTrue("Bass enhancer must not attenuate mids/treble", bass31[i] >= 0.0)
        }
    }

    @Test
    fun verifyGitHubUpdateCheckerNormalizationVersioningAndParsing() {
        assertEquals("user/AudioEQ", com.audioeq.data.GitHubUpdateChecker.normalizeRepoSlug("user/AudioEQ"))
        assertEquals(
            "user/AudioEQ",
            com.audioeq.data.GitHubUpdateChecker.normalizeRepoSlug("https://github.com/user/AudioEQ/releases")
        )
        assertEquals(
            "user/AudioEQ",
            com.audioeq.data.GitHubUpdateChecker.normalizeRepoSlug("git@github.com:user/AudioEQ.git")
        )
        assertEquals(null, com.audioeq.data.GitHubUpdateChecker.normalizeRepoSlug("invalid"))

        assertTrue(com.audioeq.data.GitHubUpdateChecker.isRemoteVersionNewer("v1.0.15.1", "1.0.2"))
        assertTrue(com.audioeq.data.GitHubUpdateChecker.isRemoteVersionNewer("v1.0.15.2-20261112", "1.0.15.1"))
        assertFalse(com.audioeq.data.GitHubUpdateChecker.isRemoteVersionNewer("v1.0.15.1", "1.0.15.1"))
        assertFalse(com.audioeq.data.GitHubUpdateChecker.isRemoteVersionNewer("v1.0.2", "1.0.15.1"))
    }

    @Test
    fun verifyOperatingModeBadgesAvoidAwaitingGrantWording() {
        assertFalse(
            com.audioeq.model.OperatingMode.SUSPENDED_PRIVILEGED.badge.contains("Grant", ignoreCase = true)
        )
    }

    @Test
    fun verifyLegacyGlobalMixModeIdRoundTrip() {
        for (mode in com.audioeq.model.LegacyGlobalMixMode.entries) {
            assertEquals(mode, com.audioeq.model.LegacyGlobalMixMode.fromId(mode.id))
        }
        assertEquals(
            com.audioeq.model.LegacyGlobalMixMode.AUTO,
            com.audioeq.model.LegacyGlobalMixMode.fromId("unknown_mode")
        )
        assertEquals(
            com.audioeq.model.LegacyGlobalMixMode.AUTO,
            com.audioeq.model.LegacyGlobalMixMode.fromId(null)
        )
    }

    @Test
    fun verifyLegacyMixEnginePreferenceForOffloadVsAosp() {
        org.junit.Assert.assertFalse(
            com.audioeq.audio.MasterEqEngine.shouldPreferNativeEqForLegacyMix(
                legacyMixMode = com.audioeq.model.LegacyGlobalMixMode.AUTO,
                vendorOffloadDetected = true,
                sdkInt = 34
            )
        )
        org.junit.Assert.assertFalse(
            com.audioeq.audio.MasterEqEngine.shouldPreferNativeEqForLegacyMix(
                legacyMixMode = com.audioeq.model.LegacyGlobalMixMode.AUTO,
                vendorOffloadDetected = false,
                sdkInt = 34
            )
        )
        assertTrue(
            com.audioeq.audio.MasterEqEngine.shouldPreferNativeEqForLegacyMix(
                legacyMixMode = com.audioeq.model.LegacyGlobalMixMode.OFFLOAD_EQ,
                vendorOffloadDetected = false,
                sdkInt = 34
            )
        )
        org.junit.Assert.assertFalse(
            com.audioeq.audio.MasterEqEngine.shouldPreferNativeEqForLegacyMix(
                legacyMixMode = com.audioeq.model.LegacyGlobalMixMode.DYNAMICS_PROCESSING,
                vendorOffloadDetected = true,
                sdkInt = 34
            )
        )
        assertTrue(
            com.audioeq.audio.MasterEqEngine.shouldPreferNativeEqForLegacyMix(
                legacyMixMode = com.audioeq.model.LegacyGlobalMixMode.DYNAMICS_PROCESSING,
                vendorOffloadDetected = false,
                sdkInt = 26
            )
        )
    }

    @Test
    fun verifyThreeStageDeepBassResonantShelfPeakAndAntiMudPocket() {
        val deepCurve = EnhancerDsp.computeDeepBassCurve31(
            config = EnhancerConfig(deepBassEnabled = true, bassEnabled = true, bassBoostDb = 4.5f),
            sampleRate = 48000.0,
            userBand0Db = 3.0,
            userBand1Db = 2.0
        )
        assertEquals(31, deepCurve.size)
        assertTrue("20 Hz sub-bass lift must exceed +2.8 dB", deepCurve[0] > 2.8)
        assertTrue("31.5 Hz sub-bass lift must exceed +2.6 dB", deepCurve[2] > 2.6)
        assertTrue("50 Hz fundamental peak must exceed +2.0 dB", deepCurve[4] > 2.0)
        assertTrue("200 Hz anti-mud region must carve a negative pocket (< -0.8 dB)", deepCurve[10] < -0.8)
    }

    @Test
    fun verifyMidSideProcessorWithThreeStageDeepBassMonoMakerAndCrossfeed() {
        val processor = MidSideProcessor(48000)
        processor.updateParameters(
            width = 1.45f,
            vocalBoost = 0.35f,
            sampleRate = 48000,
            deepBassEnabled = true,
            deepBassBoostDb = 4.5f,
            userBand0Db = 4.0f,
            userBand1Db = 3.0f
        )
        val pcm = ShortArray(512) { idx ->
            val phase = (idx / 2) * 0.05
            val sample = (kotlin.math.sin(phase) * 12000.0).toInt()
            if (idx % 2 == 0) sample.toShort() else (-sample / 2).toShort()
        }
        processor.processInterleavedPcm16(pcm, pcm.size)
        assertTrue("Processed PCM with 3-stage Deep Bass must contain non-zero samples", pcm.any { it.toInt() != 0 })
    }

    @Test
    fun verifyTrueBiquadAutoPreampPreventsClippingOnOverlapBoosts() {
        val heavyBassUser10 = doubleArrayOf(9.0, 8.0, 4.0, 0.0, 0.0, 0.0, 2.0, 3.0, 4.0, 5.0)
        val extraCal31 = EnhancerDsp.computeDeepBassCurve31(
            config = EnhancerConfig(deepBassEnabled = true, bassEnabled = true, bassBoostDb = 4.5f),
            sampleRate = 48000.0,
            userBand0Db = 9.0,
            userBand1Db = 8.0
        )
        val autoPreamp = EnhancerDsp.computeTrueBiquadAutoPreampDb(
            userGains10 = heavyBassUser10,
            extraCurve31 = extraCal31,
            sampleRate = 48000.0
        )
        assertTrue("True biquad auto-preamp must attenuate overlapping sub-bass boosts", autoPreamp < -6.0)
    }

    @Test
    fun verifyUltimateSubwooferCurveExcursionGuardPortSpikeAndTrunkMudCarve() {
        val subCfg = EnhancerConfig(
            subwooferEnabled = true,
            subwooferIntensity = 1.0f,
            subwooferSubOctaveMix = 0.40f,
            subwooferAutoLoudness = true
        )
        val lowVolCurve = EnhancerDsp.computeSubwooferCurve31(subCfg, volumeRatio = 0.25f)
        val highVolCurve = EnhancerDsp.computeSubwooferCurve31(subCfg, volumeRatio = 0.95f)

        assertEquals(31, lowVolCurve.size)
        assertTrue("20 Hz sub-bass band must stay non-destructive on earbuds", lowVolCurve[0] in 0.0..3.5)
        assertTrue("40 Hz Helmholtz port resonance must stay within clean +10.2 dB ceiling", lowVolCurve[3] in 6.0..10.2)
        assertTrue("200 Hz Trunk Isolation Carve must cut lower-midrange mud (< -0.8 dB)", lowVolCurve[10] < -0.8)
        assertTrue(
            "Fletcher-Munson equal-loudness must boost 40 Hz sub-port harder at low volume",
            lowVolCurve[3] > highVolCurve[3] + 0.4
        )

        val processor = MidSideProcessor(48000)
        processor.updateParameters(
            width = 1.15f,
            vocalBoost = 0.2f,
            sampleRate = 48000,
            subwooferEnabled = true,
            subwooferIntensity = 1.0f,
            subwooferSubOctaveMix = 0.40f,
            subwooferAutoLoudness = true,
            volumeRatio = 0.4f
        )
        val pcm = ShortArray(512) { idx ->
            val phase = (idx / 2) * 0.09
            val sample = (kotlin.math.sin(phase) * 14000.0).toInt()
            if (idx % 2 == 0) sample.toShort() else sample.toShort()
        }
        processor.processInterleavedPcm16(pcm, pcm.size)
        assertTrue("Subwoofer-processed PCM must contain non-zero samples", pcm.any { it.toInt() != 0 })
    }

    @Test
    fun verifySubwooferWorksWithDeepBassWhileExcludingBassEnhancer() {
        val subOnly = EnhancerDsp.computeCombinedEnhancer31(
            config = EnhancerConfig(
                profile = AudioProfile.OFF,
                subwooferEnabled = true,
                subwooferIntensity = 1.25f,
                subwooferSubOctaveMix = 0.35f,
                deepBassEnabled = false,
                bassEnabled = false
            )
        )
        val subWithBassEnhancer = EnhancerDsp.computeCombinedEnhancer31(
            config = EnhancerConfig(
                profile = AudioProfile.OFF,
                subwooferEnabled = true,
                subwooferIntensity = 1.25f,
                subwooferSubOctaveMix = 0.35f,
                deepBassEnabled = false,
                bassEnabled = true,
                bassBoostDb = 6.0f
            )
        )
        assertArrayEquals(subOnly, subWithBassEnhancer, 0.001)
        assertTrue("Subwoofer at 125% cabinet drive must deliver strong port slam (7.5..10.2 dB)", subOnly[3] in 7.5..10.2)

        val subWithDeepBass = EnhancerDsp.computeCombinedEnhancer31(
            config = EnhancerConfig(
                profile = AudioProfile.OFF,
                subwooferEnabled = true,
                subwooferIntensity = 1.25f,
                subwooferSubOctaveMix = 0.35f,
                deepBassEnabled = true,
                bassEnabled = false
            )
        )
        assertTrue(
            "Enabling Deep Bass with Subwoofer must extend 20-25 Hz sub-infra response",
            subWithDeepBass[0] > subOnly[0] + 1.5 && subWithDeepBass[1] > subOnly[1]
        )
    }

    @Test
    fun verifyLegacyBassHeadroomTrimProtectsLowEndWithoutAffectingFlatCurve() {
        val flat = DoubleArray(31)
        val flatTrim = MasterEqEngine.computeLegacyBassHeadroomDb(
            targetL31 = flat,
            targetR31 = flat,
            cfg = EnhancerConfig()
        )
        assertEquals(0.0, flatTrim, 0.001)

        val bass20Pct = DoubleArray(31) { idx -> if (idx in 0..5) 2.4 else 0.0 }
        val bass20Trim = MasterEqEngine.computeLegacyBassHeadroomDb(
            targetL31 = bass20Pct,
            targetR31 = bass20Pct,
            cfg = EnhancerConfig()
        )
        assertTrue("20% bass boost in Legacy mode must apply smooth negative trim: $bass20Trim", bass20Trim in -2.0..-0.4)

        val sub30Cfg = EnhancerConfig(
            profile = AudioProfile.OFF,
            subwooferEnabled = true,
            subwooferIntensity = 0.35f,
            virtualBassEnabled = true,
            virtualBassStrength = 0.5f
        )
        val sub30Curve = EnhancerDsp.computeCombinedEnhancer31(sub30Cfg)
        val sub30Trim = MasterEqEngine.computeLegacyBassHeadroomDb(
            targetL31 = sub30Curve,
            targetR31 = sub30Curve,
            cfg = sub30Cfg
        )
        assertTrue("30%+ subwoofer & virtual bass in Legacy mode must reserve clean headroom: $sub30Trim", sub30Trim in -6.5..-1.0)
    }
}
