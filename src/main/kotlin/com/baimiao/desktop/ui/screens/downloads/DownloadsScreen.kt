package com.baimiao.desktop.ui.screens.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.baimiao.desktop.AppContainer
import com.baimiao.desktop.core.Formatters
import com.baimiao.desktop.core.model.Comic
import com.baimiao.desktop.core.model.SourceErrorMessages
import com.baimiao.desktop.data.download.DownloadState
import com.baimiao.desktop.data.download.DownloadTask
import com.baimiao.desktop.ui.components.BaimiaoConfirmDialog
import com.baimiao.desktop.ui.components.BaimiaoIconButton
import com.baimiao.desktop.ui.components.BaimiaoTextButton
import com.baimiao.desktop.ui.components.EmptyState
import com.baimiao.desktop.ui.components.Hairline
import com.baimiao.desktop.ui.components.InlineNotice
import com.baimiao.desktop.ui.components.LocalImageLoader
import com.baimiao.desktop.ui.components.MangaCover
import com.baimiao.desktop.ui.theme.BaimiaoColors
import com.baimiao.desktop.ui.theme.BaimiaoTheme
import com.baimiao.desktop.ui.theme.BaimiaoType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

private data class DownloadGroup(
    val sourceId: String,
    val comicId: String,
    val comicTitle: String,
    val coverUrl: String?,
    val tasks: List<DownloadTask>,
) {
    val totalBytes: Long get() = tasks.sumOf { it.bytesDownloaded }
    val newestAt: Long get() = tasks.maxOf { it.createdAt }
}

private object DownloadsStrings {
    const val title = "下载管理"
    const val subtitle = "离线内容仅保存在本机"
    const val concurrencyLabel = "并发数"
    const val concurrencyHint = "可在设置中调整"
    const val emptyTitle = "还没有下载"
    const val emptyMessage = "在作品详情里点下载，就能在没有网络的夜里继续阅读。下载内容只保存在本机。"
    const val goDiscover = "去发现"
    const val viewComic = "查看作品"
    const val untitled = "未命名作品"
    const val untitledChapter = "无标题章节"
    const val tip = "离线时已下载章节仍可阅读；暂停或未完成的下载会在关闭应用后保存，下次启动继续。"
    const val networkBlockedTitle = "当前网络按流量计费，已暂停领取新下载任务"
    const val networkBlockedDetail = "已开启“仅 Wi-Fi / 非计费网络下载”。请连接 Wi-Fi 或有线网络，或在设置中关闭该开关后继续；进行中的任务不受影响。"
    const val queuedPreparing = "正在准备页面清单…"
    const val preparingPrefix = "正在获取页面清单…"
    const val downloadFailed = "下载失败"
    const val deleteDialogTitle = "删除这一话的下载？"
    const val deleteConfirm = "删除"

    fun summary(chapters: Int, bytes: String, concurrency: Int) = "共 $chapters 话 · 已用 $bytes · 并发数 $concurrency"
    fun activeHint(active: Int) = "进行中 $active 话"
    fun groupMeta(chapters: Int, bytes: String) = "共 $chapters 话 · ${bytes}"
    fun queuedProgress(completed: Int, total: Int) = "排队中 · 已完成 $completed/$total 页"
    fun downloading(completed: Int, total: Int, size: String) = "正在下载 $completed/$total 页 · $size"
    fun preparingDownloading(size: String) = "$preparingPrefix · $size"
    fun paused(completed: Int, total: Int, size: String) = "已暂停 · 已验证 $completed/$total 页 · $size（继续时不会重复下载）"
    fun pausedWaiting(size: String) = "已暂停 · ${size}（继续时不会重复下载）"
    fun completed(pages: Int, size: String) = "已下载 · $pages 页 · $size"
    fun readAction(chapter: String) = "阅读 $chapter"
    fun pauseAction(chapter: String) = "暂停下载 $chapter"
    fun resumeAction(chapter: String) = "继续下载 $chapter"
    fun retryAction(chapter: String) = "重试下载 $chapter"
    fun deleteAction(chapter: String) = "删除 $chapter 的离线下载"
    fun deleteMessage(comic: String, chapter: String, size: String) =
        "将删除《$comic》「$chapter」的离线内容，释放 $size。"
    fun actionFailed(detail: String) = "下载操作失败：$detail"
}

private data class TaskStatus(
    val text: String,
    val color: Color,
    val progress: Float?,
    val progressColor: Color,
)

