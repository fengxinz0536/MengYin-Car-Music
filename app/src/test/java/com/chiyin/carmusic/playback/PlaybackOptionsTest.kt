package com.chiyin.carmusic.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackOptionsTest {
    @Test
    fun speedFormattingMatchesOptions() {
        assertEquals("0.75×", PlaybackOptions.formatSpeed(0.75f))
        assertEquals("1.0×", PlaybackOptions.formatSpeed(1.0f))
        assertEquals("1.25×", PlaybackOptions.formatSpeed(1.25f))
        assertEquals("2.0×", PlaybackOptions.formatSpeed(2.0f))
    }

    @Test
    fun speedIsClampedToSupportedRange() {
        assertEquals(1.0f, PlaybackOptions.normalizeSpeed(0.1f), 0f)
        assertEquals(1.0f, PlaybackOptions.normalizeSpeed(3.0f), 0f)
        assertEquals(1.5f, PlaybackOptions.normalizeSpeed(1.5f), 0f)
    }

    @Test
    fun sleepTimerCalculatesEndAndRemaining() {
        assertEquals(0L, PlaybackOptions.sleepTimerEnd(0, 10_000L))
        assertEquals(910_000L, PlaybackOptions.sleepTimerEnd(15, 10_000L))
        assertEquals("15:00", PlaybackOptions.formatRemaining(900_000L))
        assertEquals("00:01", PlaybackOptions.formatRemaining(1L))
        assertEquals("00:00", PlaybackOptions.formatRemaining(-500L))
    }

    @Test
    fun sleepOptionsAreValidated() {
        assertTrue(PlaybackOptions.isSleepMinuteOption(0))
        assertTrue(PlaybackOptions.isSleepMinuteOption(60))
        assertFalse(PlaybackOptions.isSleepMinuteOption(20))
    }
}
