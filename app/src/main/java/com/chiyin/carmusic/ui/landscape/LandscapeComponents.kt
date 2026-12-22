package com.chiyin.carmusic.ui.landscape

import androidx.compose.ui.res.stringResource
import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import com.chiyin.carmusic.R
import com.chiyin.carmusic.data.ArtworkRepository
import com.chiyin.carmusic.data.Track
import com.chiyin.carmusic.playback.FolderCollection
import com.chiyin.carmusic.playback.PlayerUiState
import com.chiyin.carmusic.ui.components.BrandMark
import com.chiyin.carmusic.ui.components.CircleIconButton
import com.chiyin.carmusic.ui.components.ModeIconButton
import com.chiyin.carmusic.ui.components.PlayPauseButton
import com.chiyin.carmusic.ui.components.TrackCoverRounded
import com.chiyin.carmusic.ui.components.VinylRecord
import com.chiyin.carmusic.ui.portrait.PortraitTab
import com.chiyin.carmusic.ui.theme.AppButtonShape
import com.chiyin.carmusic.ui.theme.MengYinTheme
import com.chiyin.carmusic.ui.theme.Skin
import com.chiyin.carmusic.util.LyricLine
import com.chiyin.carmusic.util.formatDuration
import kotlin.math.abs

/* -------------------------------------------------------------------------- */
/*                               沉浸式背景                                    */
/* -------------------------------------------------------------------------- */

@Composable
internal fun AmbientBackdrop(
    track: Track?,
    skin: Skin,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    // 已加载过的曲目直接使用缓存，避免从歌曲页返回时背景先闪一下纯色再淡入。
    val bitmap by produceState<Bitmap?>(
        initialValue = track?.let { ArtworkRepository.cachedAmbient(it.id) },
        key1 = track?.id,
    ) {
        value = track?.let { runCatching { ArtworkRepository.loadAmbient(context, it) }.getOrNull() }
    }
    val base = when (skin) {
        Skin.DARK -> Brush.linearGradient(
            listOf(Color(0xFF4B3033), Color(0xFF25272C), Color(0xFF111214)),
        )
        Skin.SAKURA -> Brush.linearGradient(
            listOf(Color(0xFFF26B9B), Color(0xFFDF2E71), Color(0xFFB0134A)),
        )
        Skin.OCEAN -> Brush.linearGradient(
            listOf(Color(0xFF2FAFC4), Color(0xFF0E6A86), Color(0xFF083F59)),
        )
        Skin.FOREST -> Brush.linearGradient(
            listOf(Color(0xFF4BA772), Color(0xFF1A714A), Color(0xFF0B3F2B)),
        )
        Skin.LIGHT -> Brush.linearGradient(
            listOf(Color(0xFFFBF1E9), Color(0xFFF4F3F1), Color(0xFFE8E3DD)),
        )
    }
    Box(modifier.background(base)) {
        val bmp = bitmap
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                filterQuality = FilterQuality.High,
                modifier = Modifier.fillMaxSize(),
            )
        }
        // 封面图之上再叠一层皮肤同色系渐变遮罩，压低对比度，保证任意封面上的文字都清晰；
        // 无封面时减弱遮罩，让皮肤底色透出来。
        val overlay = when (skin) {
            Skin.DARK -> if (bmp != null) {
                Brush.verticalGradient(
                    0f to Color(0xA3131518),
                    0.45f to Color(0xAD1B1C1F),
                    1f to Color(0xDB0F1012),
                )
            } else {
                Brush.verticalGradient(
                    0f to Color(0x33131518),
                    0.5f to Color(0x66191A1D),
                    1f to Color(0xB30F1012),
                )
            }
            Skin.SAKURA -> if (bmp != null) {
                Brush.verticalGradient(
                    0f to Color(0xB3A5144E),
                    0.45f to Color(0xC7AE1450),
                    1f to Color(0xE09A0B3F),
                )
            } else {
                Brush.verticalGradient(
                    0f to Color(0x33A5144E),
                    0.5f to Color(0x66B31552),
                    1f to Color(0xB39B0B40),
                )
            }
            Skin.OCEAN -> if (bmp != null) {
                Brush.verticalGradient(
                    0f to Color(0xB3083750),
                    0.45f to Color(0xC7094A66),
                    1f to Color(0xE0063147),
                )
            } else {
                Brush.verticalGradient(
                    0f to Color(0x33083750),
                    0.5f to Color(0x66094A66),
                    1f to Color(0xB3063147),
                )
            }
            Skin.FOREST -> if (bmp != null) {
                Brush.verticalGradient(
                    0f to Color(0xB30A3B28),
                    0.45f to Color(0xC70D4E34),
                    1f to Color(0xE0083624),
                )
            } else {
                Brush.verticalGradient(
                    0f to Color(0x330A3B28),
                    0.5f to Color(0x660D4E34),
                    1f to Color(0xB3083624),
                )
            }
            Skin.LIGHT -> if (bmp != null) {
                Brush.verticalGradient(
                    0f to Color(0xC7F4F2EE),
                    0.45f to Color(0xD8F3F1EE),
                    1f to Color(0xEEF0EEEB),
                )
            } else {
                Brush.verticalGradient(
                    0f to Color(0x33F4F2EE),
                    0.5f to Color(0x66F3F1EE),
                    1f to Color(0xCCF0EEEB),
                )
            }
        }
        Box(Modifier.fillMaxSize().background(overlay))
    }
}

