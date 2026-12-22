package com.chiyin.carmusic.ui

import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chiyin.carmusic.R
import com.chiyin.carmusic.data.LibraryRepository
import com.chiyin.carmusic.playback.PlayerViewModel
import com.chiyin.carmusic.ui.theme.AppButtonShape
import com.chiyin.carmusic.ui.theme.MengYinTheme
import com.chiyin.carmusic.ui.theme.mengYinBackground
import kotlinx.coroutines.launch

/**
 * 应用内 SAF 文件夹浏览器：
 * 进入文件夹即可看到子文件夹和音乐文件；点音乐文件会扫描当前目录曲目作为新的播放队列并立即起播。
 */
@Composable
fun FolderBrowserScreen(
    viewModel: PlayerViewModel,
    treeUri: Uri,
    onClose: () -> Unit,
    onPlayed: () -> Unit,
    onPickLocation: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val colors = MengYinTheme.colors
    val rootId = remember(treeUri) { DocumentsContract.getTreeDocumentId(treeUri) }
    var currentDirId by remember(treeUri) { mutableStateOf(rootId) }
    val parents = remember(treeUri) { mutableStateListOf<Pair<String, String>>() }
    var listing by remember(treeUri) { mutableStateOf<LibraryRepository.FolderListing?>(null) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf(false) }

    val goBack: () -> Unit = {
        if (parents.isNotEmpty()) {
            currentDirId = parents.removeAt(parents.lastIndex).first
        } else {
            onClose()
        }
    }
    BackHandler { goBack() }

    LaunchedEffect(treeUri, currentDirId) {
        loading = true
        failed = false
        val result = runCatching { viewModel.listFolderDirectory(treeUri, currentDirId) }.getOrNull()
        listing = result
        failed = result == null
        loading = false
    }

    val current = listing
    val title = current?.displayName ?: "正在打开文件夹…"
    val audioCount = current?.audio?.size ?: 0
    val dirCount = current?.directories?.size ?: 0

    Column(modifier.fillMaxSize().mengYinBackground(colors)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(66.dp)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .clickable(onClick = goBack),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_arrow_back),
                    contentDescription = "返回",
                    tint = colors.textPrimary,
                    modifier = Modifier.size(24.dp),
                )
            }
            Column(Modifier.weight(1f).padding(start = 6.dp)) {
                Text(
                    text = title,
                    color = colors.textPrimary,
                    fontSize = 21.sp,
                    fontFamily = FontFamily.Serif,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (loading) "正在读取…" else "$dirCount 个文件夹 · $audioCount 首音乐 · 点歌即播",
                    color = colors.textSecondary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (onPickLocation != null) {
                Box(
                    modifier = Modifier
                        .height(34.dp)
                        .clip(AppButtonShape)
                        .clickable(enabled = !picked, onClick = onPickLocation)
                        .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "其他位置",
                        color = colors.accent,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.divider))

        when {
            loading && current == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = colors.accent, strokeWidth = 2.dp)
            }
            failed -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "无法读取这个文件夹，请返回或重新选择位置",
                    color = colors.textSecondary,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(24.dp),
                )
            }
            current != null && current.directories.isEmpty() && current.audio.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "这个文件夹里没有子文件夹或音乐文件",
                        color = colors.textSecondary,
                        fontSize = 14.sp,
                        modifier = Modifier.padding(24.dp),
                    )
                }
            }
            current != null -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            ) {
                items(current.directories, key = { "dir-${it.docId}" }) { entry ->
                    BrowserRow(
                        entry = entry,
                        playing = false,
                        enabled = !picked,
                        onClick = {
                            parents.add(currentDirId to current.displayName)
                            currentDirId = entry.docId
                        },
                    )
                }
                items(current.audio, key = { "audio-${it.docId}" }) { entry ->
                    BrowserRow(
                        entry = entry,
                        playing = false,
                        enabled = !picked,
                        onClick = {
                            if (!picked) {
                                picked = true
                                // 点中歌名立即跳转播放页；目录扫描与起播在后台完成。
                                viewModel.playFolderAudioAsync(
                                    treeUri = treeUri,
                                    dirDocId = currentDirId,
                                    folderName = current.displayName,
                                    clickedUri = entry.uri,
                                )
                                onPlayed()
                            }
                        },
                    )
                }
                item { Box(Modifier.height(12.dp)) }
            }
        }

    }
}

@Composable
private fun BrowserRow(
    entry: LibraryRepository.BrowserEntry,
    playing: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = MengYinTheme.colors
    val dir = entry.isDirectory
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(colors.surface)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(if (dir) colors.accentSoft else colors.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(if (dir) R.drawable.ic_folder else R.drawable.ic_music),
                contentDescription = null,
                tint = if (dir) colors.accent else colors.textSecondary,
                modifier = Modifier.size(20.dp),
            )
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(
                text = entry.name,
                color = colors.textPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = if (dir) "文件夹 · 点击进入" else "点击歌名直接播放",
                color = colors.textSecondary,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        when {
            playing -> CircularProgressIndicator(
                color = colors.accent,
                strokeWidth = 2.dp,
                modifier = Modifier.size(18.dp),
            )
            else -> Text(
                text = "›",
                color = if (dir) colors.textTertiary else colors.accent,
                fontSize = 24.sp,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
    }
}
