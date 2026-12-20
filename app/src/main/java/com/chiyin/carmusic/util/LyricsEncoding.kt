package com.chiyin.carmusic.util

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * 本地歌词文件编码识别。
 * 车机 U 盘 / 老设备上的 .lrc 常见 GBK/GB18030 与 UTF-8 混用；直接把 GBK 字节按 ISO-8859-1
 * 解码会出现“ÎÒÃÇ…”一类乱码。这里按 BOM → 严格 UTF-8 → 严格 GB18030 的顺序识别，全部失败时
 * 再以 GB18030 宽松解码兜底。
 */
object LyricsEncoding {
    private val UTF8: Charset = Charsets.UTF_8
    private val GB18030: Charset = Charset.forName("GB18030")
    private val UTF16LE: Charset = Charset.forName("UTF-16LE")
    private val UTF16BE: Charset = Charset.forName("UTF-16BE")

    fun decode(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        // BOM 优先：UTF-8 / UTF-16LE / UTF-16BE。
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return decodeStrict(bytes, 3, bytes.size - 3, UTF8)
                ?: String(bytes, 3, bytes.size - 3, UTF8)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return decodeStrict(bytes, 2, bytes.size - 2, UTF16LE)
                ?: String(bytes, 2, bytes.size - 2, UTF16LE)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return decodeStrict(bytes, 2, bytes.size - 2, UTF16BE)
                ?: String(bytes, 2, bytes.size - 2, UTF16BE)
        }
        // 无 BOM 的 UTF-16 文本：ASCII/标点占多数时会有大量 0x00 字节。
        detectBomlessUtf16(bytes)?.let { return it }
        // 严格 UTF-8：中文 GBK 字节几乎都会在这里因非法序列被拒绝。
        decodeStrict(bytes, 0, bytes.size, UTF8)?.let { return it.removePrefix("\uFEFF") }
        // GB18030 完全兼容 GBK/GB2312；能严格解码就说明是合法的双字节中文编码。
        decodeStrict(bytes, 0, bytes.size, GB18030)?.let { return it.removePrefix("\uFEFF") }
        return String(bytes, GB18030).removePrefix("\uFEFF")
    }

    /**
     * 修复旧版本留下的“二次乱码”：旧逻辑把 GBK/UTF-8 字节按 ISO-8859-1 解码成了
     * “ÎÒÃÇ…”一类文本。仅当文本符合 Latin-1 乱码特征且还原后得到更多汉字时替换，
     * 避免误改正常外文歌词。
     */
    fun repairMojibake(text: String): String {
        if (text.isBlank()) return text
        if (text.any { it.code in 0x00..0x08 || it.code in 0x0B..0x0C || it.code in 0x0E..0x1F } ) return text
        val hasC1 = text.any { it.code in 0x80..0x9F }
        val latin = text.count { it.code in 0xC0..0xFF }
        if (!hasC1 && !(latin >= 2 && countCjk(text) == 0)) return text
        if (text.any { it.code > 0xFF }) return text
        val raw = ByteArray(text.length) { i -> text[i].code.toByte() }
        val decoded = decode(raw)
        if (decoded == text || decoded.contains('\uFFFD')) return text
        if (countCjk(decoded) <= countCjk(text)) return text
        return decoded
    }

    private fun countCjk(text: String): Int = text.count { ch ->
        ch.code in 0x4E00..0x9FFF || ch.code in 0x3400..0x4DBF
    }

    private fun detectBomlessUtf16(bytes: ByteArray): String? {
        if (bytes.size < 4 || bytes.size % 2 != 0) return null
        val pairs = bytes.size / 2
        var zeroEven = 0
        var zeroOdd = 0
        var i = 0
        while (i + 1 < bytes.size) {
            if (bytes[i].toInt() == 0) zeroEven++
            if (bytes[i + 1].toInt() == 0) zeroOdd++
            i += 2
        }
        val threshold = (pairs * 0.30).toInt().coerceAtLeast(1)
        return when {
            zeroOdd >= threshold && zeroEven == 0 ->
                decodeStrict(bytes, 0, bytes.size, UTF16LE)
            zeroEven >= threshold && zeroOdd == 0 ->
                decodeStrict(bytes, 0, bytes.size, UTF16BE)
            else -> null
        }
    }

    private fun decodeStrict(bytes: ByteArray, offset: Int, length: Int, charset: Charset): String? {
        if (length <= 0) return ""
        return try {
            charset.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes, offset, length))
                .toString()
        } catch (_: CharacterCodingException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }
}
