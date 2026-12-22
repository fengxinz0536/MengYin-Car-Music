package com.chiyin.carmusic

import android.content.ComponentCallbacks2
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.chiyin.carmusic.data.ArtworkRepository
import com.chiyin.carmusic.playback.AppVisibility
import com.chiyin.carmusic.playback.FloatingLyricsOverlay
import com.chiyin.carmusic.playback.PlayerViewModel
import com.chiyin.carmusic.ui.FolderBrowserScreen
import com.chiyin.carmusic.ui.LocalFolderBrowserScreen
import com.chiyin.carmusic.ui.landscape.LandscapeApp
import com.chiyin.carmusic.ui.portrait.PortraitApp
import com.chiyin.carmusic.ui.theme.MengYinTheme
import com.chiyin.carmusic.ui.theme.mengYinBackground
import com.chiyin.carmusic.ui.theme.Skin
import com.chiyin.carmusic.util.hasAudioPermission
import com.chiyin.carmusic.util.requiredAudioPermission

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MengYinRoot()
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        ArtworkRepository.trimMemory(level)
    }

    override fun onLowMemory() {
        super.onLowMemory()
        ArtworkRepository.trimMemory(ComponentCallbacks2.TRIM_MEMORY_COMPLETE)
    }
}

@Composable
private fun MengYinRoot(viewModel: PlayerViewModel = viewModel()) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val tracks by viewModel.tracks.collectAsStateWithLifecycle()
    val skinId by viewModel.skinId.collectAsStateWithLifecycle()
    val lyrics by viewModel.lyrics.collectAsStateWithLifecycle()
    val lyricsLoading by viewModel.lyricsLoading.collectAsStateWithLifecycle()
    val isScanning by viewModel.isScanning.collectAsStateWithLifecycle()
    val folderSummary by viewModel.folderSummary.collectAsStateWithLifecycle()
    val folderNotice by viewModel.folderNotice.collectAsStateWithLifecycle()
    val folderCollections by viewModel.folderCollections.collectAsStateWithLifecycle()
    val libraryFilter by viewModel.libraryFilter.collectAsStateWithLifecycle()
    val floatingLyricsEnabled by viewModel.floatingLyricsEnabled.collectAsStateWithLifecycle()
    val playbackSpeed by viewModel.playbackSpeed.collectAsStateWithLifecycle()
    val sleepTimerEndMs by viewModel.sleepTimerEndMs.collectAsStateWithLifecycle()
    val sleepTimerMinutes by viewModel.sleepTimerMinutes.collectAsStateWithLifecycle()
    val skin = remember(skinId) { Skin.fromId(skinId) }

    val context = LocalContext.current
    var hasPermission by remember { mutableStateOf(hasAudioPermission(context)) }
    var browserOpen by rememberSaveable { mutableStateOf(false) }
    var browserTree by rememberSaveable { mutableStateOf<String?>(null) }
    var localBrowserOpen by rememberSaveable { mutableStateOf(false) }
    var playbackTrigger by remember { mutableIntStateOf(0) }
    var overlayPermissionGranted by remember { mutableStateOf(FloatingLyricsOverlay.canDrawOverlays(context)) }
    var pendingOverlayEnable by remember { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasPermission = granted
        if (granted) viewModel.scheduleStartupScan()
    }
    val folderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            // 持久化读取授权，重启应用后仍能浏览并播放该文件夹（含车机 U 盘）。
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
            viewModel.registerFolderTree(uri)
            localBrowserOpen = false
            browserTree = uri.toString()
            browserOpen = true
        }
    }
    val pickAnotherLocation: () -> Unit = {
        runCatching { folderPicker.launch(null) }
            .onFailure { viewModel.notifyFolderPickerUnavailable() }
    }
    val pickFolder: () -> Unit = {
        // 默认直接打开应用内文件夹浏览器，优先落在 U 盘根目录；无需先经过系统 SAF 选择器。
        browserOpen = false
        browserTree = null
        localBrowserOpen = true
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> AppVisibility.isAppVisible = true
                Lifecycle.Event.ON_RESUME -> {
                    val nowGranted = hasAudioPermission(context)
                    if (nowGranted && !hasPermission) viewModel.scheduleStartupScan()
                    hasPermission = nowGranted
                    val overlayGranted = FloatingLyricsOverlay.canDrawOverlays(context)
                    overlayPermissionGranted = overlayGranted
                    if (pendingOverlayEnable) {
                        pendingOverlayEnable = false
                        if (overlayGranted) {
                            viewModel.setFloatingLyricsEnabled(true)
                            Toast.makeText(context, "桌面悬浮歌词已开启，返回桌面或导航即可看到", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(context, "未获得悬浮窗权限，桌面悬浮歌词未开启", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
                Lifecycle.Event.ON_STOP -> {
                    AppVisibility.isAppVisible = false
                    viewModel.persistPlaybackNow()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            AppVisibility.isAppVisible = false
        }
    }

    LaunchedEffect(Unit) {
        if (hasAudioPermission(context)) {
            viewModel.scheduleStartupScan()
        } else {
            permissionLauncher.launch(requiredAudioPermission())
        }
    }

    val toggleFloatingLyrics: () -> Unit = {
        if (floatingLyricsEnabled) {
            viewModel.setFloatingLyricsEnabled(false)
        } else if (FloatingLyricsOverlay.canDrawOverlays(context)) {
            overlayPermissionGranted = true
            viewModel.setFloatingLyricsEnabled(true)
            Toast.makeText(context, "桌面悬浮歌词已开启，返回桌面或导航即可看到", Toast.LENGTH_SHORT).show()
        } else {
            pendingOverlayEnable = true
            val permissionIntent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}"),
            )
            runCatching { context.startActivity(permissionIntent) }.onFailure {
                pendingOverlayEnable = false
                val details = Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:${context.packageName}"),
                )
                runCatching { context.startActivity(details) }.onFailure {
                    Toast.makeText(context, "无法打开悬浮窗权限设置，请在系统设置中手动授权", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    val view = LocalView.current
    val activity = LocalContext.current as? ComponentActivity
    SideEffect {
        val window = activity?.window ?: return@SideEffect
        val controller = WindowCompat.getInsetsController(window, view)
        val light = skin == Skin.LIGHT
        controller.isAppearanceLightStatusBars = light
        controller.isAppearanceLightNavigationBars = light
    }

    MengYinTheme(skin) {
        val pageColors = com.chiyin.carmusic.ui.theme.MengYinTheme.colors
        val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
        Box(Modifier.fillMaxSize().mengYinBackground(pageColors)) {
            val openTree = browserTree
            if (localBrowserOpen) {
                LocalFolderBrowserScreen(
                    viewModel = viewModel,
                    onClose = { localBrowserOpen = false },
                    onPlayed = {
                        localBrowserOpen = false
                        playbackTrigger++
                    },
                    onPickSystemFolder = pickAnotherLocation,
                    modifier = Modifier.fillMaxSize().safeDrawingPadding(),
                )
            } else if (browserOpen && openTree != null) {
                FolderBrowserScreen(
                    viewModel = viewModel,
                    treeUri = remember(openTree) { Uri.parse(openTree) },
                    onClose = { browserOpen = false },
                    onPlayed = {
                        browserOpen = false
                        playbackTrigger++
                    },
                    onPickLocation = pickAnotherLocation,
                    modifier = Modifier.fillMaxSize().safeDrawingPadding(),
                )
            } else if (isLandscape) {
                // 横屏自行处理安全区，让模糊封面背景延伸到状态栏与导航栏后面。
                LandscapeApp(
                    viewModel = viewModel,
                    state = uiState,
                    tracks = tracks,
                    lyrics = lyrics,
                    lyricsLoading = lyricsLoading,
                    skin = skin,
                    isScanning = isScanning,
                    hasPermission = hasPermission,
                    folderSummary = folderSummary,
                    folderCollections = folderCollections,
                    libraryFilter = libraryFilter,
                    folderNotice = folderNotice,
                    onRequestPermission = { permissionLauncher.launch(requiredAudioPermission()) },
                    onPickFolder = pickFolder,
                    onDismissFolderNotice = { viewModel.dismissFolderNotice() },
                    onFilterChange = { viewModel.setLibraryFilter(it) },
                    onClearFolders = { viewModel.clearMusicFolders() },
                    floatingLyricsEnabled = floatingLyricsEnabled,
                    overlayPermissionGranted = overlayPermissionGranted,
                    onToggleFloatingLyrics = toggleFloatingLyrics,
                    playbackSpeed = playbackSpeed,
                    sleepTimerEndMs = sleepTimerEndMs,
                    sleepTimerMinutes = sleepTimerMinutes,
                    onSelectPlaybackSpeed = { viewModel.setPlaybackSpeed(it) },
                    onSetSleepTimer = { viewModel.setSleepTimerMinutes(it) },
                    playbackTrigger = playbackTrigger,
                )
            } else {
                Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                    PortraitApp(
                        viewModel = viewModel,
                        state = uiState,
                        tracks = tracks,
                        lyrics = lyrics,
                        lyricsLoading = lyricsLoading,
                        skin = skin,
                        isScanning = isScanning,
                        hasPermission = hasPermission,
                        folderSummary = folderSummary,
                        folderCollections = folderCollections,
                        libraryFilter = libraryFilter,
                        folderNotice = folderNotice,
                        onRequestPermission = { permissionLauncher.launch(requiredAudioPermission()) },
                        onPickFolder = pickFolder,
                        onDismissFolderNotice = { viewModel.dismissFolderNotice() },
                        onFilterChange = { viewModel.setLibraryFilter(it) },
                        onClearFolders = { viewModel.clearMusicFolders() },
                        floatingLyricsEnabled = floatingLyricsEnabled,
                        overlayPermissionGranted = overlayPermissionGranted,
                        onToggleFloatingLyrics = toggleFloatingLyrics,
                        playbackSpeed = playbackSpeed,
                        sleepTimerEndMs = sleepTimerEndMs,
                        sleepTimerMinutes = sleepTimerMinutes,
                        onSelectPlaybackSpeed = { viewModel.setPlaybackSpeed(it) },
                        onSetSleepTimer = { viewModel.setSleepTimerMinutes(it) },
                        playbackTrigger = playbackTrigger,
                    )
                }
            }
        }
    }
}