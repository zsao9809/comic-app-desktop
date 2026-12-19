package com.baimiao.desktop.ui.screens.detail

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.Search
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.baimiao.desktop.AppContainer
import com.baimiao.desktop.core.Formatters
import com.baimiao.desktop.core.authorSearchQuery
import com.baimiao.desktop.core.chapterMatchesQuery
import com.baimiao.desktop.core.chapterPageCount
import com.baimiao.desktop.core.model.Chapter
import com.baimiao.desktop.core.model.ChapterOrdering
import com.baimiao.desktop.core.model.Comic
import com.baimiao.desktop.core.model.PublicationStatus
import com.baimiao.desktop.core.model.SourceErrorMessages
import com.baimiao.desktop.core.normalizeTagQuery
import com.baimiao.desktop.data.DetailData
import com.baimiao.desktop.data.db.ChapterProgress
import com.baimiao.desktop.data.db.HistoryItem
import com.baimiao.desktop.data.download.DownloadTask
import com.baimiao.desktop.data.settings.AppSettings
import com.baimiao.desktop.ui.components.BaimiaoButton
import com.baimiao.desktop.ui.components.BaimiaoIconButton
import com.baimiao.desktop.ui.components.BaimiaoTextButton
import com.baimiao.desktop.ui.components.EmptyState
import com.baimiao.desktop.ui.components.ErrorState
import com.baimiao.desktop.ui.components.Hairline
import com.baimiao.desktop.ui.components.InlineLoading
import com.baimiao.desktop.ui.components.LocalImageLoader
import com.baimiao.desktop.ui.components.LocalTextSelectionCoordinator
import com.baimiao.desktop.ui.components.MangaCover
import com.baimiao.desktop.ui.components.OfflineBanner
import com.baimiao.desktop.ui.components.SelectableCopyText
import com.baimiao.desktop.ui.components.SubpageHeader
import com.baimiao.desktop.ui.components.TextSelectionCoordinator
import com.baimiao.desktop.ui.theme.BaimiaoTheme
import com.baimiao.desktop.ui.theme.BaimiaoType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * 作品详情：靛蓝编辑面板头图、继续/开始阅读、书架开关、可展开且可拖选复制/搜索的简介、
 * 可点击搜索的作者与标签、章节搜索/分页/跳转/批量已读/未读/下载动作。
 * 详情数据经 [com.baimiao.desktop.data.CatalogService.detailData] 本地优先加载，离线时显示缓存并提示。
 */
