package com.chiyin.carmusic.ui.portrait

import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chiyin.carmusic.BuildConfig
import com.chiyin.carmusic.R
import com.chiyin.carmusic.playback.AudioSettings
import com.chiyin.carmusic.playback.EqPreset
import com.chiyin.carmusic.playback.PlaybackCore
import com.chiyin.carmusic.ui.theme.AppButtonShape
import com.chiyin.carmusic.ui.theme.MengYinTheme
import com.chiyin.carmusic.ui.theme.Skin
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 音效控制台：播放内核切换与梦音 DSP 插件链。
 *
 * 交互原则：
 * - 所有音效参数实时写入正在播放的 PCM 管线，不重建播放器、不打断歌曲；
 * - 音效全部由梦音内置 DSP 完成，不依赖车机厂商插件或反射调用隐藏系统 API；
 * - 老车机横向双栏、竖向单栏，所有可点行高度 >= 44dp，滑杆和预设支持整行触摸。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AudioEffectsScreen(
    skin: Skin,
    settings: AudioSettings,
    onBack: () -> Unit,
    onSelectCore: (PlaybackCore) -> Unit,
    onToggleDsp: (Boolean) -> Unit,
    onToggleEq: (Boolean) -> Unit,
    onSelectEqPreset: (EqPreset) -> Unit,
    onSetEqBand: (Int, Float) -> Unit,
    onSetBassBoost: (Int) -> Unit,
    onSetSurround: (Int) -> Unit,
    onSetPreampDb: (Float) -> Unit,
    onToggleLimiter: (Boolean) -> Unit,
) {
    val colors = MengYinTheme.colors
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            Row(
                modifier = Modifier
                    .widthIn(max = 1440.dp)
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 20.dp, top = 12.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(colors.surface)
                        .clickable(role = Role.Button, onClick = onBack),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_arrow_back),
                        contentDescription = "返回",
                        tint = colors.textPrimary,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(
                        text = "音效控制台",
                        color = colors.textPrimary,
                        fontSize = 25.sp,
                        fontFamily = FontFamily.Serif,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                    Text(
                        text = "${BuildConfig.VERSION_NAME} · 内核 ${settings.core.label} · DSP ${
                            if (settings.dspEnabled) "已开启" else "已旁路"
                        } · 10 段均衡 / 低音 / 空间感",
                        color = colors.textSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                StatusChip(
                    text = if (settings.dspEnabled) "DSP 开启" else "音效旁路",
                )
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.divider))
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val wide = maxWidth >= 760.dp
            if (wide) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                    Row(
                        modifier = Modifier
                            .widthIn(max = 1440.dp)
                            .fillMaxWidth()
                            .fillMaxHeight()
                            .padding(horizontal = 20.dp),
                        horizontalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(0.88f)
                                .fillMaxHeight()
                                .verticalScroll(rememberScrollState())
                                .padding(top = 14.dp, bottom = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            KernelSection(settings = settings, onSelectCore = onSelectCore)
                        }
                        Column(
                            modifier = Modifier
                                .weight(1.12f)
                                .fillMaxHeight()
                                .verticalScroll(rememberScrollState())
                                .padding(top = 14.dp, bottom = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            DspSection(
                                settings = settings,
                                onToggleDsp = onToggleDsp,
                                onToggleEq = onToggleEq,
                                onSelectPreset = onSelectEqPreset,
                                onSetBand = onSetEqBand,
                                onSetBass = onSetBassBoost,
                                onSetSurround = onSetSurround,
                                onSetPreamp = onSetPreampDb,
                                onToggleLimiter = onToggleLimiter,
                            )
                        }
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 26.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    KernelSection(settings = settings, onSelectCore = onSelectCore)
                    DspSection(
                        settings = settings,
                        onToggleDsp = onToggleDsp,
                        onToggleEq = onToggleEq,
                        onSelectPreset = onSelectEqPreset,
                        onSetBand = onSetEqBand,
                        onSetBass = onSetBassBoost,
                        onSetSurround = onSetSurround,
                        onSetPreamp = onSetPreampDb,
                        onToggleLimiter = onToggleLimiter,
                    )
                }
            }
        }
    }
}

/* ------------------------------ 播放内核 ------------------------------ */

