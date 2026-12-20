package com.chiyin.carmusic.util

import org.junit.Assert.assertEquals
import org.junit.Test

class LrcParserTest {
    @Test
    fun parsesMultipleTimestampsAndSorts() {
        val raw = """
            [ti:测试歌曲]
            [00:12.50]第一句
            [00:03.00][00:20.00]副歌
            [01:02.123]结尾
        """.trimIndent()
        val lines = LrcParser.parse(raw)
        assertEquals(4, lines.size)
        assertEquals(3_000L, lines[0].timeMs)
        assertEquals("副歌", lines[0].text)
        assertEquals(12_500L, lines[1].timeMs)
        assertEquals(20_000L, lines[2].timeMs)
        assertEquals(62_123L, lines[3].timeMs)
    }

    @Test
    fun findsActiveLine() {
        val lines = listOf(
            LyricLine(1_000L, "a"),
            LyricLine(5_000L, "b"),
            LyricLine(9_000L, "c"),
        )
        assertEquals(-1, LrcParser.activeIndex(lines, 500L))
        assertEquals(0, LrcParser.activeIndex(lines, 1_000L))
        assertEquals(1, LrcParser.activeIndex(lines, 6_000L))
        assertEquals(2, LrcParser.activeIndex(lines, 10_000L))
    }
}