/* -------------------------------------------------------------------------- */
/*                               顶部导航                                      */
/* -------------------------------------------------------------------------- */

@Composable
internal fun LandscapeTopBar(
    selected: PortraitTab,
    skin: Skin,
    showLabels: Boolean,
    onSelect: (PortraitTab) -> Unit,
    onToggleSkin: () -> Unit,
    palette: StagePalette? = null,
    modifier: Modifier = Modifier,
) {
    val colors = MengYinTheme.colors
    val primaryText = palette?.textPrimary ?: colors.textPrimary
    val secondaryText = palette?.textSecondary ?: colors.textSecondary
    val accent = palette?.accent ?: colors.accent
    val onAccent = palette?.onAccent ?: colors.onAccent
    val hairline = palette?.divider ?: colors.divider
    val activePill = accent.copy(alpha = if (palette != null) 0.20f else 0.10f)
    val brandName = stringResource(R.string.brand_name)

    Column(modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().height(50.dp).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 品牌区：在资料库页面点按可回到正在播放；在播放页作为当前所在页标识。
            Row(
                modifier = Modifier
                    .clip(AppButtonShape)
                    .clickable(
                        enabled = selected != PortraitTab.PLAYBACK,
                        role = Role.Button,
                        onClickLabel = "返回正在播放",
                    ) { onSelect(PortraitTab.PLAYBACK) }
                    .semantics(mergeDescendants = true) {
                        if (selected != PortraitTab.PLAYBACK) contentDescription = "$brandName，返回正在播放"
                    }
                    .padding(start = 2.dp, end = 10.dp, top = 3.dp, bottom = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val brandMarkColor = palette?.brandMark ?: when (skin) {
                    Skin.LIGHT -> colors.textPrimary
                    else -> Color.White
                }
                BrandMark(
                    tint = brandMarkColor,
                    alpha = 0.5f,
                    height = if (showLabels) 24.dp else 20.dp,
                    modifier = Modifier.semantics {
                        if (selected == PortraitTab.PLAYBACK) contentDescription = brandName
                    },
                )
                Text(
                    text = brandName,
                    color = primaryText,
                    fontFamily = FontFamily.Serif,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = if (showLabels) 18.sp else 15.sp,
                    maxLines = 1,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
            Spacer(Modifier.weight(1f))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                listOf(
                    PortraitTab.SONGS,
                    PortraitTab.ALBUMS,
                    PortraitTab.SEARCH,
                    PortraitTab.SETTINGS,
                ).forEach { item ->
                    val active = item == selected
                    Row(
                        modifier = Modifier
                            .height(30.dp)
                            .clip(AppButtonShape)
                            .background(if (active) activePill else Color.Transparent)
                            .clickable(role = Role.Button) { onSelect(item) }
                            .semantics { this.selected = active }
                            .padding(horizontal = if (showLabels) 10.dp else 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            painter = painterResource(item.icon),
                            contentDescription = if (showLabels) null else item.label,
                            tint = if (active) accent else secondaryText,
                            modifier = Modifier.size(18.dp),
                        )
                        if (showLabels) {
                            Text(
                                text = item.label,
                                color = if (active) accent else secondaryText,
                                fontSize = 12.sp,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                maxLines = 1,
                                modifier = Modifier.padding(start = 5.dp),
                            )
                        }
                    }
                }
                Box(
                    Modifier.padding(horizontal = 4.dp).width(1.dp).height(16.dp).background(hairline)
                )
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button, onClick = onToggleSkin),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_sun),
                        contentDescription = "切换皮肤，当前${skin.label}，下一款${skin.next().label}",
                        tint = secondaryText,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
        if (palette == null) {
            Box(Modifier.fillMaxWidth().height(1.dp).background(hairline))
        }
    }
}

/* -------------------------------------------------------------------------- */
/*                              黑胶唱片舞台                                   */
/* -------------------------------------------------------------------------- */

@Composable
internal fun LandscapeVinyl(
    track: Track?,
    isPlaying: Boolean,
    size: Dp,
    palette: StagePalette,
    modifier: Modifier = Modifier,
) {
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val radius = this.size.minDimension / 2f
            val haloColors = if (palette.isDark) {
                listOf(Color.White.copy(alpha = 0.15f), Color.White.copy(alpha = 0.035f))
            } else {
                listOf(Color.White.copy(alpha = 0.68f), Color.White.copy(alpha = 0.22f))
            }
            drawCircle(
                brush = Brush.radialGradient(
                    colors = haloColors,
                    center = Offset(this.size.width * 0.38f, this.size.height * 0.30f),
                    radius = radius * 1.3f,
                ),
                radius = radius,
            )
            val ringColor = if (palette.isDark) Color.White.copy(alpha = 0.15f) else Color.White.copy(alpha = 0.78f)
            drawCircle(
                color = ringColor,
                radius = radius - 0.8.dp.toPx(),
                style = Stroke(width = 1.2.dp.toPx()),
            )
            drawCircle(
                color = ringColor.copy(alpha = ringColor.alpha * 0.55f),
                radius = radius * 0.925f,
                style = Stroke(width = 0.8.dp.toPx()),
            )
        }
        if (palette.haloColors.isNotEmpty()) {
            Canvas(Modifier.fillMaxSize()) {
                val radius = size.toPx() / 2f
                drawCircle(
                    brush = Brush.sweepGradient(palette.haloColors),
                    radius = radius * 0.74f,
                    style = Stroke(width = radius * 0.032f),
                )
            }
        }
        // 复用竖屏同一套旋转黑胶与封面逻辑，横屏去掉拟物唱针，保持参考图的简洁大唱片。
        VinylRecord(
            track = track,
            isPlaying = isPlaying,
            size = size * 0.86f,
        )
    }
}

