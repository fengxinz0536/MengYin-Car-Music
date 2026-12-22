package com.chiyin.carmusic.source

import android.content.Context
import android.net.Uri
import com.chiyin.carmusic.data.OnlineMediaRepository
import com.chiyin.carmusic.data.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

data class OnlineSearchOutcome(
    val groups: List<SourceSearchGroup> = emptyList(),
    val error: String? = null,
    val hasEnabledSource: Boolean = true,
    val platform: String = "",
    val page: Int = 1,
    val hasMore: Boolean = false,
    val total: Int = -1,
) {
    val isEmpty: Boolean get() = groups.all { it.tracks.isEmpty() }
}

data class OnlinePlaylistSearchOutcome(
    val groups: List<SourcePlaylistGroup> = emptyList(),
    val error: String? = null,
    val hasEnabledSource: Boolean = true,
    val platform: String = "",
    val page: Int = 1,
    val hasMore: Boolean = false,
    val total: Int = -1,
) {
    val isEmpty: Boolean get() = groups.all { it.playlists.isEmpty() }
}

/** 自定义源生命周期、联网解析与缓存统一入口。 */
class MusicSourceManager(private val context: Context) {
    private val store = SourceStore(context)
    private val http = SourceHttp()
    private val runtimes = ConcurrentHashMap<String, QuickJsSourceRuntime>()
    private val runtimeLocks = ConcurrentHashMap<String, Mutex>()

    val sources: Flow<List<MusicSource>> = store.sources

    suspend fun currentSources(): List<MusicSource> = store.current()

    suspend fun importScript(uri: Uri): Result<MusicSource> = withContext(Dispatchers.IO) {
        finishImport(store.importFromUri(uri))
    }

    /** 从 http/https 直链下载洛雪兼容 JS 脚本并初始化，逻辑与本地导入一致。 */
    suspend fun importScriptFromUrl(rawUrl: String): Result<MusicSource> = withContext(Dispatchers.IO) {
        val url = rawUrl.trim()
        if (url.isEmpty()) return@withContext Result.failure(IllegalArgumentException("请输入音乐源链接"))
        if (!url.lowercase().startsWith("http://") && !url.lowercase().startsWith("https://")) {
            return@withContext Result.failure(IllegalArgumentException("仅支持 http/https 开头的在线链接"))
        }
        val script = runCatching { http.fetchText(url, SourceStore.MAX_SCRIPT_BYTES) }.getOrElse { error ->
            return@withContext Result.failure(IllegalStateException("下载失败：${error.toSourceMessage("网络异常")}", error))
        } ?: return@withContext Result.failure(IllegalStateException("下载失败：链接无法访问、返回异常或脚本超过 5MB"))
        val nameHint = url.substringBefore('?').substringBefore('#').substringAfterLast('/').takeIf { it.isNotBlank() } ?: "source.js"
        finishImport(store.importFromText(script, nameHint))
    }

    private suspend fun finishImport(importedResult: Result<MusicSource>): Result<MusicSource> {
        val imported = importedResult.getOrElse { return Result.failure(it) }
        closeRuntime(imported.id)
        initializeSource(imported)
        // 导入成功即保留源；初始化失败也会写入失败原因，供用户查看/重试/删除。
        return Result.success(store.current().firstOrNull { it.id == imported.id } ?: imported)
    }

    suspend fun setEnabled(id: String, enabled: Boolean) = withContext(Dispatchers.IO) {
        val source = store.current().firstOrNull { it.id == id } ?: return@withContext
        closeRuntime(id)
        store.setEnabled(id, enabled)
        if (enabled) {
            val updated = store.current().firstOrNull { it.id == id } ?: return@withContext
            initializeSource(updated)
        }
    }

    suspend fun remove(id: String) = withContext(Dispatchers.IO) {
        closeRuntime(id)
        store.remove(id)
    }

    suspend fun retry(id: String) = withContext(Dispatchers.IO) {
        val source = store.current().firstOrNull { it.id == id } ?: return@withContext
        closeRuntime(id)
        store.update(id) { it.copy(enabled = true, status = SourceStatus.INITIALIZING, error = null) }
        initializeSource(store.current().firstOrNull { it.id == id } ?: source)
    }

