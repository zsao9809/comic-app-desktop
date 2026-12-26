package com.baimiao.desktop.ui.screens.library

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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Refresh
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
import com.baimiao.desktop.core.model.ChapterOrdering
import com.baimiao.desktop.core.model.Comic
import com.baimiao.desktop.core.model.MangaKey
import com.baimiao.desktop.core.model.SourceErrorMessages
import com.baimiao.desktop.data.db.BookshelfFilter
import com.baimiao.desktop.data.db.BookshelfItem
import com.baimiao.desktop.data.db.BookshelfSort
import com.baimiao.desktop.ui.components.BaimiaoButton
import com.baimiao.desktop.ui.components.BaimiaoChoiceChip
import com.baimiao.desktop.ui.components.BaimiaoConfirmDialog
import com.baimiao.desktop.ui.components.BaimiaoScrollableLazyGrid
import com.baimiao.desktop.ui.components.EmptyState
import com.baimiao.desktop.ui.components.ErrorState
import com.baimiao.desktop.ui.components.Hairline
import com.baimiao.desktop.ui.components.InlineLoading
import com.baimiao.desktop.ui.components.InlineNotice
import com.baimiao.desktop.ui.components.LocalImageLoader
import com.baimiao.desktop.ui.components.MangaCover
import com.baimiao.desktop.ui.components.NoticeTone
import com.baimiao.desktop.ui.screens.common.DesktopContentMaxWidth
import com.baimiao.desktop.ui.screens.common.DesktopGridColumns
import com.baimiao.desktop.ui.screens.common.DesktopGridGap
import com.baimiao.desktop.ui.screens.common.DesktopGridRowGap
import com.baimiao.desktop.ui.screens.common.desktopPagePadding
import com.baimiao.desktop.ui.theme.BaimiaoTheme
import com.baimiao.desktop.ui.theme.BaimiaoType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield

private object BookshelfStrings {
    const val title = "书架"
    const val loading = "正在整理书架…"
    const val refreshingList = "正在整理书架…"
    const val multiSelect = "多选"
    const val checkUpdates = "检查更新"
    const val cancel = "取消"
    const val remove = "移除"
    const val removingShort = "正在移除"
    const val sortLabel = "排序"
    const val retry = "重试"
    const val removeDialogBody = "将所选作品移出书架，阅读记录与已下载内容会保留。"
    const val checkCancelled = "已取消检查更新"
    const val checkEmptyShelf = "书架还是空的，先收藏作品再检查更新。"
    const val emptyTitle = "书架还是空的"
    const val emptyMessage = "收藏喜欢的作品，更新与阅读进度都会留在这里。已经下载的章节也会出现在下载管理中。"
    const val goDiscover = "去发现"
    const val filterEmptyTitle = "这里还没有作品"
    const val filterEmptyReading = "暂时没有正在读的作品。打开一本收藏开始阅读，进度会自动出现在这里。"
    const val filterEmptyUnread = "收藏的作品都已开始阅读，暂时没有尚未开始的作品。"
    const val viewAll = "查看全部"
    const val removedDone = "已移出书架"