/* -------------------------------------------------------------------------- */
/*                               播放控制                                      */
/* -------------------------------------------------------------------------- */

@Composable
internal fun LandscapeTransportControls(
    state: PlayerUiState,
    compact: Boolean,
    tablet: Boolean,
    onTogglePlay: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onShuffle: () -> Unit,
    onRepeat: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val hasTrack = state.current != null
    val mainSize = when {
        tablet -> 70.dp
        compact -> 56.dp
        else -> 64.dp
    }
    val secondarySize = when {
        tablet -> 48.dp
        compact -> 44.dp
        else -> 46.dp
    }
    // 车机宽屏下把五个播放按钮的间距拉大，避免误触并让上一首 / 播放 / 下一首层级更清楚。
    val gap = when {
        tablet -> 20.dp
        compact -> 10.dp
        else -> 14.dp
    }
    val primaryIcon = when {
        tablet -> 27.dp
        compact -> 22.dp
        else -> 23.dp
    }
    val modeIcon = when {
        tablet -> 23.dp
        compact -> 20.dp
        else -> 21.dp
    }
    val repeatDescription = when (state.repeatMode) {
        Player.REPEAT_MODE_ONE -> "单曲循环，点按切换为顺序播放"
        Player.REPEAT_MODE_ALL -> "列表循环，点按切换为单曲循环"
        else -> "顺序播放，点按切换为列表循环"
    }
    val repeatIcon = when (state.repeatMode) {
        Player.REPEAT_MODE_ONE -> R.drawable.ic_repeat_one
        Player.REPEAT_MODE_ALL -> R.drawable.ic_repeat_all
        else -> R.drawable.ic_order_play
    }
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(gap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ModeIconButton(
            painter = painterResource(R.drawable.ic_shuffle),
            contentDescription = if (state.shuffle) "随机播放，已开启" else "随机播放，已关闭",
            active = state.shuffle,
            onClick = onShuffle,
            size = secondarySize,
            iconSize = modeIcon,
            enabled = hasTrack,
        )
        LandscapeIconButton(
            icon = R.drawable.ic_skip_previous,
            contentDescription = "上一首",
            onClick = onPrevious,
            size = secondarySize,
            iconSize = primaryIcon,
            enabled = hasTrack,
        )
        LandscapePlayButton(
            isPlaying = state.isPlaying && hasTrack,
            enabled = hasTrack,
            onClick = onTogglePlay,
            size = mainSize,
        )
        LandscapeIconButton(
            icon = R.drawable.ic_skip_next,
            contentDescription = "下一首",
            onClick = onNext,
            size = secondarySize,
            iconSize = primaryIcon,
            enabled = hasTrack,
        )
        ModeIconButton(
            painter = painterResource(repeatIcon),
            contentDescription = repeatDescription,
            active = state.repeatMode != Player.REPEAT_MODE_OFF,
            onClick = onRepeat,
            size = secondarySize,
            iconSize = modeIcon,
            enabled = hasTrack,
        )
    }
}