    suspend fun warmUpEnabled() = withContext(Dispatchers.IO) {
        store.current().filter { it.enabled }.forEach { source ->
            runCatching { ensureReadyRuntime(source.id) }
        }
    }

    suspend fun resolveMusicUrl(track: Track, quality: String? = null): Result<String> = withContext(Dispatchers.IO) {
        val sourceId = track.sourceId ?: return@withContext Result.failure(IllegalStateException("不是在线源曲目"))
        val platform = track.sourceKey ?: return@withContext Result.failure(IllegalStateException("缺少源平台信息"))
        val infoJson = track.sourceInfoJson ?: return@withContext Result.failure(IllegalStateException("缺少歌曲源信息"))
        val runtime = ensureReadyRuntime(sourceId).getOrElse { return@withContext Result.failure(it) }
        val result = runtime.resolveMusicUrl(platform, infoJson, quality)
        result.onFailure { error ->
            if (error is SourceTimeoutException) markRuntimeFailed(sourceId, error.toSourceMessage("请求超时"))
        }
        result
    }

    suspend fun fetchLyrics(track: Track, force: Boolean = false): String? = withContext(Dispatchers.IO) {
        val sourceId = track.sourceId ?: return@withContext null
        val platform = track.sourceKey ?: return@withContext null
        val infoJson = track.sourceInfoJson ?: return@withContext null
        if (!force) {
            val cached = SourceCache.readLyrics(context, track)
            if (!cached.isNullOrBlank()) return@withContext cached
        }
        val runtime = ensureReadyRuntime(sourceId).getOrNull() ?: return@withContext null
        val raw = runtime.resolveLyric(platform, infoJson).getOrNull().orEmpty()
        if (raw.isBlank()) return@withContext null
        SourceCache.writeLyrics(context, track, raw)
        raw
    }

    suspend fun fetchCover(track: Track): ByteArray? = withContext(Dispatchers.IO) {
        val cached = SourceCache.readCover(context, track)
        if (cached != null) return@withContext cached
        val direct = runCatching {
            val sourceId = track.sourceId ?: return@runCatching null
            val platform = track.sourceKey ?: return@runCatching null
            val infoJson = track.sourceInfoJson ?: return@runCatching null
            val runtime = ensureReadyRuntime(sourceId).getOrNull() ?: return@runCatching null
            val picUrl = runtime.resolvePic(platform, infoJson).getOrNull().orEmpty()
                .ifBlank { track.artworkUrl.orEmpty() }
            if (picUrl.startsWith("http://") || picUrl.startsWith("https://")) {
                http.fetchBytes(picUrl, SourceHttp.MAX_BINARY_BYTES)
            } else {
                null
            }
        }.getOrNull()
        // 搜索接口未给封面或源未实现 pic 时，用公开歌词/封面匹配按歌名+歌手+时长兜底。
        val bytes = direct?.takeIf { it.isNotEmpty() }
            ?: runCatching { OnlineMediaRepository.fetchCover(context, track) }.getOrNull()
        if (bytes != null && bytes.isNotEmpty()) {
            runCatching { SourceCache.writeCover(context, track, bytes) }
        }
        bytes
    }

