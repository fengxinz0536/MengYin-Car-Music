package com.chiyin.carmusic.playback

import com.chiyin.carmusic.R
import android.content.ComponentCallbacks2
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.chiyin.carmusic.data.ArtworkRepository
import com.chiyin.carmusic.data.LyricsRepository
import com.chiyin.carmusic.data.SettingsRepository
import com.chiyin.carmusic.data.Track
import com.chiyin.carmusic.util.LrcParser
import com.chiyin.carmusic.util.LyricLine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class PlaybackService : MediaSessionService() {
    private var mediaSession: MediaSession? = null
    private var player: ExoPlayer? = null
    private var overlay: FloatingLyricsOverlay? = null
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var overlayEnabled = false
    private var tickerJob: Job? = null
    private var lyricsJob: Job? = null
    private var lyricsLines: List<LyricLine> = emptyList()
    private var lyricsTrackKey: String? = null
    private var lyricsLoading = false
    private lateinit var settingsRepository: SettingsRepository
    private var sleepTimerJob: Job? = null
    private lateinit var dspProcessor: MengYinDspProcessor

    private val playerListener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            handleTrackChanged(mediaItem)
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            updateOverlayLine()
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            updateOverlayLine()
        }

        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
            updateOverlayLine()
        }
    }

    /** 方向盘 / 车机面板实体媒体键统一由 MediaSession 回调处理，不依赖界面是否在前台。 */
    private val mediaSessionCallback = object : MediaSession.Callback {
        override fun onMediaButtonEvent(
            session: MediaSession,
            controllerInfo: MediaSession.ControllerInfo,
            intent: Intent,
        ): Boolean {
            if (intent.action != Intent.ACTION_MEDIA_BUTTON) {
                return super.onMediaButtonEvent(session, controllerInfo, intent)
            }
            @Suppress("DEPRECATION")
            val event = intent.getParcelableExtra<KeyEvent>(Intent.EXTRA_KEY_EVENT) ?: return false
            val handled = isHandledMediaKey(event.keyCode)
            if (!handled) return super.onMediaButtonEvent(session, controllerInfo, intent)
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                performMediaKey(session.player, event.keyCode)
            }
            return true
        }
    }

    override fun onCreate() {
        super.onCreate()
        val carAudioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()
        val dsp = MengYinDspProcessor()
        dspProcessor = dsp
        // 在线源返回的音频地址常带 302 且 HTTPS 会跳到 HTTP CDN；网易外链对默认 ExoPlayer/ExoPlayerLib UA 会返回 404 网页。
        // 统一使用移动浏览器 UA，并允许跨协议重定向，否则源解析成功但播放器会静默/报错无法播放。
        val httpDataSourceFactory = DefaultHttpDataSource.Factory()
            .setUserAgent(ONLINE_MEDIA_USER_AGENT)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(20_000)
        val mediaSourceFactory = DefaultMediaSourceFactory(
            DefaultDataSource.Factory(this, httpDataSourceFactory)
        )
        val exoPlayer = ExoPlayer.Builder(this, MengYinRenderersFactory(this, dsp))
            .setMediaSourceFactory(mediaSourceFactory)
            // 声明为音乐媒体流并接管音频焦点：导航播报临时占用焦点时 ExoPlayer 自动压低，播报结束后恢复。
            .setAudioAttributes(carAudioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
            .build()
        player = exoPlayer
        exoPlayer.addListener(playerListener)
        mediaSession = MediaSession.Builder(this, exoPlayer)
            .setCallback(mediaSessionCallback)
            .build()
        overlay = FloatingLyricsOverlay(this)

        settingsRepository = SettingsRepository(this)
        serviceScope.launch {
            settingsRepository.floatingLyricsEnabled.collect { enabled ->
                overlayEnabled = enabled
                if (enabled) {
                    // 首次开启或从设置页打开时，当前歌曲还没有为悬浮窗加载歌词，这里重新触发一次。
                    lyricsTrackKey = null
                    lyricsLines = emptyList()
                    lyricsLoading = false
                    handleTrackChanged(exoPlayer.currentMediaItem)
                    startOverlayTicker()
                    updateOverlayLine()
                } else {
                    tickerJob?.cancel()
                    tickerJob = null
                    lyricsJob?.cancel()
                    lyricsLoading = false
                    lyricsLines = emptyList()
                    lyricsTrackKey = null
                    overlay?.hide()
                }
            }
        }
        serviceScope.launch {
            settingsRepository.audioSettings.collect { settings ->
                dspProcessor.update(DspConfig.from(settings))
            }
        }
        serviceScope.launch {
            settingsRepository.playbackSpeed.collect { raw ->
                val speed = PlaybackOptions.normalizeSpeed(raw)
                if (kotlin.math.abs(exoPlayer.playbackParameters.speed - speed) > 0.001f) {
                    exoPlayer.setPlaybackSpeed(speed)
                }
            }
        }
        serviceScope.launch {
            settingsRepository.sleepTimerEndMs.collect { endMs ->
                sleepTimerJob?.cancel()
                sleepTimerJob = null
                exoPlayer.volume = 1f
                val now = System.currentTimeMillis()
                if (endMs <= now) {
                    // 定时在服务离线期间已过期：只清理记录，不突然暂停用户刚发起的播放。
                    if (endMs > 0L) settingsRepository.clearSleepTimer()
                } else {
                    sleepTimerJob = serviceScope.launch { runSleepTimer(exoPlayer, endMs) }
                }
            }
        }
    }

    /** 睡眠定时：到点前 8 秒逐渐降低音量，然后暂停并恢复音量，避免下一次播放没声音。 */
    private suspend fun runSleepTimer(target: ExoPlayer, endMs: Long) {
        var completed = false
        try {
            val remaining = endMs - System.currentTimeMillis()
            if (remaining <= 0L) return
            val fadeStart = remaining - PlaybackOptions.SLEEP_FADE_MS
            if (fadeStart > 0L) delay(fadeStart)
            val steps = 8
            for (step in 1..steps) {
                val left = endMs - System.currentTimeMillis()
                if (left <= 0L) break
                target.volume = (1f - 0.92f * step / steps).coerceAtLeast(0.08f)
                delay(minOf(1000L, left))
            }
            if (endMs - System.currentTimeMillis() <= 0L) {
                target.pause()
                completed = true
            }
        } finally {
            target.volume = 1f
            if (completed) {
                sleepTimerJob = null
                settingsRepository.clearSleepTimer()
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        overlay?.keepInBounds()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val active = player
        if (active == null || !active.playWhenReady || active.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        ArtworkRepository.trimMemory(level)
    }

    override fun onDestroy() {
        serviceScope.cancel()
        tickerJob?.cancel()
        lyricsJob?.cancel()
        sleepTimerJob?.cancel()
        overlay?.destroy()
        overlay = null
        player?.removeListener(playerListener)
        mediaSession?.let { session ->
            session.player.release()
            session.release()
        }
        mediaSession = null
        player = null
        super.onDestroy()
    }

    /* ----------------------------- 实体按键 ----------------------------- */

    private fun isHandledMediaKey(keyCode: Int): Boolean = when (keyCode) {
        KeyEvent.KEYCODE_MEDIA_PLAY,
        KeyEvent.KEYCODE_MEDIA_PAUSE,
        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
        KeyEvent.KEYCODE_MEDIA_NEXT,
        KeyEvent.KEYCODE_MEDIA_PREVIOUS,
        KeyEvent.KEYCODE_MEDIA_STOP,
        KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
        KeyEvent.KEYCODE_MEDIA_REWIND,
        KeyEvent.KEYCODE_MEDIA_SKIP_FORWARD,
        KeyEvent.KEYCODE_MEDIA_SKIP_BACKWARD,
        KeyEvent.KEYCODE_HEADSETHOOK -> true
        else -> false
    }

    private fun performMediaKey(target: Player, keyCode: Int) {
        runCatching {
            when (keyCode) {
                KeyEvent.KEYCODE_MEDIA_PLAY -> playOrRestart(target)
                KeyEvent.KEYCODE_MEDIA_PAUSE -> target.pause()
                KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> {
                    val playing = target.isPlaying ||
                        (target.playWhenReady && target.playbackState == Player.STATE_BUFFERING)
                    if (playing) {
                        target.pause()
                    } else {
                        playOrRestart(target)
                    }
                }
                KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_SKIP_FORWARD -> {
                    if (target.isCommandAvailable(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)) {
                        target.seekToNextMediaItem()
                    }
                }
                KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_MEDIA_SKIP_BACKWARD -> {
                    if (target.isCommandAvailable(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)) {
                        target.seekToPreviousMediaItem()
                    }
                }
                KeyEvent.KEYCODE_MEDIA_STOP -> target.pause()
                KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> seekBy(target, 10_000L)
                KeyEvent.KEYCODE_MEDIA_REWIND -> seekBy(target, -10_000L)
            }
        }
    }

    private fun playOrRestart(target: Player) {
        if (target.mediaItemCount == 0) return
        // 播完最后一首后按方向盘播放键：从当前曲目开头重新播放，而不是停在没有声音的 ENDED 状态。
        if (target.playbackState == Player.STATE_ENDED) {
            target.seekToDefaultPosition(target.currentMediaItemIndex)
        }
        target.play()
    }

    private fun seekBy(target: Player, deltaMs: Long) {
        if (target.mediaItemCount == 0) return
        val position = target.currentPosition.coerceAtLeast(0L)
        val duration = target.duration.takeIf { it > 0L && it != C.TIME_UNSET }
        val rawTarget = (position + deltaMs).coerceAtLeast(0L)
        // 快进到恰好等于时长会停在末尾缓冲，留出 0.5 秒余量让播放器自然进入下一首或结束。
        val endGuard = duration?.let { (it - 500L).coerceAtLeast(0L) }
        val finalTarget = if (deltaMs > 0 && endGuard != null) rawTarget.coerceAtMost(endGuard) else rawTarget
        target.seekTo(finalTarget)
    }

    /* ----------------------------- 悬浮歌词 ----------------------------- */

    private fun startOverlayTicker() {
        if (tickerJob?.isActive == true) return
        tickerJob = serviceScope.launch {
            while (isActive) {
                updateOverlayLine()
                delay(200L)
            }
        }
    }

    private fun updateOverlayLine() {
        val view = overlay ?: return
        // 在梦音应用内不叠加悬浮歌词；回到桌面或导航地图时再显示，避免重复与遮挡界面。
        if (!overlayEnabled || AppVisibility.isAppVisible || !FloatingLyricsOverlay.canDrawOverlays(this)) {
            view.hide()
            return
        }
        val activePlayer = player
        val media = activePlayer?.currentMediaItem
        if (activePlayer == null || media == null) {
            view.hide()
            return
        }
        // 播放队列播完或播放器空闲时收起悬浮层，避免最后一句歌词一直留在导航地图上。
        val playbackState = activePlayer.playbackState
        if (playbackState == Player.STATE_IDLE || playbackState == Player.STATE_ENDED) {
            view.hide()
            return
        }
        val title = media.mediaMetadata.title?.toString()?.takeIf { it.isNotBlank() } ?: getString(R.string.brand_name)
        val position = activePlayer.currentPosition.coerceAtLeast(0L)
        val index = LrcParser.activeIndex(lyricsLines, position)
        val line = lyricsLines.getOrNull(index)?.text?.takeIf { it.isNotBlank() }
        // 歌词加载期间先显示歌名，避免桌面悬浮层长时间停留在“正在匹配歌词…”。
        view.showText(line ?: title)
    }

    private fun handleTrackChanged(mediaItem: MediaItem?) {
        lyricsJob?.cancel()
        if (mediaItem == null || !overlayEnabled) {
            lyricsTrackKey = null
            lyricsLines = emptyList()
            lyricsLoading = false
            updateOverlayLine()
            return
        }
        val uri = mediaItem.localConfiguration?.uri
        val key = "${mediaItem.mediaId}|$uri"
        if (key == lyricsTrackKey) {
            updateOverlayLine()
            return
        }
        lyricsTrackKey = key
        lyricsLines = emptyList()
        val track = trackFromMediaItem(mediaItem)
        if (track.isOnline) {
            lyricsLoading = false
            updateOverlayLine()
            return
        }
        lyricsLoading = true
        updateOverlayLine()
        lyricsJob = serviceScope.launch {
            delay(350L)
            val raw = try {
                withContext(Dispatchers.IO) {
                    LyricsRepository.loadForTrack(applicationContext, track)
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Throwable) {
                ""
            }
            if (lyricsTrackKey != key) return@launch
            lyricsLines = LrcParser.parse(raw)
            lyricsLoading = false
            updateOverlayLine()
        }
    }

    private fun trackFromMediaItem(mediaItem: MediaItem): Track {
        val metadata = mediaItem.mediaMetadata
        val extras: Bundle? = metadata.extras
        val uri = mediaItem.localConfiguration?.uri ?: Uri.EMPTY
        val path = extras?.getString("path")
            ?: uri.takeIf { it.scheme == "file" }?.path
        val lyricsUri = extras?.getString("lyricsUri")
            ?: findSiblingLyricUri(path, metadata.title?.toString())
        return Track(
            id = mediaItem.mediaId.toLongOrNull() ?: -1L,
            uri = uri,
            title = metadata.title?.toString()?.takeIf { it.isNotBlank() } ?: "未知歌曲",
            artist = metadata.artist?.toString()?.takeIf { it.isNotBlank() } ?: "未知歌手",
            album = metadata.albumTitle?.toString()?.takeIf { it.isNotBlank() } ?: "未知专辑",
            durationMs = extras?.getLong("durationMs", 0L) ?: 0L,
            albumId = extras?.getLong("albumId", -1L) ?: -1L,
            path = path,
            isOnline = extras?.getBoolean("isOnline", false) ?: false,
            sourceName = extras?.getString("sourceName"),
            lyricsUri = lyricsUri,
            coverUri = extras?.getString("coverUri"),
        )
    }

    /** 悬浮歌词独立于界面运行，即使媒体项没有携带 lyricsUri，也按本地音频路径找同目录同名 .lrc。 */
    private fun findSiblingLyricUri(path: String?, title: String?): String? {
        val file = path?.takeIf { it.isNotBlank() }?.let { File(it) } ?: return null
        val dir = file.parentFile ?: return null
        val wanted = buildSet {
            add("${file.nameWithoutExtension}.lrc".lowercase())
            title?.trim()?.takeIf { it.isNotEmpty() }?.let { add("$it.lrc".lowercase()) }
        }
        val lyric = runCatching {
            dir.listFiles()?.firstOrNull { it.isFile && it.name.lowercase() in wanted }
        }.getOrNull() ?: return null
        return Uri.fromFile(lyric).toString()
    }

    companion object {
        /** 兼容网易云等外链对播放器 UA 的校验；不使用默认 ExoPlayer UA。 */
        private const val ONLINE_MEDIA_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
    }
}
