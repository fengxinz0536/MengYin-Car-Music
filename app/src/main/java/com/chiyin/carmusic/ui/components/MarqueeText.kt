package com.chiyin.carmusic.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.StartOffsetType
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * 单行走马灯文本：宽度足够时保持静止（可按 textAlign 居中/右对齐），
 * 只有实际放不下时才延迟启动无限横向滚动，并在首尾之间留出固定间隔循环。
 */
@Composable
fun MarqueeText(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    textAlign: TextAlign = TextAlign.Start,
    gap: Dp = 36.dp,
    velocity: Dp = 36.dp,
    initialDelayMs: Int = 1200,
) {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val naturalWidth = remember(text, style, density, measurer) {
        measurer.measure(
            text = AnnotatedString(text),
            style = style,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip,
        ).size.width
    }
    var containerWidthPx by remember { mutableIntStateOf(0) }
    val overflow = containerWidthPx > 0 && naturalWidth > containerWidthPx
    val gapPx = with(density) { gap.toPx() }
    val velocityPx = with(density) { velocity.toPx() }.coerceAtLeast(1f)
    val distancePx = (naturalWidth + gapPx).coerceAtLeast(1f)
    val durationMs = ((distancePx / velocityPx) * 1000f).roundToInt().coerceIn(1600, 30000)

    val transition = rememberInfiniteTransition(label = "marquee")
    val offsetPx by transition.animateFloat(
        initialValue = 0f,
        targetValue = if (overflow) -distancePx else 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = durationMs, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
            initialStartOffset = StartOffset(initialDelayMs, StartOffsetType.Delay),
        ),
        label = "marqueeOffset",
    )

    Box(
        modifier = modifier
            .onSizeChanged { containerWidthPx = it.width }
            .clipToBounds(),
    ) {
        if (overflow) {
            Row(
                modifier = Modifier
                    .wrapContentWidth(align = Alignment.Start, unbounded = true)
                    .then(
                        Modifier.offsetX(offsetPx),
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(text = text, style = style, maxLines = 1, softWrap = false)
                Spacer(Modifier.width(gap))
                Text(text = text, style = style, maxLines = 1, softWrap = false)
            }
        } else {
            Text(
                text = text,
                style = style,
                maxLines = 1,
                softWrap = false,
                textAlign = textAlign,
                modifier = if (textAlign != TextAlign.Start) Modifier.fillMaxWidth() else Modifier,
            )
        }
    }
}

private fun Modifier.offsetX(offsetPx: Float): Modifier =
    this.then(
        Modifier.offset { IntOffset(offsetPx.roundToInt(), 0) },
    )