@Composable
private fun LandscapeIconButton(
    icon: Int,
    contentDescription: String,
    onClick: () -> Unit,
    size: Dp,
    iconSize: Dp,
    enabled: Boolean = true,
) {
    // 与竖屏共用同一套圆形按钮（渐变表面 + 细描边 + 轻阴影），保证横竖屏切换不换脸。
    CircleIconButton(
        painter = painterResource(icon),
        contentDescription = contentDescription,
        onClick = onClick,
        size = size,
        iconSize = iconSize,
        tint = MengYinTheme.colors.textPrimary,
        enabled = enabled,
    )
}

@Composable
private fun LandscapePlayButton(
    isPlaying: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    size: Dp,
) {
    // 复用竖屏 PlayPauseButton：同一渐变圆面、阴影、描边与播放/暂停图标比例。
    PlayPauseButton(
        isPlaying = isPlaying && enabled,
        onClick = onClick,
        size = size,
        enabled = enabled,
    )
}

/* -------------------------------------------------------------------------- */
/*                               播放进度条                                    */
/* -------------------------------------------------------------------------- */

@Composable
internal fun ImmersiveSeekBar(
    positionMs: Long,
    durationMs: Long,
    onSeek: (Long) -> Unit,
    palette: StagePalette,
    compact: Boolean,
    modifier: Modifier = Modifier,
) {
    val safeDuration = durationMs.coerceAtLeast(0L)
    var dragFraction by remember(safeDuration) { mutableStateOf<Float?>(null) }
    val positionFraction = if (safeDuration > 0L) {
        (positionMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val shownFraction = dragFraction ?: positionFraction
    val shownPosition = (shownFraction * safeDuration).toLong()
    val latestOnSeek by rememberUpdatedState(onSeek)
    val timeFontSize = if (compact) 11.sp else 13.sp
    val timeWidth = if (safeDuration >= 3_600_000L) 52.dp else 38.dp
    val stateText = "${formatDuration(shownPosition)} / ${formatDuration(safeDuration)}"

    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = formatDuration(shownPosition),
            color = palette.textSecondary,
            fontSize = timeFontSize,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            softWrap = false,
            textAlign = TextAlign.Start,
            modifier = Modifier.widthIn(min = timeWidth),
        )
        Spacer(Modifier.width(if (compact) 6.dp else 10.dp))
        Box(
            modifier = Modifier
                .weight(1f)
                .height(32.dp)
                .semantics {
                    contentDescription = "播放进度"
                    stateDescription = stateText
                    if (safeDuration > 0L) {
                        progressBarRangeInfo = ProgressBarRangeInfo(
                            current = shownPosition.toFloat(),
                            range = 0f..safeDuration.toFloat(),
                        )
                        setProgress { target ->
                            latestOnSeek(target.toLong().coerceIn(0L, safeDuration))
                            true
                        }
                    }
                }
                .pointerInput(safeDuration) {
                    if (safeDuration <= 0L) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val width = size.width.coerceAtLeast(1).toFloat()
                        dragFraction = (down.position.x / width).coerceIn(0f, 1f)
                        down.consume()
                        drag(down.id) { change ->
                            dragFraction = (change.position.x / width).coerceIn(0f, 1f)
                            change.consume()
                        }
                        dragFraction?.let { fraction ->
                            latestOnSeek((fraction * safeDuration).toLong())
                        }
                        dragFraction = null
                    }
                },
            contentAlignment = Alignment.CenterStart,
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val width = size.width
                val centerY = size.height / 2f
                val trackHeight = if (compact) 2.5.dp.toPx() else 3.dp.toPx()
                val radius = trackHeight / 2f
                drawRoundRect(
                    color = palette.sliderTrack,
                    topLeft = Offset(0f, centerY - radius),
                    size = Size(width, trackHeight),
                    cornerRadius = CornerRadius(radius, radius),
                )
                val activeWidth = width * shownFraction
                if (activeWidth > 0.5f) {
                    drawRoundRect(
                        color = palette.accent,
                        topLeft = Offset(0f, centerY - radius),
                        size = Size(activeWidth, trackHeight),
                        cornerRadius = CornerRadius(radius, radius),
                    )
                }
                if (safeDuration > 0L) {
                    val center = Offset(activeWidth.coerceIn(0f, width), centerY)
                    val outerRadius = if (compact) 6.5.dp.toPx() else 8.dp.toPx()
                    drawCircle(
                        color = Color.Black.copy(alpha = if (palette.isDark) 0.28f else 0.14f),
                        radius = outerRadius + 1.dp.toPx(),
                        center = center,
                    )
                    drawCircle(color = palette.sliderThumb, radius = outerRadius, center = center)
                    drawCircle(
                        color = palette.sliderThumbCore,
                        radius = outerRadius * 0.40f,
                        center = center,
                    )
                }
            }
        }
        Spacer(Modifier.width(if (compact) 6.dp else 10.dp))
        Text(
            text = formatDuration(safeDuration),
            color = palette.textSecondary,
            fontSize = timeFontSize,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            softWrap = false,
            textAlign = TextAlign.End,
            modifier = Modifier.widthIn(min = timeWidth),
        )
    }
}