@Composable
fun DetailScreen(
    container: AppContainer,
    sourceId: String,
    mangaId: String,
    initialComic: Comic? = null,
    onBack: () -> Unit,
    onOpenReader: (sourceId: String, mangaId: String, chapterId: String) -> Unit,
    onOpenDownloads: () -> Unit,
    onSearchRequest: (sourceId: String, query: String) -> Unit,
    onMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BaimiaoTheme.colors
    val scope = rememberCoroutineScope()
    val currentOnMessage by rememberUpdatedState(onMessage)
    val currentOnOpenReader by rememberUpdatedState(onOpenReader)
    val currentOnSearchRequest by rememberUpdatedState(onSearchRequest)
    val source = remember(container, sourceId) { container.sources.get(sourceId) }
    val sourceName = source?.name ?: sourceId
    val capabilities = source?.capabilities
    val canDownload = capabilities?.supportsDownload == true
    val supportsAuthorSearch = capabilities?.supportsAuthorSearch == true
    val supportsTagSearch = capabilities?.supportsTagSearch == true

    val settings by container.settingsStore.state.collectAsState()
    val chapterPageSize = settings.chapterPageSize.coerceIn(
        AppSettings.MIN_CHAPTER_PAGE_SIZE,
        AppSettings.MAX_CHAPTER_PAGE_SIZE,
    )

    val selectionCoordinator = remember { TextSelectionCoordinator() }
    val rootCoordinatesRef = remember { CoordinatesRef() }

    var loading by remember(sourceId, mangaId) { mutableStateOf(true) }
    var loadError by remember(sourceId, mangaId) { mutableStateOf<String?>(null) }
    var retryTick by remember(sourceId, mangaId) { mutableStateOf(0) }
    var detail by remember(sourceId, mangaId) { mutableStateOf<DetailData?>(null) }
    var inBookshelf by remember(sourceId, mangaId) { mutableStateOf(false) }
    var bookshelfBusy by remember(sourceId, mangaId) { mutableStateOf(false) }
    var history by remember(sourceId, mangaId) { mutableStateOf<HistoryItem?>(null) }
    var progressMap by remember(sourceId, mangaId) { mutableStateOf<Map<String, ChapterProgress>>(emptyMap()) }
    var chapterDescending by remember(sourceId, mangaId) { mutableStateOf(true) }

    var chapterPage by remember(sourceId, mangaId) { mutableStateOf(0) }
    var chapterSearch by remember(sourceId, mangaId) { mutableStateOf("") }
    var showJumpDialog by remember(sourceId, mangaId) { mutableStateOf(false) }
    var jumpPageInput by remember(sourceId, mangaId) { mutableStateOf("") }
    var jumpPageSizeInput by remember(sourceId, mangaId) { mutableStateOf("") }
    var pendingJumpPage by remember(sourceId, mangaId) { mutableStateOf<Int?>(null) }
    var lastChapterPageSize by remember(sourceId, mangaId) { mutableStateOf(chapterPageSize) }
    var selectionMode by remember(sourceId, mangaId) { mutableStateOf(false) }
    var selectedChapterIds by remember(sourceId, mangaId) { mutableStateOf<Set<String>>(emptySet()) }
    var batchBusy by remember(sourceId, mangaId) { mutableStateOf(false) }

    val downloadTasks by container.downloadManager.tasks.collectAsState()

    val loadedChapters = detail?.chapters.orEmpty()
    val orderedChapters = remember(loadedChapters, chapterDescending) {
        ChapterOrdering.sorted(loadedChapters, descending = chapterDescending)
    }
    val normalizedChapterSearch = chapterSearch.trim()
    val filteredChapters = remember(orderedChapters, normalizedChapterSearch) {
        if (normalizedChapterSearch.isEmpty()) {
            orderedChapters
        } else {
            orderedChapters.filter { chapter -> chapterMatchesQuery(chapter, normalizedChapterSearch) }
        }
    }
    val filteredChapterCount = filteredChapters.size
    val chapterPages = chapterPageCount(filteredChapterCount, chapterPageSize)
    val safeChapterPage = chapterPage.coerceIn(0, chapterPages - 1)
    val pagedChapters = remember(filteredChapters, safeChapterPage, chapterPageSize) {
        filteredChapters.drop(safeChapterPage * chapterPageSize).take(chapterPageSize)
    }
    val readableChapterIds = remember(loadedChapters) {
        loadedChapters.asSequence()
            .filter { it.isReadable && it.id.isNotBlank() }
            .map { it.id }
            .toSet()
    }

    // 章节列表或章节变化后清理已不存在的勾选（切换页/搜索时保留仍存在的选择）。
    LaunchedEffect(readableChapterIds) {
        if (selectedChapterIds.isNotEmpty()) {
            val pruned = selectedChapterIds.filterTo(LinkedHashSet()) { it in readableChapterIds }
            if (pruned.size != selectedChapterIds.size) selectedChapterIds = pruned
        }
    }

    // 章节/每页条数/搜索/排序变化时夹紧页码；外部改变每页条数时回到第 1 页，
    // 跳转弹窗主动改每页条数时落在弹窗指定的目标页。
    LaunchedEffect(loadedChapters, chapterPageSize, normalizedChapterSearch, chapterDescending) {
        val count = chapterPageCount(filteredChapterCount, chapterPageSize)
        val pending = pendingJumpPage
        when {
            pending != null -> {
                pendingJumpPage = null
                chapterPage = pending.coerceIn(0, count - 1)
            }
            chapterPageSize != lastChapterPageSize -> {
                chapterPage = 0
            }
            else -> {
                val safe = chapterPage.coerceIn(0, count - 1)
                if (safe != chapterPage) chapterPage = safe
            }
        }
        lastChapterPageSize = chapterPageSize
    }

    // 加载详情 + 本地阅读数据；键变化/离开组合自动取消旧请求，取消不写入错误。
    LaunchedEffect(sourceId, mangaId, retryTick) {
        loading = true
        loadError = null
        if (source == null) {
            loading = false
            loadError = DetailStrings.UNSUPPORTED_SOURCE
            return@LaunchedEffect
        }
        try {
            val data = container.catalog.detailData(sourceId, mangaId)
            val shelf = try {
                container.library.isInBookshelf(sourceId, mangaId)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                false
            }
            val localHistory = try {
                container.library.getHistory(sourceId, mangaId)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            }
            val localProgress = try {
                container.library.getProgress(sourceId, mangaId)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                emptyMap()
            }
            detail = data
            inBookshelf = shelf
            history = localHistory
            progressMap = localProgress
            loading = false
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            loading = false
            loadError = SourceErrorMessages.message(e)
        }
    }

    fun toggleBookshelf(comic: Comic) {
        if (bookshelfBusy) return
        val target = !inBookshelf
        bookshelfBusy = true
        scope.launch {
            try {
                if (target) {
                    container.library.addToBookshelf(comic)
                } else {
                    container.library.removeFromBookshelf(comic.sourceId, comic.id)
                }
                inBookshelf = target
                currentOnMessage(if (target) DetailStrings.ADDED_TO_SHELF else DetailStrings.REMOVED_FROM_SHELF)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                currentOnMessage(DetailStrings.operationFailed(SourceErrorMessages.message(e)))
            } finally {
                bookshelfBusy = false
            }
        }
    }

    fun toggleChapterRead(comic: Comic, chapter: Chapter, readNow: Boolean) {
        scope.launch {
            try {
                container.library.markChapterRead(comic, chapter, readNow)
                progressMap = container.library.getProgress(comic.sourceId, comic.id)
                val refreshedHistory = container.library.getHistory(comic.sourceId, comic.id)
                if (refreshedHistory != null) history = refreshedHistory
                currentOnMessage(if (readNow) DetailStrings.MARKED_READ else DetailStrings.MARKED_UNREAD)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                currentOnMessage(DetailStrings.operationFailed(SourceErrorMessages.message(e)))
            }
        }
    }

    fun markChaptersBatch(comic: Comic, chapters: List<Chapter>, read: Boolean) {
        if (chapters.isEmpty() || batchBusy) return
        batchBusy = true
        scope.launch {
            try {
                container.library.markChaptersRead(comic, chapters, read)
                progressMap = container.library.getProgress(comic.sourceId, comic.id)
                val refreshedHistory = container.library.getHistory(comic.sourceId, comic.id)
                if (refreshedHistory != null) history = refreshedHistory
                selectedChapterIds = emptySet()
                currentOnMessage(
                    if (read) {
                        DetailStrings.batchMarkedRead(chapters.size)
                    } else {
                        DetailStrings.batchMarkedUnread(chapters.size)
                    },
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                currentOnMessage(DetailStrings.batchOperationFailed(SourceErrorMessages.message(e)))
            } finally {
                batchBusy = false
            }
        }
    }

    fun enqueueDownload(comic: Comic, chapter: Chapter) {
        scope.launch {
            try {
                val taskId = container.downloadManager.enqueue(comic, chapter)
                if (taskId == null) {
                    currentOnMessage(container.downloadManager.lastMessage.value ?: DetailStrings.DOWNLOAD_UNSUPPORTED)
                } else {
                    currentOnMessage(DetailStrings.DOWNLOAD_ENQUEUED)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                currentOnMessage(DetailStrings.downloadFailed(SourceErrorMessages.message(e)))
            }
        }
    }

    fun runDownloadAction(action: suspend () -> Unit) {
        scope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                currentOnMessage(DetailStrings.downloadFailed(SourceErrorMessages.message(e)))
            }
        }
    }

    CompositionLocalProvider(
        LocalImageLoader provides container.imageLoader,
        LocalTextSelectionCoordinator provides selectionCoordinator,
    ) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(colors.paper)
                .onGloballyPositioned { coordinates ->
                    if (coordinates.isAttached) rootCoordinatesRef.coordinates = coordinates
                }
                .pointerInput(selectionCoordinator) {
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            if (event.type != PointerEventType.Press) continue
                            val change = event.changes.firstOrNull { it.changedToDownIgnoreConsumed() } ?: continue
                            val coordinates = rootCoordinatesRef.coordinates
                            val positionInRoot = if (coordinates != null && coordinates.isAttached) {
                                coordinates.localToRoot(change.position)
                            } else {
                                change.position
                            }
                            selectionCoordinator.handlePress(positionInRoot)
                        }
                    }
                },
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                SubpageHeader(
                    title = detail?.comic?.title ?: initialComic?.title?.takeIf { it.isNotBlank() } ?: DetailStrings.PAGE_TITLE,
                    onBack = onBack,
                    actions = {
                        if (canDownload) {
                            BaimiaoIconButton(
                                icon = Icons.Outlined.Download,
                                contentDescription = DetailStrings.DOWNLOAD_MANAGER,
                                onClick = onOpenDownloads,
                            )
                        }
                    },
                )
                Box(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    val loaded = detail
                    when {
                        loaded != null -> DetailLoadedContent(
                            detail = loaded,
                            sourceName = sourceName,
                            canDownload = canDownload,
                            supportsAuthorSearch = supportsAuthorSearch,
                            supportsTagSearch = supportsTagSearch,
                            inBookshelf = inBookshelf,
                            bookshelfBusy = bookshelfBusy,
                            history = history,
                            progressMap = progressMap,
                            chapterDescending = chapterDescending,
                            chapterPage = safeChapterPage,
                            chapterPages = chapterPages,
                            chapterSearch = chapterSearch,
                            filteredChapters = filteredChapters,
                            pagedChapters = pagedChapters,
                            selectionMode = selectionMode,
                            selectedChapterIds = selectedChapterIds,
                            batchBusy = batchBusy,
                            onToggleSort = {
                                chapterDescending = !chapterDescending
                                chapterPage = 0
                            },
                            onChapterPageChange = { requested ->
                                chapterPage = requested.coerceIn(0, chapterPages - 1)
                            },
                            onChapterSearchChange = { value ->
                                chapterSearch = value
                                chapterPage = 0
                            },
                            onClearChapterSearch = {
                                chapterSearch = ""
                                chapterPage = 0
                            },
                            onToggleSelectionMode = {
                                if (!batchBusy) {
                                    selectionMode = !selectionMode
                                    selectedChapterIds = emptySet()
                                }
                            },
                            onToggleChapterSelected = { chapter ->
                                if (selectionMode && !batchBusy && chapter.isReadable && chapter.id.isNotBlank()) {
                                    selectedChapterIds = if (chapter.id in selectedChapterIds) {
                                        selectedChapterIds - chapter.id
                                    } else {
                                        selectedChapterIds + chapter.id
                                    }
                                }
                            },
                            onSelectAllFiltered = {
                                if (!batchBusy) {
                                    val visibleIds = filteredChapters.asSequence()
                                        .filter { it.isReadable && it.id.isNotBlank() }
                                        .map { it.id }
                                        .toSet()
                                    if (visibleIds.isNotEmpty()) {
                                        val allSelected = visibleIds.all { it in selectedChapterIds }
                                        selectedChapterIds = if (allSelected) {
                                            selectedChapterIds - visibleIds
                                        } else {
                                            selectedChapterIds + visibleIds
                                        }
                                    }
                                }
                            },
                            onBatchMarkRead = { read ->
                                val loadedComic = detail?.comic
                                if (loadedComic != null && !batchBusy) {
                                    val targets = loadedChapters.filter { it.id in selectedChapterIds && it.isReadable }
                                    markChaptersBatch(loadedComic, targets, read)
                                }
                            },
                            onRequestJump = {
                                jumpPageInput = (safeChapterPage + 1).toString()
                                jumpPageSizeInput = chapterPageSize.toString()
                                showJumpDialog = true
                            },
                            onSearchRequest = { query -> currentOnSearchRequest(sourceId, query) },
                            onCopied = { currentOnMessage(DetailStrings.COPIED_SELECTION) },
                            onActionMessage = { message -> currentOnMessage(message) },
                            downloadTasks = downloadTasks,
                            onOpenReader = { readerSourceId, readerMangaId, chapterId ->
                                currentOnOpenReader(readerSourceId, readerMangaId, chapterId)
                            },
                            onToggleBookshelf = { toggleBookshelf(loaded.comic) },
                            onToggleRead = { chapter, target -> toggleChapterRead(loaded.comic, chapter, target) },
                            onEnqueue = { chapter -> enqueueDownload(loaded.comic, chapter) },
                            onPauseTask = { task -> runDownloadAction { container.downloadManager.pause(task.id) } },
                            onResumeTask = { task -> runDownloadAction { container.downloadManager.resume(task.id) } },
                            onRetryTask = { task -> runDownloadAction { container.downloadManager.retry(task.id) } },
                            onCompletedClick = { currentOnMessage(DetailStrings.DOWNLOAD_COMPLETED_HINT) },
                        )
                        loading -> DetailLoadingView(
                            initialComic = initialComic,
                            sourceName = sourceName,
                            modifier = Modifier.widthIn(max = 980.dp).fillMaxWidth(),
                        )
                        else -> DetailErrorView(
                            message = loadError ?: DetailStrings.UNKNOWN_ERROR,
                            onRetry = { retryTick += 1 },
                            modifier = Modifier.widthIn(max = 980.dp).fillMaxWidth(),
                        )
                    }
                }
            }
            if (showJumpDialog && detail != null) {
                ChapterJumpDialog(
                    currentPage = safeChapterPage,
                    currentPageCount = chapterPages,
                    currentPageSize = chapterPageSize,
                    totalFilteredChapters = filteredChapterCount,
                    pageInput = jumpPageInput,
                    pageSizeInput = jumpPageSizeInput,
                    onPageInputChange = { value -> jumpPageInput = value.filter(Char::isDigit).take(4) },
                    onPageSizeInputChange = { value -> jumpPageSizeInput = value.filter(Char::isDigit).take(2) },
                    onDismiss = { showJumpDialog = false },
                    onApply = {
                        val requestedSize = jumpPageSizeInput.toIntOrNull()?.coerceIn(
                            AppSettings.MIN_CHAPTER_PAGE_SIZE,
                            AppSettings.MAX_CHAPTER_PAGE_SIZE,
                        ) ?: chapterPageSize
                        var appliedSize = chapterPageSize
                        if (requestedSize != chapterPageSize) {
                            runCatching {
                                container.settingsStore.update { it.copy(chapterPageSize = requestedSize) }
                            }.onSuccess { updated ->
                                appliedSize = updated.chapterPageSize.coerceIn(
                                    AppSettings.MIN_CHAPTER_PAGE_SIZE,
                                    AppSettings.MAX_CHAPTER_PAGE_SIZE,
                                )
                            }.onFailure { error ->
                                currentOnMessage(DetailStrings.operationFailed(SourceErrorMessages.message(error)))
                            }
                        }
                        val pages = chapterPageCount(filteredChapterCount, appliedSize)
                        val requestedPage = jumpPageInput.toIntOrNull() ?: (safeChapterPage + 1)
                        val targetPage = (requestedPage - 1).coerceIn(0, pages - 1)
                        pendingJumpPage = if (appliedSize != chapterPageSize) targetPage else null
                        chapterPage = targetPage
                        showJumpDialog = false
                        currentOnMessage(DetailStrings.jumpedTo(targetPage + 1, appliedSize))
                    },
                )
            }
        }
    }
}

