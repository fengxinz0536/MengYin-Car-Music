package com.chiyin.carmusic.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LyricsChannelTest {
    @Test
    fun channelsCycleBetweenAvailableSources() {
        assertEquals(LyricsChannel.NETEASE, LyricsChannel.LRCLIB.next())
        assertEquals(LyricsChannel.LRCLIB, LyricsChannel.NETEASE.next())
    }

    @Test
    fun channelIdFallsBackToNullForUnknownValue() {
        assertEquals(LyricsChannel.LRCLIB, LyricsChannel.fromId("lrclib"))
        assertEquals(LyricsChannel.NETEASE, LyricsChannel.fromId("netease"))
        assertNull(LyricsChannel.fromId("legacy"))
        assertNull(LyricsChannel.fromId(null))
    }
}
