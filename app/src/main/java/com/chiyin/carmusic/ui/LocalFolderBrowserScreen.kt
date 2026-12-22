package com.chiyin.carmusic.ui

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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chiyin.carmusic.R
import com.chiyin.carmusic.data.LibraryRepository
import com.chiyin.carmusic.playback.PlayerViewModel
import com.chiyin.carmusic.ui.theme.AppButtonShape
import com.chiyin.carmusic.ui.theme.MengYinTheme
import com.chiyin.carmusic.ui.theme.mengYinBackground

/**
 * 默认文件夹浏览器：直接读取文件系统并优先落在 U 盘根目录，不再先进入系统 SAF 选择器。
 * 整行点击即可进入子目录；点击歌曲文件名立即跳转播放页并在后台构建当前目录队列。
 */
@Composable
fun LocalFolderBrowserScreen(
    viewModel: PlayerViewModel,
    onClose: () -> Unit,
    onPlayed: () -> Unit,
    onPickSystemFolder: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val colors = MengYinTheme.colors
    var roots by remember { mutableStateOf<List<LibraryRepository.StorageRoot>>(emptyList()) }
    var rootsLoaded by remember { mutableStateOf(false) }
    var root by remember { mutableStateOf<LibraryRepository.StorageRoot?>(null) }
    var currentPath by remember { mutableStateOf<String?>(null) }
    val parents = remember { mutableStateListOf<Pair<String, String>>() }
    var listing by remember { mutableStateOf<LibraryRepository.LocalFolderListing?>(null) }
    var loading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf(false) }
    var gridView by rememberSaveable { mutableStateOf(false) }

    fun openRoot(target: LibraryRepository.StorageRoot) {
        root = target
        parents.clear()
        listing = null
        currentPath = target.path
        menuOpen = false
        picked = false
    }

    val goBack: () -> Unit = {
        if (parents.isNotEmpty()) {
            currentPath = parents.removeAt(parents.lastIndex).first
        } else {
            onClose()
        }
    }
    BackHandler { goBack() }

    LaunchedEffect(Unit) {
        val found = viewModel.localStorageRoots()
        roots = found
        rootsLoaded = true
        if (found.isNotEmpty()) {
            // 有可移除存储且确实有文件（U 盘 / SD 卡）时默认先打开它；空的占位挂载回退内部存储。
            val preferred = found.firstOrNull { it.removable && it.hasContent }
                ?: found.firstOrNull { !it.removable }
                ?: found.first()
            openRoot(preferred)
        }
    }

    LaunchedEffect(currentPath) {
        val path = currentPath ?: return@LaunchedEffect
        loading = true
        failed = false
        val result = viewModel.listLocalDirectory(path)
        listing = result
        failed = result == null
        loading = false
        if (result != null) {
            // 在用户浏览文件名时后台预读元数据，点歌时直接起播不等待。
            viewModel.warmLocalDirectory(result.path, result.displayName)
        }
    }

    val current = listing
    val title = when {
        parents.isEmpty() -> root?.label ?: current?.displayName ?: "文件夹"
        current != null -> current.displayName
        else -> "正在读取…"
    }
    val audioCount = current?.audio?.size ?: 0
    val dirCount = current?.directories?.size ?: 0
    val folderName = current?.displayName ?: title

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
                    text = when {
                        loading && current == null -> "正在读取…"
                        else -> "$dirCount 个文件夹 · $audioCount 首音乐 · 点歌即播"
                    },
                    color = colors.textSecondary,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (roots.isNotEmpty()) {
                // 无底色、无文字的列表 / 宫格视图切换按钮，位于切换存储按钮前方。
                Box(
                    modifier = Modifier
                        .padding(end = 4.dp)
                        .size(34.dp)
                        .clip(AppButtonShape)
                        .clickable(
                            enabled = !picked,
                            role = Role.Button,
                            onClickLabel = if (gridView) "切换为列表显示" else "切换为宫格显示",
                        ) { gridView = !gridView },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(if (gridView) R.drawable.ic_view_list else R.drawable.ic_view_grid),
                        contentDescription = if (gridView) "切换为列表显示" else "切换为宫格显示",
                        tint = colors.textSecondary,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Box {
                    Box(
                        modifier = Modifier
                            .height(34.dp)
                            .clip(AppButtonShape)
                            .background(colors.surface)
                            .clickable(enabled = !picked) { menuOpen = true }
                            .padding(horizontal = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = if (roots.size > 1) "切换存储 ▾" else "存储位置 ▾",
                            color = colors.accent,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    DropdownMenu(
                        expanded = menuOpen,
                        onDismissRequest = { menuOpen = false },
                        containerColor = colors.surfaceElevated,
                    ) {
                        roots.forEach { item ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = (if (item.path == root?.path) "✓ " else "") + item.label,
                                        color = colors.textPrimary,
                                        fontSize = 14.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                onClick = { openRoot(item) },
                            )
                        }
                        if (onPickSystemFolder != null) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = "系统文件夹选择…",
                                        color = colors.accent,
                                        fontSize = 14.sp,
                                    )
                                },
                                onClick = {
                                    menuOpen = false
                                    onPickSystemFolder()
                                },
                            )
                        }
                    }
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.divider))

        when {
            !rootsLoaded -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = colors.accent, strokeWidth = 2.dp)
            }
            roots.isEmpty() -> Column(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "没有直接找到可读取的 U 盘或存储卡",
                    color = colors.textPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = "请确认车机已挂载 U 盘并授予存储权限；也可以使用系统文件夹选择器手动授权。",
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 8.dp),
                )
                if (onPickSystemFolder != null) {
                    Box(
                        modifier = Modifier
                            .padding(top = 18.dp)
                            .height(36.dp)
                            .clip(AppButtonShape)
                            .background(colors.accent)
                            .clickable(onClick = onPickSystemFolder)
                            .padding(horizontal = 16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "打开系统文件夹选择",
                            color = colors.onAccent,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
            loading && current == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = colors.accent, strokeWidth = 2.dp)
            }
            failed -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "无法读取这个文件夹，请返回或切换存储位置",
                    color = colors.textSecondary,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(24.dp),
                )
            }
            current != null && current.directories.isEmpty() && current.audio.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "这里没有子文件夹或可播放的音乐文件",
                        color = colors.textSecondary,
                        fontSize = 14.sp,
                        modifier = Modifier.padding(24.dp),
                    )
                }
            }
            current != null && !gridView -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
            ) {
                items(current.directories, key = { "dir-${it.path}" }) { entry ->
                    LocalBrowserRow(
                        name = entry.name,
                        isDirectory = true,
                        enabled = !picked,
                        onClick = {
                            parents.add((currentPath ?: current.path) to current.displayName)
                            currentPath = entry.path
                            picked = false
                        },
                    )
                }
                items(current.audio, key = { "audio-${it.path}" }) { entry ->
                    LocalBrowserRow(
                        name = entry.name,
                        isDirectory = false,
                        enabled = !picked,
                        onClick = {
                            if (!picked) {
                                picked = true
                                // 先跳转播放页，再后台扫描当前目录并起播，避免停留在浏览器等待。
                                viewModel.playLocalFolderAudio(current.path, entry.path, folderName)
                                onPlayed()
                            }
                        },
                    )
                }
                item { Box(Modifier.height(12.dp)) }
            }
            current != null -> LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 136.dp),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
            ) {
                gridItems(current.directories, key = { "dir-${it.path}" }) { entry ->
                    LocalBrowserGridCard(
                        name = entry.name,
                        isDirectory = true,
                        enabled = !picked,
                        onClick = {
                            parents.add((currentPath ?: current.path) to current.displayName)
                            currentPath = entry.path
                            picked = false
                        },
                    )
                }
                gridItems(current.audio, key = { "audio-${it.path}" }) { entry ->
                    LocalBrowserGridCard(
                        name = entry.name,
                        isDirectory = false,
                        enabled = !picked,
                        onClick = {
                            if (!picked) {
                                picked = true
                                viewModel.playLocalFolderAudio(current.path, entry.path, folderName)
                                onPlayed()
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun LocalBrowserRow(
    name: String,
    isDirectory: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = MengYinTheme.colors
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
                .background(if (isDirectory) colors.accentSoft else colors.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(if (isDirectory) R.drawable.ic_folder else R.drawable.ic_music),
                contentDescription = null,
                tint = if (isDirectory) colors.accent else colors.textSecondary,
                modifier = Modifier.size(20.dp),
            )
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(
                text = name,
                color = colors.textPrimary,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = if (isDirectory) "文件夹 · 点击进入" else "点击歌名直接播放",
                color = colors.textSecondary,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = "›",
            color = if (isDirectory) colors.textTertiary else colors.accent,
            fontSize = 24.sp,
            modifier = Modifier.padding(start = 8.dp),
        )
    }
}

@Composable
private fun LocalBrowserGridCard(
    name: String,
    isDirectory: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = MengYinTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 124.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(colors.surface)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(if (isDirectory) colors.accentSoft else colors.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(if (isDirectory) R.drawable.ic_folder else R.drawable.ic_music),
                contentDescription = null,
                tint = if (isDirectory) colors.accent else colors.textSecondary,
                modifier = Modifier.size(22.dp),
            )
        }
        Text(
            text = name,
            color = colors.textPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        )
        Text(
            text = if (isDirectory) "文件夹 · 点击进入" else "点击歌名直接播放",
            color = colors.textSecondary,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 3.dp),
        )
    }
}
