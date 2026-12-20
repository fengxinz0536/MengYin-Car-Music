package com.chiyin.carmusic.ui.landscape

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import com.chiyin.carmusic.ui.theme.MengYinTheme
import com.chiyin.carmusic.ui.theme.Skin

/**
 * 横屏沉浸式播放页的颜色角色。
 *
 * 横屏播放页以模糊封面为底，颜色不再直接使用实心页面 Token；
 * 浅色/暗色两套皮肤各自保留同一套层级关系：主文字、次文字、强调色、可操作控件。
 */
@Immutable
data class StagePalette(
    val isDark: Boolean,
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val accent: Color,
    val onAccent: Color,
    val divider: Color,
    val controlIcon: Color,
    val controlMuted: Color,
    val controlDisabled: Color,
    val controlFill: Color,
    val controlBorder: Color,
    val sliderTrack: Color,
    val sliderThumb: Color,
    val sliderThumbCore: Color,
    val lyricActive: Color,
    val lyricInactive: Color,
    val brandBadge: Color,
    /** 左上角车机品牌音符标记的着色；浅色用深色字色，其余皮肤默认白色。 */
    val brandMark: Color,
    /** 主题皮肤的黑胶虹彩光环色带；空列表时不绘制。 */
    val haloColors: List<Color> = emptyList(),
)

@Composable
fun rememberStagePalette(skin: Skin): StagePalette {
    val colors = MengYinTheme.colors
    return remember(skin, colors) {
        when (skin) {
            Skin.DARK -> StagePalette(
                isDark = true,
                textPrimary = Color(0xFFF5F2EC),
                textSecondary = Color(0xFFC9C4BC),
                textTertiary = Color(0xFF8E8A84),
                accent = colors.accent,
                onAccent = colors.onAccent,
                divider = Color.White.copy(alpha = 0.22f),
                controlIcon = Color(0xFFF5F2EC),
                controlMuted = Color.White.copy(alpha = 0.68f),
                controlDisabled = Color.White.copy(alpha = 0.24f),
                controlFill = Color.White.copy(alpha = 0.07f),
                controlBorder = Color.White.copy(alpha = 0.80f),
                sliderTrack = Color.White.copy(alpha = 0.24f),
                sliderThumb = Color(0xFFF8F5F0),
                sliderThumbCore = colors.accent,
                lyricActive = colors.accent,
                lyricInactive = Color(0xFFBAB6B0),
                brandBadge = colors.accent,
                brandMark = Color.White,
            )
            Skin.SAKURA -> StagePalette(
                isDark = true,
                textPrimary = Color(0xFFFFF7FA),
                textSecondary = Color(0xFFFFD7E4),
                textTertiary = Color(0xFFEBA8BF),
                accent = colors.accent,
                onAccent = colors.onAccent,
                divider = Color.White.copy(alpha = 0.28f),
                controlIcon = Color(0xFFFFF7FA),
                controlMuted = Color.White.copy(alpha = 0.56f),
                controlDisabled = Color.White.copy(alpha = 0.26f),
                controlFill = Color.White.copy(alpha = 0.15f),
                controlBorder = Color.White.copy(alpha = 0.66f),
                sliderTrack = Color.White.copy(alpha = 0.30f),
                sliderThumb = Color(0xFFFFF7FA),
                sliderThumbCore = colors.onAccent,
                lyricActive = Color.White,
                lyricInactive = Color(0xFFFFC7DA),
                brandBadge = colors.accent,
                brandMark = Color.White,
                haloColors = listOf(
                    Color(0x99FFD4E4),
                    Color(0x99C8F2E8),
                    Color(0x99DDD4FF),
                    Color(0x99FFE5C4),
                    Color(0x99FFD4E4),
                ),
            )
            Skin.OCEAN -> StagePalette(
                isDark = true,
                textPrimary = Color(0xFFF2FCFF),
                textSecondary = Color(0xFFC7EEF7),
                textTertiary = Color(0xFF8BC8D8),
                accent = colors.accent,
                onAccent = colors.onAccent,
                divider = Color.White.copy(alpha = 0.28f),
                controlIcon = Color(0xFFF2FCFF),
                controlMuted = Color.White.copy(alpha = 0.56f),
                controlDisabled = Color.White.copy(alpha = 0.26f),
                controlFill = Color.White.copy(alpha = 0.15f),
                controlBorder = Color.White.copy(alpha = 0.66f),
                sliderTrack = Color.White.copy(alpha = 0.30f),
                sliderThumb = Color(0xFFF4FDFF),
                sliderThumbCore = colors.onAccent,
                lyricActive = Color.White,
                lyricInactive = Color(0xFFB4E2ED),
                brandBadge = colors.accent,
                brandMark = Color.White,
                haloColors = listOf(
                    Color(0x99A5F4FF),
                    Color(0x9966E3F2),
                    Color(0x99B5D8FF),
                    Color(0x99D8FFF5),
                    Color(0x99A5F4FF),
                ),
            )
            Skin.FOREST -> StagePalette(
                isDark = true,
                textPrimary = Color(0xFFF7FFF8),
                textSecondary = Color(0xFFD4F2DC),
                textTertiary = Color(0xFF9BCFAE),
                accent = colors.accent,
                onAccent = colors.onAccent,
                divider = Color.White.copy(alpha = 0.28f),
                controlIcon = Color(0xFFF7FFF8),
                controlMuted = Color.White.copy(alpha = 0.56f),
                controlDisabled = Color.White.copy(alpha = 0.26f),
                controlFill = Color.White.copy(alpha = 0.15f),
                controlBorder = Color.White.copy(alpha = 0.66f),
                sliderTrack = Color.White.copy(alpha = 0.30f),
                sliderThumb = Color(0xFFF8FFF9),
                sliderThumbCore = colors.onAccent,
                lyricActive = Color.White,
                lyricInactive = Color(0xFFB9E3C7),
                brandBadge = colors.accent,
                brandMark = Color.White,
                haloColors = listOf(
                    Color(0x99D9FFD2),
                    Color(0x99FFE9A8),
                    Color(0x99B8F5D0),
                    Color(0x99D6FFEA),
                    Color(0x99D9FFD2),
                ),
            )
            Skin.LIGHT -> StagePalette(
                isDark = false,
                textPrimary = colors.textPrimary,
                textSecondary = Color(0xFF5E5A55),
                textTertiary = Color(0xFF8C8780),
                accent = colors.accent,
                onAccent = colors.onAccent,
                divider = Color(0xFF262523).copy(alpha = 0.16f),
                controlIcon = colors.textPrimary,
                controlMuted = Color(0xFF262523).copy(alpha = 0.64f),
                controlDisabled = Color(0xFF262523).copy(alpha = 0.24f),
                controlFill = Color.White.copy(alpha = 0.32f),
                controlBorder = Color(0xFF262523).copy(alpha = 0.74f),
                sliderTrack = Color(0xFF262523).copy(alpha = 0.15f),
                sliderThumb = Color.White,
                sliderThumbCore = colors.accent,
                lyricActive = colors.accent,
                lyricInactive = Color(0xFF6B6660),
                brandBadge = colors.accent,
                brandMark = colors.textPrimary,
            )
        }
    }
}