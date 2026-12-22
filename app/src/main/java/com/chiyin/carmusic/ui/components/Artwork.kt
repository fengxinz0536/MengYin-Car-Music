package com.chiyin.carmusic.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.chiyin.carmusic.R
import com.chiyin.carmusic.data.ArtworkRepository
import com.chiyin.carmusic.data.Track
import com.chiyin.carmusic.ui.theme.MengYinTheme

@Composable
fun TrackCover(
    track: Track?,
    size: Dp,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(6.dp),
    contentScale: ContentScale = ContentScale.Crop,
    allowOnline: Boolean = false,
    showPlaceholderIcon: Boolean = true,
) {
    val context = LocalContext.current
    val bitmap by produceState<Bitmap?>(
        initialValue = track?.let { ArtworkRepository.cached(it.id) },
        key1 = track?.id,
        key2 = allowOnline,
    ) {
        value = track?.let {
            ArtworkRepository.cached(it.id) ?: ArtworkRepository.load(context, it, allowOnline = allowOnline)
        }
    }
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(MengYinTheme.colors.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        val bmp = bitmap
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = track?.title,
                contentScale = contentScale,
                modifier = Modifier.fillMaxSize(),
            )
        } else if (showPlaceholderIcon) {
            Icon(
                painter = painterResource(R.drawable.ic_music),
                contentDescription = null,
                tint = MengYinTheme.colors.textTertiary,
                modifier = Modifier.size(size * 0.36f),
            )
        }
    }
}

@Composable
fun TrackCoverRounded(
    track: Track?,
    size: Dp,
    modifier: Modifier = Modifier,
    corner: Dp = 6.dp,
    allowOnline: Boolean = false,
) {
    TrackCover(track, size, modifier, RoundedCornerShape(corner), allowOnline = allowOnline)
}

@Composable
fun TrackCoverCircle(track: Track?, size: Dp, modifier: Modifier = Modifier) {
    TrackCover(track, size, modifier, CircleShape)
}