package com.chiyin.carmusic.source

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import kotlin.math.max

/** 洛雪音乐常见的五个音乐平台及展示名称。 */
object PlatformCatalog {
    const val WY = "wy"
    const val TX = "tx"
    const val KW = "kw"
    const val KG = "kg"
    const val MG = "mg"

    val ORDER = listOf(WY, TX, KW, KG, MG)
    val PLAYLIST_ORDER = listOf(WY, KG)

    fun label(key: String): String = when (key.lowercase()) {
        WY -> "网易云音乐"
        TX -> "QQ音乐"
        KW -> "酷我音乐"
        KG -> "酷狗音乐"
        MG -> "咪咕音乐"
        else -> key.ifBlank { "在线音源" }
    }

    fun supportsSearch(key: String): Boolean = key.lowercase() in ORDER
    fun supportsPlaylist(key: String): Boolean = key.lowercase() in PLAYLIST_ORDER

    fun normalize(key: String?): String {
        val value = key?.trim()?.lowercase().orEmpty()
        return if (value == "netease") WY else value
    }
}

data class PlatformSearchPage(
    val tracks: List<SourceTrack>,
    val total: Int,
    val hasMore: Boolean,
)

data class PlatformPlaylistPage(
    val playlists: List<SourcePlaylist>,
    val total: Int,
    val hasMore: Boolean,
)

/** 五个平台的公开搜索元数据接口；真实播放地址仍由用户导入的自定义源解析。 */
object MultiPlatformSearchParser {
    private const val MOBILE_UA =
        "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

    fun userAgent(): String = MOBILE_UA

    fun referer(platform: String): String? = when (platform) {
        PlatformCatalog.WY -> "https://music.163.com/"
        PlatformCatalog.TX -> "https://y.qq.com/"
        else -> null
    }

    fun searchUrl(platform: String, keyword: String, page: Int, limit: Int): String {
        val safePage = page.coerceAtLeast(1)
        val safeLimit = limit.coerceIn(1, 50)
        val key = encode(keyword)
        return when (platform) {
            PlatformCatalog.WY -> "https://music.163.com/api/search/get/web?s=$key&type=1&limit=$safeLimit&offset=${(safePage - 1) * safeLimit}"
            PlatformCatalog.TX -> "https://c.y.qq.com/soso/fcgi-bin/search_cp?w=$key&p=$safePage&n=$safeLimit&format=json"
            PlatformCatalog.KW -> "http://search.kuwo.cn/r.s?all=$key&ft=music&itemset=web_2013&client=kt&pn=${(safePage - 1) * safeLimit}&rn=$safeLimit&rformat=json&encoding=utf8"
            PlatformCatalog.KG -> "http://mobilecdn.kugou.com/api/v3/search/song?format=json&keyword=$key&page=$safePage&pagesize=$safeLimit"
            PlatformCatalog.MG -> {
                val switch = encode("""{"song":1,"album":0,"singer":0,"tagSong":1,"mv":0}""")
                "https://app.c.nf.migu.cn/MIGUM2.0/v1.0/content/search_all.do?text=$key&pageNo=$safePage&pageSize=$safeLimit&searchSwitch=$switch&isCorrectQuery=true"
            }
            else -> ""
        }
    }

    fun parse(
        platform: String,
        rawBody: String?,
        source: MusicSource,
        page: Int,
        limit: Int,
    ): PlatformSearchPage {
        if (rawBody.isNullOrBlank()) return PlatformSearchPage(emptyList(), 0, false)
        val offset = (page.coerceAtLeast(1) - 1) * limit.coerceAtLeast(1)
        return when (platform) {
            PlatformCatalog.WY -> parseWy(rawBody, source, offset, limit)
            PlatformCatalog.TX -> parseTx(rawBody, source, offset, limit)
            PlatformCatalog.KW -> parseKw(rawBody, source, offset, limit)
            PlatformCatalog.KG -> parseKg(rawBody, source, offset, limit)
            PlatformCatalog.MG -> parseMg(rawBody, source, offset, limit)
            else -> PlatformSearchPage(emptyList(), 0, false)
        }
    }

    /* ----------------------------- 网易云 ----------------------------- */

