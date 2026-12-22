package com.chiyin.carmusic.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OnlineDownloadOptionsTest {
    @Test
    fun buildsPreferredQualitiesAndEstimatesSizeFromDuration() {
        val options = OnlineDownloadOptions.build(
            declared = listOf("128k", "320k", "flac", "flac24bit", "hires", "master"),
            durationMs = 372_000L,
            infoJson = null,
        )
        assertEquals(listOf("128k", "320k", "flac", "hires", "master"), options.map { it.quality })
        val k320 = options.first { it.quality == "320k" }
        assertEquals(14_880_000L, k320.estimatedBytes)
        assertEquals("MP3", k320.format)
        assertEquals("320kbps", k320.bitrateKbps.toString() + "kbps")
        assertTrue(k320.summary.contains("14.2 MB"))
    }

    @Test
    fun dialogShowsUpToFlacAndHidesHigherQualitiesAsMore() {
        val options = OnlineDownloadOptions.build(
            declared = listOf("128k", "320k", "flac", "hires", "master"),
            durationMs = 372_000L,
            infoJson = null,
        )
        val (primary, extra) = OnlineDownloadOptions.splitForDialog(options)
        assertEquals(listOf("128k", "320k", "flac"), primary.map { it.quality })
        assertEquals(listOf("hires", "master"), extra.map { it.quality })
    }

    @Test
    fun fallsBackWhenSourceDeclaresNoQualitiesOrDurationUnknown() {
        val options = OnlineDownloadOptions.build(emptyList(), 0L, null)
        assertEquals(listOf("128k", "320k", "flac"), options.map { it.quality })
        assertEquals(-1L, options.first().estimatedBytes)
        assertEquals("大小以实际文件为准", options.first().sizeText)
    }
}
