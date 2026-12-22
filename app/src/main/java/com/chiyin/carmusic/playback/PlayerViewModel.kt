package com.chiyin.carmusic.playback

import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.widget.Toast
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.chiyin.carmusic.data.LibraryRepository
import com.chiyin.carmusic.data.DownloadFolder
import com.chiyin.carmusic.data.DownloadedTrackMeta
import com.chiyin.carmusic.data.LyricsReloadResult
import com.chiyin.carmusic.data.LyricsRepository
import com.chiyin.carmusic.data.OnlineDownloadRepository
import com.chiyin.carmusic.data.OnlineMediaRepository
import com.chiyin.carmusic.data.PlaybackStateCodec
import com.chiyin.carmusic.data.SettingsRepository
import com.chiyin.carmusic.ui.theme.Skin
import com.chiyin.carmusic.data.Track
import com.chiyin.carmusic.source.MusicSource
import com.chiyin.carmusic.source.MusicSourceManager
import com.chiyin.carmusic.source.OnlinePlaylistDetailUiState
import com.chiyin.carmusic.source.PlatformCatalog
import com.chiyin.carmusic.source.OnlinePlaylistSearchOutcome
import com.chiyin.carmusic.source.OnlineSearchOutcome
import com.chiyin.carmusic.source.OnlineSearchType
import com.chiyin.carmusic.source.OnlineSearchUiState
import com.chiyin.carmusic.source.SourceCache
import com.chiyin.carmusic.source.SourcePlaylist
import com.chiyin.carmusic.source.SourcePlaylistGroup
import com.chiyin.carmusic.source.SourceSearchGroup
import com.chiyin.carmusic.source.SourceTrack
import com.chiyin.carmusic.source.toSourceMessage
import com.chiyin.carmusic.source.toTrack
import kotlinx.coroutines.flow.Flow
import com.chiyin.carmusic.util.LrcParser
import com.chiyin.carmusic.util.LyricLine
import com.chiyin.carmusic.util.hasAudioPermission
import com.google.common.util.concurrent.MoreExecutors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.abs
import java.io.File

private const val END_RESTORE_GUARD_MS = 800L

/** 在线歌曲下载弹窗与进度状态。 */
data class OnlineDownloadUiState(
    val trackKey: String = "",
    val title: String = "",
    val quality: String = "",
    val downloading: Boolean = false,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = -1L,
    val savedName: String? = null,
    val savedFolderLabel: String = "",
    val error: String? = null,
) {
    val active: Boolean get() = downloading || savedName != null || error != null
}

class PlayerViewModel(application: Application) : AndroidViewModel(application) {

    private data class PendingPlay(
        val queue: List<Track>,
        val index: Int,
        val startPositionMs: Long = 0L,
        val autoPlay: Boolean = true,
    )

    private val libraryRepository = LibraryRepository(application)
    private val settingsRepository = SettingsRepository(application)
    private val sourceManager = MusicSourceManager(application)
    private val downloadRepository = OnlineDownloadRepository(application)

    private val _downloadFolder = MutableStateFlow(downloadRepository.lastFolder())
    val downloadFolder: StateFlow<DownloadFolder?> = _downloadFolder.asStateFlow()

    private val _downloadState = MutableStateFlow(OnlineDownloadUiState())
    val downloadState: StateFlow<OnlineDownloadUiState> = _downloadState.asStateFlow()

    private val _onlineSearch = MutableStateFlow(OnlineSearchUiState())
    val onlineSearch: StateFlow<OnlineSearchUiState> = _onlineSearch.asStateFlow()

    private val _onlinePlaylistDetail = MutableStateFlow(OnlinePlaylistDetailUiState())
    val onlinePlaylistDetail: StateFlow<OnlinePlaylistDetailUiState> = _onlinePlaylistDetail.asStateFlow()

    val musicSources: Flow<List<MusicSource>> = sourceManager.sources

    private val _sourceImporting = MutableStateFlow(false)
    val sourceImporting: StateFlow<Boolean> = _sourceImporting.asStateFlow()

    private val _uiState = MutableStateFlow(PlayerUiState())
    val uiState: StateFlow<PlayerUiState> = _uiState.asStateFlow()

    private val _tracks = MutableStateFlow<List<Track>>(emptyList())
    val tracks: StateFlow<List<Track>> = _tracks.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _skinId = MutableStateFlow(SettingsRepository.SKIN_DARK)
    val skinId: StateFlow<String> = _skinId.asStateFlow()

    private val _lyrics = MutableStateFlow<List<LyricLine>>(emptyList())
    val lyrics: StateFlow<List<LyricLine>> = _lyrics.asStateFlow()

    private val _lyricsLoading = MutableStateFlow(false)
    val lyricsLoading: StateFlow<Boolean> = _lyricsLoading.asStateFlow()

    private val _folders = MutableStateFlow<List<String>>(emptyList())
    val folders: StateFlow<List<String>> = _folders.asStateFlow()

    private val _folderSummary = MutableStateFlow(FolderSummary())
    val folderSummary: StateFlow<FolderSummary> = _folderSummary.asStateFlow()

    private val _folderNotice = MutableStateFlow<String?>(null)
    val folderNotice: StateFlow<String?> = _folderNotice.asStateFlow()

    private val _folderCollections = MutableStateFlow<List<FolderCollection>>(emptyList())
    val folderCollections: StateFlow<List<FolderCollection>> = _folderCollections.asStateFlow()

    /** 歌曲页当前来源：全部 / 本机 / 某个文件夹。状态放在 ViewModel，切到播放页再回来仍保留。 */
    private val _libraryFilter = MutableStateFlow(LibraryFilters.ALL)
    val libraryFilter: StateFlow<String> = _libraryFilter.asStateFlow()

    private val _floatingLyricsEnabled = MutableStateFlow(false)
    val floatingLyricsEnabled: StateFlow<Boolean> = _floatingLyricsEnabled.asStateFlow()

    private val _playbackSpeed = MutableStateFlow(1f)
    val playbackSpeed: StateFlow<Float> = _playbackSpeed.asStateFlow()

    private val _sleepTimerEndMs = MutableStateFlow(0L)
    val sleepTimerEndMs: StateFlow<Long> = _sleepTimerEndMs.asStateFlow()

    private val _sleepTimerMinutes = MutableStateFlow(0)
    val sleepTimerMinutes: StateFlow<Int> = _sleepTimerMinutes.asStateFlow()

    private val _audioSettings = MutableStateFlow(AudioSettings())
    val audioSettings: StateFlow<AudioSettings> = _audioSettings.asStateFlow()

    private var controller: MediaController? = null
    private var pendingPlay: PendingPlay? = null
    private var pollJob: Job? = null
    private var scanJob: Job? = null
    private var startupScanJob: Job? = null
    private var scanGeneration = 0
    private var activeScanIsAuto = false
    private var autoScanDeferredForPlayback = false
    private var wasPlayingForScan = false
    private var lyricsJob: Job? = null
    private var lyricsGeneration = 0
    private var onlineSearchJob: Job? = null
    private var onlinePlaylistDetailJob: Job? = null
    private var onlineDownloadJob: Job? = null
    private var onlineResolveJob: Job? = null
    private var onlineResolveGeneration = 0
    private var onlinePrefetchJob: Job? = null
    private var onlinePrefetchGeneration = 0
    private var onlinePrefetchTargetId: Long? = null
    private var onlinePrefetchTargetUri: String? = null
    @Volatile private var suppressControllerSync = false
    private var lastLyricsTrackId: Long? = null
    private var decodeJob: Job? = null
    private var decodeGeneration = 0
    private var audioSaveJob: Job? = null
    private var audioSettingsLoaded = false

    private var connecting = false
    private var connectFailures = 0

    private var pendingSnapshot: PlaybackSnapshot? = null
    private var snapshotLoaded = false
    private var restoreApplied = false

    private val persistMutex = Mutex()
    private var lastPersistAt = 0L
    private var lastPersistPosition = -1L
    private var lastPersistTrackId: Long? = null
    private var lastPersistPlaying = false

