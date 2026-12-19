package com.baimiao.desktop.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.baimiao.desktop.AppContainer
import com.baimiao.desktop.core.AppInfo
import com.baimiao.desktop.core.Formatters
import com.baimiao.desktop.core.model.SourceErrorMessages
import com.baimiao.desktop.data.settings.AppSettings
import com.baimiao.desktop.data.settings.ReaderSettings
import com.baimiao.desktop.data.settings.ThemeMode
import com.baimiao.desktop.ui.components.BaimiaoButton
import com.baimiao.desktop.ui.components.BaimiaoChoiceChip
import com.baimiao.desktop.ui.components.BaimiaoConfirmDialog
import com.baimiao.desktop.ui.components.Hairline
import com.baimiao.desktop.ui.theme.BaimiaoTheme
import com.baimiao.desktop.ui.theme.BaimiaoType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

private object SettingsStrings {
    const val title = "设置"
    const val subtitle = "外观、阅读、下载、内容源与本地数据"
    const val confirmClear = "清除"
    const val previewBadge = "预览版"

    const val sectionAppearance = "外观"
    const val themeTitle = "主题"
    const val themeDesc = "选择界面的明暗风格；跟随系统会随系统外观切换，并立即生效。"

    const val sectionSources = "内容源"
    const val currentSourceLabel = "当前默认内容源"
    const val previewSourceTag = "预览源"
    const val adultSourceTag = "成人内容"
    const val defaultSourceTitle = "默认内容源"
    const val defaultSourceDesc = "默认内容源决定发现页优先展示的来源；切换默认来源、查看源站信息、成人内容确认或端点测速，请前往内容源管理。"
    const val manageSourcesButton = "管理内容源与测速"
    const val sourcesNoteRelease = "正式版仅包含咚漫与 MangaDex 两个官方公开内容源，不包含任何实验来源、调试密钥或自定义源。"
    const val sourcesNotePreview = "当前为预览版：额外包含非官方预览源，仅供个人调试，正式版不包含。"
    const val sourceUnknown = "未知来源"

    const val sectionReader = "阅读"
    const val openReaderSettingsTitle = "打开完整阅读设置页"
    const val openReaderSettingsDesc = "在独立页面中调整全部阅读选项；与下方控件实时同步，所有修改即时生效。"
    const val readerNote = "所有修改即时生效并保存为默认阅读设置；阅读器抽屉与设置页共用同一份设置。"

    const val sectionDownload = "下载"
    const val downloadConcurrencyTitle = "同时下载章节数"
    const val downloadConcurrencyDesc = "对正在下载和排队中的任务立即生效，可在 1–4 之间调整。"
    const val wifiOnlyTitle = "仅 Wi-Fi / 非计费网络下载"
    const val wifiOnlyDesc = "开启后仅在非计费网络（Wi-Fi/有线）下载；蜂窝或计量网络下排队任务会等待，已开始任务不受影响。Windows 使用系统计费网络状态检测，检测不可用时可在桌面宽带环境关闭此开关。"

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
    const val aboutLicenseBody = "界面使用 Baimiao Serif 品牌字体（基于 Noto Serif SC 子集，SIL OFL 1.1）。Kotlin、Compose、Coil、OkHttp、Jsoup、sqlite-jdbc、JNA 等第三方组件许可见「隐私与许可」页。"
    const val aboutOpenTitle = "关于白描"
    const val aboutOpenDesc = "版本信息、内容与版权、隐私与开源致谢。"
    const val privacyOpenTitle = "隐私与许可"
    const val privacyOpenDesc = "隐私说明、第三方声明与 Baimiao Serif 字体许可。"

    const val concurrencyOptions = listOf(1, 2, 3, 4)

    fun versionLine(version: String) = "版本 $version"
    fun imageCacheDesc(size: String) = "$imageCacheDescPrefix$size。"
    fun backupDefaultDir(path: String) = "默认目录：$path"
    fun backupExported(name: String) = "备份已导出：$name"
    fun exportDialogFailed(reason: String) = "无法打开保存对话框：$reason"
    fun clearImageCacheFailed(detail: String) = "清除图片缓存失败：$detail"
    fun clearSearchHistoryFailed(detail: String) = "清除搜索记录失败：$detail"
    fun clearReadingDataFailed(detail: String) = "清除阅读记录与进度失败：$detail"
    fun concurrencyLabel(count: Int) = "$count 章"
    fun aboutVersionLine(version: String) = "白描桌面版 · 版本 $version"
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
    onRequestImport: () -> Unit,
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

