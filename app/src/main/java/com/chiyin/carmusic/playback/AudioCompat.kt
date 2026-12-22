package com.chiyin.carmusic.playback

import android.content.Context
import android.net.Uri
import com.chiyin.carmusic.data.Track
import java.io.File

/** 统一管理需要软件转 WAV 再播放的格式：老系统 FLAC 与所有系统的 APE。 */
object AudioCompat {

    fun requiresSoftwareDecode(track: Track, forceFlac: Boolean = false): Boolean =
        !track.isOnline && (FlacCompat.requiresSoftwareDecode(track, forceFlac) || ApeCompat.requiresSoftwareDecode(track))

    fun cachedWav(context: Context, track: Track, forceFlac: Boolean = false): File? =
        FlacCompat.cachedWav(context, track, forceFlac) ?: ApeCompat.cachedWav(context, track)

    suspend fun ensureWav(context: Context, track: Track, forceFlac: Boolean = false): File =
        if (ApeCompat.requiresSoftwareDecode(track)) {
            ApeCompat.ensureWav(context, track)
        } else {
            FlacCompat.ensureWav(context, track, forceFlac)
        }

    fun isWavUri(uri: Uri?): Boolean =
        FlacCompat.isWavUri(uri) || ApeCompat.isWavUri(uri)

    fun decodeLabel(track: Track): String =
        if (ApeCompat.requiresSoftwareDecode(track)) "正在解码 APE 音频…" else "正在解码 FLAC 音频…"
}