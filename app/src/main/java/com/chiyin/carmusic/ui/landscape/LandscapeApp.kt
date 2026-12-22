package com.chiyin.carmusic.ui.landscape

import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chiyin.carmusic.R
import com.chiyin.carmusic.data.Track
import com.chiyin.carmusic.playback.FolderCollection
import com.chiyin.carmusic.playback.FolderSummary
import com.chiyin.carmusic.playback.LibraryFilters
import com.chiyin.carmusic.playback.PlayerUiState
import com.chiyin.carmusic.playback.PlayerViewModel
import com.chiyin.carmusic.ui.components.MarqueeText
import com.chiyin.carmusic.ui.components.ModeIconButton
import com.chiyin.carmusic.ui.portrait.AudioEffectsScreen
import com.chiyin.carmusic.ui.portrait.AlbumsPortraitScreen
import com.chiyin.carmusic.ui.portrait.PortraitTab
import com.chiyin.carmusic.ui.portrait.SearchPortraitScreen
import com.chiyin.carmusic.ui.portrait.SettingsPortraitScreen
import com.chiyin.carmusic.ui.portrait.SongsPortraitScreen
import com.chiyin.carmusic.ui.theme.MengYinTheme
import com.chiyin.carmusic.ui.theme.mengYinBackground
import com.chiyin.carmusic.ui.theme.Skin
import com.chiyin.carmusic.util.LrcParser
import com.chiyin.carmusic.util.rememberNetworkOnline
import com.chiyin.carmusic.util.LyricLine

/**
 * 横屏入口。
 *
 * - 正在播放：全屏模糊封面背景 + 左侧大黑胶/控制/进度 + 右侧歌名/滚动歌词，对应平板音乐播放器的沉浸式布局。
 * - 歌曲/专辑/搜索/设置：共用顶部导航 + 紧凑迷你播放条，不再让侧栏和整条底部控制区挤压内容。
 * 横竖屏共用同一套播放状态、歌曲资料与皮肤 Token；图标沿用竖屏资源，保证主视觉统一。
 */
@Composable
fun LandscapeApp(
    viewModel: PlayerViewModel,
    state: PlayerUiState,
    tracks: List<Track>,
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
    LaunchedEffect(playbackTrigger) {
        if (playbackTrigger > 0) tab = PortraitTab.PLAYBACK.ordinal
    }
    val selected = PortraitTab.entries.getOrElse(tab) { PortraitTab.PLAYBACK }

    BoxWithConstraints(Modifier.fillMaxSize().mengYinBackground(colors)) {
        val showLabels = maxWidth >= 560.dp
        val onSelect: (PortraitTab) -> Unit = { tab = it.ordinal }

        if (selected == PortraitTab.PLAYBACK) {
            LandscapeNowPlaying(
                viewModel = viewModel,
                state = state,
                lyrics = lyrics,
                lyricsLoading = lyricsLoading,
                skin = skin,
                showLabels = showLabels,
                onSelect = onSelect,
                onToggleSkin = { viewModel.toggleSkin() },
                onTogglePlay = { viewModel.togglePlayPause() },
                onPrevious = { viewModel.previous() },
                onNext = { viewModel.next() },
                onSeek = { viewModel.seekTo(it) },
                onRepeat = { viewModel.cycleRepeatMode() },
                onShuffle = { viewModel.toggleShuffle() },
                onPlayQueueIndex = { index -> viewModel.playQueue(state.queue, index) },
                onRemoveQueueIndex = { index -> viewModel.removeQueueItem(index) },
                onReloadLyrics = { viewModel.reloadLyrics() },
            )
        } else {
            LandscapeLibrary(
                selected = selected,
                skin = skin,
                showLabels = showLabels,
                state = state,
                tracks = tracks,
                viewModel = viewModel,
                isScanning = isScanning,
                hasPermission = hasPermission,
                folderSummary = folderSummary,
                folderCollections = folderCollections,
                libraryFilter = libraryFilter,
                folderNotice = folderNotice,
                onRequestPermission = onRequestPermission,
                onPickFolder = onPickFolder,
                onDismissFolderNotice = onDismissFolderNotice,
                onFilterChange = onFilterChange,
                onClearFolders = onClearFolders,
                floatingLyricsEnabled = floatingLyricsEnabled,
                overlayPermissionGranted = overlayPermissionGranted,
                onToggleFloatingLyrics = onToggleFloatingLyrics,
                playbackSpeed = playbackSpeed,
                sleepTimerEndMs = sleepTimerEndMs,
                sleepTimerMinutes = sleepTimerMinutes,
                onSelectPlaybackSpeed = onSelectPlaybackSpeed,
                onSetSleepTimer = onSetSleepTimer,
                onSelect = onSelect,
            )
        }
    }
}

