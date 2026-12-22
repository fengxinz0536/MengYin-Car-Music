package com.chiyin.carmusic.ui.portrait

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.chiyin.carmusic.BuildConfig
import com.chiyin.carmusic.R
import com.chiyin.carmusic.data.DownloadFolder
import com.chiyin.carmusic.data.OnlineDownloadOptions
import com.chiyin.carmusic.data.Track
import com.chiyin.carmusic.data.formatBytes
import com.chiyin.carmusic.playback.FolderCollection
import com.chiyin.carmusic.playback.LibraryFilters
import com.chiyin.carmusic.playback.FolderSummary
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chiyin.carmusic.playback.OnlineDownloadUiState
import com.chiyin.carmusic.playback.PlayerUiState
import com.chiyin.carmusic.playback.PlayerViewModel
import com.chiyin.carmusic.source.MusicSource
import com.chiyin.carmusic.source.OnlinePlaylistDetailUiState
import com.chiyin.carmusic.source.OnlineSearchType
import com.chiyin.carmusic.source.OnlineSearchUiState
import com.chiyin.carmusic.source.PlatformCatalog
import com.chiyin.carmusic.source.SourcePlaylist
import com.chiyin.carmusic.source.SourcePlaylistGroup
import com.chiyin.carmusic.source.SourceSearchGroup
import com.chiyin.carmusic.source.SourceTrack
import com.chiyin.carmusic.source.toTrack
import com.chiyin.carmusic.ui.components.TrackCover
import com.chiyin.carmusic.ui.components.TrackCoverRounded
import com.chiyin.carmusic.ui.components.TrackRow
import com.chiyin.carmusic.ui.theme.AppButtonShape
import com.chiyin.carmusic.ui.theme.MengYinTheme
import com.chiyin.carmusic.ui.theme.Skin
import java.util.Locale

@Composable
fun LibraryPermissionCard(
    onRequest: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MengYinTheme.colors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(24.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(colors.surface)
            .clickable(onClick = onRequest)
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_music),
            contentDescription = null,
            tint = colors.accent,
            modifier = Modifier.height(42.dp),
        )
        Text(
            text = "允许读取本机音乐",
            color = colors.textPrimary,
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 12.dp, bottom = 6.dp),
        )
        Text(
            text = stringResource(R.string.brand_name) + "需要读取本机与 U 盘中的音频文件来建立歌曲资料库。点击授权，不会上传任何本地文件。",
            color = colors.textSecondary,
            fontSize = 12.sp,
            lineHeight = 18.sp,
            textAlign = TextAlign.Center,
        )
        Text(
            text = "点击授权",
            color = colors.accent,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 14.dp),
        )
    }
}

private data class SongSourceChip(val key: String, val label: String, val count: Int)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SongsPortraitScreen(
    tracks: List<Track>,
    state: PlayerUiState,
    isScanning: Boolean,
    hasPermission: Boolean,
    onRequestPermission: () -> Unit,
    onPlayAll: (List<Track>) -> Unit,
    onPlayTrack: (Track, List<Track>) -> Unit,
    onRescan: () -> Unit,
    filterKey: String = LibraryFilters.ALL,
    onFilterChange: (String) -> Unit = {},
    folderSummary: FolderSummary = FolderSummary(),
    folderCollections: List<FolderCollection> = emptyList(),
    folderNotice: String? = null,
    onPickFolder: (() -> Unit)? = null,
    onDismissFolderNotice: () -> Unit = {},
    onRemoveTrack: (Track) -> Unit = {},
    onCloseSource: (String) -> Unit = {},
    onAddToQueue: (Track) -> Unit = {},
    wideActions: Boolean = false,
    showPageHeader: Boolean = true,
) {
    val colors = MengYinTheme.colors
    var pendingDelete by remember { mutableStateOf<Track?>(null) }
    var pendingCloseChip by remember { mutableStateOf<SongSourceChip?>(null) }
    var songGrid by rememberSaveable { mutableStateOf(false) }
    val localTracks = remember(tracks) { tracks.filter { it.id >= 0L } }
    val folderUri = LibraryFilters.folderUri(filterKey)
    val activeFolder = remember(folderCollections, folderUri) {
        folderUri?.let { uri -> folderCollections.firstOrNull { it.uri == uri } }
    }
    val visibleTracks = remember(tracks, localTracks, activeFolder, filterKey) {
        when {
            filterKey == LibraryFilters.LOCAL -> localTracks
            folderUri != null -> activeFolder?.tracks.orEmpty()
            else -> tracks
        }
    }
    val chips = remember(tracks, localTracks, folderCollections) {
        buildList {
            add(SongSourceChip(LibraryFilters.ALL, "全部", tracks.size))
            if (localTracks.isNotEmpty()) add(SongSourceChip(LibraryFilters.LOCAL, "本地", localTracks.size))
            folderCollections.forEach { folder ->
                add(SongSourceChip(LibraryFilters.folder(folder.uri), folder.name, folder.tracks.size))
            }
        }
    }
    val subtitle = when {
        isScanning && folderUri != null -> "正在扫描所选文件夹…"
        isScanning -> "正在扫描内置存储与 U 盘…"
        activeFolder != null -> "文件夹 · ${activeFolder.name} · ${visibleTracks.size} 首"
        !hasPermission && tracks.isEmpty() -> "尚未授权读取本地音乐"
        filterKey == LibraryFilters.LOCAL -> "本地音乐 · ${visibleTracks.size} 首"
        folderSummary.folderCount > 0 && !hasPermission -> "文件夹音乐 · ${tracks.size} 首"
        folderSummary.folderCount > 0 -> "存储设备与文件夹 · ${tracks.size} 首"
        else -> "内置存储与 U 盘 · ${tracks.size} 首"
    }
    val scanAction = if (hasPermission) onRescan else onRequestPermission

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (showPageHeader) 66.dp else 40.dp)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showPageHeader) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "歌曲",
                        color = colors.textPrimary,
                        fontSize = 28.sp,
                        fontFamily = FontFamily.Serif,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                    Text(
                        text = subtitle,
                        color = colors.textSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else {
                Text(
                    text = subtitle,
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            if (visibleTracks.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .height(if (showPageHeader) 38.dp else 32.dp)
                        .clip(AppButtonShape)
                        .clickable(role = androidx.compose.ui.semantics.Role.Button) { onPlayAll(visibleTracks) }
                        .padding(horizontal = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "播放全部",
                        color = colors.accent,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                }
            }
        }
        if (folderNotice != null) {
            FolderNoticeBanner(
                message = folderNotice,
                onDismiss = onDismissFolderNotice,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
        }

        // 资料库操作：扫描本机与选择文件夹同属一级入口；随机播放只在正在播放页切换。
        if (wideActions) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SoftPillButton(
                    text = "扫描存储",
                    icon = R.drawable.ic_refresh,
                    onClick = scanAction,
                    modifier = Modifier.widthIn(max = 200.dp).weight(1f, fill = false),
                )
                if (onPickFolder != null) {
                    SoftPillButton(
                        text = "文件夹浏览",
                        icon = R.drawable.ic_folder,
                        onClick = onPickFolder,
                        modifier = Modifier.widthIn(max = 200.dp).weight(1f, fill = false),
                    )
                }
                Spacer(Modifier.weight(1f))
                SongViewToggleButton(
                    isGrid = songGrid,
                    onClick = { songGrid = !songGrid },
                    size = 34.dp,
                )
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SoftPillButton(
                    text = "扫描存储",
                    icon = R.drawable.ic_refresh,
                    onClick = scanAction,
                    modifier = Modifier.weight(1f),
                )
                if (onPickFolder != null) {
                    SoftPillButton(
                        text = "文件夹浏览",
                        icon = R.drawable.ic_folder,
                        onClick = onPickFolder,
                        modifier = Modifier.weight(1f),
                    )
                }
                SongViewToggleButton(
                    isGrid = songGrid,
                    onClick = { songGrid = !songGrid },
                    size = 34.dp,
                )
            }
        }

        if (chips.isNotEmpty() && (tracks.isNotEmpty() || folderCollections.isNotEmpty())) {
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                chips.forEach { chip ->
                    val selected = chip.key == filterKey
                    val isFolder = chip.key.startsWith(LibraryFilters.FOLDER_PREFIX)
                    Row(
                        modifier = Modifier
                            .height(30.dp)
                            .clip(AppButtonShape)
                            .background(if (selected) colors.accentSoft else colors.surface)
                            .clickable(role = androidx.compose.ui.semantics.Role.Button) { onFilterChange(chip.key) }
                            .semantics { this.selected = selected }
                            .padding(start = 12.dp, end = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (isFolder) {
                            Icon(
                                painter = painterResource(R.drawable.ic_folder),
                                contentDescription = null,
                                tint = if (selected) colors.accent else colors.textSecondary,
                                modifier = Modifier.height(15.dp),
                            )
                        }
                        Text(
                            text = "${chip.label} ${chip.count}",
                            color = if (selected) colors.accent else colors.textSecondary,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .then(if (isFolder) Modifier.widthIn(max = 220.dp).padding(start = 5.dp) else Modifier),
                        )
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .clip(CircleShape)
                                .clickable(role = androidx.compose.ui.semantics.Role.Button) {
                                    pendingCloseChip = chip
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_close),
                                contentDescription = "关闭${chip.label}",
                                tint = if (selected) colors.accent.copy(alpha = 0.85f) else colors.textTertiary,
                                modifier = Modifier.size(12.dp),
                            )
                        }
                    }
                }
            }
        }

        if (!hasPermission && tracks.isEmpty()) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                LibraryPermissionCard(onRequest = onRequestPermission)
                if (onPickFolder != null) {
                    Text(
                        text = "也可以点击上方「文件夹浏览」，直接打开 U 盘根目录点歌",
                        color = colors.textSecondary,
                        fontSize = 12.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 32.dp, vertical = 8.dp),
                    )
                }
            }
            return@Column
        }

        when {
            isScanning && visibleTracks.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = colors.accent, strokeWidth = 2.dp)
                        Text(
                            text = if (folderUri != null) "正在扫描所选文件夹…" else "正在扫描内置存储与 U 盘…",
                            color = colors.textSecondary,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(top = 14.dp),
                        )
                    }
                }
            }
            visibleTracks.isEmpty() -> {
                Box(
                    Modifier.fillMaxSize().padding(16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    LibraryEmptyPanel(
                        icon = R.drawable.ic_music,
                        title = if (activeFolder != null) "这个文件夹没有音乐" else "没有找到本地音乐",
                        body = if (activeFolder != null) {
                            "「${activeFolder.name}」里没有识别到支持的音频文件，可换一个文件夹试试"
                        } else {
                            "检查存储权限后重新扫描，或点击上方「文件夹浏览」直接选择车机 U 盘里的歌曲"
                        },
                    )
                }
            }
            songGrid -> {
                FiveColumnSongGrid(
                    tracks = visibleTracks,
                    currentId = state.current?.id,
                    isPlaying = state.isPlaying,
                    onPlay = { onPlayTrack(it, visibleTracks) },
                    onAddToQueue = onAddToQueue,
                    modifier = Modifier.fillMaxSize().padding(top = 8.dp),
                )
            }
            else -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(top = 6.dp),
                    contentPadding = PaddingValues(bottom = 12.dp),
                ) {
                    itemsIndexed(visibleTracks, key = { _, item -> "${item.id}:${item.uri}" }) { index, track ->
                        TrackRow(
                            track = track,
                            index = index,
                            isCurrent = state.current?.id == track.id,
                            isPlaying = state.isPlaying,
                            onClick = { onPlayTrack(track, visibleTracks) },
                            trailing = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    TrackAddButton { onAddToQueue(track) }
                                    TrackDeleteButton(onClick = { pendingDelete = track })
                                }
                            },
                        )
                    }
                }
            }
        }
    }
    pendingDelete?.let { target ->
        RemoveTrackConfirmDialog(
            track = target,
            onConfirm = {
                pendingDelete = null
                onRemoveTrack(target)
            },
            onDismiss = { pendingDelete = null },
        )
    }
    pendingCloseChip?.let { chip ->
        CloseSourceConfirmDialog(
            chip = chip,
            onConfirm = {
                pendingCloseChip = null
                onCloseSource(chip.key)
            },
            onDismiss = { pendingCloseChip = null },
        )
    }
}

