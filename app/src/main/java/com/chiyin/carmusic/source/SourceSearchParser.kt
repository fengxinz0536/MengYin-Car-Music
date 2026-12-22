package com.chiyin.carmusic.source

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.net.URLEncoder

/** 从脚本可选扩展 action=search 的返回中提取曲目。 */
object SourceExtensionSearchParser {
    fun parse(rawJson: String?, source: MusicSource, platform: String): List<SourceTrack> {
        if (rawJson.isNullOrBlank()) return emptyList()
        val root = runCatching { JSONTokener(rawJson).nextValue() }.getOrNull() ?: return emptyList()
        val array = when (root) {
            is JSONArray -> root
            is JSONObject -> sequenceOf("songs", "list", "data", "results", "tracks")
                .mapNotNull { root.optJSONArray(it) }
                .firstOrNull()
                ?: return emptyList()
            else -> return emptyList()
        }
        val out = ArrayList<SourceTrack>(array.length())
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val songId = firstText(item, "songmid", "id", "songId", "mid", "hash")
            val title = firstText(item, "name", "title", "songName")
            if (songId.isBlank() || title.isBlank()) continue
            val artist = firstText(item, "singer", "artist", "artists", "author")
            val album = firstText(item, "albumName", "album")
            val durationRaw = item.optLong("durationMs", item.optLong("duration", item.optLong("interval", 0L)))
            val durationMs = if (durationRaw in 1..10000) durationRaw * 1000 else durationRaw
            val artwork = firstText(item, "img", "pic", "picUrl", "artwork", "cover").takeIf { it.isNotBlank() }
            out.add(
                SourceTrack(
                    sourceId = source.id,
                    sourceName = source.name,
                    platform = platform,
                    songId = songId,
                    title = title,
                    artist = artist,
                    album = album,
                    durationMs = durationMs.coerceAtLeast(0L),
                    artworkUrl = artwork,
                    infoJson = item.toString(),
                )
            )
        }
        return out
    }

    private fun firstText(obj: JSONObject, vararg keys: String): String {
        for (key in keys) {
            if (obj.isNull(key)) continue
            when (val value = obj.opt(key)) {
                is String -> if (value.isNotBlank()) return value.trim()
                is JSONArray -> {
                    val names = ArrayList<String>()
                    for (i in 0 until value.length()) {
                        when (val elem = value.opt(i)) {
                            is String -> names.add(elem)
                            is JSONObject -> names.add(firstText(elem, "name", "title"))
                        }
                    }
                    val joined = names.filter { it.isNotBlank() }.joinToString("/")
                    if (joined.isNotBlank()) return joined
                }
                is Number -> return value.toString()
            }
        }
        return ""
    }
}

/** 不内置任何音频地址：只通过公开搜索接口获取歌曲元数据，真实播放地址由用户导入的源解析。 */
object NeteaseSearchParser {
    fun searchUrl(keyword: String, limit: Int = 20): String =
        "https://music.163.com/api/search/get/web?s=${URLEncoder.encode(keyword, "UTF-8")}&type=1&limit=${limit.coerceIn(1, 50)}&offset=0"

    fun parse(rawBody: String?, source: MusicSource, platform: String = "wy", limit: Int = 20): List<SourceTrack> {
        if (rawBody.isNullOrBlank()) return emptyList()
        val root = runCatching { JSONObject(rawBody) }.getOrNull() ?: return emptyList()
        val songs = root.optJSONObject("result")?.optJSONArray("songs") ?: return emptyList()
        val out = ArrayList<SourceTrack>(minOf(songs.length(), limit))
        var i = 0
        while (i < songs.length() && out.size < limit) {
            i++
            val song = songs.optJSONObject(i - 1) ?: continue
            val id = song.optLong("id", 0L)
            if (id <= 0L) continue
            val title = song.optString("name").trim()
            if (title.isBlank()) continue
            val artists = song.optJSONArray("artists")
            val artist = buildList {
                if (artists != null) {
                    for (j in 0 until artists.length()) {
                        val name = artists.optJSONObject(j)?.optString("name").orEmpty()
                        if (name.isNotBlank()) add(name)
                    }
                }
            }.joinToString("/").ifBlank { "未知歌手" }
            val albumObj = song.optJSONObject("album")
            val album = albumObj?.optString("name").orEmpty().ifBlank { "未知专辑" }
            val durationMs = song.optLong("duration", 0L).coerceAtLeast(0L)
            val cover = albumObj?.optString("picUrl").orEmpty().takeIf { it.startsWith("http") }
            val info = JSONObject().apply {
                put("name", title)
                put("singer", artist)
                put("artist", artist)
                put("source", platform)
                put("songmid", id.toString())
                put("songId", id.toString())
                put("id", id)
                put("albumName", album)
                put("album", album)
                put("albumId", albumObj?.optLong("id", 0L) ?: 0L)
                put("duration", durationMs)
                put("interval", durationMs / 1000)
                put("img", cover ?: "")
                put("types", JSONArray().put(JSONObject().put("type", "128k")))
                put("_types", JSONObject().put("128k", JSONObject().put("size", JSONObject.NULL)))
            }
            out.add(
                SourceTrack(
                    sourceId = source.id,
                    sourceName = source.name,
                    platform = platform,
                    songId = id.toString(),
                    title = title,
                    artist = artist,
                    album = album,
                    durationMs = durationMs,
                    artworkUrl = cover,
                    infoJson = info.toString(),
                )
            )
        }
        return out
    }
}