/* -------------------------------------------------------------------------- */
/*                                 正在播放                                    */
/* -------------------------------------------------------------------------- */

private const val RIGHT_PANE_LYRICS = 0
private const val RIGHT_PANE_QUEUE = 1

@Composable
internal fun LandscapeNowPlaying(
    viewModel: PlayerViewModel,
    state: PlayerUiState,
    lyrics: List<LyricLine>,
    lyricsLoading: Boolean = false,
    skin: Skin,
    showLabels: Boolean,
    onSelect: (PortraitTab) -> Unit,
    onToggleSkin: () -> Unit,
    onTogglePlay: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSeek: (Long) -> Unit,
    onRepeat: () -> Unit,
    onShuffle: () -> Unit,
    onPlayQueueIndex: (Int) -> Unit = {},
    onRemoveQueueIndex: (Int) -> Unit = {},
    onReloadLyrics: () -> Unit = {},
) {
    val palette = rememberStagePalette(skin)
    val audioSettings by viewModel.audioSettings.collectAsStateWithLifecycle()
    val libraryTracks by viewModel.tracks.collectAsStateWithLifecycle()
    val folderCollections by viewModel.folderCollections.collectAsStateWithLifecycle()
    var showAudioEffects by rememberSaveable { mutableStateOf(false) }
    if (showAudioEffects) {
        Box(Modifier.fillMaxSize().mengYinBackground(MengYinTheme.colors)) {
            Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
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
            }
        }
        return
    }
    val isOnline by rememberNetworkOnline()
    // 无网络时歌词无法在线匹配，右侧默认切到当前播放列表，点歌更清晰直接。
    var rightPane by rememberSaveable { mutableIntStateOf(if (isOnline) RIGHT_PANE_LYRICS else RIGHT_PANE_QUEUE) }
    LaunchedEffect(isOnline) {
        if (!isOnline) rightPane = RIGHT_PANE_QUEUE
    }
    val activeIndex = remember(lyrics, state.positionMs) {
        LrcParser.activeIndex(lyrics, state.positionMs)
    }
    Box(Modifier.fillMaxSize()) {
        AmbientBackdrop(
            track = state.current,
            skin = skin,
            modifier = Modifier.fillMaxSize(),
        )
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            LandscapeTopBar(
                selected = PortraitTab.PLAYBACK,
                skin = skin,
                showLabels = showLabels,
                onSelect = onSelect,
                onToggleSkin = onToggleSkin,
                palette = palette,
            )
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val stageHeight = maxHeight
                val tablet = stageHeight >= 560.dp
                val compact = stageHeight < 360.dp
                val horizontalPadding = when {
                    tablet -> 36.dp
                    compact -> 20.dp
                    else -> 28.dp
                }
                val columnGap = when {
                    tablet -> 28.dp
                    compact -> 20.dp
                    else -> 26.dp
                }
                val topPadding = when {
                    tablet -> 30.dp
                    compact -> 2.dp
                    else -> 14.dp
                }
                val bottomPadding = when {
                    tablet -> 22.dp
                    compact -> 8.dp
                    else -> 14.dp
                }
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(
                            start = horizontalPadding,
                            end = horizontalPadding,
                            top = topPadding,
                            bottom = bottomPadding,
                        ),
                ) {
                    LandscapeAlbumStage(
                        state = state,
                        palette = palette,
                        compact = compact,
                        tablet = tablet,
                        onTogglePlay = onTogglePlay,
                        onPrevious = onPrevious,
                        onNext = onNext,
                        onSeek = onSeek,
                        onRepeat = onRepeat,
                        onShuffle = onShuffle,
                        audioEffectsActive = audioSettings.dspEnabled,
                        onOpenAudioEffects = { showAudioEffects = true },
                        modifier = Modifier.weight(0.48f).fillMaxHeight(),
                    )
                    Spacer(Modifier.width(columnGap))
                    LandscapeLyricsStage(
                        state = state,
                        lyrics = lyrics,
                        lyricsLoading = lyricsLoading,
                        activeIndex = activeIndex,
                        palette = palette,
                        compact = compact,
                        tablet = tablet,
                        pane = rightPane,
                        isOnline = isOnline,
                        onSelectPane = { rightPane = it },
                        onPlayQueueIndex = onPlayQueueIndex,
                        onRemoveQueueIndex = onRemoveQueueIndex,
                        libraryTracks = libraryTracks,
                        folderCollections = folderCollections,
                        onAddTracksToQueue = { viewModel.addToQueue(it) },
                        onReloadLyrics = onReloadLyrics,
                        modifier = Modifier.weight(0.52f).fillMaxHeight(),
                    )
                }
            }
        }
        if (state.preparingFlac) {
            Text(
                text = state.preparingLabel.ifBlank { "正在解码音频…" },
                color = palette.textSecondary,
                fontSize = 12.sp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 8.dp),
            )
        }
    }
}

