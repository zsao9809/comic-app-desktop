package com.baimiao.desktop.ui.screens.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.DownloadDone
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.baimiao.desktop.core.model.Chapter
import com.baimiao.desktop.data.db.ChapterProgress
import com.baimiao.desktop.data.download.DownloadState
import com.baimiao.desktop.data.download.DownloadTask
import com.baimiao.desktop.ui.components.BaimiaoIconButton
import com.baimiao.desktop.ui.components.Hairline
import com.baimiao.desktop.ui.theme.BaimiaoTheme
import com.baimiao.desktop.ui.theme.BaimiaoType

/**
 * 详情页章节行：已读指示（朱砂圆点 + 对勾 / 空心圆环）、章节标题与元信息、标已读/未读、下载动作。
 * 行本身可点击打开阅读器；右侧两个图标按钮各自独立响应，不会触发行点击。
 * 批量选择模式下左侧改为选择框，点击行切换选中而不打开阅读器，并隐藏单章动作。
 */
@Composable
internal fun DetailChapterRow(
    chapter: Chapter,
    read: Boolean,
    progress: ChapterProgress?,
    task: DownloadTask?,
    canDownload: Boolean,
    onOpen: () -> Unit,
    onToggleRead: () -> Unit,
    onEnqueue: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onRetry: () -> Unit,
    onCompletedClick: () -> Unit,
    modifier: Modifier = Modifier,
    selectionMode: Boolean = false,
    selected: Boolean = false,
    onToggleSelected: () -> Unit = {},
) {
    val colors = BaimiaoTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(4.dp)
    val readable = chapter.isReadable
    val meta = remember(chapter.isReadable, chapter.pageCount, progress?.pageIndex, progress?.pageCount, progress?.isRead, task?.state, task?.completedPages, task?.totalPages) {
        chapterMeta(chapter, progress, task)
    }
    val rowBackground = when {
        selectionMode && selected -> colors.indigoSoft.copy(alpha = 0.65f)
        focused && (readable || selectionMode) -> colors.indigoSoft
        else -> Color.Transparent
    }
    val rowModifier = modifier
        .fillMaxWidth()
        .heightIn(min = 54.dp)
        .clip(shape)
        .background(rowBackground)
        .border(
            width = if (focused && (readable || selectionMode)) 1.6.dp else 0.dp,
            color = if (focused && (readable || selectionMode)) colors.indigo else Color.Transparent,
            shape = shape,
        )
        .then(
            when {
                selectionMode && readable -> Modifier.toggleable(
                    value = selected,
                    interactionSource = interaction,
                    indication = null,
                    role = Role.Checkbox,
                    onValueChange = { onToggleSelected() },
                )
                selectionMode -> Modifier
                readable -> Modifier.clickable(
                    interactionSource = interaction,
                    indication = null,
                    role = Role.Button,
                    onClickLabel = DetailChapterStrings.openLabel(chapter.displayTitle),
                    onClick = onOpen,
                )
                else -> Modifier
            },
        )
        .semantics {
            if (selectionMode) {
                stateDescription = when {
                    !readable -> DetailChapterStrings.EXTERNAL_CHAPTER
                    selected -> DetailChapterStrings.SELECTED
                    else -> DetailChapterStrings.NOT_SELECTED
                }
            } else {
                stateDescription = if (read) DetailChapterStrings.READ else DetailChapterStrings.UNREAD
            }
        }

    Column(rowModifier) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 2.dp, end = 2.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (selectionMode) {
                SelectionIndicator(
                    selected = selected,
                    enabled = readable,
                    contentDescription = if (selected) {
                        DetailChapterStrings.deselectLabel(chapter.displayTitle)
                    } else {
                        DetailChapterStrings.selectLabel(chapter.displayTitle)
                    },
                )
            } else {
                ReadIndicator(read = read)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = chapter.displayTitle,
                    style = BaimiaoType.bodyLarge,
                    color = when {
                        !readable -> colors.inkFaint
                        read -> colors.inkMuted
                        else -> colors.ink
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (meta.isNotEmpty()) {
                    Text(
                        text = meta,
                        style = BaimiaoType.labelSmall,
                        color = if (task?.state == DownloadState.FAILED) colors.seal else colors.inkFaint,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
            if (!selectionMode) {
                Spacer(Modifier.width(4.dp))
                BaimiaoIconButton(
                    icon = if (read) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
                    contentDescription = if (read) DetailChapterStrings.MARK_UNREAD else DetailChapterStrings.MARK_READ,
                    onClick = onToggleRead,
                    tint = if (read) colors.seal else colors.inkMuted,
                    size = 40.dp,
                    iconSize = 20.dp,
                )
                DownloadAction(
                    chapter = chapter,
                    task = task,
                    canDownload = canDownload,
                    onEnqueue = onEnqueue,
                    onPause = onPause,
                    onResume = onResume,
                    onRetry = onRetry,
                    onCompletedClick = onCompletedClick,
                )
            }
        }
        Hairline(
            modifier = Modifier.padding(start = 2.dp, end = 2.dp),
            color = colors.rule.copy(alpha = 0.55f),
        )
    }
}

@Composable
private fun SelectionIndicator(
    selected: Boolean,
    enabled: Boolean,
    contentDescription: String,
) {
    val colors = BaimiaoTheme.colors
    val shape = RoundedCornerShape(3.dp)
    Box(
        modifier = Modifier
            .size(24.dp)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(18.dp)
                .clip(shape)
                .background(if (selected) colors.indigo else Color.Transparent)
                .border(
                    width = 1.2.dp,
                    color = when {
                        selected -> colors.indigo
                        enabled -> colors.inkMuted
                        else -> colors.inkFaint.copy(alpha = 0.5f)
                    },
                    shape = shape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Icon(
                    imageVector = Icons.Outlined.Check,
                    contentDescription = null,
                    tint = colors.onIndigo,
                    modifier = Modifier.size(13.dp),
                )
            }
        }
    }
}

@Composable
private fun ReadIndicator(read: Boolean) {
    val colors = BaimiaoTheme.colors
    Box(
        modifier = Modifier
            .size(24.dp)
            .semantics { contentDescription = if (read) DetailChapterStrings.READ else DetailChapterStrings.UNREAD },
        contentAlignment = Alignment.Center,
    ) {
        if (read) {
            Box(
                modifier = Modifier.size(20.dp).clip(CircleShape).background(colors.seal),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.Check,
                    contentDescription = null,
                    tint = colors.onIndigo,
                    modifier = Modifier.size(13.dp),
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .border(0.8.dp, colors.inkFaint, CircleShape),
            )
        }
    }
}

@Composable
private fun DownloadAction(
    chapter: Chapter,
    task: DownloadTask?,
    canDownload: Boolean,
    onEnqueue: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onRetry: () -> Unit,
    onCompletedClick: () -> Unit,
) {
    val colors = BaimiaoTheme.colors
    if (task == null) {
        if (canDownload && chapter.isReadable) {
            BaimiaoIconButton(
                icon = Icons.Outlined.Download,
                contentDescription = DetailChapterStrings.downloadChapter(chapter.displayTitle),
                onClick = onEnqueue,
                tint = colors.inkMuted,
                size = 40.dp,
                iconSize = 20.dp,
            )
        }
        return
    }
    when (task.state) {
        DownloadState.QUEUED, DownloadState.DOWNLOADING -> BaimiaoIconButton(
            icon = Icons.Outlined.Pause,
            contentDescription = DetailChapterStrings.PAUSE_DOWNLOAD,
            onClick = onPause,
            tint = colors.indigo,
            size = 40.dp,
            iconSize = 20.dp,
        )
        DownloadState.PAUSED -> BaimiaoIconButton(
            icon = Icons.Outlined.PlayArrow,
            contentDescription = DetailChapterStrings.RESUME_DOWNLOAD,
            onClick = onResume,
            tint = colors.indigo,
            size = 40.dp,
            iconSize = 20.dp,
        )
        DownloadState.FAILED -> BaimiaoIconButton(
            icon = Icons.Outlined.Refresh,
            contentDescription = DetailChapterStrings.retryDownload(task.error),
            onClick = onRetry,
            tint = colors.seal,
            size = 40.dp,
            iconSize = 20.dp,
        )
        DownloadState.COMPLETED -> BaimiaoIconButton(
            icon = Icons.Outlined.DownloadDone,
            contentDescription = DetailChapterStrings.downloadedChapter(chapter.displayTitle),
            onClick = onCompletedClick,
            tint = colors.indigo,
            size = 40.dp,
            iconSize = 20.dp,
        )
    }
}

private fun chapterMeta(chapter: Chapter, progress: ChapterProgress?, task: DownloadTask?): String {
    val parts = ArrayList<String>(4)
    if (!chapter.isReadable) parts += DetailChapterStrings.EXTERNAL_CHAPTER
    if (chapter.pageCount > 0) parts += DetailChapterStrings.pages(chapter.pageCount)
    if (progress != null && progress.pageCount > 0 && !progress.isRead && progress.pageIndex < progress.pageCount - 1) {
        parts += DetailChapterStrings.readingProgress(progress.pageIndex + 1, progress.pageCount)
    }
    if (task != null) {
        when (task.state) {
            DownloadState.QUEUED -> parts += DetailChapterStrings.DOWNLOAD_QUEUED
            DownloadState.DOWNLOADING -> parts += if (task.totalPages > 0) {
                DetailChapterStrings.downloading(task.completedPages, task.totalPages)
            } else {
                DetailChapterStrings.DOWNLOADING_SHORT
            }
            DownloadState.PAUSED -> parts += if (task.totalPages > 0) {
                DetailChapterStrings.paused(task.completedPages, task.totalPages)
            } else {
                DetailChapterStrings.PAUSED_SHORT
            }
            DownloadState.FAILED -> parts += DetailChapterStrings.DOWNLOAD_FAILED
            DownloadState.COMPLETED -> parts += DetailChapterStrings.DOWNLOADED
        }
    }
    return parts.joinToString(" · ")
}

private object DetailChapterStrings {
    const val READ = "已读"
    const val UNREAD = "未读"
    const val SELECTED = "已选中"
    const val NOT_SELECTED = "未选中"
    const val MARK_READ = "标记为已读"
    const val MARK_UNREAD = "标记为未读"
    const val PAUSE_DOWNLOAD = "暂停下载"
    const val RESUME_DOWNLOAD = "继续下载"
    const val EXTERNAL_CHAPTER = "外部章节"
    const val DOWNLOAD_QUEUED = "排队中"
    const val DOWNLOADING_SHORT = "下载中"
    const val PAUSED_SHORT = "已暂停"
    const val DOWNLOAD_FAILED = "下载失败，可重试"
    const val DOWNLOADED = "已下载"

    fun openLabel(title: String) = "阅读 $title"
    fun selectLabel(title: String) = "选择 $title"
    fun deselectLabel(title: String) = "取消选择 $title"
    fun pages(count: Int) = "$count 页"
    fun readingProgress(current: Int, total: Int) = "读到 $current/$total 页"
    fun downloading(completed: Int, total: Int) = "下载中 $completed/$total"
    fun paused(completed: Int, total: Int) = "已暂停 $completed/$total"
    fun downloadChapter(title: String) = "下载 $title"
    fun downloadedChapter(title: String) = "已下载 $title"
    fun retryDownload(error: String?): String =
        "重试下载：${error?.trim()?.takeIf { it.isNotEmpty() } ?: "下载失败"}"
}
