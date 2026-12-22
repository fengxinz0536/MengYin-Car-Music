package com.chiyin.carmusic.source

import android.net.Uri
import androidx.compose.runtime.Immutable
import com.chiyin.carmusic.data.Track
import java.util.Locale
import kotlin.math.abs

/** 音乐源管理页默认预填的推荐洛雪兼容聚合源（仅预填，不自动下载或启用）。 */
const val DEFAULT_ONLINE_SOURCE_URL = "https://gcore.jsdelivr.net/gh/liuyunss/LX-source@master/juhe.js"


/** 自定义源初始化状态。 */
enum class SourceStatus(val id: String, val label: String) {
    INITIALIZING("initializing", "初始化中"),
    READY("ready", "可用"),
    FAILED("failed", "失败"),
    DISABLED("disabled", "已禁用");

    companion object {
        fun fromId(id: String?): SourceStatus = entries.firstOrNull { it.id == id } ?: INITIALIZING
    }
}

/** 从脚本头部注释解析出的元信息。 */
@Immutable
data class SourceMetadata(
    val name: String,
    val version: String = "",
    val author: String = "",
    val description: String = "",
    val homepage: String = "",
)

/** 脚本通过 inited 事件声明的平台源。 */
@Immutable
data class SourcePlatform(
    val key: String,
    val name: String,
    val actions: List<String> = listOf("musicUrl"),
    val qualities: List<String> = listOf("128k"),
)

/** 已导入的自定义音乐源。 */
@Immutable
data class MusicSource(
    val id: String,
    val name: String,
    val version: String = "",
    val author: String = "",
    val description: String = "",
    val homepage: String = "",
    val fileName: String = "",
    val enabled: Boolean = true,
    val status: SourceStatus = SourceStatus.INITIALIZING,
    val error: String? = null,
    val importedAt: Long = 0L,
    val platforms: List<SourcePlatform> = emptyList(),
) {
    val available: Boolean get() = enabled && status == SourceStatus.READY
    val platformSummary: String
        get() = platforms.joinToString(" / ") { it.name.ifBlank { it.key } }
}

/** 在线搜索得到的一首歌曲；infoJson 原样传回源的 info.musicInfo。 */
@Immutable
data class SourceTrack(
    val sourceId: String,
    val sourceName: String,
    val platform: String,
    val songId: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val artworkUrl: String? = null,
    val infoJson: String,
)

/** 在线搜索按源分组的展示结构。 */
@Immutable
data class SourceSearchGroup(
    val sourceId: String,
    val sourceName: String,
    val tracks: List<SourceTrack>,
)

/** 在线搜索类型：歌曲 / 歌单。 */
enum class OnlineSearchType(val key: String, val label: String) {
    SONG("song", "歌曲"),
    PLAYLIST("playlist", "歌单");

    companion object {
        fun fromKey(key: String?): OnlineSearchType = entries.firstOrNull { it.key == key } ?: SONG
    }
}

/** 在线搜索得到的一个歌单。 */
@Immutable
data class SourcePlaylist(
    val sourceId: String,
    val sourceName: String,
    val platform: String,
    val playlistId: String,
    val name: String,
    val creator: String = "",
    val coverUrl: String? = null,
    val trackCount: Int = 0,
    val description: String = "",
    val playCount: Long = 0L,
)

/** 歌单搜索结果按源分组。 */
@Immutable
data class SourcePlaylistGroup(
    val sourceId: String,
    val sourceName: String,
    val playlists: List<SourcePlaylist>,
)

fun SourceTrack.toTrack(): Track {
    val stable = "$sourceId|$platform|$songId|$title|$artist"
    val negativeId = -abs(stable.hashCode().toLong()).coerceAtLeast(1L)
    return Track(
        id = negativeId,
        uri = Uri.parse("moyin-source://${Uri.encode(sourceId)}/${Uri.encode(platform)}/${Uri.encode(songId)}"),
        title = title.ifBlank { "未知歌曲" },
        artist = artist.ifBlank { "未知歌手" },
        album = album.ifBlank { "未知专辑" },
        durationMs = durationMs.coerceAtLeast(0L),
        isOnline = true,
        sourceName = sourceName,
        sourceId = sourceId,
        sourceKey = platform,
        sourceInfoJson = infoJson,
        artworkUrl = artworkUrl,
    )
}

fun SourceTrack.displaySubtitle(): String = buildString {
    append(artist.ifBlank { "未知歌手" })
    if (album.isNotBlank() && album != "未知专辑") append(" · ").append(album)
}

/** 对用户隐藏完整异常堆栈，只保留可读的短原因。 */
fun Throwable.toSourceMessage(fallback: String = "未知错误"): String {
    val raw = message?.trim().orEmpty()
    if (raw.isBlank()) return fallback
    return raw.lineSequence().firstOrNull()?.take(120)?.ifBlank { fallback } ?: fallback
}

/** 把文件名/脚本名清洗成较短的展示名称。 */
fun cleanSourceName(raw: String?): String {
    val base = raw?.trim().orEmpty().substringBeforeLast('.')
    return base.ifBlank { "未命名源" }.take(24)
}

fun formatSourceTime(timestampMs: Long): String {
    if (timestampMs <= 0L) return ""
    return java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.CHINA).format(java.util.Date(timestampMs))
}

/** 搜索页在线搜索状态。 */
@Immutable
data class OnlineSearchUiState(
    val query: String = "",
    val type: OnlineSearchType = OnlineSearchType.SONG,
    val platform: String = "",
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val searched: Boolean = false,
    val page: Int = 1,
    val hasMore: Boolean = false,
    val total: Int = -1,
    val hasEnabledSource: Boolean = true,
    val groups: List<SourceSearchGroup> = emptyList(),
    val playlistGroups: List<SourcePlaylistGroup> = emptyList(),
    val error: String? = null,
)

/** 歌单详情页状态：打开歌单后按需拉取歌曲列表。 */
@Immutable
data class OnlinePlaylistDetailUiState(
    val playlist: SourcePlaylist? = null,
    val loading: Boolean = false,
    val group: SourceSearchGroup? = null,
    val error: String? = null,
) {
    val active: Boolean get() = playlist != null || loading || error != null
}
