package com.baimiao.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.zIndex
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.baimiao.desktop.core.AppInfo
import com.baimiao.desktop.data.download.DownloadState
import com.baimiao.desktop.ui.components.BaimiaoConfirmDialog
import com.baimiao.desktop.ui.components.BaimiaoSnackbarBar
import com.baimiao.desktop.ui.components.BrandMark
import com.baimiao.desktop.ui.components.Hairline
import com.baimiao.desktop.ui.components.LocalImageLoader
import com.baimiao.desktop.ui.screens.detail.DetailScreen
import com.baimiao.desktop.ui.screens.discover.DiscoverScreen
import com.baimiao.desktop.ui.screens.downloads.DownloadsScreen
import com.baimiao.desktop.ui.screens.history.HistoryScreen
import com.baimiao.desktop.ui.screens.library.BookshelfScreen
import com.baimiao.desktop.ui.screens.reader.ReaderScreen
import com.baimiao.desktop.ui.screens.settings.SettingsScreen
import com.baimiao.desktop.ui.theme.BaimiaoTheme
import com.baimiao.desktop.ui.theme.BaimiaoType
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.awt.FileDialog
import java.awt.Frame
import java.io.File

enum class RootTab(val label: String, val icon: ImageVector) {
    DISCOVER("发现", Icons.Outlined.Explore),
    BOOKSHELF("书架", Icons.Outlined.Bookmarks),
    HISTORY("历史", Icons.Outlined.History),
    DOWNLOADS("下载", Icons.Outlined.Download),
    SETTINGS("设置", Icons.Outlined.Settings),
}

private sealed interface OverlayDestination {
    data class Detail(val comic: com.baimiao.desktop.core.model.Comic?, val sourceId: String, val mangaId: String) : OverlayDestination
    data class Reader(val sourceId: String, val mangaId: String, val chapterId: String?) : OverlayDestination
}

/**
 * Root composable: theme, sidebar navigation, overlays (detail/reader), backup import flow and snackbar.
 */