private fun resolveTaskStatus(task: DownloadTask, colors: BaimiaoColors): TaskStatus {
    val sizeText = Formatters.bytes(task.bytesDownloaded)
    val fraction = if (task.totalPages > 0) {
        Formatters.percent(task.completedPages, task.totalPages)
    } else {
        null
    }
    return when (task.state) {
        DownloadState.QUEUED -> TaskStatus(
            text = if (task.totalPages <= 0) {
                DownloadsStrings.queuedPreparing
            } else {
                DownloadsStrings.queuedProgress(task.completedPages, task.totalPages)
            },
            color = colors.inkMuted,
            progress = fraction,
            progressColor = colors.indigo,
        )
        DownloadState.DOWNLOADING -> TaskStatus(
            text = if (task.totalPages <= 0) {
                DownloadsStrings.preparingDownloading(sizeText)
            } else {
                DownloadsStrings.downloading(task.completedPages, task.totalPages, sizeText)
            },
            color = colors.inkMuted,
            progress = fraction,
            progressColor = colors.indigo,
        )
        DownloadState.PAUSED -> TaskStatus(
            text = if (task.totalPages <= 0) {
                DownloadsStrings.pausedWaiting(sizeText)
            } else {
                DownloadsStrings.paused(task.completedPages, task.totalPages, sizeText)
            },
            color = colors.inkMuted,
            progress = fraction,
            progressColor = colors.inkFaint,
        )
        DownloadState.FAILED -> TaskStatus(
            text = task.error?.takeIf { it.isNotBlank() } ?: DownloadsStrings.downloadFailed,
            color = colors.seal,
            progress = fraction,
            progressColor = colors.seal,
        )
        DownloadState.COMPLETED -> TaskStatus(
            text = DownloadsStrings.completed(task.totalPages, sizeText),
            color = colors.inkFaint,
            progress = null,
            progressColor = colors.indigo,
        )
    }
}

private fun groupDownloads(tasks: List<DownloadTask>): List<DownloadGroup> =
    tasks
        .groupBy { it.sourceId to it.comicId }
        .map { (key, list) ->
            DownloadGroup(
                sourceId = key.first,
                comicId = key.second,
                comicTitle = list.firstNotNullOfOrNull { task ->
                    task.comicTitle.takeIf { it.isNotBlank() }
                } ?: DownloadsStrings.untitled,
                coverUrl = list.firstNotNullOfOrNull { task ->
                    task.coverUrl?.takeIf { it.isNotBlank() }
                },
                tasks = list,
            )
        }
        .sortedByDescending { it.newestAt }