@Composable
private fun LandscapeAlbumStage(
    state: PlayerUiState,
    palette: StagePalette,
    compact: Boolean,
    tablet: Boolean,
    onTogglePlay: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSeek: (Long) -> Unit,
    onRepeat: () -> Unit,
    onShuffle: () -> Unit,
    audioEffectsActive: Boolean = false,
    onOpenAudioEffects: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    // 在唱片与播放控制之间预留明确留白，低高度宽屏也不再贴住播放/暂停按钮。
    val gapAboveControls = when {
        compact -> 12.dp
        tablet -> 20.dp
        else -> 16.dp
    }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        BoxWithConstraints(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(bottom = gapAboveControls),
            contentAlignment = Alignment.Center,
        ) {
            val recordSize = minOf(
                maxWidth * (if (compact) 0.84f else 0.90f),
                maxHeight * 0.95f,
                if (tablet) 440.dp else 460.dp,
            ).coerceAtLeast(88.dp)
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                LandscapeVinyl(
                    track = state.current,
                    isPlaying = state.isPlaying && state.current != null,
                    size = recordSize,
                    palette = palette,
                )
                // 车机模式下音效快捷入口位于循环播放图标正上方、唱片外侧，无底图无文字。
                val effectButtonSize = when {
                    tablet -> 48.dp
                    compact -> 44.dp
                    else -> 46.dp
                }
                val effectIconSize = when {
                    tablet -> 23.dp
                    compact -> 20.dp
                    else -> 21.dp
                }
                ModeIconButton(
                    painter = painterResource(R.drawable.ic_audio_effects),
                    contentDescription = if (audioEffectsActive) "音效，DSP 已开启" else "音效",
                    active = audioEffectsActive,
                    onClick = onOpenAudioEffects,
                    modifier = Modifier.align(Alignment.BottomEnd),
                    size = effectButtonSize,
                    iconSize = effectIconSize,
                )
            }
        }
        LandscapeTransportControls(
            state = state,
            compact = compact,
            tablet = tablet,
            onTogglePlay = onTogglePlay,
            onPrevious = onPrevious,
            onNext = onNext,
            onShuffle = onShuffle,
            onRepeat = onRepeat,
        )
        Spacer(Modifier.height(if (compact) 2.dp else if (tablet) 14.dp else 8.dp))
        ImmersiveSeekBar(
            positionMs = state.positionMs,
            durationMs = state.durationMs,
            onSeek = onSeek,
            palette = palette,
            compact = compact,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (tablet) 12.dp else 0.dp),
        )
    }
}

@Composable
private fun LandscapeLyricsStage(
    state: PlayerUiState,
    lyrics: List<LyricLine>,
    lyricsLoading: Boolean,
    activeIndex: Int,
    palette: StagePalette,
    compact: Boolean,
    tablet: Boolean,
    pane: Int,
    isOnline: Boolean,
    onSelectPane: (Int) -> Unit,
    onPlayQueueIndex: (Int) -> Unit,
    onRemoveQueueIndex: (Int) -> Unit = {},
    libraryTracks: List<Track> = emptyList(),
    folderCollections: List<FolderCollection> = emptyList(),
    onAddTracksToQueue: (List<Track>) -> Unit = {},
    onReloadLyrics: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val combinedSize = when {
        tablet -> 26.sp
        compact -> 18.sp
        else -> 21.sp
    }
    val combinedLineHeight = (combinedSize.value * 1.24f).sp
    val topSpace = when {
        tablet -> 12.dp
        compact -> 0.dp
        else -> 4.dp
    }
    Column(modifier.fillMaxHeight().padding(top = topSpace)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val titleMaxWidth = maxWidth * if (compact) 0.86f else 0.80f
            val artistMaxWidth = maxWidth * if (compact) 0.66f else 0.60f
            val artistSize = when {
                tablet -> 15.sp
                compact -> 11.sp
                else -> 12.sp
            }
            // 标题独立居中，与下方居中歌词共用同一条中轴线；歌手名缩小放在下一行，避免挤压标题偏移。
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                MarqueeText(
                    text = state.current?.title ?: stringResource(R.string.brand_name),
                    style = TextStyle(
                        color = palette.textPrimary,
                        fontSize = combinedSize,
                        lineHeight = combinedLineHeight,
                        fontFamily = FontFamily.Serif,
                        fontWeight = FontWeight.Bold,
                    ),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.widthIn(max = titleMaxWidth),
                )
                Text(
                    text = state.current?.artist ?: "选择一首歌曲开始播放",
                    color = palette.textSecondary,
                    fontSize = artistSize,
                    lineHeight = (artistSize.value * 1.22f).sp,
                    fontWeight = FontWeight.Light,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .widthIn(max = artistMaxWidth)
                        .padding(top = if (compact) 0.dp else 1.dp),
                )
            }
        }
        RightPaneSwitcher(
            pane = pane,
            palette = palette,
            compact = compact,
            tablet = tablet,
            showReload = pane == RIGHT_PANE_LYRICS,
            reloadEnabled = state.current != null && !lyricsLoading,
            onReload = onReloadLyrics,
            onSelectPane = onSelectPane,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = if (compact) 2.dp else if (tablet) 8.dp else 4.dp, bottom = 2.dp),
        )
        Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(palette.divider)
        )
        if (pane == RIGHT_PANE_QUEUE) {
            LandscapeQueuePanel(
                queue = state.queue,
                currentId = state.current?.id,
                isOnline = isOnline,
                palette = palette,
                compact = compact,
                tablet = tablet,
                onPlayQueueIndex = onPlayQueueIndex,
                onRemoveQueueIndex = onRemoveQueueIndex,
                localTracks = libraryTracks,
                folderCollections = folderCollections,
                onAddTracksToQueue = onAddTracksToQueue,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(top = if (compact) 3.dp else 6.dp),
            )
        } else {
            LandscapeLyricsPanel(
                lines = lyrics,
                activeIndex = activeIndex,
                hasTrack = state.current != null,
                isLoading = lyricsLoading,
                palette = palette,
                compact = compact,
                tablet = tablet,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(top = if (compact) 3.dp else 6.dp),
            )
        }
    }
}