/** 网易云公开歌单搜索 / 歌单详情解析；只获取歌单元数据，播放地址仍由已启用源解析。 */
object NeteasePlaylistParser {
    fun searchUrl(keyword: String, limit: Int = 20): String =
        "https://music.163.com/api/search/get/web?s=${URLEncoder.encode(keyword, "UTF-8")}&type=1000&limit=${limit.coerceIn(1, 50)}&offset=0"

    fun detailUrl(playlistId: String): String =
        "https://music.163.com/api/v6/playlist/detail?id=${URLEncoder.encode(playlistId, "UTF-8")}&n=1000"

    fun parsePlaylists(
        rawBody: String?,
        source: MusicSource,
        platform: String = "wy",
        limit: Int = 20,
    ): List<SourcePlaylist> {
        if (rawBody.isNullOrBlank()) return emptyList()
        val root = runCatching { JSONObject(rawBody) }.getOrNull() ?: return emptyList()
        val playlists = root.optJSONObject("result")?.optJSONArray("playlists") ?: return emptyList()
        val out = ArrayList<SourcePlaylist>(minOf(playlists.length(), limit.coerceAtLeast(0)))
        var i = 0
        while (i < playlists.length() && out.size < limit) {
            val item = playlists.optJSONObject(i++) ?: continue
            val id = item.optLong("id", 0L)
            val name = text(item, "name")
            if (id <= 0L || name.isBlank()) continue
            val creator = item.optJSONObject("creator")?.let { text(it, "nickname") }.orEmpty()
            out.add(
                SourcePlaylist(
                    sourceId = source.id,
                    sourceName = source.name,
                    platform = platform,
                    playlistId = id.toString(),
                    name = name,
                    creator = creator,
                    coverUrl = httpsOrNull(text(item, "coverImgUrl")),
                    trackCount = item.optInt("trackCount", 0).coerceAtLeast(0),
                    description = text(item, "description").take(180),
                    playCount = item.optLong("playCount", 0L).coerceAtLeast(0L),
                )
            )
        }
        return out
    }

    /** 批量歌曲详情：歌单详情接口对非榜单歌单只返回前 10 首，需要用 trackIds 补全全部曲目。 */
    fun songDetailUrl(ids: List<String>): String =
        "https://music.163.com/api/song/detail?ids=${URLEncoder.encode(ids.joinToString(",", "[", "]"), "UTF-8")}"

    fun parseDetailTrackIds(rawBody: String?, limit: Int = 500): List<String> {
        if (rawBody.isNullOrBlank()) return emptyList()
        val root = runCatching { JSONObject(rawBody) }.getOrNull() ?: return emptyList()
        val playlist = root.optJSONObject("playlist") ?: return emptyList()
        val out = LinkedHashSet<String>()
        val trackIds = playlist.optJSONArray("trackIds")
        if (trackIds != null) {
            var i = 0
            while (i < trackIds.length() && out.size < limit) {
                val item = trackIds.optJSONObject(i++) ?: continue
                val id = item.optLong("id", 0L)
                if (id > 0L) out.add(id.toString())
            }
        }
        if (out.isEmpty()) {
            val tracks = playlist.optJSONArray("tracks")
            if (tracks != null) {
                var i = 0
                while (i < tracks.length() && out.size < limit) {
                    val id = tracks.optJSONObject(i++)?.optLong("id", 0L) ?: continue
                    if (id > 0L) out.add(id.toString())
                }
            }
        }
        return out.toList()
    }

