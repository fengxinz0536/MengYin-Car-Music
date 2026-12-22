package com.chiyin.carmusic.ui.portrait

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.chiyin.carmusic.R
import com.chiyin.carmusic.playback.PlayerViewModel
import com.chiyin.carmusic.source.DEFAULT_ONLINE_SOURCE_URL
import com.chiyin.carmusic.source.MusicSource
import com.chiyin.carmusic.source.SourceStatus
import com.chiyin.carmusic.ui.theme.AppButtonShape
import com.chiyin.carmusic.ui.theme.MengYinTheme
import com.chiyin.carmusic.ui.theme.Skin

/**
 * 自定义音乐源管理：导入洛雪移动端兼容脚本、查看初始化状态、启用/禁用、重试与删除。
 */
@Composable
fun MusicSourceScreen(
    viewModel: PlayerViewModel,
    skin: Skin,
    onBack: () -> Unit,
) {
    val colors = MengYinTheme.colors
    val sources by viewModel.musicSources.collectAsStateWithLifecycle(initialValue = emptyList())
    val importing by viewModel.sourceImporting.collectAsStateWithLifecycle(initialValue = false)
    val context = LocalContext.current
    var pendingDelete by remember { mutableStateOf<MusicSource?>(null) }
    var sourceUrl by remember { mutableStateOf(DEFAULT_ONLINE_SOURCE_URL) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }
            viewModel.importMusicSource(uri)
        }
    }
    LaunchedEffect(Unit) {
        viewModel.warmUpMusicSources()
    }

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
                        text = "自定义音乐源",
                        color = colors.textPrimary,
                        fontSize = 25.sp,
                        fontFamily = FontFamily.Serif,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                    Text(
                        text = "洛雪 JS 脚本 · 不内置音源",
                        color = colors.textSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(AppButtonShape)
                        .background(colors.accent)
                        .clickable(role = Role.Button) {
                            runCatching {
                                picker.launch(arrayOf("application/javascript", "text/javascript", "text/plain", "application/octet-stream", "*/*"))
                            }
                        }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = "导入脚本",
                        color = colors.onAccent,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.divider))
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.surface)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "在线音乐源链接",
                        color = colors.textPrimary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    if (importing) {
                        Text("正在下载并初始化…", color = colors.accent, fontSize = 12.sp)
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.background)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    if (sourceUrl.isEmpty()) {
                        Text(
                            text = "填写洛雪兼容 .js 脚本直链（http/https）",
                            color = colors.textSecondary.copy(alpha = 0.7f),
                            fontSize = 13.sp,
                        )
                    }
                    BasicTextField(
                        value = sourceUrl,
                        onValueChange = { sourceUrl = it },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !importing,
                        textStyle = TextStyle(
                            color = colors.textPrimary,
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                        ),
                        cursorBrush = SolidColor(colors.accent),
                        maxLines = 5,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .clip(AppButtonShape)
                            .background(if (importing || sourceUrl.isBlank()) colors.accent.copy(alpha = 0.45f) else colors.accent)
                            .clickable(enabled = !importing && sourceUrl.isNotBlank(), role = Role.Button) {
                                viewModel.importMusicSourceFromUrl(sourceUrl)
                            }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = if (importing) "导入中…" else "导入在线源",
                            color = colors.onAccent,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(AppButtonShape)
                            .border(1.dp, colors.divider, AppButtonShape)
                            .clickable(enabled = !importing && sourceUrl != DEFAULT_ONLINE_SOURCE_URL, role = Role.Button) {
                                sourceUrl = DEFAULT_ONLINE_SOURCE_URL
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Text("恢复默认链接", color = colors.textSecondary, fontSize = 12.sp)
                    }
                }
                Text(
                    text = "默认填入推荐的洛雪聚合源，也可替换为其他洛雪兼容 .js 脚本直链；导入时会下载脚本并在 QuickJS 沙箱中初始化。",
                    color = colors.textSecondary,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.surface)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            ) {
                Text(
                    text = "请自行准备并遵守当地版权法规使用音乐源脚本。脚本在独立 QuickJS 沙箱中运行，仅允许访问 http/https 网络；播放地址、歌词与封面由脚本按需解析，应用不预置脚本内容，仅在你点击导入后下载保存。",
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                )
            }
            if (sources.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.surface)
                        .padding(vertical = 36.dp, horizontal = 20.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "尚未导入自定义源",
                            color = colors.textPrimary,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "通过上方链接或右上角「导入脚本」添加 .js 文件",
                            color = colors.textSecondary,
                            fontSize = 13.sp,
                        )
                    }
                }
            } else {
                Text(
                    text = "勾选启用的音源会参与在线搜索、播放与下载；可同时启用多个源，并在搜索页顶部切换平台音源。",
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                )
                sources.forEach { source ->
                    MusicSourceCard(
                        source = source,
                        onToggle = { viewModel.setMusicSourceEnabled(source, it) },
                        onRetry = { viewModel.retryMusicSource(source) },
                        onDelete = { pendingDelete = source },
                    )
                }
            }
        }
    }

    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            containerColor = colors.surface,
            title = {
                Text("删除自定义源？", color = colors.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            },
            text = {
                Text(
                    "将移除「${target.name}」的脚本文件和本地缓存，操作不可恢复。",
                    color = colors.textSecondary,
                    fontSize = 14.sp,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingDelete = null
                    viewModel.removeMusicSource(target)
                }) {
                    Text("删除", color = colors.accent, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text("取消", color = colors.textSecondary)
                }
            },
        )
    }
}

