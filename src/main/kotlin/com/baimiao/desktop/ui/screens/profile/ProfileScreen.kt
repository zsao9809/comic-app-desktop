package com.baimiao.desktop.ui.screens.profile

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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.baimiao.desktop.AppContainer
import com.baimiao.desktop.core.AppInfo
import com.baimiao.desktop.core.Formatters
import com.baimiao.desktop.core.model.SourceErrorMessages
import com.baimiao.desktop.data.db.ReadingStats
import com.baimiao.desktop.data.download.DownloadState
import com.baimiao.desktop.data.download.DownloadTask
import com.baimiao.desktop.ui.components.BaimiaoTextButton
import com.baimiao.desktop.ui.components.Hairline
import com.baimiao.desktop.ui.components.InlineNotice
import com.baimiao.desktop.ui.components.NoticeTone
import com.baimiao.desktop.ui.theme.BaimiaoTheme
import com.baimiao.desktop.ui.theme.BaimiaoType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

private object ProfileStrings {
    const val TITLE = "我的"
    const val PREVIEW_BADGE = "预览版"
    const val STAT_LIBRARY = "藏书"
    const val STAT_COMPLETED = "已读"
    const val STAT_WEEK = "本周翻阅"
    const val STATS_PLACEHOLDER = "—"
    const val STATS_TITLE = "阅读统计"
    const val LOCAL_DATA_TITLE = "本机数据"
    const val LOCAL_DATA_LINE = "默认仅保存在本机，主动使用 WebDAV 同步或上传时才会发送数据。"
    const val PREVIEW_LINE = "预览版含非官方实验源，仅供个人调试。"
    const val DATA_PATH_LABEL = "数据目录"
    const val SECTION_READING = "阅读"
    const val SECTION_PREFERENCES = "偏好与设置"
    const val SECTION_CONTENT = "内容与关于"
    const val HISTORY = "阅读记录"
    const val DOWNLOADS = "下载管理"
    const val READER_SETTINGS = "阅读设置"
    const val SETTINGS = "设置"
    const val SYNC = "数据同步"
    const val SYNC_VALUE = "WebDAV 与备份"
    const val SOURCE = "内容源"
    const val ABOUT = "关于白描"
    const val SOURCE_FALLBACK = "内容源"
    const val RETRY = "重试"
    const val GO_DISCOVER = "去发现"
    const val NO_HISTORY_HINT = "还没有阅读记录。"

    fun versionBadge(version: String) = "v$version"
    fun activeDays(days: Int) = "本周活跃 $days 天"
    fun historyCount(count: Int) = "$count 条"
    fun readerSummary(mode: String, background: String) = "$mode · $background"
    fun statsLoadFailed(detail: String) = "阅读统计暂时没能读取：$detail"
    fun downloadRefreshFailed(detail: String) = "下载列表刷新失败：$detail"

    fun completedDownloads(chapters: Int, bytes: String) = "$chapters 话 · $bytes"
    fun activeDownloads(count: Int) = "$count 个进行中"
    fun pausedDownloads(count: Int) = "$count 个已暂停"
    fun failedDownloads(count: Int) = "$count 个失败"
}

internal data class ProfileDownloadSummary(
    val completed: Int = 0,
    val active: Int = 0,
    val paused: Int = 0,
    val failed: Int = 0,
    val bytes: Long = 0L,
)

/** 汇总下载任务：完成数/完成体积、进行中（排队+下载中）、已暂停与失败数量。 */
internal fun summarizeProfileDownloads(tasks: List<DownloadTask>): ProfileDownloadSummary =
    ProfileDownloadSummary(
        completed = tasks.count { it.state == DownloadState.COMPLETED },
        active = tasks.count { it.state == DownloadState.QUEUED || it.state == DownloadState.DOWNLOADING },
        paused = tasks.count { it.state == DownloadState.PAUSED },
        failed = tasks.count { it.state == DownloadState.FAILED },
        bytes = tasks.filter { it.state == DownloadState.COMPLETED }.sumOf { it.bytesDownloaded },
    )

/** 全部为 0 时返回 null（不显示摘要），否则返回“N 话 · X MB · N 个进行中 …”。 */
internal fun formatProfileDownloadSummary(summary: ProfileDownloadSummary): String? {
    if (summary.completed == 0 && summary.active == 0 && summary.paused == 0 && summary.failed == 0) {
        return null
    }
    return buildList {
        if (summary.completed > 0) {
            add(ProfileStrings.completedDownloads(summary.completed, Formatters.bytes(summary.bytes)))
        }
        if (summary.active > 0) add(ProfileStrings.activeDownloads(summary.active))
        if (summary.paused > 0) add(ProfileStrings.pausedDownloads(summary.paused))
        if (summary.failed > 0) add(ProfileStrings.failedDownloads(summary.failed))
    }.joinToString(" · ")
}

