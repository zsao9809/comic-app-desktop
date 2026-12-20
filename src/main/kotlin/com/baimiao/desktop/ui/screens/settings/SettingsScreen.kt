package com.baimiao.desktop.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.baimiao.desktop.AppContainer
import com.baimiao.desktop.core.Formatters
import com.baimiao.desktop.core.model.SourceErrorMessages
import com.baimiao.desktop.data.settings.AppSettings
import com.baimiao.desktop.data.settings.ThemeMode
import com.baimiao.desktop.ui.components.BaimiaoButton
import com.baimiao.desktop.ui.components.BaimiaoChoiceChip
import com.baimiao.desktop.ui.components.BaimiaoConfirmDialog
import com.baimiao.desktop.ui.components.Hairline
import com.baimiao.desktop.ui.theme.BaimiaoTheme
import com.baimiao.desktop.ui.theme.BaimiaoType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private object SettingsStrings {
    const val title = "设置"

    const val sectionAppearance = "外观"
    const val themeTitle = "主题"

    const val sectionSources = "内容源"
    const val currentSourceLabel = "当前默认内容源"
    const val previewSourceTag = "预览源"
    const val adultSourceTag = "成人内容"
    const val manageSourcesButton = "管理内容源与测速"
    const val sourceUnknown = "未知来源"

    const val sectionReader = "阅读"
    const val readerSettingsTitle = "阅读设置"
    const val readerSettingsDesc = "翻页方式、方向、字号与背景"

    const val sectionDownload = "下载"
    const val downloadConcurrencyTitle = "同时下载章节数"
    const val wifiOnlyTitle = "仅 Wi-Fi / 非计费网络下载"
    const val wifiOnlyDesc = "仅在 Wi-Fi 或有线网络下下载；计量网络下暂停领取新任务，进行中的任务不受影响。"

    const val sectionStorage = "存储与数据"
    const val imageCacheTitle = "图片缓存"
    const val clearImageCache = "清除图片缓存"
    const val searchHistoryTitle = "搜索记录"
    const val searchHistoryDesc = "最近 20 条，仅保存在本机。"
    const val clearSearchHistory = "清除搜索记录"
    const val readingDataTitle = "阅读记录与进度"
    const val readingDataDesc = "历史、章节页码与已读标记；不影响书架收藏与离线下载。"
    const val clearReadingData = "清除阅读记录与进度"
    const val cacheMeasuring = "正在计算…"
    const val cacheUnknown = "暂时无法读取"

    const val confirmClear = "清除"
    const val confirmClearImageTitle = "清除图片缓存？"
    const val confirmClearImageBody =
        "已缓存的在线封面与页面图片会被清空，下次打开时会重新加载；不会影响书架、阅读进度或离线下载。"
    const val confirmClearSearchTitle = "清除搜索记录？"
    const val confirmClearSearchBody = "将清空最近搜索历史，不影响书架和阅读进度。"
    const val confirmClearReadingTitle = "清除阅读记录与进度？"
    const val confirmClearReadingBody =
        "将删除所有阅读历史、章节进度与已读标记；书架收藏和已下载内容不会受影响，此操作无法撤销。"
    const val clearedImageCache = "已清除图片缓存"
    const val clearedSearchHistory = "已清除搜索记录"
    const val clearedReadingData = "已清除阅读记录与进度"

    const val sectionSync = "数据同步"
    const val syncTitle = "数据同步与备份"
    const val syncDesc = "WebDAV 同步、导出与导入备份"

    const val sectionAbout = "关于与更新"
    const val aboutOpenTitle = "关于白描"
    const val aboutOpenDesc = "版本、内容声明与开源致谢"
    const val privacyOpenTitle = "隐私与许可"
    const val privacyOpenDesc = "隐私说明、第三方声明与字体许可"

    val concurrencyOptions = listOf(1, 2, 3, 4)

    fun imageCacheDesc(size: String) = "当前占用 $size · 上限约 256 MB"
    fun clearImageCacheFailed(detail: String) = "清除图片缓存失败：$detail"
    fun clearSearchHistoryFailed(detail: String) = "清除搜索记录失败：$detail"
    fun clearReadingDataFailed(detail: String) = "清除阅读记录与进度失败：$detail"
    fun concurrencyLabel(count: Int) = "$count 章"
    fun readerSummary(mode: String, background: String) = "$mode · $background"
    fun saveSettingsFailed(detail: String) = "保存设置失败：$detail"
}

