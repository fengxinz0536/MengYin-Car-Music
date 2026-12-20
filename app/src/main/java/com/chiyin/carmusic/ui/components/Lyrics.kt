package com.chiyin.carmusic.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chiyin.carmusic.R
import com.chiyin.carmusic.ui.theme.MengYinTheme
import com.chiyin.carmusic.util.LyricLine
import kotlin.math.abs

@Composable
fun LyricsPanel(
    lines: List<LyricLine>,
    activeIndex: Int,
    modifier: Modifier = Modifier,
    activeFontSize: Int = 22,
    inactiveFontSize: Int = 16,
    emptyTitle: String = "暂无歌词",
    emptyHint: String = "未找到匹配歌词\n可将同名 .lrc 文件放到歌曲同目录离线显示",
    isLoading: Boolean = false,
) {
    val colors = MengYinTheme.colors
    if (lines.isEmpty()) {
        Box(modifier, contentAlignment = Alignment.Center) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.padding(32.dp),
            ) {
                if (isLoading) {
                    CircularProgressIndicator(color = colors.accent, strokeWidth = 2.dp)
                } else {
                    Icon(
                        painter = painterResource(R.drawable.ic_lyrics),
                        contentDescription = null,
                        tint = colors.textTertiary,
                        modifier = Modifier.height(38.dp),
                    )
                }
                Text(
                    text = if (isLoading) "正在匹配歌词…" else emptyTitle,
                    color = colors.textSecondary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(top = 14.dp, bottom = 6.dp),
                )
                Text(
                    text = if (isLoading) "联网搜索同步歌词中" else emptyHint,
                    color = colors.textTertiary,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    textAlign = TextAlign.Center,
                )
            }
        }
        return
    }

    val listState = rememberLazyListState()
    BoxWithConstraints(modifier) {
        val centerPadding = (maxHeight / 2 - 26.dp).coerceAtLeast(0.dp)
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            contentPadding = PaddingValues(top = centerPadding, bottom = centerPadding),
        ) {
            itemsIndexed(lines, key = { index, item -> "$index-${item.timeMs}" }) { index, line ->
                val active = index == activeIndex
                val distance = abs(index - activeIndex)
                val alpha = if (active) 1f else (1f - distance * 0.17f).coerceIn(0.22f, 0.82f)
                Text(
                    text = line.text,
                    color = if (active) colors.lyricActive else colors.lyricInactive.copy(alpha = alpha),
                    fontSize = if (active) activeFontSize.sp else inactiveFontSize.sp,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                    lineHeight = ((if (active) activeFontSize else inactiveFontSize) * 1.5f).sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = if (active) 10.dp else 7.dp),
                )
            }
        }
        LaunchedEffect(activeIndex, lines.size) {
            if (activeIndex >= 0) {
                listState.animateScrollToItem(activeIndex)
            }
        }
    }
}