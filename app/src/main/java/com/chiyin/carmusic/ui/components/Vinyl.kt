package com.chiyin.carmusic.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.chiyin.carmusic.data.Track
import com.chiyin.carmusic.ui.theme.MengYinTheme
import kotlinx.coroutines.isActive

/**
 * 纯唱片黑胶视觉（竖屏与横屏统一，不再绘制唱针）。
 * 旋转只发生在 graphicsLayer 上，并限制到约 30fps，降低老车机的每帧绘制压力。
 */
@Composable
fun VinylRecord(
    track: Track?,
    isPlaying: Boolean,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val colors = MengYinTheme.colors
    var angle by remember(track?.id) { mutableFloatStateOf(0f) }
    LaunchedEffect(isPlaying, track?.id) {
        if (!isPlaying) return@LaunchedEffect
        var last = withFrameNanos { it }
        var accumulated = 0f
        while (isActive) {
            val now = withFrameNanos { it }
            val dt = (now - last) / 1_000_000_000f
            last = now
            accumulated += dt
            if (accumulated >= 0.033f) {
                angle = (angle + accumulated * 20f) % 360f
                accumulated = 0f
            }
        }
    }

    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .shadow(10.dp, CircleShape, clip = false)
                .clip(CircleShape)
                .background(colors.vinyl)
                .graphicsLayer { rotationZ = angle },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val radius = this.size.minDimension / 2f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(colors.vinylHighlight, colors.vinyl, Color.Black),
                        center = Offset(this.size.width * 0.38f, this.size.height * 0.34f),
                        radius = radius * 1.45f,
                    ),
                    radius = radius,
                )
                // 外圈唱片边沿
                drawCircle(
                    color = colors.vinylRim,
                    radius = radius - 1.dp.toPx(),
                    style = Stroke(width = 1.2.dp.toPx()),
                )
                // 同心唱片纹路
                var groove = radius * 0.94f
                var i = 0
                while (groove > radius * 0.52f) {
                    drawCircle(
                        color = Color.White.copy(alpha = if (i % 2 == 0) 0.055f else 0.025f),
                        radius = groove,
                        style = Stroke(width = 1.1.dp.toPx()),
                    )
                    groove -= radius * 0.035f
                    i++
                }
                // 主题皮肤的虹彩光环，呼应各自配色方案的唱片边缘。
                if (colors.vinylHaloColors.isNotEmpty()) {
                    drawCircle(
                        brush = Brush.sweepGradient(colors.vinylHaloColors),
                        radius = radius * 0.79f,
                        style = Stroke(width = radius * 0.045f),
                    )
                }
                // 唱片高光弧线
                drawArc(
                    color = Color.White.copy(alpha = 0.10f),
                    startAngle = 202f,
                    sweepAngle = 46f,
                    useCenter = false,
                    topLeft = Offset(radius * 0.16f, radius * 0.16f),
                    size = Size(radius * 1.68f, radius * 1.68f),
                    style = Stroke(width = radius * 0.10f, cap = StrokeCap.Round),
                )
                drawArc(
                    color = Color.White.copy(alpha = 0.055f),
                    startAngle = 22f,
                    sweepAngle = 30f,
                    useCenter = false,
                    topLeft = Offset(radius * 0.16f, radius * 0.16f),
                    size = Size(radius * 1.68f, radius * 1.68f),
                    style = Stroke(width = radius * 0.07f, cap = StrokeCap.Round),
                )
            }
            // 中心封面或条纹纸标
            Box(
                modifier = Modifier
                    .size(size * 0.44f)
                    .clip(CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                // 无封面时保留干净的纸标底色：不显示音乐符号占位图，避免图标竖线被中心轴孔遮住只露出一截。
                TrackCover(
                    track = track,
                    size = size * 0.44f,
                    shape = CircleShape,
                    allowOnline = true,
                    showPlaceholderIcon = false,
                )
            }
            // 中心轴孔
            Canvas(Modifier.fillMaxSize()) {
                val center = Offset(this.size.width / 2f, this.size.height / 2f)
                val radius = this.size.minDimension / 2f
                drawCircle(color = colors.vinyl, radius = radius * 0.075f)
                drawCircle(color = colors.background, radius = radius * 0.036f)
                drawCircle(color = colors.vinyl, radius = radius * 0.016f)
            }
        }
    }
}
