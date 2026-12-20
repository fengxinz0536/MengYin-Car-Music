package com.chiyin.carmusic.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioSettingsTest {

    @Test
    fun playbackCoreFallsBackToAutoForUnknownId() {
        assertEquals(PlaybackCore.AUTO, PlaybackCore.fromId(null))
        assertEquals(PlaybackCore.AUTO, PlaybackCore.fromId("dsp-legacy"))
        assertEquals(PlaybackCore.COMPAT, PlaybackCore.fromId("compat"))
        assertEquals(PlaybackCore.AUTO, PlaybackCore.fromId("auto"))
    }

    @Test
    fun eqPresetFallsBackToFlatAndKeepsExpectedBandCount() {
        assertEquals(EqPreset.FLAT, EqPreset.fromId("unknown"))
        assertEquals(EqPreset.ROCK, EqPreset.fromId("rock"))
        EqPreset.entries.forEach { preset ->
            assertEquals(AudioSettings.EQ_BAND_COUNT, preset.gainsDb.size)
            preset.gainsDb.forEach {
                assertTrue(it in AudioSettings.MIN_BAND_DB..AudioSettings.MAX_BAND_DB)
            }
        }
    }

    @Test
    fun decodeBandsValidatesLengthAndClampsValues() {
        val parsed = AudioSettings.decodeBands("1,2,3,4,5,6,7,8,9,99", EqPreset.FLAT.gainsDb)
        assertEquals(10, parsed.size)
        assertEquals(1f, parsed[0], 0f)
        assertEquals(AudioSettings.MAX_BAND_DB, parsed[9], 0f)

        val malformed = AudioSettings.decodeBands("1,2,3", EqPreset.POP.gainsDb)
        assertEquals(EqPreset.POP.gainsDb, malformed)
        assertEquals(EqPreset.FLAT.gainsDb, AudioSettings.decodeBands(null, EqPreset.FLAT.gainsDb))
    }

    @Test
    fun normalizedClampsRangesAndReplacesNonFiniteValues() {
        val raw = AudioSettings(
            bassBoost = 180,
            surround = -20,
            preampDb = Float.NaN,
            bandGainsDb = listOf(99f, -99f, Float.POSITIVE_INFINITY),
        )
        val safe = raw.normalized()
        assertEquals(100, safe.bassBoost)
        assertEquals(0, safe.surround)
        assertEquals(0f, safe.preampDb, 0f)
        assertEquals(10, safe.bandGainsDb.size)
        assertEquals(12f, safe.bandGainsDb[0], 0f)
        assertEquals(-12f, safe.bandGainsDb[1], 0f)
        assertEquals(0f, safe.bandGainsDb[2], 0f)
        assertEquals(0f, safe.bandGainsDb[9], 0f)
    }

    @Test
    fun dspConfigCarriesAudioFieldsAndCompatPcm() {
        val settings = AudioSettings(
            core = PlaybackCore.COMPAT,
            dspEnabled = true,
            eqPreset = EqPreset.VOCAL,
            bandGainsDb = EqPreset.VOCAL.gainsDb,
            bassBoost = 40,
            surround = 30,
            preampDb = 1.5f,
            limiterEnabled = false,
        )
        val config = DspConfig.from(settings)
        assertTrue(config.enabled)
        assertTrue(config.compatPcm)
        assertFalse(config.limiterEnabled)
        assertEquals(EqPreset.VOCAL.gainsDb, config.bandGainsDb)
        assertEquals(1.5f, config.preampDb, 0f)
        assertEquals(40, config.bassBoost)
        assertEquals(30, config.surround)
    }

    @Test
    fun formatsDbWithSignAndOneDecimal() {
        assertEquals("0.0 dB", AudioSettings.formatDb(0f))
        assertEquals("+3.5 dB", AudioSettings.formatDb(3.5f))
        assertEquals("-2.0 dB", AudioSettings.formatDb(-2f))
    }
}