@Composable
private fun SongViewToggleButton(
    isGrid: Boolean,
    onClick: () -> Unit,
    size: Dp = 34.dp,
) {
    val colors = MengYinTheme.colors
    Box(
        modifier = Modifier
            .size(size)
            .clip(AppButtonShape)
            .background(colors.surface)
            .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(if (isGrid) R.drawable.ic_view_list else R.drawable.ic_view_grid),
            contentDescription = if (isGrid) "切换为歌曲列表" else "切换为横向五宫格",
            tint = colors.accent,
            modifier = Modifier.size(18.dp),
        )
    }
}

/**
 * 横向五宫格歌曲视图：一屏横向排布 5 个封面卡片，左右滑动查看更多歌曲，点击歌曲即可播放。
 */
@Composable
private fun FiveColumnSongGrid(
    tracks: List<Track>,
    currentId: Long?,
    isPlaying: Boolean,
    onPlay: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val colors = MengYinTheme.colors
    val state = androidx.compose.foundation.lazy.rememberLazyListState()
    BoxWithConstraints(modifier) {
        val wide = maxWidth >= 480.dp
        // 横屏车机高度很紧张（约 360dp），网格区域只剩约 90dp：按可用高度同时缩放封面，给歌曲名留出位置。
        val tight = maxHeight < 150.dp
        val horizontalPadding = if (wide) 16.dp else 10.dp
        val spacing = if (wide) 12.dp else 6.dp
        val verticalPadding = if (tight) 2.dp else 4.dp
        val itemPadding = if (tight) 2.dp else 4.dp
        val titleSpacing = if (tight) 3.dp else 5.dp
        val itemWidth = ((maxWidth - horizontalPadding * 2 - spacing * 4) / 5).coerceAtLeast(54.dp)
        val titleSize = if (tight) 10.sp else if (wide) 12.sp else 10.sp
        val titleBlock = if (tight) 28.dp else if (wide) 50.dp else 38.dp
        val coverByWidth = (itemWidth - itemPadding * 2).coerceAtLeast(40.dp)
        val coverByHeight = (maxHeight - verticalPadding * 2 - itemPadding * 2 - titleSpacing - titleBlock)
            .coerceAtLeast(38.dp)
        val coverSize = minOf(coverByWidth, coverByHeight)
        val plusSize = if (tight) 18.dp else 22.dp
        val plusIconSize = if (tight) 12.dp else 14.dp
        LazyRow(
            state = state,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = horizontalPadding, vertical = verticalPadding),
            horizontalArrangement = Arrangement.spacedBy(spacing),
        ) {
            itemsIndexed(tracks, key = { _, item -> item.id.toString() + ":" + item.uri }) { _, track ->
                val current = track.id == currentId
                Column(
                    modifier = Modifier
                        .width(itemWidth)
                        .clip(AppButtonShape)
                        .background(if (current) colors.accentSoft.copy(alpha = 0.5f) else Color.Transparent)
                        .clickable(role = androidx.compose.ui.semantics.Role.Button) { onPlay(track) }
                        .padding(itemPadding),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(contentAlignment = Alignment.BottomEnd) {
                        TrackCoverRounded(track, coverSize, corner = 8.dp)
                        if (current) {
                            Box(
                                modifier = Modifier
                                    .padding(4.dp)
                                    .size(18.dp)
                                    .clip(CircleShape)
                                    .background(colors.accent),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    painter = painterResource(if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play),
                                    contentDescription = "正在播放",
                                    tint = colors.onAccent,
                                    modifier = Modifier.size(11.dp),
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(if (tight) 2.dp else 4.dp)
                                .size(plusSize)
                                .clip(CircleShape)
                                .background(colors.surface.copy(alpha = 0.88f))
                                .clickable(role = androidx.compose.ui.semantics.Role.Button) { onAddToQueue(track) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_add),
                                contentDescription = "添加${track.title}到播放列表",
                                tint = colors.accent,
                                modifier = Modifier.size(plusIconSize),
                            )
                        }
                    }
                    Spacer(Modifier.height(titleSpacing))
                    Text(
                        text = track.title,
                        color = if (current) colors.accent else colors.textPrimary,
                        fontSize = titleSize,
                        fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
                        lineHeight = (titleSize.value + 3).sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (wide && !tight) {
                        Text(
                            text = track.artist,
                            color = colors.textSecondary,
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(top = 1.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CloseSourceConfirmDialog(
    chip: SongSourceChip,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = MengYinTheme.colors
    val isAll = chip.key == LibraryFilters.ALL
    val isLocal = chip.key == LibraryFilters.LOCAL
    val message = when {
        isAll -> "将关闭当前全部歌曲列表（含已添加文件夹），不会删除本地音乐文件；文件夹来源关闭后可重新选择文件夹添加。"
        isLocal -> "将把本地扫描到的 ${chip.count} 首歌曲从列表移除，不会删除本地音乐文件；文件夹中的歌曲不受影响。"
        else -> "将关闭文件夹「${chip.label}」来源（${chip.count} 首），不会删除本地音乐文件。"
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = {
            Text(
                text = "关闭「${chip.label}」？",
                color = colors.textPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
            )
        },
        text = {
            Text(
                text = message,
                color = colors.textSecondary,
                fontSize = 14.sp,
                lineHeight = 20.sp,
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("关闭", color = colors.accent, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = colors.textSecondary)
            }
        },
    )
}

@Composable
private fun TrackAddButton(onClick: () -> Unit) {
    val colors = MengYinTheme.colors
    Box(
        modifier = Modifier
            .size(32.dp)
            .clip(CircleShape)
            .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_add),
            contentDescription = "添加到播放列表",
            tint = colors.accent,
            modifier = Modifier.size(19.dp),
        )
    }
}

@Composable
private fun TrackDeleteButton(onClick: () -> Unit) {
    val colors = MengYinTheme.colors
    Box(
        modifier = Modifier
            .size(32.dp)
            .clip(CircleShape)
            .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_delete),
            contentDescription = "从列表删除",
            tint = colors.textTertiary,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun RemoveTrackConfirmDialog(
    track: Track,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = MengYinTheme.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = {
            Text(
                text = "从列表中删除歌曲？",
                color = colors.textPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
            )
        },
        text = {
            Text(
                text = "将《${track.title}》从本地歌曲列表中移除，不会删除手机/U 盘里的本地音乐文件，之后重新扫描也不会再显示。",
                color = colors.textSecondary,
                fontSize = 14.sp,
                lineHeight = 20.sp,
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("删除", color = colors.accent, fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = colors.textSecondary)
            }
        },
    )
}

@Composable
private fun SoftPillButton(
    text: String,
    icon: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = MengYinTheme.colors
    Row(
        modifier = modifier
            .height(36.dp)
            .clip(AppButtonShape)
            .background(colors.accentSoft)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = null,
            tint = if (enabled) colors.accent else colors.textTertiary,
            modifier = Modifier.height(18.dp),
        )
        Text(
            text = text,
            color = if (enabled) colors.accent else colors.textTertiary,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 6.dp),
        )
    }
}

@Composable
fun AlbumsPortraitScreen(
    tracks: List<Track>,
    state: PlayerUiState,
    onPlayAlbum: (List<Track>) -> Unit,
    showPageHeader: Boolean = true,
) {
    val colors = MengYinTheme.colors
    val albums = remember(tracks) { tracks.groupBy { it.album to it.albumId }.values.toList() }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // 横屏、平板宽度下增加列数，避免 3 列专辑网格在大屏上被拉得过大。
        val columns = when {
            maxWidth >= 960.dp -> 5
            maxWidth >= 620.dp -> 4
            else -> 3
        }
        Column(Modifier.fillMaxSize()) {
            if (showPageHeader) {
                Box(
                    modifier = Modifier.fillMaxWidth().height(66.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "专辑",
                        color = colors.textPrimary,
                        fontSize = 28.sp,
                        fontFamily = FontFamily.Serif,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(colors.divider))
            }
            if (albums.isEmpty()) {
                Box(
                    Modifier.fillMaxSize().padding(16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    LibraryEmptyPanel(
                        icon = R.drawable.ic_album,
                        title = if (tracks.isEmpty()) "还没有专辑" else "暂无专辑信息",
                        body = if (tracks.isEmpty()) {
                            "扫描内置存储、U 盘或选择音乐文件夹后，歌曲会按专辑归类显示在这里"
                        } else {
                            "当前歌曲没有可用的专辑标签，仍可在歌曲页按歌曲名播放"
                        },
                    )
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    items(albums, key = { group -> "${group.first().album}-${group.first().albumId}" }) { group ->
                        val first = group.first()
                        Column(
                            modifier = Modifier.clickable { onPlayAlbum(group) },
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            TrackCover(
                                track = first,
                                size = 112.dp,
                                modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                                shape = RoundedCornerShape(2.dp),
                            )
                            Text(
                                text = first.album,
                                color = if (state.current?.album == first.album) colors.accent else colors.textPrimary,
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(top = 6.dp).fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SearchPortraitScreen(
    tracks: List<Track>,
    state: PlayerUiState,
    onPlayTrack: (Track) -> Unit,
    viewModel: PlayerViewModel,
    showPageHeader: Boolean = true,
    onPlayOnlinePlayed: () -> Unit = {},
) {
    val colors = MengYinTheme.colors
    val context = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }
    var onlineMode by rememberSaveable { mutableStateOf(false) }
    var playlistGrid by rememberSaveable { mutableStateOf(false) }
    var downloadTarget by remember { mutableStateOf<SourceTrack?>(null) }
    var pendingDelete by remember { mutableStateOf<Track?>(null) }
    val onlineState by viewModel.onlineSearch.collectAsStateWithLifecycle()
    val playlistDetail by viewModel.onlinePlaylistDetail.collectAsStateWithLifecycle()
    val musicSources by viewModel.musicSources.collectAsStateWithLifecycle(initialValue = emptyList<MusicSource>())
    val downloadState by viewModel.downloadState.collectAsStateWithLifecycle()
    val downloadFolder by viewModel.downloadFolder.collectAsStateWithLifecycle()
    val hasUsableSource = musicSources.any { it.available }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
            viewModel.saveDownloadFolder(uri)
        }
    }
    fun pickDownloadFolder() {
        runCatching { folderPicker.launch(downloadFolder?.uri?.let(Uri::parse)) }
            .onFailure { Toast.makeText(context, "无法打开系统文件夹选择器", Toast.LENGTH_SHORT).show() }
    }
    if (playlistDetail.active) {
        OnlinePlaylistDetailContent(
            state = playlistDetail,
            playerState = state,
            compact = !showPageHeader,
            onBack = { viewModel.closeOnlinePlaylist() },
            onRetry = { viewModel.retryOnlinePlaylist() },
            onPlayTrack = { group, index ->
                viewModel.playSourceGroup(group, index)
                onPlayOnlinePlayed()
            },
        )
        return
    }
    val platformOptions = remember(musicSources, onlineState.type) {
        val order = if (onlineState.type == OnlineSearchType.PLAYLIST) {
            PlatformCatalog.PLAYLIST_ORDER
        } else {
            PlatformCatalog.ORDER
        }
        val supported = order.filter { key ->
            musicSources.any { source ->
                source.enabled && source.platforms.any { it.key == key && "musicUrl" in it.actions }
            }
        }
        supported.ifEmpty { order }
    }
    val rawPlatform = onlineState.platform.takeIf { it.isNotBlank() } ?: platformOptions.first()
    val selectedPlatform = if (onlineState.type == OnlineSearchType.PLAYLIST && !PlatformCatalog.supportsPlaylist(rawPlatform)) {
        platformOptions.firstOrNull { PlatformCatalog.supportsPlaylist(it) } ?: PlatformCatalog.WY
    } else if (rawPlatform in platformOptions) {
        rawPlatform
    } else {
        platformOptions.first()
    }
    val filtered = remember(query, tracks) {
        if (query.isBlank()) tracks else tracks.filter {
            it.title.contains(query, ignoreCase = true) ||
                it.artist.contains(query, ignoreCase = true) ||
                it.album.contains(query, ignoreCase = true)
        }
    }
    Column(Modifier.fillMaxSize()) {
        if (showPageHeader) {
            Box(
                modifier = Modifier.fillMaxWidth().height(66.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "搜索",
                    color = colors.textPrimary,
                    fontSize = 28.sp,
                    fontFamily = FontFamily.Serif,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp)
                .height(if (showPageHeader) 46.dp else 40.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(colors.surface)
                .padding(start = 12.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_search),
                contentDescription = null,
                tint = colors.textTertiary,
                modifier = Modifier.height(20.dp),
            )
            Box(Modifier.weight(1f).padding(start = 10.dp)) {
                if (query.isEmpty()) {
                    Text(
                        text = when {
                            onlineMode && onlineState.type == OnlineSearchType.PLAYLIST -> "搜索在线歌单、主题、创建者"
                            onlineMode -> "搜索在线歌曲、歌手、专辑"
                            else -> "搜索歌曲、歌手、专辑"
                        },
                        color = colors.textTertiary,
                        fontSize = 14.sp,
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    textStyle = TextStyle(color = colors.textPrimary, fontSize = 14.sp),
                    cursorBrush = SolidColor(colors.accent),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (onlineMode) {
                Box(
                    modifier = Modifier
                        .height(30.dp)
                        .clip(AppButtonShape)
                        .background(if (query.isNotBlank() && !onlineState.loading) colors.accent else colors.surfaceVariant)
                        .clickable(enabled = query.isNotBlank() && !onlineState.loading) {
                            viewModel.searchOnline(query, onlineState.type, selectedPlatform)
                        }
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (onlineState.loading) "搜索中" else "搜索",
                        color = if (query.isNotBlank() && !onlineState.loading) colors.onAccent else colors.textTertiary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }
        // 本地 / 在线分段切换；横屏（无页头）时把音源下拉、歌曲/歌单与宫格图标并入同一水平行。
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = if (showPageHeader) 6.dp else 4.dp, bottom = if (showPageHeader) 6.dp else 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SearchModeChip(
                label = "本地歌曲",
                selected = !onlineMode,
                onClick = { onlineMode = false },
            )
            SearchModeChip(
                label = "在线搜索",
                selected = onlineMode,
                onClick = {
                    onlineMode = true
                    viewModel.warmUpMusicSources()
                },
            )
            if (!showPageHeader && onlineMode) {
                OnlineSearchToolbarControls(
                    platform = selectedPlatform,
                    options = platformOptions,
                    type = onlineState.type,
                    playlistGrid = playlistGrid,
                    selectorHalfWidth = true,
                    onSelectPlatform = { viewModel.setOnlinePlatform(it) },
                    onSelectType = { viewModel.setOnlineSearchType(it) },
                    onToggleGrid = { playlistGrid = !playlistGrid },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        if (showPageHeader && onlineMode) {
            OnlineSearchToolbarControls(
                platform = selectedPlatform,
                options = platformOptions,
                type = onlineState.type,
                playlistGrid = playlistGrid,
                onSelectPlatform = { viewModel.setOnlinePlatform(it) },
                onSelectType = { viewModel.setOnlineSearchType(it) },
                onToggleGrid = { playlistGrid = !playlistGrid },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, bottom = 6.dp),
            )
        }
        if (!onlineMode) {
            if (filtered.isEmpty()) {
                Box(
                    Modifier.fillMaxSize().padding(16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    LibraryEmptyPanel(
                        icon = R.drawable.ic_search,
                        title = if (query.isBlank()) "输入关键词搜索本地歌曲" else "没有匹配的本地歌曲",
                        body = if (query.isBlank()) {
                            "可以搜索歌曲名、歌手或专辑；当前曲库共 ${tracks.size} 首"
                        } else {
                            "换个歌曲名、歌手或专辑关键词再试试，或清空后浏览全部歌曲"
                        },
                    )
                }
            } else {
                LazyColumn(Modifier.fillMaxSize().padding(top = 4.dp)) {
                    itemsIndexed(filtered, key = { _, item -> item.id }) { index, track ->
                        TrackRow(
                            track = track,
                            index = index,
                            isCurrent = state.current?.id == track.id,
                            isPlaying = state.isPlaying,
                            onClick = { onPlayTrack(track) },
                            trailing = {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    TrackAddButton { viewModel.addToQueue(track) }
                                    TrackDeleteButton(onClick = { pendingDelete = track })
                                }
                            },
                        )
                    }
                }
            }
        } else {
            OnlineSearchContent(
                query = query,
                state = onlineState,
                searchType = onlineState.type,
                playerState = state,
                compact = !showPageHeader,
                hasUsableSource = hasUsableSource,
                hasAnySource = musicSources.isNotEmpty(),
                playlistGrid = playlistGrid,
                onRetry = { viewModel.searchOnline(query, onlineState.type, selectedPlatform) },
                onLoadMore = { viewModel.loadMoreOnline() },
                onPlayTrack = { group, index ->
                    // 单曲搜索结果点播只播放当前这一首，播完即停；歌单详情仍走 playSourceGroup 连播。
                    group.tracks.getOrNull(index)?.let { viewModel.playSourceTrack(it) }
                    onPlayOnlinePlayed()
                },
                onOpenPlaylist = { viewModel.openOnlinePlaylist(it) },
                onDownloadTrack = { downloadTarget = it },
            )
        }
    }

    pendingDelete?.let { target ->
        RemoveTrackConfirmDialog(
            track = target,
            onConfirm = {
                pendingDelete = null
                viewModel.removeTrackFromLibrary(target)
            },
            onDismiss = { pendingDelete = null },
        )
    }

    downloadTarget?.let { target ->
        val declaredQualities = remember(musicSources, target.sourceId, target.platform) {
            musicSources.firstOrNull { it.id == target.sourceId }
                ?.platforms?.firstOrNull { it.key == target.platform }?.qualities.orEmpty()
        }
        OnlineDownloadDialog(
            track = target,
            declaredQualities = declaredQualities,
            downloadState = downloadState,
            folder = downloadFolder,
            onPickFolder = { pickDownloadFolder() },
            onStart = { quality -> viewModel.startOnlineDownload(target, quality) },
            onCancel = {
                viewModel.clearOnlineDownload()
                downloadTarget = null
            },
            onDismiss = {
                viewModel.clearOnlineDownload()
                downloadTarget = null
            },
        )
    }
}

@Composable
private fun OnlineSearchToolbarControls(
    platform: String,
    options: List<String>,
    type: OnlineSearchType,
    playlistGrid: Boolean,
    selectorHalfWidth: Boolean = false,
    onSelectPlatform: (String) -> Unit,
    onSelectType: (OnlineSearchType) -> Unit,
    onToggleGrid: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MengYinTheme.colors
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.weight(1f)) {
            PlatformSelectorChip(
                platform = platform,
                options = options,
                onSelect = onSelectPlatform,
                modifier = Modifier.fillMaxWidth(if (selectorHalfWidth) 0.5f else 1f),
            )
        }
        Row(
            modifier = Modifier
                .clip(AppButtonShape)
                .background(colors.surface)
                .padding(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OnlineTypeChip(
                label = "歌曲",
                selected = type == OnlineSearchType.SONG,
                onClick = { onSelectType(OnlineSearchType.SONG) },
            )
            OnlineTypeChip(
                label = "歌单",
                selected = type == OnlineSearchType.PLAYLIST,
                onClick = { onSelectType(OnlineSearchType.PLAYLIST) },
            )
        }
        if (type == OnlineSearchType.PLAYLIST) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(AppButtonShape)
                    .background(colors.surface)
                    .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onToggleGrid),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(if (playlistGrid) R.drawable.ic_view_list else R.drawable.ic_view_grid),
                    contentDescription = if (playlistGrid) "切换为列表" else "切换为宫格",
                    tint = colors.textSecondary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
private fun PlatformSelectorChip(
    platform: String,
    options: List<String>,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MengYinTheme.colors
    var expanded by remember { mutableStateOf(false) }
    Box(modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(30.dp)
                .clip(AppButtonShape)
                .background(colors.surface)
                .clickable(enabled = options.size > 1) { expanded = true }
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(text = "音源", color = colors.textTertiary, fontSize = 11.sp)
            Spacer(Modifier.width(6.dp))
            Text(
                text = PlatformCatalog.label(platform),
                color = colors.accent,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Icon(
                painter = painterResource(R.drawable.ic_arrow_drop_down),
                contentDescription = "切换搜索音源",
                tint = colors.textSecondary,
                modifier = Modifier.size(18.dp),
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = colors.surfaceElevated,
        ) {
            options.forEach { key ->
                DropdownMenuItem(
                    text = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = PlatformCatalog.label(key),
                                color = if (key == platform) colors.accent else colors.textPrimary,
                                fontSize = 14.sp,
                                fontWeight = if (key == platform) FontWeight.SemiBold else FontWeight.Normal,
                            )
                            if (key == platform) {
                                Spacer(Modifier.width(8.dp))
                                Icon(
                                    painter = painterResource(R.drawable.ic_check_circle),
                                    contentDescription = null,
                                    tint = colors.accent,
                                    modifier = Modifier.size(15.dp),
                                )
                            }
                        }
                    },
                    onClick = {
                        expanded = false
                        onSelect(key)
                    },
                )
            }
        }
    }
}

@Composable
private fun SearchModeChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = MengYinTheme.colors
    Box(
        modifier = Modifier
            .clip(AppButtonShape)
            .background(if (selected) colors.accent else colors.surface)
            .clickable(role = androidx.compose.ui.semantics.Role.Tab, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        Text(
            text = label,
            color = if (selected) colors.onAccent else colors.textSecondary,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}

@Composable
private fun OnlineTypeChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = MengYinTheme.colors
    Box(
        modifier = Modifier
            .clip(AppButtonShape)
            .background(if (selected) colors.accentSoft else colors.surface)
            .clickable(role = androidx.compose.ui.semantics.Role.Tab, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 3.dp),
    ) {
        Text(
            text = label,
            color = if (selected) colors.accent else colors.textSecondary,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}

@Composable
private fun OnlineSearchContent(
    query: String,
    state: OnlineSearchUiState,
    searchType: OnlineSearchType,
    playerState: PlayerUiState,
    compact: Boolean = false,
    hasUsableSource: Boolean,
    hasAnySource: Boolean,
    playlistGrid: Boolean,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit,
    onPlayTrack: (SourceSearchGroup, Int) -> Unit,
    onOpenPlaylist: (SourcePlaylist) -> Unit,
    onDownloadTrack: (SourceTrack) -> Unit,
) {
    val colors = MengYinTheme.colors
    val isPlaylist = searchType == OnlineSearchType.PLAYLIST
    val hasResults = if (isPlaylist) {
        state.playlistGroups.any { it.playlists.isNotEmpty() }
    } else {
        state.groups.any { it.tracks.isNotEmpty() }
    }
    val platformLabel = PlatformCatalog.label(state.platform)
    val shownCount = if (isPlaylist) {
        state.playlistGroups.sumOf { it.playlists.size }
    } else {
        state.groups.sumOf { it.tracks.size }
    }
    val unit = if (isPlaylist) "个歌单" else "首"
    if (!hasAnySource) {
        Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
            LibraryEmptyPanel(
                icon = R.drawable.ic_search,
                title = "尚未导入自定义音乐源",
                body = "请先到「设置 → 自定义音乐源」导入并启用洛雪兼容 JS 脚本，再回到这里搜索在线音乐。",
            )
        }
        return
    }
    if (!hasUsableSource && !hasResults && state.error == null) {
        Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
            LibraryEmptyPanel(
                icon = R.drawable.ic_search,
                title = "没有可用的自定义源",
                body = "已导入的源未启用或初始化失败，请到「设置 → 自定义音乐源」查看状态并重试。",
            )
        }
        return
    }
    if (state.loading) {
        Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(color = colors.accent, strokeWidth = 2.dp, modifier = Modifier.size(26.dp))
                Text(
                    text = if (isPlaylist) {
                        "正在从${platformLabel}搜索歌单「${state.query.ifBlank { query.trim() }}」…"
                    } else {
                        "正在从${platformLabel}搜索「${state.query.ifBlank { query.trim() }}」…"
                    },
                    color = colors.textSecondary,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(top = 10.dp),
                )
            }
        }
        return
    }
    if (!state.searched && !hasResults && state.error == null) {
        Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
            LibraryEmptyPanel(
                icon = R.drawable.ic_search,
                title = if (isPlaylist) "搜索在线歌单" else "搜索在线音乐",
                body = if (isPlaylist) {
                    "输入歌单名称、主题或创建者后点击右侧「搜索」，打开歌单即可查看歌曲并播放。可在上方切换网易云 / 酷狗音源。"
                } else {
                    "输入歌曲名、歌手或专辑关键词后点击右侧「搜索」。可在上方切换网易云 / QQ / 酷我 / 酷狗 / 咪咕，已启用的源会提供解析。"
                },
            )
        }
        return
    }
    if (!hasResults) {
        Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
            LibraryEmptyPanel(
                icon = R.drawable.ic_search,
                title = when {
                    state.error != null -> if (isPlaylist) "歌单搜索失败" else "在线搜索失败"
                    isPlaylist -> "没有找到在线歌单"
                    else -> "没有找到在线歌曲"
                },
                body = state.error ?: if (isPlaylist) {
                    "换个关键词再试试，或切换网易云 / 酷狗音源后重新搜索。"
                } else {
                    "换个关键词再试试，或切换其他平台音源后重新搜索。"
                },
            )
            if (state.error != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 30.dp)
                        .clip(AppButtonShape)
                        .background(colors.accent)
                        .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onRetry)
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                ) {
                    Text("重新搜索", color = colors.onAccent, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
        return
    }
    if (isPlaylist && playlistGrid) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val columnCount = if (maxWidth >= 520.dp) 5 else 4
            LazyVerticalGrid(
                columns = GridCells.Fixed(columnCount),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
            if (state.error != null) {
                item(key = "online-error-banner", span = { GridItemSpan(maxLineSpan) }) {
                    Text(
                        text = "提示：${state.error}",
                        color = colors.textSecondary,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(vertical = 4.dp),
                    )
                }
            }
            item(key = "online-summary", span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    text = buildString {
                        append(platformLabel).append(" · 已加载 ").append(shownCount).append(" ").append(unit)
                        if (state.total > 0) append(" / 共 ").append(state.total).append(" ").append(unit)
                    },
                    color = colors.textTertiary,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(vertical = 2.dp),
                )
            }
            state.playlistGroups.forEach { group ->
                item(key = "playlist-header-${group.sourceId}", span = { GridItemSpan(maxLineSpan) }) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = group.sourceName,
                            color = colors.accent,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        Text(text = "${group.playlists.size} 个歌单", color = colors.textSecondary, fontSize = 11.sp)
                    }
                }
                gridItemsIndexed(
                    items = group.playlists,
                    key = { idx, item -> "playlist-grid-${group.sourceId}-${item.platform}-${item.playlistId}-$idx" },
                ) { _, playlist ->
                    PlaylistGridCard(playlist = playlist, onClick = { onOpenPlaylist(playlist) })
                }
            }
            item(key = "online-load-more", span = { GridItemSpan(maxLineSpan) }) {
                OnlineLoadMoreFooter(
                    hasMore = state.hasMore,
                    loadingMore = state.loadingMore,
                    page = state.page,
                    total = state.total,
                    unit = unit,
                    onLoadMore = onLoadMore,
                )
            }
            }
        }
        return
    }
    LazyColumn(Modifier.fillMaxSize().padding(top = 2.dp)) {
        if (state.error != null) {
            item(key = "online-error-banner") {
                Text(
                    text = "提示：${state.error}",
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                )
            }
        }
        item(key = "online-summary") {
            Text(
                text = buildString {
                    append(platformLabel).append(" · 已加载 ").append(shownCount).append(" ").append(unit)
                    if (state.total > 0) append(" / 共 ").append(state.total).append(" ").append(unit)
                },
                color = colors.textTertiary,
                fontSize = 11.sp,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = if (compact) 2.dp else 4.dp),
            )
        }
        if (isPlaylist) {
            state.playlistGroups.forEach { group ->
                if (!compact || state.playlistGroups.size > 1) item(key = "playlist-header-${group.sourceId}") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, top = if (compact) 4.dp else 10.dp, bottom = if (compact) 0.dp else 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = group.sourceName,
                            color = colors.accent,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        Text(text = "${group.playlists.size} 个歌单", color = colors.textSecondary, fontSize = 11.sp)
                    }
                }
                itemsIndexed(
                    items = group.playlists,
                    key = { idx, item -> "playlist-${group.sourceId}-${item.playlistId}-$idx" },
                ) { _, playlist ->
                    PlaylistRow(playlist = playlist, onClick = { onOpenPlaylist(playlist) })
                }
            }
        } else {
            state.groups.forEach { group ->
                if (!compact || state.groups.size > 1) item(key = "header-${group.sourceId}") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, top = if (compact) 4.dp else 10.dp, bottom = if (compact) 0.dp else 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = group.sourceName,
                            color = colors.accent,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        Text(text = "${group.tracks.size} 首", color = colors.textSecondary, fontSize = 11.sp)
                    }
                }
                itemsIndexed(
                    items = group.tracks,
                    key = { idx, item -> "${group.sourceId}-${item.platform}-${item.songId}-$idx" },
                ) { index, sourceTrack ->
                    val track = remember(sourceTrack) { sourceTrack.toTrack() }
                    TrackRow(
                        track = track,
                        index = index,
                        isCurrent = playerState.current?.id == track.id,
                        isPlaying = playerState.isPlaying,
                        allowOnlineCover = true,
                        onClick = { onPlayTrack(group, index) },
                        trailing = {
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(AppButtonShape)
                                    .clickable(role = androidx.compose.ui.semantics.Role.Button) {
                                        onDownloadTrack(sourceTrack)
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_download),
                                    contentDescription = "下载 ${sourceTrack.title}",
                                    tint = colors.textSecondary,
                                    modifier = Modifier.size(19.dp),
                                )
                            }
                        },
                    )
                }
            }
        }
        item(key = "online-load-more") {
            OnlineLoadMoreFooter(
                hasMore = state.hasMore,
                loadingMore = state.loadingMore,
                page = state.page,
                total = state.total,
                unit = unit,
                onLoadMore = onLoadMore,
            )
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
}

@Composable
private fun OnlineLoadMoreFooter(
    hasMore: Boolean,
    loadingMore: Boolean,
    page: Int,
    total: Int,
    unit: String,
    onLoadMore: () -> Unit,
) {
    val colors = MengYinTheme.colors
    Box(
        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        when {
            loadingMore -> Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(color = colors.accent, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text("正在加载第 ${page + 1} 页…", color = colors.textSecondary, fontSize = 12.sp)
            }
            hasMore -> Box(
                modifier = Modifier
                    .clip(AppButtonShape)
                    .background(colors.surface)
                    .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onLoadMore)
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            ) {
                Text("加载更多（第 ${page + 1} 页）", color = colors.accent, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            }
            total > 0 -> Text("已全部加载 · 共 $total $unit", color = colors.textTertiary, fontSize = 11.sp)
        }
    }
}

@Composable
private fun PlaylistGridCard(
    playlist: SourcePlaylist,
    onClick: () -> Unit,
) {
    val colors = MengYinTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(AppButtonShape)
            .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(AppButtonShape)
                .background(colors.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_queue),
                contentDescription = null,
                tint = colors.textTertiary,
                modifier = Modifier.size(26.dp),
            )
            if (!playlist.coverUrl.isNullOrBlank()) {
                AsyncImage(
                    model = playlist.coverUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            if (playlist.playCount > 0L) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(4.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color.Black.copy(alpha = 0.55f))
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                ) {
                    Text(
                        text = formatPlayCount(playlist.playCount),
                        color = Color.White,
                        fontSize = 9.sp,
                        maxLines = 1,
                    )
                }
            }
        }
        Spacer(Modifier.height(5.dp))
        Text(
            text = playlist.name,
            color = colors.textPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            lineHeight = 15.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = "${playlist.creator.ifBlank { "未知创建者" }} · ${playlist.trackCount} 首",
            color = colors.textSecondary,
            fontSize = 10.sp,
            lineHeight = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun OnlineDownloadDialog(
    track: SourceTrack,
    declaredQualities: List<String>,
    downloadState: OnlineDownloadUiState,
    folder: DownloadFolder?,
    onPickFolder: () -> Unit,
    onStart: (String) -> Unit,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = MengYinTheme.colors
    val options = remember(track.sourceId, track.platform, track.songId, track.durationMs, track.infoJson, declaredQualities) {
        OnlineDownloadOptions.build(declaredQualities, track.durationMs, track.infoJson)
    }
    val trackKey = "${track.sourceId}|${track.platform}|${track.songId}"
    var selectedQuality by rememberSaveable(trackKey) {
        mutableStateOf(options.firstOrNull { it.quality == "320k" }?.quality ?: options.firstOrNull()?.quality ?: "128k")
    }
    val selected = options.firstOrNull { it.quality == selectedQuality } ?: options.firstOrNull()
    var showMoreQualities by rememberSaveable(trackKey) { mutableStateOf(false) }
    val (primaryOptions, extraOptions) = remember(options) { OnlineDownloadOptions.splitForDialog(options) }
    val displayedOptions = if (showMoreQualities) primaryOptions + extraOptions else primaryOptions
    val downloading = downloadState.downloading && downloadState.trackKey == trackKey
    val savedName = downloadState.savedName?.takeIf { downloadState.trackKey == trackKey }
    val error = downloadState.error?.takeIf { downloadState.trackKey == trackKey }

    Dialog(
        onDismissRequest = { if (!downloading) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        BoxWithConstraints(
            modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            val horizontalLayout = maxWidth > maxHeight
            val optionColumns = if (horizontalLayout) 3 else 2
            Column(
                modifier = Modifier
                    .widthIn(max = if (horizontalLayout) 560.dp else 460.dp)
                    .fillMaxWidth()
                    .heightIn(max = maxHeight)
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.surface)
                    .verticalScroll(rememberScrollState())
                    .padding(if (horizontalLayout) 8.dp else 16.dp),
                verticalArrangement = Arrangement.spacedBy(if (horizontalLayout) 3.dp else 8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = if (horizontalLayout) {
                                "下载到本地 · ${track.title.ifBlank { "未知歌曲" }}"
                            } else {
                                "下载到本地"
                            },
                            color = colors.textPrimary,
                            fontSize = if (horizontalLayout) 15.sp else 18.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(if (horizontalLayout) 1.dp else 2.dp))
                        Text(
                            text = if (horizontalLayout) {
                                buildString {
                                    append("在线音乐 · ").append(PlatformCatalog.label(track.platform))
                                    append(" · ").append(track.artist.ifBlank { "未知歌手" })
                                    if (track.album.isNotBlank() && track.album != "未知专辑" && track.album != "空") {
                                        append(" · ").append(track.album)
                                    }
                                }
                            } else {
                                "在线音乐 · ${PlatformCatalog.label(track.platform)}"
                            },
                            color = colors.textSecondary,
                            fontSize = if (horizontalLayout) 11.sp else 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(AppButtonShape)
                            .clickable(enabled = !downloading, onClick = onDismiss)
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    ) {
                        Text("关闭", color = if (downloading) colors.textTertiary else colors.textSecondary, fontSize = 12.sp)
                    }
                }
                if (!horizontalLayout) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.background)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Text(
                        text = track.title.ifBlank { "未知歌曲" },
                        color = colors.textPrimary,
                        fontSize = if (horizontalLayout) 14.sp else 15.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(if (horizontalLayout) 1.dp else 2.dp))
                    Text(
                        text = "${track.artist.ifBlank { "未知歌手" }}${if (track.album.isNotBlank() && track.album != "未知专辑" && track.album != "空") " · ${track.album}" else ""}",
                        color = colors.textSecondary,
                        fontSize = if (horizontalLayout) 11.sp else 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "选择码率与文件大小",
                        color = colors.textPrimary,
                        fontSize = if (horizontalLayout) 12.sp else 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    if (extraOptions.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .clip(AppButtonShape)
                                .clickable(enabled = !downloading) {
                                    val next = !showMoreQualities
                                    showMoreQualities = next
                                    if (!next && extraOptions.any { it.quality == selectedQuality }) {
                                        selectedQuality = primaryOptions.firstOrNull { it.quality == "flac" }?.quality
                                            ?: primaryOptions.firstOrNull { it.quality == "320k" }?.quality
                                            ?: primaryOptions.firstOrNull()?.quality
                                            ?: selectedQuality
                                    }
                                }
                                .padding(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = if (showMoreQualities) "收起 ▴" else "更多 ▾",
                                color = if (downloading) colors.textTertiary else colors.accent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(if (horizontalLayout) 4.dp else 6.dp)) {
                    displayedOptions.chunked(optionColumns).forEach { rowOptions ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(if (horizontalLayout) 5.dp else 6.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            rowOptions.forEach { option ->
                                val isSelected = option.quality == selected?.quality
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(AppButtonShape)
                                        .background(if (isSelected) colors.accentSoft else colors.background)
                                        .clickable(enabled = !downloading) { selectedQuality = option.quality }
                                        .padding(horizontal = 10.dp, vertical = if (horizontalLayout) 3.dp else 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            text = option.label,
                                            color = if (isSelected) colors.accent else colors.textPrimary,
                                            fontSize = if (horizontalLayout) 12.sp else 13.sp,
                                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                            maxLines = 1,
                                        )
                                        Spacer(Modifier.height(1.dp))
                                        Text(
                                            text = option.summary,
                                            color = colors.textSecondary,
                                            fontSize = if (horizontalLayout) 10.sp else 11.sp,
                                            maxLines = 1,
                                        )
                                    }
                                    if (isSelected) {
                                        Spacer(Modifier.width(4.dp))
                                        Icon(
                                            painter = painterResource(R.drawable.ic_check_circle),
                                            contentDescription = "已选择",
                                            tint = colors.accent,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                            }
                            if (rowOptions.size == 1) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.background)
                        .padding(horizontal = 12.dp, vertical = if (horizontalLayout) 4.dp else 8.dp),
                    verticalArrangement = Arrangement.spacedBy(if (horizontalLayout) 2.dp else 5.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(text = "保存到", color = colors.textTertiary, fontSize = if (horizontalLayout) 10.sp else 11.sp)
                            Spacer(Modifier.height(if (horizontalLayout) 1.dp else 2.dp))
                            Text(
                                text = folder?.label ?: "尚未选择文件夹",
                                color = if (folder == null) colors.textSecondary else colors.textPrimary,
                                fontSize = if (horizontalLayout) 12.sp else 13.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Box(
                            modifier = Modifier
                                .clip(AppButtonShape)
                                .background(colors.surface)
                                .clickable(enabled = !downloading, onClick = onPickFolder)
                                .padding(horizontal = 12.dp, vertical = if (horizontalLayout) 4.dp else 5.dp),
                        ) {
                            Text(
                                text = if (folder == null) "选择路径" else "更改路径",
                                color = if (downloading) colors.textTertiary else colors.accent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                    if (downloading) {
                        val downloaded = downloadState.downloadedBytes
                        val total = downloadState.totalBytes
                        val fraction = if (total > 0L) (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(colors.surfaceVariant),
                        ) {
                            if (downloaded > 0L) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(fraction.coerceIn(0.02f, 1f))
                                        .height(5.dp)
                                        .background(colors.accent),
                                )
                            }
                        }
                        Text(
                            text = if (total > 0L) {
                                "下载中 ${formatBytes(downloaded)} / ${formatBytes(total)} · ${(fraction * 100).toInt()}%"
                            } else {
                                "下载中 · 已接收 ${formatBytes(downloaded)}"
                            },
                            color = colors.textSecondary,
                            fontSize = 11.sp,
                        )
                    }
                    if (savedName != null) {
                        val actualSize = downloadState.downloadedBytes
                        Text(
                            text = buildString {
                                append("已保存：").append(savedName)
                                if (actualSize > 0L) append(" · ").append(formatBytes(actualSize))
                            },
                            color = colors.accent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    if (error != null) {
                        Text(
                            text = error,
                            color = Color(0xFFD6455D),
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                        )
                    }
                }
                Text(
                    text = "若所选平台未提供搜索接口预期的音质，实际码率以源解析结果为准；文件名自动为「歌手 - 歌名」。",
                    color = colors.textTertiary,
                    fontSize = if (horizontalLayout) 10.sp else 11.sp,
                    lineHeight = if (horizontalLayout) 14.sp else 16.sp,
                    maxLines = if (horizontalLayout) 1 else Int.MAX_VALUE,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (downloading) {
                        Box(
                            modifier = Modifier
                                .clip(AppButtonShape)
                                .background(colors.background)
                                .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onCancel)
                                .padding(horizontal = 14.dp, vertical = if (horizontalLayout) 3.dp else 6.dp),
                        ) {
                            Text("取消下载", color = colors.textSecondary, fontSize = if (horizontalLayout) 12.sp else 13.sp)
                        }
                        Spacer(Modifier.weight(1f))
                    } else {
                        Box(
                            modifier = Modifier
                                .clip(AppButtonShape)
                                .background(colors.background)
                                .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onDismiss)
                                .padding(horizontal = 14.dp, vertical = if (horizontalLayout) 3.dp else 6.dp),
                        ) {
                            Text("关闭", color = colors.textSecondary, fontSize = if (horizontalLayout) 12.sp else 13.sp)
                        }
                        Spacer(Modifier.weight(1f))
                        Box(
                            modifier = Modifier
                                .clip(AppButtonShape)
                                .background(colors.accent)
                                .clickable(role = androidx.compose.ui.semantics.Role.Button) {
                                    if (savedName != null) {
                                        onDismiss()
                                    } else if (folder == null) {
                                        onPickFolder()
                                    } else {
                                        selected?.let { onStart(it.quality) }
                                    }
                                }
                                .padding(horizontal = 16.dp, vertical = if (horizontalLayout) 3.dp else 6.dp),
                        ) {
                            Text(
                                text = if (savedName != null) "完成" else "开始下载",
                                color = colors.onAccent,
                                fontSize = if (horizontalLayout) 12.sp else 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaylistRow(
    playlist: SourcePlaylist,
    onClick: () -> Unit,
) {
    val colors = MengYinTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlaylistCover(url = playlist.coverUrl, size = 56.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = playlist.name,
                color = colors.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = "${playlist.creator.ifBlank { "未知创建者" }} · ${playlist.trackCount} 首",
                color = colors.textSecondary,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (playlist.description.isNotBlank()) {
                Text(
                    text = playlist.description,
                    color = colors.textTertiary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (playlist.playCount > 0L) {
            Spacer(Modifier.width(8.dp))
            Text(
                text = formatPlayCount(playlist.playCount),
                color = colors.textTertiary,
                fontSize = 11.sp,
            )
        }
    }
}

@Composable
private fun PlaylistCover(url: String?, size: Dp) {
    val colors = MengYinTheme.colors
    Box(
        modifier = Modifier
            .size(size)
            .clip(AppButtonShape)
            .background(colors.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_queue),
            contentDescription = null,
            tint = colors.textTertiary,
            modifier = Modifier.size(size * 0.34f),
        )
        if (!url.isNullOrBlank()) {
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

private fun formatPlayCount(value: Long): String = when {
    value >= 100_000_000L -> String.format(Locale.CHINA, "%.1f亿", value / 100_000_000.0)
    value >= 10_000L -> String.format(Locale.CHINA, "%.1f万", value / 10_000.0)
    else -> value.toString()
}

@Composable
private fun OnlinePlaylistDetailContent(
    state: OnlinePlaylistDetailUiState,
    playerState: PlayerUiState,
    compact: Boolean = false,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onPlayTrack: (SourceSearchGroup, Int) -> Unit,
) {
    val colors = MengYinTheme.colors
    val playlist = state.playlist
    val group = state.group
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (compact) 38.dp else 44.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(AppButtonShape)
                    .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onBack),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_arrow_back),
                    contentDescription = "返回",
                    tint = colors.textPrimary,
                    modifier = Modifier.size(20.dp),
                )
            }
            Text(
                text = "歌单详情",
                color = colors.textPrimary,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        when {
            state.loading -> {
                Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = colors.accent, strokeWidth = 2.dp, modifier = Modifier.size(26.dp))
                        Text(
                            text = "正在加载歌单「${playlist?.name.orEmpty()}」…",
                            color = colors.textSecondary,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(top = 10.dp),
                        )
                    }
                }
            }
            group != null && group.tracks.isNotEmpty() -> {
                LazyColumn(Modifier.fillMaxSize()) {
                    item(key = "playlist-detail-header") {
                        PlaylistDetailHeader(
                            playlist = playlist,
                            group = group,
                            compact = compact,
                            onPlayAll = { onPlayTrack(group, 0) },
                        )
                    }
                    itemsIndexed(
                        items = group.tracks,
                        key = { idx, item -> "${group.sourceId}-${item.platform}-${item.songId}-$idx" },
                    ) { index, sourceTrack ->
                        val track = remember(sourceTrack) { sourceTrack.toTrack() }
                        TrackRow(
                            track = track,
                            index = index,
                            isCurrent = playerState.current?.id == track.id,
                            isPlaying = playerState.isPlaying,
                            allowOnlineCover = true,
                            onClick = { onPlayTrack(group, index) },
                        )
                    }
                    item { Spacer(Modifier.height(18.dp)) }
                }
            }
            else -> {
                val error = state.error ?: if (group != null) "这个歌单里暂时没有可播放歌曲" else "歌单加载失败"
                Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                    LibraryEmptyPanel(
                        icon = R.drawable.ic_queue,
                        title = if (group != null) "歌单里没有歌曲" else "歌单加载失败",
                        body = error,
                    )
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 30.dp)
                            .clip(AppButtonShape)
                            .background(colors.accent)
                            .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onRetry)
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                    ) {
                        Text("重新加载", color = colors.onAccent, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaylistDetailHeader(
    playlist: SourcePlaylist?,
    group: SourceSearchGroup,
    compact: Boolean = false,
    onPlayAll: () -> Unit,
) {
    val colors = MengYinTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(bottom = if (compact) 4.dp else 6.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            PlaylistCover(url = playlist?.coverUrl, size = if (compact) 56.dp else 84.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = playlist?.name.orEmpty().ifBlank { "歌单" },
                    color = colors.textPrimary,
                    fontSize = if (compact) 15.sp else 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = if (compact) 1 else 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(if (compact) 2.dp else 4.dp))
                Text(
                    text = "${playlist?.creator.orEmpty().ifBlank { "未知创建者" }} · ${group.tracks.size} 首",
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val desc = playlist?.description.orEmpty()
                if (desc.isNotBlank()) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = desc,
                        color = colors.textTertiary,
                        fontSize = 11.sp,
                        maxLines = if (compact) 1 else 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Spacer(Modifier.height(if (compact) 6.dp else 10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .clip(AppButtonShape)
                    .background(colors.accent)
                    .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onPlayAll)
                    .padding(horizontal = 14.dp, vertical = 5.dp),
            ) {
                Text(
                    text = "播放全部",
                    color = colors.onAccent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Spacer(Modifier.width(10.dp))
            Text(
                text = "来源 ${group.sourceName}",
                color = colors.textSecondary,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
fun FolderNoticeBanner(
    message: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MengYinTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(colors.accentSoft)
            .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_folder),
            contentDescription = null,
            tint = colors.accent,
            modifier = Modifier.height(17.dp),
        )
        Text(
            text = message,
            color = colors.textPrimary,
            fontSize = 12.sp,
            lineHeight = 17.sp,
            modifier = Modifier.weight(1f).padding(horizontal = 8.dp, vertical = 4.dp),
        )
        Box(
            modifier = Modifier
                .height(28.dp)
                .clip(AppButtonShape)
                .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onDismiss)
                .padding(horizontal = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "关闭",
                color = colors.accent,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}
