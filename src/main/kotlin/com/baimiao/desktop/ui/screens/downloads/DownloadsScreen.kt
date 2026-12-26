package com.baimiao.desktop.ui.screens.downloads

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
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
import androidx.compose.ui.graphics.vector.ImageVector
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
import com.baimiao.desktop.core.model.Comic
import com.baimiao.desktop.core.model.SourceErrorMessages
import com.baimiao.desktop.data.download.DownloadState
import com.baimiao.desktop.data.download.DownloadTask
import com.baimiao.desktop.ui.components.BaimiaoButton
import com.baimiao.desktop.ui.components.BaimiaoConfirmDialog
import com.baimiao.desktop.ui.components.BaimiaoScrollableLazyColumn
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
    const val emptyTitle = "还没有下载"
    const val emptyMessage = "在作品详情里下载章节，离线时也能继续阅读。"
    const val goDiscover = "去发现"
    const val viewComic = "查看作品"
    const val untitled = "未命名作品"
    const val untitledChapter = "无标题章节"
    const val networkBlockedTitle = "当前网络按流量计费，已暂停领取新下载任务"
    const val networkBlockedDetail = "已开启“仅 Wi-Fi / 非计费网络下载”。请连接 Wi-Fi 或有线网络，或在设置中关闭该开关；进行中的任务不受影响。"
    const val queuedPreparing = "排队中…"
    const val preparingPrefix = "正在下载"
    const val downloadFailed = "下载失败"
    const val deleteDialogTitle = "删除这一话的下载？"
    const val deleteConfirm = "删除"
    const val readLabel = "阅读"
    const val pauseLabel = "暂停"
    const val resumeLabel = "继续"
    const val retryLabel = "重试"
    const val deleteLabel = "删除"

    fun summary(chapters: Int, bytes: String) = "共 $chapters 话 · 已用 $bytes"
    fun activeHint(active: Int) = "进行中 $active 话"
    fun concurrencyValue(count: Int) = "并发 $count"
    fun groupMeta(chapters: Int, bytes: String) = "共 $chapters 话 · $bytes"
    fun queuedProgress(completed: Int, total: Int) = "排队中 · $completed/$total 页"
    fun downloading(completed: Int, total: Int, size: String) = "正在下载 $completed/$total 页 · $size"
    fun preparingDownloading(size: String) = "$preparingPrefix · $size"
    fun paused(completed: Int, total: Int, size: String) = "已暂停 · $completed/$total 页 · $size"
    fun pausedWaiting(size: String) = "已暂停 · $size"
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
            color = colors.inkMuted,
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
    val listState = rememberLazyListState()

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
        Box(modifier.fillMaxSize().background(colors.paper).testTag("downloads_screen")) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .widthIn(max = 1120.dp)
                    .fillMaxWidth()
                    .fillMaxHeight(),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = DownloadsStrings.title,
                        style = BaimiaoType.displaySmall,
                        color = colors.ink,
                        modifier = Modifier.semantics { heading() },
                    )
                    if (tasks.isNotEmpty()) {
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = DownloadsStrings.summary(tasks.size, Formatters.bytes(totalBytes)),
                            style = BaimiaoType.labelMedium,
                            color = colors.inkMuted,
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    if (tasks.isNotEmpty()) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (activeCount > 0) {
                                Text(
                                    text = DownloadsStrings.activeHint(activeCount),
                                    style = BaimiaoType.bodySmall,
                                    color = colors.indigo,
                                )
                            }
                            Text(
                                text = DownloadsStrings.concurrencyValue(settings.downloadConcurrency),
                                style = BaimiaoType.labelMedium,
                                color = colors.inkFaint,
                            )
                        }
                    }
                }
                Hairline(Modifier.padding(horizontal = 32.dp))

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
                        BaimiaoScrollableLazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(start = 32.dp, end = 32.dp, top = 16.dp, bottom = 36.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            if (settings.wifiOnlyDownloads && networkBlocked) {
                                item(key = "downloads-network-blocked") {
                                    InlineNotice(
                                        message = "${DownloadsStrings.networkBlockedTitle}。${DownloadsStrings.networkBlockedDetail}",
                                    )
                                }
                            }
                            groups.forEach { group ->
                                item(key = "group:${group.sourceId}:${group.comicId}") {
                                    DownloadGroupCard(
                                        group = group,
                                        busyIds = busyIds,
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
                                        onRead = { task ->
                                            onOpenReader(task.sourceId, task.comicId, task.chapterId)
                                        },
                                        onPause = { task ->
                                            runTaskAction(task.id) { container.downloadManager.pause(task.id) }
                                        },
                                        onResume = { task ->
                                            runTaskAction(task.id) { container.downloadManager.resume(task.id) }
                                        },
                                        onRetry = { task ->
                                            runTaskAction(task.id) { container.downloadManager.retry(task.id) }
                                        },
                                        onDelete = { task ->
                                            if (task.id !in busyIds) pendingDelete = task
                                        },
                                    )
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
private fun DownloadGroupCard(
    group: DownloadGroup,
    busyIds: Set<Long>,
    onOpenComic: () -> Unit,
    onRead: (DownloadTask) -> Unit,
    onPause: (DownloadTask) -> Unit,
    onResume: (DownloadTask) -> Unit,
    onRetry: (DownloadTask) -> Unit,
    onDelete: (DownloadTask) -> Unit,
) {
    val colors = BaimiaoTheme.colors
    val shape = RoundedCornerShape(6.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.paperRaised)
            .border(0.6.dp, colors.rule, shape),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.paper)
                .padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MangaCover(
                title = group.comicTitle,
                coverUrl = group.coverUrl,
                modifier = Modifier.width(38.dp).height(52.dp),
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
                    style = BaimiaoType.labelMedium,
                    color = colors.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(12.dp))
            BaimiaoButton(
                text = DownloadsStrings.viewComic,
                onClick = onOpenComic,
                primary = false,
                minHeight = 36.dp,
            )
        }
        Hairline()
        group.tasks.forEachIndexed { index, task ->
            DownloadTaskRow(
                task = task,
                busy = task.id in busyIds,
                onRead = { onRead(task) },
                onPause = { onPause(task) },
                onResume = { onResume(task) },
                onRetry = { onRetry(task) },
                onDelete = { onDelete(task) },
            )
            if (index < group.tasks.lastIndex) {
                Hairline(Modifier.padding(horizontal = 14.dp))
            }
        }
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
        modifier = Modifier.fillMaxWidth().heightIn(min = 62.dp).padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = chapter,
                style = BaimiaoType.titleSmall,
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = status.text,
                style = BaimiaoType.labelMedium,
                color = status.color,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val fraction = status.progress
            if (fraction != null) {
                Spacer(Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(colors.rule),
                ) {
                    if (fraction > 0f) {
                        Box(
                            Modifier
                                .fillMaxWidth(fraction)
                                .height(3.dp)
                                .background(status.progressColor),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.width(16.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            when (task.state) {
                DownloadState.COMPLETED -> {
                    DownloadActionButton(
                        icon = Icons.Outlined.PlayArrow,
                        label = DownloadsStrings.readLabel,
                        contentDescription = DownloadsStrings.readAction(chapter),
                        onClick = onRead,
                        enabled = !busy,
                        accent = true,
                    )
                    DownloadActionButton(
                        icon = Icons.Outlined.Delete,
                        label = DownloadsStrings.deleteLabel,
                        contentDescription = DownloadsStrings.deleteAction(chapter),
                        onClick = onDelete,
                        enabled = !busy,
                        accent = false,
                    )
                }
                DownloadState.DOWNLOADING, DownloadState.QUEUED -> {
                    DownloadActionButton(
                        icon = Icons.Outlined.Pause,
                        label = DownloadsStrings.pauseLabel,
                        contentDescription = DownloadsStrings.pauseAction(chapter),
                        onClick = onPause,
                        enabled = !busy,
                        accent = false,
                    )
                    DownloadActionButton(
                        icon = Icons.Outlined.Delete,
                        label = DownloadsStrings.deleteLabel,
                        contentDescription = DownloadsStrings.deleteAction(chapter),
                        onClick = onDelete,
                        enabled = !busy,
                        accent = false,
                    )
                }
                DownloadState.PAUSED -> {
                    DownloadActionButton(
                        icon = Icons.Outlined.PlayArrow,
                        label = DownloadsStrings.resumeLabel,
                        contentDescription = DownloadsStrings.resumeAction(chapter),
                        onClick = onResume,
                        enabled = !busy,
                        accent = true,
                    )
                    DownloadActionButton(
                        icon = Icons.Outlined.Delete,
                        label = DownloadsStrings.deleteLabel,
                        contentDescription = DownloadsStrings.deleteAction(chapter),
                        onClick = onDelete,
                        enabled = !busy,
                        accent = false,
                    )
                }
                DownloadState.FAILED -> {
                    DownloadActionButton(
                        icon = Icons.Outlined.Refresh,
                        label = DownloadsStrings.retryLabel,
                        contentDescription = DownloadsStrings.retryAction(chapter),
                        onClick = onRetry,
                        enabled = !busy,
                        accent = true,
                        danger = true,
                    )
                    DownloadActionButton(
                        icon = Icons.Outlined.Delete,
                        label = DownloadsStrings.deleteLabel,
                        contentDescription = DownloadsStrings.deleteAction(chapter),
                        onClick = onDelete,
                        enabled = !busy,
                        accent = false,
                    )
                }
            }
        }
    }
}

@Composable
private fun DownloadActionButton(
    icon: ImageVector,
    label: String,
    contentDescription: String,
    onClick: () -> Unit,
    enabled: Boolean,
    accent: Boolean,
    danger: Boolean = false,
) {
    val colors = BaimiaoTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(4.dp)
    val tint = when {
        !enabled -> colors.inkFaint.copy(alpha = 0.45f)
        danger -> colors.seal
        accent -> colors.indigo
        hovered || focused -> colors.ink
        else -> colors.inkMuted
    }
    val background = when {
        !enabled -> Color.Transparent
        hovered -> if (danger) colors.sealSoft else colors.indigoSoft
        else -> Color.Transparent
    }
    Row(
        modifier = Modifier
            .heightIn(min = 34.dp)
            .clip(shape)
            .background(background)
            .border(
                width = if (focused && enabled) 2.dp else 0.dp,
                color = if (focused && enabled) colors.indigo else Color.Transparent,
                shape = shape,
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClickLabel = contentDescription,
                onClick = onClick,
            )
            .then(if (enabled) Modifier.pointerHoverIcon(PointerIcon.Hand) else Modifier)
            .semantics { this.contentDescription = contentDescription }
            .padding(horizontal = 9.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(5.dp))
        Text(
            text = label,
            style = BaimiaoType.labelMedium,
            color = tint,
            maxLines = 1,
        )
    }
}