@Composable
fun BaimiaoApp(
    container: AppContainer,
    isFullscreen: Boolean,
    onSetFullscreen: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val settings by container.settingsStore.state.collectAsState()
    BaimiaoTheme(themeMode = settings.theme) {
      CompositionLocalProvider(LocalImageLoader provides container.imageLoader) {
        val scope = rememberCoroutineScope()
        val colors = BaimiaoTheme.colors
        var rootTab by remember { mutableStateOf(RootTab.DISCOVER) }
        val stack = remember { mutableStateListOf<OverlayDestination>() }
        val rootFocus = remember { FocusRequester() }
        var snackbarMessage by remember { mutableStateOf<String?>(null) }
        var snackbarId by remember { mutableIntStateOf(0) }
        var pendingImport by remember { mutableStateOf<File?>(null) }
        var importing by remember { mutableStateOf(false) }
        val tasks by container.downloadManager.tasks.collectAsState()

        val showMessage: (String) -> Unit = { message ->
            snackbarMessage = message
            snackbarId += 1
        }

        LaunchedEffect(snackbarId) {
            if (snackbarMessage != null) {
                delay(3_200L)
                snackbarMessage = null
            }
        }

        LaunchedEffect(Unit) {
            runCatching { rootFocus.requestFocus() }
        }

        fun openDetail(comic: com.baimiao.desktop.core.model.Comic) {
            stack.add(OverlayDestination.Detail(comic = comic, sourceId = comic.sourceId, mangaId = comic.id))
        }

        fun openDetail(sourceId: String, mangaId: String) {
            stack.add(OverlayDestination.Detail(comic = null, sourceId = sourceId, mangaId = mangaId))
        }

        fun openReader(sourceId: String, mangaId: String, chapterId: String?) {
            stack.add(OverlayDestination.Reader(sourceId = sourceId, mangaId = mangaId, chapterId = chapterId))
        }

        fun chooseBackupFile() {
            try {
                val dialog = FileDialog(null as Frame?, "选择白描备份文件", FileDialog.LOAD)
                dialog.directory = container.paths.backupsDir.toString()
                dialog.file = "*.json"
                dialog.isVisible = true
                val directory = dialog.directory
                val file = dialog.file
                dialog.dispose()
                if (directory != null && file != null) {
                    val chosen = File(directory, file)
                    if (chosen.isFile) {
                        pendingImport = chosen
                    } else {
                        showMessage("没有找到所选备份文件。")
                    }
                }
            } catch (t: Throwable) {
                showMessage("无法打开文件选择器：${t.message ?: "未知错误"}")
            }
        }

        Box(
            modifier = modifier
                .fillMaxSize()
                .background(colors.paper)
                .focusRequester(rootFocus)
                .focusable()
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown) {
                        val top = stack.lastOrNull()
                        when {
                            event.isCtrlPressed && event.key == Key.O -> {
                                if (!importing && pendingImport == null) chooseBackupFile()
                                true
                            }
                            event.key == Key.F11 && top is OverlayDestination.Reader -> {
                                onSetFullscreen(!isFullscreen)
                                true
                            }
                            event.key == Key.Escape && pendingImport == null && !importing && top is OverlayDestination.Detail -> {
                                stack.removeLastOrNull()
                                true
                            }
                            else -> false
                        }
                    } else {
                        false
                    }
                },
        ) {
            if (stack.isEmpty()) {
                Row(Modifier.fillMaxSize()) {
                    Sidebar(
                        current = rootTab,
                        activeDownloads = tasks.count { it.state == DownloadState.QUEUED || it.state == DownloadState.DOWNLOADING },
                        onSelect = { tab ->
                            rootTab = tab
                            runCatching { rootFocus.requestFocus() }
                        },
                    )
                    Box(Modifier.weight(1f).fillMaxHeight()) {
                        when (rootTab) {
                            RootTab.DISCOVER -> DiscoverScreen(
                                container = container,
                                onOpenComic = { comic -> openDetail(comic) },
                                onMessage = showMessage,
                                modifier = Modifier.fillMaxSize(),
                            )
                            RootTab.BOOKSHELF -> BookshelfScreen(
                                container = container,
                                onOpenComic = { comic -> openDetail(comic) },
                                onOpenReader = { sourceId, mangaId, chapterId -> openReader(sourceId, mangaId, chapterId) },
                                onGoDiscover = { rootTab = RootTab.DISCOVER },
                                onMessage = showMessage,
                                modifier = Modifier.fillMaxSize(),
                            )
                            RootTab.HISTORY -> HistoryScreen(
                                container = container,
                                onOpenComic = { comic -> openDetail(comic) },
                                onOpenReader = { sourceId, mangaId, chapterId -> openReader(sourceId, mangaId, chapterId) },
                                onGoDiscover = { rootTab = RootTab.DISCOVER },
                                onMessage = showMessage,
                                modifier = Modifier.fillMaxSize(),
                            )
                            RootTab.DOWNLOADS -> DownloadsScreen(
                                container = container,
                                onOpenReader = { sourceId, mangaId, chapterId -> openReader(sourceId, mangaId, chapterId) },
                                onOpenComic = { comic -> openDetail(comic) },
                                onGoDiscover = { rootTab = RootTab.DISCOVER },
                                onMessage = showMessage,
                                modifier = Modifier.fillMaxSize(),
                            )
                            RootTab.SETTINGS -> SettingsScreen(
                                container = container,
                                onMessage = showMessage,
                                onRequestImport = { if (!importing && pendingImport == null) chooseBackupFile() },
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }
            } else {
                when (val top = stack.last()) {
                    is OverlayDestination.Detail -> DetailScreen(
                        container = container,
                        sourceId = top.sourceId,
                        mangaId = top.mangaId,
                        initialComic = top.comic,
                        onBack = { stack.removeLastOrNull() },
                        onOpenReader = { sourceId, mangaId, chapterId -> openReader(sourceId, mangaId, chapterId) },
                        onOpenDownloads = {
                            rootTab = RootTab.DOWNLOADS
                            stack.clear()
                        },
                        onMessage = showMessage,
                        modifier = Modifier.fillMaxSize(),
                    )
                    is OverlayDestination.Reader -> ReaderScreen(
                        container = container,
                        sourceId = top.sourceId,
                        mangaId = top.mangaId,
                        initialChapterId = top.chapterId,
                        isFullscreen = isFullscreen,
                        onBack = {
                            if (isFullscreen) onSetFullscreen(false)
                            stack.removeLastOrNull()
                        },
                        onToggleFullscreen = { onSetFullscreen(!isFullscreen) },
                        onMessage = showMessage,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            if (importing) {
                Box(
                    modifier = Modifier.fillMaxSize().background(colors.scrim.copy(alpha = 0.35f)).zIndex(70f),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(colors.paperRaised)
                            .border(0.6.dp, colors.rule, RoundedCornerShape(6.dp))
                            .padding(horizontal = 24.dp, vertical = 18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text("正在恢复本地备份…", style = BaimiaoType.titleMedium, color = colors.ink)
                        Spacer(Modifier.height(6.dp))
                        Text("请稍候，不要关闭窗口。", style = BaimiaoType.bodySmall, color = colors.inkMuted)
                    }
                }
            }

            val importFile = pendingImport
            if (importFile != null && !importing) {
                BaimiaoConfirmDialog(
                    title = "恢复本地备份？",
                    message = "将用所选备份覆盖当前书架、历史、进度、搜索记录与设置。已下载的离线图片文件不会被删除。\n\n文件：${importFile.name}",
                    confirmText = "恢复备份",
                    dismissText = "取消",
                    dangerous = true,
                    onDismissRequest = { pendingImport = null },
                    onConfirm = {
                        pendingImport = null
                        if (isFullscreen) onSetFullscreen(false)
                        scope.launch {
                            importing = true
                            val result = runCatching { container.backupService.importFromFile(importFile.toPath()) }
                            importing = false
                            result.onSuccess { summary ->
                                rootTab = RootTab.DISCOVER
                                stack.clear()
                                showMessage("已恢复备份：书架 ${summary.bookshelfCount} 本，历史 ${summary.historyCount} 条，进度 ${summary.progressCount} 条")
                            }.onFailure { error ->
                                showMessage(error.message ?: "导入备份失败，现有数据未改动。")
                            }
                        }
                    },
                )
            }

            snackbarMessage?.let { message ->
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 24.dp, vertical = 22.dp)
                        .zIndex(120f),
                ) {
                    BaimiaoSnackbarBar(message = message)
                }
            }
        }
      }
    }
}

@Composable
private fun Sidebar(
    current: RootTab,
    activeDownloads: Int,
    onSelect: (RootTab) -> Unit,
) {
    val colors = BaimiaoTheme.colors
    Row(Modifier.width(196.dp).fillMaxHeight().background(colors.paper)) {
        Column(Modifier.weight(1f).fillMaxHeight().padding(horizontal = 14.dp, vertical = 18.dp)) {
            Box(Modifier.padding(horizontal = 6.dp, vertical = 4.dp)) {
                BrandMark()
            }
            Spacer(Modifier.height(24.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                RootTab.entries.forEach { tab ->
                    SidebarItem(
                        tab = tab,
                        selected = tab == current,
                        badge = if (tab == RootTab.DOWNLOADS && activeDownloads > 0) activeDownloads else null,
                        onClick = { onSelect(tab) },
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            Column(Modifier.padding(horizontal = 6.dp)) {
                Hairline()
                Spacer(Modifier.height(10.dp))
                Text("本地优先 · 无账号", style = BaimiaoType.labelSmall, color = colors.inkFaint)
                Text("数据仅保存在本机", style = BaimiaoType.labelSmall, color = colors.inkFaint)
                Spacer(Modifier.height(4.dp))
                Text("v${AppInfo.version}", style = BaimiaoType.labelSmall, color = colors.inkFaint)
            }
        }
        Box(Modifier.width(0.6.dp).fillMaxHeight().background(colors.rule))
    }
}

@Composable
private fun SidebarItem(
    tab: RootTab,
    selected: Boolean,
    badge: Int?,
    onClick: () -> Unit,
) {
    val colors = BaimiaoTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(4.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(42.dp)
            .clip(shape)
            .border(if (focused) 2.dp else 0.dp, if (focused) colors.indigo else Color.Transparent, shape)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Tab,
                onClickLabel = tab.label,
                onClick = onClick,
            )
            .semantics { contentDescription = if (selected) "${tab.label}，当前页面" else tab.label },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .padding(start = 4.dp)
                .width(3.dp)
                .height(18.dp)
                .background(if (selected) colors.seal else Color.Transparent, RoundedCornerShape(1.5.dp)),
        )
        Spacer(Modifier.width(10.dp))
        Icon(
            imageVector = tab.icon,
            contentDescription = null,
            tint = if (selected) colors.ink else colors.inkMuted,
            modifier = Modifier.size(19.dp),
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = tab.label,
            style = BaimiaoType.bodyMedium.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal),
            color = if (selected) colors.ink else colors.inkMuted,
            modifier = Modifier.weight(1f),
        )
        if (badge != null) {
            Box(
                modifier = Modifier
                    .padding(end = 8.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(colors.indigoSoft)
                    .padding(horizontal = 5.dp, vertical = 1.dp),
            ) {
                Text("$badge", style = BaimiaoType.labelSmall, color = colors.indigo)
            }
        }
    }
}