    private var restoreGuardTrackId: Long? = null
    private var restoreGuardUntilMs = 0L

    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) = syncFromController()
        override fun onPlaybackStateChanged(playbackState: Int) = syncFromController()
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            // ExoPlayer 切到未解析的在线占位项后 playWhenReady 可能已被置为 false，
            // 必须先记住切换前是否处于播放意图，解析地址完成后才能继续自动播放。
            val wasPlaying = _uiState.value.isPlaying || controller?.playWhenReady == true
            syncFromController()
            maybePrepareTransitionedOnline(autoPlayOverride = if (wasPlaying) true else null)
            maybePrepareTransitionedFlac()
            prefetchNextOnline()
        }
        override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) = syncFromController()
        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) = syncFromController()
        override fun onRepeatModeChanged(repeatMode: Int) = syncFromController()
        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
            val wasPlaying = _uiState.value.isPlaying
            syncFromController()
            // 在线歌曲真实地址失效或切到未解析的在线队列项时，先尝试重新解析；再处理兼容解码。
            maybePrepareTransitionedOnline(autoPlayOverride = if (wasPlaying) true else null)
            // 队列切到尚未缓存的 APE 时 ExoPlayer 可能先报格式错误，立即转入软件解码并恢复播放。
            maybePrepareTransitionedFlac()
        }
    }

    init {
        viewModelScope.launch {
            runCatching { settingsRepository.ensureDarkDefault() }
            settingsRepository.skinId.collect { _skinId.value = it }
        }
        viewModelScope.launch {
            settingsRepository.floatingLyricsEnabled.collect { _floatingLyricsEnabled.value = it }
        }
        viewModelScope.launch {
            settingsRepository.playbackSpeed.collect {
                _playbackSpeed.value = PlaybackOptions.normalizeSpeed(it)
            }
        }
        viewModelScope.launch {
            settingsRepository.sleepTimerEndMs.collect { _sleepTimerEndMs.value = it }
        }
        viewModelScope.launch {
            settingsRepository.sleepTimerMinutes.collect { _sleepTimerMinutes.value = it }
        }
        // 先展示上次扫描的曲库快照，首屏无需等待 U 盘全盘扫描即可点歌。
        viewModelScope.launch {
            val cached = runCatching { libraryRepository.loadCachedLibrary() }.getOrDefault(emptyList())
            if (cached.isNotEmpty() && _tracks.value.isEmpty()) {
                _tracks.value = cached
                reconcilePlaybackMetadata(cached)
            }
        }
        viewModelScope.launch {
            val stored = runCatching { settingsRepository.musicFolders.first() }.getOrDefault(emptyList())
            _folders.value = stored
            // 已有文件夹时即使尚未授予全盘存储权限，也应直接显示并播放文件夹音乐。
            // 曲库刷新延后到启动稳定后再跑，避免一打开应用就与首曲播放争抢存储 IO。
            if (stored.isNotEmpty()) scheduleStartupScan()
        }
        viewModelScope.launch {
            // 先恢复音效/播放内核，再恢复播放现场，避免兼容内核下首曲误用平台 FLAC 解码。
            runCatching { settingsRepository.audioSettings.first() }.getOrNull()?.let {
                _audioSettings.value = it.normalized()
            }
            audioSettingsLoaded = true
            pendingSnapshot = runCatching {
                PlaybackStateCodec.decode(settingsRepository.playbackState.first())
            }.getOrNull()
            snapshotLoaded = true
            maybeRestorePlayback()
        }
        connect()
    }

    /* ----------------------------- 服务连接 ----------------------------- */

    private fun connect() {
        if (connecting) return
        val existing = controller
        if (existing != null && existing.isConnected) {
            onControllerReady(existing)
            return
        }
        if (existing != null) {
            runCatching { existing.release() }
            controller = null
        }
        connecting = true
        val context = getApplication<Application>()
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        future.addListener({
            viewModelScope.launch {
                connecting = false
                try {
                    val c = future.get()
                    val old = controller
                    if (old != null && old !== c) runCatching { old.release() }
                    controller = c
                    c.addListener(listener)
                    connectFailures = 0
                    onControllerReady(c)
                } catch (_: Throwable) {
                    // 服务暂未就绪（开机初期或系统回收后）时退避重试，避免首次点歌静默失败。
                    connectFailures++
                    if (connectFailures <= 3) {
                        delay(1500L)
                        connect()
                    }
                }
            }
        }, MoreExecutors.directExecutor())
    }

    private fun onControllerReady(c: MediaController) {
        startPolling()
        runCatching { c.setPlaybackSpeed(_playbackSpeed.value) }
        val pending = pendingPlay
        if (pending != null) {
            pendingPlay = null
            restoreApplied = true
            startQueuePrepared(c, pending, autoPlay = pending.autoPlay)
            return
        }
        syncFromController()
        maybeRestorePlayback()
    }

    private fun startPolling() {
        pollJob?.cancel()
        pollJob = viewModelScope.launch {
            while (isActive) {
                syncFromController()
                persistPlaybackIfNeeded()
                delay(500)
            }
        }
    }

    private fun reconnectController(failed: MediaController?) {
        if (failed != null && controller === failed) {
            runCatching { failed.release() }
            controller = null
        }
        connectFailures = 0
        if (!connecting) connect()
    }

    /* ----------------------------- 播放现场恢复与保存 ----------------------------- */

    private fun maybeRestorePlayback() {
        if (restoreApplied || !snapshotLoaded) return
        val c = controller ?: return
        if (!c.isConnected) return
        if (pendingPlay != null) return
        restoreApplied = true
        val snapshot = pendingSnapshot
        pendingSnapshot = null

        // 服务仍存活：控制器里已有队列，只把曲目信息补回界面，不改动正在播放的进度。
        if (c.mediaItemCount > 0) {
            if (snapshot != null && snapshot.queue.isNotEmpty()) {
                val mediaId = c.currentMediaItem?.mediaId?.toLongOrNull()
                val current = snapshot.queue.firstOrNull { it.id == mediaId }
                    ?: snapshot.queue.getOrNull(c.currentMediaItemIndex)
                _uiState.update { it.copy(queue = snapshot.queue, current = current) }
                lastLyricsTrackId = current?.id
                syncFromController()
            }
            return
        }

        if (snapshot != null && snapshot.queue.isNotEmpty()) {
            var index = snapshot.index.coerceIn(0, snapshot.queue.lastIndex)
            var position = snapshot.positionMs.coerceAtLeast(0L)
            // 上次停在曲目末尾时，恢复原位置会让播放器卡在缓冲/结束状态：
            // 队列还有下一首就从下一首开头续播，否则从头重播当前曲目。
            val savedDuration = snapshot.queue[index].durationMs
            if (savedDuration > 0L && position >= savedDuration - END_RESTORE_GUARD_MS) {
                if (index < snapshot.queue.lastIndex) index += 1
                position = 0L
            }
            // 在线曲目的临时地址不跨进程复用：恢复时强制重新走源解析。
            val restoredQueue = snapshot.queue.map { item ->
                if (item.isOnline && !item.sourceId.isNullOrBlank() && item.uri.scheme?.startsWith("http") == true) {
                    item.copy(uri = Uri.parse("moyin-source://restored/${Uri.encode(item.sourceId)}/${Uri.encode(item.sourceKey.orEmpty())}"))
                } else {
                    item
                }
            }
            val track = restoredQueue[index]
            // 启动策略：保留上次曲目、队列与进度作为播放记忆，但一律不自动开始播放。
            // 默认本地播放优先：若记忆的是在线曲目，启动时也不自动联网解析地址或请求在线歌词/封面，
            // 仅显示暂停态，用户点击播放后再走在线源解析。
            _uiState.update {
                it.copy(
                    queue = restoredQueue,
                    current = track,
                    isPlaying = false,
                    positionMs = position,
                    durationMs = track.durationMs,
                    preparingFlac = false,
                    preparingLabel = "",
                )
            }
            // 只恢复界面上的播放记忆，不在此刻绑定队列或 prepare 播放器：
            // 应用刚启动时如果立刻读文件预缓冲，会与曲库扫描争抢 U 盘/存储 IO，用户紧接着点播放就极易卡顿。
            // 第一次点击播放时再由 playQueue() 一次性建立队列并开始缓冲，同时也避免启动时联网匹配歌词。
            lastLyricsTrackId = null
            _lyrics.value = emptyList()
            _lyricsLoading.value = false
            lastPersistTrackId = track.id
            lastPersistPosition = position
            lastPersistPlaying = false
            lastPersistAt = System.currentTimeMillis()
        }
    }

    private fun persistPlaybackIfNeeded(force: Boolean = false) {
        val state = _uiState.value
        val current = state.current ?: return
        val c = controller
        val livePosition = if (c != null && c.isConnected && c.mediaItemCount > 0) {
            c.currentPosition.coerceAtLeast(0L)
        } else {
            null
        }
        val guardActive = restoreGuardTrackId == current.id && SystemClock.elapsedRealtime() < restoreGuardUntilMs
        val position = if (guardActive && (livePosition == null || livePosition == 0L)) {
            state.positionMs
        } else {
            livePosition ?: state.positionMs
        }
        val queue = if (state.queue.isEmpty()) listOf(current) else state.queue
        val index = queue.indexOfFirst { it.id == current.id }
            .let { if (it >= 0) it else queue.indexOfFirst { item -> item.uri == current.uri }.coerceAtLeast(0) }
        val now = System.currentTimeMillis()
        val trackChanged = lastPersistTrackId != current.id
        val playingNow = when {
            c != null && c.isConnected && c.mediaItemCount > 0 ->
                c.isPlaying || (c.playWhenReady && c.playbackState == Player.STATE_BUFFERING)
            else -> state.isPlaying
        }
        if (!force && !trackChanged) {
            val positionChanged = abs(position - lastPersistPosition) >= 1500L
            val stateChanged = playingNow != lastPersistPlaying
            if (!positionChanged && !stateChanged) return
            // 播放中按 2.5 秒节流；暂停/恢复或切歌立即落盘一次，暂停静止时不再反复写 DataStore。
            if (playingNow && positionChanged && !stateChanged && now - lastPersistAt < 2500L) return
        }
        lastPersistAt = now
        lastPersistPosition = position
        lastPersistTrackId = current.id
        lastPersistPlaying = playingNow
        val snapshot = PlaybackSnapshot(
            queue = queue,
            index = index,
            positionMs = position,
            wasPlaying = playingNow,
        )
        viewModelScope.launch {
            persistMutex.withLock {
                withContext(Dispatchers.IO) {
                    val json = PlaybackStateCodec.encode(snapshot)
                    if (json.isNotBlank()) {
                        runCatching { settingsRepository.savePlaybackState(json) }
                    }
                }
            }
        }
    }

    /** 退到后台或关闭界面前立即保存一次精确播放位置。 */
    fun persistPlaybackNow() {
        if (snapshotLoaded) persistPlaybackIfNeeded(force = true)
    }

    /* ----------------------------- 控制器同步 ----------------------------- */

    private fun syncFromController() {
        val c = controller ?: return
        if (!c.isConnected) return
        // 在线源解析 / 切换队列期间控制器可能还残留旧媒体项，禁止用旧索引覆盖新的在线曲目。
        if (suppressControllerSync) {
            _uiState.update {
                it.copy(
                    shuffle = c.shuffleModeEnabled,
                    repeatMode = c.repeatMode,
                )
            }
            return
        }
        val queue = _uiState.value.queue
        // 准备 FLAC 软件解码期间会主动清空控制器媒体项，此时不能用“空控制器”的第 0 项覆盖当前曲目。
        if (c.mediaItemCount == 0 || c.currentMediaItem == null) {
            _uiState.update {
                it.copy(
                    shuffle = c.shuffleModeEnabled,
                    repeatMode = c.repeatMode,
                )
            }
            return
        }
        val mediaId = c.currentMediaItem?.mediaId?.toLongOrNull()
        val current = queue.firstOrNull { it.id == mediaId } ?: queue.getOrNull(c.currentMediaItemIndex)
        val duration = c.duration.takeIf { it > 0 && it != C.TIME_UNSET } ?: current?.durationMs ?: 0L
        val previous = _uiState.value
        val previousTrack = previous.current
        var position = c.currentPosition.coerceAtLeast(0L)
        val guardActive = restoreGuardTrackId != null &&
            restoreGuardTrackId == current?.id &&
            SystemClock.elapsedRealtime() < restoreGuardUntilMs
        if (guardActive && position == 0L && previous.positionMs > 0L) {
            position = previous.positionMs
        }
        val playingNow = c.isPlaying ||
            (c.playWhenReady && c.playbackState == Player.STATE_BUFFERING)
        _uiState.update {
            it.copy(
                current = current,
                isPlaying = playingNow,
                positionMs = position,
                durationMs = duration,
                shuffle = c.shuffleModeEnabled,
                repeatMode = c.repeatMode,
            )
        }
        if (current != null && current.id != lastLyricsTrackId) {
            lastLyricsTrackId = current.id
            loadLyrics(current)
        }
        // 播放开始/暂停时让出或恢复启动自动扫描，避免扫描和音频读取同时抢占存储。
        if (playingNow) {
            if (!wasPlayingForScan) {
                wasPlayingForScan = true
                yieldAutoScanForPlayback()
            }
        } else if (wasPlayingForScan) {
            wasPlayingForScan = false
            resumeAutoScanIfDeferred()
        }
        if (previousTrack?.id != current?.id && current != null) {
            persistPlaybackIfNeeded(force = true)
        }
        // 在线队列播放期间尽早预热下一首，避免等当前曲目结束才开始解析。
        if (playingNow) prefetchNextOnline()
    }

    private fun forceCompatFlac(): Boolean =
        _audioSettings.value.core == PlaybackCore.COMPAT

    private fun mediaItems(queue: List<Track>): List<MediaItem> = queue.map { mediaItemFor(it) }

    private fun mediaItemFor(track: Track, wavOverride: File? = null): MediaItem {
        val wav = wavOverride ?: AudioCompat.cachedWav(getApplication(), track, forceCompatFlac())
        val uri = if (wav != null) Uri.fromFile(wav) else playbackUri(track)
        // 悬浮歌词由 PlaybackService 独立驱动，需要从 MediaItem 还原足够的曲目信息。
        val extras = Bundle().apply {
            putString("lyricsUri", track.lyricsUri)
            putString("coverUri", track.coverUri)
            putString("path", track.path)
            putString("sourceName", track.sourceName)
            putLong("durationMs", track.durationMs)
            putLong("albumId", track.albumId)
            putBoolean("isOnline", track.isOnline)
        }
        return MediaItem.Builder()
            .setMediaId(track.id.toString())
            .setUri(uri)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(track.title)
                    .setArtist(track.artist)
                    .setAlbumTitle(track.album)
                    .setExtras(extras)
                    .build()
            )
            .build()
    }

    /** 本地曲目直接构造文件 URI，避免为整个播放队列逐首做磁盘 stat 阻塞主线程。 */
    private fun playbackUri(track: Track): Uri {
        if (track.isOnline) return track.uri
        val path = track.path
        if (!path.isNullOrBlank()) return Uri.fromFile(File(path))
        return track.uri
    }

    /**
     * 统一入口：当前歌曲若在老系统上需要 FLAC 软件解码，先转成 WAV 缓存再设置队列，
     * 避免把会卡在缓冲的原始 FLAC 直接交给平台解码器。
     */
    private fun startQueuePrepared(
        c: MediaController?,
        pending: PendingPlay,
        autoPlay: Boolean,
    ) {
        val queue = pending.queue
        if (queue.isEmpty()) return
        val index = pending.index.coerceIn(0, queue.lastIndex)
        val track = queue[index]
        if (needsOnlineResolve(track)) {
            startOnlineQueueResolve(c, pending, autoPlay)
            return
        }
        onlineResolveJob?.cancel()
        onlineResolveGeneration++
        suppressControllerSync = false
        val app = getApplication<Application>()
        val needsDecode = AudioCompat.requiresSoftwareDecode(track, forceCompatFlac()) &&
            AudioCompat.cachedWav(app, track, forceCompatFlac()) == null
        if (!needsDecode) {
            if (c != null && c.isConnected) {
                startQueueOnController(c, pending, autoPlay)
            } else {
                pendingPlay = pending
                connectFailures = 0
                if (c == null || !connecting) connect()
            }
            return
        }

        decodeJob?.cancel()
        val generation = ++decodeGeneration
        restoreGuardTrackId = null
        lastPersistTrackId = null
        _uiState.update {
            it.copy(
                queue = queue,
                current = track,
                isPlaying = autoPlay,
                positionMs = pending.startPositionMs.coerceAtLeast(0L),
                durationMs = track.durationMs,
                preparingFlac = true,
                preparingLabel = AudioCompat.decodeLabel(track),
            )
        }
        if (lastLyricsTrackId != track.id) {
            lastLyricsTrackId = track.id
            loadLyrics(track)
        }
        if (c != null && c.isConnected) {
            runCatching {
                c.pause()
                c.clearMediaItems()
            }
        }
        pendingPlay = null
        decodeJob = viewModelScope.launch {
            val wav = try {
                withContext(Dispatchers.IO) { AudioCompat.ensureWav(app, track, forceCompatFlac()) }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Throwable) {
                null
            }
            if (generation != decodeGeneration) return@launch
            if (_uiState.value.current?.id != track.id) return@launch
            if (wav == null) {
                _uiState.update { it.copy(isPlaying = false, preparingFlac = false, preparingLabel = "") }
                notifyDecodeFailed(track)
                return@launch
            }
            _uiState.update { it.copy(preparingFlac = false, preparingLabel = "") }
            val latestQueue = _uiState.value.queue.ifEmpty { pending.queue }
            val latestIndex = latestQueue.indexOfFirst { it.id == track.id }
                .takeIf { it >= 0 } ?: pending.index.coerceIn(0, latestQueue.lastIndex)
            val latestPending = pending.copy(queue = latestQueue, index = latestIndex)
            val live = controller
            if (live != null && live.isConnected) {
                startQueueOnController(live, latestPending, autoPlay)
            } else {
                pendingPlay = latestPending
                connectFailures = 0
                if (live == null || !connecting) connect()
            }
            persistPlaybackIfNeeded(force = true)
        }
    }

    /** 自动切到下一首或用户点上一首/下一首后，如果新曲目是未缓存的 FLAC，暂停后异步转码并替换当前媒体项。 */
    private fun maybePrepareTransitionedFlac(preservePosition: Boolean = false) {
        val c = controller ?: return
        if (!c.isConnected) return
        val media = c.currentMediaItem ?: return
        if (AudioCompat.isWavUri(media.localConfiguration?.uri)) return
        val id = media.mediaId.toLongOrNull() ?: return
        val track = _uiState.value.queue.firstOrNull { it.id == id } ?: return
        if (!AudioCompat.requiresSoftwareDecode(track, forceCompatFlac())) return
        val app = getApplication<Application>()
        val existing = AudioCompat.cachedWav(app, track, forceCompatFlac())
        val resumePosition = if (preservePosition) c.currentPosition.coerceAtLeast(0L) else 0L
        if (existing != null) {
            // 缓存已存在但媒体项仍是旧 URI 时，直接替换为 WAV，并从原进度继续。
            val idx = c.currentMediaItemIndex
            if (idx >= 0) {
                runCatching {
                    c.replaceMediaItem(idx, mediaItemFor(track, existing))
                    c.prepare()
                    c.seekTo(idx, resumePosition)
                }
            }
            return
        }
        val autoPlay = c.playWhenReady
        val queue = _uiState.value.queue.ifEmpty { listOf(track) }
        decodeJob?.cancel()
        val generation = ++decodeGeneration
        runCatching { c.pause() }
        lastPersistTrackId = null
        _uiState.update {
            it.copy(
                queue = queue,
                current = track,
                isPlaying = autoPlay,
                positionMs = resumePosition,
                durationMs = track.durationMs,
                preparingFlac = true,
                preparingLabel = AudioCompat.decodeLabel(track),
            )
        }
        decodeJob = viewModelScope.launch {
            val wav = try {
                withContext(Dispatchers.IO) { AudioCompat.ensureWav(app, track, forceCompatFlac()) }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Throwable) {
                null
            }
            if (generation != decodeGeneration) return@launch
            if (wav == null) {
                if (_uiState.value.current?.id == track.id) {
                    _uiState.update { it.copy(isPlaying = false, preparingFlac = false, preparingLabel = "") }
                    notifyDecodeFailed(track)
                }
                return@launch
            }
            val live = controller
            if (live == null || !live.isConnected) return@launch
            if (live.currentMediaItem?.mediaId != track.id.toString()) return@launch
            val idx = live.currentMediaItemIndex
            if (idx < 0) return@launch
            runCatching {
                live.replaceMediaItem(idx, mediaItemFor(track, wav))
                live.prepare()
                live.seekTo(idx, resumePosition)
                if (autoPlay) live.play() else live.pause()
            }
            if (_uiState.value.current?.id == track.id) {
                _uiState.update { it.copy(isPlaying = autoPlay, preparingFlac = false, preparingLabel = "") }
            }
        }
    }

    private fun startQueueOnController(
        c: MediaController,
        pending: PendingPlay,
        autoPlay: Boolean,
    ) {
        val queue = pending.queue
        val index = pending.index.coerceIn(0, queue.lastIndex)
        val track = queue[index]
        val startPosition = pending.startPositionMs.coerceAtLeast(0L)
        try {
            suppressControllerSync = false
            c.setMediaItems(mediaItems(queue), index, startPosition)
            c.prepare()
            if (autoPlay) {
                c.play()
                restoreGuardTrackId = null
                _uiState.update {
                    it.copy(
                        queue = queue,
                        current = track,
                        isPlaying = true,
                        positionMs = startPosition,
                        durationMs = track.durationMs,
                        preparingFlac = false,
                        preparingLabel = "",
                    )
                }
            } else {
                c.playWhenReady = false
                c.pause()
                restoreGuardTrackId = track.id
                restoreGuardUntilMs = SystemClock.elapsedRealtime() + 2500L
                _uiState.update {
                    it.copy(
                        queue = queue,
                        current = track,
                        isPlaying = false,
                        positionMs = startPosition,
                        durationMs = track.durationMs,
                        preparingFlac = false,
                        preparingLabel = "",
                    )
                }
            }
            if (autoPlay) prefetchNextOnline()
        } catch (_: Throwable) {
            // 控制器刚好断开时保留待播请求，重新连接后继续播放，不要求用户再点一次播放键。
            pendingPlay = pending
            reconnectController(c)
        }
    }

    /* ----------------------------- 在线源播放 ----------------------------- */

    private fun needsOnlineResolve(track: Track): Boolean =
        track.isOnline && !track.sourceId.isNullOrBlank() && track.uri.scheme?.startsWith("http") != true

    /** 点击在线歌曲时先走源解析真实地址，再交给统一队列准备流程。 */
    private fun startOnlineQueueResolve(
        c: MediaController?,
        pending: PendingPlay,
        autoPlay: Boolean,
    ) {
        val queue = pending.queue
        val index = pending.index.coerceIn(0, queue.lastIndex)
        val track = queue[index]
        onlineResolveJob?.cancel()
        val generation = ++onlineResolveGeneration
        suppressControllerSync = true
        restoreGuardTrackId = null
        lastPersistTrackId = null
        _uiState.update {
            it.copy(
                queue = queue,
                current = track,
                isPlaying = autoPlay,
                positionMs = pending.startPositionMs.coerceAtLeast(0L),
                durationMs = track.durationMs,
                preparingFlac = true,
                preparingLabel = "正在解析在线音乐源…",
            )
        }
        if (lastLyricsTrackId != track.id) {
            lastLyricsTrackId = track.id
            loadLyrics(track)
        }
        if (c != null && c.isConnected) {
            runCatching {
                c.pause()
                c.clearMediaItems()
            }
        }
        pendingPlay = null
        val app = getApplication<Application>()
        onlineResolveJob = viewModelScope.launch {
            val result = try {
                withContext(Dispatchers.IO) { sourceManager.resolveMusicUrl(track) }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Throwable) {
                Result.failure(e)
            }
            if (generation != onlineResolveGeneration) return@launch
            val url = result.getOrNull()
            if (url.isNullOrBlank()) {
                suppressControllerSync = false
                val reason = result.exceptionOrNull()?.toSourceMessage("播放地址解析失败") ?: "播放地址解析失败"
                if (_uiState.value.current?.id == track.id) {
                    _uiState.update { it.copy(isPlaying = false, preparingFlac = false, preparingLabel = "") }
                }
                Toast.makeText(app, "播放地址解析失败：$reason", Toast.LENGTH_LONG).show()
                return@launch
            }
            suppressControllerSync = false
            val resolved = track.copy(uri = Uri.parse(url))
            val latestQueue = _uiState.value.queue
                .ifEmpty { pending.queue }
                .map { if (it.id == track.id) resolved else it }
            val latestIndex = latestQueue.indexOfFirst { it.id == track.id }
                .takeIf { it >= 0 } ?: index.coerceIn(0, latestQueue.lastIndex)
            _uiState.update {
                it.copy(
                    queue = latestQueue,
                    current = resolved,
                    preparingFlac = false,
                    preparingLabel = "",
                )
            }
            val latestPending = pending.copy(queue = latestQueue, index = latestIndex)
            val live = controller
            if (live != null && live.isConnected) {
                startQueuePrepared(live, latestPending, autoPlay)
            } else {
                pendingPlay = latestPending
                connectFailures = 0
                if (live == null || !connecting) connect()
            }
        }
    }

    /** 队列自动切到下一首在线歌曲时按需解析地址并替换当前媒体项。 */
    private fun maybePrepareTransitionedOnline(
        preservePosition: Boolean = false,
        autoPlayOverride: Boolean? = null,
    ) {
        val c = controller ?: return
        if (!c.isConnected) return
        val media = c.currentMediaItem ?: return
        val id = media.mediaId.toLongOrNull() ?: return
        val track = _uiState.value.queue.firstOrNull { it.id == id } ?: return
        if (!needsOnlineResolve(track)) return
        val idx = c.currentMediaItemIndex
        if (idx < 0) return
        val autoPlay = autoPlayOverride ?: c.playWhenReady
        val resumePosition = if (preservePosition) c.currentPosition.coerceAtLeast(0L) else 0L
        onlineResolveJob?.cancel()
        val generation = ++onlineResolveGeneration
        suppressControllerSync = true
        runCatching { c.pause() }
        lastPersistTrackId = null
        _uiState.update {
            it.copy(
                current = track,
                isPlaying = autoPlay,
                positionMs = resumePosition,
                durationMs = track.durationMs,
                preparingFlac = true,
                preparingLabel = "正在解析在线音乐源…",
            )
        }
        if (lastLyricsTrackId != track.id) {
            lastLyricsTrackId = track.id
            loadLyrics(track)
        }
        val app = getApplication<Application>()
        onlineResolveJob = viewModelScope.launch {
            val result = try {
                withContext(Dispatchers.IO) { sourceManager.resolveMusicUrl(track) }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Throwable) {
                Result.failure(e)
            }
            if (generation != onlineResolveGeneration) return@launch
            val url = result.getOrNull()
            if (url.isNullOrBlank()) {
                suppressControllerSync = false
                val reason = result.exceptionOrNull()?.toSourceMessage("播放地址解析失败") ?: "播放地址解析失败"
                if (_uiState.value.current?.id == track.id) {
                    _uiState.update { it.copy(isPlaying = false, preparingFlac = false, preparingLabel = "") }
                }
                Toast.makeText(app, "播放地址解析失败：$reason", Toast.LENGTH_LONG).show()
                return@launch
            }
            val resolved = track.copy(uri = Uri.parse(url))
            val live = controller
            if (live == null || !live.isConnected) {
                suppressControllerSync = false
                return@launch
            }
            val latestQueue = _uiState.value.queue.map { if (it.id == track.id) resolved else it }
            val newIndex = latestQueue.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
            _uiState.update {
                it.copy(
                    queue = latestQueue,
                    current = resolved,
                    preparingFlac = false,
                    preparingLabel = "",
                )
            }
            runCatching {
                live.replaceMediaItem(newIndex, mediaItemFor(resolved))
                live.prepare()
                live.seekTo(newIndex, resumePosition)
                if (autoPlay) live.play() else live.pause()
            }
            suppressControllerSync = false
            syncFromController()
            prefetchNextOnline()
        }
    }

    /**
     * 在线队列预热：当前歌曲播放时提前解析下一首的真实地址并替换队列中的占位媒体项，
     * 这样当前曲目结束后 ExoPlayer 能直接衔接到有效的 http 地址，不会卡在 moyin-source:// 占位 URI 上。
     */
    private fun prefetchNextOnline() {
        val state = _uiState.value
        val queue = state.queue
        val current = state.current ?: return
        if (needsOnlineResolve(current)) return
        val idx = queue.indexOfFirst { it.id == current.id }
        if (idx < 0) return
        val nextIdx = idx + 1
        if (nextIdx > queue.lastIndex) return
        val next = queue[nextIdx]
        if (!needsOnlineResolve(next)) return
        val live = controller ?: return
        if (!live.isConnected || live.mediaItemCount != queue.size) return
        if (onlinePrefetchJob?.isActive == true &&
            onlinePrefetchTargetId == next.id &&
            onlinePrefetchTargetUri == next.uri.toString()
        ) return
        onlinePrefetchJob?.cancel()
        onlinePrefetchTargetId = next.id
        onlinePrefetchTargetUri = next.uri.toString()
        val generation = ++onlinePrefetchGeneration
        onlinePrefetchJob = viewModelScope.launch {
            val result = try {
                withContext(Dispatchers.IO) { sourceManager.resolveMusicUrl(next) }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Throwable) {
                Result.failure(e)
            }
            if (generation != onlinePrefetchGeneration) return@launch
            val url = result.getOrNull().orEmpty()
            if (url.isBlank()) return@launch
            val latest = _uiState.value
            val latestIdx = latest.queue.indexOfFirst { it.id == next.id }
            if (latestIdx != nextIdx) return@launch
            val pendingTrack = latest.queue.getOrNull(latestIdx) ?: return@launch
            if (!needsOnlineResolve(pendingTrack) || pendingTrack.uri.toString() != next.uri.toString()) return@launch
            val resolved = pendingTrack.copy(uri = Uri.parse(url))
            val updatedQueue = latest.queue.toMutableList().apply { set(latestIdx, resolved) }
            // 先清空任务标记，避免 replaceMediaItem 触发同步刷新时把自己当作旧任务取消。
            onlinePrefetchJob = null
            _uiState.update {
                if (it.queue.getOrNull(latestIdx)?.id == resolved.id) it.copy(queue = updatedQueue) else it
            }
            val c = controller
            if (c != null && c.isConnected && c.mediaItemCount == updatedQueue.size &&
                c.currentMediaItemIndex != nextIdx &&
                c.getMediaItemAt(nextIdx).mediaId == next.id.toString()
            ) {
                runCatching { c.replaceMediaItem(nextIdx, mediaItemFor(resolved)) }
            }
        }
    }

    /* ----------------------------- 歌词 ----------------------------- */

    private fun loadLyrics(track: Track, forceReload: Boolean = false) {
        val generation = ++lyricsGeneration
        lyricsJob?.cancel()
        val app = getApplication<Application>()
        if (!forceReload) {
            // 二次播放同一首歌：内存缓存直接命中，不闪“正在匹配歌词”，也不重复联网。
            val memory = LyricsRepository.cachedInMemory(track)
            if (!memory.isNullOrBlank()) {
                _lyrics.value = LrcParser.parse(memory)
                _lyricsLoading.value = false
                return
            }
            _lyrics.value = emptyList()
            _lyricsLoading.value = false
        } else {
            _lyricsLoading.value = true
        }
        lyricsJob = viewModelScope.launch {
            try {
                if (forceReload) {
                    if (track.isOnline) {
                        val raw = try {
                            withContext(Dispatchers.IO) {
                                val fromSource = sourceManager.fetchLyrics(track, force = true).orEmpty()
                                if (fromSource.isNotBlank()) {
                                    fromSource
                                } else {
                                    OnlineMediaRepository.refreshLyrics(app, track).raw
                                }
                            }
                        } catch (cancel: CancellationException) {
                            throw cancel
                        } catch (_: Throwable) {
                            ""
                        }
                        if (generation != lyricsGeneration) return@launch
                        if (raw.isNotBlank()) {
                            LyricsRepository.putMemory(track, raw)
                            _lyrics.value = LrcParser.parse(raw)
                            Toast.makeText(app, "已刷新在线歌词", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(app, "未找到该歌曲的在线歌词", Toast.LENGTH_SHORT).show()
                        }
                        return@launch
                    }
                    // 手动刷新：跳过缓存并切换到下一个在线歌词渠道；失败时保留原歌词。
                    val result = try {
                        withContext(Dispatchers.IO) { LyricsRepository.reloadOnline(app, track) }
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (_: Throwable) {
                        LyricsReloadResult("", null)
                    }
                    if (generation != lyricsGeneration) return@launch
                    if (result.raw.isNotBlank()) {
                        _lyrics.value = LrcParser.parse(result.raw)
                        Toast.makeText(
                            app,
                            "已切换歌词渠道：${result.channel?.label ?: "在线歌词"}",
                            Toast.LENGTH_SHORT,
                        ).show()
                    } else {
                        Toast.makeText(app, "未找到其他渠道歌词，请检查网络后重试", Toast.LENGTH_SHORT).show()
                    }
                    return@launch
                }
                // 先只查本机缓存（含上次在线匹配结果 / 自定义源缓存）；有缓存就直接显示，不进入加载态。
                val cached = try {
                    withContext(Dispatchers.IO) { LyricsRepository.loadCachedOnly(app, track) }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Throwable) {
                    ""
                }
                if (generation != lyricsGeneration) return@launch
                if (cached.isNotBlank()) {
                    _lyrics.value = LrcParser.parse(cached)
                    if (track.isOnline) fetchOnlineCover(track)
                    return@launch
                }
                _lyricsLoading.value = true
                val raw = try {
                    withContext(Dispatchers.IO) {
                        if (track.isOnline) {
                            val fromSource = sourceManager.fetchLyrics(track).orEmpty()
                            if (fromSource.isNotBlank()) {
                                fromSource
                            } else {
                                OnlineMediaRepository.fetchLyrics(app, track).orEmpty()
                            }
                        } else {
                            LyricsRepository.loadForTrack(app, track)
                        }
                    }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Throwable) {
                    ""
                }
                if (generation != lyricsGeneration) return@launch
                if (track.isOnline && raw.isNotBlank()) LyricsRepository.putMemory(track, raw)
                _lyrics.value = LrcParser.parse(raw)
                if (track.isOnline) fetchOnlineCover(track)
            } finally {
                if (generation == lyricsGeneration) _lyricsLoading.value = false
            }
        }
    }

    private fun fetchOnlineCover(track: Track) {
        if (!track.isOnline) return
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { sourceManager.fetchCover(track) }
        }
    }

    /** 播放页刷新按钮：重新联网并切换到下一个歌词渠道（LRCLIB ↔ 网易云音乐）；在线源重新向源请求。 */
    fun reloadLyrics() {
        val track = _uiState.value.current ?: return
        if (_lyricsLoading.value) return
        loadLyrics(track, forceReload = true)
    }

    /* ----------------------------- 资料库与文件夹 ----------------------------- */

    /**
     * 启动阶段延后执行的自动扫描：先让首屏和用户第一次点播顺利完成，
     * 且一旦开始播放就取消/暂缓扫描，避免 U 盘/存储 IO 与音频读取互相抢占造成卡顿。
     */
    fun scheduleStartupScan(delayMs: Long = 1800L) {
        startupScanJob?.cancel()
        startupScanJob = viewModelScope.launch {
            delay(delayMs)
            startupScanJob = null
            if (isPlaybackActive()) {
                autoScanDeferredForPlayback = true
                return@launch
            }
            scanLibraryInternal(announceFolderUri = null, auto = true)
        }
    }

    private fun isPlaybackActive(): Boolean {
        val state = _uiState.value
        if (state.isPlaying) return true
        val c = controller
        return c != null && c.isConnected &&
            (c.playWhenReady || c.playbackState == Player.STATE_BUFFERING)
    }

    private fun yieldAutoScanForPlayback() {
        val hadPendingStartupScan = startupScanJob?.isActive == true
        startupScanJob?.cancel()
        startupScanJob = null
        var cancelledAutoScan = false
        if (activeScanIsAuto && scanJob?.isActive == true) {
            // scanGeneration 递增让 finally 不再覆盖新状态，取消异常由扫描内部感知后停止继续遍历文件。
            scanGeneration++
            scanJob?.cancel()
            scanJob = null
            activeScanIsAuto = false
            _isScanning.value = false
            cancelledAutoScan = true
        }
        if (hadPendingStartupScan || cancelledAutoScan) {
            autoScanDeferredForPlayback = true
            wasPlayingForScan = true
        }
    }

    private fun resumeAutoScanIfDeferred() {
        if (!autoScanDeferredForPlayback || isPlaybackActive()) return
        autoScanDeferredForPlayback = false
        scheduleStartupScan(delayMs = 1200L)
    }

    /**
     * 同时刷新 MediaStore 与用户选择的 SAF 文件夹。
     * @param announceFolderUri 若本次由“选择文件夹”触发，扫描完成后自动切到该文件夹并提示结果。
     */
    fun scanLibrary(announceFolderUri: String? = null) {
        scanLibraryInternal(announceFolderUri, auto = false)
    }

    private fun scanLibraryInternal(announceFolderUri: String?, auto: Boolean) {
        if (auto) {
            if (isPlaybackActive()) {
                autoScanDeferredForPlayback = true
                return
            }
        } else {
            // 用户手动刷新优先：取消待执行的启动扫描，并接管正在进行的自动扫描。
            startupScanJob?.cancel()
            startupScanJob = null
            autoScanDeferredForPlayback = false
        }
        // 启动时 ViewModel 与界面可能同时触发刷新，已有扫描在跑时不重复取消重启。
        if (announceFolderUri == null && _isScanning.value && scanJob?.isActive == true) {
            if (auto) return
            if (!activeScanIsAuto) return
        }
        val generation = ++scanGeneration
        scanJob?.cancel()
        activeScanIsAuto = auto
        _isScanning.value = true
        scanJob = viewModelScope.launch {
            try {
                val app = getApplication<Application>()
                val folderUris = _folders.value
                val canScanLocal = hasAudioPermission(app)
                val localTracks = if (canScanLocal) {
                    try {
                        libraryRepository.scanLocal()
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (_: Throwable) {
                        emptyList()
                    }
                } else {
                    emptyList()
                }
                if (generation != scanGeneration) return@launch
                // 没有存储权限且没有 SAF 文件夹时不要用空结果覆盖已展示的缓存曲库。
                if (!canScanLocal && folderUris.isEmpty()) return@launch

                val folderScans = ArrayList<LibraryRepository.FolderScan>(folderUris.size)
                for (raw in folderUris) {
                    currentCoroutineContext().ensureActive()
                    if (generation != scanGeneration) return@launch
                    val uri = runCatching { Uri.parse(raw) }.getOrNull()
                    val scan = if (uri == null) {
                        LibraryRepository.FolderScan(raw, "已选文件夹", emptyList(), failed = true)
                    } else {
                        try {
                            libraryRepository.scanFolder(uri)
                        } catch (cancel: CancellationException) {
                            throw cancel
                        } catch (_: Throwable) {
                            LibraryRepository.FolderScan(raw, "已选文件夹", emptyList(), failed = true)
                        }
                    }
                    folderScans.add(scan)
                }
                if (generation != scanGeneration) return@launch

                val (merged, collections) = withContext(Dispatchers.Default) {
                    val folderTracks = folderScans.flatMap { it.tracks }
                    val mergedTracks = mergeTracks(localTracks, folderTracks)
                    val folderCollections = folderScans
                        .filter { !it.failed && it.tracks.isNotEmpty() }
                        .map { FolderCollection(uri = it.uri, name = it.displayName, tracks = it.tracks) }
                    mergedTracks to folderCollections
                }
                if (generation != scanGeneration) return@launch
                _tracks.value = merged
                reconcilePlaybackMetadata(merged)
                // 后台写入快照文件，不阻塞当前界面刷新。
                try {
                    libraryRepository.saveCachedLibrary(merged)
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Throwable) {
                }
                _folderSummary.value = FolderSummary(
                    folderCount = folderUris.size,
                    trackCount = merged.count { it.id < 0L },
                    folderNames = folderScans.map { it.displayName },
                )
                _folderCollections.value = collections

                val currentFilter = _libraryFilter.value
                if (LibraryFilters.folderUri(currentFilter) != null &&
                    collections.none { LibraryFilters.folder(it.uri) == currentFilter }
                ) {
                    _libraryFilter.value = LibraryFilters.ALL
                } else if (currentFilter == LibraryFilters.LOCAL && merged.none { it.id >= 0L }) {
                    _libraryFilter.value = LibraryFilters.ALL
                }

                if (announceFolderUri != null) {
                    val target = normalizeUri(announceFolderUri)
                    val scan = folderScans.firstOrNull { normalizeUri(it.uri) == target }
                        ?: folderScans.lastOrNull()
                    _folderNotice.value = when {
                        scan == null -> null
                        scan.failed -> "无法读取「${scan.displayName}」文件夹，请检查权限或重新选择"
                        scan.tracks.isEmpty() -> "「${scan.displayName}」中没有找到支持的音频文件"
                        else -> "已选择「${scan.displayName}」，发现 ${scan.tracks.size} 首歌曲"
                    }
                    if (scan != null && !scan.failed && scan.tracks.isNotEmpty()) {
                        _libraryFilter.value = LibraryFilters.folder(scan.uri)
                    }
                } else if (folderScans.any { it.failed }) {
                    _folderNotice.value = "部分已选文件夹无法读取，请检查 U 盘连接或重新选择文件夹"
                }
            } finally {
                if (generation == scanGeneration) {
                    _isScanning.value = false
                    activeScanIsAuto = false
                }
            }
        }
    }

    /**
     * 把一首本地歌曲从应用列表中移除：只记录隐藏标识并同步内存/缓存，不删除本地音频文件。
     * 重新扫描也不会再加回列表。
     */
    fun removeTrackFromLibrary(track: Track) {
        runCatching { libraryRepository.hideTrack(track) }
        val removedKey = libraryRepository.libraryKey(track)
        fun kept(list: List<Track>) = list.filterNot { libraryRepository.libraryKey(it) == removedKey }
        val remaining = kept(_tracks.value)
        _tracks.value = remaining
        val remainingFolders = _folderCollections.value.mapNotNull { folder ->
            val tracks = kept(folder.tracks)
            if (tracks.isEmpty()) null else folder.copy(tracks = tracks)
        }
        _folderCollections.value = remainingFolders
        _folderSummary.value = _folderSummary.value.copy(
            trackCount = remaining.count { it.id < 0L },
        )
        val currentFilter = _libraryFilter.value
        if (LibraryFilters.folderUri(currentFilter) != null &&
            remainingFolders.none { LibraryFilters.folder(it.uri) == currentFilter }
        ) {
            _libraryFilter.value = LibraryFilters.ALL
        }
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { libraryRepository.saveCachedLibrary(remaining) }
        }
    }

    /**
     * 关闭歌曲页的来源分类（全部 / 本地 / 指定文件夹）。只从列表隐藏并更新来源设置，
     * 不会删除任何本地音频文件；已关闭来源的曲目重新扫描也不会再显示。
     */
    fun closeLibrarySource(key: String) {
        when {
            key == LibraryFilters.ALL -> closeAllLibrarySources()
            key == LibraryFilters.LOCAL -> closeLocalLibrarySource()
            else -> LibraryFilters.folderUri(key)?.let { removeMusicFolderSource(it) }
        }
    }

    private fun closeLocalLibrarySource() {
        val current = _tracks.value
        val local = current.filter { it.id >= 0L }
        if (local.isEmpty()) return
        runCatching { libraryRepository.hideTracks(local) }
        val localIds = local.map { it.id }.toSet()
        val remaining = current.filterNot { it.id in localIds }
        _tracks.value = remaining
        _folderSummary.value = _folderSummary.value.copy(trackCount = remaining.count { it.id < 0L })
        if (_libraryFilter.value == LibraryFilters.LOCAL) _libraryFilter.value = LibraryFilters.ALL
        _folderNotice.value = "已关闭本地歌曲列表（${local.size} 首），未删除本地音乐文件"
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { libraryRepository.saveCachedLibrary(remaining) }
        }
    }

    private fun removeMusicFolderSource(rawUri: String) {
        val target = normalizeUri(rawUri)
        val matchedRaw = _folders.value.firstOrNull { normalizeUri(it) == target } ?: rawUri
        val collection = _folderCollections.value.firstOrNull { normalizeUri(it.uri) == target }
        val folderName = collection?.name ?: "已选文件夹"
        val removedCount = collection?.tracks?.size ?: 0
        runCatching {
            getApplication<Application>().contentResolver.releasePersistableUriPermission(
                Uri.parse(matchedRaw),
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
        viewModelScope.launch {
            runCatching { settingsRepository.removeMusicFolder(matchedRaw) }
        }
        val updatedFolders = _folders.value.filterNot { normalizeUri(it) == target }
        _folders.value = updatedFolders
        val removedIds = collection?.tracks?.map { it.id }?.toSet().orEmpty()
        val remainingCollections = _folderCollections.value.filterNot { normalizeUri(it.uri) == target }
        val remaining = _tracks.value.filterNot { it.id in removedIds }
        _folderCollections.value = remainingCollections
        _tracks.value = remaining
        _folderSummary.value = FolderSummary(
            folderCount = updatedFolders.size,
            trackCount = remaining.count { it.id < 0L },
            folderNames = remainingCollections.map { it.name },
        )
        if (LibraryFilters.folderUri(_libraryFilter.value)?.let { normalizeUri(it) == target } == true) {
            _libraryFilter.value = LibraryFilters.ALL
        }
        _folderNotice.value = "已关闭文件夹「$folderName」（$removedCount 首），未删除本地音乐文件"
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { libraryRepository.saveCachedLibrary(remaining) }
        }
    }

    private fun closeAllLibrarySources() {
        val current = _tracks.value
        if (current.isEmpty()) return
        val local = current.filter { it.id >= 0L }
        val folderTracks = current.filter { it.id < 0L }
        runCatching { libraryRepository.hideTracks(local) }
        val resolver = getApplication<Application>().contentResolver
        _folders.value.forEach { raw ->
            runCatching {
                resolver.releasePersistableUriPermission(
                    Uri.parse(raw),
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
        }
        viewModelScope.launch {
            runCatching { settingsRepository.clearMusicFolders() }
            runCatching { libraryRepository.saveCachedLibrary(emptyList()) }
        }
        _folders.value = emptyList()
        _folderCollections.value = emptyList()
        _folderSummary.value = FolderSummary()
        _tracks.value = emptyList()
        _libraryFilter.value = LibraryFilters.ALL
        _folderNotice.value = "已关闭全部歌曲列表（${local.size + folderTracks.size} 首），未删除本地音乐文件"
    }

    /** 扫描拿到最新标题/歌手后，刷新恢复出来的播放队列，避免旧快照里残留“未知歌手”。 */
    private fun reconcilePlaybackMetadata(library: List<Track>) {
        if (library.isEmpty()) return
        val byUri = library.associateBy { it.uri.toString() }
        val state = _uiState.value
        if (state.queue.isEmpty()) return
        var changed = false
        val updatedQueue = state.queue.map { old ->
            val fresh = byUri[old.uri.toString()]
            if (fresh != null && fresh != old) {
                changed = true
                fresh
            } else {
                old
            }
        }
        if (!changed) return
        val current = state.current?.let { cur ->
            updatedQueue.firstOrNull { it.id == cur.id && it.uri == cur.uri }
                ?: updatedQueue.getOrNull(updatedQueue.indexOfFirst { it.uri == cur.uri })
                ?: cur
        }
        _uiState.update { it.copy(queue = updatedQueue, current = current) }
    }

    /** 当前可直接用于 SAF 浏览的文档树（最近选择/授权过的文件夹）。 */
    fun primaryFolderTree(): String? = _folders.value.lastOrNull()

    /** 记录系统文件夹选择器授予的文档树；不立即递归扫描，交给应用内文件夹浏览器按需加载。 */
    fun registerFolderTree(uri: Uri) {
        viewModelScope.launch {
            val raw = uri.toString()
            runCatching { settingsRepository.addMusicFolder(raw) }
            _folders.value = (_folders.value + raw).distinct()
            _folderNotice.value = "已获得文件夹读取权限，进入后可直接点选歌曲播放"
        }
    }

    suspend fun listFolderDirectory(treeUri: Uri, docId: String): LibraryRepository.FolderListing =
        withContext(Dispatchers.IO) { libraryRepository.listDirectory(treeUri, docId) }

    /* ----------------------------- 本地文件浏览器（U 盘直读） ----------------------------- */

    suspend fun localStorageRoots(): List<LibraryRepository.StorageRoot> =
        withContext(Dispatchers.IO) { runCatching { libraryRepository.localStorageRoots() }.getOrDefault(emptyList()) }

    suspend fun listLocalDirectory(dirPath: String): LibraryRepository.LocalFolderListing? =
        withContext(Dispatchers.IO) { runCatching { libraryRepository.listLocalDirectory(dirPath) }.getOrNull() }

    private var warmDirectoryJob: Job? = null

    /** 进入目录后预读该目录歌曲元数据，点击歌名时即可快速起播。 */
    fun warmLocalDirectory(dirPath: String, folderName: String) {
        warmDirectoryJob?.cancel()
        warmDirectoryJob = viewModelScope.launch {
            runCatching { libraryRepository.scanLocalDirectory(dirPath, folderName) }
        }
    }

    /** 点击本地歌曲文件名：立即关闭浏览器并异步加载该目录歌曲，从点击曲目起播。 */
    fun playLocalFolderAudio(dirPath: String, clickedPath: String, folderName: String) {
        viewModelScope.launch {
            val tracks = withContext(Dispatchers.IO) {
                runCatching { libraryRepository.scanLocalDirectory(dirPath, folderName) }.getOrDefault(emptyList())
            }
            if (tracks.isEmpty()) {
                _folderNotice.value = "「$folderName」中没有找到可播放的音频文件"
                return@launch
            }
            val index = tracks.indexOfFirst { it.path == clickedPath }.let { if (it >= 0) it else 0 }
            playQueue(tracks, index)
            _folderNotice.value = "已载入「$folderName」，共 ${tracks.size} 首歌曲"
        }
    }

    /** SAF 回退路径：点文件名后立即跳转播放页，扫描与起播在后台完成。 */
    fun playFolderAudioAsync(treeUri: Uri, dirDocId: String, folderName: String, clickedUri: String) {
        viewModelScope.launch {
            playFolderAudio(treeUri, dirDocId, folderName, clickedUri)
        }
    }

    /**
     * 文件夹浏览器里点中某首歌：只扫描当前目录的音乐，作为全新播放队列并从该曲开始播放。
     * @return 成功找到可播放音频时返回 true。
     */
    suspend fun playFolderAudio(
        treeUri: Uri,
        dirDocId: String,
        folderName: String,
        clickedUri: String,
    ): Boolean {
        val tracks = withContext(Dispatchers.IO) {
            runCatching { libraryRepository.scanDirectory(treeUri, dirDocId, folderName) }.getOrDefault(emptyList())
        }
        if (tracks.isEmpty()) {
            _folderNotice.value = "「$folderName」中没有找到可播放的音频文件"
            return false
        }
        val index = tracks.indexOfFirst { it.uri.toString() == clickedUri }.let { if (it >= 0) it else 0 }
        playQueue(tracks, index)
        _folderNotice.value = "已载入「$folderName」文件夹，共 ${tracks.size} 首歌曲"
        return true
    }

    private fun normalizeUri(raw: String): String =
        runCatching { Uri.parse(raw).toString().trimEnd('/') }.getOrDefault(raw.trimEnd('/'))

    /** 持久化用户刚选择的文件夹，并自动进入该文件夹视图。 */
    fun addMusicFolder(uri: Uri) {
        viewModelScope.launch {
            val raw = uri.toString()
            runCatching { settingsRepository.addMusicFolder(raw) }
            val updated = (_folders.value + raw).distinct()
            _folders.value = updated
            // 先切到目标文件夹，扫描完成后列表就是该文件夹里的音乐，直接点歌即可播放。
            _libraryFilter.value = LibraryFilters.folder(raw)
            scanLibrary(announceFolderUri = raw)
        }
    }

    /** 移除已选择的全部文件夹；仅释放读取授权，不会删除用户文件。 */
    fun clearMusicFolders() {
        viewModelScope.launch {
            val old = _folders.value
            if (old.isEmpty()) return@launch
            val resolver = getApplication<Application>().contentResolver
            old.forEach { raw ->
                runCatching {
                    resolver.releasePersistableUriPermission(
                        Uri.parse(raw),
                        Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                }
            }
            runCatching { settingsRepository.clearMusicFolders() }
            _folders.value = emptyList()
            _folderCollections.value = emptyList()
            _libraryFilter.value = LibraryFilters.ALL
            _folderNotice.value = "已移除已选择的本地文件夹，未删除任何文件"
            scanLibrary()
        }
    }

    fun setLibraryFilter(key: String) {
        val valid = when {
            key == LibraryFilters.ALL || key == LibraryFilters.LOCAL -> true
            LibraryFilters.folderUri(key) != null ->
                _folderCollections.value.any { LibraryFilters.folder(it.uri) == key }
            else -> false
        }
        _libraryFilter.value = if (valid) key else LibraryFilters.ALL
    }

    fun notifyFolderPickerUnavailable() {
        _folderNotice.value = "无法打开系统文件夹选择器，请检查车机是否启用了文件管理组件"
    }

    fun dismissFolderNotice() {
        _folderNotice.value = null
    }

    private fun mergeTracks(local: List<Track>, folder: List<Track>): List<Track> {
        val out = ArrayList<Track>(local.size + folder.size)
        val seenUris = HashSet<String>()
        val signatures = HashSet<String>()
        for (track in local) {
            if (seenUris.add(track.uri.toString())) {
                out.add(track)
                signatures.add(trackSignature(track))
            }
        }
        for (track in folder) {
            if (!seenUris.add(track.uri.toString())) continue
            val sig = trackSignature(track)
            // 同一个文件既被 MediaStore 收录又被文件夹选择时只保留一条。
            if ((track.durationMs > 0L || track.title != "未知歌曲") && sig in signatures) continue
            out.add(track)
            signatures.add(sig)
        }
        return out
    }

    private fun trackSignature(track: Track): String =
        "${track.title.trim().lowercase()}|${track.artist.trim().lowercase()}|${track.durationMs / 1000L}"

    fun setSkin(id: String) {
        viewModelScope.launch {
            settingsRepository.setSkin(id)
        }
    }

    fun setFloatingLyricsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setFloatingLyricsEnabled(enabled)
        }
    }

    /** 倍速同时写入设置并立即下发到当前播放器，重启后由 PlaybackService 恢复。 */
    fun setPlaybackSpeed(speed: Float) {
        val safe = PlaybackOptions.normalizeSpeed(speed)
        _playbackSpeed.value = safe
        val c = controller
        if (c != null && c.isConnected) runCatching { c.setPlaybackSpeed(safe) }
        viewModelScope.launch { runCatching { settingsRepository.setPlaybackSpeed(safe) } }
    }

    /** 睡眠定时：0 表示关闭；服务端负责在结束前渐弱并在到点后暂停。 */
    fun setSleepTimerMinutes(minutes: Int) {
        val safe = if (PlaybackOptions.isSleepMinuteOption(minutes)) minutes else 0
        val endMs = PlaybackOptions.sleepTimerEnd(safe, System.currentTimeMillis())
        _sleepTimerMinutes.value = safe
        _sleepTimerEndMs.value = endMs
        viewModelScope.launch {
            runCatching {
                if (safe <= 0) settingsRepository.clearSleepTimer()
                else settingsRepository.saveSleepTimer(safe, endMs)
            }
        }
    }

    /* ----------------------------- 音效与内核 ----------------------------- */

    private fun applyAudioSettings(next: AudioSettings, debounceMs: Long = 0L) {
        val safe = next.normalized()
        _audioSettings.value = safe
        audioSaveJob?.cancel()
        audioSaveJob = viewModelScope.launch {
            if (debounceMs > 0L) delay(debounceMs)
            runCatching { settingsRepository.saveAudioSettings(_audioSettings.value) }
        }
    }

    fun setPlaybackCore(core: PlaybackCore) {
        val current = _audioSettings.value
        if (current.core == core) return
        applyAudioSettings(current.copy(core = core), debounceMs = 0L)
        // 切到兼容内核时，当前若正播 FLAC 则立即走 JMAC 转 WAV 并保持原进度恢复。
        if (core == PlaybackCore.COMPAT && audioSettingsLoaded) {
            viewModelScope.launch {
                delay(40L)
                maybePrepareTransitionedFlac(preservePosition = true)
            }
        }
    }

    fun setDspEnabled(enabled: Boolean) {
        applyAudioSettings(_audioSettings.value.copy(dspEnabled = enabled), debounceMs = 0L)
    }

    fun setEqEnabled(enabled: Boolean) {
        applyAudioSettings(_audioSettings.value.copy(eqEnabled = enabled))
    }

    fun setEqPreset(preset: EqPreset) {
        val current = _audioSettings.value
        val gains = if (preset == EqPreset.CUSTOM) current.bandGainsDb else preset.gainsDb
        applyAudioSettings(current.copy(eqPreset = preset, bandGainsDb = gains))
    }

    fun setEqBand(index: Int, gainDb: Float) {
        if (index !in 0 until AudioSettings.EQ_BAND_COUNT) return
        val current = _audioSettings.value
        val bands = current.bandGainsDb.toMutableList()
        if (index >= bands.size) return
        bands[index] = gainDb.coerceIn(AudioSettings.MIN_BAND_DB, AudioSettings.MAX_BAND_DB)
        applyAudioSettings(current.copy(eqPreset = EqPreset.CUSTOM, bandGainsDb = bands), debounceMs = 45L)
    }

    fun setBassBoost(value: Int) {
        applyAudioSettings(_audioSettings.value.copy(bassBoost = value.coerceIn(0, 100)), debounceMs = 60L)
    }

    fun setSurround(value: Int) {
        applyAudioSettings(_audioSettings.value.copy(surround = value.coerceIn(0, 100)), debounceMs = 60L)
    }

    fun setPreampDb(value: Float) {
        val safe = value.takeIf { it.isFinite() } ?: 0f
        applyAudioSettings(
            _audioSettings.value.copy(preampDb = safe.coerceIn(AudioSettings.MIN_PREAMP_DB, AudioSettings.MAX_PREAMP_DB)),
            debounceMs = 60L,
        )
    }

    fun setLimiterEnabled(enabled: Boolean) {
        applyAudioSettings(_audioSettings.value.copy(limiterEnabled = enabled), debounceMs = 0L)
    }


    private fun notifyDecodeFailed(track: Track) {
        val msg = if (ApeCompat.requiresSoftwareDecode(track)) {
            "APE 解码失败：当前仅支持 Monkey's Audio 3.93–3.99 编码"
        } else {
            "FLAC 解码失败，请尝试其他音频文件"
        }
        runCatching {
            Toast.makeText(getApplication(), msg, Toast.LENGTH_LONG).show()
        }
    }

    fun toggleSkin() {
        setSkin(Skin.fromId(_skinId.value).next().id)
    }

    /* ----------------------------- 播放控制 ----------------------------- */

    fun playQueue(list: List<Track>, startIndex: Int, startPositionMs: Long = 0L) {
        if (list.isEmpty()) return
        yieldAutoScanForPlayback()
        val queue = list.toList()
        val safeIndex = startIndex.coerceIn(0, queue.lastIndex)
        val track = queue[safeIndex]
        val startPosition = startPositionMs.coerceAtLeast(0L)
        _uiState.update {
            it.copy(
                queue = queue,
                current = track,
                isPlaying = true,
                positionMs = startPosition,
                durationMs = track.durationMs,
                preparingFlac = false,
                preparingLabel = "",
            )
        }
        restoreGuardTrackId = null
        lastPersistTrackId = null
        lastLyricsTrackId = track.id
        loadLyrics(track)
        val pending = PendingPlay(queue, safeIndex, startPosition, autoPlay = true)
        val c = controller
        if (c == null || !c.isConnected) {
            startQueuePrepared(c, pending, autoPlay = true)
            persistPlaybackIfNeeded(force = true)
            return
        }
        pendingPlay = null
        startQueuePrepared(c, pending, autoPlay = true)
        persistPlaybackIfNeeded(force = true)
    }

    fun playTrack(track: Track, queue: List<Track> = _tracks.value) {
        val list = if (queue.any { it.id == track.id }) queue else listOf(track)
        val index = list.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
        playQueue(list, index)
    }

    /** 从当前播放列表移除指定位置的歌曲（不删除本地文件）；移除正在播放的歌曲时自动切到下一首。 */
    fun removeQueueItem(index: Int) {
        val state = _uiState.value
        val queue = state.queue
        if (index !in queue.indices) return
        val removed = queue[index]
        val remaining = queue.toMutableList().apply { removeAt(index) }
        val c = controller

        if (remaining.isEmpty()) {
            runCatching {
                c?.pause()
                c?.clearMediaItems()
            }
            onlineResolveJob?.cancel()
            onlineResolveGeneration++
            _uiState.update {
                it.copy(
                    queue = emptyList(),
                    current = null,
                    isPlaying = false,
                    positionMs = 0L,
                    durationMs = 0L,
                    preparingFlac = false,
                    preparingLabel = "",
                )
            }
            lastLyricsTrackId = null
            lastPersistTrackId = null
            restoreGuardTrackId = null
            persistPlaybackIfNeeded(force = true)
            return
        }

        val removedCurrent = state.current?.let { cur ->
            cur.id == removed.id && cur.uri == removed.uri
        } == true || state.current?.id == removed.id
        val nextIndex = index.coerceAtMost(remaining.lastIndex)

        if (c != null && c.isConnected && c.mediaItemCount == queue.size &&
            c.currentMediaItemIndex in queue.indices
        ) {
            onlineResolveJob?.cancel()
            onlineResolveGeneration++
            suppressControllerSync = false
            runCatching { c.removeMediaItem(index) }
            _uiState.update { prev ->
                val nextCurrent = if (removedCurrent) remaining[nextIndex] else prev.current
                prev.copy(
                    queue = remaining,
                    current = nextCurrent,
                    positionMs = if (removedCurrent) 0L else prev.positionMs,
                    durationMs = if (removedCurrent) nextCurrent?.durationMs ?: 0L else prev.durationMs,
                    preparingFlac = if (removedCurrent) false else prev.preparingFlac,
                    preparingLabel = if (removedCurrent) "" else prev.preparingLabel,
                )
            }
            if (removedCurrent) {
                restoreGuardTrackId = null
                lastPersistTrackId = null
                val nextTrack = remaining[nextIndex]
                if (lastLyricsTrackId != nextTrack.id) {
                    lastLyricsTrackId = nextTrack.id
                    loadLyrics(nextTrack)
                }
            }
            syncFromController()
            persistPlaybackIfNeeded(force = true)
            return
        }

        // 控制器尚未同步（例如在线解析中）：只更新界面队列与当前曲目，不触碰播放文件。
        onlineResolveJob?.cancel()
        onlineResolveGeneration++
        val nextTrack = if (removedCurrent) remaining[nextIndex] else state.current
        _uiState.update {
            it.copy(
                queue = remaining,
                current = nextTrack,
                isPlaying = if (removedCurrent) false else it.isPlaying,
                positionMs = if (removedCurrent) 0L else it.positionMs,
                durationMs = if (removedCurrent) nextTrack?.durationMs ?: 0L else it.durationMs,
                preparingFlac = if (removedCurrent) false else it.preparingFlac,
                preparingLabel = if (removedCurrent) "" else it.preparingLabel,
            )
        }
        if (removedCurrent && nextTrack != null) {
            lastLyricsTrackId = nextTrack.id
            loadLyrics(nextTrack)
        }
        persistPlaybackIfNeeded(force = true)
    }

    /**
     * 把本地音乐追加到当前播放列表（播放队列）末尾，不打断正在播放的歌曲，也不复制/移动音乐文件。
     * 已在队列中的同一首歌会跳过，返回实际新增数量。
     */
    fun addToQueue(tracks: List<Track>): Int {
        if (tracks.isEmpty()) return 0
        val state = _uiState.value
        val seen = HashSet<String>()
        state.queue.forEach { seen.add("${it.id}|${it.uri}") }
        val toAdd = tracks.filter { seen.add("${it.id}|${it.uri}") }
        if (toAdd.isEmpty()) {
            Toast.makeText(getApplication(), "所选歌曲已在播放列表中", Toast.LENGTH_SHORT).show()
            return 0
        }
        val updatedQueue = state.queue + toAdd
        _uiState.update { it.copy(queue = updatedQueue) }
        val c = controller
        if (c != null && c.isConnected && c.mediaItemCount == state.queue.size) {
            runCatching { c.addMediaItems(mediaItems(toAdd)) }
        }
        persistPlaybackIfNeeded(force = true)
        val app = getApplication<Application>()
        val message = if (toAdd.size == 1) {
            "已添加到播放列表：${toAdd.first().title}"
        } else {
            "已添加 ${toAdd.size} 首到播放列表"
        }
        Toast.makeText(app, message, Toast.LENGTH_SHORT).show()
        return toAdd.size
    }

    fun addToQueue(track: Track): Int = addToQueue(listOf(track))

    fun togglePlayPause() {
        val state = _uiState.value
        val current = state.current ?: return
        val c = controller
        if (c == null || !c.isConnected) {
            val queue = state.queue.ifEmpty { listOf(current) }
            val index = queue.indexOfFirst { it.id == current.id }
                .let { if (it >= 0) it else queue.indexOfFirst { item -> item.uri == current.uri }.coerceAtLeast(0) }
            playQueue(queue, index, state.positionMs)
            return
        }
        try {
            if (c.playWhenReady) {
                c.pause()
            } else {
                yieldAutoScanForPlayback()
                val queue = state.queue.ifEmpty { listOf(current) }
                val index = queue.indexOfFirst { it.id == current.id }
                    .let { if (it >= 0) it else queue.indexOfFirst { item -> item.uri == current.uri }.coerceAtLeast(0) }
                val currentUri = c.currentMediaItem?.localConfiguration?.uri
                val needsFlacPrepare = AudioCompat.requiresSoftwareDecode(current, forceCompatFlac()) &&
                    (c.mediaItemCount == 0 || !AudioCompat.isWavUri(currentUri))
                if (needsFlacPrepare) {
                    startQueuePrepared(c, PendingPlay(queue, index, state.positionMs, autoPlay = true), autoPlay = true)
                    persistPlaybackIfNeeded(force = true)
                    return
                }
                if (c.mediaItemCount == 0) {
                    playQueue(queue, index, state.positionMs)
                    return
                }
                // 单曲/队列播放结束后再次按播放键，从当前曲目开头重播，避免停留在 ENDED 状态无声。
                if (c.playbackState == Player.STATE_ENDED) {
                    runCatching { c.seekToDefaultPosition(c.currentMediaItemIndex.coerceAtLeast(0)) }
                }
                c.play()
            }
            restoreGuardTrackId = null
            syncFromController()
            persistPlaybackIfNeeded(force = true)
        } catch (_: Throwable) {
            val queue = state.queue.ifEmpty { listOf(current) }
            val index = queue.indexOfFirst { it.id == current.id }
                .let { if (it >= 0) it else queue.indexOfFirst { item -> item.uri == current.uri }.coerceAtLeast(0) }
            pendingPlay = PendingPlay(queue, index, state.positionMs)
            reconnectController(c)
        }
    }

    fun next() {
        val c = controller
        if (c == null || !c.isConnected) return
        try {
            c.seekToNextMediaItem()
            restoreGuardTrackId = null
            syncFromController()
            persistPlaybackIfNeeded(force = true)
        } catch (_: Throwable) {
            reconnectController(c)
        }
    }

    fun previous() {
        val c = controller
        if (c == null || !c.isConnected) return
        try {
            c.seekToPreviousMediaItem()
            restoreGuardTrackId = null
            syncFromController()
            persistPlaybackIfNeeded(force = true)
        } catch (_: Throwable) {
            reconnectController(c)
        }
    }

    fun seekTo(positionMs: Long) {
        val target = positionMs.coerceAtLeast(0L)
        val c = controller
        if (c != null && c.isConnected) {
            runCatching { c.seekTo(target) }
        }
        restoreGuardTrackId = null
        _uiState.update { it.copy(positionMs = target) }
        persistPlaybackIfNeeded(force = true)
    }

    fun toggleShuffle() {
        val c = controller ?: return
        if (!c.isConnected) return
        c.shuffleModeEnabled = !c.shuffleModeEnabled
        syncFromController()
    }

    fun cycleRepeatMode() {
        val c = controller ?: return
        if (!c.isConnected) return
        val next = when (c.repeatMode) {
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            Player.REPEAT_MODE_ONE -> Player.REPEAT_MODE_OFF
            else -> Player.REPEAT_MODE_ALL
        }
        c.repeatMode = next
        syncFromController()
    }

    /* ----------------------------- 自定义音乐源管理 ----------------------------- */

    fun warmUpMusicSources() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { sourceManager.warmUpEnabled() }
        }
    }

    fun importMusicSource(uri: Uri) {
        if (_sourceImporting.value) return
        val app = getApplication<Application>()
        _sourceImporting.value = true
        viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) { sourceManager.importScript(uri) }
                fun tail(source: MusicSource) = when (source.status) {
                    com.chiyin.carmusic.source.SourceStatus.READY -> "可用"
                    com.chiyin.carmusic.source.SourceStatus.FAILED -> "初始化失败：${source.error ?: "未知原因"}"
                    else -> source.status.label
                }
                result.fold(
                    onSuccess = { source ->
                        Toast.makeText(app, "已导入自定义源：${source.name} · ${tail(source)}", Toast.LENGTH_LONG).show()
                    },
                    onFailure = { error ->
                        Toast.makeText(app, "导入失败：${error.toSourceMessage("无法读取脚本")}", Toast.LENGTH_LONG).show()
                    }
                )
            } finally {
                _sourceImporting.value = false
            }
        }
    }

    fun importMusicSourceFromUrl(url: String) {
        if (_sourceImporting.value) return
        val app = getApplication<Application>()
        _sourceImporting.value = true
        viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) { sourceManager.importScriptFromUrl(url) }
                result.fold(
                    onSuccess = { source ->
                        fun tail() = when (source.status) {
                            com.chiyin.carmusic.source.SourceStatus.READY -> "可用"
                            com.chiyin.carmusic.source.SourceStatus.FAILED -> "初始化失败：${source.error ?: "未知原因"}"
                            else -> source.status.label
                        }
                        Toast.makeText(app, "已导入在线源：${source.name} · ${tail()}", Toast.LENGTH_LONG).show()
                    },
                    onFailure = { error ->
                        Toast.makeText(app, "在线导入失败：${error.toSourceMessage("无法下载脚本")}", Toast.LENGTH_LONG).show()
                    }
                )
            } finally {
                _sourceImporting.value = false
            }
        }
    }

    fun setMusicSourceEnabled(source: MusicSource, enabled: Boolean) {
        val app = getApplication<Application>()
        viewModelScope.launch {
            withContext(Dispatchers.IO) { sourceManager.setEnabled(source.id, enabled) }
            val latest = runCatching { withContext(Dispatchers.IO) { sourceManager.currentSources().firstOrNull { it.id == source.id } } }.getOrNull()
            if (enabled && latest?.status == com.chiyin.carmusic.source.SourceStatus.FAILED) {
                Toast.makeText(app, "${source.name} 初始化失败：${latest.error ?: "未知原因"}", Toast.LENGTH_LONG).show()
            } else if (!enabled) {
                // 禁用源时如果正在播放该源歌曲，停止并清空在线队列，避免继续请求失效源。
                val state = _uiState.value
                if (state.current?.sourceId == source.id) {
                    runCatching {
                        controller?.pause()
                        controller?.clearMediaItems()
                    }
                    _uiState.update { it.copy(current = null, queue = emptyList(), isPlaying = false, preparingFlac = false, preparingLabel = "") }
                }
            }
        }
    }

    fun retryMusicSource(source: MusicSource) {
        val app = getApplication<Application>()
        viewModelScope.launch {
            withContext(Dispatchers.IO) { sourceManager.retry(source.id) }
            val latest = runCatching { withContext(Dispatchers.IO) { sourceManager.currentSources().firstOrNull { it.id == source.id } } }.getOrNull()
            val message = if (latest?.status == com.chiyin.carmusic.source.SourceStatus.READY) {
                "${source.name} 已就绪"
            } else {
                "${source.name} 初始化失败：${latest?.error ?: "未知原因"}"
            }
            Toast.makeText(app, message, Toast.LENGTH_LONG).show()
        }
    }

    fun removeMusicSource(source: MusicSource) {
        val app = getApplication<Application>()
        viewModelScope.launch {
            withContext(Dispatchers.IO) { sourceManager.remove(source.id) }
            val state = _uiState.value
            if (state.current?.sourceId == source.id) {
                onlineResolveJob?.cancel()
                runCatching {
                    controller?.pause()
                    controller?.clearMediaItems()
                }
                _uiState.update { it.copy(current = null, queue = emptyList(), isPlaying = false, preparingFlac = false, preparingLabel = "") }
            }
            Toast.makeText(app, "已删除自定义源：${source.name}", Toast.LENGTH_SHORT).show()
        }
    }

    fun searchOnline(query: String, type: OnlineSearchType? = null, platform: String? = null) {
        val keyword = query.trim()
        val searchType = type ?: _onlineSearch.value.type
        val requestedPlatform = PlatformCatalog.normalize(platform ?: _onlineSearch.value.platform)
        if (keyword.isBlank()) {
            onlineSearchJob?.cancel()
            _onlineSearch.value = OnlineSearchUiState(type = searchType, platform = requestedPlatform)
            return
        }
        onlineSearchJob?.cancel()
        _onlineSearch.value = OnlineSearchUiState(
            query = keyword,
            type = searchType,
            platform = requestedPlatform,
            loading = true,
        )
        onlineSearchJob = viewModelScope.launch {
            if (searchType == OnlineSearchType.PLAYLIST) {
                val outcome = try {
                    withContext(Dispatchers.IO) {
                        sourceManager.searchPlaylists(keyword, requestedPlatform, page = 1)
                    }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (e: Throwable) {
                    OnlinePlaylistSearchOutcome(error = e.toSourceMessage("歌单搜索失败"))
                }
                _onlineSearch.value = OnlineSearchUiState(
                    query = keyword,
                    type = searchType,
                    platform = outcome.platform.ifBlank { requestedPlatform },
                    loading = false,
                    searched = true,
                    page = 1,
                    hasMore = outcome.hasMore,
                    total = outcome.total,
                    hasEnabledSource = outcome.hasEnabledSource,
                    playlistGroups = outcome.groups,
                    error = outcome.error,
                )
            } else {
                val outcome = try {
                    withContext(Dispatchers.IO) {
                        sourceManager.search(keyword, requestedPlatform, page = 1)
                    }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (e: Throwable) {
                    OnlineSearchOutcome(error = e.toSourceMessage("在线搜索失败"), hasEnabledSource = true)
                }
                _onlineSearch.value = OnlineSearchUiState(
                    query = keyword,
                    type = searchType,
                    platform = outcome.platform.ifBlank { requestedPlatform },
                    loading = false,
                    searched = true,
                    page = 1,
                    hasMore = outcome.hasMore,
                    total = outcome.total,
                    hasEnabledSource = outcome.hasEnabledSource,
                    groups = outcome.groups,
                    error = outcome.error,
                )
            }
        }
    }

    /** 加载当前歌曲/歌单搜索结果的下一页并追加到已有列表。 */
    fun loadMoreOnline() {
        val current = _onlineSearch.value
        if (current.loading || current.loadingMore || !current.searched || current.query.isBlank()) return
        if (!current.hasMore) return
        val nextPage = current.page + 1
        _onlineSearch.value = current.copy(loadingMore = true)
        onlineSearchJob = viewModelScope.launch {
            try {
                if (current.type == OnlineSearchType.PLAYLIST) {
                    val outcome = withContext(Dispatchers.IO) {
                        sourceManager.searchPlaylists(current.query, current.platform, page = nextPage)
                    }
                    val latest = _onlineSearch.value
                    if (latest.query != current.query || latest.type != current.type) return@launch
                    val merged = ArrayList<SourcePlaylistGroup>(latest.playlistGroups)
                    for (group in outcome.groups) {
                        val idx = merged.indexOfFirst { it.sourceId == group.sourceId }
                        if (idx >= 0) {
                            val existing = merged[idx]
                            val seen = existing.playlists.map { "${it.platform}|${it.playlistId}" }.toHashSet()
                            val appended = group.playlists.filter { seen.add("${it.platform}|${it.playlistId}") }
                            merged[idx] = existing.copy(playlists = existing.playlists + appended)
                        } else {
                            merged.add(group)
                        }
                    }
                    _onlineSearch.value = latest.copy(
                        loadingMore = false,
                        page = nextPage,
                        hasMore = outcome.hasMore,
                        total = if (outcome.total > 0) outcome.total else latest.total,
                        playlistGroups = merged,
                        error = outcome.error,
                    )
                } else {
                    val outcome = withContext(Dispatchers.IO) {
                        sourceManager.search(current.query, current.platform, page = nextPage)
                    }
                    val latest = _onlineSearch.value
                    if (latest.query != current.query || latest.type != current.type) return@launch
                    val merged = ArrayList<SourceSearchGroup>(latest.groups)
                    for (group in outcome.groups) {
                        val idx = merged.indexOfFirst { it.sourceId == group.sourceId }
                        if (idx >= 0) {
                            val existing = merged[idx]
                            val seen = existing.tracks.map { "${it.platform}|${it.songId}" }.toHashSet()
                            val appended = group.tracks.filter { seen.add("${it.platform}|${it.songId}") }
                            merged[idx] = existing.copy(tracks = existing.tracks + appended)
                        } else {
                            merged.add(group)
                        }
                    }
                    _onlineSearch.value = latest.copy(
                        loadingMore = false,
                        page = nextPage,
                        hasMore = outcome.hasMore,
                        total = if (outcome.total > 0) outcome.total else latest.total,
                        groups = merged,
                        error = outcome.error,
                    )
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Throwable) {
                _onlineSearch.value = _onlineSearch.value.copy(
                    loadingMore = false,
                    error = e.toSourceMessage("加载下一页失败"),
                )
            }
        }
    }

    /** 切换歌曲/歌单时，如果已经搜过当前关键词则直接重搜，避免残留另一种类型的结果。 */
    fun setOnlineSearchType(type: OnlineSearchType) {
        val current = _onlineSearch.value
        if (current.type == type) return
        if (current.searched && current.query.isNotBlank()) {
            searchOnline(current.query, type, current.platform)
        } else {
            onlineSearchJob?.cancel()
            _onlineSearch.value = current.copy(
                type = type,
                loading = false,
                loadingMore = false,
                searched = false,
                page = 1,
                hasMore = false,
                total = -1,
                groups = emptyList(),
                playlistGroups = emptyList(),
                error = null,
            )
        }
    }

    /** 切换搜索音源平台（网易云 / QQ / 酷我 / 酷狗 / 咪咕）。 */
    fun setOnlinePlatform(platform: String) {
        val key = PlatformCatalog.normalize(platform)
        val current = _onlineSearch.value
        if (PlatformCatalog.normalize(current.platform) == key) return
        if (current.searched && current.query.isNotBlank()) {
            searchOnline(current.query, current.type, key)
        } else {
            _onlineSearch.value = current.copy(platform = key, page = 1, hasMore = false, total = -1)
        }
    }

    /* ----------------------------- 在线歌曲下载 ----------------------------- */

    fun saveDownloadFolder(uri: Uri) {
        _downloadFolder.value = downloadRepository.saveFolder(uri)
    }

    fun startOnlineDownload(track: SourceTrack, quality: String) {
        val folder = _downloadFolder.value
        if (folder == null) {
            val app = getApplication<Application>()
            Toast.makeText(app, "请先选择下载路径", Toast.LENGTH_SHORT).show()
            return
        }
        val key = "${track.sourceId}|${track.platform}|${track.songId}"
        onlineDownloadJob?.cancel()
        _downloadState.value = OnlineDownloadUiState(
            trackKey = key,
            title = track.title,
            quality = quality,
            downloading = true,
            savedFolderLabel = folder.label,
        )
        val app = getApplication<Application>()
        onlineDownloadJob = viewModelScope.launch {
            val resolved = try {
                withContext(Dispatchers.IO) { sourceManager.resolveMusicUrl(track.toTrack(), quality) }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Throwable) {
                Result.failure(e)
            }
            val url = resolved.getOrElse { error ->
                _downloadState.update {
                    it.copy(downloading = false, error = "解析下载地址失败：${error.toSourceMessage("未知原因")}")
                }
                Toast.makeText(app, "下载失败：无法解析下载地址", Toast.LENGTH_LONG).show()
                return@launch
            }
            val baseName = "${track.artist} - ${track.title}"
            val result = try {
                withContext(Dispatchers.IO) {
                    downloadRepository.download(url, Uri.parse(folder.uri), baseName) { downloaded, total ->
                        _downloadState.update { it.copy(downloadedBytes = downloaded, totalBytes = total) }
                    }
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Throwable) {
                Result.failure(e)
            }
            result.fold(
                onSuccess = { fileName ->
                    _downloadState.update { it.copy(downloading = false, savedName = fileName) }
                    Toast.makeText(app, "已下载到 ${folder.label}：$fileName", Toast.LENGTH_LONG).show()
                    // 记录下载时搜索结果的正确歌手/歌名，修正部分源文件内部 ID3 标签颠倒的问题。
                    runCatching {
                        DownloadedTrackMeta.save(app, fileName, track.title, track.artist, track.album)
                        libraryRepository.invalidateDownloadedTrackMeta()
                    }
                    // 下载完成立即刷新本地曲库，切回“本地歌曲”即可看到并播放，无需手动重新扫描。
                    if (hasAudioPermission(app)) scanLibrary()
                },
                onFailure = { error ->
                    _downloadState.update {
                        it.copy(downloading = false, error = error.toSourceMessage("下载失败"))
                    }
                    Toast.makeText(app, "下载失败：${error.toSourceMessage("未知原因")}", Toast.LENGTH_LONG).show()
                },
            )
        }
    }

    fun clearOnlineDownload() {
        onlineDownloadJob?.cancel()
        _downloadState.value = OnlineDownloadUiState()
    }

    fun openOnlinePlaylist(playlist: SourcePlaylist) {
        onlinePlaylistDetailJob?.cancel()
        _onlinePlaylistDetail.value = OnlinePlaylistDetailUiState(playlist = playlist, loading = true)
        onlinePlaylistDetailJob = viewModelScope.launch {
            val result = try {
                withContext(Dispatchers.IO) { sourceManager.loadPlaylistTracks(playlist) }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (e: Throwable) {
                Result.failure(e)
            }
            if (_onlinePlaylistDetail.value.playlist?.playlistId != playlist.playlistId) return@launch
            result.fold(
                onSuccess = { group ->
                    _onlinePlaylistDetail.value = OnlinePlaylistDetailUiState(
                        playlist = playlist,
                        loading = false,
                        group = group,
                    )
                },
                onFailure = { error ->
                    _onlinePlaylistDetail.value = OnlinePlaylistDetailUiState(
                        playlist = playlist,
                        loading = false,
                        error = error.toSourceMessage("歌单加载失败"),
                    )
                },
            )
        }
    }

    fun retryOnlinePlaylist() {
        _onlinePlaylistDetail.value.playlist?.let { openOnlinePlaylist(it) }
    }

    fun closeOnlinePlaylist() {
        onlinePlaylistDetailJob?.cancel()
        _onlinePlaylistDetail.value = OnlinePlaylistDetailUiState()
    }

    fun clearOnlineSearch() {
        onlineSearchJob?.cancel()
        _onlineSearch.value = OnlineSearchUiState(type = _onlineSearch.value.type, platform = _onlineSearch.value.platform)
    }

    /**
     * 单曲搜索点播：队列只包含被点击的这一首。
     * 播放结束后播放器自然停在 ENDED（默认不循环），不会继续播放搜索列表里的下一首。
     */
    fun playSourceTrack(track: SourceTrack) {
        playQueue(listOf(track.toTrack()), 0)
    }

    /** 歌单 / 分组连播：以整个歌单曲目入队，一首播完自动续播下一首，直到歌单结束。 */
    fun playSourceGroup(group: SourceSearchGroup, startIndex: Int) {
        val queue = group.tracks.map { it.toTrack() }
        if (queue.isEmpty()) return
        playQueue(queue, startIndex.coerceIn(0, queue.lastIndex))
    }

    override fun onCleared() {
        pollJob?.cancel()
        lyricsJob?.cancel()
        onlineSearchJob?.cancel()
        onlinePlaylistDetailJob?.cancel()
        onlineDownloadJob?.cancel()
        onlineResolveJob?.cancel()
        onlinePrefetchJob?.cancel()
        sourceManager.release()
        controller?.removeListener(listener)
        controller?.release()
        controller = null
        super.onCleared()
    }
}