private suspend fun <T> profileLoadAttempt(block: suspend () -> T): Result<T> = try {
    Result.success(block())
} catch (c: CancellationException) {
    throw c
} catch (t: Throwable) {
    Result.failure(t)
}

/**
 * 我的 / 个人中心：桌面双栏布局，左侧为阅读统计与本机数据目录，右侧为阅读、偏好与内容入口。
 *
 * - 统计通过 container.library.getReadingStats() 在进入页面时加载，失败保留旧值并可重试；
 * - 下载摘要实时汇总 downloadManager.tasks；全 0 时不显示摘要；
 * - 预览版在页头显示“预览版”徽标，并在本机数据卡片中保留一行说明。
 */
@Composable
fun ProfileScreen(
    container: AppContainer,
    onOpenHistory: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenReaderSettings: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSync: () -> Unit,
    onOpenSourceInfo: () -> Unit,
    onOpenAbout: () -> Unit,
    onGoDiscover: () -> Unit,
    onMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BaimiaoTheme.colors
    val settings by container.settingsStore.state.collectAsState()
    val tasks by container.downloadManager.tasks.collectAsState()
    val currentOnMessage by rememberUpdatedState(onMessage)

    var stats by remember { mutableStateOf<ReadingStats?>(null) }
    var statsError by remember { mutableStateOf<String?>(null) }
    var statsTick by remember { mutableIntStateOf(0) }
    var historyCount by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(statsTick) {
        statsError = null
        val (statsResult, historyResult) = coroutineScope {
            val statsDeferred = async { profileLoadAttempt { container.library.getReadingStats() } }
            val historyDeferred = async { profileLoadAttempt { container.library.listHistory().size } }
            statsDeferred.await() to historyDeferred.await()
        }
        statsResult.getOrNull()?.let { loaded -> stats = loaded }
        historyResult.getOrNull()?.let { count -> historyCount = count }
        val failure = statsResult.exceptionOrNull() ?: historyResult.exceptionOrNull()
        statsError = failure?.let { ProfileStrings.statsLoadFailed(SourceErrorMessages.diskMessage(it)) }
    }

    LaunchedEffect(Unit) {
        try {
            container.downloadManager.refresh()
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            currentOnMessage(ProfileStrings.downloadRefreshFailed(SourceErrorMessages.diskMessage(t)))
        }
    }

    val currentStats = stats
    val currentStatsError = statsError
    val currentHistoryCount = historyCount
    val downloadSummary = formatProfileDownloadSummary(summarizeProfileDownloads(tasks))
    val sourceName = container.sources.get(settings.defaultSource)?.name ?: ProfileStrings.SOURCE_FALLBACK
    val readerSummary = ProfileStrings.readerSummary(
        mode = settings.reader.mode.label,
        background = settings.reader.background.label,
    )
    val rootPath = container.paths.root.toString()

    Box(modifier.fillMaxSize().background(colors.paper).testTag("profile_screen")) {
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .widthIn(max = 1120.dp)
                .fillMaxWidth()
                .fillMaxHeight(),
        ) {
            ProfileHeader(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 32.dp, vertical = 20.dp),
            )
            Hairline(Modifier.padding(horizontal = 32.dp))

            Box(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.TopCenter,
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 1120.dp)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(start = 32.dp, end = 32.dp, top = 20.dp, bottom = 36.dp),
                ) {
                    if (currentStatsError != null) {
                        InlineNotice(
                            message = currentStatsError,
                            actionText = ProfileStrings.RETRY,
                            onAction = { statsTick += 1 },
                            tone = NoticeTone.ERROR,
                        )
                        Spacer(Modifier.height(12.dp))
                    }

                    if (currentStats != null && currentHistoryCount == 0) {
                        NoHistoryHint(onGoDiscover = onGoDiscover)
                        Spacer(Modifier.height(12.dp))
                    }

                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val twoPane = maxWidth >= 760.dp
                        if (twoPane) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(24.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Column(Modifier.weight(0.9f)) {
                                    StatsCard(stats = currentStats)
                                    Spacer(Modifier.height(16.dp))
                                    LocalDataCard(rootPath = rootPath)
                                }
                                Column(Modifier.weight(1.35f)) {
                                    NavigationSections(
                                        historyCount = currentHistoryCount,
                                        downloadSummary = downloadSummary,
                                        readerSummary = readerSummary,
                                        themeLabel = settings.theme.label,
                                        sourceName = sourceName,
                                        onOpenHistory = onOpenHistory,
                                        onOpenDownloads = onOpenDownloads,
                                        onOpenReaderSettings = onOpenReaderSettings,
                                        onOpenSettings = onOpenSettings,
                                        onOpenSync = onOpenSync,
                                        onOpenSourceInfo = onOpenSourceInfo,
                                        onOpenAbout = onOpenAbout,
                                    )
                                }
                            }
                        } else {
                            Column(Modifier.fillMaxWidth()) {
                                StatsCard(stats = currentStats)
                                Spacer(Modifier.height(16.dp))
                                LocalDataCard(rootPath = rootPath)
                                Spacer(Modifier.height(20.dp))
                                NavigationSections(
                                    historyCount = currentHistoryCount,
                                    downloadSummary = downloadSummary,
                                    readerSummary = readerSummary,
                                    themeLabel = settings.theme.label,
                                    sourceName = sourceName,
                                    onOpenHistory = onOpenHistory,
                                    onOpenDownloads = onOpenDownloads,
                                    onOpenReaderSettings = onOpenReaderSettings,
                                    onOpenSettings = onOpenSettings,
                                    onOpenSync = onOpenSync,
                                    onOpenSourceInfo = onOpenSourceInfo,
                                    onOpenAbout = onOpenAbout,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfileHeader(modifier: Modifier = Modifier) {
    val colors = BaimiaoTheme.colors
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = ProfileStrings.TITLE,
            style = BaimiaoType.displaySmall,
            color = colors.ink,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.weight(1f))
        HeaderBadge(
            text = ProfileStrings.versionBadge(AppInfo.version),
            background = colors.indigoSoft,
            foreground = colors.indigo,
        )
        if (AppInfo.isPreview) {
            Spacer(Modifier.width(6.dp))
            HeaderBadge(
                text = ProfileStrings.PREVIEW_BADGE,
                background = colors.sealSoft,
                foreground = colors.seal,
            )
        }
    }
}

@Composable
private fun HeaderBadge(text: String, background: Color, foreground: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(3.dp))
            .background(background)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Text(
            text = text,
            style = BaimiaoType.labelMedium,
            color = foreground,
            maxLines = 1,
        )
    }
}

