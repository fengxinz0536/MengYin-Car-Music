package com.chiyin.carmusic.ui.portrait

import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import com.chiyin.carmusic.R
import com.chiyin.carmusic.playback.PlayerViewModel
import com.chiyin.carmusic.playback.PlayerUiState
import com.chiyin.carmusic.playback.FolderCollection
import com.chiyin.carmusic.playback.FolderSummary
import com.chiyin.carmusic.playback.LibraryFilters
import com.chiyin.carmusic.ui.components.CircleIconButton
import com.chiyin.carmusic.ui.components.LyricsPanel
import com.chiyin.carmusic.ui.components.MiniPlayerBar
import com.chiyin.carmusic.ui.components.ModeIconButton
import com.chiyin.carmusic.ui.components.PlayPauseButton
import com.chiyin.carmusic.ui.components.PlaybackProgress
import com.chiyin.carmusic.ui.components.SmartisanHeader
import com.chiyin.carmusic.ui.components.VinylRecord
import com.chiyin.carmusic.ui.theme.MengYinTheme
import com.chiyin.carmusic.ui.theme.Skin
import com.chiyin.carmusic.ui.theme.mengYinBackground
import com.chiyin.carmusic.util.LrcParser
import com.chiyin.carmusic.util.LyricLine

enum class PortraitTab(val label: String, val icon: Int) {
    PLAYBACK("播放", R.drawable.ic_play),
    SONGS("歌曲", R.drawable.ic_music),
    ALBUMS("专辑", R.drawable.ic_album),
    SEARCH("搜索", R.drawable.ic_search),
    SETTINGS("设置", R.drawable.ic_settings),
}