/* -------------------------------------------------------------------------- */
/*                               资料库与设置                                  */
/* -------------------------------------------------------------------------- */

@Composable
private fun LandscapeLibrary(
    selected: PortraitTab,
    skin: Skin,
    showLabels: Boolean,
    state: PlayerUiState,
    tracks: List<Track>,
    viewModel: PlayerViewModel,
    isScanning: Boolean,
    hasPermission: Boolean,
    folderSummary: FolderSummary,
    folderCollections: List<FolderCollection>,
    libraryFilter: String,
    folderNotice: String?,
    onRequestPermission: () -> Unit,
    onPickFolder: (() -> Unit)?,
    onDismissFolderNotice: () -> Unit,
    onFilterChange: (String) -> Unit,
    onClearFolders: (() -> Unit)?,
    floatingLyricsEnabled: Boolean,
    overlayPermissionGranted: Boolean,
    onToggleFloatingLyrics: () -> Unit,
    playbackSpeed: Float,
    sleepTimerEndMs: Long,
    sleepTimerMinutes: Int,
    onSelectPlaybackSpeed: (Float) -> Unit,
    onSetSleepTimer: (Int) -> Unit,
    onSelect: (PortraitTab) -> Unit,
) {
    val openPlayer = { onSelect(PortraitTab.PLAYBACK) }
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        LandscapeTopBar(
            selected = selected,
            skin = skin,
            showLabels = showLabels,
            onSelect = onSelect,
            onToggleSkin = { viewModel.toggleSkin() },
            palette = null,
        )
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (selected) {
                PortraitTab.SONGS -> SongsPortraitScreen(
                    tracks = tracks,
                    state = state,
                    isScanning = isScanning,
                    hasPermission = hasPermission,
                    onRequestPermission = onRequestPermission,
                    onPlayAll = { queue ->
                        viewModel.playQueue(queue, 0)
                        openPlayer()
                    },
                    onPlayTrack = { track, queue ->
                        viewModel.playTrack(track, queue)
                        openPlayer()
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
                    wideActions = showLabels,
                    showPageHeader = false,
                )

                PortraitTab.ALBUMS -> AlbumsPortraitScreen(
                    tracks = tracks,
                    state = state,
                    onPlayAlbum = {
                        viewModel.playQueue(it, 0)
                        openPlayer()
                    },
                    showPageHeader = false,
                )

                PortraitTab.SEARCH -> SearchPortraitScreen(
                    tracks = tracks,
                    state = state,
                    viewModel = viewModel,
                    onPlayTrack = {
                        viewModel.playTrack(it, tracks)
                        openPlayer()
                    },
                    showPageHeader = false,
                    onPlayOnlinePlayed = { openPlayer() },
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
                    showPageHeader = false,
                )

                PortraitTab.PLAYBACK -> Unit
            }
        }
        if (state.current != null) {
            LandscapeMiniPlayer(
                state = state,
                onOpen = openPlayer,
                onTogglePlay = { viewModel.togglePlayPause() },
                onNext = { viewModel.next() },
            )
        }
    }
}
