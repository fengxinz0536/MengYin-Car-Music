package com.chiyin.carmusic.playback

import android.content.Context
import android.net.Uri
import com.chiyin.carmusic.data.Track
import davaguine.jmac.decoder.IAPEDecompress
import davaguine.jmac.tools.File as ApeFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * 车机与低版本系统通常没有 APE 解码器。这里使用纯 Java 的 JMAC 将 Monkey's Audio (3.93–3.99)
 * 解码为 16bit PCM WAV 缓存，再交给 ExoPlayer 播放；24bit 会降采样为 16bit 以兼容更多车机。
 */
object ApeCompat {

    const val CACHE_DIR_NAME = "ape_pcm"
    private const val MAX_CACHE_FILES = 6
    private const val MAX_CACHE_BYTES = 320L * 1024L * 1024L

    private val locks = ConcurrentHashMap<String, Mutex>()

    fun isApeTrack(track: Track): Boolean {
        if (track.isOnline) return false
        val path = track.path?.lowercase()
        if (path != null && path.endsWith(".ape")) return true
        val uriText = track.uri.toString().lowercase()
        if (uriText.endsWith(".ape")) return true
        val last = track.uri.lastPathSegment?.lowercase()
        return last != null && last.endsWith(".ape")
    }

    fun requiresSoftwareDecode(track: Track): Boolean = isApeTrack(track)

    fun isWavUri(uri: Uri?): Boolean {
        val value = uri ?: return false
        return value.scheme == "file" && value.path?.contains("/$CACHE_DIR_NAME/") == true
    }

    fun cachedWav(context: Context, track: Track): File? {
        if (!requiresSoftwareDecode(track)) return null
        val file = File(File(context.filesDir, CACHE_DIR_NAME), "${cacheKey(track)}.wav")
        return file.takeIf { it.isFile && it.length() > 44L }
    }

    /** 返回可直接播放的 WAV 文件；缓存不存在时在 IO 线程解码一份。 */
    suspend fun ensureWav(context: Context, track: Track): File {
        cachedWav(context, track)?.let { return it }
        val key = cacheKey(track)
        val lock = locks.getOrPut(key) { Mutex() }
        return lock.withLock {
            cachedWav(context, track)?.let { return@withLock it }
            currentCoroutineContext().ensureActive()
            val dir = File(context.filesDir, CACHE_DIR_NAME).apply { mkdirs() }
            pruneOldFiles(dir)
            val target = File(dir, "$key.wav")
            val part = File(dir, "$key.part")
            runCatching { part.delete() }
            try {
                decodeToWav(context, track, part)
                currentCoroutineContext().ensureActive()
                if (target.exists()) target.delete()
                if (!part.renameTo(target)) {
                    part.copyTo(target, overwrite = true)
                    part.delete()
                }
                target
            } catch (cancel: CancellationException) {
                runCatching { part.delete() }
                throw cancel
            } catch (t: Throwable) {
                runCatching { part.delete() }
                throw t
            }
        }
    }

    private fun cacheKey(track: Track): String {
        val sourceFile = track.path?.let { runCatching { File(it) }.getOrNull() }
        val source = buildString {
            append(track.uri)
            append('|').append(track.durationMs)
            append('|').append(sourceFile?.length() ?: -1L)
            append('|').append(sourceFile?.lastModified() ?: -1L)
        }
        val digest = MessageDigest.getInstance("SHA-256").digest(source.toByteArray(Charsets.UTF_8))
        return digest.take(16).joinToString("") { "%02x".format(it) }
    }

    private fun pruneOldFiles(dir: File) {
        val files = dir.listFiles { f -> f.isFile && (f.name.endsWith(".wav") || f.name.endsWith(".part")) } ?: return
        val sorted = files.sortedByDescending { it.lastModified() }
        var total = 0L
        sorted.forEachIndexed { index, file ->
            total += file.length()
            if (index >= MAX_CACHE_FILES || total > MAX_CACHE_BYTES) {
                runCatching { file.delete() }
            }
        }
    }