@Composable
fun DownloadsScreen(
    container: AppContainer,
    onOpenReader: (sourceId: String, mangaId: String, chapterId: String) -> Unit,
    onOpenComic: (Comic) -> Unit,
    onGoDiscover: () -> Unit,
    onMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BaimiaoTheme.colors
    val scope = rememberCoroutineScope()
    val tasks by container.downloadManager.tasks.collectAsState()
    val networkBlocked by container.downloadManager.networkBlocked.collectAsState()
    val settings by container.settingsStore.state.collectAsState()
    val latestOnMessage = rememberUpdatedState(onMessage)

    var busyIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var pendingDelete by remember { mutableStateOf<DownloadTask?>(null) }

    LaunchedEffect(Unit) {
        try {
            container.downloadManager.refresh()
        } catch (c: CancellationException) {
            throw c
        } catch (_: Throwable) {
        }
    }

    LaunchedEffect(Unit) {
        container.downloadManager.lastMessage.collect { message ->
            if (message != null && message.isNotBlank()) {
                container.downloadManager.clearMessage()
                latestOnMessage.value(message)
            }
        }
    }

    fun runTaskAction(taskId: Long, action: suspend () -> Unit) {
        if (taskId in busyIds) return
        busyIds = busyIds + taskId
        scope.launch {
            try {
                action()
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                latestOnMessage.value(DownloadsStrings.actionFailed(SourceErrorMessages.diskMessage(t)))
            } finally {
                busyIds = busyIds - taskId
            }
        }
    }

    val groups = remember(tasks) { groupDownloads(tasks) }
    val totalBytes = tasks.sumOf { it.bytesDownloaded }
    val activeCount = tasks.count {
        it.state == DownloadState.DOWNLOADING || it.state == DownloadState.QUEUED
    }

    CompositionLocalProvider(LocalImageLoader provides container.imageLoader) {
        Box(modifier.fillMaxSize().background(colors.paper)) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .widthIn(max = 940.dp)
                    .fillMaxWidth()
                    .fillMaxHeight(),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = DownloadsStrings.title,
                            style = BaimiaoType.displaySmall,
                            color = colors.ink,
                            modifier = Modifier.semantics { heading() },
                        )
                        Text(
                            text = DownloadsStrings.subtitle,
                            style = BaimiaoType.bodySmall,
                            color = colors.inkMuted,
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = "${DownloadsStrings.concurrencyLabel} ${settings.downloadConcurrency}",
                            style = BaimiaoType.labelMedium,
                            color = colors.inkMuted,
                        )
                        Text(
                            text = if (activeCount > 0) {
                                DownloadsStrings.activeHint(activeCount)
                            } else {
                                DownloadsStrings.concurrencyHint
                            },
                            style = BaimiaoType.labelSmall,
                            color = colors.inkFaint,
                        )
                    }
                }
                if (tasks.isNotEmpty()) {
                    Text(
                        text = DownloadsStrings.summary(
                            chapters = tasks.size,
                            bytes = Formatters.bytes(totalBytes),
                            concurrency = settings.downloadConcurrency,
                        ),
                        style = BaimiaoType.labelMedium,
                        color = colors.inkMuted,
                        modifier = Modifier.padding(start = 28.dp, end = 28.dp, bottom = 10.dp),
                    )
                }
                Hairline(Modifier.padding(horizontal = 28.dp))

                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    if (tasks.isEmpty()) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            EmptyState(
                                title = DownloadsStrings.emptyTitle,
                                message = DownloadsStrings.emptyMessage,
                                actionText = DownloadsStrings.goDiscover,
                                onAction = onGoDiscover,
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(start = 28.dp, end = 28.dp, top = 14.dp, bottom = 32.dp),
                        ) {
                            if (settings.wifiOnlyDownloads && networkBlocked) {
                                item(key = "downloads-network-blocked") {
                                    InlineNotice(
                                        message = "${DownloadsStrings.networkBlockedTitle}。${DownloadsStrings.networkBlockedDetail}",
                                        modifier = Modifier.padding(bottom = 4.dp),
                                    )
                                }
                            }
                            item(key = "downloads-tip") {
                                InlineNotice(
                                    message = DownloadsStrings.tip,
                                    modifier = Modifier.padding(bottom = 4.dp),
                                )
                            }
                            groups.forEach { group ->
                                item(key = "group:${group.sourceId}:${group.comicId}") {
                                    DownloadGroupHeader(
                                        group = group,
                                        onOpenComic = {
                                            onOpenComic(
                                                Comic(
                                                    sourceId = group.sourceId,
                                                    id = group.comicId,
                                                    title = group.comicTitle,
                                                    coverUrl = group.coverUrl,
                                                    originalLanguage = "zh",
                                                    availableLanguages = listOf("zh"),
                                                ),
                                            )
                                        },
                                    )
                                }
                                items(group.tasks, key = { "task:${it.id}" }) { task ->
                                    DownloadTaskRow(
                                        task = task,
                                        busy = task.id in busyIds,
                                        onRead = {
                                            onOpenReader(task.sourceId, task.comicId, task.chapterId)
                                        },
                                        onPause = {
                                            runTaskAction(task.id) { container.downloadManager.pause(task.id) }
                                        },
                                        onResume = {
                                            runTaskAction(task.id) { container.downloadManager.resume(task.id) }
                                        },
                                        onRetry = {
                                            runTaskAction(task.id) { container.downloadManager.retry(task.id) }
                                        },
                                        onDelete = {
                                            if (task.id !in busyIds) pendingDelete = task
                                        },
                                    )
                                }
                                item(key = "gap:${group.sourceId}:${group.comicId}") {
                                    Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 2.dp)) {
                                        Spacer(Modifier.height(6.dp))
                                        Hairline()
                                    }
                                }
                            }
                        }
                    }
                }
            }

            val deleteTarget = pendingDelete
            if (deleteTarget != null) {
                val chapter = Formatters.chapterLabel(deleteTarget.chapterTitle, deleteTarget.chapterNumber)
                    .ifBlank { DownloadsStrings.untitledChapter }
                val comicTitle = deleteTarget.comicTitle.ifBlank { DownloadsStrings.untitled }
                BaimiaoConfirmDialog(
                    title = DownloadsStrings.deleteDialogTitle,
                    message = DownloadsStrings.deleteMessage(
                        comic = comicTitle,
                        chapter = chapter,
                        size = Formatters.bytes(deleteTarget.bytesDownloaded),
                    ),
                    confirmText = DownloadsStrings.deleteConfirm,
                    dangerous = true,
                    onDismissRequest = { pendingDelete = null },
                    onConfirm = {
                        pendingDelete = null
                        runTaskAction(deleteTarget.id) { container.downloadManager.delete(deleteTarget.id) }
                    },
                )
            }
        }
    }
}