    /** 解析 /api/song/detail 返回的 songs 数组（字段 artists / album / duration）。 */
    fun parseSongDetailTracks(
        rawBody: String?,
        source: MusicSource,
        platform: String = "wy",
        limit: Int = 200,
    ): List<SourceTrack> {
        if (rawBody.isNullOrBlank()) return emptyList()
        val root = runCatching { JSONObject(rawBody) }.getOrNull() ?: return emptyList()
        val songs = root.optJSONArray("songs") ?: return emptyList()
        val out = ArrayList<SourceTrack>(minOf(songs.length(), limit.coerceAtLeast(0)))
        var i = 0
        while (i < songs.length() && out.size < limit) {
            val song = songs.optJSONObject(i++) ?: continue
            val id = song.optLong("id", 0L)
            val title = text(song, "name")
            if (id <= 0L || title.isBlank()) continue
            val artist = namesOf(song.optJSONArray("artists") ?: song.optJSONArray("ar")).ifBlank { "未知歌手" }
            val albumObj = song.optJSONObject("album") ?: song.optJSONObject("al")
            val album = albumObj?.let { text(it, "name") }.orEmpty().ifBlank { "未知专辑" }
            val durationMs = song.optLong("duration", song.optLong("dt", 0L)).coerceAtLeast(0L)
            val cover = httpsOrNull(albumObj?.let { text(it, "picUrl") })
            out.add(buildTrack(song, source, platform, id, title, artist, album, durationMs, cover, albumObj))
        }
        return out
    }

    fun parseDetailTracks(
        rawBody: String?,
        source: MusicSource,
        platform: String = "wy",
        limit: Int = 1000,
    ): List<SourceTrack> {
        if (rawBody.isNullOrBlank()) return emptyList()
        val root = runCatching { JSONObject(rawBody) }.getOrNull() ?: return emptyList()
        val tracks = root.optJSONObject("playlist")?.optJSONArray("tracks") ?: return emptyList()
        val out = ArrayList<SourceTrack>(minOf(tracks.length(), limit.coerceAtLeast(0)))
        var i = 0
        while (i < tracks.length() && out.size < limit) {
            val song = tracks.optJSONObject(i++) ?: continue
            val id = song.optLong("id", 0L)
            val title = text(song, "name")
            if (id <= 0L || title.isBlank()) continue
            val artist = namesOf(song.optJSONArray("ar") ?: song.optJSONArray("artists")).ifBlank { "未知歌手" }
            val albumObj = song.optJSONObject("al") ?: song.optJSONObject("album")
            val album = albumObj?.let { text(it, "name") }.orEmpty().ifBlank { "未知专辑" }
            val durationMs = song.optLong("dt", song.optLong("duration", 0L)).coerceAtLeast(0L)
            val cover = httpsOrNull(albumObj?.let { text(it, "picUrl") })
            out.add(buildTrack(song, source, platform, id, title, artist, album, durationMs, cover, albumObj))
        }
        return out
    }

    private fun buildTrack(
        song: JSONObject,
        source: MusicSource,
        platform: String,
        id: Long,
        title: String,
        artist: String,
        album: String,
        durationMs: Long,
        cover: String?,
        albumObj: JSONObject?,
    ): SourceTrack {
        val info = JSONObject().apply {
            put("name", title)
            put("singer", artist)
            put("artist", artist)
            put("source", platform)
            put("songmid", id.toString())
            put("songId", id.toString())
            put("id", id)
            put("albumName", album)
            put("album", album)
            put("albumId", albumObj?.optLong("id", 0L) ?: 0L)
            put("duration", durationMs)
            put("interval", durationMs / 1000)
            put("img", cover ?: "")
            put("types", JSONArray().put(JSONObject().put("type", "128k")))
            put("_types", JSONObject().put("128k", JSONObject().put("size", JSONObject.NULL)))
        }
        return SourceTrack(
            sourceId = source.id,
            sourceName = source.name,
            platform = platform,
            songId = id.toString(),
            title = title,
            artist = artist,
            album = album,
            durationMs = durationMs,
            artworkUrl = cover,
            infoJson = info.toString(),
        )
    }

    private fun text(obj: JSONObject, key: String): String =
        if (obj.isNull(key)) "" else obj.optString(key).orEmpty().trim()

    private fun namesOf(array: JSONArray?): String {
        if (array == null) return ""
        val names = ArrayList<String>()
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val name = obj.optString("name").trim()
            if (name.isNotBlank()) names.add(name)
        }
        return names.joinToString("/")
    }

    private fun httpsOrNull(raw: String?): String? {
        val value = raw?.trim().orEmpty()
        if (value.isBlank()) return null
        return when {
            value.startsWith("https://") -> value
            value.startsWith("http://") -> "https://" + value.removePrefix("http://")
            else -> null
        }
    }
}
