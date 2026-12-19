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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bookmark
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.MenuBook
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.baimiao.desktop.AppContainer
import com.baimiao.desktop.core.Formatters
import com.baimiao.desktop.core.model.Chapter
import com.baimiao.desktop.core.model.ChapterOrdering
import com.baimiao.desktop.core.model.Comic
import com.baimiao.desktop.core.model.PublicationStatus
import com.baimiao.desktop.core.model.SourceErrorMessages
import com.baimiao.desktop.data.DetailData
import com.baimiao.desktop.data.db.ChapterProgress
import com.baimiao.desktop.data.db.HistoryItem
import com.baimiao.desktop.data.download.DownloadTask
import com.baimiao.desktop.ui.components.BaimiaoButton
import com.baimiao.desktop.ui.components.BaimiaoIconButton
import com.baimiao.desktop.ui.components.BaimiaoTextButton
import com.baimiao.desktop.ui.components.EmptyState
import com.baimiao.desktop.ui.components.ErrorState
import com.baimiao.desktop.ui.components.Hairline
import com.baimiao.desktop.ui.components.InlineLoading
import com.baimiao.desktop.ui.components.LocalImageLoader
import com.baimiao.desktop.ui.components.MangaCover
import com.baimiao.desktop.ui.components.OfflineBanner
import com.baimiao.desktop.ui.components.SectionTitle
import com.baimiao.desktop.ui.components.SubpageHeader
import com.baimiao.desktop.ui.theme.BaimiaoTheme
import com.baimiao.desktop.ui.theme.BaimiaoType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * 作品详情：靛蓝编辑面板头图、继续/开始阅读、书架开关、可展开简介、章节排序/已读/未读/下载动作。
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
    onMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BaimiaoTheme.colors
    val scope = rememberCoroutineScope()
    val currentOnMessage by rememberUpdatedState(onMessage)
    val currentOnOpenReader by rememberUpdatedState(onOpenReader)
    val source = remember(container, sourceId) { container.sources.get(sourceId) }
    val sourceName = source?.name ?: sourceId
    val canDownload = source?.capabilities?.supportsDownload == true

    var loading by remember(sourceId, mangaId) { mutableStateOf(true) }
    var loadError by remember(sourceId, mangaId) { mutableStateOf<String?>(null) }
    var retryTick by remember(sourceId, mangaId) { mutableStateOf(0) }
    var detail by remember(sourceId, mangaId) { mutableStateOf<DetailData?>(null) }
    var inBookshelf by remember(sourceId, mangaId) { mutableStateOf(false) }
    var bookshelfBusy by remember(sourceId, mangaId) { mutableStateOf(false) }
    var history by remember(sourceId, mangaId) { mutableStateOf<HistoryItem?>(null) }
    var progressMap by remember(sourceId, mangaId) { mutableStateOf<Map<String, ChapterProgress>>(emptyMap()) }
    var chapterDescending by remember(sourceId, mangaId) { mutableStateOf(true) }

    val downloadTasks by container.downloadManager.tasks.collectAsState()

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

    CompositionLocalProvider(LocalImageLoader provides container.imageLoader) {
    Box(modifier = modifier.fillMaxSize().background(colors.paper)) {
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
                    inBookshelf = inBookshelf,
                    bookshelfBusy = bookshelfBusy,
                    history = history,
                    progressMap = progressMap,
                    chapterDescending = chapterDescending,
                    onToggleSort = { chapterDescending = !chapterDescending },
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
    }
    }
}

@Composable
private fun DetailLoadedContent(
    detail: DetailData,
    sourceName: String,
    canDownload: Boolean,
    inBookshelf: Boolean,
    bookshelfBusy: Boolean,
    history: HistoryItem?,
    progressMap: Map<String, ChapterProgress>,
    chapterDescending: Boolean,
    onToggleSort: () -> Unit,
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
    val orderedChapters = remember(chapters, chapterDescending) {
        ChapterOrdering.sorted(chapters, descending = chapterDescending)
    }
    val readCount = remember(chapters, progressMap, history) {
        chapters.count { chapter -> isChapterRead(chapter, progressMap, history) }
    }
    val taskByChapter = remember(downloadTasks, comic.sourceId, comic.id) {
        downloadTasks
            .filter { it.sourceId == comic.sourceId && it.comicId == comic.id }
            .associateBy { it.chapterId }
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
            DetailHero(comic = comic, sourceName = sourceName)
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
            DetailInfoSection(comic = comic, sourceName = sourceName)
        }
        item(key = "chapters-header") {
            Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                SectionTitle(
                    title = DetailStrings.CHAPTERS_TITLE,
                    subtitle = if (chapters.isEmpty()) {
                        DetailStrings.CHAPTERS_EMPTY_SUBTITLE
                    } else {
                        DetailStrings.chaptersSubtitle(read = readCount, total = chapters.size)
                    },
                    actionText = if (chapters.size > 1) {
                        if (chapterDescending) DetailStrings.ORDER_DESC else DetailStrings.ORDER_ASC
                    } else {
                        null
                    },
                    onAction = if (chapters.size > 1) onToggleSort else null,
                )
                Hairline(color = colors.rule)
            }
        }
        if (chapters.isEmpty()) {
            item(key = "chapters-empty") {
                EmptyState(
                    title = DetailStrings.CHAPTERS_EMPTY_TITLE,
                    message = DetailStrings.CHAPTERS_EMPTY_MESSAGE,
                )
            }
        } else {
            itemsIndexed(
                items = orderedChapters,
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
                )
            }
        }
    }
}

