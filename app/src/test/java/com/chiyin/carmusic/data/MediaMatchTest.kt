package com.chiyin.carmusic.data

import com.chiyin.carmusic.playback.LibraryFilters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class MediaMatchTest {

    private fun candidate(
        title: String,
        artist: String,
        durationMs: Long,
        timed: Boolean = false,
        payload: String? = null,
    ) = MediaMatch.Candidate(title, artist, "", durationMs, timed, payload)

    @Test
    fun prefersExactTitleAndArtistOverVariants() {
        val candidates = listOf(
            candidate("夜曲 (钢琴版)", "纪钧瀚", 233_491L, true, "piano"),
            candidate("夜曲 (Live)", "周杰伦", 231_000L, true, "live"),
            candidate("夜曲", "周杰伦", 229_000L, true, "original"),
        )
        val best = MediaMatch.pickBest("夜曲", "周杰伦", 226_000L, candidates)
        assertEquals("original", best?.payload)
    }

    @Test
    fun rejectsDifferentTitleAndDistantDuration() {
        assertNull(
            MediaMatch.pickBest(
                "夜曲", "周杰伦", 226_000L,
                listOf(candidate("晴天", "周杰伦", 269_000L, true, "wrong")),
            )
        )
        assertNull(
            MediaMatch.pickBest(
                "夜曲", "周杰伦", 226_000L,
                listOf(candidate("夜曲", "其他歌手", 120_000L, true, "wrong")),
            )
        )
    }

    @Test
    fun acceptsTraditionalArtistSpellingWhenDurationMatches() {
        val best = MediaMatch.pickBest(
            "平凡之路", "朴树", 302_000L,
            listOf(candidate("平凡之路", "朴樹", 301_000L, false, "cover")),
        )
        assertEquals("cover", best?.payload)
    }

    @Test
    fun cleansQualityTagsBeforeMatching() {
        val best = MediaMatch.pickBest(
            "夜曲 [FLAC]", "周杰伦", 226_000L,
            listOf(candidate("夜曲", "周杰伦", 229_000L, true, "lrc")),
        )
        assertEquals("lrc", best?.payload)
    }

    @Test
    fun cacheKeyStableAndArtistSensitive() {
        val a = MediaMatch.cacheKey("夜曲", "周杰伦")
        val b = MediaMatch.cacheKey("夜曲 ", "周杰伦")
        val c = MediaMatch.cacheKey("夜曲", "其他歌手")
        assertEquals(a, b)
        assertNotEquals(a, c)
        assertNotNull(a)
    }

    @Test
    fun libraryFilterFolderRoundTrip() {
        val key = LibraryFilters.folder("content://tree/usb")
        assertEquals("folder:content://tree/usb", key)
        assertEquals("content://tree/usb", LibraryFilters.folderUri(key))
        assertNull(LibraryFilters.folderUri(LibraryFilters.ALL))
        assertNull(LibraryFilters.folderUri(LibraryFilters.LOCAL))
    }
}
