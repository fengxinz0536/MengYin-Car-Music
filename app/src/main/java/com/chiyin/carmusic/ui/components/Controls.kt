package com.chiyin.carmusic.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chiyin.carmusic.R
import com.chiyin.carmusic.playback.PlayerUiState
import com.chiyin.carmusic.ui.theme.MengYinTheme
import com.chiyin.carmusic.util.formatDuration

@Composable
fun CircleIconButton(
    painter: Painter,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    iconSize: Dp = 22.dp,
    tint: androidx.compose.ui.graphics.Color = MengYinTheme.colors.textPrimary,
    enabled: Boolean = true,
    selected: Boolean = false,
) {
    val colors = MengYinTheme.colors
    val fillBrush = if (selected) {
        Brush.verticalGradient(listOf(colors.accentSoft, colors.accentSoft))
    } else {
        Brush.verticalGradient(listOf(colors.surfaceElevated, colors.surface))
    }
    val borderColor = if (selected) colors.accent.copy(alpha = 0.6f) else colors.divider.copy(alpha = 0.8f)
    val iconTint = when {
        !enabled -> colors.textTertiary
        selected -> colors.accent
        else -> tint
    }
    Box(
        modifier = modifier
            .size(size)
            .shadow(6.dp, CircleShape, clip = false)
            .clip(CircleShape)
            .background(fillBrush)
            .border(1.dp, borderColor, CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painter,
            contentDescription = contentDescription,
            tint = iconTint,
            modifier = Modifier.size(iconSize),
        )
    }
}

/**
 * 横竖屏共用的播放模式按钮（顺序 / 列表循环 / 单曲循环 / 随机）。
 * 仅用标准图标和主题高亮表达开关状态，不叠加中文标签；内容描述只给读屏与长按提示。
 */
@Composable
fun ModeIconButton(
    painter: Painter,
    contentDescription: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    iconSize: Dp = 22.dp,
    enabled: Boolean = true,
) {
    val colors = MengYinTheme.colors
    val iconTint = when {
        !enabled -> colors.textTertiary
        active -> colors.accent
        else -> colors.textSecondary
    }
    // 随机 / 循环模式按钮不画圆形底纹和阴影，只保留图标与播放态强调色。
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painter,
            contentDescription = contentDescription,
            tint = iconTint,
            modifier = Modifier.size(iconSize),
        )
    }
}

@Composable
fun PlayPauseButton(
    isPlaying: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 68.dp,
    enabled: Boolean = true,
) {
    CircleIconButton(
        painter = painterResource(if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play),
        contentDescription = if (isPlaying) "暂停" else "播放",
        onClick = onClick,
        modifier = modifier,
        size = size,
        iconSize = size * 0.38f,
        enabled = enabled,
    )
}

@Composable
fun PlaybackProgress(
    positionMs: Long,
    durationMs: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    showRemaining: Boolean = true,
) {
    val colors = MengYinTheme.colors
    val safeDuration = durationMs.coerceAtLeast(0L)
    var dragValue by remember(safeDuration) { mutableStateOf<Float?>(null) }
    val value = (dragValue ?: positionMs.toFloat()).coerceIn(0f, safeDuration.coerceAtLeast(1L).toFloat())
    Column(modifier = modifier) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = formatDuration(value.toLong()),
                color = colors.textSecondary,
                fontSize = 12.sp,
            )
            Slider(
                value = value,
                onValueChange = { dragValue = it },
                onValueChangeFinished = {
                    dragValue?.let { onSeek(it.toLong()) }
                    dragValue = null
                },
                valueRange = 0f..safeDuration.coerceAtLeast(1L).toFloat(),
                enabled = safeDuration > 0L,
                modifier = Modifier.weight(1f).padding(horizontal = 6.dp),
                colors = SliderDefaults.colors(
                    thumbColor = colors.surface,
                    activeTrackColor = colors.textSecondary,
                    inactiveTrackColor = colors.divider,
                    disabledThumbColor = colors.surface,
                    disabledActiveTrackColor = colors.divider,
                    disabledInactiveTrackColor = colors.divider,
                ),
            )
            if (showRemaining) {
                Text(
                    text = "-${formatDuration((safeDuration - value.toLong()).coerceAtLeast(0L))}",
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                )
            }
        }
    }
}

@Composable
fun SmartisanHeader(
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
    leftPainter: Painter? = null,
    onLeftClick: (() -> Unit)? = null,
    trailing: @Composable () -> Unit = {},
) {
    val colors = MengYinTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(64.dp)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
            if (leftPainter != null && onLeftClick != null) {
                Icon(
                    painter = leftPainter,
                    contentDescription = "返回",
                    tint = colors.textSecondary,
                    modifier = Modifier.size(26.dp).clip(CircleShape).clickable(onClick = onLeftClick),
                )
            }
        }
        Column(
            modifier = Modifier.weight(1f),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            MarqueeText(
                text = title,
                style = TextStyle(
                    color = colors.textPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Row(
            modifier = Modifier.size(44.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            trailing()
        }
    }
}

@Composable
fun MiniPlayerBar(
    state: PlayerUiState,
    onOpen: () -> Unit,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MengYinTheme.colors
    val track = state.current ?: return
    Column(modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.divider))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.surface)
                .clickable(onClick = onOpen)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TrackCoverRounded(track, 46.dp, allowOnline = true)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(
                    text = track.title,
                    color = colors.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = track.artist,
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            CircleIconButton(
                painter = painterResource(if (state.isPlaying) R.drawable.ic_pause else R.drawable.ic_play),
                contentDescription = if (state.isPlaying) "暂停" else "播放",
                onClick = onTogglePlay,
                size = 38.dp,
                iconSize = 18.dp,
            )
            Row(Modifier.size(8.dp)) {}
            CircleIconButton(
                painter = painterResource(R.drawable.ic_skip_next),
                contentDescription = "下一首",
                onClick = onNext,
                size = 38.dp,
                iconSize = 18.dp,
            )
        }
    }
}