    suspend fun search(
        query: String,
        platform: String? = null,
        page: Int = 1,
        limitPerSource: Int = 20,
    ): OnlineSearchOutcome = withContext(Dispatchers.IO) {
        val keyword = query.trim()
        if (keyword.isBlank()) return@withContext OnlineSearchOutcome()
        val safePage = page.coerceAtLeast(1)
        val selected = store.current().filter { it.enabled }
        if (selected.isEmpty()) {
            return@withContext OnlineSearchOutcome(
                error = "请先在设置中导入并勾选要使用的自定义音乐源",
                hasEnabledSource = false,
            )
        }
        val ready = ArrayList<MusicSource>()
        val errors = ArrayList<String>()
        for (initial in selected) {
            val source = ensureReadyRuntime(initial.id).getOrNull()?.let { runtime ->
                store.current().firstOrNull { it.id == initial.id } ?: initial
            }
            if (source == null) {
                errors.add("${initial.name}：${initial.error ?: "初始化失败"}")
            } else {
                ready.add(source)
            }
        }
        if (ready.isEmpty()) {
            return@withContext OnlineSearchOutcome(
                error = errors.firstOrNull() ?: "所有自定义源初始化失败",
                hasEnabledSource = true,
            )
        }
        val requested = PlatformCatalog.normalize(platform).takeIf { it.isNotBlank() }
            ?: preferredPlatform(ready, playlist = false)

        if (!PlatformCatalog.supportsSearch(requested)) {
            val groups = searchByExtension(ready, requested, keyword, limitPerSource)
            val error = if (groups.isEmpty()) "已勾选的音源不支持 $requested，请切换其他平台" else null
            return@withContext OnlineSearchOutcome(
                groups = groups,
                error = error,
                hasEnabledSource = true,
                platform = requested,
                page = safePage,
            )
        }

        val candidates = ready.filter { source ->
            source.platforms.any { it.key == requested && "musicUrl" in it.actions }
        }
        if (candidates.isEmpty()) {
            return@withContext OnlineSearchOutcome(
                error = "已勾选的音源不支持 ${PlatformCatalog.label(requested)}，请在设置中勾选支持该平台的音源，或切换其他音源",
                hasEnabledSource = true,
                platform = requested,
                page = safePage,
            )
        }
        val url = MultiPlatformSearchParser.searchUrl(requested, keyword, safePage, limitPerSource)
        val body = fetchRemoteBody(url, MultiPlatformSearchParser.referer(requested))
            ?: return@withContext OnlineSearchOutcome(
                error = "${PlatformCatalog.label(requested)}搜索请求失败，请检查网络后重试",
                hasEnabledSource = true,
                platform = requested,
                page = safePage,
            )
        val groups = ArrayList<SourceSearchGroup>()
        var total = -1
        var hasMore = false
        for (source in candidates) {
            val parsed = MultiPlatformSearchParser.parse(requested, body, source, safePage, limitPerSource)
            if (parsed.total > total) total = parsed.total
            if (parsed.hasMore) hasMore = true
            if (parsed.tracks.isNotEmpty()) {
                groups.add(SourceSearchGroup(source.id, source.name, parsed.tracks))
            }
        }
        OnlineSearchOutcome(
            groups = groups,
            error = null,
            hasEnabledSource = true,
            platform = requested,
            page = safePage,
            hasMore = hasMore && groups.isNotEmpty(),
            total = total,
        )
    }

    /** 兼容实现扩展 action=search 的脚本；标准洛雪源使用上面的公开元数据接口。 */
    private suspend fun searchByExtension(
        ready: List<MusicSource>,
        platformKey: String,
        keyword: String,
        limit: Int,
    ): List<SourceSearchGroup> {
        val groups = ArrayList<SourceSearchGroup>()
        for (source in ready) {
            val runtime = runtimes[source.id] ?: continue
            val extensionTracks = ArrayList<SourceTrack>()
            for (platform in source.platforms) {
                if (platform.key != platformKey || "search" !in platform.actions) continue
                val raw = runtime.search(platform.key, keyword, limit).getOrNull()
                extensionTracks.addAll(SourceExtensionSearchParser.parse(raw, source, platform.key))
            }
            if (extensionTracks.isNotEmpty()) {
                groups.add(SourceSearchGroup(source.id, source.name, dedupeTracks(extensionTracks).take(limit * 2)))
            }
        }
        return groups
    }

