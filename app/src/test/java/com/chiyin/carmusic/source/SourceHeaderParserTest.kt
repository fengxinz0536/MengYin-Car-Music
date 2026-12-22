package com.chiyin.carmusic.source

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SourceHeaderParserTest {
    @Test
    fun parsesStandardHeader() {
        val script = """
            /**
             * @name 示例音乐源
             * @version 1.2.3
             * @author tester
             * @description 用于测试的洛雪兼容脚本
             * @homepage https://example.com/source
             */
            globalThis.lx = {};
        """.trimIndent()
        val meta = SourceHeaderParser.parse(script, "fallback.js")
        assertEquals("示例音乐源", meta.name)
        assertEquals("1.2.3", meta.version)
        assertEquals("tester", meta.author)
        assertEquals("用于测试的洛雪兼容脚本", meta.description)
        assertEquals("https://example.com/source", meta.homepage)
    }

    @Test
    fun parsesExclamationHeaderComment() {
        val script = """
            /*!
             * @name 多源聚合音源
             * @version 2.0.0
             * @author LX-source
             * @description fish_music 聚合
             * @homepage https://github.com/liuyunss/LX-source
             */
            var __realLx = globalThis.lx;
        """.trimIndent()
        val meta = SourceHeaderParser.parse(script, "juhe.js")
        assertEquals("多源聚合音源", meta.name)
        assertEquals("2.0.0", meta.version)
        assertEquals("LX-source", meta.author)
        assertEquals("https://github.com/liuyunss/LX-source", meta.homepage)
    }

    @Test
    fun fallsBackToFileNameWhenNameMissing() {
        val meta = SourceHeaderParser.parse("const a = 1;", "我的测试源.js")
        assertEquals("我的测试源", meta.name)
        assertEquals("", meta.version)
    }

    @Test
    fun handlesEmptyScriptGracefully() {
        val meta = SourceHeaderParser.parse("", "")
        assertEquals("未命名源", meta.name)
        assertTrue(meta.description.isEmpty())
    }

    @Test
    fun truncatesOverlongFields() {
        val long = "a".repeat(120)
        val script = "/** @name $long\n * @description $long\n */"
        val meta = SourceHeaderParser.parse(script)
        assertEquals(24, meta.name.length)
        assertEquals(60, meta.description.length)
    }

    @Test
    fun ignoresNonTagLinesAndKeepsFirstValue() {
        val script = """
            /**
             * 普通说明文字
             * @name 第一个名字
             * @name 第二个名字
             */
        """.trimIndent()
        val meta = SourceHeaderParser.parse(script)
        assertEquals("第一个名字", meta.name)
    }
}