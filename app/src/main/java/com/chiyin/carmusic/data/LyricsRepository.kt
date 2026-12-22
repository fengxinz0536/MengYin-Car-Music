package com.chiyin.carmusic.data

import android.content.Context
import android.util.LruCache
import com.chiyin.carmusic.source.SourceCache
import com.chiyin.carmusic.util.LyricsEncoding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

object LyricsRepository {
    private fun memoryKey(track: Track): String =
        if (track.isOnline) {
            "online:${track.sourceId.orEmpty()}:${track.id}"
        } else {
            (track.path?.takeIf { it.isNotBlank() } ?: track.uri.toString()) + "|" + track.title
        }

    /** 最近播放歌曲的歌词内存缓存：再次点同一首歌时直接命中，不再出现“正在匹配歌词”。 */
    private val memory = LruCache<String, String>(32)

    fun cachedInMemory(track: Track): String? = memory.get(memoryKey(track))?.takeIf { it.isNotBlank() }

    fun putMemory(track: Track, raw: String) {
        if (raw.isNotBlank()) memory.put(memoryKey(track), raw)
    }

    /**
     * 仅读取本地资源（同目录 .lrc + 已经落盘的在线匹配缓存），不发起网络请求。
     * 手动换源过的曲目优先使用在线匹配结果，避免又回到可能错误的本地歌词。
     */
    fun loadCachedOnly(context: Context, track: Track): String {
        if (track.isOnline) {
            val cached = SourceCache.readLyrics(context, track).orEmpty().ifBlank {
                OnlineMediaRepository.readCachedLyrics(context, track).orEmpty()
            }
            if (cached.isNotBlank()) memory.put(memoryKey(track), cached)
            return cached
        }
        val cachedOnline = OnlineMediaRepository.readCachedLyrics(context, track)
        if (!cachedOnline.isNullOrBlank() && OnlineMediaRepository.hasManualLyricsOverride(context, track)) {
            memory.put(memoryKey(track), cachedOnline)
            return cachedOnline
        }
        val local = loadLocal(context, track)
        if (local.isNotBlank()) {
            memory.put(memoryKey(track), local)
            return local
        }
        if (!cachedOnline.isNullOrBlank()) {
            memory.put(memoryKey(track), cachedOnline)
            return cachedOnline
        }
        return ""
    }

    suspend fun loadForTrack(context: Context, track: Track): String = withContext(Dispatchers.IO) {
        if (track.isOnline) return@withContext loadCachedOnly(context, track)
        cachedInMemory(track)?.let { return@withContext it }
        val cached = loadCachedOnly(context, track)
        if (cached.isNotBlank()) return@withContext cached
        // 本地与已下载缓存都没有时，才联网匹配并写入本地歌词索引。
        val online = OnlineMediaRepository.fetchLyrics(context, track).orEmpty()
        if (online.isNotBlank()) memory.put(memoryKey(track), online)
        online
    }

    /** 手动点击刷新：强制换下一个在线渠道并更新本地索引。 */
    suspend fun reloadOnline(context: Context, track: Track): LyricsReloadResult = withContext(Dispatchers.IO) {
        val result = OnlineMediaRepository.refreshLyrics(context, track)
        if (result.raw.isNotBlank()) {
            memory.put(memoryKey(track), result.raw)
        }
        result
    }

    private fun loadLocal(context: Context, track: Track): String {
        // SAF 文件夹扫描时已经找到同目录同名 .lrc，直接通过 content URI 读取。
        val lyricsUri = track.lyricsUri
        if (!lyricsUri.isNullOrBlank()) {
            val viaUri = runCatching {
                context.contentResolver.openInputStream(android.net.Uri.parse(lyricsUri))?.use { input ->
                    val bytes = input.readBytes()
                    if (bytes.size > 2 * 1024 * 1024) return@use ""
                    LyricsEncoding.repairMojibake(LyricsEncoding.decode(bytes))
                }.orEmpty()
            }.getOrDefault("")
            if (viaUri.isNotBlank()) return viaUri
        }
        val path = track.path ?: return ""
        val file = File(path)
        val dir = file.parentFile ?: return ""
        val baseName = file.nameWithoutExtension
        val artist = track.artist.trim()
        val title = track.title.trim()
        val wantedNames = buildSet {
            add("$baseName.lrc")
            add("$title.lrc")
            if (artist.isNotBlank() && artist != "未知歌手" && title.isNotBlank()) {
                add("$artist - $title.lrc")
                add("$title - $artist.lrc")
                add("$artist-$title.lrc")
                add("$title-$artist.lrc")
            }
        }.map { it.lowercase() }.toSet()
        val sidecar = dir.listFiles()
            ?.firstOrNull { it.isFile && it.length() in 1..(2 * 1024 * 1024) && it.name.lowercase() in wantedNames }
            ?: return ""
        return runCatching {
            LyricsEncoding.repairMojibake(LyricsEncoding.decode(sidecar.readBytes()))
        }.getOrDefault("")
    }
}
