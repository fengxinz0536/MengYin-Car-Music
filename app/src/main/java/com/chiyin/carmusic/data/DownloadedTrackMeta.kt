package com.chiyin.carmusic.data

import android.content.Context
import org.json.JSONObject

/**
 * 记录在线下载时的歌曲信息（标题/歌手/专辑）。
 * 部分音源返回的音频文件内部 ID3 标签会把标题和歌手写反，本地扫描时用这里记录的
 * 原始搜索元数据覆盖，保证歌曲列表、播放页和歌词匹配都显示正确的歌手与歌名。
 */
object DownloadedTrackMeta {
    private const val PREFS = "moyin_download_meta"
    private const val KEY_TRACKS = "tracks"
    private const val MAX_RECORDS = 800

    data class Meta(
        val title: String,
        val artist: String,
        val album: String? = null,
    )

    fun save(context: Context, fileName: String, title: String, artist: String, album: String?) {
        val key = normalizeKey(fileName)
        val cleanTitle = title.trim()
        if (key.isBlank() || cleanTitle.isBlank()) return
        runCatching {
            val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val root = runCatching { JSONObject(prefs.getString(KEY_TRACKS, "{}") ?: "{}") }
                .getOrDefault(JSONObject())
            root.remove(key)
            root.put(key, JSONObject().apply {
                put("title", cleanTitle)
                put("artist", artist.trim().ifBlank { "未知歌手" })
                if (!album.isNullOrBlank() && album != "未知专辑") put("album", album.trim())
            })
            while (root.length() > MAX_RECORDS) {
                val first = root.keys().next()
                root.remove(first)
            }
            prefs.edit().putString(KEY_TRACKS, root.toString()).apply()
        }
    }

    fun loadAll(context: Context): Map<String, Meta> {
        return runCatching {
            val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val root = JSONObject(prefs.getString(KEY_TRACKS, "{}") ?: "{}")
            val out = HashMap<String, Meta>(root.length())
            val keys = root.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val item = root.optJSONObject(key) ?: continue
                val title = item.optString("title").trim()
                if (title.isEmpty()) continue
                val artist = item.optString("artist").trim().ifBlank { "未知歌手" }
                val album = item.optString("album").trim().takeIf { it.isNotEmpty() }
                out[key] = Meta(title, artist, album)
            }
            out
        }.getOrDefault(emptyMap())
    }

    internal fun normalizeKey(fileName: String): String =
        fileName.substringAfterLast('/').substringAfterLast('\\').trim().lowercase()
}