@Composable
private fun NoHistoryHint(onGoDiscover: () -> Unit) {
    val colors = BaimiaoTheme.colors
    val shape = RoundedCornerShape(4.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.paperRaised)
            .border(0.6.dp, colors.rule, shape)
            .padding(start = 14.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = ProfileStrings.NO_HISTORY_HINT,
            style = BaimiaoType.bodySmall,
            color = colors.inkMuted,
            modifier = Modifier.weight(1f),
        )
        BaimiaoTextButton(text = ProfileStrings.GO_DISCOVER, onClick = onGoDiscover)
    }
}

@Composable
private fun StatsCard(stats: ReadingStats?, modifier: Modifier = Modifier) {
    val colors = BaimiaoTheme.colors
    val shape = RoundedCornerShape(6.dp)
    val placeholder = ProfileStrings.STATS_PLACEHOLDER
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.paperRaised)
            .border(0.6.dp, colors.rule, shape)
            .padding(horizontal = 18.dp, vertical = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = ProfileStrings.STATS_TITLE,
                style = BaimiaoType.titleMedium,
                color = colors.ink,
                modifier = Modifier.weight(1f).semantics { heading() },
            )
            if (stats != null) {
                Text(
                    text = ProfileStrings.activeDays(stats.activeDaysThisWeek),
                    style = BaimiaoType.labelMedium,
                    color = colors.inkMuted,
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatCell(
                value = stats?.libraryCount?.toString() ?: placeholder,
                label = ProfileStrings.STAT_LIBRARY,
                modifier = Modifier.weight(1f),
            )
            StatDivider()
            StatCell(
                value = stats?.completedChapters?.toString() ?: placeholder,
                label = ProfileStrings.STAT_COMPLETED,
                modifier = Modifier.weight(1f),
            )
            StatDivider()
            StatCell(
                value = stats?.chaptersThisWeek?.toString() ?: placeholder,
                label = ProfileStrings.STAT_WEEK,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun StatDivider() {
    Box(Modifier.width(0.6.dp).height(36.dp).background(BaimiaoTheme.colors.rule))
}

@Composable
private fun StatCell(value: String, label: String, modifier: Modifier = Modifier) {
    val colors = BaimiaoTheme.colors
    Column(
        modifier = modifier
            .padding(horizontal = 6.dp)
            .semantics(mergeDescendants = true) { contentDescription = "$label $value" },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = value,
            style = BaimiaoType.headlineLarge,
            color = colors.ink,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = label,
            style = BaimiaoType.labelMedium,
            color = colors.inkMuted,
            textAlign = TextAlign.Center,
            maxLines = 1,
        )
    }
}

@Composable
private fun LocalDataCard(rootPath: String, modifier: Modifier = Modifier) {
    val colors = BaimiaoTheme.colors
    val shape = RoundedCornerShape(6.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.paperRaised)
            .border(0.6.dp, colors.rule, shape)
            .padding(horizontal = 18.dp, vertical = 16.dp),
    ) {
        Text(
            text = ProfileStrings.LOCAL_DATA_TITLE,
            style = BaimiaoType.titleMedium,
            color = colors.ink,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = ProfileStrings.LOCAL_DATA_LINE,
            style = BaimiaoType.bodySmall,
            color = colors.inkMuted,
        )
        if (AppInfo.isPreview) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = ProfileStrings.PREVIEW_LINE,
                style = BaimiaoType.bodySmall,
                color = colors.seal,
            )
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = ProfileStrings.DATA_PATH_LABEL,
            style = BaimiaoType.labelMedium,
            color = colors.inkMuted,
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = rootPath,
            style = BaimiaoType.bodySmall,
            color = colors.ink,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun NavigationSections(
    historyCount: Int?,
    downloadSummary: String?,
    readerSummary: String,
    themeLabel: String,
    sourceName: String,
    onOpenHistory: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenReaderSettings: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSync: () -> Unit,
    onOpenSourceInfo: () -> Unit,
    onOpenAbout: () -> Unit,
) {
    ProfileSection(title = ProfileStrings.SECTION_READING) {
        ProfileRow(
            icon = Icons.Outlined.History,
            label = ProfileStrings.HISTORY,
            value = historyCount?.let { ProfileStrings.historyCount(it) },
            onClick = onOpenHistory,
        )
        Hairline(Modifier.padding(horizontal = 14.dp))
        ProfileRow(
            icon = Icons.Outlined.Download,
            label = ProfileStrings.DOWNLOADS,
            value = downloadSummary,
            onClick = onOpenDownloads,
        )
        Hairline(Modifier.padding(horizontal = 14.dp))
        ProfileRow(
            icon = Icons.Outlined.Tune,
            label = ProfileStrings.READER_SETTINGS,
            value = readerSummary,
            onClick = onOpenReaderSettings,
        )
    }

    ProfileSection(title = ProfileStrings.SECTION_PREFERENCES) {
        ProfileRow(
            icon = Icons.Outlined.Settings,
            label = ProfileStrings.SETTINGS,
            value = themeLabel,
            onClick = onOpenSettings,
        )
        Hairline(Modifier.padding(horizontal = 14.dp))
        ProfileRow(
            icon = Icons.Outlined.Refresh,
            label = ProfileStrings.SYNC,
            value = ProfileStrings.SYNC_VALUE,
            onClick = onOpenSync,
            modifier = Modifier.testTag("profile_open_sync"),
        )
    }

    ProfileSection(title = ProfileStrings.SECTION_CONTENT) {
        ProfileRow(
            icon = Icons.Outlined.Explore,
            label = ProfileStrings.SOURCE,
            value = sourceName,
            onClick = onOpenSourceInfo,
        )
        Hairline(Modifier.padding(horizontal = 14.dp))
        ProfileRow(
            icon = Icons.Outlined.Info,
            label = ProfileStrings.ABOUT,
            value = AppInfo.version,
            onClick = onOpenAbout,
        )
    }
}

@Composable
private fun ProfileSection(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val colors = BaimiaoTheme.colors
    val shape = RoundedCornerShape(6.dp)
    Column(modifier.fillMaxWidth().padding(bottom = 18.dp)) {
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
        ) {
            content()
        }
    }
}

@Composable
private fun ProfileRow(
    icon: ImageVector,
    label: String,
    value: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BaimiaoTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(4.dp)
    val description = if (!value.isNullOrBlank()) "$label，$value" else label
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .padding(horizontal = 6.dp, vertical = 3.dp)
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
                onClickLabel = "打开$label",
                onClick = onClick,
            )
            .pointerHoverIcon(PointerIcon.Hand)
            .semantics(mergeDescendants = true) { contentDescription = description }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(if (focused || hovered) colors.indigoSoft else Color.Transparent),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (focused || hovered) colors.indigo else colors.inkMuted,
                modifier = Modifier.size(18.dp),
            )
        }
        Spacer(Modifier.width(10.dp))
        Text(
            text = label,
            style = BaimiaoType.bodyLarge,
            color = colors.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (!value.isNullOrBlank()) {
            Spacer(Modifier.width(12.dp))
            Text(
                text = value,
                style = BaimiaoType.bodySmall,
                color = colors.inkMuted,
                textAlign = TextAlign.End,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 220.dp),
            )
        }
        Spacer(Modifier.width(6.dp))
        Icon(
            imageVector = Icons.Outlined.KeyboardArrowRight,
            contentDescription = null,
            tint = colors.inkFaint,
            modifier = Modifier.size(18.dp),
        )
    }
}