@Composable
private fun KernelSection(
    settings: AudioSettings,
    onSelectCore: (PlaybackCore) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MengYinTheme.colors
    ToneSection(
        title = "播放内核",
        trailing = "切换不打断队列",
        modifier = modifier,
    ) {
        PlaybackCore.entries.forEachIndexed { index, core ->
            if (index > 0) ToneDivider()
            val selected = settings.core == core
            val shape = AppButtonShape
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 6.dp)
                    .clip(shape)
                    .background(if (selected) colors.accentSoft else colors.surface)
                    .then(if (selected) Modifier.border(1.dp, colors.accent.copy(alpha = 0.65f), shape) else Modifier)
                    .selectable(selected = selected, role = Role.RadioButton, onClick = { onSelectCore(core) })
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioMark(selected = selected)
                Column(Modifier.weight(1f).padding(start = 10.dp)) {
                    Text(
                        text = core.label,
                        color = if (selected) colors.accent else colors.textPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = core.summary,
                        color = colors.textSecondary,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                if (selected) {
                    Text(
                        text = "当前",
                        color = colors.accent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
        }
        ToneDivider()
        Text(
            text = "说明：两种内核共用 Media3 队列、10 秒快进快退、断点续播与媒体键；兼容内核首次播放 FLAC 时会短暂转成 WAV 缓存。",
            color = colors.textSecondary,
            fontSize = 12.sp,
            lineHeight = 18.sp,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        )
    }
}

/* ------------------------------ DSP 插件链 ------------------------------ */

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DspSection(
    settings: AudioSettings,
    onToggleDsp: (Boolean) -> Unit,
    onToggleEq: (Boolean) -> Unit,
    onSelectPreset: (EqPreset) -> Unit,
    onSetBand: (Int, Float) -> Unit,
    onSetBass: (Int) -> Unit,
    onSetSurround: (Int) -> Unit,
    onSetPreamp: (Float) -> Unit,
    onToggleLimiter: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MengYinTheme.colors
    val dspOn = settings.dspEnabled
    ToneSection(
        title = "${stringResource(R.string.brand_name)} DSP 插件链",
        trailing = if (dspOn) "实时 PCM" else "已旁路",
        modifier = modifier,
    ) {
        ToneToggleRow(
            title = "DSP 音效总开关",
            subtitle = "关闭时音频直通；开启后滑块、预设与声场扩展实时生效",
            checked = dspOn,
            onToggle = { onToggleDsp(!dspOn) },
        )
        ToneDivider()
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).alpha(if (dspOn) 1f else 0.45f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("均衡器", color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    Text(
                        "10 段图形均衡，拖动即生效",
                        color = colors.textSecondary,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                ToneSwitch(
                    checked = settings.eqEnabled && dspOn,
                    enabled = dspOn,
                    onToggle = { if (dspOn) onToggleEq(!settings.eqEnabled) },
                )
            }
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).alpha(if (dspOn && settings.eqEnabled) 1f else 0.45f)) {
            FlowRow(
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val presets = EqPreset.entries.filter { it != EqPreset.CUSTOM }
                presets.forEach { preset ->
                    ToneChip(
                        label = preset.label,
                        selected = settings.eqPreset == preset,
                        enabled = dspOn && settings.eqEnabled,
                        onClick = { onSelectPreset(preset) },
                    )
                }
                if (settings.eqPreset == EqPreset.CUSTOM) {
                    ToneChip(
                        label = "自定义",
                        selected = true,
                        enabled = dspOn && settings.eqEnabled,
                        onClick = {},
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "频段增益 / dB",
                    color = colors.textTertiary,
                    fontSize = 11.sp,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "±12 dB",
                    color = colors.textTertiary,
                    fontSize = 11.sp,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(0.dp),
                verticalAlignment = Alignment.Top,
            ) {
                settings.bandGainsDb.forEachIndexed { index, gain ->
                    VerticalEqBand(
                        bandLabel = AudioSettings.BAND_LABELS.getOrElse(index) { "" },
                        gainDb = gain,
                        enabled = dspOn && settings.eqEnabled,
                        onChange = { onSetBand(index, it) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Box(Modifier.height(10.dp))
        }
        ToneDivider()
        ToneSliderRow(
            title = "低音增强",
            subtitle = "105 Hz low-shelf，最高 +9 dB",
            valueText = "${settings.bassBoost}%",
            value = settings.bassBoost.toFloat(),
            valueRange = 0f..100f,
            enabled = dspOn,
            onChange = { onSetBass(it.roundToInt()) },
        )
        ToneDivider()
        ToneSliderRow(
            title = "空间感 / 立体声扩展",
            subtitle = "M/S 声场加宽，增强车内包围感",
            valueText = "${settings.surround}%",
            value = settings.surround.toFloat(),
            valueRange = 0f..100f,
            enabled = dspOn,
            onChange = { onSetSurround(it.roundToInt()) },
        )
        ToneDivider()
        ToneSliderRow(
            title = "响度补偿",
            subtitle = "整体预放大，建议配合限幅保护",
            valueText = AudioSettings.formatDb(settings.preampDb),
            value = settings.preampDb,
            valueRange = AudioSettings.MIN_PREAMP_DB..AudioSettings.MAX_PREAMP_DB,
            enabled = dspOn,
            onChange = { onSetPreamp((it * 10f).roundToInt() / 10f) },
        )
        ToneDivider()
        ToneToggleRow(
            title = "限幅保护",
            subtitle = "0.85 以上软限幅，防止低音与增益叠加削波",
            checked = settings.limiterEnabled,
            enabled = dspOn,
            onToggle = { if (dspOn) onToggleLimiter(!settings.limiterEnabled) },
        )
        ToneDivider()
        Text(
            text = "DSP 插件链直接处理 16-bit PCM：不依赖设备均衡器驱动，车机与手机效果一致。",
            color = colors.textSecondary,
            fontSize = 12.sp,
            lineHeight = 18.sp,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        )
    }
}

/* ------------------------------ 均衡器竖滑杆 ------------------------------ */

@Composable
private fun VerticalEqBand(
    bandLabel: String,
    gainDb: Float,
    enabled: Boolean,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MengYinTheme.colors
    var localGain by remember { mutableStateOf(gainDb) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(gainDb) {
        if (!dragging && abs(localGain - gainDb) > 0.05f) localGain = gainDb
    }
    val currentGain by rememberUpdatedState(localGain)
    val callback by rememberUpdatedState(onChange)
    val density = LocalDensity.current
    val edgePadPx = with(density) { 9.dp.toPx() }
    val trackWidthPx = with(density) { 4.dp.toPx() }
    val thumbRadiusPx = with(density) { 7.dp.toPx() }
    val thumbInnerPx = with(density) { 3.dp.toPx() }
    val zeroMarkHalfPx = with(density) { 8.dp.toPx() }
    val activeColor = if (enabled) colors.accent else colors.textTertiary

    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = formatBandValue(localGain),
            color = if (enabled) colors.textSecondary else colors.textTertiary,
            fontSize = 10.sp,
            maxLines = 1,
        )
        Box(
            modifier = Modifier
                .padding(top = 4.dp)
                .fillMaxWidth()
                .height(118.dp)
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    detectTapGestures { offset ->
                        val h = size.height.toFloat()
                        val usable = (h - edgePadPx * 2f).coerceAtLeast(1f)
                        val frac = 1f - ((offset.y - edgePadPx).coerceIn(0f, usable) / usable)
                        val raw = -12f + frac * 24f
                        val snapped = (raw * 2f).roundToInt() / 2f
                        localGain = snapped
                        callback(snapped)
                    }
                }
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    fun update(y: Float) {
                        val h = size.height.toFloat()
                        val usable = (h - edgePadPx * 2f).coerceAtLeast(1f)
                        val frac = 1f - ((y - edgePadPx).coerceIn(0f, usable) / usable)
                        val raw = -12f + frac * 24f
                        val snapped = (raw * 2f).roundToInt() / 2f
                        localGain = snapped
                        callback(snapped)
                    }
                    detectDragGestures(
                        onDragStart = { offset ->
                            dragging = true
                            update(offset.y)
                        },
                        onDragEnd = {
                            dragging = false
                            localGain = currentGain
                        },
                        onDragCancel = {
                            dragging = false
                            localGain = currentGain
                        },
                        onDrag = { change, _ ->
                            change.consume()
                            update(change.position.y)
                        },
                    )
                },
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val centerX = size.width / 2f
                val top = edgePadPx
                val bottom = size.height - edgePadPx
                val usable = (bottom - top).coerceAtLeast(1f)
                val zeroY = (top + bottom) / 2f
                val frac = ((localGain.coerceIn(-12f, 12f) + 12f) / 24f)
                val thumbY = bottom - frac * usable

                drawRoundRect(
                    color = colors.surfaceVariant,
                    topLeft = Offset(centerX - trackWidthPx / 2f, top),
                    size = Size(trackWidthPx, usable),
                    cornerRadius = CornerRadius(trackWidthPx / 2f, trackWidthPx / 2f),
                )
                drawRoundRect(
                    color = activeColor,
                    topLeft = Offset(centerX - trackWidthPx / 2f, minOf(zeroY, thumbY)),
                    size = Size(trackWidthPx, abs(thumbY - zeroY)),
                    cornerRadius = CornerRadius(trackWidthPx / 2f, trackWidthPx / 2f),
                )
                drawLine(
                    color = colors.divider,
                    start = Offset(centerX - zeroMarkHalfPx, zeroY),
                    end = Offset(centerX + zeroMarkHalfPx, zeroY),
                    strokeWidth = 1.dp.toPx(),
                    cap = StrokeCap.Round,
                )
                drawCircle(
                    color = colors.surface,
                    radius = thumbRadiusPx,
                    center = Offset(centerX, thumbY),
                )
                drawCircle(
                    color = activeColor,
                    radius = thumbRadiusPx,
                    center = Offset(centerX, thumbY),
                    style = Stroke(width = 2.dp.toPx()),
                )
                drawCircle(
                    color = activeColor,
                    radius = thumbInnerPx,
                    center = Offset(centerX, thumbY),
                )
            }
        }
        Text(
            text = bandLabel,
            color = if (enabled) colors.textSecondary else colors.textTertiary,
            fontSize = 10.sp,
            maxLines = 1,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 3.dp),
        )
    }
}

private fun formatBandValue(value: Float): String {
    val rounded = (value * 2f).roundToInt() / 2f
    if (abs(rounded) < 0.01f) return "0"
    val whole = rounded.toInt()
    return if (abs(whole - rounded) < 0.01f) {
        if (rounded > 0) "+$whole" else "$whole"
    } else {
        val text = String.format(java.util.Locale.US, "%.1f", rounded)
        if (rounded > 0) "+$text" else text
    }
}

/* ------------------------------ 通用控件 ------------------------------ */

@Composable
private fun ToneSection(
    title: String,
    modifier: Modifier = Modifier,
    trailing: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MengYinTheme.colors
    Column(modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                color = colors.textSecondary,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            if (!trailing.isNullOrBlank()) {
                Text(text = trailing, color = colors.textTertiary, fontSize = 11.sp, maxLines = 1)
            }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(colors.surface),
            content = content,
        )
    }
}

@Composable
private fun ToneDivider() {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp)
            .height(1.dp)
            .background(MengYinTheme.colors.divider),
    )
}

