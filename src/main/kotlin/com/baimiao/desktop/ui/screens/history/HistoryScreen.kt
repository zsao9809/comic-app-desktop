package com.baimiao.desktop.ui.screens.history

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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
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
import com.baimiao.desktop.data.db.HistoryItem
import com.baimiao.desktop.ui.components.BaimiaoButton
import com.baimiao.desktop.ui.components.BaimiaoConfirmDialog
import com.baimiao.desktop.ui.components.BaimiaoScrollableLazyColumn
import com.baimiao.desktop.ui.components.EmptyState
import com.baimiao.desktop.ui.components.ErrorState
import com.baimiao.desktop.ui.components.Hairline
import com.baimiao.desktop.ui.components.InlineLoading
import com.baimiao.desktop.ui.components.InlineNotice
import com.baimiao.desktop.ui.components.LocalImageLoader
import com.baimiao.desktop.ui.components.MangaCover
import com.baimiao.desktop.ui.components.NoticeTone
import com.baimiao.desktop.ui.theme.BaimiaoTheme
import com.baimiao.desktop.ui.theme.BaimiaoType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private object HistoryStrings {
    const val title = "阅读记录"
    const val loading = "正在加载阅读记录…"
    const val clearAll = "清除全部"
    const val retry = "重试"
    const val emptyTitle = "还没有阅读记录"
    const val emptyMessage = "读过的章节会自动记录在这里，方便随时继续阅读。"
    const val goDiscover = "去发现"
    const val untitled = "未命名作品"
    const val clearConfirm = "清除"
    const val clearOneTitle = "清除历史与进度？"
    const val clearAllTitle = "清除所有阅读记录？"
    const val clearAllMessage = "阅读进度和已读标记都会被删除，书架里的收藏不会受影响。"
    const val clearedAll = "已清除阅读记录与进度"
    const val noPageRecorded = "尚未记录页码"
    const val untitledChapter = "无标题章节"
    const val actionDetail = "详情"
    const val actionHide = "隐藏"
    const val actionClear = "清除"

    fun countLine(count: Int) = "共 $count 条"
    fun clearOneMessage(title: String) =
        "将删除《$title》的全部阅读进度与已读标记，并从历史中移除。书架收藏和已下载内容不会受影响，此操作无法撤销。"
    fun hidden(title: String) = "已隐藏《$title》的历史，阅读进度已保留"
    fun clearedOne(title: String) = "已清除《$title》的历史与进度"
    fun actionFailed(detail: String) = "操作失败：$detail"
}