@Composable
fun PortraitApp(
    viewModel: PlayerViewModel,
    state: PlayerUiState,
    tracks: List<com.chiyin.carmusic.data.Track>,
    lyrics: List<LyricLine>,
    lyricsLoading: Boolean = false,
    skin: Skin,
    isScanning: Boolean,
    hasPermission: Boolean,
    folderSummary: FolderSummary = FolderSummary(),
    folderCollections: List<FolderCollection> = emptyList(),
    libraryFilter: String = LibraryFilters.ALL,
    folderNotice: String? = null,
    onRequestPermission: () -> Unit,
    onPickFolder: (() -> Unit)? = null,
    onDismissFolderNotice: () -> Unit = {},
    onFilterChange: (String) -> Unit = {},
    onClearFolders: (() -> Unit)? = null,
    floatingLyricsEnabled: Boolean = false,
    overlayPermissionGranted: Boolean = true,
    onToggleFloatingLyrics: () -> Unit = {},
    playbackSpeed: Float = 1f,
    sleepTimerEndMs: Long = 0L,
    sleepTimerMinutes: Int = 0,
    onSelectPlaybackSpeed: (Float) -> Unit = {},
    onSetSleepTimer: (Int) -> Unit = {},
    playbackTrigger: Int = 0,
) {
    val colors = MengYinTheme.colors
    var tab by rememberSaveable { mutableIntStateOf(PortraitTab.PLAYBACK.ordinal) }
    var showLyricsStage by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(playbackTrigger) {
        if (playbackTrigger > 0) tab = PortraitTab.PLAYBACK.ordinal
    }

    Column(Modifier.fillMaxSize().mengYinBackground(colors)) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (PortraitTab.entries[tab]) {
                PortraitTab.PLAYBACK -> NowPlayingPortrait(
                    viewModel = viewModel,
                    state = state,
                    lyrics = lyrics,
                    lyricsLoading = lyricsLoading,
                    skin = skin,
                    showLyricsStage = showLyricsStage,
                    onToggleStage = { showLyricsStage = !showLyricsStage },
                    onOpenLibrary = { tab = PortraitTab.SONGS.ordinal },
                )

                PortraitTab.SONGS -> SongsPortraitScreen(
                    tracks = tracks,
                    state = state,
                    isScanning = isScanning,
                    hasPermission = hasPermission,
                    onRequestPermission = onRequestPermission,
                    onPlayAll = { queue ->
                        viewModel.playQueue(queue, 0)
                        tab = PortraitTab.PLAYBACK.ordinal
                    },
                    onPlayTrack = { track, queue ->
                        viewModel.playTrack(track, queue)
                        tab = PortraitTab.PLAYBACK.ordinal
                    },
                    onRescan = { viewModel.scanLibrary() },
                    filterKey = libraryFilter,
                    onFilterChange = onFilterChange,
                    folderSummary = folderSummary,
                    folderCollections = folderCollections,
                    folderNotice = folderNotice,
                    onPickFolder = onPickFolder,
                    onDismissFolderNotice = onDismissFolderNotice,
                    onRemoveTrack = { viewModel.removeTrackFromLibrary(it) },
                    onCloseSource = { viewModel.closeLibrarySource(it) },
                    onAddToQueue = { viewModel.addToQueue(it) },
                )

                PortraitTab.ALBUMS -> AlbumsPortraitScreen(
                    tracks = tracks,
                    state = state,
                    onPlayAlbum = {
                        viewModel.playQueue(it, 0)
                        tab = PortraitTab.PLAYBACK.ordinal
                    },
                )

                PortraitTab.SEARCH -> SearchPortraitScreen(
                    tracks = tracks,
                    state = state,
                    viewModel = viewModel,
                    onPlayTrack = {
                        viewModel.playTrack(it, tracks)
                        tab = PortraitTab.PLAYBACK.ordinal
                    },
                    onPlayOnlinePlayed = { tab = PortraitTab.PLAYBACK.ordinal },
                )

                PortraitTab.SETTINGS -> SettingsPortraitScreen(
                    viewModel = viewModel,
                    skin = skin,
                    trackCount = tracks.size,
                    isScanning = isScanning,
                    hasPermission = hasPermission,
                    onSelectSkin = { viewModel.setSkin(it.id) },
                    onRescan = { viewModel.scanLibrary() },
                    onRequestPermission = onRequestPermission,
                    folderSummary = folderSummary,
                    folderNotice = folderNotice,
                    onPickFolder = onPickFolder,
                    onDismissFolderNotice = onDismissFolderNotice,
                    onClearFolders = onClearFolders,
                    floatingLyricsEnabled = floatingLyricsEnabled,
                    overlayPermissionGranted = overlayPermissionGranted,
                    onToggleFloatingLyrics = onToggleFloatingLyrics,
                    playbackSpeed = playbackSpeed,
                    sleepTimerEndMs = sleepTimerEndMs,
                    sleepTimerMinutes = sleepTimerMinutes,
                    onSelectPlaybackSpeed = onSelectPlaybackSpeed,
                    onSetSleepTimer = onSetSleepTimer,
                )
            }
        }
        if (state.current != null && PortraitTab.entries[tab] != PortraitTab.PLAYBACK) {
            MiniPlayerBar(
                state = state,
                onOpen = { tab = PortraitTab.PLAYBACK.ordinal },
                onTogglePlay = { viewModel.togglePlayPause() },
                onNext = { viewModel.next() },
            )
        }
        PortraitBottomNav(
            selected = PortraitTab.entries[tab],
            onSelect = { tab = it.ordinal },
        )
    }
}

