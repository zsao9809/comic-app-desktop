package com.baimiao.desktop.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Save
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.baimiao.desktop.AppContainer
import com.baimiao.desktop.core.AppInfo
import com.baimiao.desktop.core.Formatters
import com.baimiao.desktop.core.model.ComicSource
import com.baimiao.desktop.core.model.SourceCapabilities
import com.baimiao.desktop.core.model.SourceErrorMessages
import com.baimiao.desktop.data.settings.ImageFit
import com.baimiao.desktop.data.settings.ReaderBackground
import com.baimiao.desktop.data.settings.ReaderMode
import com.baimiao.desktop.data.settings.ReaderSettings
import com.baimiao.desktop.data.settings.ReadingDirection
import com.baimiao.desktop.data.settings.ThemeMode
import com.baimiao.desktop.ui.components.BaimiaoButton
import com.baimiao.desktop.ui.components.BaimiaoChoiceChip
import com.baimiao.desktop.ui.components.BaimiaoConfirmDialog
import com.baimiao.desktop.ui.components.Hairline
import com.baimiao.desktop.ui.theme.BaimiaoTheme
import com.baimiao.desktop.ui.theme.BaimiaoType
import com.baimiao.desktop.ui.theme.ReaderPalette
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

private object SettingsStrings {
    const val title = "设置"
    const val subtitle = "外观、阅读、下载与本地数据"
    const val confirmClear = "清除"
    const val cancel = "取消"

    const val sectionAppearance = "外观"
    const val themeTitle = "主题"
    const val themeDesc = "选择界面的明暗风格；跟随系统会随系统外观切换，并立即生效。"

    const val sectionSources = "内容源"
    const val defaultSourceTitle = "默认内容源"
    const val defaultSourceDesc = "打开发现页时优先展示的内容源；书架与阅读记录不受影响。"
    const val defaultSourceTag = "默认来源"
    const val sourcesNote = "正式版仅包含这两个官方来源；不包含任何实验来源、调试密钥或自定义源。"
    const val capLatest = "热门/最新"
    const val capPopular = "热门"
    const val capSearch = "搜索"
    const val capSort = "排序"
    const val capStatus = "状态筛选"
    const val capTag = "标签筛选"
    const val capMultiTag = "多标签"
    const val capDataSaver = "省流图片"
    const val capDownload = "离线下载"

    const val sectionReader = "阅读"
    const val readerModeTitle = "阅读方式"
    const val readerModeDesc = "纵向连续适合条漫与长页；左右翻页适合传统页漫。"
    const val directionTitle = "翻页方向"
    const val directionDesc = "仅左右翻页模式生效；纵向连续始终向下滚动。"
    const val backgroundTitle = "阅读背景"
    const val backgroundDesc = "仅影响阅读器画布；纸色适合白天，夜色与纯黑适合夜间。"
    const val imageFitTitle = "图片适配"
    const val imageFitDesc = "适配宽度适合条漫，适配高度适合整页阅读；原始尺寸保持图片原样。"
    const val pageGapTitle = "页面间距"
    const val preloadTitle = "预加载页数"
    const val preloadDesc = "纵向模式预取下一话前 2 张；左右模式按此处页数预加载下一话图片。"
    const val keepAwakeTitle = "保持屏幕常亮"
    const val keepAwakeDesc = "阅读时阻止屏幕休眠；Windows 使用防休眠 API，失败会静默降级。"
    const val dataSaverTitle = "省流图片"
    const val dataSaverDesc = "在支持的来源上优先加载较小尺寸的图片；仅 MangaDex 生效。"
    const val showPageNumberTitle = "显示页码"
    const val showPageNumberDesc = "在阅读器底部显示当前页码与所在章节。"

    const val sectionDownload = "下载"
    const val downloadConcurrencyTitle = "同时下载章节数"
    const val downloadConcurrencyDesc = "对正在下载和排队中的任务立即生效，可在 1–4 之间调整。"

    const val sectionStorage = "存储与数据"
    const val imageCacheTitle = "图片缓存"
    const val imageCacheDescPrefix = "在线阅读时缓存的封面与页面图片（磁盘上限约 256 MB）。当前占用："
    const val clearImageCache = "清除图片缓存"
    const val searchHistoryTitle = "搜索记录"
    const val searchHistoryDesc = "最近 20 条搜索关键词只保存在本机；清除后不影响书架和阅读进度。"
    const val clearSearchHistory = "清除搜索记录"
    const val readingDataTitle = "阅读记录与进度"
    const val readingDataDesc = "包含全部历史、章节页码与已读标记；书架收藏和已下载内容不会受影响。"
    const val clearReadingData = "清除阅读记录与进度"
    const val cacheMeasuring = "正在计算…"
    const val cacheUnknown = "暂时无法读取"

