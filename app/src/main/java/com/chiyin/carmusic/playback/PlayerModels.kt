package com.chiyin.carmusic.playback

import androidx.compose.runtime.Immutable
import androidx.media3.common.Player
import com.chiyin.carmusic.data.Track

@Immutable
data class PlayerUiState(
    val current: Track? = null,
    val queue: List<Track> = emptyList(),
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffle: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_ALL,
    /** 正在把 FLAC / APE 预先转成可播放的 WAV。 */
    val preparingFlac: Boolean = false,
    /** 软件解码时展示给用户的文案，例如“正在解码 APE 音频…”。 */
    val preparingLabel: String = "",
)
/** 已选择的本地文件夹摘要，用于歌曲页与设置页展示。 */
@Immutable
data class FolderSummary(
    val folderCount: Int = 0,
    val trackCount: Int = 0,
    val folderNames: List<String> = emptyList(),
)

/** 一个已选文件夹及其扫描出的曲目，用于在歌曲页按文件夹查看和播放。 */
@Immutable
data class FolderCollection(
    val uri: String,
    val name: String,
    val tracks: List<Track>,
)

/** 歌曲页资料库筛选：全部 / 仅本机 / 指定文件夹。 */
object LibraryFilters {
    const val ALL = "all"
    const val LOCAL = "local"
    const val FOLDER_PREFIX = "folder:"

    fun folder(uri: String): String = FOLDER_PREFIX + uri

    fun folderUri(key: String): String? =
        if (key.startsWith(FOLDER_PREFIX)) key.removePrefix(FOLDER_PREFIX) else null
}

/** 持久化的播放现场：用于下次启动恢复歌曲、队列、播放位置与上次是否在播放。 */
@Immutable
data class PlaybackSnapshot(
    val queue: List<Track>,
    val index: Int,
    val positionMs: Long,
    val wasPlaying: Boolean = false,
)