    /** 歌单搜索：支持网易云与酷狗，元数据来自公开接口，播放仍走自定义源解析。 */
    suspend fun searchPlaylists(
        query: String,
        platform: String? = null,
        page: Int = 1,
        limitPerSource: Int = 20,
    ): OnlinePlaylistSearchOutcome = withContext(Dispatchers.IO) {
        val keyword = query.trim()
        if (keyword.isBlank()) return@withContext OnlinePlaylistSearchOutcome()
        val safePage = page.coerceAtLeast(1)
        val selected = store.current().filter { it.enabled }
        if (selected.isEmpty()) {
            return@withContext OnlinePlaylistSearchOutcome(
                error = "请先在设置中导入并勾选要使用的自定义音乐源",
                hasEnabledSource = false,
            )
        }
        val ready = ArrayList<MusicSource>()
        var firstError: String? = null
        for (initial in selected) {
            val source = ensureReadyRuntime(initial.id).getOrNull()?.let { runtime ->
                store.current().firstOrNull { it.id == initial.id } ?: initial
            }
            if (source == null) {
                if (firstError == null) firstError = "${initial.name}：${initial.error ?: "初始化失败"}"
            } else {
                ready.add(source)
            }
        }
        if (ready.isEmpty()) {
            return@withContext OnlinePlaylistSearchOutcome(
                error = firstError ?: "所有自定义源初始化失败",
                hasEnabledSource = true,
            )
        }
        var requested = PlatformCatalog.normalize(platform).takeIf { it.isNotBlank() }
            ?: preferredPlatform(ready, playlist = true)
        fun playlistCandidates(key: String) = ready.filter { source ->
            PlatformCatalog.supportsPlaylist(key) &&
                source.platforms.any { it.key == key && "musicUrl" in it.actions }
        }
        var candidates = playlistCandidates(requested)
        if (candidates.isEmpty()) {
            requested = PlatformCatalog.PLAYLIST_ORDER.firstOrNull { playlistCandidates(it).isNotEmpty() }.orEmpty()
            candidates = playlistCandidates(requested)
        }
        if (requested.isBlank() || candidates.isEmpty()) {
            return@withContext OnlinePlaylistSearchOutcome(
                error = "已勾选的音源不支持歌单搜索（需支持网易云音乐或酷狗音乐平台）",
                hasEnabledSource = true,
            )
        }
        val url = PlatformPlaylistParser.searchUrl(requested, keyword, safePage, limitPerSource)
        val body = fetchRemoteBody(url, PlatformPlaylistParser.referer(requested))
            ?: return@withContext OnlinePlaylistSearchOutcome(
                error = "${PlatformCatalog.label(requested)}歌单搜索请求失败，请检查网络后重试",
                hasEnabledSource = true,
                platform = requested,
                page = safePage,
            )
        val groups = ArrayList<SourcePlaylistGroup>()
        var total = -1
        var hasMore = false
        for (source in candidates) {
            val parsed = PlatformPlaylistParser.parse(requested, body, source, safePage, limitPerSource)
            if (parsed.total > total) total = parsed.total
            if (parsed.hasMore) hasMore = true
            if (parsed.playlists.isNotEmpty()) {
                groups.add(SourcePlaylistGroup(source.id, source.name, parsed.playlists))
            }
        }
        OnlinePlaylistSearchOutcome(
            groups = groups,
            error = null,
            hasEnabledSource = true,
            platform = requested,
            page = safePage,
            hasMore = hasMore && groups.isNotEmpty(),
            total = total,
        )
    }