    const val confirmClearImageTitle = "清除图片缓存？"
    const val confirmClearImageBody = "已缓存的在线封面与页面图片会被清空，下次打开时会重新联网加载。不会影响书架、阅读进度或离线下载。"
    const val confirmClearSearchTitle = "清除搜索记录？"
    const val confirmClearSearchBody = "将清空最近搜索历史，不影响书架和阅读进度。"
    const val confirmClearReadingTitle = "清除阅读记录与进度？"
    const val confirmClearReadingBody = "将删除所有阅读历史、章节进度与已读标记；书架收藏和已下载内容不会受影响，此操作无法撤销。"
    const val clearedImageCache = "已清除图片缓存"
    const val clearedSearchHistory = "已清除搜索记录"
    const val clearedReadingData = "已清除阅读记录与进度"

    const val sectionBackup = "备份与恢复"
    const val backupDesc = "导出的 JSON 备份包含书架、历史、进度、搜索记录与设置，不包含离线图片文件。"
    const val exportBackup = "导出本地备份"
    const val exporting = "正在导出…"
    const val importBackup = "导入本地备份"
    const val importHint = "导入前会先请你确认；导入会整体替换现有书架、历史、进度、搜索记录与设置，不会删除已下载的离线图片。"
    const val exportDialogTitle = "导出白描备份"
    const val unknownError = "未知错误"
    const val exportFailed = "导出备份失败"

    const val sectionAbout = "关于与隐私"
    const val aboutTagline = "仅存本机 · 无账号 · 无广告 · 无遥测"
    const val aboutVersionTitle = "版本"
    const val aboutDataTitle = "数据位置"
    const val aboutLicenseTitle = "开源与字体许可"
    const val aboutLicenseBody = "界面使用 Baimiao Serif 品牌字体（基于 Noto Serif SC 子集，SIL OFL 1.1）。Kotlin、Compose、Coil、OkHttp、Jsoup、sqlite-jdbc、JNA 等第三方组件许可见 THIRD_PARTY_NOTICES.md。"

    val pageGapOptions = listOf(0 to "无缝", 6 to "窄", 12 to "适中", 20 to "宽")
    val preloadOptions = listOf(0, 1, 2, 3, 4)
    val concurrencyOptions = listOf(1, 2, 3, 4)

    fun readerGapDesc(current: Int) = "各页之间的空隙（单位 dp）；当前为 $current dp。"
    fun imageCacheDesc(size: String) = "$imageCacheDescPrefix$size。"
    fun backupDefaultDir(path: String) = "默认目录：$path"
    fun backupExported(name: String) = "备份已导出：$name"
    fun exportDialogFailed(reason: String) = "无法打开保存对话框：$reason"
    fun clearImageCacheFailed(detail: String) = "清除图片缓存失败：$detail"
    fun clearSearchHistoryFailed(detail: String) = "清除搜索记录失败：$detail"
    fun clearReadingDataFailed(detail: String) = "清除阅读记录与进度失败：$detail"
    fun preloadLabel(pages: Int) = if (pages <= 0) "不预加载" else "$pages 页"
    fun concurrencyLabel(count: Int) = "$count 章"
    fun aboutVersionLine(version: String) = "白描桌面版 · 版本 $version"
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
    onRequestImport: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BaimiaoTheme.colors
    val scope = rememberCoroutineScope()
    val settings by container.settingsStore.state.collectAsState()
    val latestOnMessage = rememberUpdatedState(onMessage)
    val reader = settings.reader

    var confirmAction by remember { mutableStateOf<SettingsConfirm?>(null) }
    var storageBusy by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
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

