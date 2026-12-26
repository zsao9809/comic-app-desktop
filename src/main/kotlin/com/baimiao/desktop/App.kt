package com.baimiao.desktop

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.TooltipArea
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.FullscreenExit
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.MenuOpen
import androidx.compose.material.icons.outlined.Person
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.baimiao.desktop.core.AppInfo
import com.baimiao.desktop.data.download.DownloadState
import com.baimiao.desktop.ui.components.BaimiaoConfirmDialog
import com.baimiao.desktop.ui.components.BaimiaoSnackbarBar
import com.baimiao.desktop.ui.components.BrandMark
import com.baimiao.desktop.ui.components.Hairline
import com.baimiao.desktop.ui.components.LocalImageLoader
import com.baimiao.desktop.ui.components.rememberBaimiaoScrollbarStyle
import com.baimiao.desktop.ui.screens.detail.DetailScreen
import com.baimiao.desktop.ui.screens.discover.DiscoverScreen
import com.baimiao.desktop.ui.screens.downloads.DownloadsScreen
import com.baimiao.desktop.ui.screens.history.HistoryScreen
import com.baimiao.desktop.ui.screens.home.HomeScreen
import com.baimiao.desktop.ui.screens.library.BookshelfScreen
import com.baimiao.desktop.ui.screens.onboarding.OnboardingScreen
import com.baimiao.desktop.ui.screens.profile.ProfileScreen
import com.baimiao.desktop.ui.screens.reader.ReaderScreen
import com.baimiao.desktop.ui.screens.search.SearchResultsScreen
import com.baimiao.desktop.ui.screens.settings.AboutScreen
import com.baimiao.desktop.ui.screens.settings.PrivacyScreen
import com.baimiao.desktop.ui.screens.settings.ReaderSettingsScreen
import com.baimiao.desktop.ui.screens.settings.SettingsScreen
import com.baimiao.desktop.ui.screens.settings.SourceInfoScreen
import com.baimiao.desktop.ui.screens.settings.SourceSpeedTestScreen
import com.baimiao.desktop.ui.screens.sync.SyncScreen
import com.baimiao.desktop.ui.theme.BaimiaoSerif
import com.baimiao.desktop.ui.theme.BaimiaoTheme
import com.baimiao.desktop.ui.theme.BaimiaoType
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.awt.FileDialog
import java.awt.Frame
import java.io.File

enum class RootTab(val label: String, val icon: ImageVector) {
    HOME("首页", Icons.Outlined.Home),
    DISCOVER("发现", Icons.Outlined.Explore),
    BOOKSHELF("书架", Icons.Outlined.Bookmarks),
    HISTORY("历史", Icons.Outlined.History),
    DOWNLOADS("下载", Icons.Outlined.Download),
    PROFILE("我的", Icons.Outlined.Person),
    SETTINGS("设置", Icons.Outlined.Settings),
}

private val SIDEBAR_EXPANDED_WIDTH = 208.dp
private val SIDEBAR_RAIL_WIDTH = 68.dp
private val SIDEBAR_AUTO_COLLAPSE_WIDTH = 1120.dp

private data class SidebarGroup(val title: String, val tabs: List<RootTab>)

private val sidebarGroups = listOf(
    SidebarGroup("浏览", listOf(RootTab.HOME, RootTab.DISCOVER)),
    SidebarGroup("书库", listOf(RootTab.BOOKSHELF, RootTab.HISTORY, RootTab.DOWNLOADS)),
    SidebarGroup("应用", listOf(RootTab.PROFILE, RootTab.SETTINGS)),
)

private sealed interface OverlayDestination {
    data class Detail(
        val comic: com.baimiao.desktop.core.model.Comic?,
        val sourceId: String,
        val mangaId: String,
    ) : OverlayDestination

    data class Reader(
        val sourceId: String,
        val mangaId: String,
        val chapterId: String?,
    ) : OverlayDestination

