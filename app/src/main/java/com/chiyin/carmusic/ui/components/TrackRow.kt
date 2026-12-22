package com.chiyin.carmusic.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chiyin.carmusic.data.Track
import com.chiyin.carmusic.ui.theme.MengYinTheme
import com.chiyin.carmusic.util.formatDuration

@Composable
fun TrackRow(
    track: Track,
    index: Int,
    isCurrent: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    showCover: Boolean = true,
    allowOnlineCover: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = MengYinTheme.colors
    Column(modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(if (isCurrent) colors.accentSoft.copy(alpha = 0.45f) else Color.Transparent)
                .clickable(onClick = onClick)
                .padding(horizontal = 16.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showCover) {
                TrackCoverRounded(track, 48.dp, allowOnline = allowOnlineCover)
                Box(Modifier.size(12.dp))
            } else {
                Text(
                    text = "%02d".format(index + 1),
                    color = colors.textTertiary,
                    fontSize = 13.sp,
                    modifier = Modifier.size(32.dp),
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    color = if (isCurrent) colors.accent else colors.textPrimary,
                    fontSize = 15.sp,
                    fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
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
            Text(
                text = if (isCurrent && isPlaying) "正在播放" else formatDuration(track.durationMs),
                color = if (isCurrent) colors.accent else colors.textTertiary,
                fontSize = 11.sp,
                maxLines = 1,
                modifier = Modifier.padding(start = 8.dp),
            )
            if (trailing != null) {
                Box(Modifier.padding(start = 4.dp), contentAlignment = Alignment.Center) {
                    trailing()
                }
            }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .padding(start = 80.dp)
                .height(1.dp)
                .background(colors.divider.copy(alpha = 0.7f))
        )
    }
}