@Composable
private fun ToneToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onToggle: () -> Unit,
    enabled: Boolean = true,
) {
    val colors = MengYinTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 58.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = { onToggle() })
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
            Text(
                text = subtitle,
                color = colors.textSecondary,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Box(Modifier.width(12.dp))
        ToneSwitch(checked = checked, enabled = enabled, onToggle = onToggle, clickable = false)
    }
}

@Composable
private fun ToneSwitch(
    checked: Boolean,
    enabled: Boolean,
    onToggle: () -> Unit,
    clickable: Boolean = true,
) {
    val colors = MengYinTheme.colors
    val base = Modifier
        .width(44.dp)
        .height(26.dp)
        .clip(RoundedCornerShape(13.dp))
        .background(if (checked) colors.accent else colors.surfaceVariant)
    val withClick = if (clickable) {
        base.toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = { onToggle() })
    } else {
        base
    }
    Box(
        modifier = withClick.padding(3.dp),
        contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .size(20.dp)
                .clip(CircleShape)
                .background(if (checked) colors.onAccent else colors.surfaceElevated),
        )
    }
}

@Composable
private fun ToneChip(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = MengYinTheme.colors
    val shape = AppButtonShape
    Box(
        modifier = Modifier
            .height(30.dp)
            .clip(shape)
            .background(if (selected) colors.accentSoft else colors.surfaceVariant)
            .then(if (selected) Modifier.border(1.dp, colors.accent.copy(alpha = 0.65f), shape) else Modifier)
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = if (selected) colors.accent else colors.textSecondary,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            maxLines = 1,
        )
    }
}