    /** 打开歌单时拉取完整曲目列表；结果仍绑定该歌单对应的自定义源，播放地址由源按需解析。 */
    suspend fun loadPlaylistTracks(playlist: SourcePlaylist): Result<SourceSearchGroup> =
        withContext(Dispatchers.IO) {
            val source = store.current().firstOrNull { it.id == playlist.sourceId }
                ?: return@withContext Result.failure(IllegalStateException("自定义源不存在"))
            if (!source.enabled) return@withContext Result.failure(IllegalStateException("自定义源已勾选停用"))
            ensureReadyRuntime(source.id).getOrElse { return@withContext Result.failure(it) }
            val platform = PlatformCatalog.normalize(playlist.platform).ifBlank { PlatformCatalog.WY }
            when (platform) {
                PlatformCatalog.WY -> {
                    val detailBody = fetchRemoteBody(
                        NeteasePlaylistParser.detailUrl(playlist.playlistId),
                        MultiPlatformSearchParser.referer(PlatformCatalog.WY),
                    ) ?: return@withContext Result.failure(IllegalStateException("歌单加载失败，请检查网络后重试"))
                    val trackIds = NeteasePlaylistParser.parseDetailTrackIds(detailBody, limit = 5000)
                    val detailTracks = NeteasePlaylistParser.parseDetailTracks(
                        rawBody = detailBody,
                        source = source,
                        platform = platform,
                        limit = 5000,
                    )
                    // 公开详情接口对多数歌单只内联前 10 首；用 trackIds 分批补全完整曲目。
                    val tracks = if (trackIds.isNotEmpty() && detailTracks.size < trackIds.size) {
                        val full = ArrayList<SourceTrack>(trackIds.size)
                        for (chunk in trackIds.chunked(100)) {
                            val songBody = fetchRemoteBody(
                                NeteasePlaylistParser.songDetailUrl(chunk),
                                MultiPlatformSearchParser.referer(PlatformCatalog.WY),
                                timeoutMs = 8000L,
                            ) ?: continue
                            full.addAll(
                                NeteasePlaylistParser.parseSongDetailTracks(
                                    rawBody = songBody,
                                    source = source,
                                    platform = platform,
                                    limit = chunk.size,
                                )
                            )
                        }
                        full.ifEmpty { detailTracks }
                    } else {
                        detailTracks
                    }
                    Result.success(SourceSearchGroup(source.id, source.name, tracks))
                }
                PlatformCatalog.KG -> {
                    val unique = LinkedHashMap<String, SourceTrack>()
                    var total = playlist.trackCount
                    var fetched = 0
                    var page = 1
                    while (page <= 30) {
                        val body = fetchRemoteBody(
                            PlatformPlaylistParser.kgSpecialSongsUrl(playlist.playlistId, page, 100),
                            null,
                            timeoutMs = 8000L,
                        ) ?: break
                        val (pageTracks, pageTotal) = PlatformPlaylistParser.parseKgSpecialSongs(body, source)
                        if (pageTotal > 0) total = pageTotal
                        if (pageTracks.isEmpty()) break
                        var added = 0
                        for (track in pageTracks) {
                            if (unique.putIfAbsent("${track.platform}|${track.songId}", track) == null) added++
                        }
                        fetched += pageTracks.size
                        if (total > 0 && fetched >= total) break
                        if (added == 0) break
                        page++
                    }
                    Result.success(SourceSearchGroup(source.id, source.name, unique.values.toList()))
                }
                else -> Result.failure(IllegalStateException("${PlatformCatalog.label(platform)}歌单详情暂不支持"))
            }
        }

    private fun preferredPlatform(sources: List<MusicSource>, playlist: Boolean): String {
        val available = sources.flatMap { it.platforms }
            .filter { "musicUrl" in it.actions }
            .map { PlatformCatalog.normalize(it.key) }
            .toSet()
        val order = if (playlist) PlatformCatalog.PLAYLIST_ORDER else PlatformCatalog.ORDER
        return order.firstOrNull { it in available } ?: available.firstOrNull() ?: PlatformCatalog.WY
    }

    private fun fetchRemoteBody(url: String, referer: String? = null, timeoutMs: Long = 6000L): String? {
        val headers = JSONObject()
            .put("User-Agent", MultiPlatformSearchParser.userAgent())
            .put("Accept", "application/json")
        if (!referer.isNullOrBlank()) headers.put("Referer", referer)
        val options = JSONObject()
            .put("method", "GET")
            .put("headers", headers)
            .put("timeout", timeoutMs.coerceIn(1000L, 8000L))
        val envelope = runCatching {
            JSONObject(http.requestJson(url, options.toString()))
        }.getOrNull() ?: return null
        if (envelope.optInt("status", 0) !in 200..299) return null
        return envelope.optString("body").takeIf { it.isNotBlank() }
    }

    private fun dedupeTracks(list: List<SourceTrack>): List<SourceTrack> {
        val seen = HashSet<String>()
        return list.filter { seen.add("${it.platform}|${it.songId}|${it.title}|${it.artist}") }
    }