    private fun parseWy(rawBody: String, source: MusicSource, offset: Int, limit: Int): PlatformSearchPage {
        val tracks = NeteaseSearchParser.parse(rawBody, source, PlatformCatalog.WY, limit)
        val total = runCatching {
            JSONObject(rawBody).optJSONObject("result")?.optInt("songCount", 0) ?: 0
        }.getOrDefault(0)
        return pageResult(tracks, total, offset, limit)
    }

    /* ----------------------------- QQ 音乐 ----------------------------- */

    private fun parseTx(rawBody: String, source: MusicSource, offset: Int, limit: Int): PlatformSearchPage {
        val root = runCatching { JSONObject(rawBody) }.getOrNull() ?: return PlatformSearchPage(emptyList(), 0, false)
        val song = root.optJSONObject("data")?.optJSONObject("song") ?: return PlatformSearchPage(emptyList(), 0, false)
        val list = song.optJSONArray("list") ?: return PlatformSearchPage(emptyList(), 0, false)
        val total = song.optInt("totalnum", 0)
        val out = ArrayList<SourceTrack>(limit)
        for (i in 0 until list.length()) {
            if (out.size >= limit) break
            val item = list.optJSONObject(i) ?: continue
            val mid = text(item, "songmid").ifBlank { text(item, "mid") }
            val title = cleanText(text(item, "songname"))
            if (mid.isBlank() || title.isBlank()) continue
            val artist = namesOf(item.optJSONArray("singer")).ifBlank { "未知歌手" }
            val album = cleanText(text(item, "albumname")).ifBlank { "未知专辑" }
            val albumMid = text(item, "albummid")
            val durationMs = item.optLong("interval", 0L).coerceAtLeast(0L) * 1000L
            val cover = albumMid.takeIf { it.isNotBlank() }
                ?.let { "https://y.gtimg.cn/music/photo_new/T002R300x300M000${it}.jpg" }
            val strMediaMid = text(item, "strMediaMid").ifBlank { text(item, "media_mid") }
            val sizes = LinkedHashMap<String, Long>()
            item.optLong("size128", 0L).takeIf { it > 0L }?.let { sizes["128k"] = it }
            item.optLong("size320", 0L).takeIf { it > 0L }?.let { sizes["320k"] = it }
            item.optLong("sizeflac", 0L).takeIf { it > 0L }?.let { sizes["flac"] = it }
            item.optLong("sizeape", 0L).takeIf { it > 0L }?.let { sizes["ape"] = it }
            val extras = linkedMapOf<String, Any?>(
                "songmid" to mid,
                "mid" to mid,
                "strMediaMid" to strMediaMid,
                "songId" to item.optLong("songid", 0L),
                "albumId" to item.optLong("albumid", 0L),
                "albumMid" to albumMid,
            )
            out.add(buildTrack(source, PlatformCatalog.TX, mid, title, artist, album, durationMs, cover, extras, sizes))
        }
        return pageResult(out, total, offset, limit)
    }

    /* ----------------------------- 酷我音乐 ----------------------------- */

    private fun parseKw(rawBody: String, source: MusicSource, offset: Int, limit: Int): PlatformSearchPage {
        val root = runCatching { JSONObject(lenientJsToJson(rawBody)) }.getOrNull()
        if (root != null) {
            val list = root.optJSONArray("abslist") ?: return PlatformSearchPage(emptyList(), 0, false)
            val total = parseInt(text(root, "TOTAL"))
            val out = ArrayList<SourceTrack>(limit)
            for (i in 0 until list.length()) {
                if (out.size >= limit) break
                val item = list.optJSONObject(i) ?: continue
                val rid = text(item, "DC_TARGETID").ifBlank { text(item, "MUSICRID").removePrefix("MUSIC_") }
                val title = cleanText(text(item, "SONGNAME").ifBlank { text(item, "NAME") })
                if (rid.isBlank() || title.isBlank()) continue
                val artist = cleanText(text(item, "ARTIST").ifBlank { text(item, "AARTIST") }).ifBlank { "未知歌手" }
                val album = cleanText(text(item, "ALBUM")).ifBlank { "未知专辑" }
                val durationMs = parseInt(text(item, "DURATION")).coerceAtLeast(0) * 1000L
                val cover = httpsOrNull(text(item, "web_albumpic_short").ifBlank { text(item, "hts_pic").ifBlank { text(item, "PICPATH") } })
                val extras = linkedMapOf<String, Any?>(
                    "songmid" to rid,
                    "rid" to rid,
                    "songId" to rid,
                    "albumId" to text(item, "ALBUMID"),
                    "artistId" to text(item, "ARTISTID"),
                )
                out.add(buildTrack(source, PlatformCatalog.KW, rid, title, artist, album, durationMs, cover, extras, emptyMap()))
            }
            return pageResult(out, total, offset, limit)
        }
        return PlatformSearchPage(emptyList(), 0, false)
    }

