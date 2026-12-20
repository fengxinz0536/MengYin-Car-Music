package com.chiyin.carmusic.ui.portrait

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chiyin.carmusic.BuildConfig
import com.chiyin.carmusic.R
import com.chiyin.carmusic.data.Track
import com.chiyin.carmusic.playback.FolderCollection
import com.chiyin.carmusic.playback.LibraryFilters
import com.chiyin.carmusic.playback.FolderSummary
import com.chiyin.carmusic.playback.PlayerUiState
import com.chiyin.carmusic.ui.components.TrackCover
import com.chiyin.carmusic.ui.components.TrackRow
import com.chiyin.carmusic.ui.theme.MengYinTheme
import com.chiyin.carmusic.ui.theme.Skin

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
            text = "梦音MUYSIC需要读取本机与 U 盘中的音频文件来建立歌曲资料库。点击授权，不会上传任何本地文件。",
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
    wideActions: Boolean = false,
    showPageHeader: Boolean = true,
) {
    val colors = MengYinTheme.colors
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
                        .height(if (showPageHeader) 44.dp else 36.dp)
                        .clip(RoundedCornerShape(22.dp))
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
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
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
            }
        }

        if (folderCollections.isNotEmpty()) {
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
                            .height(34.dp)
                            .clip(RoundedCornerShape(17.dp))
                            .background(if (selected) colors.accentSoft else colors.surface)
                            .clickable(role = androidx.compose.ui.semantics.Role.Button) { onFilterChange(chip.key) }
                            .semantics { this.selected = selected }
                            .padding(horizontal = 12.dp),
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
            else -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(top = 6.dp),
                    contentPadding = PaddingValues(bottom = 12.dp),
                ) {
                    itemsIndexed(visibleTracks, key = { _, item -> item.id }) { index, track ->
                        TrackRow(
                            track = track,
                            index = index,
                            isCurrent = state.current?.id == track.id,
                            isPlaying = state.isPlaying,
                            onClick = { onPlayTrack(track, visibleTracks) },
                        )
                    }
                }
            }
        }
    }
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
            .height(42.dp)
            .clip(RoundedCornerShape(8.dp))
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
    showPageHeader: Boolean = true,
) {
    val colors = MengYinTheme.colors
    var query by rememberSaveable { mutableStateOf("") }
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
                .padding(horizontal = 16.dp, vertical = if (showPageHeader) 4.dp else 8.dp)
                .height(46.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(colors.surface)
                .padding(horizontal = 12.dp),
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
                        text = "搜索歌曲、歌手、专辑",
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
        }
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
            LazyColumn(Modifier.fillMaxSize().padding(top = 8.dp)) {
                itemsIndexed(filtered, key = { _, item -> item.id }) { index, track ->
                    TrackRow(
                        track = track,
                        index = index,
                        isCurrent = state.current?.id == track.id,
                        isPlaying = state.isPlaying,
                        onClick = { onPlayTrack(track) },
                    )
                }
            }
        }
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
                .height(32.dp)
                .clip(RoundedCornerShape(6.dp))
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
