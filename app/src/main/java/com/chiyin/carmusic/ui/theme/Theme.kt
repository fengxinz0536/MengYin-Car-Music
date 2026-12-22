package com.chiyin.carmusic.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import com.chiyin.carmusic.data.SettingsRepository

/** 全应用统一的微圆角按钮形状，与在线搜索歌单封面圆角保持一致。 */
val AppButtonShape = RoundedCornerShape(8.dp)

enum class Skin(val id: String, val label: String) {
    LIGHT(SettingsRepository.SKIN_LIGHT, "浅色"),
    DARK(SettingsRepository.SKIN_DARK, "暗色"),
    SAKURA(SettingsRepository.SKIN_SAKURA, "樱粉"),
    OCEAN(SettingsRepository.SKIN_OCEAN, "海洋"),
    FOREST(SettingsRepository.SKIN_FOREST, "森林");

    /** 顶栏皮肤按钮的循环顺序：默认深色 → 浅色 → 樱粉 → 海洋 → 森林 → 深色。 */
    fun next(): Skin = when (this) {
        DARK -> LIGHT
        LIGHT -> SAKURA
        SAKURA -> OCEAN
        OCEAN -> FOREST
        FOREST -> DARK
    }

    companion object {
        fun fromId(id: String): Skin = when (id) {
            SettingsRepository.SKIN_DARK -> DARK
            SettingsRepository.SKIN_SAKURA -> SAKURA
            SettingsRepository.SKIN_OCEAN -> OCEAN
            SettingsRepository.SKIN_FOREST -> FOREST
            else -> LIGHT
        }
    }
}

@Immutable
data class MengYinColors(
    val background: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val surfaceVariant: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val divider: Color,
    val accent: Color,
    val accentSoft: Color,
    val onAccent: Color,
    val lyricActive: Color,
    val lyricInactive: Color,
    val vinyl: Color,
    val vinylHighlight: Color,
    val buttonShadow: Color,
    val scrim: Color,
    /** 根页面渐变背景；浅色/深色使用同色首尾，主题皮肤使用各自的纵向渐变。 */
    val backgroundTop: Color = background,
    val backgroundBottom: Color = background,
    /** 黑胶外沿高光颜色；彩色皮肤使用同色系柔光描边。 */
    val vinylRim: Color = Color(0x1AFFFFFF),
    /** 黑胶虹彩光环色带；空列表时不绘制。 */
    val vinylHaloColors: List<Color> = emptyList(),
)

val LightMengYinColors = MengYinColors(
    background = Color(0xFFF4F3F1),
    surface = Color(0xFFFFFFFF),
    surfaceElevated = Color(0xFFFDFCFB),
    surfaceVariant = Color(0xFFEAE7E3),
    textPrimary = Color(0xFF262523),
    textSecondary = Color(0xFF7B7772),
    textTertiary = Color(0xFFB4B0AA),
    divider = Color(0xFFE2DFDA),
    accent = Color(0xFFB9413A),
    accentSoft = Color(0xFFF3E2E0),
    onAccent = Color(0xFFFFFFFF),
    lyricActive = Color(0xFF3D61B0),
    lyricInactive = Color(0xFF8D8984),
    vinyl = Color(0xFF1C1C1D),
    vinylHighlight = Color(0xFF3A3A3C),
    buttonShadow = Color(0x22000000),
    scrim = Color(0x66000000),
)

val DarkMengYinColors = MengYinColors(
    background = Color(0xFF1F2022),
    surface = Color(0xFF27292C),
    surfaceElevated = Color(0xFF2E3135),
    surfaceVariant = Color(0xFF34373C),
    textPrimary = Color(0xFFEDEAE5),
    textSecondary = Color(0xFFA29F99),
    textTertiary = Color(0xFF6F6D69),
    divider = Color(0xFF3A3D42),
    accent = Color(0xFFDF645A),
    accentSoft = Color(0xFF3E2B29),
    onAccent = Color(0xFFFFFFFF),
    lyricActive = Color(0xFF8AB4F8),
    lyricInactive = Color(0xFF96938E),
    vinyl = Color(0xFF0F1011),
    vinylHighlight = Color(0xFF33363A),
    buttonShadow = Color(0x55000000),
    scrim = Color(0x99000000),
)

val SakuraMengYinColors = MengYinColors(
    background = Color(0xFFD51A5C),
    surface = Color(0xFFB41149),
    surfaceElevated = Color(0xFFCE1B5B),
    surfaceVariant = Color(0xFFA50F43),
    textPrimary = Color(0xFFFFF7FA),
    textSecondary = Color(0xFFFFD7E4),
    textTertiary = Color(0xFFEFA6BE),
    divider = Color(0x38FFFFFF),
    accent = Color(0xFFFFF1F6),
    accentSoft = Color(0xFF8F0D3A),
    onAccent = Color(0xFF8C0E3A),
    lyricActive = Color(0xFFFFFFFF),
    lyricInactive = Color(0xFFFFC7DA),
    vinyl = Color(0xFF200811),
    vinylHighlight = Color(0xFF4A1C2E),
    buttonShadow = Color(0x55000000),
    scrim = Color(0x991B0009),
    backgroundTop = Color(0xFFC91455),
    backgroundBottom = Color(0xFFEC4E86),
    vinylRim = Color(0x80FFD3E3),
    vinylHaloColors = listOf(
        Color(0x99FFD4E4),
        Color(0x99C8F2E8),
        Color(0x99DDD4FF),
        Color(0x99FFE5C4),
        Color(0x99FFD4E4),
    ),
)