    fun updateReader(transform: (ReaderSettings) -> ReaderSettings) {
        updateSettings { current -> current.copy(reader = transform(current.reader)) }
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
    val currentSource = container.sources.get(settings.defaultSource)
        ?: container.sources.official.firstOrNull()

    Box(modifier.fillMaxSize().background(colors.paper).testTag("settings_screen")) {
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
                    Spacer(Modifier.width(12.dp))
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = SettingsStrings.versionLine(AppInfo.version),
                            style = BaimiaoType.labelMedium,
                            color = colors.inkFaint,
                        )
                        if (AppInfo.isPreview) {
                            Spacer(Modifier.height(5.dp))
                            SealStamp(SettingsStrings.previewBadge)
                        }
                    }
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
                                onClick = { updateSettings { it.copy(theme = mode) } },
                            )
                        }
                    }
                }

                SettingsSection(title = SettingsStrings.sectionSources) {
                    val cardShape = RoundedCornerShape(4.dp)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp)
                            .clip(cardShape)
                            .background(colors.paperRaised)
                            .border(0.6.dp, colors.rule, cardShape)
                            .padding(16.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = SettingsStrings.currentSourceLabel,
                                    style = BaimiaoType.labelSmall,
                                    color = colors.inkMuted,
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = currentSource?.name ?: SettingsStrings.sourceUnknown,
                                    style = BaimiaoType.titleLarge,
                                    color = colors.ink,
                                )
                            }
                            if (currentSource?.isPreviewOnly == true) {
                                Spacer(Modifier.width(8.dp))
                                SettingsTag(
                                    text = SettingsStrings.previewSourceTag,
                                    highlighted = true,
                                )
                            }
                            if (currentSource?.isAdultContent == true) {
                                Spacer(Modifier.width(6.dp))
                                SettingsTag(
                                    text = SettingsStrings.adultSourceTag,
                                    danger = true,
                                )
                            }
                        }
                        if (currentSource != null) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = currentSource.description,
                                style = BaimiaoType.bodySmall,
                                color = colors.inkMuted,
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    SettingActionBlock(
                        title = SettingsStrings.defaultSourceTitle,
                        description = SettingsStrings.defaultSourceDesc,
                    ) {
                        BaimiaoButton(
                            text = SettingsStrings.manageSourcesButton,
                            onClick = onOpenSourceInfo,
                            primary = true,
                            minHeight = 40.dp,
                        )
                    }
                    Text(
                        text = if (AppInfo.isPreview) {
                            SettingsStrings.sourcesNotePreview
                        } else {
                            SettingsStrings.sourcesNoteRelease
                        },
                        style = BaimiaoType.bodySmall,
                        color = colors.inkMuted,
                        modifier = Modifier.padding(top = 2.dp, bottom = 4.dp),
                    )
                }

                SettingsSection(title = SettingsStrings.sectionReader) {
                    SettingsNavRow(
                        title = SettingsStrings.openReaderSettingsTitle,
                        description = SettingsStrings.openReaderSettingsDesc,
                        onClick = onOpenReaderSettings,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = SettingsStrings.readerNote,
                        style = BaimiaoType.bodySmall,
                        color = colors.inkMuted,
                        modifier = Modifier.padding(vertical = 4.dp),
                    )
                    ReaderSettingsControls(
                        reader = reader,
                        chapterPageSize = settings.chapterPageSize,
                        onUpdateReader = { transform -> updateReader(transform) },
                        onChapterPageSizeChange = { size ->
                            updateSettings { current -> current.copy(chapterPageSize = size) }
                        },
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
                                onClick = { updateSettings { it.copy(downloadConcurrency = count) } },
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    SettingSwitchRow(
                        title = SettingsStrings.wifiOnlyTitle,
                        description = SettingsStrings.wifiOnlyDesc,
                        checked = settings.wifiOnlyDownloads,
                        onCheckedChange = { value ->
                            updateSettings { it.copy(wifiOnlyDownloads = value) }
                        },
                    )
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
                            text = SettingsStrings.aboutVersionLine(AppInfo.version),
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
                    Spacer(Modifier.height(10.dp))
                    SettingsNavRow(
                        title = SettingsStrings.aboutOpenTitle,
                        description = SettingsStrings.aboutOpenDesc,
                        onClick = onOpenAbout,
                    )
                    Spacer(Modifier.height(8.dp))
                    SettingsNavRow(
                        title = SettingsStrings.privacyOpenTitle,
                        description = SettingsStrings.privacyOpenDesc,
                        onClick = onOpenPrivacy,
                    )
                    Spacer(Modifier.height(14.dp))
                    Hairline()
                    Spacer(Modifier.height(12.dp))
                    UpdateCheckSection(
                        container = container,
                        lastUpdateCheck = settings.lastUpdateCheck,
                        onMessage = onMessage,
                    )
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