@Composable
private fun MusicSourceCard(
    source: MusicSource,
    onToggle: (Boolean) -> Unit,
    onRetry: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = MengYinTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(colors.surface)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = source.name,
                        color = colors.textPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (!source.version.isNullOrBlank()) {
                        Text(
                            text = " v${source.version}",
                            color = colors.textSecondary,
                            fontSize = 12.sp,
                            maxLines = 1,
                        )
                    }
                }
                val subtitle = listOfNotNull(
                    source.author?.takeIf { it.isNotBlank() }?.let { "作者：$it" },
                    source.platforms.takeIf { it.isNotEmpty() }?.joinToString("/") { it.name.ifBlank { it.key } },
                ).joinToString(" · ")
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        color = colors.textSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            SourceStatusChip(source = source)
        }
        if (!source.description.isNullOrBlank()) {
            Text(
                text = source.description!!,
                color = colors.textSecondary,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (source.status == SourceStatus.FAILED && !source.error.isNullOrBlank()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.background)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                Text(
                    text = source.error,
                    color = colors.textPrimary,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .clip(AppButtonShape)
                    .border(1.dp, colors.divider, AppButtonShape)
                    .clickable(role = Role.Button, onClick = onRetry)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            ) {
                Text("重试", color = colors.textPrimary, fontSize = 12.sp)
            }
            Box(
                modifier = Modifier
                    .clip(AppButtonShape)
                    .border(1.dp, colors.divider, AppButtonShape)
                    .clickable(role = Role.Button, onClick = onDelete)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            ) {
                Text("删除", color = colors.textSecondary, fontSize = 12.sp)
            }
            Spacer(Modifier.weight(1f))
            Text(
                text = if (source.enabled) "已启用" else "已停用",
                color = if (source.enabled) colors.textPrimary else colors.textSecondary,
                fontSize = 12.sp,
            )
            MusicSourceSwitch(checked = source.enabled, onCheckedChange = onToggle)
        }
    }
}

@Composable
private fun SourceStatusChip(source: MusicSource) {
    val colors = MengYinTheme.colors
    val text = when {
        !source.enabled -> "已停用"
        source.status == SourceStatus.READY -> "可用"
        source.status == SourceStatus.INITIALIZING -> "初始化中"
        source.status == SourceStatus.FAILED -> "初始化失败"
        else -> source.status.label
    }
    val fg = when {
        !source.enabled -> colors.textSecondary
        source.status == SourceStatus.READY -> colors.accent
        else -> colors.textPrimary
    }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .border(1.dp, fg.copy(alpha = 0.45f), RoundedCornerShape(999.dp))
            .padding(horizontal = 9.dp, vertical = 4.dp),
    ) {
        Text(text = text, color = fg, fontSize = 11.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun MusicSourceSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val colors = MengYinTheme.colors
    Box(
        modifier = Modifier
            .size(width = 44.dp, height = 24.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(if (checked) colors.accent else colors.divider)
            .clickable(role = Role.Switch) { onCheckedChange(!checked) }
            .padding(horizontal = 3.dp),
        contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .size(18.dp)
                .clip(CircleShape)
                .background(Color.White),
        )
    }
}

@Composable
fun MusicSourceEntrySection(
    sources: List<MusicSource>,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MengYinTheme.colors
    val ready = sources.count { it.enabled && it.status == SourceStatus.READY }
    val failed = sources.count { it.enabled && it.status == SourceStatus.FAILED }
    val trailing = when {
        sources.isEmpty() -> "未导入"
        failed > 0 -> "可用 $ready · 失败 $failed"
        else -> "可用 $ready / ${sources.size}"
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(colors.surface)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "自定义音乐源",
                color = colors.textPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            Text(text = trailing, color = colors.textSecondary, fontSize = 12.sp)
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(AppButtonShape)
                .background(colors.background)
                .clickable(role = Role.Button, onClick = onOpen)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(text = "洛雪兼容 JS 脚本", color = colors.textPrimary, fontSize = 14.sp)
                Text(
                    text = "导入、启停与管理自定义音源",
                    color = colors.textSecondary,
                    fontSize = 11.sp,
                )
            }
            Text(text = "管理", color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        }
    }
}