    /* ----------------------------- 酷狗音乐 ----------------------------- */

    private fun parseKg(rawBody: String, source: MusicSource, offset: Int, limit: Int): PlatformSearchPage {
        val root = runCatching { JSONObject(rawBody) }.getOrNull() ?: return PlatformSearchPage(emptyList(), 0, false)
        val data = root.optJSONObject("data") ?: return PlatformSearchPage(emptyList(), 0, false)
        val total = data.optInt("total", 0)
        val list = data.optJSONArray("info") ?: return PlatformSearchPage(emptyList(), 0, false)
        val out = parseKgArray(list, source, limit)
        return pageResult(out, total, offset, limit)
    }

    fun parseKgArray(list: JSONArray, source: MusicSource, limit: Int = Int.MAX_VALUE): List<SourceTrack> {
        val out = ArrayList<SourceTrack>(minOf(list.length(), limit))
        for (i in 0 until list.length()) {
            if (out.size >= limit) break
            val item = list.optJSONObject(i) ?: continue
            val hash = text(item, "hash").ifBlank { text(item, "songmid") }
            if (hash.isBlank()) continue
            val filename = cleanText(text(item, "filename"))
            var title = cleanText(text(item, "songname"))
            var artist = cleanText(text(item, "singername"))
            if (title.isBlank() && filename.isNotBlank()) {
                val parts = filename.split(" - ", limit = 2)
                if (parts.size == 2) {
                    artist = artist.ifBlank { parts[0].trim() }
                    title = parts[1].trim()
                } else {
                    title = filename
                }
            }
            if (title.isBlank()) continue
            val album = cleanText(text(item, "album_name").ifBlank { text(item, "remark") }).ifBlank { "未知专辑" }
            val durationMs = item.optLong("duration", 0L).coerceAtLeast(0L) * 1000L
            val sizes = LinkedHashMap<String, Long>()
            item.optLong("filesize", 0L).takeIf { it > 0L }?.let { sizes["128k"] = it }
            item.optLong("320filesize", 0L).takeIf { it > 0L }?.let { sizes["320k"] = it }
            item.optLong("sqfilesize", 0L).takeIf { it > 0L }?.let { sizes["flac"] = it }
            val extras = linkedMapOf<String, Any?>(
                "hash" to hash,
                "songmid" to hash,
                "songId" to hash,
                "albumId" to text(item, "album_id"),
                "audioId" to text(item, "audio_id"),
                "filename" to filename,
                "320hash" to text(item, "320hash"),
                "sqhash" to text(item, "sqhash"),
                "320filesize" to item.optLong("320filesize", 0L),
                "sqfilesize" to item.optLong("sqfilesize", 0L),
            )
            out.add(
                buildTrack(
                    source = source,
                    platform = PlatformCatalog.KG,
                    songId = hash,
                    title = title,
                    artist = artist.ifBlank { "未知歌手" },
                    album = album,
                    durationMs = durationMs,
                    cover = null,
                    extras = extras,
                    sizes = sizes,
                )
            )
        }
        return out
    }

    /* ----------------------------- 咪咕音乐 ----------------------------- */

