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
import com.chiyin.carmusic.data.LyricsReloadResult
import com.chiyin.carmusic.data.LyricsRepository
import com.chiyin.carmusic.data.PlaybackStateCodec
import com.chiyin.carmusic.data.SettingsRepository
import com.chiyin.carmusic.ui.theme.Skin
import com.chiyin.carmusic.data.Track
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

class PlayerViewModel(application: Application) : AndroidViewModel(application) {

    private data class PendingPlay(
        val queue: List<Track>,
        val index: Int,
        val startPositionMs: Long = 0L,
        val autoPlay: Boolean = true,
    )

    private val libraryRepository = LibraryRepository(application)
    private val settingsRepository = SettingsRepository(application)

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
    private var scanGeneration = 0
    private var lyricsJob: Job? = null
    private var lyricsGeneration = 0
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

    private var restoreGuardTrackId: Long? = null
    private var restoreGuardUntilMs = 0L

    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) = syncFromController()
        override fun onPlaybackStateChanged(playbackState: Int) = syncFromController()
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            syncFromController()
            maybePrepareTransitionedFlac()
        }
        override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) = syncFromController()
        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) = syncFromController()
        override fun onRepeatModeChanged(repeatMode: Int) = syncFromController()
        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
            syncFromController()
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
            if (stored.isNotEmpty()) scanLibrary()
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
            val track = snapshot.queue[index]
            // 上车自动续播：上次退出时还在播放则直接接着播；上次手动暂停则保持暂停。
            val autoPlay = snapshot.wasPlaying
            _uiState.update {
                it.copy(
                    queue = snapshot.queue,
                    current = track,
                    isPlaying = autoPlay,
                    positionMs = position,
                    durationMs = track.durationMs,
                )
            }
            lastLyricsTrackId = track.id
            loadLyrics(track)
            startQueuePrepared(
                c,
                PendingPlay(snapshot.queue, index, position, autoPlay = autoPlay),
                autoPlay = autoPlay,
            )
            lastPersistTrackId = track.id
            lastPersistPosition = position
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
        if (!force && !trackChanged &&
            now - lastPersistAt < 2500L &&
            abs(position - lastPersistPosition) < 1500L
        ) {
            return
        }
        lastPersistAt = now
        lastPersistPosition = position
        lastPersistTrackId = current.id
        val playingNow = when {
            c != null && c.isConnected && c.mediaItemCount > 0 ->
                c.isPlaying || (c.playWhenReady && c.playbackState == Player.STATE_BUFFERING)
            else -> state.isPlaying
        }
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
        if (previousTrack?.id != current?.id && current != null) {
            persistPlaybackIfNeeded(force = true)
        }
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

    /** 老系统 MediaStore 的 content URI 对部分 FLAC 不能正常定位；能直读文件时优先交给 ExoPlayer 文件数据源。 */
    private fun playbackUri(track: Track): Uri {
        if (track.isOnline) return track.uri
        val path = track.path
        if (!path.isNullOrBlank()) {
            val file = File(path)
            if (file.isFile && file.canRead()) return Uri.fromFile(file)
        }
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
        } catch (_: Throwable) {
            // 控制器刚好断开时保留待播请求，重新连接后继续播放，不要求用户再点一次播放键。
            pendingPlay = pending
            reconnectController(c)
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
                // 先只查本机缓存（含上次在线匹配结果）；有缓存就直接显示，不进入加载态。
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
                    return@launch
                }
                _lyricsLoading.value = true
                val raw = try {
                    withContext(Dispatchers.IO) { LyricsRepository.loadForTrack(app, track) }
                } catch (cancel: CancellationException) {
                    throw cancel
                } catch (_: Throwable) {
                    ""
                }
                if (generation != lyricsGeneration) return@launch
                _lyrics.value = LrcParser.parse(raw)
            } finally {
                if (generation == lyricsGeneration) _lyricsLoading.value = false
            }
        }
    }

    /** 播放页刷新按钮：重新联网并切换到下一个歌词渠道（LRCLIB ↔ 网易云音乐）。 */
    fun reloadLyrics() {
        val track = _uiState.value.current ?: return
        if (_lyricsLoading.value) return
        loadLyrics(track, forceReload = true)
    }

    /* ----------------------------- 资料库与文件夹 ----------------------------- */

    /**
     * 同时刷新 MediaStore 与用户选择的 SAF 文件夹。
     * @param announceFolderUri 若本次由“选择文件夹”触发，扫描完成后自动切到该文件夹并提示结果。
     */
    fun scanLibrary(announceFolderUri: String? = null) {
        // 启动时 ViewModel 与界面可能同时触发刷新，已有扫描在跑时不重复取消重启。
        if (announceFolderUri == null && _isScanning.value && scanJob?.isActive == true) return
        val generation = ++scanGeneration
        scanJob?.cancel()
        _isScanning.value = true
        scanJob = viewModelScope.launch {
            try {
                val app = getApplication<Application>()
                val folderUris = _folders.value
                val canScanLocal = hasAudioPermission(app)
                val localTracks = if (canScanLocal) {
                    runCatching { libraryRepository.scanLocal() }.getOrDefault(emptyList())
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
                        runCatching { libraryRepository.scanFolder(uri) }.getOrElse {
                            LibraryRepository.FolderScan(raw, "已选文件夹", emptyList(), failed = true)
                        }
                    }
                    folderScans.add(scan)
                }
                if (generation != scanGeneration) return@launch

                val folderTracks = folderScans.flatMap { it.tracks }
                val merged = mergeTracks(localTracks, folderTracks)
                val collections = folderScans
                    .filter { !it.failed && it.tracks.isNotEmpty() }
                    .map { FolderCollection(uri = it.uri, name = it.displayName, tracks = it.tracks) }
                _tracks.value = merged
                reconcilePlaybackMetadata(merged)
                // 后台写入快照文件，不阻塞当前界面刷新。
                runCatching { libraryRepository.saveCachedLibrary(merged) }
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
                }
            }
        }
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

    override fun onCleared() {
        pollJob?.cancel()
        lyricsJob?.cancel()
        controller?.removeListener(listener)
        controller?.release()
        controller = null
        super.onCleared()
    }
}
