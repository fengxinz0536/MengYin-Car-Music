package com.chiyin.carmusic.data

import android.content.ComponentCallbacks2
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import com.chiyin.carmusic.source.SourceCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream

object ArtworkRepository {
    // 车机堆内存普遍偏紧：封面缓存按进程上限的 1/16 动态计算并封顶 12MB，
    // 单张解码最长边压到 768px + RGB_565，肉眼仍清晰但内存占用约为原来的 1/3。
    private val cache = object : LruCache<String, Bitmap>(
        (Runtime.getRuntime().maxMemory() / 16L).coerceIn(4L * 1024 * 1024, 12L * 1024 * 1024).toInt()
    ) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    /** 横屏沉浸背景使用的低清模糊图，体积很小，单独缓存避免挤占封面缓存。 */
    private val ambientCache = LruCache<Long, Bitmap>(12)

    /** 系统低内存回调：按等级释放缓存，避免老车机切后台后被系统直接杀进程。 */
    fun trimMemory(level: Int) {
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            cache.evictAll()
            ambientCache.evictAll()
        } else if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            ambientCache.evictAll()
        }
    }

    fun cached(trackId: Long): Bitmap? = cache.get(trackId.toString())

    fun cachedAmbient(trackId: Long): Bitmap? = ambientCache.get(trackId)

    /**
     * 供横屏环境背景使用：先取封面，再缩到 64px 级别做三次盒式模糊。
     * 不依赖 RenderEffect，因此 Android 6–11 也能得到平滑的模糊背景。
     */
    suspend fun loadAmbient(context: Context, track: Track, allowOnline: Boolean = true): Bitmap? = withContext(Dispatchers.Default) {
        ambientCache.get(track.id)?.let { return@withContext it }
        val source = load(context, track, allowOnline = allowOnline) ?: return@withContext null
        val blurred = runCatching { blurAmbient(source) }.getOrNull() ?: return@withContext null
        ambientCache.put(track.id, blurred)
        blurred
    }

    private fun blurAmbient(source: Bitmap): Bitmap {
        val maxEdge = 64
        val ratio = source.width.toFloat() / source.height.coerceAtLeast(1)
        val width = if (ratio >= 1f) maxEdge else (maxEdge * ratio).toInt().coerceAtLeast(4)
        val height = if (ratio >= 1f) (maxEdge / ratio).toInt().coerceAtLeast(4) else maxEdge
        val scaled = Bitmap.createScaledBitmap(source, width, height, true)
        val pixels = IntArray(width * height)
        scaled.getPixels(pixels, 0, width, 0, 0, width, height)
        if (scaled !== source) scaled.recycle()

        var result = pixels
        val radius = if (width >= 56) 5 else 4
        repeat(3) { result = boxBlur(result, width, height, radius) }
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
            setPixels(result, 0, width, 0, 0, width, height)
        }
    }

    private fun boxBlur(src: IntArray, width: Int, height: Int, radius: Int): IntArray {
        val horizontal = IntArray(width * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                var r = 0
                var g = 0
                var b = 0
                var n = 0
                for (dx in -radius..radius) {
                    val xx = (x + dx).coerceIn(0, width - 1)
                    val p = src[y * width + xx]
                    r += (p shr 16) and 0xFF
                    g += (p shr 8) and 0xFF
                    b += p and 0xFF
                    n++
                }
                horizontal[y * width + x] = (0xFF shl 24) or ((r / n) shl 16) or ((g / n) shl 8) or (b / n)
            }
        }
        val out = IntArray(width * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                var r = 0
                var g = 0
                var b = 0
                var n = 0
                for (dy in -radius..radius) {
                    val yy = (y + dy).coerceIn(0, height - 1)
                    val p = horizontal[yy * width + x]
                    r += (p shr 16) and 0xFF
                    g += (p shr 8) and 0xFF
                    b += p and 0xFF
                    n++
                }
                out[y * width + x] = (0xFF shl 24) or ((r / n) shl 16) or ((g / n) shl 8) or (b / n)
            }
        }
        return out
    }

    suspend fun load(context: Context, track: Track, allowOnline: Boolean = false): Bitmap? = withContext(Dispatchers.IO) {
        cache.get(track.id.toString())?.let { return@withContext it }
        var bitmap: Bitmap? = null

        // 0. SAF 文件夹同目录的 cover.jpg / folder.jpg
        val folderCover = track.coverUri
        if (!track.isOnline && !folderCover.isNullOrBlank()) {
            try {
                val uri = Uri.parse(folderCover)
                bitmap = decodeSampledStream({ context.contentResolver.openInputStream(uri) }, MAX_EDGE)
            } catch (_: Throwable) {
            }
        }

        // 1. 同目录同名封面与 cover.jpg / folder.jpg（Android 6–9 或可读路径场景）
        val path = track.path
        if (bitmap == null && !track.isOnline && !path.isNullOrBlank()) {
            val dir = File(path).parentFile
            if (dir != null) {
                val byLowerName = dir.listFiles()
                    ?.filter { it.isFile && it.length() in 1..(12L * 1024 * 1024) }
                    ?.associateBy { it.name.lowercase() }
                val candidates = buildList {
                    val audioBase = File(path).nameWithoutExtension
                    COVER_EXTENSIONS.forEach { add("$audioBase.$it") }
                    val artist = track.artist.trim()
                    val title = track.title.trim()
                    if (artist.isNotBlank() && artist != "未知歌手" && title.isNotBlank()) {
                        COVER_EXTENSIONS.forEach { ext ->
                            add("$artist - $title.$ext")
                            add("$title - $artist.$ext")
                        }
                    }
                    COVER_EXTENSIONS.forEach { ext ->
                        add("$title.$ext")
                        add("cover.$ext")
                        add("folder.$ext")
                    }
                }
                for (name in candidates) {
                    val file = byLowerName?.get(name.lowercase()) ?: continue
                    bitmap = decodeSampledFile(file, MAX_EDGE)
                    if (bitmap != null) break
                }
            }
        }

        // 2. 音频内嵌封面
        if (bitmap == null && !track.isOnline) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, track.uri)
                val bytes = retriever.embeddedPicture
                if (bytes != null && bytes.isNotEmpty()) {
                    bitmap = decodeSampled(bytes, MAX_EDGE)
                }
            } catch (_: Throwable) {
                // 损坏文件或格式不支持时静默走占位图。
            } finally {
                try {
                    retriever.release()
                } catch (_: Throwable) {
                }
            }
        }

        // 3. MediaStore 专辑封面兜底
        if (bitmap == null && !track.isOnline && track.albumId > 0) {
            try {
                val uri = Uri.parse("content://media/external/audio/albumart/${track.albumId}")
                bitmap = decodeSampledStream({ context.contentResolver.openInputStream(uri) }, MAX_EDGE)
            } catch (_: Throwable) {
            }
        }

        // 4. 之前已联网下载并缓存的封面（列表缩略图也可直接复用）
        if (bitmap == null && !track.isOnline) {
            val cachedOnline = OnlineMediaRepository.readCachedCover(context, track)
            if (cachedOnline != null) {
                bitmap = decodeSampled(cachedOnline, MAX_EDGE)
            }
        }

        // 4.1 在线自定义源封面缓存（由播放链路按源 pic 解析后写入应用私有目录）
        if (bitmap == null && track.isOnline) {
            val cachedSource = SourceCache.readCover(context, track)
            if (cachedSource != null) {
                bitmap = decodeSampled(cachedSource, MAX_EDGE)
            }
        }

        // 5. 仅在正在播放/迷你播放器场景按需联网匹配封面，避免列表为每首歌同时发起请求。
        if (bitmap == null && allowOnline) {
            val fetched = if (track.isOnline) {
                // 在线曲目：优先搜索接口封面，其次按歌名+歌手匹配，并写回源缓存供列表复用。
                OnlineMediaRepository.fetchCover(context, track)?.also { bytes ->
                    runCatching { SourceCache.writeCover(context, track, bytes) }
                }
            } else {
                OnlineMediaRepository.fetchCover(context, track)
            }
            if (fetched != null) {
                bitmap = decodeSampled(fetched, MAX_EDGE)
            }
        }

        if (bitmap != null) cache.put(track.id.toString(), bitmap)
        bitmap
    }

    private fun decodeSampledStream(open: () -> InputStream?, maxEdge: Int): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            open()?.use { BitmapFactory.decodeStream(it, null, bounds) } ?: return null
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, maxEdge)
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            open()?.use { BitmapFactory.decodeStream(it, null, opts) }
        } catch (_: Throwable) {
            null
        }
    }

    private fun decodeSampledFile(file: File, maxEdge: Int): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, maxEdge)
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            BitmapFactory.decodeFile(file.absolutePath, opts)
        } catch (_: Throwable) {
            null
        }
    }

    private fun sampleSize(width: Int, height: Int, maxEdge: Int): Int {
        var sample = 1
        while (width / sample > maxEdge || height / sample > maxEdge) sample *= 2
        return sample
    }

    private fun decodeSampled(bytes: ByteArray, maxEdge: Int): Bitmap? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, maxEdge)
                inPreferredConfig = Bitmap.Config.RGB_565
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        } catch (_: Throwable) {
            null
        }
    }

    private const val MAX_EDGE = 768
    private val COVER_EXTENSIONS = listOf("jpg", "jpeg", "png", "webp")
}