    private fun parseMg(rawBody: String, source: MusicSource, offset: Int, limit: Int): PlatformSearchPage {
        val root = runCatching { JSONObject(rawBody) }.getOrNull() ?: return PlatformSearchPage(emptyList(), 0, false)
        val data = root.optJSONObject("songResultData") ?: return PlatformSearchPage(emptyList(), 0, false)
        val total = parseInt(text(data, "totalCount"))
        val list = data.optJSONArray("result") ?: return PlatformSearchPage(emptyList(), 0, false)
        val out = ArrayList<SourceTrack>(limit)
        for (i in 0 until list.length()) {
            if (out.size >= limit) break
            val item = list.optJSONObject(i) ?: continue
            val copyrightId = text(item, "copyrightId").ifBlank { text(item, "songmid") }
            val title = cleanText(text(item, "name"))
            if (copyrightId.isBlank() || title.isBlank()) continue
            val artist = namesOf(item.optJSONArray("singers")).ifBlank { "未知歌手" }
            val albums = item.optJSONArray("albums")
            val album = albums?.optJSONObject(0)?.let { cleanText(text(it, "name")) }.orEmpty().ifBlank { "未知专辑" }
            val cover = pickMgCover(item.optJSONArray("imgItems"))
            val durationMs = parseMgDuration(item)
            val extras = linkedMapOf<String, Any?>(
                "copyrightId" to copyrightId,
                "songmid" to copyrightId,
                "songId" to copyrightId,
                "miguId" to text(item, "id"),
                "albumId" to albums?.optJSONObject(0)?.let { text(it, "id") }.orEmpty(),
            )
            out.add(buildTrack(source, PlatformCatalog.MG, copyrightId, title, artist, album, durationMs, cover, extras, emptyMap()))
        }
        return pageResult(out, total, offset, limit)
    }

    private fun pickMgCover(items: JSONArray?): String? {
        if (items == null) return null
        var fallback: String? = null
        for (i in 0 until items.length()) {
            val obj = items.optJSONObject(i) ?: continue
            val img = text(obj, "img")
            if (img.isBlank()) continue
            val url = httpsOrNull(img) ?: continue
            if (text(obj, "imgSizeType") == "03") return url
            if (fallback == null) fallback = url
        }
        return fallback
    }

    private fun parseMgDuration(item: JSONObject): Long {
        val durations = item.optJSONArray("newRateFormats") ?: item.optJSONArray("rateFormats")
        if (durations != null) {
            for (i in 0 until durations.length()) {
                val d = durations.optJSONObject(i) ?: continue
                val ms = d.optLong("duration", 0L)
                if (ms > 0L) return if (ms < 10000L) ms * 1000L else ms
            }
        }
        val raw = item.optLong("duration", 0L)
        return if (raw in 1..10000) raw * 1000L else raw.coerceAtLeast(0L)
    }

    /* ----------------------------- 公共构建 ----------------------------- */

    private fun pageResult(tracks: List<SourceTrack>, total: Int, offset: Int, limit: Int): PlatformSearchPage {
        val hasMore = if (total > 0) offset + tracks.size < total else tracks.size >= limit
        return PlatformSearchPage(tracks, total, hasMore)
    }

    private fun buildTrack(
        source: MusicSource,
        platform: String,
        songId: String,
        title: String,
        artist: String,
        album: String,
        durationMs: Long,
        cover: String?,
        extras: Map<String, Any?>,
        sizes: Map<String, Long>,
    ): SourceTrack {
        val info = JSONObject().apply {
            put("name", title)
            put("title", title)
            put("singer", artist)
            put("artist", artist)
            put("source", platform)
            put("songmid", songId)
            put("songId", songId)
            put("id", songId)
            put("albumName", album)
            put("album", album)
            put("duration", durationMs)
            put("interval", durationMs / 1000L)
            put("img", cover ?: "")
            extras.forEach { (k, v) -> if (v != null) put(k, v) }
            val typeArr = JSONArray()
            val typeObj = JSONObject()
            if (sizes.isEmpty()) {
                typeArr.put(JSONObject().put("type", "128k"))
                typeObj.put("128k", JSONObject().put("size", JSONObject.NULL))
            } else {
                sizes.forEach { (q, size) ->
                    typeArr.put(JSONObject().put("type", q))
                    typeObj.put(q, JSONObject().put("size", size))
                }
            }
            put("types", typeArr)
            put("_types", typeObj)
        }
        return SourceTrack(
            sourceId = source.id,
            sourceName = source.name,
            platform = platform,
            songId = songId,
            title = title,
            artist = artist,
            album = album,
            durationMs = durationMs.coerceAtLeast(0L),
            artworkUrl = cover,
            infoJson = info.toString(),
        )
    }

