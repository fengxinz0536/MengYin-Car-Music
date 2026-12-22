package com.chiyin.carmusic.data

import android.content.ContentUris
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

class LibraryRepository(private val context: Context) {

    data class FolderScan(
        val uri: String,
        val displayName: String,
        val tracks: List<Track>,
        val failed: Boolean = false,
    )

    /** 应用内文件夹浏览器中的一项（子文件夹或可播放音频）。 */
    data class BrowserEntry(
        val docId: String,
        val name: String,
        val mime: String?,
        val isDirectory: Boolean,
        val uri: String,
    )

    data class FolderListing(
        val docId: String,
        val displayName: String,
        val directories: List<BrowserEntry>,
        val audio: List<BrowserEntry>,
    )

    /** 可直接访问的本地存储根目录（优先展示 U 盘 / SD 卡）。 */
    data class StorageRoot(
        val path: String,
        val label: String,
        val removable: Boolean,
        val hasContent: Boolean = true,
    )

    /** 应用内本地文件浏览器的条目；不依赖系统 SAF 选择器。 */
    data class LocalBrowserEntry(
        val name: String,
        val path: String,
        val isDirectory: Boolean,
    )

    data class LocalFolderListing(
        val path: String,
        val displayName: String,
        val directories: List<LocalBrowserEntry>,
        val audio: List<LocalBrowserEntry>,
    )

    private data class RootInfo(val file: File, val label: String, val removable: Boolean)
    private data class CachedMeta(
        val size: Long,
        val modified: Long,
        val title: String,
        val artist: String,
        val album: String,
        val durationMs: Long,
    )

    /**
     * 自动扫描本地曲库：
     * 1) 先读取 MediaStore 索引（保留标签与封面信息）；
     * 2) 再直接遍历内置存储与 U 盘挂载目录，补上未建立 MediaStore 索引的文件，
     *    已在索引中的路径会跳过，避免重复与重复读取元数据。
     */
    suspend fun scanLocal(): List<Track> = withContext(Dispatchers.IO) {
        val storeTracks = runCatching { queryMediaStore() }.getOrDefault(emptyList())
        val knownPaths = HashSet<String>()
        storeTracks.forEach { track -> track.path?.let { knownPaths.add(canonicalPath(File(it))) } }
        val directTracks = try {
            scanDirectStorage(knownPaths)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Throwable) {
            emptyList()
        }
        filterLibraryTracks(storeTracks + directTracks)
    }

    private fun queryMediaStore(): List<Track> {
        val collection: Uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }

        val baseProjection = mutableListOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.ALBUM_ID,
        )
        baseProjection.add(MediaStore.Audio.Media.DATA)

        val selection = "${MediaStore.Audio.Media.DURATION} > $MIN_LOCAL_DURATION_MS AND ${MediaStore.Audio.Media.IS_MUSIC} != 0"
        val sort = "${MediaStore.Audio.Media.DATE_ADDED} DESC"

        return try {
            queryTracks(collection, baseProjection.toTypedArray(), selection, sort)
        } catch (_: Exception) {
            // 个别 ROM 不允许查询 DATA 列时退回不含路径的查询。
            baseProjection.remove(MediaStore.Audio.Media.DATA)
            queryTracks(collection, baseProjection.toTypedArray(), selection, sort)
        }
    }

    private data class ScanDir(val dir: File, val label: String, val depth: Int)

    /** 收集内置存储、SD 卡、U 盘等可直接读取的存储根目录。 */
    private fun collectStorageRoots(): LinkedHashMap<String, RootInfo> {
        val roots = linkedMapOf<String, RootInfo>()
        val primary = runCatching { Environment.getExternalStorageDirectory() }.getOrNull()
        val primaryCanonical = primary?.let { canonicalPath(it) }

        fun addRoot(file: File?, label: String, removableHint: Boolean = false) {
            if (file == null) return
            val root = runCatching {
                if (file.exists() && file.isDirectory && file.listFiles() != null) file.canonicalFile else null
            }.getOrNull() ?: return
            val isPrimary = primaryCanonical != null && canonicalPath(root) == primaryCanonical
            val labelText = if (label.isBlank()) volumeLabel(root.name) else label
            val existing = roots[root.absolutePath]
            if (existing == null) {
                roots[root.absolutePath] = RootInfo(root, labelText, removableHint || !isPrimary)
            } else if (!existing.removable && removableHint) {
                roots[root.absolutePath] = existing.copy(removable = true)
            }
        }

        addRoot(primary, "内部存储", false)

        // 应用外部目录的各级挂载点可推出可移除存储根目录（例如 SD 卡、USB 存储）。
        val externalDirs = runCatching { context.getExternalFilesDirs(null) }.getOrNull()
        externalDirs?.forEach { dir ->
            if (dir == null) return@forEach
            val path = dir.absolutePath
            val marker = path.indexOf("/Android/")
            val rootPath = if (marker > 0) path.substring(0, marker) else path
            val root = File(rootPath)
            val isPrimary = primaryCanonical != null && canonicalPath(root) == primaryCanonical
            addRoot(root, if (isPrimary) "内部存储" else volumeLabel(root.name), !isPrimary)
        }

        runCatching { File("/storage").listFiles() }.getOrNull()?.forEach { dir ->
            val name = dir.name.lowercase()
            if (dir.isDirectory && name !in setOf("emulated", "self", "asec", "obb", "sdcard", "sdcard0", "runtime")) {
                addRoot(dir, volumeLabel(dir.name), true)
            }
        }

        runCatching { File("/mnt").listFiles() }.getOrNull()?.forEach { dir ->
            val name = dir.name.lowercase()
            if (dir.isDirectory && name != "sdcard" && name != "runtime" && name != "user" &&
                (name.contains("usb") || name.contains("udisk") || name.contains("extsd") ||
                    name.contains("external_sd") || name.startsWith("sd"))
            ) {
                addRoot(dir, volumeLabel(dir.name), true)
            }
        }

        readRemovableMountRoots().forEach { (file, label) -> addRoot(file, label, true) }
        return roots
    }

    suspend fun localStorageRoots(): List<StorageRoot> = withContext(Dispatchers.IO) {
        collectStorageRoots().values.map {
            StorageRoot(
                path = it.file.absolutePath,
                label = it.label,
                removable = it.removable,
                hasContent = hasUsableContent(it.file),
            )
        }.sortedWith(
            compareByDescending<StorageRoot> { it.hasContent }
                .thenByDescending { it.removable }
                .thenByDescending { it.label.contains("U 盘") || it.label.contains("USB") }
                .thenBy { it.label }
        )
    }

    /** 过滤 /storage/otg 这类只有空 sda/sdb 占位目录的系统挂载点，避免默认打开空目录。 */
    private fun hasUsableContent(root: File): Boolean {
        val children = runCatching { root.listFiles() }.getOrNull() ?: return false
        for (child in children) {
            if (child.name.startsWith(".")) continue
            if (child.isFile) return true
            if (child.isDirectory) {
                val grand = runCatching { child.listFiles() }.getOrNull() ?: continue
                if (grand.any { !it.name.startsWith(".") }) return true
            }
        }
        return false
    }

    /** 直接列出本地目录（不通过 SAF），用于默认打开 U 盘根目录的快速文件夹浏览。 */
    suspend fun listLocalDirectory(dirPath: String): LocalFolderListing? = withContext(Dispatchers.IO) {
        val dir = File(dirPath)
        if (!dir.isDirectory || !dir.canRead()) return@withContext null
        val children = runCatching { dir.listFiles() }.getOrNull() ?: return@withContext null
        val dirs = ArrayList<LocalBrowserEntry>()
        val audio = ArrayList<LocalBrowserEntry>()
        for (child in children) {
            val name = child.name
            if (name.startsWith(".")) continue
            if (child.isDirectory) {
                if (!shouldSkipDirectory(name)) {
                    dirs.add(LocalBrowserEntry(name, child.absolutePath, true))
                }
            } else if (child.isFile && isSupportedAudio(name, null) &&
                !name.contains(".mp4.", ignoreCase = true)
            ) {
                audio.add(LocalBrowserEntry(name, child.absolutePath, false))
            }
        }
        dirs.sortBy { it.name.lowercase() }
        audio.sortBy { it.name.lowercase() }
        LocalFolderListing(
            path = dir.absolutePath,
            displayName = rootDisplayName(dir) ?: dir.name,
            directories = dirs,
            audio = audio,
        )
    }

    private fun rootDisplayName(dir: File): String? {
        val canonical = canonicalPath(dir)
        return collectStorageRoots().values.firstOrNull { canonicalPath(it.file) == canonical }?.label
    }

    /** 只扫描某个本地目录的直接子音频，用于点击文件名后立即播放整目录队列。 */
    suspend fun scanLocalDirectory(dirPath: String, folderName: String): List<Track> = withContext(Dispatchers.IO) {
        val dir = File(dirPath)
        if (!dir.isDirectory) return@withContext emptyList()
        val children = runCatching { dir.listFiles() }.getOrNull() ?: return@withContext emptyList()
        val lyricsByBase = HashMap<String, File>()
        val coversByBase = HashMap<String, File>()
        var coverEntry: File? = null
        for (child in children) {
            if (!child.isFile) continue
            val lower = child.name.lowercase()
            when {
                lower.endsWith(".lrc") -> lyricsByBase.putIfAbsent(lower.substringBeforeLast('.'), child)
                lower.substringAfterLast('.', "") in COVER_EXTENSIONS -> {
                    coversByBase.putIfAbsent(lower.substringBeforeLast('.'), child)
                    if (lower in COVER_NAMES && coverEntry == null) coverEntry = child
                }
            }
        }
        val out = ArrayList<Track>()
        val sorted = children.asSequence()
            .filter { it.isFile && !it.name.startsWith(".") && isSupportedAudio(it.name, null) &&
                !it.name.contains(".mp4.", ignoreCase = true) }
            .sortedBy { it.name.lowercase() }
        for (file in sorted) {
            currentCoroutineContext().ensureActive()
            buildDirectTrack(file, folderName, lyricsByBase, coversByBase, coverEntry, skipShort = true)?.let { out.add(it) }
        }
        saveMetaCache()
        filterLibraryTracks(out)
    }

    /** 直接在文件系统层扫描内置存储与 U 盘，并使用持久化元数据缓存降低二次启动耗时。 */
    private suspend fun scanDirectStorage(knownPaths: Set<String>): List<Track> {
        val roots = collectStorageRoots()
        if (roots.isEmpty()) return emptyList()

        val out = ArrayList<Track>()
        val visitedDirs = HashSet<String>()
        val seenAudio = HashSet<String>()
        val queue = ArrayDeque<ScanDir>()
        roots.values.forEach { root -> queue.add(ScanDir(root.file, root.label, 0)) }

        try {
            while (queue.isNotEmpty() && visitedDirs.size < MAX_SCAN_DIRS && out.size < MAX_DIRECT_TRACKS) {
                currentCoroutineContext().ensureActive()
                val item = queue.removeFirst()
                val canonicalDir = runCatching { item.dir.canonicalPath }.getOrDefault(item.dir.absolutePath)
                if (!visitedDirs.add(canonicalDir)) continue
                val children = runCatching { item.dir.listFiles() }.getOrNull() ?: continue

                val lyricsByBase = HashMap<String, File>()
                val coversByBase = HashMap<String, File>()
                var coverEntry: File? = null
                // 先收集当前目录的歌词/封面，再处理音频并建立完整队列。
                val audioFiles = ArrayList<File>()
                for (child in children) {
                    if (child.isDirectory) {
                        if (item.depth >= MAX_SCAN_DEPTH) continue
                        if (shouldSkipDirectory(child.name)) continue
                        queue.add(ScanDir(child, item.label, item.depth + 1))
                        continue
                    }
                    if (!child.isFile) continue
                    if (child.name.startsWith(".")) continue
                    val ext = child.name.substringAfterLast('.', "").lowercase()
                    if (ext == "lrc") {
                        lyricsByBase.putIfAbsent(child.name.lowercase().substringBeforeLast('.'), child)
                    } else if (ext in COVER_EXTENSIONS) {
                        val base = child.name.lowercase().substringBeforeLast('.')
                        coversByBase.putIfAbsent(base, child)
                        if (child.name.lowercase() in COVER_NAMES && coverEntry == null) coverEntry = child
                    } else if (ext in AUDIO_EXTENSIONS && !child.name.contains(".mp4.", ignoreCase = true) &&
                        !child.name.startsWith(".")
                    ) {
                        audioFiles.add(child)
                    }
                }

                for (child in audioFiles) {
                    currentCoroutineContext().ensureActive()
                    val path = child.absolutePath
                    val canonical = canonicalPath(child)
                    if (canonical in knownPaths || !seenAudio.add(canonical)) continue
                    val track = buildDirectTrack(
                        file = child,
                        label = item.label,
                        lyricsByBase = lyricsByBase,
                        coversByBase = coversByBase,
                        coverEntry = coverEntry,
                        skipShort = true,
                    ) ?: continue
                    out.add(track)
                    if (out.size >= MAX_DIRECT_TRACKS) break
                }
            }
        } finally {
            saveMetaCache()
        }
        return out
    }

    private fun buildDirectTrack(
        file: File,
        label: String,
        lyricsByBase: Map<String, File>,
        coversByBase: Map<String, File>,
        coverEntry: File?,
        skipShort: Boolean,
    ): Track? {
        val baseName = file.name.substringBeforeLast('.')
        val fallbackTitle = baseName.ifBlank { file.name }
        val meta = readCachedMeta(file, fallbackTitle)
        // 本地曲库只保留时长大于 60 秒的歌曲，短视频配乐、提示音等直接忽略。
        if (skipShort && !isLongEnough(meta.durationMs)) return null
        val base = baseName.lowercase()
        val lyric = lookupSidecarFile(lyricsByBase, base, meta)
        val cover = lookupSidecarFile(coversByBase, base, meta) ?: coverEntry
        val path = file.absolutePath
        return Track(
            id = directTrackId(path),
            uri = Uri.fromFile(file),
            title = meta.title,
            artist = meta.artist,
            album = meta.album,
            durationMs = meta.durationMs,
            albumId = -1L,
            path = path,
            sourceName = label,
            lyricsUri = lyric?.let { Uri.fromFile(it).toString() },
            coverUri = cover?.let { Uri.fromFile(it).toString() },
        )
    }

    /* ----------------------------- 隐藏曲目与下载元数据 ----------------------------- */

    private val hiddenPrefs by lazy {
        context.applicationContext.getSharedPreferences("moyin_library_hidden", Context.MODE_PRIVATE)
    }
    private val hiddenLock = Any()

    /** 曲目在本地列表中的稳定标识：优先文件路径，其次内容 URI。 */
    fun libraryKey(track: Track): String =
        track.path?.takeIf { it.isNotBlank() } ?: track.uri.toString()

    fun hiddenKeys(): Set<String> = synchronized(hiddenLock) {
        hiddenPrefs.getStringSet("keys", emptySet())?.toSet() ?: emptySet()
    }

    fun isHidden(track: Track): Boolean = libraryKey(track) in hiddenKeys()

    /** 仅把曲目从应用列表隐藏（写持久化集合），不会删除任何本地音频文件。 */
    fun hideTrack(track: Track) {
        hideTracks(listOf(track))
    }

    /** 批量隐藏曲目（关闭“全部/本地”来源时使用），不会删除任何本地音频文件。 */
    fun hideTracks(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        synchronized(hiddenLock) {
            val set = hiddenKeys().toMutableSet()
            tracks.forEach { set.add(libraryKey(it)) }
            hiddenPrefs.edit().putStringSet("keys", set).apply()
        }
    }

    private fun filterLibraryTracks(tracks: List<Track>): List<Track> {
        val hidden = hiddenKeys()
        return tracks.filter { isLongEnough(it.durationMs) && libraryKey(it) !in hidden }
    }

    @Volatile
    private var downloadedMetaLoaded = false
    private var downloadedMetaMap: Map<String, DownloadedTrackMeta.Meta> = emptyMap()
    private val downloadedMetaLock = Any()

    fun invalidateDownloadedTrackMeta() {
        synchronized(downloadedMetaLock) {
            downloadedMetaLoaded = false
            downloadedMetaMap = emptyMap()
        }
    }

    private fun downloadedMeta(fileName: String?): DownloadedTrackMeta.Meta? {
        if (fileName.isNullOrBlank()) return null
        synchronized(downloadedMetaLock) {
            if (!downloadedMetaLoaded) {
                downloadedMetaMap = runCatching { DownloadedTrackMeta.loadAll(context) }
                    .getOrDefault(emptyMap())
                downloadedMetaLoaded = true
            }
            return downloadedMetaMap[DownloadedTrackMeta.normalizeKey(fileName)]
        }
    }

    /** 下载时记录了正确的歌手/歌名时，覆盖文件内可能颠倒的 ID3 标签。 */
    private fun applyDownloadedMeta(meta: AudioMeta, fileName: String?): AudioMeta {
        val fixed = downloadedMeta(fileName) ?: return meta
        return meta.copy(
            title = fixed.title,
            artist = fixed.artist,
            album = fixed.album ?: meta.album,
        )
    }

    /* ----------------------------- 持久化缓存 ----------------------------- */

    private val metaCache = HashMap<String, CachedMeta>()
    private var metaCacheLoaded = false

    private fun metaCacheFile(): File = File(context.filesDir, "direct_meta_cache.json")

    @Synchronized
    private fun ensureMetaCacheLoaded() {
        if (metaCacheLoaded) return
        metaCacheLoaded = true
        runCatching {
            val file = metaCacheFile()
            if (!file.isFile) return
            val root = JSONObject(file.readText(Charsets.UTF_8))
            val keys = root.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val item = root.optJSONObject(key) ?: continue
                metaCache[key] = CachedMeta(
                    size = item.optLong("size"),
                    modified = item.optLong("mtime"),
                    title = item.optString("title", "未知歌曲"),
                    artist = item.optString("artist", "未知歌手"),
                    album = item.optString("album", "未知专辑"),
                    durationMs = item.optLong("durationMs"),
                )
            }
        }
    }

    @Synchronized
    private fun saveMetaCache() {
        if (!metaCacheLoaded) return
        runCatching {
            val root = JSONObject()
            metaCache.entries.take(4000).forEach { (key, value) ->
                root.put(key, JSONObject().apply {
                    put("size", value.size)
                    put("mtime", value.modified)
                    put("title", value.title)
                    put("artist", value.artist)
                    put("album", value.album)
                    put("durationMs", value.durationMs)
                })
            }
            val file = metaCacheFile()
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(root.toString(), Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                file.writeText(root.toString(), Charsets.UTF_8)
                tmp.delete()
            }
        }
    }

    private fun readCachedMeta(file: File, fallbackTitle: String): AudioMeta {
        synchronized(this) { ensureMetaCacheLoaded() }
        val key = canonicalPath(file)
        val size = file.length()
        val modified = file.lastModified()
        val cached = synchronized(this) { metaCache[key] }
        if (cached != null && cached.size == size && cached.modified == modified) {
            return applyDownloadedMeta(
                AudioMeta(cached.title, cached.artist, cached.album, cached.durationMs),
                file.name,
            )
        }
        val baseName = file.name.substringBeforeLast('.')
        val meta = normalizeFileMeta(readFileMetadata(file, fallbackTitle), baseName)
        synchronized(this) {
            metaCache[key] = CachedMeta(size, modified, meta.title, meta.artist, meta.album, meta.durationMs)
        }
        return applyDownloadedMeta(meta, file.name)
    }

    private fun libraryCacheFile(): File = File(context.filesDir, "library_cache.json")

    suspend fun loadCachedLibrary(): List<Track> = withContext(Dispatchers.IO) {
        runCatching {
            val file = libraryCacheFile()
            if (!file.isFile || file.length() <= 0L) return@runCatching emptyList()
            decodeTracks(JSONArray(file.readText(Charsets.UTF_8)))
        }.getOrDefault(emptyList()).let { filterLibraryTracks(it) }
    }

    suspend fun saveCachedLibrary(tracks: List<Track>) = withContext(Dispatchers.IO) {
        runCatching {
            val array = encodeTracks(tracks.take(3000))
            val file = libraryCacheFile()
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(array.toString(), Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                file.writeText(array.toString(), Charsets.UTF_8)
                tmp.delete()
            }
        }
    }

    private fun encodeTracks(tracks: List<Track>): JSONArray {
        val array = JSONArray()
        tracks.forEach { track ->
            array.put(JSONObject().apply {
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
            })
        }
        return array
    }

    private fun decodeTracks(array: JSONArray): List<Track> {
        val tracks = ArrayList<Track>(array.length())
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val uri = item.optString("uri").takeIf { it.isNotBlank() } ?: continue
            fun nullable(name: String): String? = if (item.isNull(name)) null else item.optString(name).takeIf { it.isNotEmpty() }
            tracks.add(
                Track(
                    id = item.optLong("id"),
                    uri = Uri.parse(uri),
                    title = item.optString("title", "未知歌曲").ifBlank { "未知歌曲" },
                    artist = item.optString("artist", "未知歌手").ifBlank { "未知歌手" },
                    album = item.optString("album", "未知专辑").ifBlank { "未知专辑" },
                    durationMs = item.optLong("durationMs").coerceAtLeast(0L),
                    albumId = item.optLong("albumId", -1L),
                    path = nullable("path"),
                    isOnline = item.optBoolean("isOnline", false),
                    sourceName = nullable("sourceName"),
                    lyricsUri = nullable("lyricsUri"),
                    coverUri = nullable("coverUri"),
                )
            )
        }
        return tracks
    }

    private fun readRemovableMountRoots(): List<Pair<File, String>> {
        return runCatching {
            File("/proc/mounts").readLines().mapNotNull { line ->
                val parts = line.split(' ')
                if (parts.size < 3) return@mapNotNull null
                val dev = parts[0]
                val mount = parts[1].replace("\\040", " ")
                val fs = parts[2].lowercase()
                val lower = mount.lowercase()
                val removableFs = fs in setOf("vfat", "exfat", "ntfs", "fuseblk", "fuse", "iso9660", "udf", "sdcardfs", "esdfs")
                val looksExternal = lower.contains("usb") || lower.contains("udisk") || lower.contains("extsd") ||
                    lower.contains("external_sd") || lower.contains("media_rw") || dev.startsWith("/dev/block/sd")
                if (!removableFs || !looksExternal) return@mapNotNull null
                if (lower.startsWith("/storage/emulated") || lower.startsWith("/mnt/runtime") || lower == "/") return@mapNotNull null
                val file = File(mount)
                if (file.isDirectory && file.canRead()) file to volumeLabel(file.name) else null
            }
        }.getOrDefault(emptyList())
    }

    private fun shouldSkipDirectory(name: String): Boolean {
        if (name.startsWith(".")) return true
        return name.equals("Android", ignoreCase = true) ||
            name.equals("Ringtones", ignoreCase = true) ||
            name.equals("Notifications", ignoreCase = true) ||
            name.equals("Alarms", ignoreCase = true) ||
            name.equals("MicroMsg", ignoreCase = true) ||
            name.equals("LOST.DIR", ignoreCase = true) ||
            name.equals("System Volume Information", ignoreCase = true) ||
            name.equals("\$RECYCLE.BIN", ignoreCase = true) ||
            name.equals("lost+found", ignoreCase = true) ||
            name.equals("cache", ignoreCase = true) ||
            name.equals("tmp", ignoreCase = true)
    }

    private fun volumeLabel(name: String): String {
        val lower = name.lowercase()
        return when {
            lower.contains("usb") || lower.contains("udisk") -> "U 盘 · $name"
            lower.contains("sd") || lower.contains("ext") -> "存储卡 · $name"
            else -> "外接存储 · $name"
        }
    }

    private fun canonicalPath(file: File): String =
        runCatching { file.canonicalPath }.getOrDefault(file.absolutePath)

    private fun lookupSidecarFile(map: Map<String, File>, base: String, meta: AudioMeta): File? {
        val title = meta.title.trim().lowercase()
        val artist = meta.artist.trim().lowercase()
        val candidates = ArrayList<String>(7)
        candidates.add(base)
        candidates.add(title)
        if (artist.isNotBlank() && artist != "未知歌手") {
            candidates.add("$artist - $title")
            candidates.add("$title - $artist")
            candidates.add("$artist-$title")
            candidates.add("$title-$artist")
        }
        candidates.add("$artist - $title")
        return candidates.firstNotNullOfOrNull { map[it] }
    }

    private fun readFileMetadata(file: File, fallbackTitle: String): AudioMeta {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: fallbackTitle
            val artist = (
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                    ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)
                )
                ?.trim()
                ?.takeIf { it.isNotEmpty() && it != "<unknown>" }
                ?: "未知歌手"
            val album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                ?.trim()
                ?.takeIf { it.isNotEmpty() && it != "<unknown>" }
                ?: "未知专辑"
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()
                ?.coerceAtLeast(0L)
                ?: 0L
            AudioMeta(title, artist, album, duration)
        } catch (_: Throwable) {
            AudioMeta(fallbackTitle, "未知歌手", "未知专辑", 0L)
        } finally {
            runCatching { retriever.release() }
        }
    }

    /**
     * 通过 SAF 文档树递归扫描用户选择的文件夹（本机目录、SD 卡或车机 U 盘），
     * 不依赖 READ_EXTERNAL_STORAGE 权限，Android 6–11 均可用。
     */
    suspend fun scanFolder(treeUri: Uri): FolderScan = withContext(Dispatchers.IO) {
        val fallbackName = treeUri.lastPathSegment
            ?.substringAfterLast(':')
            ?.takeIf { it.isNotBlank() && it != "/" }
            ?: "已选文件夹"
        try {
            val rootId = DocumentsContract.getTreeDocumentId(treeUri)
            val rootUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootId)
            val rawName = queryDisplayName(rootUri)
            val displayName = when {
                rootId.equals("primary:", ignoreCase = true) -> "内部存储"
                rootId.endsWith(":") && (rawName.isNullOrBlank() || rawName == "0") -> "存储设备"
                !rawName.isNullOrBlank() && rawName != "0" -> rawName
                else -> fallbackName
            }
            val tracks = ArrayList<Track>()
            val visitedDirs = HashSet<String>()
            val pending = ArrayDeque<String>()
            pending.add(rootId)

            while (pending.isNotEmpty()) {
                currentCoroutineContext().ensureActive()
                val parentId = pending.removeFirst()
                if (!visitedDirs.add(parentId)) continue
                val children = queryChildren(treeUri, parentId)
                val lyricsByBase = HashMap<String, DocEntry>()
                val coversByBase = HashMap<String, DocEntry>()
                var coverEntry: DocEntry? = null
                for (child in children) {
                    val lower = child.name.lowercase()
                    when {
                        child.mime == DocumentsContract.Document.MIME_TYPE_DIR -> pending.add(child.id)
                        lower.endsWith(".lrc") -> {
                            val base = child.name.substringBeforeLast('.').lowercase()
                            if (base !in lyricsByBase) lyricsByBase[base] = child
                        }
                        lower.substringAfterLast('.', "") in COVER_EXTENSIONS -> {
                            val base = child.name.substringBeforeLast('.').lowercase()
                            if (base !in coversByBase) coversByBase[base] = child
                            if (lower in COVER_NAMES && coverEntry == null) coverEntry = child
                        }
                    }
                }
                for (child in children) {
                    currentCoroutineContext().ensureActive()
                    if (child.mime == DocumentsContract.Document.MIME_TYPE_DIR) continue
                    if (!isSupportedAudio(child.name, child.mime)) continue
                    val fileUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, child.id)
                    val base = child.name.substringBeforeLast('.').lowercase()
                    val fallbackTitle = child.name.substringBeforeLast('.').ifBlank { child.name }
                    // 二次启动优先读持久化元数据缓存，避免每首歌都重新走 MediaMetadataRetriever 读 U 盘。
                    val meta = applyDownloadedMeta(
                        readCachedFolderMeta(fileUri, child, fallbackTitle),
                        child.name,
                    )
                    if (!isLongEnough(meta.durationMs)) continue
                    // 优先同名歌词/封面，再兼容“歌手 - 歌名.lrc”“歌名.jpg”等常见下载命名。
                    val lyricEntry = lookupSidecar(lyricsByBase, base, meta)
                    val cover = lookupSidecar(coversByBase, base, meta) ?: coverEntry
                    tracks.add(
                        Track(
                            id = folderTrackId(fileUri.toString()),
                            uri = fileUri,
                            title = meta.title,
                            artist = meta.artist,
                            album = meta.album,
                            durationMs = meta.durationMs,
                            path = null,
                            sourceName = displayName,
                            lyricsUri = lyricEntry?.let {
                                DocumentsContract.buildDocumentUriUsingTree(treeUri, it.id).toString()
                            },
                            coverUri = cover?.let {
                                DocumentsContract.buildDocumentUriUsingTree(treeUri, it.id).toString()
                            },
                        )
                    )
                }
            }
            FolderScan(treeUri.toString(), displayName, filterLibraryTracks(dedupeFolderTracks(tracks)))
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Throwable) {
            // 权限被回收、U 盘已拔出或文档提供方异常时返回可读的失败状态，不让整个扫描崩溃。
            FolderScan(treeUri.toString(), fallbackName, emptyList(), failed = true)
        } finally {
            saveMetaCache()
        }
    }

    /** 列出 SAF 文档树中某个目录的直接子文件夹和音频（用于应用内文件夹浏览）。 */
    suspend fun listDirectory(treeUri: Uri, parentDocumentId: String): FolderListing = withContext(Dispatchers.IO) {
        val children = queryChildren(treeUri, parentDocumentId)
        val rawName = queryDisplayName(DocumentsContract.buildDocumentUriUsingTree(treeUri, parentDocumentId))
        val displayName = when {
            parentDocumentId.equals("primary:", ignoreCase = true) -> "内部存储"
            parentDocumentId.endsWith(":") && (rawName.isNullOrBlank() || rawName == "0") -> "存储设备"
            !rawName.isNullOrBlank() && rawName != "0" -> rawName
            else -> "文件夹"
        }
        fun entry(child: DocEntry, directory: Boolean) = BrowserEntry(
            docId = child.id,
            name = child.name,
            mime = child.mime,
            isDirectory = directory,
            uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, child.id).toString(),
        )
        val dirs = children
            .asSequence()
            .filter { it.mime == DocumentsContract.Document.MIME_TYPE_DIR }
            .map { entry(it, true) }
            .sortedBy { it.name.lowercase() }
            .toList()
        val audio = children
            .asSequence()
            .filter { it.mime != DocumentsContract.Document.MIME_TYPE_DIR && isSupportedAudio(it.name, it.mime) }
            .map { entry(it, false) }
            .sortedBy { it.name.lowercase() }
            .toList()
        FolderListing(parentDocumentId, displayName, dirs, audio)
    }

    /** 只扫描某个目录的直接子音频，并附带同目录歌词/封面；点击文件夹内歌曲时用它替换播放队列。 */
    suspend fun scanDirectory(treeUri: Uri, parentDocumentId: String, displayName: String): List<Track> = withContext(Dispatchers.IO) {
        try {
            val children = queryChildren(treeUri, parentDocumentId)
            val lyricsByBase = HashMap<String, DocEntry>()
            val coversByBase = HashMap<String, DocEntry>()
            var coverEntry: DocEntry? = null
            for (child in children) {
                val lower = child.name.lowercase()
                when {
                    child.mime == DocumentsContract.Document.MIME_TYPE_DIR -> Unit
                    lower.endsWith(".lrc") -> {
                        val base = child.name.substringBeforeLast('.').lowercase()
                        if (base !in lyricsByBase) lyricsByBase[base] = child
                    }
                    lower.substringAfterLast('.', "") in COVER_EXTENSIONS -> {
                        val base = child.name.substringBeforeLast('.').lowercase()
                        if (base !in coversByBase) coversByBase[base] = child
                        if (lower in COVER_NAMES && coverEntry == null) coverEntry = child
                    }
                }
            }
            val tracks = ArrayList<Track>()
            for (child in children) {
                currentCoroutineContext().ensureActive()
                if (child.mime == DocumentsContract.Document.MIME_TYPE_DIR) continue
                if (!isSupportedAudio(child.name, child.mime)) continue
                val fileUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, child.id)
                val base = child.name.substringBeforeLast('.').lowercase()
                val fallbackTitle = child.name.substringBeforeLast('.').ifBlank { child.name }
                val rawMeta = normalizeFileMeta(
                    readMetadata(fileUri, fallbackTitle),
                    child.name.substringBeforeLast('.'),
                )
                if (!isLongEnough(rawMeta.durationMs)) continue
                val meta = applyDownloadedMeta(rawMeta, child.name)
                val lyricEntry = lookupSidecar(lyricsByBase, base, meta)
                val cover = lookupSidecar(coversByBase, base, meta) ?: coverEntry
                tracks.add(
                    Track(
                        id = folderTrackId(fileUri.toString()),
                        uri = fileUri,
                        title = meta.title,
                        artist = meta.artist,
                        album = meta.album,
                        durationMs = meta.durationMs,
                        path = null,
                        sourceName = displayName,
                        lyricsUri = lyricEntry?.let {
                            DocumentsContract.buildDocumentUriUsingTree(treeUri, it.id).toString()
                        },
                        coverUri = cover?.let {
                            DocumentsContract.buildDocumentUriUsingTree(treeUri, it.id).toString()
                        },
                    )
                )
            }
            filterLibraryTracks(dedupeFolderTracks(tracks))
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private data class DocEntry(
        val id: String,
        val name: String,
        val mime: String?,
        val modified: Long = 0L,
        val size: Long = 0L,
    )

    private fun lookupSidecar(map: Map<String, DocEntry>, base: String, meta: AudioMeta): DocEntry? {
        val title = meta.title.trim().lowercase()
        val artist = meta.artist.trim().lowercase()
        val candidates = ArrayList<String>(7)
        candidates.add(base)
        candidates.add(title)
        if (artist.isNotBlank() && artist != "未知歌手") {
            candidates.add("$artist - $title")
            candidates.add("$title - $artist")
            candidates.add("$artist-$title")
            candidates.add("$title-$artist")
        }
        candidates.add("$artist - $title")
        return candidates.firstNotNullOfOrNull { map[it] }
    }

    private data class AudioMeta(
        val title: String,
        val artist: String,
        val album: String,
        val durationMs: Long,
    )

    /**
     * 老系统（如 Android 5.1）的 MediaStore 对缺少标签的 FLAC 只给出文件名并标记未知歌手。
     * 这里按常见的“歌名 - 歌手”“01. 歌名 - 歌手”命名补齐标题与歌手，便于显示和联网匹配。
     */
    private fun normalizeFileMeta(meta: AudioMeta, fileNameBase: String): AudioMeta {
        val artist = meta.artist.trim()
        if (artist.isNotBlank() && artist != "未知歌手" && artist != "<unknown>") return meta
        val base = fileNameBase.trim().substringBeforeLast('.')
        if (base.isBlank()) return meta
        val cleanBase = base.replace(Regex("^\\d{1,3}[.、\\s_-]+"), "").trim()
        val parts = cleanBase.split(Regex("\\s+[-–—]\\s+"), limit = 2)
        if (parts.size != 2) return meta
        val left = parts[0].trim()
        val right = parts[1].trim()
        if (left.isBlank() || right.isBlank()) return meta
        val rawTitle = meta.title.trim()
        val title = when {
            rawTitle.isBlank() -> left
            rawTitle == base || rawTitle == cleanBase || rawTitle.startsWith("$base.") -> left
            else -> rawTitle
        }
        return meta.copy(title = title, artist = right)
    }

    private fun queryDisplayName(documentUri: Uri): String? {
        return runCatching {
            context.contentResolver.query(
                documentUri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0)?.takeIf { it.isNotBlank() } else null
            }
        }.getOrNull()
    }

    private fun queryChildren(treeUri: Uri, parentDocumentId: String): List<DocEntry> {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocumentId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
            DocumentsContract.Document.COLUMN_SIZE,
        )
        val result = ArrayList<DocEntry>()
        context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeCol = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
            val modifiedCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
            val sizeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
            while (cursor.moveToNext()) {
                val id = cursor.getString(idCol) ?: continue
                val name = cursor.getString(nameCol) ?: continue
                val mime = if (cursor.isNull(mimeCol)) null else cursor.getString(mimeCol)
                val modified = if (modifiedCol >= 0 && !cursor.isNull(modifiedCol)) cursor.getLong(modifiedCol) else 0L
                val size = if (sizeCol >= 0 && !cursor.isNull(sizeCol)) cursor.getLong(sizeCol) else 0L
                result.add(DocEntry(id, name, mime, modified, size))
            }
        }
        return result
    }

    /** SAF 文档也按「文档 URI + 修改时间 + 文件大小」缓存标签与时长，重启后无需逐首重新解码头信息。 */
    private fun readCachedFolderMeta(uri: Uri, child: DocEntry, fallbackTitle: String): AudioMeta {
        synchronized(this) { ensureMetaCacheLoaded() }
        val key = "saf:$uri"
        val cacheable = child.modified > 0L || child.size > 0L
        val cached = if (cacheable) synchronized(this) { metaCache[key] } else null
        if (cached != null && cached.size == child.size && cached.modified == child.modified) {
            return applyDownloadedMeta(
                AudioMeta(cached.title, cached.artist, cached.album, cached.durationMs),
                child.name,
            )
        }
        val baseName = child.name.substringBeforeLast('.')
        val raw = normalizeFileMeta(readMetadata(uri, fallbackTitle), baseName)
        if (cacheable && raw.durationMs > 0L) {
            synchronized(this) {
                metaCache[key] = CachedMeta(child.size, child.modified, raw.title, raw.artist, raw.album, raw.durationMs)
            }
        }
        return applyDownloadedMeta(raw, child.name)
    }

    private fun readMetadata(uri: Uri, fallbackTitle: String): AudioMeta {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
                ?: fallbackTitle
            val artist = (
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                    ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)
                )
                ?.trim()
                ?.takeIf { it.isNotEmpty() && it != "<unknown>" }
                ?: "未知歌手"
            val album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                ?.trim()
                ?.takeIf { it.isNotEmpty() && it != "<unknown>" }
                ?: "未知专辑"
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()
                ?.coerceAtLeast(0L)
                ?: 0L
            AudioMeta(title, artist, album, duration)
        } catch (_: Throwable) {
            AudioMeta(fallbackTitle, "未知歌手", "未知专辑", 0L)
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun queryTracks(
        collection: Uri,
        projection: Array<String>,
        selection: String,
        sort: String,
    ): List<Track> {
        val result = ArrayList<Track>()
        context.contentResolver.query(collection, projection, selection, null, sort)?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
            val pathCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATA)

            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                val path = if (pathCol >= 0 && !cursor.isNull(pathCol)) cursor.getString(pathCol) else null
                val title = cursor.getString(titleCol)?.takeIf { it.isNotBlank() }
                    ?: path?.substringAfterLast('/')?.substringBeforeLast('.')
                    ?: "未知歌曲"
                val artist = cursor.getString(artistCol)
                    ?.takeIf { it.isNotBlank() && it != "<unknown>" }
                    ?: "未知歌手"
                val album = cursor.getString(albumCol)
                    ?.takeIf { it.isNotBlank() && it != "<unknown>" }
                    ?: "未知专辑"
                val duration = cursor.getLong(durationCol).coerceAtLeast(0L)
                if (!isLongEnough(duration)) continue
                val albumId = cursor.getLong(albumIdCol)
                val fileName = path?.substringAfterLast('/')
                val baseName = fileName?.substringBeforeLast('.') ?: title
                val normalized = normalizeFileMeta(AudioMeta(title, artist, album, duration), baseName)
                val meta = applyDownloadedMeta(normalized, fileName)
                result.add(
                    Track(
                        id = id,
                        uri = ContentUris.withAppendedId(collection, id),
                        title = meta.title,
                        artist = meta.artist,
                        album = meta.album,
                        durationMs = duration,
                        albumId = albumId,
                        path = path,
                    )
                )
            }
        }
        return dedupeByPath(result)
    }

    private fun dedupeByPath(tracks: List<Track>): List<Track> {
        val seen = HashSet<String>()
        val out = ArrayList<Track>(tracks.size)
        for (track in tracks) {
            val key = track.path ?: track.uri.toString()
            if (seen.add(key)) out.add(track)
        }
        return out
    }

    private fun dedupeFolderTracks(tracks: List<Track>): List<Track> {
        val seen = HashSet<String>()
        val out = ArrayList<Track>(tracks.size)
        for (track in tracks) {
            if (seen.add(track.uri.toString())) out.add(track)
        }
        return out
    }

    companion object {
        private val COVER_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp")
        private val COVER_NAMES = setOf(
            "cover.jpg", "cover.jpeg", "cover.png", "cover.webp",
            "folder.jpg", "folder.jpeg", "folder.png", "folder.webp",
        )
        private const val MAX_SCAN_DEPTH = 9
        private const val MAX_SCAN_DIRS = 2400
        private const val MAX_DIRECT_TRACKS = 1500
        private const val MIN_LOCAL_DURATION_MS = 60_000L
        private val PLAYLIST_EXTENSIONS = setOf("m3u", "m3u8", "pls", "xlsp")
        private val AUDIO_EXTENSIONS = setOf(
            "mp3", "flac", "wav", "m4a", "aac", "ogg", "oga", "opus", "mka",
            "ape", "wma", "aiff", "aif", "dsf", "dff",
        )

        internal fun isLongEnough(durationMs: Long): Boolean = durationMs > MIN_LOCAL_DURATION_MS

        internal fun isSupportedAudio(name: String, mime: String?): Boolean {
            val ext = name.substringAfterLast('.', "").lowercase()
            if (ext in PLAYLIST_EXTENSIONS) return false
            if (!mime.isNullOrBlank() && mime.startsWith("audio/", ignoreCase = true)) return true
            return ext in AUDIO_EXTENSIONS
        }

        /** MediaStore 使用小正数 id；直接文件扫描曲目使用 0x40000000 以上的稳定正数 id。 */
        internal fun directTrackId(source: String): Long =
            0x40000000L + (source.lowercase().hashCode().toLong() and 0x3FFFFFFFL)

        /** 文件夹曲目使用稳定负数 id，避免与系统曲库和直接扫描曲目冲突。 */
        internal fun folderTrackId(source: String): Long =
            -1L - (source.hashCode().toLong() and 0xFFFFFFFFL)
    }
}