val OceanMengYinColors = MengYinColors(
    background = Color(0xFF0B5A78),
    surface = Color(0xFF08485F),
    surfaceElevated = Color(0xFF0C637F),
    surfaceVariant = Color(0xFF073E54),
    textPrimary = Color(0xFFF2FCFF),
    textSecondary = Color(0xFFC7EEF7),
    textTertiary = Color(0xFF8BC8D8),
    divider = Color(0x38FFFFFF),
    accent = Color(0xFFB9F6FF),
    accentSoft = Color(0xFF064A60),
    onAccent = Color(0xFF053E50),
    lyricActive = Color(0xFFFFFFFF),
    lyricInactive = Color(0xFFB4E2ED),
    vinyl = Color(0xFF061923),
    vinylHighlight = Color(0xFF0E3A4E),
    buttonShadow = Color(0x55000000),
    scrim = Color(0x99001A26),
    backgroundTop = Color(0xFF083E5A),
    backgroundBottom = Color(0xFF12859B),
    vinylRim = Color(0x80B9F6FF),
    vinylHaloColors = listOf(
        Color(0x99A5F4FF),
        Color(0x9966E3F2),
        Color(0x99B5D8FF),
        Color(0x99D8FFF5),
        Color(0x99A5F4FF),
    ),
)

val ForestMengYinColors = MengYinColors(
    background = Color(0xFF155B3C),
    surface = Color(0xFF0E4A2F),
    surfaceElevated = Color(0xFF196847),
    surfaceVariant = Color(0xFF0B4028),
    textPrimary = Color(0xFFF7FFF8),
    textSecondary = Color(0xFFD4F2DC),
    textTertiary = Color(0xFF9BCFAE),
    divider = Color(0x38FFFFFF),
    accent = Color(0xFFE8FFD6),
    accentSoft = Color(0xFF0B422B),
    onAccent = Color(0xFF104631),
    lyricActive = Color(0xFFFFFFFF),
    lyricInactive = Color(0xFFB9E3C7),
    vinyl = Color(0xFF071B11),
    vinylHighlight = Color(0xFF214A34),
    buttonShadow = Color(0x55000000),
    scrim = Color(0x99061F14),
    backgroundTop = Color(0xFF0E4A32),
    backgroundBottom = Color(0xFF2C8455),
    vinylRim = Color(0x80D9FFD9),
    vinylHaloColors = listOf(
        Color(0x99D9FFD2),
        Color(0x99FFE9A8),
        Color(0x99B8F5D0),
        Color(0x99D6FFEA),
        Color(0x99D9FFD2),
    ),
)

val LocalMengYinColors = staticCompositionLocalOf { LightMengYinColors }

/** 页面根背景：浅色/深色保持纯色，樱粉、海洋、森林使用各自的纵向渐变。 */
fun Modifier.mengYinBackground(colors: MengYinColors): Modifier = background(
    Brush.verticalGradient(
        listOf(colors.backgroundTop, colors.background, colors.backgroundBottom)
    )
)

object MengYinTheme {
    val colors: MengYinColors
        @Composable
        @ReadOnlyComposable
        get() = LocalMengYinColors.current
}

@Composable
fun MengYinTheme(skin: Skin, content: @Composable () -> Unit) {
    val colors = when (skin) {
        Skin.DARK -> DarkMengYinColors
        Skin.SAKURA -> SakuraMengYinColors
        Skin.OCEAN -> OceanMengYinColors
        Skin.FOREST -> ForestMengYinColors
        Skin.LIGHT -> LightMengYinColors
    }
    val material = if (skin == Skin.LIGHT) {
        lightColorScheme(
            primary = colors.accent,
            onPrimary = colors.onAccent,
            background = colors.background,
            onBackground = colors.textPrimary,
            surface = colors.surface,
            onSurface = colors.textPrimary,
            surfaceVariant = colors.surfaceVariant,
            onSurfaceVariant = colors.textSecondary,
            outline = colors.divider,
        )
    } else {
        darkColorScheme(
            primary = colors.accent,
            onPrimary = colors.onAccent,
            background = colors.background,
            onBackground = colors.textPrimary,
            surface = colors.surface,
            onSurface = colors.textPrimary,
            surfaceVariant = colors.surfaceVariant,
            onSurfaceVariant = colors.textSecondary,
            outline = colors.divider,
        )
    }
    CompositionLocalProvider(LocalMengYinColors provides colors) {
        MaterialTheme(colorScheme = material, content = content)
    }
}