/* -------------------------------------------------------------------------- */
/*                         右侧切换：歌词 / 播放列表                            */
/* -------------------------------------------------------------------------- */

@Composable
internal fun RightPaneSwitcher(
    pane: Int,
    palette: StagePalette,
    compact: Boolean,
    tablet: Boolean,
    showReload: Boolean,
    reloadEnabled: Boolean,
    onReload: () -> Unit,
    onSelectPane: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val labelSize = when {
        tablet -> 12.sp
        compact -> 10.sp
        else -> 11.sp
    }
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RightPaneTab(
                label = "歌词",
                selected = pane == 0,
                palette = palette,
                fontSize = labelSize,
                compact = compact,
                first = true,
                onClick = { onSelectPane(0) },
            )
            Box(
                Modifier
                    .width(1.dp)
                    .height(if (compact) 10.dp else 12.dp)
                    .background(palette.divider)
            )
            RightPaneTab(
                label = "播放列表",
                selected = pane == 1,
                palette = palette,
                fontSize = labelSize,
                compact = compact,
                first = false,
                onClick = { onSelectPane(1) },
            )
        }
        Spacer(Modifier.weight(1f))
        if (showReload) {
            val refreshIconSize = when {
                compact -> 12.dp
                tablet -> 14.dp
                else -> 13.dp
            }
            val refreshTint = if (reloadEnabled) palette.textPrimary else palette.controlDisabled
            Box(
                modifier = Modifier
                    .size(refreshIconSize + 5.dp)
                    .clip(CircleShape)
                    .clickable(
                        enabled = reloadEnabled,
                        role = Role.Button,
                        onClick = onReload,
                    )
                    .semantics { contentDescription = "重新加载歌词，切换在线渠道" },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_refresh),
                    contentDescription = null,
                    tint = refreshTint,
                    modifier = Modifier.size(refreshIconSize),
                )
            }
        }
    }
}