private enum class SettingsConfirm {
    CLEAR_IMAGE_CACHE,
    CLEAR_SEARCH_HISTORY,
    CLEAR_READING_PROGRESS,
}

@Composable
fun SettingsScreen(
    container: AppContainer,
    onMessage: (String) -> Unit,
    onOpenSync: () -> Unit,
    onOpenReaderSettings: () -> Unit,
    onOpenSourceInfo: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenPrivacy: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BaimiaoTheme.colors
    val scope = rememberCoroutineScope()
    val settings by container.settingsStore.state.collectAsState()
    val latestOnMessage = rememberUpdatedState(onMessage)

    var confirmAction by remember { mutableStateOf<SettingsConfirm?>(null) }
    var storageBusy by remember { mutableStateOf(false) }
    var cacheBytes by remember { mutableStateOf<Long?>(null) }
    var cacheLoading by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        cacheLoading = true
        try {
            cacheBytes = container.imageCacheSizeBytes()
        } catch (c: CancellationException) {
            throw c
        } catch (_: Throwable) {
        }
        cacheLoading = false
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        try {
            container.settingsStore.update(transform)
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            latestOnMessage.value(
                SettingsStrings.saveSettingsFailed(SourceErrorMessages.diskMessage(t)),
            )
        }
    }

    fun clearImageCacheNow() {
        if (storageBusy) return
        storageBusy = true
        scope.launch {
            var failure: Throwable? = null
            try {
                container.clearImageCache()
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                failure = t
            }
            try {
                cacheBytes = container.imageCacheSizeBytes()
            } catch (c: CancellationException) {
                throw c
            } catch (_: Throwable) {
            }
            cacheLoading = false
            storageBusy = false
            val error = failure
            if (error == null) {
                latestOnMessage.value(SettingsStrings.clearedImageCache)
            } else {
                latestOnMessage.value(
                    SettingsStrings.clearImageCacheFailed(SourceErrorMessages.diskMessage(error)),
                )
            }
        }
    }

    fun clearSearchHistoryNow() {
        if (storageBusy) return
        storageBusy = true
        scope.launch {
            try {
                container.library.clearSearchHistory()
                latestOnMessage.value(SettingsStrings.clearedSearchHistory)
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                latestOnMessage.value(
                    SettingsStrings.clearSearchHistoryFailed(SourceErrorMessages.diskMessage(t)),
                )
            } finally {
                storageBusy = false
            }
        }
    }

    fun clearReadingDataNow() {
        if (storageBusy) return
        storageBusy = true
        scope.launch {
            try {
                container.library.clearHistoryAndProgress()
                latestOnMessage.value(SettingsStrings.clearedReadingData)
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                latestOnMessage.value(
                    SettingsStrings.clearReadingDataFailed(SourceErrorMessages.diskMessage(t)),
                )
            } finally {
                storageBusy = false
            }
        }
    }

    val measuredCache = cacheBytes
    val cacheSummary = when {
        measuredCache != null -> Formatters.bytes(measuredCache)
        cacheLoading -> SettingsStrings.cacheMeasuring
        else -> SettingsStrings.cacheUnknown
    }
    val currentSource = container.sources.get(settings.defaultSource)
        ?: container.sources.official.firstOrNull()
    val currentSourceName = currentSource?.name ?: SettingsStrings.sourceUnknown
    val currentSourcePreview = currentSource?.isPreviewOnly == true
    val currentSourceAdult = currentSource?.isAdultContent == true

    Box(modifier.fillMaxSize().background(colors.paper).testTag("settings_screen")) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .widthIn(max = 1120.dp)
                        .fillMaxWidth()
                        .padding(horizontal = 32.dp, vertical = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = SettingsStrings.title,
                        style = BaimiaoType.displaySmall,
                        color = colors.ink,
                        modifier = Modifier.semantics { heading() },
                    )
                }
            }
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Hairline(Modifier.widthIn(max = 1120.dp).fillMaxWidth().padding(horizontal = 32.dp))
            }

            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
                val twoPane = maxWidth >= 900.dp
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                    Column(
                        modifier = Modifier
                            .widthIn(max = 1120.dp)
                            .fillMaxWidth()
                            .padding(start = 32.dp, end = 32.dp, top = 2.dp, bottom = 36.dp),
                    ) {
                        if (twoPane) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(28.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    AppearanceSection(
                                        theme = settings.theme,
                                        onThemeSelected = { mode -> updateSettings { it.copy(theme = mode) } },
                                    )
                                    DownloadSection(
                                        concurrency = settings.downloadConcurrency,
                                        wifiOnly = settings.wifiOnlyDownloads,
                                        onConcurrencySelected = { count ->
                                            updateSettings { it.copy(downloadConcurrency = count) }
                                        },
                                        onWifiOnlyChange = { value ->
                                            updateSettings { it.copy(wifiOnlyDownloads = value) }
                                        },
                                    )
                                    StorageSection(
                                        cacheSummary = cacheSummary,
                                        storageBusy = storageBusy,
                                        onRequestClear = { action ->
                                            if (!storageBusy) confirmAction = action
                                        },
                                    )
                                }
                                Column(Modifier.weight(1f)) {
                                    SourcesSection(
                                        sourceName = currentSourceName,
                                        isPreviewOnly = currentSourcePreview,
                                        isAdultContent = currentSourceAdult,
                                        onOpenSourceInfo = onOpenSourceInfo,
                                    )
                                    ReaderSection(
                                        modeLabel = settings.reader.mode.label,
                                        backgroundLabel = settings.reader.background.label,
                                        onOpenReaderSettings = onOpenReaderSettings,
                                    )
                                    SyncSection(onOpenSync = onOpenSync)
                                    AboutSection(
                                        container = container,
                                        lastUpdateCheck = settings.lastUpdateCheck,
                                        onMessage = onMessage,
                                        onOpenAbout = onOpenAbout,
                                        onOpenPrivacy = onOpenPrivacy,
                                    )
                                }
                            }
                        } else {
                            Column(Modifier.fillMaxWidth()) {
                                AppearanceSection(
                                    theme = settings.theme,
                                    onThemeSelected = { mode -> updateSettings { it.copy(theme = mode) } },
                                )
                                SourcesSection(
                                    sourceName = currentSourceName,
                                    isPreviewOnly = currentSourcePreview,
                                    isAdultContent = currentSourceAdult,
                                    onOpenSourceInfo = onOpenSourceInfo,
                                )
                                ReaderSection(
                                    modeLabel = settings.reader.mode.label,
                                    backgroundLabel = settings.reader.background.label,
                                    onOpenReaderSettings = onOpenReaderSettings,
                                )
                                DownloadSection(
                                    concurrency = settings.downloadConcurrency,
                                    wifiOnly = settings.wifiOnlyDownloads,
                                    onConcurrencySelected = { count ->
                                        updateSettings { it.copy(downloadConcurrency = count) }
                                    },
                                    onWifiOnlyChange = { value ->
                                        updateSettings { it.copy(wifiOnlyDownloads = value) }
                                    },
                                )
                                StorageSection(
                                    cacheSummary = cacheSummary,
                                    storageBusy = storageBusy,
                                    onRequestClear = { action ->
                                        if (!storageBusy) confirmAction = action
                                    },
                                )
                                SyncSection(onOpenSync = onOpenSync)
                                AboutSection(
                                    container = container,
                                    lastUpdateCheck = settings.lastUpdateCheck,
                                    onMessage = onMessage,
                                    onOpenAbout = onOpenAbout,
                                    onOpenPrivacy = onOpenPrivacy,
                                )
                            }
                        }
                    }
                }
            }
        }

        val pendingConfirm = confirmAction
        when (pendingConfirm) {
            SettingsConfirm.CLEAR_IMAGE_CACHE -> BaimiaoConfirmDialog(
                title = SettingsStrings.confirmClearImageTitle,
                message = SettingsStrings.confirmClearImageBody,
                confirmText = SettingsStrings.confirmClear,
                dangerous = false,
                onDismissRequest = { if (!storageBusy) confirmAction = null },
                onConfirm = {
                    if (!storageBusy) {
                        confirmAction = null
                        clearImageCacheNow()
                    }
                },
            )
            SettingsConfirm.CLEAR_SEARCH_HISTORY -> BaimiaoConfirmDialog(
                title = SettingsStrings.confirmClearSearchTitle,
                message = SettingsStrings.confirmClearSearchBody,
                confirmText = SettingsStrings.confirmClear,
                dangerous = true,
                onDismissRequest = { if (!storageBusy) confirmAction = null },
                onConfirm = {
                    if (!storageBusy) {
                        confirmAction = null
                        clearSearchHistoryNow()
                    }
                },
            )
            SettingsConfirm.CLEAR_READING_PROGRESS -> BaimiaoConfirmDialog(
                title = SettingsStrings.confirmClearReadingTitle,
                message = SettingsStrings.confirmClearReadingBody,
                confirmText = SettingsStrings.confirmClear,
                dangerous = true,
                onDismissRequest = { if (!storageBusy) confirmAction = null },
                onConfirm = {
                    if (!storageBusy) {
                        confirmAction = null
                        clearReadingDataNow()
                    }
                },
            )
            null -> Unit
        }
    }
}