@Composable
private fun DownloadGroupHeader(
    group: DownloadGroup,
    onOpenComic: () -> Unit,
) {
    val colors = BaimiaoTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp, start = 2.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        MangaCover(
            title = group.comicTitle,
            coverUrl = group.coverUrl,
            modifier = Modifier.width(40.dp).height(60.dp),
            cornerRadius = 2.dp,
            contentDescription = "《${group.comicTitle}》封面",
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = group.comicTitle,
                style = BaimiaoType.titleMedium,
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = DownloadsStrings.groupMeta(group.tasks.size, Formatters.bytes(group.totalBytes)),
                style = BaimiaoType.labelSmall,
                color = colors.inkFaint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        BaimiaoTextButton(
            text = DownloadsStrings.viewComic,
            onClick = onOpenComic,
        )
    }
}

@Composable
private fun DownloadTaskRow(
    task: DownloadTask,
    busy: Boolean,
    onRead: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onRetry: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = BaimiaoTheme.colors
    val chapter = Formatters.chapterLabel(task.chapterTitle, task.chapterNumber)
        .ifBlank { DownloadsStrings.untitledChapter }
    val status = resolveTaskStatus(task, colors)

    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 2.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = chapter,
                style = BaimiaoType.bodyLarge,
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = status.text,
                style = BaimiaoType.labelSmall,
                color = status.color,
            )
            val fraction = status.progress
            if (fraction != null) {
                Spacer(Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.5.dp)
                        .clip(RoundedCornerShape(1.dp))
                        .background(colors.rule),
                ) {
                    if (fraction > 0f) {
                        Box(
                            Modifier
                                .fillMaxWidth(fraction)
                                .height(1.5.dp)
                                .background(status.progressColor),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.width(8.dp))
        when (task.state) {
            DownloadState.COMPLETED -> {
                BaimiaoIconButton(
                    icon = Icons.Outlined.PlayArrow,
                    contentDescription = DownloadsStrings.readAction(chapter),
                    onClick = onRead,
                    enabled = !busy,
                    tint = colors.indigo,
                )
                BaimiaoIconButton(
                    icon = Icons.Outlined.Delete,
                    contentDescription = DownloadsStrings.deleteAction(chapter),
                    onClick = onDelete,
                    enabled = !busy,
                    tint = colors.inkMuted,
                )
            }
            DownloadState.DOWNLOADING, DownloadState.QUEUED -> {
                BaimiaoIconButton(
                    icon = Icons.Outlined.Pause,
                    contentDescription = DownloadsStrings.pauseAction(chapter),
                    onClick = onPause,
                    enabled = !busy,
                    tint = colors.ink,
                )
                BaimiaoIconButton(
                    icon = Icons.Outlined.Delete,
                    contentDescription = DownloadsStrings.deleteAction(chapter),
                    onClick = onDelete,
                    enabled = !busy,
                    tint = colors.inkMuted,
                )
            }
            DownloadState.PAUSED -> {
                BaimiaoIconButton(
                    icon = Icons.Outlined.PlayArrow,
                    contentDescription = DownloadsStrings.resumeAction(chapter),
                    onClick = onResume,
                    enabled = !busy,
                    tint = colors.indigo,
                )
                BaimiaoIconButton(
                    icon = Icons.Outlined.Delete,
                    contentDescription = DownloadsStrings.deleteAction(chapter),
                    onClick = onDelete,
                    enabled = !busy,
                    tint = colors.inkMuted,
                )
            }
            DownloadState.FAILED -> {
                BaimiaoIconButton(
                    icon = Icons.Outlined.Refresh,
                    contentDescription = DownloadsStrings.retryAction(chapter),
                    onClick = onRetry,
                    enabled = !busy,
                    tint = colors.seal,
                )
                BaimiaoIconButton(
                    icon = Icons.Outlined.Delete,
                    contentDescription = DownloadsStrings.deleteAction(chapter),
                    onClick = onDelete,
                    enabled = !busy,
                    tint = colors.inkMuted,
                )
            }
        }
    }
}