@Composable
private fun ToneSliderRow(
    title: String,
    subtitle: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    enabled: Boolean,
    onChange: (Float) -> Unit,
) {
    val colors = MengYinTheme.colors
    var localValue by remember { mutableStateOf(value) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(value) {
        if (!dragging) localValue = value
    }
    Column(
        Modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.45f)
            .padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                Text(
                    text = subtitle,
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Text(
                text = valueText,
                color = if (enabled) colors.accent else colors.textTertiary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                modifier = Modifier.padding(start = 10.dp),
            )
        }
        Slider(
            value = localValue.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = { next ->
                dragging = true
                localValue = next
                onChange(next)
            },
            onValueChangeFinished = {
                dragging = false
                localValue = value
            },
            valueRange = valueRange,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
            colors = SliderDefaults.colors(
                thumbColor = colors.accent,
                activeTrackColor = colors.accent,
                inactiveTrackColor = colors.surfaceVariant,
                disabledThumbColor = colors.textTertiary,
                disabledActiveTrackColor = colors.textTertiary,
                disabledInactiveTrackColor = colors.surfaceVariant,
            ),
        )
    }
}

@Composable
private fun RadioMark(selected: Boolean) {
    val colors = MengYinTheme.colors
    Box(
        modifier = Modifier
            .size(20.dp)
            .clip(CircleShape)
            .border(1.5.dp, if (selected) colors.accent else colors.textTertiary, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(colors.accent))
        }
    }
}

@Composable
private fun StatusChip(text: String) {
    val colors = MengYinTheme.colors
    Box(
        modifier = Modifier
            .height(26.dp)
            .clip(RoundedCornerShape(13.dp))
            .background(colors.accentSoft)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = text, color = colors.accent, fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}
