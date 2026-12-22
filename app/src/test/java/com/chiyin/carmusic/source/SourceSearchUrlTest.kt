package com.chiyin.carmusic.source

import org.junit.Assert.assertTrue
import org.junit.Test

class SourceSearchUrlTest {
    @Test
    fun searchUrlEncodesKeywordAndClampsLimit() {
        val url = NeteaseSearchParser.searchUrl("夜曲 周杰伦", limit = 999)
        assertTrue(url.startsWith("https://music.163.com/api/search/get/web?s="))
        assertTrue(url.contains("limit=50"))
        assertTrue(!url.contains(" "))
        val low = NeteaseSearchParser.searchUrl("a", limit = 0)
        assertTrue(low.contains("limit=1"))
    }

    @Test
    fun playlistSearchUrlUsesType1000AndClampsLimit() {
        val url = NeteasePlaylistParser.searchUrl("周杰伦 歌单", limit = 999)
        assertTrue(url.startsWith("https://music.163.com/api/search/get/web?s="))
        assertTrue(url.contains("type=1000"))
        assertTrue(url.contains("limit=50"))
        assertTrue(!url.contains(" "))
        val low = NeteasePlaylistParser.searchUrl("a", limit = 0)
        assertTrue(low.contains("limit=1"))
    }

    @Test
    fun playlistDetailUrlUsesPublicDetailEndpoint() {
        val url = NeteasePlaylistParser.detailUrl("3778678")
        assertTrue(url == "https://music.163.com/api/v6/playlist/detail?id=3778678&n=1000")
    }
}