    private suspend fun decodeToWav(context: Context, track: Track, target: File) {
        // JMAC 只接受本地 .ape 文件；SAF 或 U 盘文档 URI 先复制到缓存目录。
        val localSource = resolveLocalFile(track)
        val tempCopy = if (localSource != null) null else copyToTempApe(context, track)
        val source = localSource ?: tempCopy!!
        try {
            val apeFile = ApeFile.createFile(source.absolutePath, "r")
            val decoder = IAPEDecompress.CreateIAPEDecompress(apeFile)
                ?: throw IllegalStateException("无法解析 APE 文件")
            val ioSource = decoder.apeInfoIoSource
            try {
                val sampleRate = decoder.apeInfoSampleRate
                val channels = decoder.apeInfoChannels
                val bits = decoder.apeInfoBitsPerSample
                val blockAlign = decoder.apeInfoBlockAlign
                val totalBlocks = decoder.apeInfoTotalBlocks.coerceAtLeast(0)
                if (channels !in 1..2 || sampleRate <= 0 || bits !in listOf(8, 16, 24)) {
                    throw IllegalStateException("不支持的 APE 参数：${channels}ch/${bits}bit/${sampleRate}Hz")
                }
                val expectedBytes = totalBlocks.toLong() * channels * 2L
                val blocksPerChunk = 4096
                val rawBuffer = ByteArray(blocksPerChunk * blockAlign)
                val outBuffer = ByteArray(blocksPerChunk * channels * 2)
                var written = 0L
                var chunks = 0
                BufferedOutputStream(FileOutputStream(target), 1 shl 18).use { out ->
                    out.write(FlacCompat.wavHeader(sampleRate, channels, expectedBytes))
                    while (true) {
                        if (chunks % 8 == 0) currentCoroutineContext().ensureActive()
                        val blocks = decoder.GetData(rawBuffer, blocksPerChunk)
                        if (blocks <= 0) break
                        val sampleCount = blocks * channels
                        val outBytes: Int
                        if (bits == 16 && blockAlign == channels * 2) {
                            outBytes = blocks * blockAlign
                            out.write(rawBuffer, 0, outBytes)
                        } else {
                            outBytes = sampleCount * 2
                            var src = 0
                            var dst = 0
                            if (bits == 16) {
                                repeat(sampleCount) {
                                    outBuffer[dst++] = rawBuffer[src++]
                                    outBuffer[dst++] = rawBuffer[src++]
                                }
                            } else if (bits == 24) {
                                val stride = blockAlign / channels
                                repeat(sampleCount) {
                                    // 24bit 小端取高 16bit，避免超出老车机 WAV 解码位深。
                                    val b1 = rawBuffer[src + 1].toInt() and 0xff
                                    val b2 = rawBuffer[src + 2]
                                    outBuffer[dst++] = b1.toByte()
                                    outBuffer[dst++] = b2
                                    src += stride
                                }
                            } else {
                                val stride = blockAlign / channels
                                repeat(sampleCount) {
                                    val v = ((rawBuffer[src].toInt() and 0xff) - 128) shl 8
                                    outBuffer[dst++] = (v and 0xff).toByte()
                                    outBuffer[dst++] = ((v shr 8) and 0xff).toByte()
                                    src += stride
                                }
                            }
                            out.write(outBuffer, 0, outBytes)
                        }
                        written += outBytes
                        chunks++
                    }
                    out.flush()
                }
                if (written <= 0L) throw IllegalStateException("APE 解码结果为空")
                if (written != expectedBytes) {
                    RandomAccessFile(target, "rw").use { raf ->
                        raf.seek(0)
                        raf.write(FlacCompat.wavHeader(sampleRate, channels, written))
                    }
                }
            } finally {
                runCatching { ioSource?.close() }
            }
        } finally {
            runCatching { tempCopy?.delete() }
        }
    }

    private fun resolveLocalFile(track: Track): File? {
        val path = track.path
        if (!path.isNullOrBlank()) {
            val f = File(path)
            if (f.isFile && f.canRead()) return f
        }
        val uri = track.uri
        if (uri.scheme == "file") {
            val f = uri.path?.let { File(it) }
            if (f != null && f.isFile && f.canRead()) return f
        }
        return null
    }

    private fun copyToTempApe(context: Context, track: Track): File {
        val temp = File(context.cacheDir, "ape_source_${System.nanoTime()}.ape")
        val input = context.contentResolver.openInputStream(track.uri)
            ?: throw IllegalStateException("无法读取 APE 文件")
        try {
            input.use { src ->
                BufferedOutputStream(FileOutputStream(temp), 1 shl 18).use { dst ->
                    src.copyTo(dst, 1 shl 18)
                }
            }
        } catch (t: Throwable) {
            runCatching { temp.delete() }
            throw t
        }
        return temp
    }
}