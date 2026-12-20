package com.chiyin.carmusic.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.Charset

class LyricsEncodingTest {
    private val sample = "[00:01.00]是妈妈是女儿\n[00:05.50]青衣 · 草帽酱"

    @Test
    fun decodesUtf8AndStripsBom() {
        val utf8 = sample.toByteArray(Charsets.UTF_8)
        assertEquals(sample, LyricsEncoding.decode(utf8))
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + utf8
        assertEquals(sample, LyricsEncoding.decode(bom))
    }

    @Test
    fun decodesGbkLyricsWithoutMojibake() {
        val gbk = sample.toByteArray(Charset.forName("GBK"))
        val decoded = LyricsEncoding.decode(gbk)
        assertEquals(sample, decoded)
        assertTrue(!decoded.contains("Î") && !decoded.contains("Ã") && !decoded.contains('\uFFFD'))
        val lines = LrcParser.parse(decoded)
        assertEquals("是妈妈是女儿", lines[0].text)
        assertEquals("青衣 · 草帽酱", lines[1].text)
    }

    @Test
    fun decodesUtf16WithBom() {
        val le = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + sample.toByteArray(Charset.forName("UTF-16LE"))
        val be = byteArrayOf(0xFE.toByte(), 0xFF.toByte()) + sample.toByteArray(Charset.forName("UTF-16BE"))
        assertEquals(sample, LyricsEncoding.decode(le))
        assertEquals(sample, LyricsEncoding.decode(be))
    }

    @Test
    fun decodesGbkWithTrailingAsciiPunctuation() {
        val raw = "[ti:测试]\n[00:03.20]你好，世界！"
        assertEquals(raw, LyricsEncoding.decode(raw.toByteArray(Charset.forName("GB18030"))))
    }

    @Test
    fun repairsLegacyGbkMojibakeCache() {
        val gbk = sample.toByteArray(Charset.forName("GBK"))
        val mojibake = String(gbk, Charsets.ISO_8859_1)
        assertTrue(mojibake.contains("Î") || mojibake.contains("Ã"))
        val repaired = LyricsEncoding.repairMojibake(mojibake)
        assertEquals(sample, repaired)
        assertEquals("是妈妈是女儿", LrcParser.parse(repaired)[0].text)
    }

    @Test
    fun repairsLegacyUtf8MojibakeCache() {
        val utf8 = sample.toByteArray(Charsets.UTF_8)
        val mojibake = String(utf8, Charsets.ISO_8859_1)
        assertEquals(sample, LyricsEncoding.repairMojibake(mojibake))
    }

    @Test
    fun leavesNormalForeignLyricsUntouched() {
        val french = "[00:01.00]Café déjà vu\n[00:04.00]Très bien"
        val repaired = LyricsEncoding.repairMojibake(french)
        assertFalse(repaired.contains("\uFFFD"))
        assertEquals(french, repaired)
    }
}