@Composable
private fun SettingsGroup(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = BaimiaoTheme.colors
    val shape = RoundedCornerShape(6.dp)
    Column(modifier.fillMaxWidth().padding(top = 20.dp)) {
        Text(
            text = title,
            style = BaimiaoType.titleMedium,
            color = colors.ink,
            modifier = Modifier.padding(start = 2.dp, bottom = 8.dp).semantics { heading() },
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(colors.paperRaised)
                .border(0.6.dp, colors.rule, shape),
            content = content,
        )
    }
}

@Composable
private fun AppearanceSection(theme: ThemeMode, onThemeSelected: (ThemeMode) -> Unit) {
    val colors = BaimiaoTheme.colors
    SettingsGroup(title = SettingsStrings.sectionAppearance) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
            Text(
                text = SettingsStrings.themeTitle,
                style = BaimiaoType.bodyLarge,
                color = colors.ink,
            )
            Spacer(Modifier.height(10.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ThemeMode.entries.forEach { mode ->
                    BaimiaoChoiceChip(
                        text = mode.label,
                        selected = theme == mode,
                        onClick = { onThemeSelected(mode) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SourcesSection(
    sourceName: String,
    isPreviewOnly: Boolean,
    isAdultContent: Boolean,
    onOpenSourceInfo: () -> Unit,
) {
    val colors = BaimiaoTheme.colors
    SettingsGroup(title = SettingsStrings.sectionSources) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = SettingsStrings.currentSourceLabel,
                    style = BaimiaoType.labelMedium,
                    color = colors.inkMuted,
                )
                Spacer(Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = sourceName,
                        style = BaimiaoType.titleLarge,
                        color = colors.ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (isPreviewOnly) {
                        Spacer(Modifier.width(8.dp))
                        SettingsTag(
                            text = SettingsStrings.previewSourceTag,
                            highlighted = true,
                        )
                    }
                    if (isAdultContent) {
                        Spacer(Modifier.width(6.dp))
                        SettingsTag(
                            text = SettingsStrings.adultSourceTag,
                            danger = true,
                        )
                    }
                }
            }
            Spacer(Modifier.width(12.dp))
            BaimiaoButton(
                text = SettingsStrings.manageSourcesButton,
                onClick = onOpenSourceInfo,
                primary = false,
                minHeight = 38.dp,
            )
        }
    }
}

@Composable
private fun ReaderSection(
    modeLabel: String,
    backgroundLabel: String,
    onOpenReaderSettings: () -> Unit,
) {
    SettingsGroup(title = SettingsStrings.sectionReader) {
        SettingsLinkRow(
            title = SettingsStrings.readerSettingsTitle,
            description = SettingsStrings.readerSettingsDesc,
            trailingText = SettingsStrings.readerSummary(modeLabel, backgroundLabel),
            onClick = onOpenReaderSettings,
        )
    }
}

@Composable
private fun DownloadSection(
    concurrency: Int,
    wifiOnly: Boolean,
    onConcurrencySelected: (Int) -> Unit,
    onWifiOnlyChange: (Boolean) -> Unit,
) {
    val colors = BaimiaoTheme.colors
    SettingsGroup(title = SettingsStrings.sectionDownload) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
            Text(
                text = SettingsStrings.downloadConcurrencyTitle,
                style = BaimiaoType.bodyLarge,
                color = colors.ink,
            )
            Spacer(Modifier.height(10.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SettingsStrings.concurrencyOptions.forEach { count ->
                    BaimiaoChoiceChip(
                        text = SettingsStrings.concurrencyLabel(count),
                        selected = concurrency == count,
                        onClick = { onConcurrencySelected(count) },
                    )
                }
            }
        }
        Hairline()
        SettingsToggleRow(
            title = SettingsStrings.wifiOnlyTitle,
            description = SettingsStrings.wifiOnlyDesc,
            checked = wifiOnly,
            onCheckedChange = onWifiOnlyChange,
        )
    }
}

@Composable
private fun StorageSection(
    cacheSummary: String,
    storageBusy: Boolean,
    onRequestClear: (SettingsConfirm) -> Unit,
) {
    SettingsGroup(title = SettingsStrings.sectionStorage) {
        SettingsActionRow(
            title = SettingsStrings.imageCacheTitle,
            description = SettingsStrings.imageCacheDesc(cacheSummary),
        ) {
            BaimiaoButton(
                text = SettingsStrings.clearImageCache,
                onClick = { onRequestClear(SettingsConfirm.CLEAR_IMAGE_CACHE) },
                enabled = !storageBusy,
                primary = false,
                minHeight = 36.dp,
            )
        }
        Hairline()
        SettingsActionRow(
            title = SettingsStrings.searchHistoryTitle,
            description = SettingsStrings.searchHistoryDesc,
        ) {
            BaimiaoButton(
                text = SettingsStrings.clearSearchHistory,
                onClick = { onRequestClear(SettingsConfirm.CLEAR_SEARCH_HISTORY) },
                enabled = !storageBusy,
                primary = false,
                minHeight = 36.dp,
            )
        }
        Hairline()
        SettingsActionRow(
            title = SettingsStrings.readingDataTitle,
            description = SettingsStrings.readingDataDesc,
        ) {
            BaimiaoButton(
                text = SettingsStrings.clearReadingData,
                onClick = { onRequestClear(SettingsConfirm.CLEAR_READING_PROGRESS) },
                enabled = !storageBusy,
                primary = false,
                danger = true,
                leadingIcon = Icons.Outlined.Delete,
                minHeight = 36.dp,
            )
        }
    }
}

@Composable
private fun SyncSection(onOpenSync: () -> Unit) {
    SettingsGroup(title = SettingsStrings.sectionSync) {
        SettingsLinkRow(
            title = SettingsStrings.syncTitle,
            description = SettingsStrings.syncDesc,
            onClick = onOpenSync,
            modifier = Modifier.testTag("settings_open_sync"),
        )
    }
}

@Composable
private fun AboutSection(
    container: AppContainer,
    lastUpdateCheck: Long,
    onMessage: (String) -> Unit,
    onOpenAbout: () -> Unit,
    onOpenPrivacy: () -> Unit,
) {
    SettingsGroup(title = SettingsStrings.sectionAbout) {
        SettingsLinkRow(
            title = SettingsStrings.aboutOpenTitle,
            description = SettingsStrings.aboutOpenDesc,
            onClick = onOpenAbout,
        )
        Hairline()
        SettingsLinkRow(
            title = SettingsStrings.privacyOpenTitle,
            description = SettingsStrings.privacyOpenDesc,
            onClick = onOpenPrivacy,
        )
        Hairline()
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
            UpdateCheckSection(
                container = container,
                lastUpdateCheck = lastUpdateCheck,
                onMessage = onMessage,
            )
        }
    }
}

