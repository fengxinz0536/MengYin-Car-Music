package com.chiyin.carmusic.ui.portrait

import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chiyin.carmusic.BuildConfig
import com.chiyin.carmusic.R
import com.chiyin.carmusic.playback.AudioSettings
import com.chiyin.carmusic.playback.FolderSummary
import com.chiyin.carmusic.playback.PlaybackOptions
import com.chiyin.carmusic.playback.PlayerViewModel
import com.chiyin.carmusic.ui.theme.AppButtonShape
import com.chiyin.carmusic.ui.theme.MengYinTheme
import com.chiyin.carmusic.ui.theme.Skin
import kotlinx.coroutines.delay
import kotlin.math.abs

/**
 * 设置页：车机横屏采用双栏紧凑排布，竖屏单栏；把原先“下一阶段接入”的空占位替换为
 * 可实际使用的倍速、睡眠定时，并补充只读的解码内核信息，避免大屏大面积留白。
 */
@Composable
fun SettingsPortraitScreen(
    viewModel: PlayerViewModel,
    skin: Skin,
    trackCount: Int,
    isScanning: Boolean,
    hasPermission: Boolean,
    onSelectSkin: (Skin) -> Unit,
    onRescan: () -> Unit,
    onRequestPermission: () -> Unit,
    folderSummary: FolderSummary = FolderSummary(),
    folderNotice: String? = null,
    onPickFolder: (() -> Unit)? = null,
    onDismissFolderNotice: () -> Unit = {},
    onClearFolders: (() -> Unit)? = null,
    floatingLyricsEnabled: Boolean = false,
    overlayPermissionGranted: Boolean = true,
    onToggleFloatingLyrics: () -> Unit = {},
    playbackSpeed: Float = 1f,
    sleepTimerEndMs: Long = 0L,
    sleepTimerMinutes: Int = 0,
    onSelectPlaybackSpeed: (Float) -> Unit = {},
    onSetSleepTimer: (Int) -> Unit = {},
    showPageHeader: Boolean = true,
) {
    val audioSettings by viewModel.audioSettings.collectAsStateWithLifecycle()
    val musicSources by viewModel.musicSources.collectAsStateWithLifecycle(initialValue = emptyList())
    var showAudioEffects by rememberSaveable { mutableStateOf(false) }
    var showMusicSources by rememberSaveable { mutableStateOf(false) }
    if (showMusicSources) {
        MusicSourceScreen(
            viewModel = viewModel,
            skin = skin,
            onBack = { showMusicSources = false },
        )
        return
    }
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
    val colors = MengYinTheme.colors
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(sleepTimerEndMs) {
        nowMs = System.currentTimeMillis()
        while (sleepTimerEndMs > System.currentTimeMillis()) {
            delay(1000L)
            nowMs = System.currentTimeMillis()
        }
        nowMs = System.currentTimeMillis()
    }
    val sleepActive = sleepTimerEndMs > nowMs
    val sleepRemainingMs = (sleepTimerEndMs - nowMs).coerceAtLeast(0L)

    Column(Modifier.fillMaxSize()) {
        if (showPageHeader) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 1440.dp)
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 8.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "设置",
                            color = colors.textPrimary,
                            fontSize = 26.sp,
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            modifier = Modifier.weight(1f),
                        )
                        val statusChip = when {
                            sleepActive -> "睡眠 ${PlaybackOptions.formatRemaining(sleepRemainingMs)}"
                            floatingLyricsEnabled -> "悬浮歌词已开启"
                            else -> null
                        }
                        if (statusChip != null) {
                            Box(Modifier.padding(start = 10.dp)) { StatusChip(statusChip) }
                        }
                    }
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(colors.divider))
        } else {
            val statusChip = when {
                sleepActive -> "睡眠 ${PlaybackOptions.formatRemaining(sleepRemainingMs)}"
                floatingLyricsEnabled -> "悬浮歌词已开启"
                else -> null
            }
            if (statusChip != null) {
                Box(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 10.dp)) {
                    StatusChip(statusChip)
                }
            }
        }
        if (folderNotice != null) {
            FolderNoticeBanner(
                message = folderNotice,
                onDismiss = onDismissFolderNotice,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp),
            )
        }

        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val wide = maxWidth >= 600.dp
            if (wide) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                    Row(
                        modifier = Modifier
                            .widthIn(max = 1440.dp)
                            .fillMaxWidth()
                            .fillMaxHeight()
                            .padding(horizontal = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(20.dp),
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .verticalScroll(rememberScrollState())
                                .padding(top = 10.dp, bottom = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(18.dp),
                        ) {
                            AppearanceSection(skin = skin, onSelectSkin = onSelectSkin)
                            LocalMusicSection(
                                trackCount = trackCount,
                                isScanning = isScanning,
                                hasPermission = hasPermission,
                                folderSummary = folderSummary,
                                onRescan = onRescan,
                                onRequestPermission = onRequestPermission,
                                onPickFolder = onPickFolder,
                                onClearFolders = onClearFolders,
                            )
                            MusicSourceEntrySection(
                                sources = musicSources,
                                onOpen = { showMusicSources = true },
                            )
                            PlaybackSection(
                                playbackSpeed = playbackSpeed,
                                sleepTimerMinutes = sleepTimerMinutes,
                                sleepActive = sleepActive,
                                sleepRemainingMs = sleepRemainingMs,
                                onSelectPlaybackSpeed = onSelectPlaybackSpeed,
                                onSetSleepTimer = onSetSleepTimer,
                            )
                        }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .verticalScroll(rememberScrollState())
                                .padding(top = 10.dp, bottom = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(18.dp),
                        ) {
                            CarSection(
                                floatingLyricsEnabled = floatingLyricsEnabled,
                                overlayPermissionGranted = overlayPermissionGranted,
                                onToggleFloatingLyrics = onToggleFloatingLyrics,
                            )
                            AudioEngineSection(
                                audioSettings = audioSettings,
                                onOpen = { showAudioEffects = true },
                            )
                            AboutSection()
                        }
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    AppearanceSection(skin = skin, onSelectSkin = onSelectSkin)
                    LocalMusicSection(
                        trackCount = trackCount,
                        isScanning = isScanning,
                        hasPermission = hasPermission,
                        folderSummary = folderSummary,
                        onRescan = onRescan,
                        onRequestPermission = onRequestPermission,
                        onPickFolder = onPickFolder,
                        onClearFolders = onClearFolders,
                    )
                    MusicSourceEntrySection(
                        sources = musicSources,
                        onOpen = { showMusicSources = true },
                    )
                    PlaybackSection(
                        playbackSpeed = playbackSpeed,
                        sleepTimerMinutes = sleepTimerMinutes,
                        sleepActive = sleepActive,
                        sleepRemainingMs = sleepRemainingMs,
                        onSelectPlaybackSpeed = onSelectPlaybackSpeed,
                        onSetSleepTimer = onSetSleepTimer,
                    )
                    CarSection(
                        floatingLyricsEnabled = floatingLyricsEnabled,
                        overlayPermissionGranted = overlayPermissionGranted,
                        onToggleFloatingLyrics = onToggleFloatingLyrics,
                    )
                    AudioEngineSection(
                        audioSettings = audioSettings,
                        onOpen = { showAudioEffects = true },
                    )
                    AboutSection()
                }
            }
        }
    }
}