@Composable
private fun DetailLoadedContent(
    detail: DetailData,
    sourceName: String,
    canDownload: Boolean,
    supportsAuthorSearch: Boolean,
    supportsTagSearch: Boolean,
    inBookshelf: Boolean,
    bookshelfBusy: Boolean,
    history: HistoryItem?,
    progressMap: Map<String, ChapterProgress>,
    chapterDescending: Boolean,
    chapterPage: Int,
    chapterPages: Int,
    chapterSearch: String,
    filteredChapters: List<Chapter>,
    pagedChapters: List<Chapter>,
    selectionMode: Boolean,
    selectedChapterIds: Set<String>,
    batchBusy: Boolean,
    onToggleSort: () -> Unit,
    onChapterPageChange: (Int) -> Unit,
    onChapterSearchChange: (String) -> Unit,
    onClearChapterSearch: () -> Unit,
    onToggleSelectionMode: () -> Unit,
    onToggleChapterSelected: (Chapter) -> Unit,
    onSelectAllFiltered: () -> Unit,
    onBatchMarkRead: (Boolean) -> Unit,
    onRequestJump: () -> Unit,
    onSearchRequest: (String) -> Unit,
    onCopied: () -> Unit,
    onActionMessage: (String) -> Unit,
    downloadTasks: List<DownloadTask>,
    onOpenReader: (String, String, String) -> Unit,
    onToggleBookshelf: () -> Unit,
    onToggleRead: (Chapter, Boolean) -> Unit,
    onEnqueue: (Chapter) -> Unit,
    onPauseTask: (DownloadTask) -> Unit,
    onResumeTask: (DownloadTask) -> Unit,
    onRetryTask: (DownloadTask) -> Unit,
    onCompletedClick: () -> Unit,
) {
    val colors = BaimiaoTheme.colors
    val comic = detail.comic
    val chapters = detail.chapters
    val readCount = remember(chapters, progressMap, history) {
        chapters.count { chapter -> isChapterRead(chapter, progressMap, history) }
    }
    val taskByChapter = remember(downloadTasks, comic.sourceId, comic.id) {
        downloadTasks
            .filter { it.sourceId == comic.sourceId && it.comicId == comic.id }
            .associateBy { it.chapterId }
    }
    val normalizedSearch = chapterSearch.trim()
    val visibleSelectableIds = remember(filteredChapters) {
        filteredChapters.asSequence()
            .filter { it.isReadable && it.id.isNotBlank() }
            .map { it.id }
            .toSet()
    }
    val allFilteredSelected = visibleSelectableIds.isNotEmpty() &&
        visibleSelectableIds.all { it in selectedChapterIds }
    val selectedCount = remember(selectedChapterIds, chapters) {
        chapters.count { it.id in selectedChapterIds && it.isReadable }
    }
    LazyColumn(
        state = rememberLazyListState(),
        modifier = Modifier.widthIn(max = 980.dp).fillMaxWidth().fillMaxHeight(),
        contentPadding = PaddingValues(start = 28.dp, end = 28.dp, top = 14.dp, bottom = 40.dp),
    ) {
        if (detail.offline) {
            item(key = "offline") {
                OfflineBanner(
                    text = DetailStrings.OFFLINE_BANNER,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                )
            }
        }
        item(key = "hero") {
            DetailHero(
                comic = comic,
                sourceName = sourceName,
                onSearchSelected = onSearchRequest,
                onCopied = onCopied,
                onActionMessage = onActionMessage,
                onAuthorSearch = { author ->
                    val query = authorSearchQuery(author)
                    if (query != null) {
                        if (supportsAuthorSearch) {
                            onSearchRequest(query)
                        } else {
                            onActionMessage(DetailStrings.AUTHOR_SEARCH_UNSUPPORTED)
                        }
                    }
                },
            )
        }
        item(key = "actions") {
            DetailActionsSection(
                comic = comic,
                chapters = chapters,
                history = history,
                inBookshelf = inBookshelf,
                bookshelfBusy = bookshelfBusy,
                onToggleBookshelf = onToggleBookshelf,
                onOpenReader = onOpenReader,
            )
        }
        item(key = "info") {
            DetailInfoSection(
                comic = comic,
                sourceName = sourceName,
                supportsTagSearch = supportsTagSearch,
                onTagSearch = { query ->
                    if (supportsTagSearch) {
                        onSearchRequest(query)
                    } else {
                        onActionMessage(DetailStrings.TAG_SEARCH_UNSUPPORTED)
                    }
                },
                onSearchSelected = onSearchRequest,
                onCopied = onCopied,
                onActionMessage = onActionMessage,
            )
        }
        item(key = "chapters-header") {
            Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = DetailStrings.CHAPTERS_TITLE,
                            style = BaimiaoType.headlineSmall,
                            color = colors.ink,
                            modifier = Modifier.semantics { heading() },
                        )
                        Text(
                            text = when {
                                chapters.isEmpty() -> DetailStrings.CHAPTERS_EMPTY_SUBTITLE
                                normalizedSearch.isNotEmpty() -> DetailStrings.chapterSearchSubtitle(
                                    matched = filteredChapters.size,
                                    total = chapters.size,
                                    read = readCount,
                                )
                                else -> DetailStrings.chaptersSubtitle(read = readCount, total = chapters.size)
                            },
                            style = BaimiaoType.bodySmall,
                            color = colors.inkMuted,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (chapters.size > 1) {
                        BaimiaoTextButton(
                            text = if (chapterDescending) DetailStrings.ORDER_DESC else DetailStrings.ORDER_ASC,
                            onClick = onToggleSort,
                        )
                    }
                    if (chapters.isNotEmpty()) {
                        BaimiaoTextButton(
                            text = if (selectionMode) DetailStrings.CANCEL_SELECTION else DetailStrings.BATCH_SELECT,
                            onClick = onToggleSelectionMode,
                            enabled = !batchBusy,
                            color = if (selectionMode) colors.seal else colors.indigo,
                        )
                    }
                }
                if (chapters.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    ChapterSearchField(
                        value = chapterSearch,
                        onValueChange = onChapterSearchChange,
                        onClear = onClearChapterSearch,
                        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                    )
                }
                Hairline(color = colors.rule)
            }
        }
        if (selectionMode && chapters.isNotEmpty()) {
            item(key = "chapters-batch-bar") {
                ChapterBatchBar(
                    selectedCount = selectedCount,
                    allFilteredSelected = allFilteredSelected,
                    canSelectAll = visibleSelectableIds.isNotEmpty(),
                    batchBusy = batchBusy,
                    onSelectAll = onSelectAllFiltered,
                    onMarkRead = { onBatchMarkRead(true) },
                    onMarkUnread = { onBatchMarkRead(false) },
                    onDone = onToggleSelectionMode,
                    modifier = Modifier.padding(top = 8.dp, bottom = 6.dp),
                )
            }
        }
        if (chapters.isEmpty()) {
            item(key = "chapters-empty") {
                EmptyState(
                    title = DetailStrings.CHAPTERS_EMPTY_TITLE,
                    message = DetailStrings.CHAPTERS_EMPTY_MESSAGE,
                )
            }
        } else if (filteredChapters.isEmpty()) {
            item(key = "chapters-no-match") {
                EmptyState(
                    title = DetailStrings.CHAPTER_NO_MATCH_TITLE,
                    message = DetailStrings.chapterNoMatchMessage(normalizedSearch),
                    actionText = DetailStrings.CLEAR_CHAPTER_SEARCH,
                    onAction = onClearChapterSearch,
                )
            }
        } else {
            itemsIndexed(
                items = pagedChapters,
                key = { index, chapter -> "chapter:${chapter.id}:$index" },
            ) { _, chapter ->
                val progress = progressMap[chapter.id]
                val read = isChapterRead(chapter, progressMap, history)
                val task = taskByChapter[chapter.id]
                DetailChapterRow(
                    chapter = chapter,
                    read = read,
                    progress = progress,
                    task = task,
                    canDownload = canDownload,
                    onOpen = { onOpenReader(comic.sourceId, comic.id, chapter.id) },
                    onToggleRead = { onToggleRead(chapter, !read) },
                    onEnqueue = { onEnqueue(chapter) },
                    onPause = { task?.let(onPauseTask) },
                    onResume = { task?.let(onResumeTask) },
                    onRetry = { task?.let(onRetryTask) },
                    onCompletedClick = onCompletedClick,
                    selectionMode = selectionMode,
                    selected = chapter.id in selectedChapterIds,
                    onToggleSelected = { onToggleChapterSelected(chapter) },
                )
            }
            item(key = "chapters-pager") {
                ChapterPager(
                    page = chapterPage,
                    pageCount = chapterPages,
                    onFirst = { onChapterPageChange(0) },
                    onPrevious = { onChapterPageChange((chapterPage - 1).coerceAtLeast(0)) },
                    onNext = { onChapterPageChange((chapterPage + 1).coerceAtMost(chapterPages - 1)) },
                    onLast = { onChapterPageChange(chapterPages - 1) },
                    onJump = onRequestJump,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
    }
}

@Composable
private fun ChapterSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BaimiaoTheme.colors
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(4.dp)
    val borderColor = if (focused) colors.indigo else colors.ink.copy(alpha = 0.32f)
    val borderWidth = if (focused) 1.6.dp else 0.8.dp
    Row(
        modifier = modifier
            .heightIn(min = 42.dp)
            .clip(shape)
            .background(colors.paperRaised)
            .border(borderWidth, borderColor, shape)
            .padding(start = 10.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Outlined.Search,
            contentDescription = null,
            tint = if (focused) colors.indigo else colors.inkMuted,
            modifier = Modifier.size(17.dp),
        )
        Spacer(Modifier.width(8.dp))
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier
                .weight(1f)
                .onFocusChanged { focused = it.isFocused }
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown && event.key == Key.Escape && value.isNotEmpty()) {
                        onClear()
                        true
                    } else {
                        false
                    }
                }
                .semantics { contentDescription = DetailStrings.CHAPTER_SEARCH_HINT },
            singleLine = true,
            textStyle = BaimiaoType.bodyMedium.copy(color = colors.ink),
            cursorBrush = SolidColor(colors.seal),
            decorationBox = { innerTextField ->
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (value.isEmpty()) {
                        Text(
                            text = DetailStrings.CHAPTER_SEARCH_HINT,
                            style = BaimiaoType.bodyMedium,
                            color = colors.inkFaint,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    innerTextField()
                }
            },
        )
        if (value.isNotEmpty()) {
            BaimiaoIconButton(
                icon = Icons.Outlined.Close,
                contentDescription = DetailStrings.CLEAR_CHAPTER_SEARCH,
                onClick = onClear,
                size = 32.dp,
                iconSize = 16.dp,
                tint = colors.inkMuted,
            )
        }
    }
}

