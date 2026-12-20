package com.chiyin.carmusic.ui.components

import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.chiyin.carmusic.R

/**
 * 梦音新版应用图标圆形内部的音符标记，去掉粉色圆底，只保留可着色的符号。
 *
 * 矢量路径取自新版图标设计稿 1536×1536 画布，符号有效范围 x=351..1120、y=417..1099。
 */
@Composable
fun BrandMark(
    tint: Color,
    modifier: Modifier = Modifier,
    height: Dp = 24.dp,
    alpha: Float = 1f,
) {
    val width = height * (770f / 683f)
    Icon(
        painter = painterResource(R.drawable.ic_brand_mark),
        contentDescription = null,
        tint = tint,
        modifier = modifier
            .size(width = width, height = height)
            .graphicsLayer(alpha = alpha),
    )
}
