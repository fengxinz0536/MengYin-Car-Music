package com.chiyin.carmusic.source

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiPlatformSearchParserTest {
    @Test
    fun platformCatalogNormalizesAndLabelsFivePlatforms() {
        assertEquals(listOf("wy", "tx", "kw", "kg", "mg"), PlatformCatalog.ORDER)
        assertEquals("wy", PlatformCatalog.normalize(" NetEase "))
        assertEquals("QQ音乐", PlatformCatalog.label("tx"))
        assertEquals("酷我音乐", PlatformCatalog.label("kw"))
        assertEquals("酷狗音乐", PlatformCatalog.label("kg"))
        assertEquals("咪咕音乐", PlatformCatalog.label("mg"))
        assertTrue(PlatformCatalog.supportsSearch("mg"))
        assertTrue(PlatformCatalog.supportsPlaylist("wy"))
        assertTrue(PlatformCatalog.supportsPlaylist("kg"))
        assertFalse(PlatformCatalog.supportsPlaylist("kw"))
    }

    @Test
    fun searchUrlsEncodeKeywordAndApplyPaginationOffsets() {
        val wy = MultiPlatformSearchParser.searchUrl(PlatformCatalog.WY, "少女 赵雷", page = 3, limit = 20)
        assertTrue(wy.startsWith("https://music.163.com/api/search/get/web?s="))
        assertTrue(wy.contains("limit=20"))
        assertTrue(wy.contains("offset=40"))
        assertFalse(wy.contains(" "))

        val tx = MultiPlatformSearchParser.searchUrl(PlatformCatalog.TX, "晴天", page = 2, limit = 15)
        assertTrue(tx.contains("p=2"))
        assertTrue(tx.contains("n=15"))
        assertTrue(tx.contains("format=json"))
        assertEquals("https://y.qq.com/", MultiPlatformSearchParser.referer(PlatformCatalog.TX))

        val kw = MultiPlatformSearchParser.searchUrl(PlatformCatalog.KW, "夜曲", page = 2, limit = 20)
        assertTrue(kw.startsWith("http://search.kuwo.cn/r.s?"))
        assertTrue(kw.contains("pn=20"))
        assertTrue(kw.contains("rn=20"))

        val kg = MultiPlatformSearchParser.searchUrl(PlatformCatalog.KG, "稻香", page = 4, limit = 10)
        assertTrue(kg.startsWith("http://mobilecdn.kugou.com/api/v3/search/song?"))
        assertTrue(kg.contains("page=4"))
        assertTrue(kg.contains("pagesize=10"))

        val mg = MultiPlatformSearchParser.searchUrl(PlatformCatalog.MG, "演员", page = 2, limit = 20)
        assertTrue(mg.contains("pageNo=2"))
        assertTrue(mg.contains("pageSize=20"))
        assertTrue(mg.contains("isCorrectQuery=true"))
    }

    @Test
    fun playlistUrlsSupportNeteaseAndKugouPages() {
        val wy = PlatformPlaylistParser.searchUrl(PlatformCatalog.WY, "赵雷", page = 2, limit = 20)
        assertTrue(wy.contains("type=1000"))
        assertTrue(wy.contains("offset=20"))

        val kg = PlatformPlaylistParser.searchUrl(PlatformCatalog.KG, "赵雷", page = 3, limit = 20)
        assertTrue(kg.contains("special?"))
        assertTrue(kg.contains("page=3"))
        assertTrue(kg.contains("pagesize=20"))

        val kgSongs = PlatformPlaylistParser.kgSpecialSongsUrl("99", page = 2, pageSize = 100)
        assertTrue(kgSongs.contains("specialid=99"))
        assertTrue(kgSongs.contains("page=2"))
        assertTrue(kgSongs.contains("pagesize=100"))
    }
}