@Composable
private fun SettingsLinkRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    description: String? = null,
    trailingText: String? = null,
) {
    val colors = BaimiaoTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(4.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 58.dp)
            .padding(horizontal = 4.dp, vertical = 2.dp)
            .clip(shape)
            .background(if (hovered) colors.paper else Color.Transparent)
            .border(
                width = if (focused) 2.dp else 0.dp,
                color = if (focused) colors.indigo else Color.Transparent,
                shape = shape,
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClickLabel = title,
                onClick = onClick,
            )
            .pointerHoverIcon(PointerIcon.Hand)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = BaimiaoType.bodyLarge,
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!description.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = description,
                    style = BaimiaoType.bodySmall,
                    color = colors.inkMuted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (!trailingText.isNullOrBlank()) {
            Spacer(Modifier.width(10.dp))
            Text(
                text = trailingText,
                style = BaimiaoType.labelMedium,
                color = colors.inkMuted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(6.dp))
        Icon(
            imageVector = Icons.Outlined.ChevronRight,
            contentDescription = null,
            tint = colors.inkFaint,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun SettingsToggleRow(
    title: String,
    description: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    val colors = BaimiaoTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(4.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(horizontal = 4.dp, vertical = 2.dp)
            .clip(shape)
            .background(if (hovered) colors.paper else Color.Transparent)
            .border(
                width = if (focused) 2.dp else 0.dp,
                color = if (focused) colors.indigo else Color.Transparent,
                shape = shape,
            )
            .toggleable(
                value = checked,
                interactionSource = interaction,
                indication = null,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .pointerHoverIcon(PointerIcon.Hand)
            .semantics { contentDescription = "$title，${if (checked) "已开启" else "已关闭"}" }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = BaimiaoType.bodyLarge,
                color = colors.ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!description.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = description,
                    style = BaimiaoType.bodySmall,
                    color = colors.inkMuted,
                )
            }
        }
        Spacer(Modifier.width(16.dp))
        val trackShape = RoundedCornerShape(3.dp)
        val thumbShape = RoundedCornerShape(2.dp)
        Box(
            modifier = Modifier
                .width(36.dp)
                .height(20.dp)
                .clip(trackShape)
                .background(if (checked) colors.indigo else colors.rule)
                .border(
                    width = 0.8.dp,
                    color = if (checked) colors.indigo else colors.inkFaint.copy(alpha = 0.55f),
                    shape = trackShape,
                )
                .padding(horizontal = 3.dp),
            contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart,
        ) {
            Box(
                Modifier
                    .size(14.dp)
                    .clip(thumbShape)
                    .background(if (checked) colors.onIndigo else colors.paperRaised)
                    .border(
                        width = if (checked) 0.dp else 0.8.dp,
                        color = if (checked) Color.Transparent else colors.inkFaint.copy(alpha = 0.7f),
                        shape = thumbShape,
                    ),
            )
        }
    }
}

@Composable
private fun SettingsActionRow(
    title: String,
    description: String,
    action: @Composable () -> Unit,
) {
    val colors = BaimiaoTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = BaimiaoType.bodyLarge,
                color = colors.ink,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = description,
                style = BaimiaoType.bodySmall,
                color = colors.inkMuted,
            )
        }
        Spacer(Modifier.width(12.dp))
        action()
    }
}