@Composable
private fun ChapterBatchBar(
    selectedCount: Int,
    allFilteredSelected: Boolean,
    canSelectAll: Boolean,
    batchBusy: Boolean,
    onSelectAll: () -> Unit,
    onMarkRead: () -> Unit,
    onMarkUnread: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BaimiaoTheme.colors
    val shape = RoundedCornerShape(4.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.indigoSoft.copy(alpha = 0.7f))
            .border(0.6.dp, colors.rule, shape)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = DetailStrings.selectedChapters(selectedCount),
                style = BaimiaoType.labelMedium,
                color = colors.ink,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            if (batchBusy) {
                InlineLoading(text = DetailStrings.BATCH_UPDATING)
            } else {
                BaimiaoTextButton(
                    text = if (allFilteredSelected) DetailStrings.UNSELECT_ALL else DetailStrings.SELECT_ALL,
                    onClick = onSelectAll,
                    enabled = canSelectAll,
                )
            }
            BaimiaoTextButton(
                text = DetailStrings.DONE,
                onClick = onDone,
                enabled = !batchBusy,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BaimiaoTextButton(
                text = DetailStrings.MARK_READ,
                onClick = onMarkRead,
                enabled = selectedCount > 0 && !batchBusy,
                color = colors.indigo,
            )
            BaimiaoTextButton(
                text = DetailStrings.MARK_UNREAD,
                onClick = onMarkUnread,
                enabled = selectedCount > 0 && !batchBusy,
                color = colors.seal,
            )
            Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
private fun ChapterPager(
    page: Int,
    pageCount: Int,
    onFirst: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onLast: () -> Unit,
    onJump: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BaimiaoTheme.colors
    val canGoBack = page > 0
    val canGoForward = page < pageCount - 1
    Row(
        modifier = modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BaimiaoTextButton(
            text = DetailStrings.PAGE_FIRST,
            onClick = onFirst,
            enabled = canGoBack,
        )
        BaimiaoIconButton(
            icon = Icons.Outlined.KeyboardArrowLeft,
            contentDescription = DetailStrings.PAGE_PREVIOUS,
            onClick = onPrevious,
            enabled = canGoBack,
            tint = colors.inkMuted,
            size = 36.dp,
            iconSize = 22.dp,
        )
        Text(
            text = DetailStrings.pageIndicator(page + 1, pageCount),
            style = BaimiaoType.labelMedium,
            color = colors.inkMuted,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
        )
        BaimiaoIconButton(
            icon = Icons.Outlined.KeyboardArrowRight,
            contentDescription = DetailStrings.PAGE_NEXT,
            onClick = onNext,
            enabled = canGoForward,
            tint = colors.inkMuted,
            size = 36.dp,
            iconSize = 22.dp,
        )
        BaimiaoTextButton(
            text = DetailStrings.PAGE_LAST,
            onClick = onLast,
            enabled = canGoForward,
        )
        BaimiaoTextButton(
            text = DetailStrings.PAGE_JUMP,
            onClick = onJump,
        )
    }
}

@Composable
private fun ChapterJumpDialog(
    currentPage: Int,
    currentPageCount: Int,
    currentPageSize: Int,
    totalFilteredChapters: Int,
    pageInput: String,
    pageSizeInput: String,
    onPageInputChange: (String) -> Unit,
    onPageSizeInputChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onApply: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BaimiaoTheme.colors
    val focusRequester = remember { FocusRequester() }
    val scrimInteraction = remember { MutableInteractionSource() }
    val panelInteraction = remember { MutableInteractionSource() }
    val panelShape = RoundedCornerShape(6.dp)
    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }
    val sizeRaw = pageSizeInput.toIntOrNull()
    val previewSize = sizeRaw?.coerceIn(
        AppSettings.MIN_CHAPTER_PAGE_SIZE,
        AppSettings.MAX_CHAPTER_PAGE_SIZE,
    ) ?: currentPageSize
    val previewPageCount = chapterPageCount(totalFilteredChapters, previewSize)
    val pageRaw = pageInput.toIntOrNull()
    val clampedPage = ((pageRaw ?: (currentPage + 1)) - 1).coerceIn(0, previewPageCount - 1) + 1
    val pageHint = when {
        pageInput.isEmpty() -> DetailStrings.jumpEmptyPageHint(currentPage + 1)
        pageRaw == null -> DetailStrings.JUMP_INVALID_PAGE_HINT
        pageRaw != clampedPage -> DetailStrings.jumpClampedPageHint(clampedPage)
        else -> null
    }
    val sizeHint = when {
        pageSizeInput.isEmpty() -> DetailStrings.jumpEmptySizeHint(currentPageSize)
        sizeRaw == null || sizeRaw < AppSettings.MIN_CHAPTER_PAGE_SIZE || sizeRaw > AppSettings.MAX_CHAPTER_PAGE_SIZE ->
            DetailStrings.jumpClampedSizeHint(previewSize)
        else -> null
    }
    Box(
        modifier = modifier
            .fillMaxSize()
            .zIndex(60f)
            .background(colors.scrim.copy(alpha = 0.44f))
            .clickable(
                interactionSource = scrimInteraction,
                indication = null,
                onClick = onDismiss,
            )
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && event.key == Key.Escape) {
                    onDismiss()
                    true
                } else {
                    false
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .padding(24.dp)
                .widthIn(max = 440.dp)
                .fillMaxWidth()
                .shadow(8.dp, panelShape)
                .clip(panelShape)
                .background(colors.paperRaised)
                .border(0.6.dp, colors.rule, panelShape)
                .clickable(interactionSource = panelInteraction, indication = null, onClick = {})
                .padding(22.dp),
        ) {
            Text(
                text = DetailStrings.JUMP_DIALOG_TITLE,
                style = BaimiaoType.headlineSmall,
                color = colors.ink,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = DetailStrings.jumpDialogInfo(
                    currentPage = currentPage + 1,
                    currentPageCount = currentPageCount,
                    previewSize = previewSize,
                    previewPageCount = previewPageCount,
                ),
                style = BaimiaoType.bodyMedium,
                color = colors.inkMuted,
            )
            Spacer(Modifier.height(14.dp))
            DialogNumberField(
                label = DetailStrings.JUMP_PAGE_LABEL,
                value = pageInput,
                onValueChange = onPageInputChange,
                hint = pageHint,
                onEnter = onApply,
            )
            Spacer(Modifier.height(12.dp))
            DialogNumberField(
                label = DetailStrings.JUMP_PAGE_SIZE_LABEL,
                value = pageSizeInput,
                onValueChange = onPageSizeInputChange,
                hint = sizeHint,
                onEnter = onApply,
            )
            Spacer(Modifier.height(18.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BaimiaoButton(
                    text = DetailStrings.CANCEL,
                    onClick = onDismiss,
                    primary = false,
                    minHeight = 40.dp,
                )
                BaimiaoButton(
                    text = DetailStrings.JUMP_ACTION,
                    onClick = onApply,
                    minHeight = 40.dp,
                )
            }
        }
    }
}

@Composable
private fun DialogNumberField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    hint: String?,
    onEnter: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BaimiaoTheme.colors
    val shape = RoundedCornerShape(4.dp)
    var focused by remember { mutableStateOf(false) }
    Column(modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = BaimiaoType.labelMedium,
            color = colors.inkMuted,
        )
        Spacer(Modifier.height(4.dp))
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 40.dp)
                .clip(shape)
                .background(colors.paperRaised)
                .border(
                    width = if (focused) 1.6.dp else 0.8.dp,
                    color = if (focused) colors.indigo else colors.ink.copy(alpha = 0.32f),
                    shape = shape,
                )
                .onFocusChanged { focused = it.isFocused }
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown &&
                        (event.key == Key.Enter || event.key == Key.NumPadEnter)
                    ) {
                        onEnter()
                        true
                    } else {
                        false
                    }
                }
                .semantics { contentDescription = label },
            singleLine = true,
            textStyle = BaimiaoType.bodyLarge.copy(color = colors.ink),
            cursorBrush = SolidColor(colors.seal),
            decorationBox = { innerTextField ->
                Box(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (value.isEmpty()) {
                        Text(
                            text = DetailStrings.JUMP_EMPTY_PLACEHOLDER,
                            style = BaimiaoType.bodyLarge,
                            color = colors.inkFaint,
                        )
                    }
                    innerTextField()
                }
            },
        )
        if (hint != null) {
            Text(
                text = hint,
                style = BaimiaoType.labelSmall,
                color = colors.seal,
                modifier = Modifier.padding(top = 3.dp),
            )
        }
    }
}