    fun updateReader(transform: (ReaderSettings) -> ReaderSettings) {
        container.settingsStore.update { current ->
            current.copy(reader = transform(current.reader))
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

    fun exportBackup() {
        if (exporting) return
        val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmm"))
        val defaultName = "Baimiao-backup-$stamp.json"
        val chosen: File? = try {
            val dialog = FileDialog(null as Frame?, SettingsStrings.exportDialogTitle, FileDialog.SAVE)
            try {
                dialog.directory = container.paths.backupsDir.toString()
                dialog.file = defaultName
                dialog.isVisible = true
                val directory = dialog.directory?.takeIf { it.isNotBlank() }
                    ?: container.paths.backupsDir.toString()
                val name = dialog.file?.trim()?.takeIf { it.isNotEmpty() }
                if (name == null) {
                    null
                } else {
                    val raw = File(directory, name)
                    if (raw.name.endsWith(".json", ignoreCase = true)) {
                        raw
                    } else {
                        File(raw.parentFile ?: File(directory), raw.name + ".json")
                    }
                }
            } finally {
                runCatching { dialog.dispose() }
            }
        } catch (t: Exception) {
            latestOnMessage.value(
                SettingsStrings.exportDialogFailed(
                    t.message?.takeIf { it.isNotBlank() } ?: SettingsStrings.unknownError,
                ),
            )
            null
        }
        if (chosen == null) return
        exporting = true
        scope.launch {
            try {
                container.backupService.exportToFile(chosen.toPath())
                latestOnMessage.value(SettingsStrings.backupExported(chosen.name))
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                latestOnMessage.value(t.message?.takeIf { it.isNotBlank() } ?: SettingsStrings.exportFailed)
            } finally {
                exporting = false
            }
        }
    }

    val measuredCache = cacheBytes
    val cacheSummary = when {
        measuredCache != null -> Formatters.bytes(measuredCache)
        cacheLoading -> SettingsStrings.cacheMeasuring
        else -> SettingsStrings.cacheUnknown
    }

    Box(modifier.fillMaxSize().background(colors.paper)) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .widthIn(max = 860.dp)
                        .fillMaxWidth()
                        .padding(horizontal = 28.dp, vertical = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = SettingsStrings.title,
                            style = BaimiaoType.displaySmall,
                            color = colors.ink,
                            modifier = Modifier.semantics { heading() },
                        )
                        Text(
                            text = SettingsStrings.subtitle,
                            style = BaimiaoType.bodySmall,
                            color = colors.inkMuted,
                        )
                    }
                    Text(
                        text = "版本 ${AppInfo.version}",
                        style = BaimiaoType.labelMedium,
                        color = colors.inkFaint,
                    )
                }
            }
            Hairline()
            Column(
                modifier = Modifier
                    .weight(1f)
                    .align(Alignment.CenterHorizontally)
                    .widthIn(max = 860.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 28.dp, end = 28.dp, top = 2.dp, bottom = 36.dp),
            ) {
                SettingsSection(title = SettingsStrings.sectionAppearance) {
                    SettingChoiceBlock(
                        title = SettingsStrings.themeTitle,
                        description = SettingsStrings.themeDesc,
                    ) {
                        ThemeMode.entries.forEach { mode ->
                            BaimiaoChoiceChip(
                                text = mode.label,
                                selected = settings.theme == mode,
                                onClick = {
                                    container.settingsStore.update { it.copy(theme = mode) }
                                },
                            )
                        }
                    }
                }

                SettingsSection(title = SettingsStrings.sectionSources) {
                    SettingChoiceBlock(
                        title = SettingsStrings.defaultSourceTitle,
                        description = SettingsStrings.defaultSourceDesc,
                    ) {
                        container.sources.official.forEach { source ->
                            BaimiaoChoiceChip(
                                text = source.name,
                                selected = settings.defaultSource == source.id,
                                onClick = {
                                    container.settingsStore.update { it.copy(defaultSource = source.id) }
                                },
                            )
                        }
                    }
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        container.sources.official.forEach { source ->
                            SourceCard(source = source, isDefault = settings.defaultSource == source.id)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = SettingsStrings.sourcesNote,
                        style = BaimiaoType.bodySmall,
                        color = colors.inkMuted,
                    )
                }

                SettingsSection(title = SettingsStrings.sectionReader) {
                    SettingChoiceBlock(
                        title = SettingsStrings.readerModeTitle,
                        description = SettingsStrings.readerModeDesc,
                    ) {
                        ReaderMode.entries.forEach { mode ->
                            BaimiaoChoiceChip(
                                text = mode.label,
                                selected = reader.mode == mode,
                                onClick = { updateReader { it.copy(mode = mode) } },
                            )
                        }
                    }
                    SettingChoiceBlock(
                        title = SettingsStrings.directionTitle,
                        description = SettingsStrings.directionDesc,
                    ) {
                        ReadingDirection.entries.forEach { direction ->
                            BaimiaoChoiceChip(
                                text = direction.label,
                                selected = reader.direction == direction,
                                onClick = { updateReader { it.copy(direction = direction) } },
                            )
                        }
                    }
                    SettingChoiceBlock(
                        title = SettingsStrings.backgroundTitle,
                        description = SettingsStrings.backgroundDesc,
                    ) {
                        ReaderBackground.entries.forEach { background ->
                            BackgroundChoiceChip(
                                label = background.label,
                                swatch = ReaderPalette.of(background).canvas,
                                selected = reader.background == background,
                                onClick = { updateReader { it.copy(background = background) } },
                            )
                        }
                    }
                    SettingChoiceBlock(
                        title = SettingsStrings.imageFitTitle,
                        description = SettingsStrings.imageFitDesc,
                    ) {
                        ImageFit.entries.forEach { fit ->
                            BaimiaoChoiceChip(
                                text = fit.label,
                                selected = reader.imageFit == fit,
                                onClick = { updateReader { it.copy(imageFit = fit) } },
                            )
                        }
                    }
                    SettingChoiceBlock(
                        title = SettingsStrings.pageGapTitle,
                        description = SettingsStrings.readerGapDesc(reader.pageGapDp),
                    ) {
                        SettingsStrings.pageGapOptions.forEach { (value, label) ->
                            BaimiaoChoiceChip(
                                text = "$label $value",
                                selected = reader.pageGapDp == value,
                                onClick = { updateReader { it.copy(pageGapDp = value) } },
                            )
                        }
                    }
                    SettingChoiceBlock(
                        title = SettingsStrings.preloadTitle,
                        description = SettingsStrings.preloadDesc,
                    ) {
                        SettingsStrings.preloadOptions.forEach { count ->
                            BaimiaoChoiceChip(
                                text = SettingsStrings.preloadLabel(count),
                                selected = reader.preloadPages == count,
                                onClick = { updateReader { it.copy(preloadPages = count) } },
                            )
                        }
                    }
                    SettingSwitchRow(
                        title = SettingsStrings.keepAwakeTitle,
                        description = SettingsStrings.keepAwakeDesc,
                        checked = reader.keepAwake,
                        onCheckedChange = { value -> updateReader { it.copy(keepAwake = value) } },
                    )
                    SettingSwitchRow(
                        title = SettingsStrings.dataSaverTitle,
                        description = SettingsStrings.dataSaverDesc,
                        checked = reader.dataSaver,
                        onCheckedChange = { value -> updateReader { it.copy(dataSaver = value) } },
                    )
                    SettingSwitchRow(
                        title = SettingsStrings.showPageNumberTitle,
                        description = SettingsStrings.showPageNumberDesc,
                        checked = reader.showPageNumber,
                        onCheckedChange = { value -> updateReader { it.copy(showPageNumber = value) } },
                    )
                }

                SettingsSection(title = SettingsStrings.sectionDownload) {
                    SettingChoiceBlock(
                        title = SettingsStrings.downloadConcurrencyTitle,
                        description = SettingsStrings.downloadConcurrencyDesc,
                    ) {
                        SettingsStrings.concurrencyOptions.forEach { count ->
                            BaimiaoChoiceChip(
                                text = SettingsStrings.concurrencyLabel(count),
                                selected = settings.downloadConcurrency == count,
                                onClick = {
                                    container.settingsStore.update { it.copy(downloadConcurrency = count) }
                                },
                            )
                        }
                    }
                }

                SettingsSection(title = SettingsStrings.sectionStorage) {
                    SettingActionBlock(
                        title = SettingsStrings.imageCacheTitle,
                        description = SettingsStrings.imageCacheDesc(cacheSummary),
                    ) {
                        BaimiaoButton(
                            text = SettingsStrings.clearImageCache,
                            onClick = {
                                if (!storageBusy) confirmAction = SettingsConfirm.CLEAR_IMAGE_CACHE
                            },
                            enabled = !storageBusy,
                            primary = false,
                            minHeight = 40.dp,
                        )
                    }
                    SettingActionBlock(
                        title = SettingsStrings.searchHistoryTitle,
                        description = SettingsStrings.searchHistoryDesc,
                    ) {
                        BaimiaoButton(
                            text = SettingsStrings.clearSearchHistory,
                            onClick = {
                                if (!storageBusy) confirmAction = SettingsConfirm.CLEAR_SEARCH_HISTORY
                            },
                            enabled = !storageBusy,
                            primary = false,
                            minHeight = 40.dp,
                        )
                    }
                    SettingActionBlock(
                        title = SettingsStrings.readingDataTitle,
                        description = SettingsStrings.readingDataDesc,
                    ) {
                        BaimiaoButton(
                            text = SettingsStrings.clearReadingData,
                            onClick = {
                                if (!storageBusy) confirmAction = SettingsConfirm.CLEAR_READING_PROGRESS
                            },
                            enabled = !storageBusy,
                            primary = false,
                            danger = true,
                            leadingIcon = Icons.Outlined.Delete,
                            minHeight = 40.dp,
                        )
                    }
                }

                SettingsSection(title = SettingsStrings.sectionBackup) {
                    Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                        Text(
                            text = SettingsStrings.backupDesc,
                            style = BaimiaoType.bodySmall,
                            color = colors.inkMuted,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = SettingsStrings.backupDefaultDir(container.paths.backupsDir.toString()),
                            style = BaimiaoType.labelSmall,
                            color = colors.inkFaint,
                        )
                        Spacer(Modifier.height(12.dp))
                        WrapRow(spacing = 10.dp) {
                            BaimiaoButton(
                                text = if (exporting) SettingsStrings.exporting else SettingsStrings.exportBackup,
                                onClick = { exportBackup() },
                                enabled = !exporting,
                                primary = true,
                                leadingIcon = Icons.Outlined.Save,
                                minHeight = 40.dp,
                            )
                            BaimiaoButton(
                                text = SettingsStrings.importBackup,
                                onClick = onRequestImport,
                                enabled = !exporting && !storageBusy,
                                primary = false,
                                leadingIcon = Icons.Outlined.FolderOpen,
                                minHeight = 40.dp,
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = SettingsStrings.importHint,
                            style = BaimiaoType.bodySmall,
                            color = colors.inkFaint,
                        )
                    }
                }

                SettingsSection(title = SettingsStrings.sectionAbout) {
                    val shape = RoundedCornerShape(4.dp)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp)
                            .clip(shape)
                            .background(colors.paperRaised)
                            .border(0.6.dp, colors.rule, shape)
                            .padding(16.dp),
                    ) {
                        Text(
                            text = SettingsStrings.aboutTagline,
                            style = BaimiaoType.titleSmall,
                            color = colors.ink,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = AppInfo.privacySummary,
                            style = BaimiaoType.bodySmall,
                            color = colors.inkMuted,
                        )
                        Spacer(Modifier.height(14.dp))
                        Hairline()
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = SettingsStrings.aboutVersionTitle,
                            style = BaimiaoType.labelMedium,
                            color = colors.inkMuted,
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = SettingsStrings.aboutVersionLine(container.currentVersion),
                            style = BaimiaoType.bodySmall,
                            color = colors.ink,
                        )
                        Spacer(Modifier.height(12.dp))
                        Hairline()
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = SettingsStrings.aboutDataTitle,
                            style = BaimiaoType.labelMedium,
                            color = colors.inkMuted,
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = container.paths.root.toString(),
                            style = BaimiaoType.bodySmall,
                            color = colors.ink,
                        )
                        Spacer(Modifier.height(12.dp))
                        Hairline()
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = SettingsStrings.aboutLicenseTitle,
                            style = BaimiaoType.labelMedium,
                            color = colors.inkMuted,
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = SettingsStrings.aboutLicenseBody,
                            style = BaimiaoType.bodySmall,
                            color = colors.inkMuted,
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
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
private fun SettingsSection(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = BaimiaoTheme.colors
    Column(modifier.fillMaxWidth().padding(top = 22.dp)) {
        Text(
            text = title,
            style = BaimiaoType.labelMedium,
            color = colors.inkMuted,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(6.dp))
        Hairline()
        Spacer(Modifier.height(8.dp))
        content()
    }
}