@Composable
private fun DetailHero(comic: Comic, sourceName: String, modifier: Modifier = Modifier) {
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
                HeroText(comic = comic, sourceName = sourceName)
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth().padding(24.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                HeroCover(comic)
                Spacer(Modifier.width(22.dp))
                HeroText(comic = comic, sourceName = sourceName, modifier = Modifier.weight(1f))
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

@Composable
private fun HeroText(comic: Comic, sourceName: String, modifier: Modifier = Modifier) {
    val ink = DetailPalette.PanelInk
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
        Text(
            text = comic.title,
            style = BaimiaoType.displaySmall,
            color = ink,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.semantics { heading() },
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
        val metaParts = buildList {
            add(DetailStrings.heroAuthor(comic.author?.trim()?.takeIf { it.isNotEmpty() } ?: DetailStrings.AUTHOR_UNKNOWN))
            if (comic.status != PublicationStatus.UNKNOWN) add(comic.status.label)
            comic.latestChapter?.trim()?.takeIf { it.isNotEmpty() }?.let { add(DetailStrings.heroLatest(it)) }
            comic.year?.takeIf { it > 0 }?.let { add(DetailStrings.heroYear(it)) }
        }
        Text(
            text = metaParts.joinToString(" · "),
            style = BaimiaoType.bodyMedium,
            color = ink.copy(alpha = 0.86f),
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 10.dp),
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
private fun DetailInfoSection(comic: Comic, sourceName: String, modifier: Modifier = Modifier) {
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
            Text(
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
            Text(
                text = tags.joinToString("  ") { "#$it" },
                style = BaimiaoType.labelSmall,
                color = colors.inkMuted,
                modifier = Modifier.semantics { contentDescription = DetailStrings.tagsDescription(tags) },
            )
        }
        Spacer(Modifier.height(16.dp))
        Hairline(color = colors.rule)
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
    const val CHAPTERS_TITLE = "章节"
    const val CHAPTERS_EMPTY_SUBTITLE = "暂无章节"
    const val CHAPTERS_EMPTY_TITLE = "暂无可读章节"
    const val CHAPTERS_EMPTY_MESSAGE = "该来源当前没有提供可阅读的章节。"
    const val ORDER_DESC = "倒序"
    const val ORDER_ASC = "正序"
    const val DESCRIPTION_COLLAPSED_LINES = 4
    const val DESCRIPTION_COLLAPSED_CHARS = 110
    const val MAX_VISIBLE_TAGS = 10
    const val META_ALT_PREFIX = "别名："

    fun heroSource(sourceName: String) = "来源 · $sourceName"
    fun heroAuthor(author: String) = "作者：$author"
    fun heroLatest(latest: String) = "更新至 $latest"
    fun heroYear(year: Int) = "$year 年"
    fun coverDescription(title: String) = "《$title》封面"
    fun readingLine(chapterName: String, pageLabel: String) = "读到 $chapterName · $pageLabel"
    fun readingLineNoPages(chapterName: String) = "读到 $chapterName"
    fun operationFailed(reason: String) = "操作失败：$reason"
    fun downloadFailed(reason: String) = "下载操作失败：$reason"
    fun chaptersSubtitle(read: Int, total: Int) = "共 $total 话 · 已读 $read 话"
    fun metaSource(sourceName: String) = "来源：$sourceName"
    fun metaStatus(label: String) = "状态：$label"
    fun metaYear(year: Int) = "年份：$year 年"
    fun metaAltTitle(title: String) = "$META_ALT_PREFIX$title"
    fun metaArtist(artist: String) = "画师：$artist"
    fun tagsDescription(tags: List<String>) = "标签：" + tags.joinToString("、")
}