    private suspend fun initializeSource(source: MusicSource): Result<MusicSource> {
        if (!source.enabled) return Result.success(source)
        return ensureReadyRuntime(source.id)
            .map { store.current().firstOrNull { it.id == source.id } ?: source }
    }

    private suspend fun ensureReadyRuntime(sourceId: String): Result<QuickJsSourceRuntime> {
        val lock = runtimeLocks.computeIfAbsent(sourceId) { Mutex() }
        return lock.withLock {
            runtimes[sourceId]?.takeIf { !it.isClosed() }?.let { return@withLock Result.success(it) }
            val source = store.current().firstOrNull { it.id == sourceId }
                ?: return@withLock Result.failure(IllegalStateException("自定义源不存在"))
            if (!source.enabled) return@withLock Result.failure(IllegalStateException("自定义源已禁用"))
            val script = store.readScript(sourceId)
                ?: return@withLock failureAndMark(source, "源脚本文件丢失")
            val runtime = QuickJsSourceRuntime(context.applicationContext, source, script, http)
            val init = runtime.initialize()
            init.fold(
                onSuccess = { platforms ->
                    runtimes[sourceId] = runtime
                    store.update(sourceId) {
                        it.copy(status = SourceStatus.READY, error = null, platforms = platforms)
                    }
                    Result.success(runtime)
                },
                onFailure = { error ->
                    runCatching { runtime.close() }
                    failureAndMark(source, error.toSourceMessage("源初始化失败"))
                }
            )
        }
    }

    private suspend fun failureAndMark(source: MusicSource, reason: String): Result<QuickJsSourceRuntime> {
        store.update(source.id) {
            it.copy(status = SourceStatus.FAILED, error = reason)
        }
        return Result.failure(IllegalStateException(reason))
    }

    private suspend fun markRuntimeFailed(sourceId: String, reason: String) {
        closeRuntime(sourceId)
        runCatching {
            store.update(sourceId) { it.copy(status = SourceStatus.FAILED, error = reason) }
        }
    }

    private fun closeRuntime(sourceId: String) {
        runtimes.remove(sourceId)?.let { runCatching { it.close() } }
    }

    fun release() {
        val ids = runtimes.keys.toList()
        ids.forEach { closeRuntime(it) }
    }
}

/** 在线源歌词与封面缓存索引；不接触用户本地音频目录。 */
object SourceCache {
    private fun key(track: Track): String {
        val sourceId = track.sourceId.orEmpty()
        val digest = MessageDigest.getInstance("SHA-256")
            .digest((sourceId + "|" + track.id).toByteArray(Charsets.UTF_8))
            .take(12)
            .joinToString("") { "%02x".format(it) }
        return "${sourceId.take(8)}_$digest"
    }

    private fun lyricsFile(context: Context, track: Track): File =
        File(context.filesDir, "source_cache/lyrics/${key(track)}.lrc")

    private fun coverFile(context: Context, track: Track): File =
        File(context.filesDir, "source_cache/covers/${key(track)}.img")

    fun readLyrics(context: Context, track: Track): String? = runCatching {
        val file = lyricsFile(context, track)
        if (file.isFile && file.length() in 1..(2L * 1024 * 1024)) file.readText(Charsets.UTF_8) else null
    }.getOrNull()

    fun writeLyrics(context: Context, track: Track, raw: String) {
        runCatching {
            val file = lyricsFile(context, track)
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(raw, Charsets.UTF_8)
            if (file.exists()) file.delete()
            if (!tmp.renameTo(file)) {
                file.writeText(raw, Charsets.UTF_8)
                tmp.delete()
            }
        }
    }

    fun readCover(context: Context, track: Track): ByteArray? = runCatching {
        val file = coverFile(context, track)
        if (file.isFile && file.length() in 1..(SourceHttp.MAX_BINARY_BYTES.toLong())) file.readBytes() else null
    }.getOrNull()

    fun writeCover(context: Context, track: Track, bytes: ByteArray) {
        runCatching {
            val file = coverFile(context, track)
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeBytes(bytes)
            if (file.exists()) file.delete()
            if (!tmp.renameTo(file)) {
                file.writeBytes(bytes)
                tmp.delete()
            }
        }
    }
}
