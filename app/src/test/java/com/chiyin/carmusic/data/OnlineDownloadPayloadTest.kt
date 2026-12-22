package com.chiyin.carmusic.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OnlineDownloadPayloadTest {
    private val audioHead = byteArrayOf(0x49, 0x44, 0x33, 0x04, 0x00, 0x00, 0x00) // "ID3" mp3 标签
    private val flacHead = "fLaC\u0000\u0000\u0000\"".toByteArray(Charsets.ISO_8859_1)

    @Test
    fun acceptsRealAudioPayloadsEvenWithOctetStreamContentType() {
        assertFalse(looksLikeErrorPayload("audio/mpeg", audioHead))
        assertFalse(looksLikeErrorPayload("audio/flac", flacHead))
        assertFalse(looksLikeErrorPayload("application/octet-stream", audioHead))
        assertFalse(looksLikeErrorPayload("", audioHead))
    }

    @Test
    fun rejectsHtmlOrJsonErrorPagesReturnedWithHttp200() {
        assertTrue(looksLikeErrorPayload("text/html; charset=utf-8", "<!DOCTYPE html><html>".toByteArray()))
        assertTrue(looksLikeErrorPayload("audio/mpeg", "\n  <html><body>试听受限</body></html>".toByteArray()))
        assertTrue(looksLikeErrorPayload("application/json", "{\"code\":-1,\"msg\":\"forbidden\"}".toByteArray()))
        assertTrue(looksLikeErrorPayload("audio/mpeg", "{\"error\":\"trial only\"}".toByteArray()))
    }
}