    fun selectedTitle(count: Int) = "已选 $count 本"
    fun removeDialogTitle(count: Int) = "移除 $count 本作品？"
    fun checkingProgress(done: Int, total: Int) = "正在检查更新 $done/$total"
    fun checkSummary(checked: Int, updated: Int) = "已检查 $checked 本，$updated 本有更新"
    fun checkSummaryFailedSuffix(failed: Int) = "，$failed 本检查失败"
    fun checkAllFailed(failed: Int) = "网络不可用或内容源无响应，$failed 本作品均未能检查更新。"
    fun checkSomeFailed(failed: Int) = "有 $failed 本作品未能检查更新，其余作品已刷新。"
    fun removedPartial(count: Int, detail: String) = "已移出 $count 本，其余移除失败：$detail"
    fun removeFailed(detail: String) = "移出书架失败：$detail"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BookshelfScreen(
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

    var sort by remember { mutableStateOf(BookshelfSort.RECENT_READ) }
    var filter by remember { mutableStateOf(BookshelfFilter.ALL) }
    var items by remember { mutableStateOf<List<BookshelfItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var reloadTick by remember { mutableStateOf(0) }

    var selectionMode by remember { mutableStateOf(false) }
    var selectedKeys by remember { mutableStateOf<Set<MangaKey>>(emptySet()) }
    var showRemoveDialog by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf(false) }

    var checking by remember { mutableStateOf(false) }
    var checkDone by remember { mutableStateOf(0) }
    var checkTotal by remember { mutableStateOf(0) }
    var updateJob by remember { mutableStateOf<Job?>(null) }
    var cancelRequested by remember { mutableStateOf(false) }
    var checkNotice by remember { mutableStateOf<String?>(null) }

    val gridState = rememberLazyGridState()

    LaunchedEffect(sort, filter, reloadTick) {
        loading = true
        loadError = null
        try {
            val result = container.library.listBookshelf(sort, filter)
            items = result
            loading = false
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            loadError = SourceErrorMessages.diskMessage(t)
            loading = false
        }
    }

    LaunchedEffect(items) {
        if (selectedKeys.isNotEmpty()) {
            val existing = items.map { it.comic.key }.toSet()
            val pruned = selectedKeys.filter { it in existing }.toSet()
            if (pruned != selectedKeys) selectedKeys = pruned
        }
    }

    LaunchedEffect(sort, filter) {
        if (items.isNotEmpty()) {
            gridState.scrollToItem(0)
        }
    }

    fun changeFilter(next: BookshelfFilter) {
        if (filter == next) return
        filter = next
        selectionMode = false
        selectedKeys = emptySet()
    }

    fun changeSort(next: BookshelfSort) {
        if (sort == next) return
        sort = next
        selectionMode = false
        selectedKeys = emptySet()
    }

    fun enterSelectionMode() {
        if (checking || removing || items.isEmpty()) return
        selectionMode = true
        selectedKeys = emptySet()
    }

    fun exitSelectionMode() {
        if (removing) return
        selectionMode = false
        selectedKeys = emptySet()
    }

    fun toggleSelection(item: BookshelfItem) {
        if (removing) return
        val key = item.comic.key
        selectedKeys = if (key in selectedKeys) selectedKeys - key else selectedKeys + key
    }

    fun startReading(item: BookshelfItem) {
        val comic = item.comic
        val history = item.history
        if (history != null && history.chapterId.isNotBlank()) {
            onOpenReader(comic.sourceId, comic.id, history.chapterId)
            return
        }
        scope.launch {
            var chapterId: String? = null
            try {
                if (item.hasProgress) {
                    chapterId = container.library.getProgress(comic.sourceId, comic.id).values
                        .filter { it.chapterId.isNotBlank() }
                        .maxByOrNull { it.updatedAt }
                        ?.chapterId
                }
                if (chapterId == null) {
                    chapterId = container.library.getCachedComic(comic.sourceId, comic.id)?.chapters
                        ?.let { ChapterOrdering.sorted(it, descending = false) }
                        ?.firstOrNull { it.isReadable && it.id.isNotBlank() }
                        ?.id
                }
            } catch (c: CancellationException) {
                throw c
            } catch (_: Throwable) {
                chapterId = null
            }
            val chosen = chapterId
            if (chosen != null) {
                onOpenReader(comic.sourceId, comic.id, chosen)
            } else {
                onOpenComic(comic)
            }
        }
    }

    fun cancelUpdateCheck() {
        if (!checking) return
        cancelRequested = true
        updateJob?.cancel()
    }

    fun startUpdateCheck() {
        if (checking) return
        val targets = items
        if (targets.isEmpty()) {
            latestOnMessage.value(BookshelfStrings.checkEmptyShelf)
            return
        }
        checkNotice = null
        checkDone = 0
        checkTotal = targets.size
        cancelRequested = false
        checking = true
        val job = scope.launch {
            var updated = 0
            var failed = 0
            var processed = 0
            var completed = false
            try {
                for (target in targets) {
                    val comic = target.comic
                    try {
                        val fresh = container.sources.require(comic.sourceId).detail(comic.id)
                        val oldLatest = comic.latestChapter?.trim()?.takeIf { it.isNotEmpty() }
                        val newLatest = fresh.latestChapter?.trim()?.takeIf { it.isNotEmpty() }
                        if (newLatest != null && newLatest != oldLatest) {
                            container.library.addToBookshelf(fresh)
                            runCatching {
                                container.library.updateCachedComicSummary(
                                    sourceId = comic.sourceId,
                                    mangaId = comic.id,
                                    latestChapter = fresh.latestChapter,
                                    updatedAt = fresh.updatedAt,
                                )
                            }
                            updated += 1
                        }
                    } catch (c: CancellationException) {
                        throw c
                    } catch (_: Throwable) {
                        failed += 1
                    }
                    processed += 1
                    checkDone = processed
                    yield()
                }
                completed = true
                val summary = buildString {
                    append(BookshelfStrings.checkSummary(targets.size, updated))
                    if (failed > 0) append(BookshelfStrings.checkSummaryFailedSuffix(failed))
                }
                if (failed > 0) {
                    checkNotice = if (failed == targets.size) {
                        BookshelfStrings.checkAllFailed(failed)
                    } else {
                        BookshelfStrings.checkSomeFailed(failed)
                    }
                }
                latestOnMessage.value(summary)
            } catch (c: CancellationException) {
                if (cancelRequested) latestOnMessage.value(BookshelfStrings.checkCancelled)
                throw c
            } finally {
                val shouldReload = completed || cancelRequested
                checking = false
                updateJob = null
                cancelRequested = false
                if (shouldReload) reloadTick += 1
            }
        }
        updateJob = job
    }

    fun confirmRemoveSelected() {
        if (removing) return
        val targets = selectedKeys.toList()
        if (targets.isEmpty()) {
            showRemoveDialog = false
            return
        }
        showRemoveDialog = false
        removing = true
        scope.launch {
            var removed = 0
            var failure: Throwable? = null
            try {
                for (key in targets) {
                    try {
                        container.library.removeFromBookshelf(key.sourceId, key.mangaId)
                        removed += 1
                    } catch (c: CancellationException) {
                        throw c
                    } catch (t: Throwable) {
                        failure = t
                        break
                    }
                }
            } finally {
                removing = false
            }
            selectionMode = false
            selectedKeys = emptySet()
            reloadTick += 1
            val error = failure
            if (error == null) {
                latestOnMessage.value(BookshelfStrings.removedDone)
            } else if (removed > 0) {
                latestOnMessage.value(
                    BookshelfStrings.removedPartial(removed, SourceErrorMessages.diskMessage(error)),
                )
            } else {
                latestOnMessage.value(
                    BookshelfStrings.removeFailed(SourceErrorMessages.diskMessage(error)),
                )
            }
        }
    }

    fun filterEmptyMessage(value: BookshelfFilter): String = when (value) {
        BookshelfFilter.READING -> BookshelfStrings.filterEmptyReading
        BookshelfFilter.UNREAD -> BookshelfStrings.filterEmptyUnread
        BookshelfFilter.ALL -> BookshelfStrings.emptyMessage
    }

    CompositionLocalProvider(LocalImageLoader provides container.imageLoader) {
        BoxWithConstraints(
            modifier = modifier
                .fillMaxSize()
                .background(colors.paper)
                .testTag("bookshelf_screen"),
        ) {
            val pagePadding = desktopPagePadding(maxWidth)
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .widthIn(max = DesktopContentMaxWidth)
                    .fillMaxWidth()
                    .fillMaxHeight()
                    .padding(horizontal = pagePadding),
            ) {
                // 页头：标题（选择模式显示已选数量）与操作按钮
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (selectionMode) BookshelfStrings.selectedTitle(selectedKeys.size) else BookshelfStrings.title,
                        style = BaimiaoType.headlineMedium,
                        color = colors.ink,
                        modifier = Modifier.weight(1f).semantics { heading() },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (selectionMode) {
                        if (removing) {
                            InlineLoading(text = BookshelfStrings.removingShort)
                            Spacer(Modifier.width(8.dp))
                        }
                        BaimiaoButton(
                            text = BookshelfStrings.cancel,
                            onClick = { exitSelectionMode() },
                            primary = false,
                            enabled = !removing,
                            minHeight = 38.dp,
                        )
                        Spacer(Modifier.width(8.dp))
                        BaimiaoButton(
                            text = BookshelfStrings.remove,
                            onClick = { if (!removing && selectedKeys.isNotEmpty()) showRemoveDialog = true },
                            danger = true,
                            enabled = !removing && selectedKeys.isNotEmpty(),
                            minHeight = 38.dp,
                            modifier = Modifier.testTag("bookshelf_remove_selected"),
                        )
                    } else if (checking) {
                        Text(
                            text = BookshelfStrings.checkingProgress(checkDone, checkTotal),
                            style = BaimiaoType.labelMedium,
                            color = colors.inkMuted,
                        )
                        Spacer(Modifier.width(10.dp))
                        BaimiaoButton(
                            text = BookshelfStrings.cancel,
                            onClick = { cancelUpdateCheck() },
                            primary = false,
                            leadingIcon = Icons.Outlined.Close,
                            minHeight = 38.dp,
                        )
                    } else {
                        if (items.isNotEmpty()) {
                            BaimiaoButton(
                                text = BookshelfStrings.multiSelect,
                                onClick = { enterSelectionMode() },
                                primary = false,
                                minHeight = 38.dp,
                                modifier = Modifier.testTag("bookshelf_multiselect"),
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        BaimiaoButton(
                            text = BookshelfStrings.checkUpdates,
                            onClick = { startUpdateCheck() },
                            enabled = items.isNotEmpty() && !loading,
                            primary = false,
                            leadingIcon = Icons.Outlined.Refresh,
                            minHeight = 38.dp,
                            modifier = Modifier.testTag("bookshelf_check_updates"),
                        )
                    }
                }

                // 工具条：状态筛选 + 排序；窄窗自动换行
                FlowRow(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        BookshelfFilter.entries.forEach { entry ->
                            FilterTab(
                                text = filterLabel(entry),
                                selected = filter == entry,
                                onClick = { changeFilter(entry) },
                                modifier = Modifier.testTag("bookshelf_filter_${entry.name}"),
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = BookshelfStrings.sortLabel,
                            style = BaimiaoType.labelMedium,
                            color = colors.inkMuted,
                        )
                        Spacer(Modifier.width(8.dp))
                        BookshelfSort.entries.forEachIndexed { index, entry ->
                            BaimiaoChoiceChip(
                                text = sortLabel(entry),
                                selected = sort == entry,
                                onClick = { changeSort(entry) },
                                modifier = Modifier.testTag("bookshelf_sort_${entry.name}"),
                            )
                            if (index != BookshelfSort.entries.lastIndex) {
                                Spacer(Modifier.width(6.dp))
                            }
                        }
                    }
                }
                Hairline()

                val currentError = loadError
                val notice = checkNotice
                if (notice != null) {
                    InlineNotice(
                        message = notice,
                        modifier = Modifier.padding(vertical = 6.dp),
                        actionText = BookshelfStrings.retry,
                        onAction = { startUpdateCheck() },
                        tone = NoticeTone.ERROR,
                    )
                }
                if (currentError != null && items.isNotEmpty()) {
                    InlineNotice(
                        message = currentError,
                        modifier = Modifier.padding(vertical = 6.dp),
                        actionText = BookshelfStrings.retry,
                        onAction = { reloadTick += 1 },
                        tone = NoticeTone.ERROR,
                    )
                }
                if (loading && items.isNotEmpty()) {
                    InlineLoading(
                        text = BookshelfStrings.refreshingList,
                        modifier = Modifier.padding(vertical = 6.dp),
                    )
                }

                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    when {
                        loading && items.isEmpty() && currentError == null -> {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                InlineLoading(text = BookshelfStrings.loading)
                            }
                        }
                        currentError != null && items.isEmpty() -> {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                ErrorState(
                                    message = currentError,
                                    onRetry = { reloadTick += 1 },
                                )
                            }
                        }
                        items.isEmpty() -> {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                if (filter == BookshelfFilter.ALL) {
                                    EmptyState(
                                        title = BookshelfStrings.emptyTitle,
                                        message = BookshelfStrings.emptyMessage,
                                        actionText = BookshelfStrings.goDiscover,
                                        onAction = onGoDiscover,
                                    )
                                } else {
                                    EmptyState(
                                        title = BookshelfStrings.filterEmptyTitle,
                                        message = filterEmptyMessage(filter),
                                        actionText = BookshelfStrings.viewAll,
                                        onAction = { changeFilter(BookshelfFilter.ALL) },
                                    )
                                }
                            }
                        }
                        else -> {
                            BaimiaoScrollableLazyGrid(
                                columns = DesktopGridColumns,
                                state = gridState,
                                modifier = Modifier.fillMaxSize(),
                                contentModifier = Modifier.testTag("bookshelf_grid"),
                                contentPadding = PaddingValues(top = 14.dp, bottom = 32.dp, end = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(DesktopGridGap),
                                verticalArrangement = Arrangement.spacedBy(DesktopGridRowGap),
                            ) {
                                items(items, key = { it.comic.sourceId + ":" + it.comic.id }) { item ->
                                    val key = item.comic.key
                                    BookshelfCard(
                                        item = item,
                                        selectionMode = selectionMode,
                                        selected = key in selectedKeys,
                                        enabled = !removing,
                                        onClick = {
                                            if (selectionMode) toggleSelection(item) else onOpenComic(item.comic)
                                        },
                                        onActionClick = { startReading(item) },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (showRemoveDialog) {
                val count = selectedKeys.size
                BaimiaoConfirmDialog(
                    title = BookshelfStrings.removeDialogTitle(count),
                    message = BookshelfStrings.removeDialogBody,
                    confirmText = BookshelfStrings.remove,
                    dangerous = true,
                    onDismissRequest = { if (!removing) showRemoveDialog = false },
                    onConfirm = { confirmRemoveSelected() },
                )
            }
        }
    }
}

private fun filterLabel(filter: BookshelfFilter): String = when (filter) {
    BookshelfFilter.ALL -> "全部"
    BookshelfFilter.READING -> "在读"
    BookshelfFilter.UNREAD -> "未开始"
}

private fun sortLabel(sort: BookshelfSort): String = when (sort) {
    BookshelfSort.RECENT_READ -> "最近阅读"
    BookshelfSort.ADDED -> "最近加入"
    BookshelfSort.TITLE -> "标题"
}

@Composable
private fun FilterTab(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BaimiaoTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(4.dp)
    Column(
        modifier = modifier
            .heightIn(min = 40.dp)
            .clip(shape)
            .background(if (hovered && !selected) colors.paperRaised else Color.Transparent)
            .border(
                width = if (focused) 2.dp else 0.dp,
                color = if (focused) colors.indigo else Color.Transparent,
                shape = shape,
            )
            .pointerHoverIcon(PointerIcon.Hand)
            .selectable(
                selected = selected,
                interactionSource = interaction,
                indication = null,
                enabled = true,
                role = Role.Tab,
                onClick = onClick,
            )
            .padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = text,
            style = BaimiaoType.titleSmall,
            color = if (selected) colors.ink else colors.inkMuted,
            maxLines = 1,
        )
        Spacer(Modifier.height(4.dp))
        Box(
            Modifier
                .width(16.dp)
                .height(2.dp)
                .background(if (selected) colors.seal else Color.Transparent),
        )
    }
}

@Composable
private fun BookshelfCard(
    item: BookshelfItem,
    selectionMode: Boolean,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    onActionClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BaimiaoTheme.colors
    val comic = item.comic
    val history = item.history
    val title = comic.title.ifBlank { "未命名作品" }
    val hasHistory = history != null && history.chapterId.isNotBlank()
    val canContinue = hasHistory || item.hasProgress
    val chapterText = if (history != null) {
        Formatters.chapterLabel(history.chapterTitle, history.chapterNumber).ifBlank { "无标题章节" }
    } else {
        ""
    }
    val meta = when {
        hasHistory -> "读到 $chapterText"
        item.hasProgress -> "进度已保留"
        else -> comic.author?.trim()?.takeIf { it.isNotEmpty() }?.let { "尚未开始 · $it" } ?: "尚未开始"
    }
    val actionText = if (canContinue) "继续阅读" else "开始阅读"
    val pageText = if (history != null && history.pageCount > 0) {
        Formatters.pageLabel(history.pageIndex, history.pageCount)
    } else {
        null
    }
    val description = buildString {
        append(title)
        append("，")
        append(meta)
        if (pageText != null) {
            append("，")
            append(pageText)
        }
        if (selectionMode) {
            append(if (selected) "，已选中" else "，未选中")
        } else {
            append("，点击查看详情")
        }
    }

    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(6.dp)
    val interactionModifier = if (selectionMode) {
        Modifier.toggleable(
            value = selected,
            interactionSource = interaction,
            indication = null,
            enabled = enabled,
            role = Role.Checkbox,
            onValueChange = { onClick() },
        )
    } else {
        Modifier.clickable(
            interactionSource = interaction,
            indication = null,
            enabled = enabled,
            onClickLabel = "查看《$title》详情",
            role = Role.Button,
            onClick = onClick,
        )
    }
    val background = when {
        selected -> colors.indigoSoft
        hovered && enabled -> colors.paperRaised
        else -> Color.Transparent
    }
    val borderColor = when {
        focused && enabled -> colors.seal
        selected -> colors.seal
        hovered && enabled -> colors.rule
        else -> Color.Transparent
    }
    val borderWidth = if ((focused && enabled) || selected) 1.6.dp else 0.8.dp

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(background)
            .border(borderWidth, borderColor, shape)
            .then(if (enabled) Modifier.pointerHoverIcon(PointerIcon.Hand) else Modifier)
            .then(interactionModifier)
            .padding(6.dp)
            .semantics { contentDescription = description },
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(4.dp)),
        ) {
            MangaCover(
                title = title,
                coverUrl = comic.coverUrl,
                modifier = Modifier.fillMaxSize(),
                cornerRadius = 4.dp,
                contentDescription = "《$title》封面",
            )
            if (history != null && history.pageCount > 0) {
                val fraction = Formatters.percent(history.pageIndex + 1, history.pageCount)
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(colors.scrim.copy(alpha = 0.35f)),
                ) {
                    if (fraction > 0f) {
                        Box(
                            Modifier
                                .fillMaxWidth(fraction)
                                .height(3.dp)
                                .background(colors.seal),
                        )
                    }
                }
            }
            if (selectionMode) {
                SelectionDot(
                    selected = selected,
                    modifier = Modifier.align(Alignment.TopEnd).padding(7.dp),
                )
            } else if (history == null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .size(11.dp)
                        .clip(CircleShape)
                        .background(colors.paperRaised.copy(alpha = 0.92f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(colors.seal),
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = title,
            style = BaimiaoType.titleSmall,
            color = colors.ink,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.heightIn(min = 40.dp),
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = meta,
            style = BaimiaoType.labelMedium,
            color = colors.inkFaint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(2.dp))
        if (selectionMode) {
            Box(
                modifier = Modifier.fillMaxWidth().heightIn(min = 32.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    text = if (selected) "已选" else "未选",
                    style = BaimiaoType.labelMedium,
                    color = if (selected) colors.seal else colors.inkFaint,
                    maxLines = 1,
                )
            }
        } else {
            CardActionLink(
                text = actionText,
                description = if (canContinue) "继续阅读《$title》" else "开始阅读《$title》",
                enabled = enabled,
                onClick = onActionClick,
                modifier = Modifier.heightIn(min = 32.dp),
            )
        }
    }
}

@Composable
private fun SelectionDot(selected: Boolean, modifier: Modifier = Modifier) {
    val colors = BaimiaoTheme.colors
    val shape = CircleShape
    Box(
        modifier = modifier
            .size(22.dp)
            .clip(shape)
            .background(if (selected) colors.seal else colors.paperRaised)
            .border(1.dp, if (selected) colors.seal else colors.inkMuted, shape),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Icon(
                imageVector = Icons.Outlined.Check,
                contentDescription = null,
                tint = colors.onIndigo,
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

@Composable
private fun CardActionLink(
    text: String,
    description: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BaimiaoTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(4.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(if (hovered && enabled) colors.indigoSoft else Color.Transparent)
            .border(
                width = if (focused) 2.dp else 0.dp,
                color = if (focused) colors.seal else Color.Transparent,
                shape = shape,
            )
            .then(if (enabled) Modifier.pointerHoverIcon(PointerIcon.Hand) else Modifier)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClickLabel = description,
                onClick = onClick,
            )
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = BaimiaoType.labelMedium,
            color = colors.indigo.copy(alpha = if (enabled) 1f else 0.38f),
            maxLines = 1,
        )
    }
}
