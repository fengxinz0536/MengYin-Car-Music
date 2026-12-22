package com.chiyin.carmusic.source

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceModelsTest {
    @Test
    fun statusParsingFallsBackToInitializing() {
        assertEquals(SourceStatus.READY, SourceStatus.fromId("ready"))
        assertEquals(SourceStatus.FAILED, SourceStatus.fromId("failed"))
        assertEquals(SourceStatus.DISABLED, SourceStatus.fromId("disabled"))
        assertEquals(SourceStatus.INITIALIZING, SourceStatus.fromId("unknown"))
        assertEquals(SourceStatus.INITIALIZING, SourceStatus.fromId(null))
    }

    @Test
    fun availableRequiresEnabledAndReady() {
        val ready = MusicSource(id = "s1", name = "A", enabled = true, status = SourceStatus.READY)
        val disabled = ready.copy(enabled = false)
        val failed = ready.copy(status = SourceStatus.FAILED)
        assertTrue(ready.available)
        assertFalse(disabled.available)
        assertFalse(failed.available)
    }

    @Test
    fun cleanSourceNameStripsExtensionAndClampsLength() {
        assertEquals("测试源", cleanSourceName("测试源.js"))
        assertEquals("未命名源", cleanSourceName("   "))
        assertEquals(24, cleanSourceName("x".repeat(40) + ".js").length)
    }

    @Test
    fun exceptionMessageKeepsOnlyFirstLine() {
        val error = IllegalStateException("第一行说明\n第二行堆栈")
        assertEquals("第一行说明", error.toSourceMessage())
        assertEquals("兜底", RuntimeException().toSourceMessage("兜底"))
    }

    @Test
    fun platformSummaryUsesDisplayNameOrKey() {
        val source = MusicSource(
            id = "s",
            name = "源",
            platforms = listOf(
                SourcePlatform(key = "wy", name = "网易"),
                SourcePlatform(key = "kg", name = ""),
            ),
        )
        assertEquals("网易 / kg", source.platformSummary)
    }

    @Test
    fun onlineSearchTypeFallsBackToSong() {
        assertEquals(OnlineSearchType.PLAYLIST, OnlineSearchType.fromKey("playlist"))
        assertEquals(OnlineSearchType.SONG, OnlineSearchType.fromKey("song"))
        assertEquals(OnlineSearchType.SONG, OnlineSearchType.fromKey("unknown"))
        assertEquals(OnlineSearchType.SONG, OnlineSearchType.fromKey(null))
    }

    @Test
    fun displaySubtitleOmitsUnknownAlbum() {
        val base = SourceTrack(
            sourceId = "s",
            sourceName = "源",
            platform = "wy",
            songId = "1",
            title = "歌",
            artist = "歌手",
            album = "未知专辑",
            durationMs = 1000L,
            infoJson = "{}",
        )
        assertEquals("歌手", base.displaySubtitle())
        assertEquals("歌手 · 专辑", base.copy(album = "专辑").displaySubtitle())
        assertEquals("未知歌手", base.copy(artist = "").displaySubtitle())
    }
}