@Composable
private fun RightPaneTab(
    label: String,
    selected: Boolean,
    palette: StagePalette,
    fontSize: TextUnit,
    compact: Boolean,
    first: Boolean,
    onClick: () -> Unit,
) {
    val tint = if (selected) palette.textPrimary else palette.controlMuted
    Text(
        text = label,
        color = tint,
        fontSize = fontSize,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        maxLines = 1,
        softWrap = false,
        modifier = Modifier
            .clip(AppButtonShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(
                start = if (first) 0.dp else if (compact) 8.dp else 10.dp,
                end = if (compact) 8.dp else 10.dp,
                top = if (compact) 4.dp else 5.dp,
                bottom = if (compact) 4.dp else 5.dp,
            ),
    )
}

@Composable
internal fun LandscapeQueuePanel(
    queue: List<Track>,
    currentId: Long?,
    isOnline: Boolean,
    palette: StagePalette,
    compact: Boolean,
    tablet: Boolean,
    onPlayQueueIndex: (Int) -> Unit,
    onRemoveQueueIndex: (Int) -> Unit = {},
    localTracks: List<Track> = emptyList(),
    folderCollections: List<FolderCollection> = emptyList(),
    onAddTracksToQueue: (List<Track>) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var showAddDialog by remember { mutableStateOf(false) }
    if (showAddDialog) {
        AddLocalMusicDialog(
            tracks = localTracks,
            folderCollections = folderCollections,
            onAdd = onAddTracksToQueue,
            onDismiss = { showAddDialog = false },
        )
    }
    if (queue.isEmpty()) {
        Box(modifier, contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    painter = painterResource(R.drawable.ic_queue),
                    contentDescription = null,
                    tint = palette.textTertiary,
                    modifier = Modifier.size(if (compact) 28.dp else 36.dp),
                )
                Text(
                    text = "当前没有播放列表",
                    color = palette.textSecondary,
                    fontSize = if (compact) 15.sp else 18.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Text(
                    text = "从歌曲或文件夹点一首歌，或添加本地音乐到播放列表",
                    color = palette.textTertiary,
                    fontSize = if (compact) 11.sp else 13.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 4.dp, start = 24.dp, end = 24.dp),
                )
                if (localTracks.isNotEmpty() || folderCollections.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .padding(top = 10.dp)
                            .clip(AppButtonShape)
                            .background(palette.accent)
                            .clickable(role = Role.Button) { showAddDialog = true }
                            .padding(horizontal = 14.dp, vertical = if (compact) 5.dp else 7.dp),
                    ) {
                        Text(
                            text = "＋ 添加本地音乐",
                            color = palette.onAccent,
                            fontSize = if (compact) 12.sp else 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        }
        return
    }
    val listState = rememberLazyListState()
    val currentIndex = remember(queue, currentId) { queue.indexOfFirst { it.id == currentId } }
    LaunchedEffect(currentId, queue.size) {
        if (currentIndex >= 0) {
            listState.scrollToItem((currentIndex - 1).coerceAtLeast(0))
        }
    }
    Column(modifier) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = if (compact) 1.dp else 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = if (isOnline) "当前播放列表" else "离线 · 当前播放列表",
                color = palette.textSecondary,
                fontSize = if (compact) 10.sp else 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "${queue.size} 首 · ${formatDuration(queue.sumOf { it.durationMs })}",
                color = palette.textTertiary,
                fontSize = if (compact) 10.sp else 11.sp,
                maxLines = 1,
                softWrap = false,
            )
            if (localTracks.isNotEmpty() || folderCollections.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .padding(start = 4.dp)
                        .size(if (compact) 24.dp else 28.dp)
                        .clip(CircleShape)
                        .clickable(role = Role.Button, onClickLabel = "添加本地音乐到播放列表") { showAddDialog = true },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_add),
                        contentDescription = "添加本地音乐到播放列表",
                        tint = palette.accent,
                        modifier = Modifier.size(if (compact) 14.dp else 16.dp),
                    )
                }
            }
        }
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(top = 1.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 1.dp else 3.dp),
        ) {
            itemsIndexed(queue, key = { index, track -> "${track.id}-$index" }) { index, track ->
                val active = index == currentIndex
                val shape = AppButtonShape
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shape)
                        .background(if (active) palette.accent.copy(alpha = 0.18f) else Color.Transparent)
                        .clickable(role = Role.Button, onClickLabel = "播放${track.title}") {
                            onPlayQueueIndex(index)
                        }
                        .semantics { selected = active }
                        .padding(
                            horizontal = 9.dp,
                            vertical = if (compact) 5.dp else if (tablet) 9.dp else 7.dp,
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.width(22.dp), contentAlignment = Alignment.Center) {
                        if (active) {
                            Icon(
                                painter = painterResource(R.drawable.ic_music),
                                contentDescription = "正在播放",
                                tint = palette.accent,
                                modifier = Modifier.size(if (compact) 14.dp else 16.dp),
                            )
                        } else {
                            Text(
                                text = "${index + 1}",
                                color = palette.textTertiary,
                                fontSize = if (compact) 10.sp else 11.sp,
                                maxLines = 1,
                            )
                        }
                    }
                    Column(Modifier.weight(1f).padding(start = 5.dp)) {
                        Text(
                            text = track.title,
                            color = if (active) palette.accent else palette.textPrimary,
                            fontSize = if (compact) 13.sp else if (tablet) 15.sp else 14.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!compact) {
                            Text(
                                text = track.artist,
                                color = palette.textSecondary,
                                fontSize = if (tablet) 12.sp else 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 1.dp),
                            )
                        }
                    }
                    Text(
                        text = formatDuration(track.durationMs),
                        color = palette.textTertiary,
                        fontSize = if (compact) 10.sp else 11.sp,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                    Box(
                        modifier = Modifier
                            .padding(start = 2.dp)
                            .size(if (compact) 24.dp else 28.dp)
                            .clip(CircleShape)
                            .clickable(role = Role.Button, onClickLabel = "从播放列表移除${track.title}") {
                                onRemoveQueueIndex(index)
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_close),
                            contentDescription = "从播放列表移除${track.title}",
                            tint = palette.textTertiary,
                            modifier = Modifier.size(if (compact) 12.dp else 14.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AddLocalMusicDialog(
    tracks: List<Track>,
    folderCollections: List<FolderCollection>,
    onAdd: (List<Track>) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = MengYinTheme.colors
    val localOnly = remember(tracks) { tracks.filter { it.id >= 0L } }
    val options = remember(tracks, folderCollections, localOnly) {
        buildList {
            if (tracks.isNotEmpty()) add("全部本地歌曲" to tracks)
            if (localOnly.isNotEmpty() && localOnly.size != tracks.size) add("仅本机扫描歌曲" to localOnly)
            folderCollections.forEach { folder ->
                if (folder.tracks.isNotEmpty()) add(folder.name to folder.tracks)
            }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surface,
        title = {
            Text(
                text = "添加本地音乐到播放列表",
                color = colors.textPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
            )
        },
        text = {
            Column(Modifier.heightIn(max = 190.dp).verticalScroll(rememberScrollState())) {
                Text(
                    text = "选择要批量加入当前播放列表的本地来源，已在列表里的歌曲会自动跳过，不会移动或复制音乐文件。",
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
                if (options.isEmpty()) {
                    Text("还没有可添加的本地歌曲", color = colors.textTertiary, fontSize = 13.sp)
                }
                options.forEach { (label, list) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(AppButtonShape)
                            .clickable(role = Role.Button) {
                                onAdd(list)
                                onDismiss()
                            }
                            .padding(horizontal = 10.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_queue),
                            contentDescription = null,
                            tint = colors.accent,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = label,
                            color = colors.textPrimary,
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f).padding(start = 8.dp),
                        )
                        Text(
                            text = "${list.size} 首",
                            color = colors.textTertiary,
                            fontSize = 12.sp,
                            softWrap = false,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭", color = colors.textSecondary)
            }
        },
    )
}

/* -------------------------------------------------------------------------- */
/*                               滚动歌词                                      */
/* -------------------------------------------------------------------------- */

@Composable
internal fun LandscapeLyricsPanel(
    lines: List<LyricLine>,
    activeIndex: Int,
    hasTrack: Boolean,
    isLoading: Boolean = false,
    palette: StagePalette,
    compact: Boolean,
    tablet: Boolean,
    modifier: Modifier = Modifier,
) {
    if (lines.isEmpty()) {
        Box(modifier, contentAlignment = Alignment.Center) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
            ) {
                if (isLoading && hasTrack) {
                    androidx.compose.material3.CircularProgressIndicator(
                        color = palette.accent,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(if (compact) 24.dp else 30.dp),
                    )
                } else {
                    Icon(
                        painter = painterResource(R.drawable.ic_lyrics),
                        contentDescription = null,
                        tint = palette.textTertiary,
                        modifier = Modifier.size(if (compact) 28.dp else 36.dp),
                    )
                }
                Text(
                    text = when {
                        !hasTrack -> "选一首歌开始播放"
                        isLoading -> "正在匹配歌词…"
                        else -> "暂无歌词"
                    },
                    color = palette.textSecondary,
                    fontSize = if (compact) 15.sp else if (tablet) 21.sp else 18.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(top = if (compact) 8.dp else 12.dp),
                )
                Text(
                    text = when {
                        !hasTrack -> "点按顶部「歌曲」进入本地音乐库"
                        isLoading -> "联网搜索同步歌词中"
                        else -> "未找到匹配歌词，可将同名 .lrc 文件放入歌曲目录"
                    },
                    color = palette.textTertiary,
                    fontSize = if (compact) 11.sp else 13.sp,
                    lineHeight = if (compact) 16.sp else 19.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
        return
    }

    val activeSize: TextUnit = when {
        tablet -> 23.sp
        compact -> 16.sp
        else -> 19.sp
    }
    val inactiveSize: TextUnit = when {
        tablet -> 21.sp
        compact -> 15.sp
        else -> 18.sp
    }
    key(lines) {
        BoxWithConstraints(modifier) {
            val viewportHeightPx = constraints.maxHeight.toFloat()
            val halfViewportHeight = maxHeight / 2
            val scrollState = rememberScrollState()
            val offsets = remember { HashMap<Int, Pair<Int, Int>>() }
            var measuredVersion by remember { mutableStateOf(0) }
            var settled by remember { mutableStateOf(false) }

            val fadeHeight = if (compact) 22.dp else 36.dp
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clipToBounds()
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        // 上下边缘渐隐：滚动到边界只露出一半的歌词行会柔和淡出，不会硬切在分割线上。
                        val fadeFraction = (fadeHeight.toPx() / size.height.coerceAtLeast(1f))
                            .coerceIn(0f, 0.25f)
                        drawRect(
                            brush = Brush.verticalGradient(
                                0f to Color.Transparent,
                                fadeFraction to Color.Black,
                                1f - fadeFraction to Color.Black,
                                1f to Color.Transparent,
                            ),
                            blendMode = BlendMode.DstIn,
                        )
                    },
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(scrollState),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Spacer(Modifier.height(halfViewportHeight))
                    lines.forEachIndexed { index, line ->
                        val active = index == activeIndex
                        val distance = abs(index - activeIndex)
                        val alpha = (1f - distance * 0.13f).coerceIn(0.24f, 0.92f)
                        // 用外层 Box 记录每一句的真实位置，才能把当前句滚到视窗中心，
                        // 同时保留它上方和下方的歌词行（参考平板播放器的滚动歌词效果）。
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .onGloballyPositioned { coords ->
                                    val top = coords.positionInParent().y.toInt()
                                    val height = coords.size.height
                                    val previous = offsets.put(index, top to height)
                                    if (previous == null || previous.second != height) {
                                        measuredVersion++
                                    }
                                },
                        ) {
                            Text(
                                text = line.text,
                                color = if (active) palette.lyricActive else palette.lyricInactive.copy(alpha = alpha),
                                fontSize = if (active) activeSize else inactiveSize,
                                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                lineHeight = (if (active) activeSize.value * 1.45f else inactiveSize.value * 1.45f).sp,
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        horizontal = if (compact) 10.dp else 24.dp,
                                        vertical = when {
                                            compact && active -> 5.dp
                                            compact -> 3.dp
                                            active -> 8.dp
                                            else -> 5.dp
                                        },
                                    ),
                            )
                        }
                    }
                    Spacer(Modifier.height(halfViewportHeight))
                }
            }
            LaunchedEffect(activeIndex, lines.size, measuredVersion, viewportHeightPx) {
                if (lines.isEmpty()) return@LaunchedEffect
                val targetIndex = activeIndex.coerceIn(0, lines.lastIndex)
                val metrics = offsets[targetIndex] ?: return@LaunchedEffect
                val target = (metrics.first + metrics.second / 2f - viewportHeightPx / 2f)
                    .toInt()
                    .coerceAtLeast(0)
                if (!settled) {
                    // 首次载入或切歌直接定位到正在唱的一句，不让列表从开头快速滚过来。
                    scrollState.scrollTo(target)
                    settled = true
                } else if (kotlin.math.abs(scrollState.value - target) > 2) {
                    scrollState.animateScrollTo(target)
                }
            }
        }
    }
}

/* -------------------------------------------------------------------------- */
/*                         资料库页面底部迷你播放条                             */
/* -------------------------------------------------------------------------- */

@Composable
internal fun LandscapeMiniPlayer(
    state: PlayerUiState,
    onOpen: () -> Unit,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MengYinTheme.colors
    val track = state.current ?: return
    val fraction = if (state.durationMs > 0L) {
        (state.positionMs.toFloat() / state.durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(colors.surface)
            .clickable(
                role = Role.Button,
                onClickLabel = "打开正在播放",
                onClick = onOpen,
            ),
    ) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.divider))
        Row(
            modifier = Modifier.fillMaxWidth().height(54.dp).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TrackCoverRounded(track, 38.dp)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(
                    text = track.title,
                    color = colors.textPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = track.artist,
                    color = colors.textSecondary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onTogglePlay),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(if (state.isPlaying) R.drawable.ic_pause else R.drawable.ic_play),
                    contentDescription = if (state.isPlaying) "暂停" else "播放",
                    tint = colors.textPrimary,
                    modifier = Modifier.size(20.dp),
                )
            }
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onNext),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_skip_next),
                    contentDescription = "下一首",
                    tint = colors.textPrimary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        Box(Modifier.fillMaxWidth().height(2.dp).background(colors.divider.copy(alpha = 0.7f))) {
            Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(colors.accent))
        }
    }
}
