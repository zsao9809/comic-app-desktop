package com.baimiao.desktop.ui.screens.profile

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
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
import com.baimiao.desktop.ui.components.BrandMark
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
    const val SUBTITLE = "没有账号，阅读痕迹默认只留在这台设备上。"
    const val PREVIEW_BADGE = "预览版"
    const val PREVIEW_HEADER_HINT = "含非官方实验源"
    const val RELEASE_HEADER_HINT = "仅官方来源"
    const val STAT_LIBRARY = "藏书"
    const val STAT_COMPLETED = "已读"
    const val STAT_WEEK = "本周翻阅"
    const val STATS_PLACEHOLDER = "—"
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
    const val NO_HISTORY_HINT = "还没有阅读记录，去发现页挑一本开始读吧。"
    const val PREVIEW_NOTICE_TITLE = "预览版 · 含非官方实验源"
    const val PREVIEW_NOTICE_BODY = "非官方来源仅供个人调试；正式版不包含这些来源与密钥。"
    const val RELEASE_NOTICE_TITLE = "仅官方来源：咚漫、MangaDex"
    const val RELEASE_NOTICE_BODY = "白描不托管漫画；阅读记录与下载默认只保存在本机，可随时清除；只有你主动使用 WebDAV 同步/上传时，书架、历史与阅读进度才会发送到你配置的服务器。"
    const val FOOTER_LOCAL = "默认仅保存在本机 · 主动同步才上传 · 无账号 · 无广告"

    fun versionBadge(version: String) = "v$version"
    fun activeDays(days: Int) = "本周活跃 $days 天"
    fun historyCount(count: Int) = "$count 条"
    fun readerSummary(mode: String, background: String) = "$mode · $background"
    fun statsLoadFailed(detail: String) = "阅读统计暂时没能读取：$detail"
    fun downloadRefreshFailed(detail: String) = "下载列表刷新失败：$detail"
    fun footerPath(path: String) = "本地数据目录：$path"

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
 * 我的 / 个人中心：阅读统计条、阅读/偏好/内容分组入口与本机数据声明。
 *
 * - 统计通过 container.library.getReadingStats() 在进入页面时加载，失败保留旧值并可重试；
 * - 下载摘要实时汇总 downloadManager.tasks；全 0 时不显示摘要；
 * - 预览版显示“预览版 · 含非官方实验源”与免责声明，正式版显示“仅官方来源：咚漫、MangaDex”。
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

    Box(modifier.fillMaxSize().background(colors.paper)) {
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .widthIn(max = 860.dp)
                .fillMaxWidth()
                .fillMaxHeight(),
        ) {
            ProfileHeader(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 28.dp)
                    .padding(top = 20.dp, bottom = 14.dp),
            )
            Hairline(Modifier.padding(horizontal = 28.dp))

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 28.dp, end = 28.dp, top = 18.dp, bottom = 28.dp),
            ) {
                StatsStrip(stats = currentStats)

                Box(Modifier.fillMaxWidth().heightIn(min = 26.dp).padding(start = 4.dp, top = 8.dp)) {
                    if (currentStats != null) {
                        Text(
                            text = ProfileStrings.activeDays(currentStats.activeDaysThisWeek),
                            style = BaimiaoType.labelSmall,
                            color = colors.inkFaint,
                        )
                    }
                }

                if (currentStatsError != null) {
                    InlineNotice(
                        message = currentStatsError,
                        actionText = ProfileStrings.RETRY,
                        onAction = { statsTick += 1 },
                        tone = NoticeTone.ERROR,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }

                if (currentStats != null && currentHistoryCount == 0) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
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

                ProfileSection(title = ProfileStrings.SECTION_READING) {
                    ProfileRow(
                        icon = Icons.Outlined.History,
                        label = ProfileStrings.HISTORY,
                        value = currentHistoryCount?.let { ProfileStrings.historyCount(it) },
                        onClick = onOpenHistory,
                    )
                    Hairline(Modifier.padding(start = 44.dp))
                    ProfileRow(
                        icon = Icons.Outlined.Download,
                        label = ProfileStrings.DOWNLOADS,
                        value = downloadSummary,
                        onClick = onOpenDownloads,
                    )
                    Hairline(Modifier.padding(start = 44.dp))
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
                        value = settings.theme.label,
                        onClick = onOpenSettings,
                    )
                    Hairline(Modifier.padding(start = 44.dp))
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
                    Hairline(Modifier.padding(start = 44.dp))
                    ProfileRow(
                        icon = Icons.Outlined.Info,
                        label = ProfileStrings.ABOUT,
                        value = AppInfo.version,
                        onClick = onOpenAbout,
                    )
                }

                Spacer(Modifier.height(26.dp))
                EditionNotice()
                Spacer(Modifier.height(22.dp))
                Hairline()
                Spacer(Modifier.height(12.dp))
                Text(
                    text = ProfileStrings.FOOTER_LOCAL,
                    style = BaimiaoType.labelSmall,
                    color = colors.inkFaint,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = ProfileStrings.footerPath(container.paths.root.toString()),
                    style = BaimiaoType.labelSmall,
                    color = colors.inkFaint,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun ProfileHeader(modifier: Modifier = Modifier) {
    val colors = BaimiaoTheme.colors
    Column(modifier) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            BrandMark(compact = true)
            Spacer(Modifier.width(10.dp))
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
            Spacer(Modifier.weight(1f))
            Text(
                text = if (AppInfo.isPreview) {
                    ProfileStrings.PREVIEW_HEADER_HINT
                } else {
                    ProfileStrings.RELEASE_HEADER_HINT
                },
                style = BaimiaoType.labelSmall,
                color = if (AppInfo.isPreview) colors.seal else colors.inkFaint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 10.dp),
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = ProfileStrings.TITLE,
            style = BaimiaoType.displaySmall,
            color = colors.ink,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = ProfileStrings.SUBTITLE,
            style = BaimiaoType.bodySmall,
            color = colors.inkMuted,
        )
    }
}