@Composable
private fun AppearanceSection(
    skin: Skin,
    onSelectSkin: (Skin) -> Unit,
    modifier: Modifier = Modifier,
) {
    SettingsSection(title = "皮肤外观", modifier = modifier) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SkinTile(
                    title = Skin.LIGHT.label,
                    subtitle = "暖白纸张",
                    selected = skin == Skin.LIGHT,
                    previewBackground = Color(0xFFF4F3F1),
                    previewBackgroundEnd = Color(0xFFF4F3F1),
                    previewAccent = Color(0xFFB9413A),
                    previewRing = Color(0xFFD9D5CF),
                    onClick = { onSelectSkin(Skin.LIGHT) },
                    modifier = Modifier.weight(1f),
                )
                SkinTile(
                    title = Skin.DARK.label,
                    subtitle = "炭灰夜间",
                    selected = skin == Skin.DARK,
                    previewBackground = Color(0xFF1F2022),
                    previewBackgroundEnd = Color(0xFF1F2022),
                    previewAccent = Color(0xFFDF645A),
                    previewRing = Color(0xFF44484D),
                    onClick = { onSelectSkin(Skin.DARK) },
                    modifier = Modifier.weight(1f),
                )
                SkinTile(
                    title = Skin.SAKURA.label,
                    subtitle = "樱色霓虹",
                    selected = skin == Skin.SAKURA,
                    previewBackground = Color(0xFFF26B9B),
                    previewBackgroundEnd = Color(0xFFC91455),
                    previewAccent = Color(0xFFFFF1F6),
                    previewRing = Color(0xFFFFB7D2),
                    onClick = { onSelectSkin(Skin.SAKURA) },
                    modifier = Modifier.weight(1f),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SkinTile(
                    title = Skin.OCEAN.label,
                    subtitle = "深海潮光",
                    selected = skin == Skin.OCEAN,
                    previewBackground = Color(0xFF2CB5CF),
                    previewBackgroundEnd = Color(0xFF07435F),
                    previewAccent = Color(0xFFD6FEFF),
                    previewRing = Color(0xFF8FE8F5),
                    onClick = { onSelectSkin(Skin.OCEAN) },
                    modifier = Modifier.weight(1f),
                )
                SkinTile(
                    title = Skin.FOREST.label,
                    subtitle = "松林晨雾",
                    selected = skin == Skin.FOREST,
                    previewBackground = Color(0xFF45A971),
                    previewBackgroundEnd = Color(0xFF0D402B),
                    previewAccent = Color(0xFFEAFFD6),
                    previewRing = Color(0xFFA8E3BB),
                    onClick = { onSelectSkin(Skin.FOREST) },
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun SkinTile(
    title: String,
    subtitle: String,
    selected: Boolean,
    previewBackground: Color,
    previewBackgroundEnd: Color,
    previewAccent: Color,
    previewRing: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MengYinTheme.colors
    val shape = AppButtonShape
    Column(
        modifier = modifier
            .height(94.dp)
            .clip(shape)
            .background(if (selected) colors.accentSoft else colors.surfaceVariant)
            .then(if (selected) Modifier.border(1.dp, colors.accent.copy(alpha = 0.75f), shape) else Modifier)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 5.dp, vertical = 9.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(CircleShape)
                .background(Brush.linearGradient(listOf(previewBackground, previewBackgroundEnd)))
                .border(1.dp, previewRing, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(previewAccent))
        }
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(top = 7.dp),
        ) {
            Text(
                text = title,
                color = if (selected) colors.accent else colors.textPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                color = colors.textSecondary,
                fontSize = 10.sp,
                lineHeight = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

@Composable
private fun LocalMusicSection(
    trackCount: Int,
    isScanning: Boolean,
    hasPermission: Boolean,
    folderSummary: FolderSummary,
    onRescan: () -> Unit,
    onRequestPermission: () -> Unit,
    onPickFolder: (() -> Unit)?,
    onClearFolders: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val needsPermission = !hasPermission && folderSummary.folderCount == 0
    SettingsSection(
        title = "本地音乐",
        modifier = modifier,
        trailing = when {
            isScanning -> "扫描中"
            folderSummary.folderCount > 0 -> "${folderSummary.folderCount} 个文件夹 · $trackCount 首"
            else -> "$trackCount 首"
        },
    ) {
        SettingsRow(
            title = "重新扫描存储设备",
            subtitle = when {
                isScanning -> "正在扫描内置存储与 U 盘…"
                needsPermission -> "需要先授权读取本机音乐"
                folderSummary.folderCount > 0 -> "已发现 $trackCount 首歌曲（含文件夹）"
                else -> "自动扫描内置存储与 U 盘 · 已发现 $trackCount 首"
            },
            trailing = when {
                isScanning -> "扫描中…"
                needsPermission -> "授权"
                else -> "扫描"
            },
            trailingAccent = !isScanning,
            onClick = if (needsPermission) onRequestPermission else onRescan,
        )
        if (onPickFolder != null) {
            RowDivider()
            SettingsRow(
                title = "浏览 U 盘 / 文件夹",
                subtitle = if (folderSummary.folderCount == 0) {
                    "默认打开 U 盘根目录，点歌名即播"
                } else {
                    "默认 U 盘根目录 · 已选 ${folderSummary.folderCount} 个文件夹"
                },
                trailing = "浏览",
                onClick = onPickFolder,
            )
        }
        if (folderSummary.folderCount > 0 && onClearFolders != null) {
            RowDivider()
            SettingsRow(
                title = "移除已选文件夹",
                subtitle = "只移出扫描范围，不删文件",
                trailing = "移除",
                trailingAccent = false,
                onClick = onClearFolders,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PlaybackSection(
    playbackSpeed: Float,
    sleepTimerMinutes: Int,
    sleepActive: Boolean,
    sleepRemainingMs: Long,
    onSelectPlaybackSpeed: (Float) -> Unit,
    onSetSleepTimer: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MengYinTheme.colors
    SettingsSection(title = "播放", modifier = modifier, trailing = "倍速 · 定时") {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("播放速度", color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    Text(
                        "播客、长录音适用，重启保持",
                        color = colors.textSecondary,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                Text(
                    text = PlaybackOptions.formatSpeed(playbackSpeed),
                    color = colors.accent,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(start = 10.dp),
                )
            }
            FlowRow(
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PlaybackOptions.SPEED_OPTIONS.forEach { option ->
                    OptionChip(
                        label = PlaybackOptions.formatSpeed(option),
                        selected = abs(playbackSpeed - option) < 0.01f,
                        onClick = { onSelectPlaybackSpeed(option) },
                    )
                }
            }
        }
        RowDivider()
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("睡眠定时", color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    Text(
                        "结束前 8 秒渐弱音量并自动暂停",
                        color = colors.textSecondary,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                Text(
                    text = if (sleepActive) PlaybackOptions.formatRemaining(sleepRemainingMs) else "已关闭",
                    color = if (sleepActive) colors.accent else colors.textTertiary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(start = 10.dp),
                )
            }
            FlowRow(
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PlaybackOptions.SLEEP_MINUTE_OPTIONS.forEach { minutes ->
                    OptionChip(
                        label = if (minutes <= 0) "关闭" else "$minutes 分钟",
                        selected = if (minutes <= 0) !sleepActive && sleepTimerMinutes <= 0 else sleepTimerMinutes == minutes && sleepActive,
                        onClick = { onSetSleepTimer(minutes) },
                    )
                }
            }
        }
    }
}

@Composable
private fun CarSection(
    floatingLyricsEnabled: Boolean,
    overlayPermissionGranted: Boolean,
    onToggleFloatingLyrics: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SettingsSection(title = "车机专属", modifier = modifier, trailing = "行车场景") {
        SettingsToggleRow(
            title = "桌面悬浮歌词",
            subtitle = when {
                floatingLyricsEnabled -> "已开启 · 透明可拖动，不挡导航"
                !overlayPermissionGranted -> "点击开启并授予上层显示权限"
                else -> "透明可拖动，只显示当前歌词"
            },
            checked = floatingLyricsEnabled,
            onToggle = onToggleFloatingLyrics,
        )
        RowDivider()
        SettingsRow(
            title = "方向盘 / 面板实体按键",
            subtitle = "播放暂停 · 切歌 · 10 秒快进快退",
            trailing = "已支持",
            trailingAccent = false,
        )
        RowDivider()
        SettingsRow(
            title = "音频焦点",
            subtitle = "导航播报时压低，结束后恢复",
            trailing = "已启用",
            trailingAccent = false,
        )
        RowDivider()
        SettingsRow(
            title = "播放记忆",
            subtitle = "记住上次曲目与进度，启动后保持暂停不自动播放",
            trailing = "仅记忆",
            trailingAccent = false,
        )
    }
}

@Composable
private fun AudioEngineSection(
    audioSettings: AudioSettings,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    SettingsSection(title = "音效与播放内核", modifier = modifier, trailing = "插件化") {
        SettingsRow(
            title = "播放内核",
            subtitle = audioSettings.core.summary,
            trailing = audioSettings.core.label,
            onClick = onOpen,
        )
        RowDivider()
        SettingsRow(
            title = "DSP 音效",
            subtitle = buildString {
                append(if (audioSettings.dspEnabled) "DSP 已开启" else "DSP 已旁路")
                append(" · 10 段均衡 / 低音 / 空间感 / 限幅")
            },
            trailing = "进入",
            onClick = onOpen,
        )
        RowDivider()
        SettingsRow(
            title = "解码与输出",
            subtitle = "Media3 · JMAC · 16-bit PCM · AudioTrack",
            trailing = "已适配",
            trailingAccent = false,
        )
    }
}

@Composable
private fun AboutSection(modifier: Modifier = Modifier) {
    val uriHandler = LocalUriHandler.current
    val repoUrl = "https://github.com/fengxinz0536/MoYin-Muysic"
    SettingsSection(title = "关于", modifier = modifier, trailing = BuildConfig.VERSION_NAME) {
        SettingsRow(
            title = "${stringResource(R.string.brand_name)} ${BuildConfig.VERSION_NAME}",
            subtitle = "原生重构版 · Android 5.0+ / 32 & 64 位",
        )
        RowDivider()
        SettingsRow(
            title = "GitHub 仓库",
            subtitle = "github.com/fengxinz0536/MoYin-Muysic",
            subtitleLink = true,
            onClick = { runCatching { uriHandler.openUri(repoUrl) } },
        )
        RowDivider()
        SettingsRow(
            title = "参考与致谢",
            subtitle = "Musicolet · 洛雪音乐 · SmartisanMusic · Media3 · JMAC",
        )
    }
}

@Composable
private fun SettingsSection(
    title: String,
    modifier: Modifier = Modifier,
    trailing: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MengYinTheme.colors
    Column(modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                color = colors.textSecondary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            if (!trailing.isNullOrBlank()) {
                Text(text = trailing, color = colors.textTertiary, fontSize = 11.sp, maxLines = 1)
            }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(colors.surface),
            content = content,
        )
    }
}

@Composable
private fun RowDivider() {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp)
            .height(1.dp)
            .background(MengYinTheme.colors.divider),
    )
}

@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onToggle: () -> Unit,
) {
    val colors = MengYinTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 58.dp)
            .toggleable(value = checked, role = Role.Switch, onValueChange = { onToggle() })
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text(
                text = subtitle,
                color = colors.textSecondary,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Box(Modifier.width(12.dp))
        Box(
            modifier = Modifier
                .width(44.dp)
                .height(26.dp)
                .clip(RoundedCornerShape(13.dp))
                .background(if (checked) colors.accent else colors.surfaceVariant)
                .padding(3.dp),
            contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart,
        ) {
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(if (checked) colors.onAccent else colors.surfaceElevated),
            )
        }
    }
}

@Composable
private fun SettingsRow(
    title: String,
    subtitle: String,
    trailing: String? = null,
    trailingAccent: Boolean = true,
    subtitleLink: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val colors = MengYinTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 58.dp)
            .then(
                if (onClick != null) {
                    Modifier.clickable(role = Role.Button, onClick = onClick)
                } else {
                    Modifier
                }
            )
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text(
                text = subtitle,
                color = if (subtitleLink) colors.accent else colors.textSecondary,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                textDecoration = if (subtitleLink) TextDecoration.Underline else null,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        if (!trailing.isNullOrBlank()) {
            if (trailingAccent) {
                Text(
                    text = trailing,
                    color = colors.accent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    modifier = Modifier.padding(start = 12.dp),
                )
            } else {
                Box(
                    modifier = Modifier
                        .padding(start = 12.dp)
                        .clip(AppButtonShape)
                        .background(colors.surfaceVariant)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = trailing,
                        color = colors.textSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun OptionChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = MengYinTheme.colors
    val shape = AppButtonShape
    Box(
        modifier = Modifier
            .height(30.dp)
            .clip(shape)
            .background(if (selected) colors.accentSoft else colors.surfaceVariant)
            .then(if (selected) Modifier.border(1.dp, colors.accent.copy(alpha = 0.65f), shape) else Modifier)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (selected) colors.accent else colors.textSecondary,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
        )
    }
}

@Composable
private fun StatusChip(text: String) {
    val colors = MengYinTheme.colors
    Box(
        modifier = Modifier
            .height(26.dp)
            .clip(RoundedCornerShape(13.dp))
            .background(colors.accentSoft)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = text, color = colors.accent, fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

/** 专辑/搜索等空列表的统一占位卡片，避免整页只剩一行居中小字。 */
@Composable
internal fun LibraryEmptyPanel(
    icon: Int,
    title: String,
    body: String,
    modifier: Modifier = Modifier,
) {
    val colors = MengYinTheme.colors
    Column(
        modifier = modifier
            .widthIn(max = 520.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(colors.surface)
            .padding(horizontal = 24.dp, vertical = 26.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier.size(48.dp).clip(CircleShape).background(colors.accentSoft),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(icon),
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(24.dp),
            )
        }
        Text(
            text = title,
            color = colors.textPrimary,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 14.dp),
        )
        Text(
            text = body,
            color = colors.textSecondary,
            fontSize = 12.sp,
            lineHeight = 18.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}
