package com.chiyin.carmusic.data

import android.net.Uri
import com.chiyin.carmusic.playback.PlaybackSnapshot
import org.json.JSONArray
import org.json.JSONObject

/** 把播放现场编码成一段 JSON 存入 DataStore，避免依赖额外的序列化库。 */
object PlaybackStateCodec {

    fun encode(snapshot: PlaybackSnapshot): String = runCatching {
        val queue = JSONArray()
        snapshot.queue.forEach { track ->
            queue.put(JSONObject().apply {
                put("id", track.id)
                put("uri", track.uri.toString())
                put("title", track.title)
                put("artist", track.artist)
                put("album", track.album)
                put("durationMs", track.durationMs)
                put("albumId", track.albumId)
                put("path", track.path ?: JSONObject.NULL)
                put("isOnline", track.isOnline)
                put("sourceName", track.sourceName ?: JSONObject.NULL)
                put("lyricsUri", track.lyricsUri ?: JSONObject.NULL)
                put("coverUri", track.coverUri ?: JSONObject.NULL)
                put("sourceId", track.sourceId ?: JSONObject.NULL)
                put("sourceKey", track.sourceKey ?: JSONObject.NULL)
                put("sourceInfoJson", track.sourceInfoJson ?: JSONObject.NULL)
                put("artworkUrl", track.artworkUrl ?: JSONObject.NULL)
            })
        }
        JSONObject().apply {
            put("index", snapshot.index)
            put("positionMs", snapshot.positionMs)
            put("wasPlaying", snapshot.wasPlaying)
            put("queue", queue)
        }.toString()
    }.getOrDefault("")

    fun decode(raw: String?): PlaybackSnapshot? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            val root = JSONObject(raw)
            val array = root.optJSONArray("queue") ?: return null
            val tracks = ArrayList<Track>(array.length())
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val uri = item.optNullableString("uri") ?: continue
                tracks.add(
                    Track(
                        id = item.optLong("id"),
                        uri = Uri.parse(uri),
                        title = item.optString("title", "未知歌曲").ifBlank { "未知歌曲" },
                        artist = item.optString("artist", "未知歌手").ifBlank { "未知歌手" },
                        album = item.optString("album", "未知专辑").ifBlank { "未知专辑" },
                        durationMs = item.optLong("durationMs").coerceAtLeast(0L),
                        albumId = item.optLong("albumId", -1L),
                        path = item.optNullableString("path"),
                        isOnline = item.optBoolean("isOnline", false),
                        sourceName = item.optNullableString("sourceName"),
                        lyricsUri = item.optNullableString("lyricsUri"),
                        coverUri = item.optNullableString("coverUri"),
                        sourceId = item.optNullableString("sourceId"),
                        sourceKey = item.optNullableString("sourceKey"),
                        sourceInfoJson = item.optNullableString("sourceInfoJson"),
                        artworkUrl = item.optNullableString("artworkUrl"),
                    )
                )
            }
            if (tracks.isEmpty()) return null
            val index = root.optInt("index", 0).coerceIn(0, tracks.lastIndex)
            val position = root.optLong("positionMs", 0L).coerceAtLeast(0L)
            // 旧版快照没有 wasPlaying：默认按“上次在播放”处理，升级后即可自动续播。
            val wasPlaying = root.optBoolean("wasPlaying", true)
            PlaybackSnapshot(tracks, index, position, wasPlaying)
        }.getOrNull()
    }

    private fun JSONObject.optNullableString(name: String): String? {
        if (isNull(name)) return null
        return optString(name).takeIf { it.isNotEmpty() }
    }
}