@Composable
private fun HeaderBadge(text: String, background: Color, foreground: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(2.dp))
            .background(background)
            .padding(horizontal = 7.dp, vertical = 3.dp),
    ) {
        Text(
            text = text,
            style = BaimiaoType.labelSmall,
            color = foreground,
            maxLines = 1,
        )
    }
}

@Composable
private fun StatsStrip(stats: ReadingStats?, modifier: Modifier = Modifier) {
    val colors = BaimiaoTheme.colors
    val shape = RoundedCornerShape(4.dp)
    val placeholder = ProfileStrings.STATS_PLACEHOLDER
    val libraryValue = stats?.libraryCount?.toString() ?: placeholder
    val completedValue = stats?.completedChapters?.toString() ?: placeholder
    val weeklyValue = stats?.chaptersThisWeek?.toString() ?: placeholder
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.paperRaised)
            .border(0.6.dp, colors.rule, shape)
            .padding(horizontal = 6.dp, vertical = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatCell(
            value = libraryValue,
            label = ProfileStrings.STAT_LIBRARY,
            modifier = Modifier.weight(1f),
        )
        StatDivider()
        StatCell(
            value = completedValue,
            label = ProfileStrings.STAT_COMPLETED,
            modifier = Modifier.weight(1f),
        )
        StatDivider()
        StatCell(
            value = weeklyValue,
            label = ProfileStrings.STAT_WEEK,
            modifier = Modifier.weight(1f),
        )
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
private fun ProfileSection(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val colors = BaimiaoTheme.colors
    Column(modifier.fillMaxWidth().padding(top = 24.dp)) {
        Text(
            text = title,
            style = BaimiaoType.labelMedium,
            color = colors.inkMuted,
            modifier = Modifier.padding(start = 4.dp).semantics { heading() },
        )
        Spacer(Modifier.height(6.dp))
        Hairline()
        Spacer(Modifier.height(2.dp))
        content()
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
    val shape = RoundedCornerShape(4.dp)
    val description = if (!value.isNullOrBlank()) "$label，$value" else label
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(shape)
            .border(2.dp, if (focused) colors.indigo else Color.Transparent, shape)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClickLabel = "打开$label",
                onClick = onClick,
            )
            .semantics(mergeDescendants = true) { contentDescription = description }
            .padding(horizontal = 6.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(if (focused) colors.indigoSoft else Color.Transparent),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (focused) colors.indigo else colors.inkMuted,
                modifier = Modifier.size(18.dp),
            )
        }
        Spacer(Modifier.width(8.dp))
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
                modifier = Modifier.widthIn(max = 260.dp),
            )
        }
        Spacer(Modifier.width(6.dp))
        Icon(
            imageVector = Icons.Outlined.KeyboardArrowRight,
            contentDescription = null,
            tint = colors.inkMuted,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun EditionNotice(modifier: Modifier = Modifier) {
    val colors = BaimiaoTheme.colors
    val preview = AppInfo.isPreview
    val shape = RoundedCornerShape(4.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (preview) colors.sealSoft else colors.paperRaised)
            .border(
                width = 0.6.dp,
                color = if (preview) colors.seal.copy(alpha = 0.35f) else colors.rule,
                shape = shape,
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Box(
            modifier = Modifier
                .padding(top = 5.dp)
                .size(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(if (preview) colors.seal else colors.indigo),
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = if (preview) ProfileStrings.PREVIEW_NOTICE_TITLE else ProfileStrings.RELEASE_NOTICE_TITLE,
                style = BaimiaoType.labelLarge,
                color = if (preview) colors.seal else colors.ink,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = if (preview) ProfileStrings.PREVIEW_NOTICE_BODY else ProfileStrings.RELEASE_NOTICE_BODY,
                style = BaimiaoType.bodySmall,
                color = if (preview) colors.ink else colors.inkMuted,
            )
        }
    }
}
