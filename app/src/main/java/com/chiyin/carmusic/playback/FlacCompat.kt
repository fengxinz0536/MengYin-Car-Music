package com.chiyin.carmusic.playback

import android.content.Context
import android.net.Uri
import android.os.Build
import com.chiyin.carmusic.data.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.jflac.FLACDecoder
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * 老系统（Android 5.x）部分设备（例如 MTK 平台）的平台 FLAC 解码器存在缺陷：能读出文件，
 * 但解码首帧持续失败并卡在缓冲。这里用纯 Java 的 jFLAC 将此类 FLAC 转成 16bit PCM WAV
 * 缓存，再交给 ExoPlayer 播放。
 */
object FlacCompat {

    const val CACHE_DIR_NAME = "flac_pcm"

    private val locks = ConcurrentHashMap<String, Mutex>()

    /** Android 5.x 默认启用兼容转码；兼容内核下可由用户强制所有 FLAC 走 JMAC 软件解码。 */
    fun requiresSoftwareDecode(track: Track, force: Boolean = false): Boolean =
        !track.isOnline && isFlacTrack(track) && (force || Build.VERSION.SDK_INT < Build.VERSION_CODES.M)

    fun isFlacTrack(track: Track): Boolean {
        if (track.isOnline) return false
        val path = track.path?.lowercase()
        if (path != null && path.endsWith(".flac")) return true
        val uriText = track.uri.toString().lowercase()
        if (uriText.endsWith(".flac")) return true
        val last = track.uri.lastPathSegment?.lowercase()
        return last != null && last.endsWith(".flac")
    }

    fun isWavUri(uri: Uri?): Boolean {
        val value = uri ?: return false
        return value.scheme == "file" && value.path?.contains("/$CACHE_DIR_NAME/") == true
    }

    fun cachedWav(context: Context, track: Track, force: Boolean = false): File? {
        if (!requiresSoftwareDecode(track, force)) return null
        val file = File(File(context.filesDir, CACHE_DIR_NAME), "${cacheKey(track)}.wav")
        return file.takeIf { it.isFile && it.length() > 44L }
    }

    /** 返回可直接播放的 WAV 文件；如果缓存不存在则在 IO 线程完整解码一份。 */
    suspend fun ensureWav(context: Context, track: Track, force: Boolean = false): File {
        cachedWav(context, track, force)?.let { return it }
        val key = cacheKey(track)
        val lock = locks.getOrPut(key) { Mutex() }
        return lock.withLock {
            cachedWav(context, track, force)?.let { return@withLock it }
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
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".wav") } ?: return
        if (files.size <= 12) return
        files.sortedBy { it.lastModified() }.take(files.size - 12).forEach { runCatching { it.delete() } }
    }

    private suspend fun decodeToWav(context: Context, track: Track, target: File) {
        var input: InputStream? = null
        val rawPath = track.path
        if (!rawPath.isNullOrBlank()) {
            val f = File(rawPath)
            if (f.isFile && f.canRead()) input = FileInputStream(f)
        }
        if (input == null) {
            input = context.contentResolver.openInputStream(track.uri)
        }
        if (input == null) throw IllegalStateException("无法读取 FLAC 文件")
        BufferedInputStream(input, 1 shl 20).use { buffered ->
            val decoder = FLACDecoder(buffered)
            val info = decoder.readStreamInfo()
            decoder.readMetadata(info)
            val channels = info.channels
            val bits = info.bitsPerSample
            val sampleRate = info.sampleRate
            if (channels <= 0 || sampleRate <= 0 || bits !in listOf(8, 16, 24)) {
                throw IllegalStateException("不支持的 FLAC 参数：${channels}ch/${bits}bit/${sampleRate}Hz")
            }
            val totalSamples = info.totalSamples.coerceAtLeast(0L)
            val expectedBytes = if (totalSamples > 0) totalSamples * channels * 2L else 0L
            BufferedOutputStream(FileOutputStream(target), 1 shl 18).use { out ->
                out.write(wavHeader(sampleRate, channels, expectedBytes))
                var written = 0L
                var frames = 0
                while (true) {
                    if (frames % 16 == 0) currentCoroutineContext().ensureActive()
                    val frame = decoder.readNextFrame() ?: break
                    val block = frame.header.blockSize
                    if (block <= 0) continue
                    val data = decoder.channelData
                    val bytes = ByteArray(block * channels * 2)
                    var p = 0
                    when (bits) {
                        16 -> for (i in 0 until block) {
                            for (c in 0 until channels) {
                                val v = data[c].output[i].toShort()
                                bytes[p++] = (v.toInt() and 0xff).toByte()
                                bytes[p++] = ((v.toInt() shr 8) and 0xff).toByte()
                            }
                        }
                        24 -> for (i in 0 until block) {
                            for (c in 0 until channels) {
                                val v = data[c].output[i] shr 8
                                bytes[p++] = (v and 0xff).toByte()
                                bytes[p++] = ((v shr 8) and 0xff).toByte()
                            }
                        }
                        else -> for (i in 0 until block) {
                            for (c in 0 until channels) {
                                val v = data[c].output[i] shl 8
                                bytes[p++] = (v and 0xff).toByte()
                                bytes[p++] = ((v shr 8) and 0xff).toByte()
                            }
                        }
                    }
                    out.write(bytes)
                    written += bytes.size
                    frames++
                }
                out.flush()
                if (written <= 0L) throw IllegalStateException("FLAC 解码结果为空")
                if (expectedBytes != written) {
                    RandomAccessFile(target, "rw").use { raf ->
                        val header = wavHeader(sampleRate, channels, written)
                        raf.seek(0)
                        raf.write(header)
                    }
                }
            }
        }
    }

    internal fun wavHeader(sampleRate: Int, channels: Int, dataBytes: Long): ByteArray {
        val size = dataBytes.coerceIn(0L, 0x7FFFFFFFL)
        return ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt((36L + size).toInt())
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(1)
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(sampleRate * channels * 2)
            putShort((channels * 2).toShort())
            putShort(16)
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(size.toInt())
        }.array()
    }
}