@Composable
private fun NowPlayingPortrait(
    viewModel: PlayerViewModel,
    state: PlayerUiState,
    lyrics: List<LyricLine>,
    lyricsLoading: Boolean,
    skin: Skin,
    showLyricsStage: Boolean,
    onToggleStage: () -> Unit,
    onOpenLibrary: () -> Unit,
) {
    val colors = MengYinTheme.colors
    val audioSettings by viewModel.audioSettings.collectAsStateWithLifecycle()
    var showAudioEffects by rememberSaveable { mutableStateOf(false) }
    if (showAudioEffects) {
        AudioEffectsScreen(
            skin = skin,
            settings = audioSettings,
            onBack = { showAudioEffects = false },
            onSelectCore = viewModel::setPlaybackCore,
            onToggleDsp = viewModel::setDspEnabled,
            onToggleEq = viewModel::setEqEnabled,
            onSelectEqPreset = viewModel::setEqPreset,
            onSetEqBand = viewModel::setEqBand,
            onSetBassBoost = viewModel::setBassBoost,
            onSetSurround = viewModel::setSurround,
            onSetPreampDb = viewModel::setPreampDb,
            onToggleLimiter = viewModel::setLimiterEnabled,
        )
        return
    }
    var menuOpen by remember { mutableStateOf(false) }
    val current = state.current
    val activeIndex = remember(lyrics, state.positionMs) {
        LrcParser.activeIndex(lyrics, state.positionMs)
    }

    Column(Modifier.fillMaxSize()) {
        SmartisanHeader(
            title = current?.title ?: stringResource(R.string.brand_name),
            subtitle = current?.artist ?: "本地与在线音乐播放器",
            leftPainter = painterResource(R.drawable.ic_arrow_drop_down),
            onLeftClick = onOpenLibrary,
            trailing = {
                Box {
                    Icon(
                        painter = painterResource(R.drawable.ic_more),
                        contentDescription = "更多",
                        tint = colors.textSecondary,
                        modifier = Modifier
                            .size(28.dp)
                            .clip(androidx.compose.foundation.shape.CircleShape)
                            .clickable { menuOpen = true }
                            .padding(4.dp),
                    )
                    DropdownMenu(
                        expanded = menuOpen,
                        onDismissRequest = { menuOpen = false },
                        containerColor = colors.surface,
                    ) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    "切换为${skin.next().label}",
                                    color = colors.textPrimary,
                                )
                            },
                            onClick = {
                                menuOpen = false
                                viewModel.toggleSkin()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("重新扫描本地音乐", color = colors.textPrimary) },
                            onClick = {
                                menuOpen = false
                                viewModel.scanLibrary()
                            },
                        )
                    }
                }
            },
        )
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.divider))
        PlaybackProgress(
            positionMs = state.positionMs,
            durationMs = state.durationMs,
            onSeek = { viewModel.seekTo(it) },
            modifier = Modifier.padding(top = 4.dp),
        )
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.divider))

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            if (showLyricsStage) {
                LyricsPanel(
                    lines = lyrics,
                    activeIndex = activeIndex,
                    isLoading = lyricsLoading,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                val singleLyric = lyrics.getOrNull(activeIndex)?.text?.takeIf { it.isNotBlank() }
                BoxWithConstraints(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    // 相比旧版整屏大唱片缩小约三分之一，留出下方单行歌词的位置。
                    val baseSize = minOf(maxWidth - 28.dp, maxHeight - 20.dp).coerceAtLeast(150.dp)
                    val recordSize = (baseSize * 0.67f).coerceAtLeast(140.dp)
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        // 父容器铺满舞台宽度，让音效按钮可以向右对齐底部右侧的模式按钮。
                        Box(Modifier.fillMaxWidth().height(recordSize)) {
                            Box(
                                modifier = Modifier.align(Alignment.Center).size(recordSize),
                            ) {
                                VinylRecord(
                                    track = current,
                                    isPlaying = state.isPlaying,
                                    size = recordSize,
                                )
                            }
                            // 唱片右下角外侧的无底图音效快捷入口，不随碟片旋转；
                            // end 14dp + 容器自身 8dp 边距后，图标中心与底部最右模式按钮同轴。
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(end = 14.dp)
                                    .size(32.dp)
                                    .clickable(onClickLabel = "调整音效") { showAudioEffects = true },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_audio_effects),
                                    contentDescription = "音效",
                                    tint = if (audioSettings.dspEnabled) colors.accent else Color.White.copy(alpha = 0.72f),
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                        Spacer(Modifier.height(24.dp))
                        Text(
                            text = when {
                                singleLyric != null -> singleLyric
                                lyricsLoading && lyrics.isEmpty() -> "正在匹配歌词…"
                                current == null -> "选择一首歌曲开始播放"
                                else -> "暂无歌词"
                            },
                            color = if (singleLyric != null) colors.textPrimary else colors.textTertiary,
                            fontSize = 15.sp,
                            fontWeight = if (singleLyric != null) FontWeight.Medium else FontWeight.Normal,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 30.dp)
                                .height(24.dp),
                        )
                    }
                }
            }

            if (state.preparingFlac) {
                Text(
                    text = state.preparingLabel.ifBlank { "正在解码音频…" },
                    color = colors.textSecondary,
                    fontSize = 13.sp,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 6.dp),
                )
            }

            // 舞台切换 / 皮肤快捷按钮
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                CircleIconButton(
                    painter = painterResource(if (showLyricsStage) R.drawable.ic_album else R.drawable.ic_lyrics),
                    contentDescription = if (showLyricsStage) "返回唱片" else "歌词",
                    onClick = onToggleStage,
                    size = 40.dp,
                    iconSize = 18.dp,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CircleIconButton(
                        painter = painterResource(R.drawable.ic_refresh),
                        contentDescription = "重新加载歌词，切换在线渠道",
                        onClick = { viewModel.reloadLyrics() },
                        size = 40.dp,
                        iconSize = 18.dp,
                        enabled = current != null && !lyricsLoading,
                    )
                    CircleIconButton(
                        painter = painterResource(R.drawable.ic_sun),
                        contentDescription = "切换皮肤",
                        onClick = { viewModel.toggleSkin() },
                        size = 40.dp,
                        iconSize = 18.dp,
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            ModeIconButton(
                painter = painterResource(
                    when (state.repeatMode) {
                        Player.REPEAT_MODE_ONE -> R.drawable.ic_repeat_one
                        Player.REPEAT_MODE_ALL -> R.drawable.ic_repeat_all
                        else -> R.drawable.ic_order_play
                    }
                ),
                contentDescription = when (state.repeatMode) {
                    Player.REPEAT_MODE_ONE -> "单曲循环，点按切换为顺序播放"
                    Player.REPEAT_MODE_ALL -> "列表循环，点按切换为单曲循环"
                    else -> "顺序播放，点按切换为列表循环"
                },
                active = state.repeatMode != Player.REPEAT_MODE_OFF,
                onClick = { viewModel.cycleRepeatMode() },
                enabled = current != null,
                size = 44.dp,
                iconSize = 22.dp,
            )
            CircleIconButton(
                painter = painterResource(R.drawable.ic_skip_previous),
                contentDescription = "上一首",
                onClick = { viewModel.previous() },
                size = 54.dp,
                iconSize = 24.dp,
                enabled = current != null,
            )
            PlayPauseButton(
                isPlaying = state.isPlaying && current != null,
                onClick = { viewModel.togglePlayPause() },
                size = 72.dp,
                enabled = current != null,
            )
            CircleIconButton(
                painter = painterResource(R.drawable.ic_skip_next),
                contentDescription = "下一首",
                onClick = { viewModel.next() },
                size = 54.dp,
                iconSize = 24.dp,
                enabled = current != null,
            )
            ModeIconButton(
                painter = painterResource(R.drawable.ic_shuffle),
                contentDescription = if (state.shuffle) "随机播放，已开启" else "随机播放，已关闭",
                active = state.shuffle,
                onClick = { viewModel.toggleShuffle() },
                enabled = current != null,
                size = 44.dp,
                iconSize = 22.dp,
            )
        }
    }
}

@Composable
private fun PortraitBottomNav(
    selected: PortraitTab,
    onSelect: (PortraitTab) -> Unit,
) {
    val colors = MengYinTheme.colors
    Column {
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.divider))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp)
                .background(colors.surface),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PortraitTab.entries.forEach { tab ->
                val active = tab == selected
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxSize()
                        .clickable(
                            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                            indication = null,
                        ) { onSelect(tab) }
                        .padding(top = 7.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        painter = painterResource(tab.icon),
                        contentDescription = tab.label,
                        tint = if (active) colors.accent else colors.textTertiary,
                        modifier = Modifier.size(23.dp),
                    )
                    Text(
                        text = tab.label,
                        color = if (active) colors.accent else colors.textTertiary,
                        fontSize = 10.sp,
                        fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Clip,
                        modifier = Modifier.padding(top = 3.dp),
                    )
                }
            }
        }
    }
}
