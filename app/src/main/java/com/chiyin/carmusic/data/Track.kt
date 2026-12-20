package com.chiyin.carmusic.data

import android.net.Uri
import androidx.compose.runtime.Immutable

@Immutable
data class Track(
    val id: Long,
    val uri: Uri,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val albumId: Long = -1L,
    val path: String? = null,
    val isOnline: Boolean = false,
    /** 文件夹来源名称；普通 MediaStore 曲目为空。 */
    val sourceName: String? = null,
    /** SAF 文件夹中与音频同目录匹配到的 .lrc 文档 URI。 */
    val lyricsUri: String? = null,
    /** SAF 文件夹中同目录的 cover.jpg / folder.jpg 等封面文档 URI。 */
    val coverUri: String? = null,
)