    data class SearchResults(val sourceId: String, val query: String) : OverlayDestination
    data object ReaderSettings : OverlayDestination
    data object SourceInfo : OverlayDestination
    data class SourceSpeedTest(val sourceId: String) : OverlayDestination
    data object About : OverlayDestination
    data object Privacy : OverlayDestination
    data object Sync : OverlayDestination
}

/**
 * Root composable: onboarding gate, paper-ink theme, responsive desktop sidebar navigation,
 * overlays, global desktop shortcuts, backup import flow, fullscreen exit pill and snackbar.
 */
@Composable
fun BaimiaoApp(
    container: AppContainer,
    isFullscreen: Boolean,
    onSetFullscreen: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    isWindowVisible: Boolean = true,
) {
    val settings by container.settingsStore.state.collectAsState()
    BaimiaoTheme(themeMode = settings.theme) {
        CompositionLocalProvider(LocalImageLoader provides container.imageLoader) {
            val scope = rememberCoroutineScope()
            val colors = BaimiaoTheme.colors
            var rootTab by remember { mutableStateOf(RootTab.HOME) }
            val stack = remember { mutableStateListOf<OverlayDestination>() }
            val rootFocus = remember { FocusRequester() }
            var snackbarMessage by remember { mutableStateOf<String?>(null) }
            var snackbarId by remember { mutableIntStateOf(0) }
            var pendingImport by remember { mutableStateOf<File?>(null) }
            var importing by remember { mutableStateOf(false) }
            var syncBusy by remember { mutableStateOf(false) }
            var sidebarExpandedOverride by remember { mutableStateOf<Boolean?>(null) }
            val importScrimInteraction = remember { MutableInteractionSource() }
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

            LaunchedEffect(settings.onboardingComplete, stack.size, rootTab) {
                if (settings.onboardingComplete && stack.isEmpty()) {
                    runCatching { rootFocus.requestFocus() }
                }
            }

            fun openDetail(comic: com.baimiao.desktop.core.model.Comic) {
                stack.add(OverlayDestination.Detail(comic = comic, sourceId = comic.sourceId, mangaId = comic.id))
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

            BoxWithConstraints(modifier = modifier.fillMaxSize().background(colors.paper)) {
                val autoSidebarExpanded = maxWidth >= SIDEBAR_AUTO_COLLAPSE_WIDTH
                val sidebarExpanded = sidebarExpandedOverride ?: autoSidebarExpanded
                val canUseShortcuts = !syncBusy && !importing && pendingImport == null
                val isReaderTop = stack.lastOrNull() is OverlayDestination.Reader

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .focusRequester(rootFocus)
                        .focusable()
                        .onPreviewKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown || !settings.onboardingComplete) {
                                return@onPreviewKeyEvent false
                            }
                            val ctrlOnly = event.isCtrlPressed && !event.isAltPressed
                            when {
                                event.key == Key.F11 -> {
                                    onSetFullscreen(!isFullscreen)
                                    true
                                }
                                ctrlOnly && event.key == Key.O -> {
                                    if (canUseShortcuts) chooseBackupFile()
                                    true
                                }
                                ctrlOnly && canUseShortcuts && stack.isEmpty() && event.key == Key.B -> {
                                    sidebarExpandedOverride = !sidebarExpanded
                                    true
                                }
                                ctrlOnly && canUseShortcuts && stack.isEmpty() -> {
                                    val tab = when (event.key) {
                                        Key.One -> RootTab.HOME
                                        Key.Two -> RootTab.DISCOVER
                                        Key.Three -> RootTab.BOOKSHELF
                                        Key.Four -> RootTab.HISTORY
                                        Key.Five -> RootTab.DOWNLOADS
                                        Key.Six -> RootTab.PROFILE
                                        Key.Seven -> RootTab.SETTINGS
                                        else -> null
                                    }
                                    if (tab != null) {
                                        rootTab = tab
                                        true
                                    } else {
                                        false
                                    }
                                }
                                else -> false
                            }
                        }
                        // Bubble-phase Esc fallback: dialogs/filter sheets/reader consume Escape first;
                        // if nothing did and a subpage overlay is open, return to the previous screen.
                        // On root pages Escape leaves fullscreen (except during modal import/sync flows).
                        .onKeyEvent { event ->
                            if (
                                event.type != KeyEventType.KeyDown ||
                                event.key != Key.Escape ||
                                !settings.onboardingComplete
                            ) {
                                return@onKeyEvent false
                            }
                            when {
                                !canUseShortcuts -> false
                                stack.isNotEmpty() -> {
                                    stack.removeLastOrNull()
                                    true
                                }
                                isFullscreen -> {
                                    onSetFullscreen(false)
                                    true
                                }
                                else -> false
                            }
                        },
                ) {
                    if (!settings.onboardingComplete) {
                        OnboardingScreen(
                            container = container,
                            onFinished = {
                                stack.clear()
                                rootTab = RootTab.HOME
                                runCatching { rootFocus.requestFocus() }
                            },
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else if (stack.isEmpty()) {
                        Row(Modifier.fillMaxSize()) {
                            Sidebar(
                                current = rootTab,
                                activeDownloads = tasks.count {
                                    it.state == DownloadState.QUEUED || it.state == DownloadState.DOWNLOADING
                                },
                                expanded = sidebarExpanded,
                                isFullscreen = isFullscreen,
                                onSelect = { tab -> rootTab = tab },
                                onToggleExpanded = { sidebarExpandedOverride = !sidebarExpanded },
                                onToggleFullscreen = { onSetFullscreen(!isFullscreen) },
                            )
                            Box(Modifier.weight(1f).fillMaxHeight()) {
                                when (rootTab) {
                                    RootTab.HOME -> HomeScreen(
                                        container = container,
                                        onOpenComic = { comic -> openDetail(comic) },
                                        onOpenReader = { sourceId, mangaId, chapterId -> openReader(sourceId, mangaId, chapterId) },
                                        onOpenSearch = { rootTab = RootTab.DISCOVER },
                                        onGoDiscover = { rootTab = RootTab.DISCOVER },
                                        onGoBookshelf = { rootTab = RootTab.BOOKSHELF },
                                        onMessage = showMessage,
                                        modifier = Modifier.fillMaxSize(),
                                    )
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
                                    RootTab.PROFILE -> ProfileScreen(
                                        container = container,
                                        onOpenHistory = { rootTab = RootTab.HISTORY },
                                        onOpenDownloads = { rootTab = RootTab.DOWNLOADS },
                                        onOpenReaderSettings = { stack.add(OverlayDestination.ReaderSettings) },
                                        onOpenSettings = { rootTab = RootTab.SETTINGS },
                                        onOpenSync = { stack.add(OverlayDestination.Sync) },
                                        onOpenSourceInfo = { stack.add(OverlayDestination.SourceInfo) },
                                        onOpenAbout = { stack.add(OverlayDestination.About) },
                                        onGoDiscover = { rootTab = RootTab.DISCOVER },
                                        onMessage = showMessage,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                    RootTab.SETTINGS -> SettingsScreen(
                                        container = container,
                                        onMessage = showMessage,
                                        onOpenSync = { stack.add(OverlayDestination.Sync) },
                                        onOpenReaderSettings = { stack.add(OverlayDestination.ReaderSettings) },
                                        onOpenSourceInfo = { stack.add(OverlayDestination.SourceInfo) },
                                        onOpenAbout = { stack.add(OverlayDestination.About) },
                                        onOpenPrivacy = { stack.add(OverlayDestination.Privacy) },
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
                                onSearchRequest = { sourceId, query ->
                                    if (query.isNotBlank()) stack.add(OverlayDestination.SearchResults(sourceId, query))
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
                                isWindowVisible = isWindowVisible,
                                modifier = Modifier.fillMaxSize(),
                            )
                            is OverlayDestination.SearchResults -> SearchResultsScreen(
                                container = container,
                                sourceId = top.sourceId,
                                initialQuery = top.query,
                                onBack = { stack.removeLastOrNull() },
                                onOpenComic = { comic -> openDetail(comic) },
                                onMessage = showMessage,
                                modifier = Modifier.fillMaxSize(),
                            )
                            OverlayDestination.ReaderSettings -> ReaderSettingsScreen(
                                container = container,
                                onBack = { stack.removeLastOrNull() },
                                onMessage = showMessage,
                                modifier = Modifier.fillMaxSize(),
                            )
                            OverlayDestination.SourceInfo -> SourceInfoScreen(
                                container = container,
                                onBack = { stack.removeLastOrNull() },
                                onOpenSpeedTest = { sourceId -> stack.add(OverlayDestination.SourceSpeedTest(sourceId)) },
                                onMessage = showMessage,
                                modifier = Modifier.fillMaxSize(),
                            )
                            is OverlayDestination.SourceSpeedTest -> SourceSpeedTestScreen(
                                container = container,
                                sourceId = top.sourceId,
                                onBack = { stack.removeLastOrNull() },
                                onMessage = showMessage,
                                modifier = Modifier.fillMaxSize(),
                            )
                            OverlayDestination.About -> AboutScreen(
                                container = container,
                                onBack = { stack.removeLastOrNull() },
                                onOpenPrivacy = { stack.add(OverlayDestination.Privacy) },
                                onMessage = showMessage,
                                modifier = Modifier.fillMaxSize(),
                            )
                            OverlayDestination.Privacy -> PrivacyScreen(
                                container = container,
                                onBack = { stack.removeLastOrNull() },
                                modifier = Modifier.fillMaxSize(),
                            )
                            OverlayDestination.Sync -> SyncScreen(
                                container = container,
                                onBack = { stack.removeLastOrNull() },
                                modifier = Modifier.fillMaxSize(),
                                onBusyChange = { syncBusy = it },
                            )
                        }
                    }

                    if (importing) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .zIndex(45f)
                                .background(colors.scrim.copy(alpha = 0.35f))
                                .clickable(interactionSource = importScrimInteraction, indication = null, onClick = {}),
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
                                    if (result.isSuccess) {
                                        // Restoring a backup should land in the app, not replay onboarding.
                                        runCatching { container.settingsStore.update { it.copy(onboardingComplete = true) } }
                                    }
                                    importing = false
                                    result.onSuccess { summary ->
                                        rootTab = RootTab.HOME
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
                        // Center feedback over the content pane rather than the whole window so it
                        // does not sit half under the sidebar on desktop.
                        val snackbarLeading = if (settings.onboardingComplete && stack.isEmpty()) {
                            if (sidebarExpanded) SIDEBAR_EXPANDED_WIDTH else SIDEBAR_RAIL_WIDTH
                        } else {
                            0.dp
                        }
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .padding(start = snackbarLeading)
                                .padding(horizontal = 24.dp, vertical = 22.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            BaimiaoSnackbarBar(message = message)
                        }
                    }

                    // Root pages keep the labeled sidebar fullscreen button; non-reader overlays
                    // hide the sidebar, so show a mouse-accessible exit pill docked bottom-end
                    // away from header actions and top-edge controls.
                    if (settings.onboardingComplete && isFullscreen && !isReaderTop && stack.isNotEmpty()) {
                        WindowExitFullscreenPill(
                            onClick = { onSetFullscreen(false) },
                            modifier = Modifier
                                .zIndex(48f)
                                .align(Alignment.BottomEnd)
                                .padding(end = 18.dp, bottom = 18.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WindowExitFullscreenPill(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BaimiaoTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier = modifier
            .height(36.dp)
            .testTag("window_exit_fullscreen")
            .clip(shape)
            .background(if (hovered) colors.paperRaised else colors.paper.copy(alpha = 0.94f))
            .border(if (focused) 2.dp else 0.8.dp, if (focused) colors.indigo else colors.rule, shape)
            .hoverable(interaction)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClickLabel = "退出全屏",
                onClick = onClick,
            )
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Outlined.FullscreenExit,
            contentDescription = null,
            tint = colors.ink,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text("退出全屏", style = BaimiaoType.labelLarge, color = colors.ink)
        Spacer(Modifier.width(8.dp))
        Text("F11", style = BaimiaoType.labelMedium, color = colors.inkFaint)
    }
}

@Composable
private fun Sidebar(
    current: RootTab,
    activeDownloads: Int,
    expanded: Boolean,
    isFullscreen: Boolean,
    onSelect: (RootTab) -> Unit,
    onToggleExpanded: () -> Unit,
    onToggleFullscreen: () -> Unit,
) {
    val colors = BaimiaoTheme.colors
    val rail = !expanded
    Row(
        modifier = Modifier
            .width(if (rail) SIDEBAR_RAIL_WIDTH else SIDEBAR_EXPANDED_WIDTH)
            .fillMaxHeight()
            .background(colors.paper),
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(horizontal = if (rail) 10.dp else 14.dp, vertical = 16.dp),
        ) {
            SidebarBrand(rail = rail)
            Spacer(Modifier.height(if (rail) 14.dp else 18.dp))
            val navScrollState = rememberScrollState()
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(navScrollState)
                        .selectableGroup(),
                    verticalArrangement = Arrangement.spacedBy(if (rail) 4.dp else 2.dp),
                ) {
                    sidebarGroups.forEachIndexed { groupIndex, group ->
                        if (groupIndex > 0) {
                            if (rail) {
                                Spacer(Modifier.height(2.dp))
                                Hairline(Modifier.padding(horizontal = 4.dp))
                                Spacer(Modifier.height(2.dp))
                            } else {
                                Spacer(Modifier.height(10.dp))
                            }
                        }
                        if (!rail) {
                            Text(
                                text = group.title,
                                style = BaimiaoType.labelMedium,
                                color = colors.inkFaint,
                                modifier = Modifier.padding(start = 10.dp, top = 2.dp, bottom = 4.dp),
                            )
                        }
                        group.tabs.forEach { tab ->
                            val shortcutIndex = RootTab.entries.indexOf(tab) + 1
                            SidebarItem(
                                tab = tab,
                                selected = tab == current,
                                rail = rail,
                                shortcut = "Ctrl+$shortcutIndex",
                                badge = if (tab == RootTab.DOWNLOADS && activeDownloads > 0) activeDownloads else null,
                                onClick = { onSelect(tab) },
                            )
                        }
                    }
                }
                VerticalScrollbar(
                    adapter = rememberScrollbarAdapter(navScrollState),
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .fillMaxHeight()
                        .padding(vertical = 2.dp),
                    style = rememberBaimiaoScrollbarStyle(colors),
                )
            }
            Spacer(Modifier.height(10.dp))
            SidebarFooter(
                rail = rail,
                isFullscreen = isFullscreen,
                onToggleFullscreen = onToggleFullscreen,
                onToggleSidebar = onToggleExpanded,
            )
        }
        Box(Modifier.width(0.6.dp).fillMaxHeight().background(colors.rule))
    }
}

@Composable
private fun SidebarBrand(rail: Boolean) {
    val colors = BaimiaoTheme.colors
    if (rail) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(colors.seal)
                    .semantics { contentDescription = "白描" },
                contentAlignment = Alignment.Center,
            ) {
                Text("白", fontFamily = BaimiaoSerif, fontSize = 18.sp, color = colors.onIndigo)
            }
            if (AppInfo.isPreview) {
                Spacer(Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(3.dp))
                        .background(colors.sealSoft)
                        .padding(horizontal = 5.dp, vertical = 1.dp)
                        .semantics { contentDescription = "预览版 · 含非官方预览源" },
                ) {
                    Text("预", style = BaimiaoType.labelMedium, color = colors.seal)
                }
            }
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BrandMark()
            if (AppInfo.isPreview) {
                Spacer(Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(3.dp))
                        .background(colors.seal)
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                ) {
                    Text("预览版", style = BaimiaoType.labelMedium, color = colors.onIndigo)
                }
            }
        }
    }
}

@Composable
private fun SidebarFooter(
    rail: Boolean,
    isFullscreen: Boolean,
    onToggleFullscreen: () -> Unit,
    onToggleSidebar: () -> Unit,
) {
    val colors = BaimiaoTheme.colors
    val fullscreenLabel = if (isFullscreen) "退出全屏" else "进入全屏"
    val sidebarLabel = if (rail) "展开侧栏" else "收起侧栏"
    Column(Modifier.fillMaxWidth()) {
        Hairline()
        Spacer(Modifier.height(8.dp))
        if (rail) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "v${AppInfo.version}",
                    style = BaimiaoType.labelMedium,
                    color = colors.inkFaint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(4.dp))
                SidebarFooterButton(
                    icon = if (isFullscreen) Icons.Outlined.FullscreenExit else Icons.Outlined.Fullscreen,
                    label = fullscreenLabel,
                    tooltip = "$fullscreenLabel（F11）",
                    testTag = "sidebar_fullscreen",
                    rail = true,
                    onClick = onToggleFullscreen,
                )
                Spacer(Modifier.height(2.dp))
                SidebarFooterButton(
                    icon = Icons.Outlined.Menu,
                    label = sidebarLabel,
                    tooltip = "$sidebarLabel（Ctrl+B）",
                    testTag = "sidebar_toggle",
                    rail = true,
                    onClick = onToggleSidebar,
                )
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth().height(24.dp).padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "v${AppInfo.version}",
                    style = BaimiaoType.labelMedium,
                    color = colors.inkFaint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(4.dp))
            SidebarFooterButton(
                icon = if (isFullscreen) Icons.Outlined.FullscreenExit else Icons.Outlined.Fullscreen,
                label = fullscreenLabel,
                tooltip = "$fullscreenLabel（F11）",
                testTag = "sidebar_fullscreen",
                rail = false,
                trailingText = "F11",
                onClick = onToggleFullscreen,
            )
            Spacer(Modifier.height(2.dp))
            SidebarFooterButton(
                icon = Icons.Outlined.MenuOpen,
                label = sidebarLabel,
                tooltip = "$sidebarLabel（Ctrl+B）",
                testTag = "sidebar_toggle",
                rail = false,
                trailingText = "Ctrl+B",
                onClick = onToggleSidebar,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SidebarFooterButton(
    icon: ImageVector,
    label: String,
    tooltip: String,
    testTag: String,
    rail: Boolean,
    onClick: () -> Unit,
    trailingText: String? = null,
) {
    val colors = BaimiaoTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(5.dp)
    val background = if (hovered) colors.ink.copy(alpha = 0.06f) else Color.Transparent
    val sizeModifier = if (rail) Modifier.size(44.dp) else Modifier.fillMaxWidth().height(40.dp)
    TooltipArea(
        tooltip = {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(colors.ink)
                    .padding(horizontal = 8.dp, vertical = 5.dp),
            ) {
                Text(tooltip, style = BaimiaoType.labelMedium, color = colors.paper, maxLines = 1)
            }
        },
        delayMillis = 450,
        content = {
            Row(
                modifier = sizeModifier
                    .testTag(testTag)
                    .clip(shape)
                    .background(background)
                    .border(
                        width = if (focused) 2.dp else 0.dp,
                        color = if (focused) colors.indigo else Color.Transparent,
                        shape = shape,
                    )
                    .hoverable(interaction)
                    .pointerHoverIcon(PointerIcon.Hand)
                    .clickable(
                        interactionSource = interaction,
                        indication = null,
                        role = Role.Button,
                        onClickLabel = label,
                        onClick = onClick,
                    )
                    .semantics { if (rail) contentDescription = label }
                    .then(if (rail) Modifier else Modifier.padding(horizontal = 8.dp)),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = if (rail) Arrangement.Center else Arrangement.Start,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (hovered) colors.ink else colors.inkMuted,
                    modifier = Modifier.size(if (rail) 20.dp else 18.dp),
                )
                if (!rail) {
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = label,
                        style = BaimiaoType.bodyMedium,
                        color = colors.ink,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                    )
                    if (trailingText != null) {
                        Text(
                            text = trailingText,
                            style = BaimiaoType.labelMedium,
                            color = colors.inkFaint,
                            maxLines = 1,
                        )
                    }
                }
            }
        },
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SidebarItem(
    tab: RootTab,
    selected: Boolean,
    rail: Boolean,
    shortcut: String,
    badge: Int?,
    onClick: () -> Unit,
) {
    val colors = BaimiaoTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(5.dp)
    val background = when {
        selected -> colors.indigoSoft
        hovered -> colors.ink.copy(alpha = 0.055f)
        else -> Color.Transparent
    }
    // The selectable modifier exposes Role.Tab + selected state to accessibility services;
    // keep only the visible label and shortcut hint in the description.
    val description = "${tab.label}，$shortcut"
    val rowModifier = Modifier
        .fillMaxWidth()
        .height(if (rail) 44.dp else 42.dp)
        .testTag("sidebar_tab_${tab.name}")
        .clip(shape)
        .background(background)
        .border(
            width = if (focused) 2.dp else 0.dp,
            color = if (focused) colors.indigo else Color.Transparent,
            shape = shape,
        )
        .hoverable(interaction)
        .pointerHoverIcon(PointerIcon.Hand)
        .selectable(
            selected = selected,
            interactionSource = interaction,
            indication = null,
            role = Role.Tab,
            onClick = onClick,
        )
        .semantics { contentDescription = description }

    val rowContent: @Composable () -> Unit = {
        if (rail) {
            Box(modifier = rowModifier, contentAlignment = Alignment.Center) {
                if (selected) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .width(3.dp)
                            .height(18.dp)
                            .background(colors.seal, RoundedCornerShape(1.5.dp)),
                    )
                }
                Icon(
                    imageVector = tab.icon,
                    contentDescription = null,
                    tint = if (selected) colors.indigo else colors.inkMuted,
                    modifier = Modifier.size(20.dp),
                )
                if (badge != null) {
                    RailBadge(
                        badge = badge,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 1.dp),
                    )
                }
            }
        } else {
            Row(modifier = rowModifier, verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .padding(start = 6.dp)
                        .width(3.dp)
                        .height(18.dp)
                        .background(
                            color = if (selected) colors.seal else Color.Transparent,
                            shape = RoundedCornerShape(1.5.dp),
                        ),
                )
                Spacer(Modifier.width(10.dp))
                Icon(
                    imageVector = tab.icon,
                    contentDescription = null,
                    tint = if (selected) colors.indigo else colors.inkMuted,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = tab.label,
                    style = BaimiaoType.bodyMedium.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal),
                    color = if (selected) colors.ink else colors.inkMuted,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                )
                if (badge != null) {
                    Box(
                        modifier = Modifier
                            .padding(end = 8.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(if (selected) colors.paperRaised else colors.indigoSoft)
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                    ) {
                        Text("$badge", style = BaimiaoType.labelMedium, color = colors.indigo, maxLines = 1)
                    }
                } else {
                    Spacer(Modifier.width(8.dp))
                }
            }
        }
    }

    if (rail) {
        TooltipArea(
            tooltip = {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(colors.ink)
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                ) {
                    Text("${tab.label}  $shortcut", style = BaimiaoType.labelMedium, color = colors.paper, maxLines = 1)
                }
            },
            delayMillis = 400,
            content = rowContent,
        )
    } else {
        rowContent()
    }
}

@Composable
private fun RailBadge(badge: Int, modifier: Modifier = Modifier) {
    val colors = BaimiaoTheme.colors
    val text = if (badge > 99) "99+" else "$badge"
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(colors.indigo)
            .padding(horizontal = 4.dp, vertical = 1.dp),
    ) {
        Text(text, style = BaimiaoType.labelMedium, color = colors.onIndigo, maxLines = 1)
    }
}