@Composable
fun HistoryScreen(
    container: AppContainer,
    onOpenComic: (Comic) -> Unit,
    onOpenReader: (sourceId: String, mangaId: String, chapterId: String) -> Unit,
    onGoDiscover: () -> Unit,
    onMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BaimiaoTheme.colors
    val scope = rememberCoroutineScope()
    val latestOnMessage = rememberUpdatedState(onMessage)

    var history by remember { mutableStateOf<List<HistoryItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var reloadTick by remember { mutableStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var clearAllOpen by remember { mutableStateOf(false) }
    var clearTarget by remember { mutableStateOf<HistoryItem?>(null) }
    val listState = rememberLazyListState()

    LaunchedEffect(reloadTick) {
        loading = true
        loadError = null
        try {
            history = container.library.listHistory()
            loading = false
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            loadError = SourceErrorMessages.diskMessage(t)
            loading = false
        }
    }

    fun hideItem(item: HistoryItem) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                container.library.hideHistory(item.sourceId, item.mangaId)
                history = history.filterNot { it.sourceId == item.sourceId && it.mangaId == item.mangaId }
                reloadTick += 1
                latestOnMessage.value(HistoryStrings.hidden(item.comicTitle.ifBlank { HistoryStrings.untitled }))
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                latestOnMessage.value(HistoryStrings.actionFailed(SourceErrorMessages.diskMessage(t)))
            } finally {
                busy = false
            }
        }
    }

    fun clearItem(item: HistoryItem) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                container.library.removeHistoryAndProgress(item.sourceId, item.mangaId)
                history = history.filterNot { it.sourceId == item.sourceId && it.mangaId == item.mangaId }
                reloadTick += 1
                latestOnMessage.value(HistoryStrings.clearedOne(item.comicTitle.ifBlank { HistoryStrings.untitled }))
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                latestOnMessage.value(HistoryStrings.actionFailed(SourceErrorMessages.diskMessage(t)))
            } finally {
                busy = false
            }
        }
    }

    fun clearAll() {
        if (busy) return
        busy = true
        scope.launch {
            try {
                container.library.clearHistoryAndProgress()
                history = emptyList()
                reloadTick += 1
                latestOnMessage.value(HistoryStrings.clearedAll)
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                latestOnMessage.value(HistoryStrings.actionFailed(SourceErrorMessages.diskMessage(t)))
            } finally {
                busy = false
            }
        }
    }

    CompositionLocalProvider(LocalImageLoader provides container.imageLoader) {
        Box(modifier.fillMaxSize().background(colors.paper).testTag("history_screen")) {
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
                        text = HistoryStrings.title,
                        style = BaimiaoType.displaySmall,
                        color = colors.ink,
                        modifier = Modifier.semantics { heading() },
                    )
                    if (history.isNotEmpty()) {
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = HistoryStrings.countLine(history.size),
                            style = BaimiaoType.labelMedium,
                            color = colors.inkMuted,
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    if (history.isNotEmpty()) {
                        BaimiaoButton(
                            text = HistoryStrings.clearAll,
                            onClick = { if (!busy) clearAllOpen = true },
                            enabled = !busy,
                            primary = false,
                            minHeight = 38.dp,
                        )
                    }
                }
                Hairline(Modifier.padding(horizontal = 32.dp))

                val currentError = loadError
                if (currentError != null && history.isNotEmpty()) {
                    InlineNotice(
                        message = currentError,
                        modifier = Modifier.padding(horizontal = 32.dp, vertical = 8.dp),
                        actionText = HistoryStrings.retry,
                        onAction = { reloadTick += 1 },
                        tone = NoticeTone.ERROR,
                    )
                }

                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    when {
                        loading && history.isEmpty() && currentError == null -> {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                InlineLoading(text = HistoryStrings.loading)
                            }
                        }
                        currentError != null && history.isEmpty() -> {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                ErrorState(
                                    message = currentError,
                                    onRetry = { reloadTick += 1 },
                                )
                            }
                        }
                        history.isEmpty() -> {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                EmptyState(
                                    title = HistoryStrings.emptyTitle,
                                    message = HistoryStrings.emptyMessage,
                                    actionText = HistoryStrings.goDiscover,
                                    onAction = onGoDiscover,
                                )
                            }
                        }
                        else -> {
                            val groups = history.groupBy { Formatters.dayGroup(it.updatedAt) }
                            BaimiaoScrollableLazyColumn(
                                state = listState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(start = 32.dp, end = 32.dp, top = 4.dp, bottom = 36.dp),
                            ) {
                                groups.forEach { (day, dayItems) ->
                                    item(key = "day:$day") {
                                        Text(
                                            text = day,
                                            style = BaimiaoType.titleSmall,
                                            color = colors.inkMuted,
                                            modifier = Modifier
                                                .padding(start = 10.dp, top = 18.dp, bottom = 8.dp)
                                                .semantics { heading() },
                                        )
                                    }
                                    items(dayItems, key = { "${it.sourceId}:${it.mangaId}" }) { item ->
                                        HistoryRow(
                                            item = item,
                                            enabled = !busy,
                                            onOpen = { onOpenReader(item.sourceId, item.mangaId, item.chapterId) },
                                            onDetail = { onOpenComic(item.comic) },
                                            onHide = { hideItem(item) },
                                            onDelete = { if (!busy) clearTarget = item },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            val singleTarget = clearTarget
            if (singleTarget != null) {
                BaimiaoConfirmDialog(
                    title = HistoryStrings.clearOneTitle,
                    message = HistoryStrings.clearOneMessage(
                        singleTarget.comicTitle.ifBlank { HistoryStrings.untitled },
                    ),
                    confirmText = HistoryStrings.clearConfirm,
                    dangerous = true,
                    onDismissRequest = { if (!busy) clearTarget = null },
                    onConfirm = {
                        if (!busy) {
                            clearTarget = null
                            clearItem(singleTarget)
                        }
                    },
                )
            }
            if (clearAllOpen) {
                BaimiaoConfirmDialog(
                    title = HistoryStrings.clearAllTitle,
                    message = HistoryStrings.clearAllMessage,
                    confirmText = HistoryStrings.clearConfirm,
                    dangerous = true,
                    onDismissRequest = { if (!busy) clearAllOpen = false },
                    onConfirm = {
                        if (!busy) {
                            clearAllOpen = false
                            clearAll()
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun HistoryRow(
    item: HistoryItem,
    enabled: Boolean,
    onOpen: () -> Unit,
    onDetail: () -> Unit,
    onHide: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = BaimiaoTheme.colors
    val title = item.comicTitle.ifBlank { HistoryStrings.untitled }
    val chapter = Formatters.chapterLabel(item.chapterTitle, item.chapterNumber).ifBlank { HistoryStrings.untitledChapter }
    val pageSummary = if (item.pageCount > 0) {
        Formatters.pageLabel(item.pageIndex, item.pageCount)
    } else {
        HistoryStrings.noPageRecorded
    }
    // The day-group heading already shows 今天/昨天/date, so rows only add the clock visually.
    val progress = "$pageSummary · ${Formatters.historyClockTime(item.updatedAt)}"
    // Keep the full relative day in the accessibility label for standalone row focus.
    val description = "《$title》，$chapter，$pageSummary，${Formatters.dateTimeCn(item.updatedAt)}，点击继续阅读"
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(4.dp)

    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 68.dp)
                .clip(shape)
                .background(if (hovered && enabled) colors.paperRaised else Color.Transparent)
                .border(
                    width = if (focused && enabled) 2.dp else 0.dp,
                    color = if (focused && enabled) colors.indigo else Color.Transparent,
                    shape = shape,
                )
                .clickable(
                    interactionSource = interaction,
                    indication = null,
                    enabled = enabled,
                    onClickLabel = "继续阅读《$title》",
                    role = Role.Button,
                    onClick = onOpen,
                )
                .then(if (enabled) Modifier.pointerHoverIcon(PointerIcon.Hand) else Modifier)
                .padding(horizontal = 10.dp, vertical = 8.dp)
                .semantics { contentDescription = description },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MangaCover(
                title = title,
                coverUrl = item.comicCoverUrl,
                modifier = Modifier.width(44.dp).height(60.dp),
                cornerRadius = 2.dp,
                contentDescription = "《$title》封面",
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = BaimiaoType.titleMedium,
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = chapter,
                    style = BaimiaoType.bodySmall,
                    color = colors.inkMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = progress,
                    style = BaimiaoType.labelMedium,
                    color = colors.inkFaint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(12.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HistoryActionButton(
                    icon = Icons.Outlined.Info,
                    label = HistoryStrings.actionDetail,
                    contentDescription = "查看《$title》详情",
                    onClick = onDetail,
                    enabled = enabled,
                    danger = false,
                )
                HistoryActionButton(
                    icon = Icons.Outlined.VisibilityOff,
                    label = HistoryStrings.actionHide,
                    contentDescription = "仅从历史隐藏《$title》（保留进度）",
                    onClick = onHide,
                    enabled = enabled,
                    danger = false,
                )
                HistoryActionButton(
                    icon = Icons.Outlined.Delete,
                    label = HistoryStrings.actionClear,
                    contentDescription = "清除《$title》的历史与进度",
                    onClick = onDelete,
                    enabled = enabled,
                    danger = true,
                )
            }
        }
        Hairline(Modifier.padding(horizontal = 10.dp))
    }
}

@Composable
private fun HistoryActionButton(
    icon: ImageVector,
    label: String,
    contentDescription: String,
    onClick: () -> Unit,
    enabled: Boolean,
    danger: Boolean,
) {
    val colors = BaimiaoTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(4.dp)
    val tint = when {
        !enabled -> colors.inkFaint.copy(alpha = 0.45f)
        danger -> colors.seal
        hovered || focused -> colors.indigo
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