@Composable
private fun DetailHero(
    comic: Comic,
    sourceName: String,
    modifier: Modifier = Modifier,
    onSearchSelected: ((String) -> Unit)? = null,
    onCopied: (() -> Unit)? = null,
    onActionMessage: ((String) -> Unit)? = null,
    onAuthorSearch: ((String) -> Unit)? = null,
) {
    val panelShape = RoundedCornerShape(6.dp)
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 252.dp)
            .clip(panelShape)
            .background(DetailPalette.Panel),
        contentAlignment = Alignment.Center,
    ) {
        val compact = maxWidth < 560.dp
        // 装饰：低透明度大圆、圆环与折线，靛蓝底固定不随主题变浅。
        Canvas(Modifier.matchParentSize()) {
            val w = size.width
            val h = size.height
            drawCircle(
                color = DetailPalette.PanelInk.copy(alpha = 0.06f),
                radius = h * 0.72f,
                center = Offset(w * 0.90f, h * 0.02f),
            )
            drawCircle(
                color = DetailPalette.PanelInk.copy(alpha = 0.08f),
                radius = h * 0.42f,
                center = Offset(w * 0.08f, h * 1.03f),
                style = Stroke(width = 1.4.dp.toPx()),
            )
            val fold = Path().apply {
                moveTo(w * 0.56f, h * 0.87f)
                lineTo(w * 0.66f, h * 0.74f)
                lineTo(w * 0.74f, h * 0.82f)
                lineTo(w * 0.84f, h * 0.66f)
                lineTo(w * 0.95f, h * 0.78f)
            }
            drawPath(
                path = fold,
                color = DetailPalette.PanelInk.copy(alpha = 0.16f),
                style = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
            drawLine(
                color = DetailPalette.PanelInk.copy(alpha = 0.13f),
                start = Offset(w * 0.56f, h * 0.91f),
                end = Offset(w * 0.95f, h * 0.91f),
                strokeWidth = 0.8.dp.toPx(),
            )
        }
        if (compact) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(20.dp),
                horizontalAlignment = Alignment.Start,
            ) {
                Box(Modifier.align(Alignment.CenterHorizontally)) {
                    HeroCover(comic)
                }
                Spacer(Modifier.height(16.dp))
                HeroText(
                    comic = comic,
                    sourceName = sourceName,
                    onSearchSelected = onSearchSelected,
                    onCopied = onCopied,
                    onActionMessage = onActionMessage,
                    onAuthorSearch = onAuthorSearch,
                )
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth().padding(24.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HeroCover(comic)
                Spacer(Modifier.width(22.dp))
                HeroText(
                    comic = comic,
                    sourceName = sourceName,
                    modifier = Modifier.weight(1f),
                    onSearchSelected = onSearchSelected,
                    onCopied = onCopied,
                    onActionMessage = onActionMessage,
                    onAuthorSearch = onAuthorSearch,
                )
            }
        }
    }
}