@Composable
private fun SettingChoiceBlock(
    title: String,
    description: String? = null,
    options: @Composable () -> Unit,
) {
    val colors = BaimiaoTheme.colors
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Text(text = title, style = BaimiaoType.bodyLarge, color = colors.ink)
        if (!description.isNullOrBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(text = description, style = BaimiaoType.bodySmall, color = colors.inkMuted)
        }
        Spacer(Modifier.height(8.dp))
        WrapRow(spacing = 8.dp) { options() }
    }
}

@Composable
private fun SettingActionBlock(
    title: String,
    description: String,
    action: @Composable () -> Unit,
) {
    val colors = BaimiaoTheme.colors
    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
        Text(text = title, style = BaimiaoType.bodyLarge, color = colors.ink)
        Spacer(Modifier.height(2.dp))
        Text(text = description, style = BaimiaoType.bodySmall, color = colors.inkMuted)
        Spacer(Modifier.height(10.dp))
        action()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WrapRow(
    modifier: Modifier = Modifier,
    spacing: Dp = 8.dp,
    content: @Composable () -> Unit,
) {
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(spacing),
        verticalArrangement = Arrangement.spacedBy(spacing),
    ) {
        content()
    }
}

@Composable
private fun SettingSwitchRow(
    title: String,
    description: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    val colors = BaimiaoTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(4.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(shape)
            .border(
                width = if (focused) 2.dp else 0.dp,
                color = if (focused) colors.indigo else Color.Transparent,
                shape = shape,
            )
            .toggleable(
                value = checked,
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .padding(horizontal = 4.dp, vertical = 8.dp)
            .semantics { contentDescription = "$title，${if (checked) "已开启" else "已关闭"}" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(text = title, style = BaimiaoType.bodyLarge, color = colors.ink)
            if (!description.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(text = description, style = BaimiaoType.bodySmall, color = colors.inkMuted)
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
private fun BackgroundChoiceChip(
    label: String,
    swatch: Color,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = BaimiaoTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(3.dp)
    Row(
        modifier = Modifier
            .heightIn(min = 36.dp)
            .clip(shape)
            .background(if (selected) colors.indigo else colors.paperRaised)
            .border(
                width = if (focused) 2.dp else 0.8.dp,
                color = when {
                    focused -> colors.seal
                    selected -> colors.indigo
                    else -> colors.rule
                },
                shape = shape,
            )
            .selectable(
                selected = selected,
                interactionSource = interaction,
                indication = null,
                enabled = true,
                role = Role.RadioButton,
                onClick = onClick,
            )
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .semantics { if (selected) contentDescription = "$label，已选中" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(14.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(swatch)
                .border(0.8.dp, colors.ink.copy(alpha = 0.35f), RoundedCornerShape(2.dp)),
        )
        Spacer(Modifier.width(7.dp))
        Text(
            text = label,
            style = BaimiaoType.labelMedium,
            color = if (selected) colors.onIndigo else colors.inkMuted,
            maxLines = 1,
        )
    }
}

@Composable
private fun SourceCard(
    source: ComicSource,
    isDefault: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = BaimiaoTheme.colors
    val shape = RoundedCornerShape(4.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.paperRaised)
            .border(0.6.dp, colors.rule, shape)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(text = source.name, style = BaimiaoType.titleLarge, color = colors.ink)
                Spacer(Modifier.height(2.dp))
                Text(text = source.description, style = BaimiaoType.bodySmall, color = colors.inkMuted)
            }
            if (isDefault) {
                Spacer(Modifier.width(12.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(2.dp))
                        .background(colors.indigoSoft)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = SettingsStrings.defaultSourceTag,
                        style = BaimiaoType.labelSmall,
                        color = colors.indigo,
                        maxLines = 1,
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        WrapRow(spacing = 6.dp) {
            capabilityLabels(source.capabilities).forEach { label ->
                CapabilityTag(label)
            }
        }
        if (source.capabilities.sourceNote.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = source.capabilities.sourceNote,
                style = BaimiaoType.bodySmall,
                color = colors.inkMuted,
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = source.websiteUrl,
            style = BaimiaoType.labelSmall,
            color = colors.inkFaint,
        )
    }
}

@Composable
private fun CapabilityTag(text: String) {
    val colors = BaimiaoTheme.colors
    val shape = RoundedCornerShape(2.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(colors.paper)
            .border(0.6.dp, colors.rule, shape)
            .padding(horizontal = 7.dp, vertical = 3.dp),
    ) {
        Text(
            text = text,
            style = BaimiaoType.labelSmall,
            color = colors.inkMuted,
            maxLines = 1,
        )
    }
}

private fun capabilityLabels(capabilities: SourceCapabilities): List<String> = buildList {
    add(if (capabilities.supportsLatest) SettingsStrings.capLatest else SettingsStrings.capPopular)
    add(SettingsStrings.capSearch)
    if (capabilities.supportsSort) add(SettingsStrings.capSort)
    if (capabilities.supportsStatusFilter) add(SettingsStrings.capStatus)
    if (capabilities.supportsTagFilter) add(SettingsStrings.capTag)
    if (capabilities.supportsMultiTagFilter) add(SettingsStrings.capMultiTag)
    if (capabilities.supportsDataSaver) add(SettingsStrings.capDataSaver)
    if (capabilities.supportsDownload) add(SettingsStrings.capDownload)
}