    /* ----------------------------- 工具 ----------------------------- */

    private fun text(obj: JSONObject, key: String): String =
        if (obj.isNull(key)) "" else obj.optString(key).orEmpty().trim()

    private fun parseInt(raw: String?): Int = raw?.trim()?.toIntOrNull() ?: 0

    private fun namesOf(array: JSONArray?): String {
        if (array == null) return ""
        val names = ArrayList<String>()
        for (i in 0 until array.length()) {
            when (val value = array.opt(i)) {
                is String -> if (value.isNotBlank()) names.add(value.trim())
                is JSONObject -> {
                    val name = text(value, "name").ifBlank { text(value, "nickname") }
                    if (name.isNotBlank()) names.add(name)
                }
            }
        }
        return names.joinToString("/")
    }

    fun cleanText(raw: String?): String {
        val value = raw.orEmpty()
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace(Regex("<[^>]+>"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
        return value
    }

    private fun httpsOrNull(raw: String?): String? {
        val value = raw?.trim().orEmpty()
        if (value.isBlank()) return null
        return when {
            value.startsWith("https://") -> value
            value.startsWith("http://") -> "https://" + value.removePrefix("http://")
            value.startsWith("//") -> "https:$value"
            else -> null
        }
    }

    /** 酷我搜索接口返回的是单引号 JS 对象字面量，这里转换成标准 JSON 供 JSONObject 解析。 */
    fun lenientJsToJson(input: String): String {
        val sb = StringBuilder(input.length + 32)
        var i = 0
        while (i < input.length) {
            val c = input[i]
            when (c) {
                '\'' -> {
                    sb.append('"')
                    i++
                    while (i < input.length) {
                        val ch = input[i]
                        if (ch == '\\' && i + 1 < input.length) {
                            val next = input[i + 1]
                            if (next == '\'') {
                                sb.append('\'')
                            } else {
                                sb.append('\\').append(next)
                            }
                            i += 2
                        } else if (ch == '"') {
                            sb.append("\\\"")
                            i++
                        } else if (ch == '\'') {
                            sb.append('"')
                            i++
                            break
                        } else if (ch == '\n') {
                            sb.append("\\n")
                            i++
                        } else if (ch == '\r') {
                            sb.append("\\r")
                            i++
                        } else if (ch == '\t') {
                            sb.append("\\t")
                            i++
                        } else {
                            sb.append(ch)
                            i++
                        }
                    }
                }
                '"' -> {
                    sb.append(c)
                    i++
                    while (i < input.length) {
                        val ch = input[i]
                        sb.append(ch)
                        i++
                        if (ch == '\\' && i < input.length) {
                            sb.append(input[i])
                            i++
                        } else if (ch == '"') {
                            break
                        }
                    }
                }
                else -> {
                    sb.append(c)
                    i++
                }
            }
        }
        return sb.toString()
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
}

/** 歌单搜索：网易云与酷狗。 */
object PlatformPlaylistParser {
    fun searchUrl(platform: String, keyword: String, page: Int, limit: Int): String {
        val safePage = page.coerceAtLeast(1)
        val safeLimit = limit.coerceIn(1, 50)
        val key = URLEncoder.encode(keyword, "UTF-8")
        return when (platform) {
            PlatformCatalog.WY -> "https://music.163.com/api/search/get/web?s=$key&type=1000&limit=$safeLimit&offset=${(safePage - 1) * safeLimit}"
            PlatformCatalog.KG -> "http://mobilecdn.kugou.com/api/v3/search/special?keyword=$key&page=$safePage&pagesize=$safeLimit"
            else -> ""
        }
    }

    fun referer(platform: String): String? = when (platform) {
        PlatformCatalog.WY -> "https://music.163.com/"
        else -> null
    }

    fun parse(
        platform: String,
        rawBody: String?,
        source: MusicSource,
        page: Int,
        limit: Int,
    ): PlatformPlaylistPage {
        if (rawBody.isNullOrBlank()) return PlatformPlaylistPage(emptyList(), 0, false)
        val offset = (page.coerceAtLeast(1) - 1) * limit.coerceAtLeast(1)
        return when (platform) {
            PlatformCatalog.WY -> parseWy(rawBody, source, offset, limit)
            PlatformCatalog.KG -> parseKg(rawBody, source, offset, limit)
            else -> PlatformPlaylistPage(emptyList(), 0, false)
        }
    }

    private fun parseWy(rawBody: String, source: MusicSource, offset: Int, limit: Int): PlatformPlaylistPage {
        val playlists = NeteasePlaylistParser.parsePlaylists(rawBody, source, PlatformCatalog.WY, limit)
        val total = runCatching {
            JSONObject(rawBody).optJSONObject("result")?.optInt("playlistCount", 0) ?: 0
        }.getOrDefault(0)
        val hasMore = if (total > 0) offset + playlists.size < total else playlists.size >= limit
        return PlatformPlaylistPage(playlists, total, hasMore)
    }

    private fun parseKg(rawBody: String, source: MusicSource, offset: Int, limit: Int): PlatformPlaylistPage {
        val root = runCatching { JSONObject(rawBody) }.getOrNull() ?: return PlatformPlaylistPage(emptyList(), 0, false)
        val data = root.optJSONObject("data") ?: return PlatformPlaylistPage(emptyList(), 0, false)
        val total = data.optInt("total", 0)
        val list = data.optJSONArray("info") ?: return PlatformPlaylistPage(emptyList(), 0, false)
        val out = ArrayList<SourcePlaylist>(minOf(list.length(), limit))
        for (i in 0 until list.length()) {
            if (out.size >= limit) break
            val item = list.optJSONObject(i) ?: continue
            val id = item.optLong("specialid", 0L)
            val name = MultiPlatformSearchParser.cleanText(item.optString("specialname"))
            if (id <= 0L || name.isBlank()) continue
            val img = if (item.isNull("imgurl")) "" else item.optString("imgurl").orEmpty()
            val cover = img.replace("{size}", "400").let {
                when {
                    it.startsWith("http://") -> "https://" + it.removePrefix("http://")
                    it.startsWith("http://") -> it
                    it.startsWith("https://") -> it
                    else -> null
                }
            }
            out.add(
                SourcePlaylist(
                    sourceId = source.id,
                    sourceName = source.name,
                    platform = PlatformCatalog.KG,
                    playlistId = id.toString(),
                    name = name,
                    creator = if (item.isNull("nickname")) "" else item.optString("nickname").orEmpty().trim(),
                    coverUrl = cover,
                    trackCount = item.optInt("songcount", 0).coerceAtLeast(0),
                    description = MultiPlatformSearchParser.cleanText(if (item.isNull("intro")) "" else item.optString("intro")).take(180),
                    playCount = item.optLong("playcount", 0L).coerceAtLeast(0L),
                )
            )
        }
        val hasMore = if (total > 0) offset + out.size < total else out.size >= limit
        return PlatformPlaylistPage(out, total, hasMore)
    }

    fun kgSpecialSongsUrl(playlistId: String, page: Int, pageSize: Int = 100): String =
        "http://mobilecdn.kugou.com/api/v3/special/song?specialid=${URLEncoder.encode(playlistId, "UTF-8")}&page=${page.coerceAtLeast(1)}&pagesize=${pageSize.coerceIn(1, 100)}&version=8997"

    fun parseKgSpecialSongs(rawBody: String?, source: MusicSource): Pair<List<SourceTrack>, Int> {
        if (rawBody.isNullOrBlank()) return emptyList<SourceTrack>() to 0
        val root = runCatching { JSONObject(rawBody) }.getOrNull() ?: return emptyList<SourceTrack>() to 0
        val data = root.optJSONObject("data") ?: return emptyList<SourceTrack>() to 0
        val total = data.optInt("total", 0)
        val list = data.optJSONArray("info") ?: return emptyList<SourceTrack>() to total
        val tracks = MultiPlatformSearchParser.parseKgArray(list, source, Int.MAX_VALUE)
        return tracks to total
    }
}