@Composable
private fun HeroCover(comic: Comic) {
    val coverShape = RoundedCornerShape(4.dp)
    MangaCover(
        title = comic.title,
        coverUrl = comic.coverUrl,
        modifier = Modifier
            .width(116.dp)
            .height(174.dp)
            .border(0.7.dp, DetailPalette.PanelInk.copy(alpha = 0.30f), coverShape),
        cornerRadius = 4.dp,
        contentDescription = DetailStrings.coverDescription(comic.title),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HeroText(
    comic: Comic,
    sourceName: String,
    modifier: Modifier = Modifier,
    onSearchSelected: ((String) -> Unit)? = null,
    onCopied: (() -> Unit)? = null,
    onActionMessage: ((String) -> Unit)? = null,
    onAuthorSearch: ((String) -> Unit)? = null,
) {
    val ink = DetailPalette.PanelInk
    val authorName = comic.creatorLine?.trim()?.takeIf { it.isNotEmpty() }
    val metaParts = buildList {
        if (comic.status != PublicationStatus.UNKNOWN) add(comic.status.label)
        comic.latestChapter?.trim()?.takeIf { it.isNotEmpty() }?.let { add(DetailStrings.heroLatest(it)) }
        comic.year?.takeIf { it > 0 }?.let { add(DetailStrings.heroYear(it)) }
    }
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .width(18.dp)
                    .height(2.dp)
                    .clip(RoundedCornerShape(1.dp))
                    .background(ink.copy(alpha = 0.55f)),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = DetailStrings.heroSource(sourceName),
                style = BaimiaoType.labelSmall.copy(letterSpacing = 1.2.sp),
                color = ink.copy(alpha = 0.76f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(8.dp))
        SelectableCopyText(
            text = comic.title,
            modifier = Modifier.semantics { heading() },
            style = BaimiaoType.displaySmall,
            color = ink,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            onSearchSelected = onSearchSelected,
            onCopied = onCopied,
            onActionMessage = onActionMessage,
        )
        val alt = comic.altTitle?.trim().orEmpty()
        if (alt.isNotEmpty()) {
            Text(
                text = alt,
                style = BaimiaoType.bodySmall,
                color = ink.copy(alpha = 0.70f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (authorName != null) {
                if (onAuthorSearch != null) {
                    HeroAuthorLink(
                        author = authorName,
                        onClick = { onAuthorSearch(authorName) },
                    )
                } else {
                    Text(
                        text = DetailStrings.heroAuthor(authorName),
                        style = BaimiaoType.bodyMedium,
                        color = ink.copy(alpha = 0.86f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else {
                Text(
                    text = DetailStrings.heroAuthor(DetailStrings.AUTHOR_UNKNOWN),
                    style = BaimiaoType.bodyMedium,
                    color = ink.copy(alpha = 0.86f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (metaParts.isNotEmpty()) {
                Text(
                    text = metaParts.joinToString(" · "),
                    style = BaimiaoType.bodyMedium,
                    color = ink.copy(alpha = 0.86f),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun HeroAuthorLink(
    author: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ink = DetailPalette.PanelInk
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(3.dp)
    val description = DetailStrings.authorSearchDescription(author)
    Row(
        modifier = modifier
            .clip(shape)
            .border(
                width = if (focused) 1.6.dp else 0.dp,
                color = if (focused) ink.copy(alpha = 0.9f) else Color.Transparent,
                shape = shape,
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClickLabel = description,
                onClick = onClick,
            )
            .semantics { contentDescription = description }
            .padding(horizontal = 2.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = DetailStrings.heroAuthor(author),
            style = BaimiaoType.bodyMedium,
            color = ink,
            textDecoration = TextDecoration.Underline,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun DetailActionsSection(
    comic: Comic,
    chapters: List<Chapter>,
    history: HistoryItem?,
    inBookshelf: Boolean,
    bookshelfBusy: Boolean,
    onToggleBookshelf: () -> Unit,
    onOpenReader: (String, String, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BaimiaoTheme.colors
    val primary = remember(chapters, history) { resolvePrimaryAction(chapters, history) }
    Column(modifier.fillMaxWidth().padding(top = 18.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BaimiaoButton(
                text = primary.label,
                onClick = {
                    val target = primary.chapter
                    if (target != null && target.isReadable) {
                        onOpenReader(comic.sourceId, comic.id, target.id)
                    }
                },
                modifier = Modifier.weight(1f),
                enabled = primary.chapter != null,
                leadingIcon = if (primary.chapter != null) Icons.Outlined.MenuBook else null,
                minHeight = 46.dp,
            )
            BookshelfToggle(
                inBookshelf = inBookshelf,
                enabled = !bookshelfBusy,
                onClick = onToggleBookshelf,
            )
        }
        if (history != null) {
            Spacer(Modifier.height(10.dp))
            val chapterName = Formatters.chapterLabel(history.chapterTitle, history.chapterNumber)
            val line = if (history.pageCount > 0) {
                DetailStrings.readingLine(chapterName, Formatters.pageLabel(history.pageIndex, history.pageCount))
            } else {
                DetailStrings.readingLineNoPages(chapterName)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(5.dp).clip(CircleShape).background(colors.seal))
                Spacer(Modifier.width(7.dp))
                Text(
                    text = line,
                    style = BaimiaoType.bodySmall,
                    color = colors.inkMuted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun BookshelfToggle(
    inBookshelf: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BaimiaoTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(4.dp)
    val bg = when {
        !enabled -> colors.rule
        inBookshelf -> colors.indigo
        else -> colors.paperRaised
    }
    val fg = when {
        !enabled -> colors.inkFaint
        inBookshelf -> colors.onIndigo
        else -> colors.ink
    }
    val borderColor = when {
        focused -> colors.seal
        inBookshelf -> colors.indigo
        else -> colors.rule
    }
    val borderWidth = when {
        focused -> 2.dp
        inBookshelf -> 1.2.dp
        else -> 0.8.dp
    }
    Row(
        modifier = modifier
            .heightIn(min = 46.dp)
            .clip(shape)
            .background(bg)
            .border(borderWidth, borderColor, shape)
            .toggleable(
                value = inBookshelf,
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Checkbox,
                onValueChange = { onClick() },
            )
            .semantics {
                contentDescription = if (inBookshelf) DetailStrings.REMOVE_FROM_SHELF_DESC else DetailStrings.ADD_TO_SHELF_DESC
            }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = if (inBookshelf) Icons.Outlined.Bookmark else Icons.Outlined.BookmarkBorder,
            contentDescription = null,
            tint = fg,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = if (inBookshelf) DetailStrings.IN_SHELF else DetailStrings.ADD_TO_SHELF,
            style = BaimiaoType.labelLarge,
            color = fg,
            maxLines = 1,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DetailInfoSection(
    comic: Comic,
    sourceName: String,
    supportsTagSearch: Boolean,
    onTagSearch: (String) -> Unit,
    onSearchSelected: (String) -> Unit,
    onCopied: () -> Unit,
    onActionMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BaimiaoTheme.colors
    val description = comic.description?.trim().orEmpty()
    var expanded by remember(comic.sourceId, comic.id, description) { mutableStateOf(false) }
    var overflowed by remember(comic.sourceId, comic.id, description) { mutableStateOf(false) }
    val canExpand = description.length > DetailStrings.DESCRIPTION_COLLAPSED_CHARS || overflowed
    val metaItems = remember(comic.sourceId, comic.id, sourceName, comic.status, comic.year, comic.altTitle, comic.artist) {
        buildList {
            add(DetailStrings.metaSource(sourceName))
            add(DetailStrings.metaStatus(comic.status.label))
            comic.year?.takeIf { it > 0 }?.let { add(DetailStrings.metaYear(it)) }
            comic.altTitle?.trim()?.takeIf { it.isNotEmpty() }?.let { add(DetailStrings.metaAltTitle(it)) }
            comic.artist?.trim()?.takeIf { it.isNotEmpty() }?.let { add(DetailStrings.metaArtist(it)) }
        }
    }
    val tags = remember(comic.tags) {
        comic.tags.asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(DetailStrings.MAX_VISIBLE_TAGS)
            .toList()
    }
    Column(modifier.fillMaxWidth().padding(top = 20.dp)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            metaItems.forEach { item ->
                val isAltTitle = item.startsWith(DetailStrings.META_ALT_PREFIX)
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(3.dp))
                        .background(colors.paperRaised)
                        .border(0.6.dp, colors.rule, RoundedCornerShape(3.dp))
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = item,
                        style = BaimiaoType.labelMedium,
                        color = colors.inkMuted,
                        maxLines = if (isAltTitle) 2 else 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = if (isAltTitle) Modifier.widthIn(max = 420.dp) else Modifier,
                    )
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        if (description.isEmpty()) {
            Text(
                text = DetailStrings.NO_DESCRIPTION,
                style = BaimiaoType.bodyMedium,
                color = colors.inkFaint,
            )
        } else {
            SelectableCopyText(
                text = description,
                style = BaimiaoType.bodyMedium,
                color = colors.inkMuted,
                maxLines = if (expanded) Int.MAX_VALUE else DetailStrings.DESCRIPTION_COLLAPSED_LINES,
                overflow = if (expanded) TextOverflow.Clip else TextOverflow.Ellipsis,
                onTextLayout = { result ->
                    if (!expanded) {
                        val hasOverflow = result.hasVisualOverflow
                        if (hasOverflow != overflowed) overflowed = hasOverflow
                    }
                },
                onSearchSelected = onSearchSelected,
                onCopied = onCopied,
                onActionMessage = onActionMessage,
            )
            if (canExpand) {
                BaimiaoTextButton(
                    text = if (expanded) DetailStrings.COLLAPSE_DESCRIPTION else DetailStrings.EXPAND_DESCRIPTION,
                    onClick = { expanded = !expanded },
                    modifier = Modifier.offset(x = (-8).dp),
                )
            }
        }
        if (tags.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                tags.forEach { tag ->
                    val query = normalizeTagQuery(tag)
                    if (query != null) {
                        DetailTagLink(
                            query = query,
                            supported = supportsTagSearch,
                            onClick = { onTagSearch(query) },
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        Hairline(color = colors.rule)
    }
}

@Composable
private fun DetailTagLink(
    query: String,
    supported: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BaimiaoTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(3.dp)
    val label = "#$query"
    val description = DetailStrings.tagSearchDescription(label)
    Box(
        modifier = modifier
            .clip(shape)
            .border(
                width = if (focused) 1.6.dp else 0.dp,
                color = if (focused) colors.indigo else Color.Transparent,
                shape = shape,
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClickLabel = description,
                onClick = onClick,
            )
            .semantics {
                contentDescription = description
                if (!supported) stateDescription = DetailStrings.TAG_SEARCH_UNSUPPORTED
            }
            .padding(horizontal = 2.dp, vertical = 2.dp),
    ) {
        Text(
            text = label,
            style = BaimiaoType.labelSmall,
            color = if (focused) colors.indigo else colors.inkMuted,
            textDecoration = TextDecoration.Underline,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun DetailLoadingView(initialComic: Comic?, sourceName: String, modifier: Modifier = Modifier) {
    val colors = BaimiaoTheme.colors
    val pulse = rememberSkeletonPulse()
    Column(
        modifier = modifier.verticalScroll(rememberScrollState()).padding(horizontal = 28.dp, vertical = 16.dp),
    ) {
        if (initialComic != null) {
            DetailHero(comic = initialComic, sourceName = sourceName)
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 250.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(colors.paperRaised.copy(alpha = pulse))
                    .border(0.6.dp, colors.rule, RoundedCornerShape(6.dp))
                    .padding(24.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .width(116.dp)
                            .height(174.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(colors.rule.copy(alpha = pulse)),
                    )
                    Spacer(Modifier.width(22.dp))
                    Column(Modifier.weight(1f)) {
                        SkeletonBar(widthFraction = 0.32f, height = 11.dp, pulse = pulse)
                        Spacer(Modifier.height(14.dp))
                        SkeletonBar(widthFraction = 0.78f, height = 24.dp, pulse = pulse)
                        Spacer(Modifier.height(10.dp))
                        SkeletonBar(widthFraction = 0.52f, height = 24.dp, pulse = pulse)
                        Spacer(Modifier.height(16.dp))
                        SkeletonBar(widthFraction = 0.46f, height = 12.dp, pulse = pulse)
                    }
                }
            }
        }
        Spacer(Modifier.height(18.dp))
        InlineLoading(text = DetailStrings.LOADING_DETAIL)
        Spacer(Modifier.height(16.dp))
        SkeletonBar(widthFraction = 1f, height = 16.dp, pulse = pulse)
        Spacer(Modifier.height(8.dp))
        SkeletonBar(widthFraction = 0.92f, height = 16.dp, pulse = pulse)
        Spacer(Modifier.height(8.dp))
        SkeletonBar(widthFraction = 0.64f, height = 16.dp, pulse = pulse)
        Spacer(Modifier.height(22.dp))
        Hairline()
        Spacer(Modifier.height(18.dp))
        SkeletonBar(widthFraction = 0.24f, height = 20.dp, pulse = pulse)
        Spacer(Modifier.height(12.dp))
        repeat(4) { index ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(24.dp).clip(CircleShape).background(colors.rule.copy(alpha = pulse)))
                Spacer(Modifier.width(12.dp))
                SkeletonBar(
                    widthFraction = if (index % 2 == 0) 0.72f else 0.55f,
                    height = 16.dp,
                    pulse = pulse,
                )
            }
        }
    }
}

@Composable
private fun DetailErrorView(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        ErrorState(
            title = DetailStrings.ERROR_TITLE,
            message = message,
            onRetry = onRetry,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 28.dp),
        )
    }
}

@Composable
private fun SkeletonBar(
    widthFraction: Float,
    height: Dp,
    pulse: Float,
    modifier: Modifier = Modifier,
) {
    val colors = BaimiaoTheme.colors
    Box(
        modifier = modifier
            .fillMaxWidth(widthFraction)
            .height(height)
            .clip(RoundedCornerShape(3.dp))
            .background(colors.rule.copy(alpha = pulse)),
    )
}

@Composable
private fun rememberSkeletonPulse(): Float {
    val transition = rememberInfiniteTransition(label = "detailSkeleton")
    val pulse by transition.animateFloat(
        initialValue = 0.45f,
        targetValue = 0.85f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "detailSkeletonAlpha",
    )
    return pulse
}

private fun isChapterRead(
    chapter: Chapter,
    progress: Map<String, ChapterProgress>,
    history: HistoryItem?,
): Boolean {
    val entry = progress[chapter.id]
    if (entry != null && entry.isRead) return true
    return history != null &&
        history.chapterId == chapter.id &&
        history.pageCount > 0 &&
        history.pageIndex >= history.pageCount - 1
}

private data class PrimaryAction(val label: String, val chapter: Chapter?)

private fun resolvePrimaryAction(chapters: List<Chapter>, history: HistoryItem?): PrimaryAction {
    if (chapters.isEmpty()) return PrimaryAction(DetailStrings.PRIMARY_NONE, null)
    val historyChapter = history?.chapterId?.let { id -> chapters.firstOrNull { it.id == id } }
    if (historyChapter != null && historyChapter.isReadable) {
        return PrimaryAction(DetailStrings.PRIMARY_CONTINUE, historyChapter)
    }
    val firstReadable = chapters.firstOrNull { it.isReadable }
    return if (firstReadable != null) {
        PrimaryAction(DetailStrings.PRIMARY_START, firstReadable)
    } else {
        PrimaryAction(DetailStrings.PRIMARY_NONE, null)
    }
}

private class CoordinatesRef {
    var coordinates: LayoutCoordinates? = null
}

private object DetailPalette {
    val Panel = Color(0xFF263A57)
    val PanelInk = Color(0xFFF6F2E8)
}

private object DetailStrings {
    const val PAGE_TITLE = "作品详情"
    const val DOWNLOAD_MANAGER = "下载管理"
    const val LOADING_DETAIL = "正在翻开作品…"
    const val ERROR_TITLE = "没能翻开作品"
    const val UNKNOWN_ERROR = "加载作品详情时出现了问题，请稍后重试。"
    const val UNSUPPORTED_SOURCE = "不支持的内容源，无法打开该作品。"
    const val OFFLINE_BANNER = "当前离线，正在显示已保存的作品信息，仅已下载章节可离线阅读"
    const val PRIMARY_CONTINUE = "继续阅读"
    const val PRIMARY_START = "开始阅读"
    const val PRIMARY_NONE = "暂无可读章节"
    const val IN_SHELF = "在书架"
    const val ADD_TO_SHELF = "加入书架"
    const val ADD_TO_SHELF_DESC = "加入书架"
    const val REMOVE_FROM_SHELF_DESC = "从书架移除"
    const val ADDED_TO_SHELF = "已加入书架"
    const val REMOVED_FROM_SHELF = "已移出书架"
    const val MARKED_READ = "已标记为已读"
    const val MARKED_UNREAD = "已标记为未读"
    const val DOWNLOAD_ENQUEUED = "已加入下载队列"
    const val DOWNLOAD_UNSUPPORTED = "该章节暂不支持离线下载。"
    const val DOWNLOAD_COMPLETED_HINT = "已下载，可在下载管理中查看"
    const val NO_DESCRIPTION = "暂无简介。"
    const val EXPAND_DESCRIPTION = "展开简介"
    const val COLLAPSE_DESCRIPTION = "收起简介"
    const val AUTHOR_UNKNOWN = "未知"
    const val AUTHOR_SEARCH_UNSUPPORTED = "该内容源暂不支持按作者搜索"
    const val TAG_SEARCH_UNSUPPORTED = "该内容源暂不支持按标签搜索"
    const val COPIED_SELECTION = "已复制所选文字"
    const val CHAPTERS_TITLE = "章节"
    const val CHAPTERS_EMPTY_SUBTITLE = "暂无章节"
    const val CHAPTERS_EMPTY_TITLE = "暂无可读章节"
    const val CHAPTERS_EMPTY_MESSAGE = "该来源当前没有提供可阅读的章节。"
    const val ORDER_DESC = "倒序"
    const val ORDER_ASC = "正序"
    const val BATCH_SELECT = "批量选择"
    const val CANCEL_SELECTION = "取消选择"
    const val SELECT_ALL = "全选"
    const val UNSELECT_ALL = "取消全选"
    const val MARK_READ = "标为已读"
    const val MARK_UNREAD = "标为未读"
    const val DONE = "完成"
    const val BATCH_UPDATING = "正在更新…"
    const val CHAPTER_SEARCH_HINT = "搜索章节标题或话数"
    const val CLEAR_CHAPTER_SEARCH = "清除章节搜索"
    const val CHAPTER_NO_MATCH_TITLE = "没有匹配的章节"
    const val PAGE_FIRST = "首页"
    const val PAGE_PREVIOUS = "上一页"
    const val PAGE_NEXT = "下一页"
    const val PAGE_LAST = "尾页"
    const val PAGE_JUMP = "跳转"
    const val JUMP_DIALOG_TITLE = "跳转章节页"
    const val JUMP_PAGE_LABEL = "页码"
    const val JUMP_PAGE_SIZE_LABEL = "每页条数（5–20）"
    const val JUMP_EMPTY_PLACEHOLDER = "输入数字"
    const val JUMP_INVALID_PAGE_HINT = "页码无效，将保持当前页"
    const val CANCEL = "取消"
    const val JUMP_ACTION = "跳转"
    const val DESCRIPTION_COLLAPSED_LINES = 4
    const val DESCRIPTION_COLLAPSED_CHARS = 110
    const val MAX_VISIBLE_TAGS = 8
    const val META_ALT_PREFIX = "别名："

    fun heroSource(sourceName: String) = "来源 · $sourceName"
    fun heroAuthor(author: String) = "作者：$author"
    fun heroLatest(latest: String) = "更新至 $latest"
    fun heroYear(year: Int) = "$year 年"
    fun coverDescription(title: String) = "《$title》封面"
    fun authorSearchDescription(author: String) = "搜索作者：$author"
    fun tagSearchDescription(label: String) = "搜索标签 $label"
    fun readingLine(chapterName: String, pageLabel: String) = "读到 $chapterName · $pageLabel"
    fun readingLineNoPages(chapterName: String) = "读到 $chapterName"
    fun operationFailed(reason: String) = "操作失败：$reason"
    fun downloadFailed(reason: String) = "下载操作失败：$reason"
    fun batchOperationFailed(reason: String) = "批量操作失败：$reason"
    fun chaptersSubtitle(read: Int, total: Int) = "共 $total 话 · 已读 $read 话"
    fun chapterSearchSubtitle(matched: Int, total: Int, read: Int) = "匹配 $matched / $total 话 · 已读 $read 话"
    fun chapterNoMatchMessage(query: String) = "没有找到与“$query”匹配的章节，试试其它标题或话数。"
    fun selectedChapters(count: Int) = "已选 $count 话"
    fun batchMarkedRead(count: Int) = "已将 $count 话标为已读"
    fun batchMarkedUnread(count: Int) = "已将 $count 话标为未读"
    fun pageIndicator(current: Int, total: Int) = "第 $current / $total 页"
    fun jumpDialogInfo(currentPage: Int, currentPageCount: Int, previewSize: Int, previewPageCount: Int) =
        "当前第 $currentPage 页，共 $currentPageCount 页；每页 $previewSize 条时共 $previewPageCount 页"
    fun jumpEmptyPageHint(currentPage: Int) = "留空则保持当前第 $currentPage 页"
    fun jumpClampedPageHint(page: Int) = "超出范围，将跳转到第 $page 页"
    fun jumpEmptySizeHint(currentSize: Int) = "留空则保持每页 $currentSize 条"
    fun jumpClampedSizeHint(size: Int) = "每页条数需在 5–20 之间，将按 $size 条处理"
    fun jumpedTo(page: Int, size: Int) = "已跳转到第 $page 页，每页 $size 条"
    fun metaSource(sourceName: String) = "来源：$sourceName"
    fun metaStatus(label: String) = "状态：$label"
    fun metaYear(year: Int) = "年份：$year 年"
    fun metaAltTitle(title: String) = "$META_ALT_PREFIX$title"
    fun metaArtist(artist: String) = "画师：$artist"
    fun tagsDescription(tags: List<String>) = "标签：" + tags.joinToString("、")
}
