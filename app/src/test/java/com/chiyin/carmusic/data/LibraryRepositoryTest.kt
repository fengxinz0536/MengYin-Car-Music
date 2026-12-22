package com.chiyin.carmusic.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryRepositoryTest {

    @Test
    fun audioFilterAcceptsMusicAndRejectsPlaylistsOrImages() {
        assertTrue(LibraryRepository.isSupportedAudio("人间共鸣.mp3", "audio/mpeg"))
        assertTrue(LibraryRepository.isSupportedAudio("Track.FLAC", null))
        assertTrue(LibraryRepository.isSupportedAudio("track.ape", "application/octet-stream"))
        assertFalse(LibraryRepository.isSupportedAudio("歌单.m3u", "audio/x-mpegurl"))
        assertFalse(LibraryRepository.isSupportedAudio("cover.jpg", "image/jpeg"))
        assertFalse(LibraryRepository.isSupportedAudio("歌词.lrc", "text/plain"))
    }

    @Test
    fun directTrackIdIsStablePositiveAndDistinct() {
        val first = LibraryRepository.directTrackId("/storage/emulated/0/Music/逆风生长.ape")
        val again = LibraryRepository.directTrackId("/storage/emulated/0/Music/逆风生长.ape")
        val second = LibraryRepository.directTrackId("/storage/1A2B-3C4D/Music/落泪.flac")
        assertTrue(first > 0L)
        assertEquals(first, again)
        assertNotEquals(first, second)
    }

    @Test
    fun durationFilterOnlyKeepsSongsLongerThanSixtySeconds() {
        assertFalse(LibraryRepository.isLongEnough(0L))
        assertFalse(LibraryRepository.isLongEnough(1_000L))
        assertFalse(LibraryRepository.isLongEnough(60_000L))
        assertTrue(LibraryRepository.isLongEnough(60_001L))
        assertTrue(LibraryRepository.isLongEnough(215_000L))
    }

    @Test
    fun downloadedMetaKeyNormalizesDirectoryAndCase() {
        assertEquals("杨羊烊 - 烂奇迹.mp3", DownloadedTrackMeta.normalizeKey("/storage/emulated/0/Music/杨羊烊 - 烂奇迹.MP3"))
        assertEquals("a.mp3", DownloadedTrackMeta.normalizeKey("A.MP3"))
    }

    @Test
    fun folderTrackIdIsStableNegativeAndDistinct() {
        val first = LibraryRepository.folderTrackId("content://com.android.externalstorage.documents/tree/primary%3AMusic/document/primary%3AMusic%2Fa.mp3")
        val again = LibraryRepository.folderTrackId("content://com.android.externalstorage.documents/tree/primary%3AMusic/document/primary%3AMusic%2Fa.mp3")
        val second = LibraryRepository.folderTrackId("content://com.android.externalstorage.documents/tree/primary%3AMusic/document/primary%3AMusic%2Fb.mp3")
        assertTrue(first < 0L)
        assertEquals(first, again)
        assertNotEquals(first, second)
    }
}
