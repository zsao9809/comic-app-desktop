package com.baimiao.desktop.ui.screens.reader

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.FullscreenExit
import androidx.compose.material.icons.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.List
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil3.ImageLoader
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import com.baimiao.desktop.AppContainer
import com.baimiao.desktop.core.reader.DividerEntry
import com.baimiao.desktop.core.reader.PageEntry
import com.baimiao.desktop.core.reader.READER_ZOOM_DOUBLE_TAP_SCALE
import com.baimiao.desktop.core.reader.READER_ZOOM_MAX
import com.baimiao.desktop.core.reader.READER_ZOOM_MIN
import com.baimiao.desktop.core.reader.READER_ZOOM_THRESHOLD
import com.baimiao.desktop.core.reader.ReaderEntry
import com.baimiao.desktop.core.reader.ReaderSeekDraft
import com.baimiao.desktop.core.reader.ReaderZoomTarget
import com.baimiao.desktop.core.reader.ReaderZoomTransform
import com.baimiao.desktop.core.reader.SeekGeneration
import com.baimiao.desktop.core.reader.SeekTarget
import com.baimiao.desktop.core.reader.buildReaderEntries
import com.baimiao.desktop.core.reader.clampReaderZoomOffset
import com.baimiao.desktop.core.reader.findSeekIndex
import com.baimiao.desktop.core.reader.interpolateReaderZoom
import com.baimiao.desktop.core.reader.nextChapterPrefetchUrls
import com.baimiao.desktop.core.reader.normalizeDraft
import com.baimiao.desktop.core.reader.pageLabel
import com.baimiao.desktop.core.reader.previewPageIndex
import com.baimiao.desktop.core.reader.readerDoubleTapTarget
import com.baimiao.desktop.core.reader.readerSeekBarDrag
import com.baimiao.desktop.core.reader.readerSeekBarFinish
import com.baimiao.desktop.core.reader.readerWheelZoomTarget
import com.baimiao.desktop.core.reader.restoreVerticalPosition
import com.baimiao.desktop.core.reader.settledPageIndex
import com.baimiao.desktop.core.reader.shouldClearActiveSeekTarget
import com.baimiao.desktop.core.reader.shouldPreloadNextVertical
import com.baimiao.desktop.core.reader.shouldPreloadPreviousVertical
import com.baimiao.desktop.core.reader.stateDescription
import com.baimiao.desktop.core.reader.value as seekBarValue
import com.baimiao.desktop.data.db.ChapterProgress
import com.baimiao.desktop.data.settings.AppSettings
import com.baimiao.desktop.data.settings.ImageFit
import com.baimiao.desktop.data.settings.ReaderBackground
import com.baimiao.desktop.data.settings.ReaderMode
import com.baimiao.desktop.data.settings.ReadingDirection
import com.baimiao.desktop.ui.components.LocalImageLoader
import com.baimiao.desktop.ui.theme.BaimiaoSerif
import com.baimiao.desktop.ui.theme.BaimiaoType
import com.baimiao.desktop.ui.theme.ReaderPalette
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

private const val READER_SWIPE_TURN_THRESHOLD_DP = 64
private const val READER_SCROLL_TURN_COOLDOWN_MS = 180L

private class ReaderScrollTurnState {
    var accumulated = 0f
    var turn: PageTurn = PageTurn.NONE
    var lastTurnAtMs = 0L
    var hasTurned = false

    fun reset() {
        accumulated = 0f
        turn = PageTurn.NONE
    }
}

private class ReaderChromeMouseMoveState {
    var lastTouchAtMs: Long? = null
}

private enum class ReaderPanel { CATALOG, SETTINGS }

private object ReaderStrings {
    const val loading = "正在翻开"
    const val loadFailedTitle = "这一页没能打开"
    const val retry = "重新加载"
    const val back = "返回"
    const val catalog = "章节目录"
    const val settings = "阅读设置"
    const val close = "关闭"
    const val retryShort = "重试"
    const val chapterSwitching = "正在翻开下一话…"
    const val offline = "离线"
    const val enterFullscreen = "进入全屏"
    const val exitFullscreen = "退出全屏"
    const val prevChapter = "上一话"
    const val nextChapter = "下一话"
    const val prevPage = "上一页"
    const val nextPage = "下一页"
    const val settingsNote = "修改会立即生效，也会成为下次阅读的默认设置。"
    const val catalogEmpty = "暂无可读章节。"
    const val catalogSearchHint = "搜索章节标题或话数"
    const val catalogNoMatch = "没有匹配的章节"
}

@Composable
fun ReaderScreen(
    container: AppContainer,
    sourceId: String,
    mangaId: String,
    initialChapterId: String?,
    isFullscreen: Boolean,
    onBack: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onMessage: (String) -> Unit,
    isWindowVisible: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val settings by container.settingsStore.state.collectAsState()
    val readerSettings = settings.reader
    val palette = remember(readerSettings.background) { ReaderPalette.of(readerSettings.background) }
    val scope = rememberCoroutineScope()
    val imageLoader = LocalImageLoader.current
    val controller = remember(sourceId, mangaId, initialChapterId) {
        ReaderSessionController(container, sourceId, mangaId, initialChapterId, scope, onMessage)
    }
    var retryTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(controller, retryTick) {
        if (retryTick == 0) controller.start() else controller.retryInitial()
    }
    DisposableEffect(controller) {
        onDispose {
            runCatching { controller.recordCurrentProgress() }
            container.scope.launch { runCatching { container.catalog.flushProgress(2_000L) } }
        }
    }
    DisposableEffect(Unit) {
        onDispose { container.keepAwake.release() }
    }
    DisposableEffect(readerSettings.keepAwake, isWindowVisible) {
        val held = readerSettings.keepAwake && isWindowVisible
        if (held) container.keepAwake.acquire()
        onDispose { if (held) container.keepAwake.release() }
    }

    val chapter = controller.activeChapter
    if (controller.loading) {
        ReaderInitialState(
            palette = palette,
            loading = true,
            message = null,
            modifier = modifier,
            onBack = onBack,
            onRetry = {},
        )
        return
    }
    if (controller.initialError != null || chapter == null || controller.pages.isEmpty()) {
        ReaderInitialState(
            palette = palette,
            loading = false,
            message = controller.initialError ?: "暂无可读章节。",
            modifier = modifier,
            onBack = onBack,
            onRetry = { retryTick += 1 },
        )
        return
    }

    ReaderContent(
        container = container,
        controller = controller,
        settings = settings,
        palette = palette,
        imageLoader = imageLoader,
        isFullscreen = isFullscreen,
        onBack = onBack,
        onToggleFullscreen = onToggleFullscreen,
        modifier = modifier,
    )
}

@Composable
private fun ReaderInitialState(
    palette: ReaderPalette,
    loading: Boolean,
    message: String?,
    modifier: Modifier,
    onBack: () -> Unit,
    onRetry: () -> Unit,
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(palette.canvas)
            .focusRequester(focus)
            .focusable()
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && event.key == Key.Escape) {
                    onBack()
                    true
                } else {
                    false
                }
            },
    ) {
        ReaderChromeButton(
            icon = Icons.Outlined.ArrowBack,
            description = ReaderStrings.back,
            onClick = onBack,
            palette = palette,
            modifier = Modifier.align(Alignment.TopStart).padding(10.dp),
        )
        Column(
            modifier = Modifier.align(Alignment.Center).padding(horizontal = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (loading) {
                Text(ReaderStrings.loading, fontFamily = BaimiaoSerif, fontSize = 28.sp, color = palette.ink)
                Spacer(Modifier.height(18.dp))
                CircularProgressIndicator(modifier = Modifier.size(22.dp), color = palette.accent, strokeWidth = 1.6.dp)
            } else {
                Text(
                    ReaderStrings.loadFailedTitle,
                    fontFamily = BaimiaoSerif,
                    fontSize = 28.sp,
                    lineHeight = 38.sp,
                    color = palette.ink,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    message ?: "加载失败，请稍后重试。",
                    style = BaimiaoType.bodyMedium,
                    color = palette.ink.copy(alpha = 0.68f),
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(20.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ReaderTextAction(text = ReaderStrings.retry, onClick = onRetry, palette = palette, accent = true)
                    ReaderTextAction(text = ReaderStrings.back, onClick = onBack, palette = palette)
                }
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun ReaderContent(
    container: AppContainer,
    controller: ReaderSessionController,
    settings: AppSettings,
    palette: ReaderPalette,
    imageLoader: ImageLoader,
    isFullscreen: Boolean,
    onBack: () -> Unit,
    onToggleFullscreen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val readerSettings = settings.reader
    val mode = readerSettings.mode
    val direction = readerSettings.direction
    val pageGap = readerSettings.pageGapDp
    val scope = rememberCoroutineScope()
    val chapter = controller.activeChapter ?: return
    val activePages = controller.pages
    val totalPages = activePages.size
    val atEndPage = controller.isLastChapter && controller.currentPage >= totalPages - 1

    val entries = remember(controller.sections) { buildReaderEntries(controller.sections.map { it.loaded }) }
    val modelsByKey = remember(controller.sections) {
        buildMap<String, ReaderPageModel> {
            controller.sections.forEach { section -> putAll(section.models) }
        }
    }
    val listState = remember(controller.windowVersion) { LazyListState(0, 0) }
    // The vertical observers below stay alive across section updates and resolve indices against
    // the latest entries; prepending a previous chapter shifts indices while the LazyColumn keeps
    // the visible key anchored, so a stale entries capture would report the wrong page.
    val latestEntries by rememberUpdatedState(entries)
    val scrollTurnState = remember { ReaderScrollTurnState() }
    val chromeMouseMoveState = remember { ReaderChromeMouseMoveState() }

    val readerFocus = remember { FocusRequester() }
    val panelFocus = remember { FocusRequester() }
    var chromeVisible by remember { mutableStateOf(true) }
    var interactionTick by remember { mutableIntStateOf(0) }
    var panel by remember { mutableStateOf<ReaderPanel?>(null) }
    var scrubbing by remember { mutableStateOf(false) }
    var activeSeekTarget by remember { mutableStateOf<SeekTarget?>(null) }
    val seekGen = remember { SeekGeneration() }
    var seekJob by remember { mutableStateOf<Job?>(null) }
    var draft by remember(chapter.id, totalPages) { mutableStateOf(ReaderSeekDraft()) }
    var resetTick by remember { mutableIntStateOf(0) }
    var verticalReportingEnabled by remember { mutableStateOf(false) }
    var catalogProgress by remember { mutableStateOf<Map<String, ChapterProgress>>(emptyMap()) }
    var lastMode by remember { mutableStateOf(mode) }

    // Zoom state and animator.
    var zoom by remember { mutableStateOf(ReaderZoomTransform(1f, 0f, 0f)) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var zoomJob by remember { mutableStateOf<Job?>(null) }
    var zoomGen by remember { mutableIntStateOf(0) }
    val isZoomed = zoom.scale > READER_ZOOM_THRESHOLD

    fun touch() {
        chromeVisible = true
        interactionTick += 1
    }

    fun cancelZoomAnimation() {
        zoomGen += 1
        zoomJob?.cancel()
        zoomJob = null
    }

    fun resetZoomInstant() {
        cancelZoomAnimation()
        zoom = ReaderZoomTransform(1f, 0f, 0f)
    }

    fun animateZoom(target: ReaderZoomTarget) {
        cancelZoomAnimation()
        val generation = zoomGen
        val from = zoom
        zoomJob = scope.launch {
            animate(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = tween(durationMillis = target.durationMillis.coerceAtLeast(1), easing = FastOutSlowInEasing),
            ) { progress, _ ->
                if (zoomGen == generation) {
                    zoom = interpolateReaderZoom(
                        from.scale, from.offsetX, from.offsetY,
                        target.scale, target.offsetX, target.offsetY,
                        progress,
                    )
                }
            }
            if (zoomGen == generation) {
                zoom = target.asTransform()
                zoomJob = null
            }
        }
    }

    fun clearSeekState() {
        seekGen.begin()
        seekJob?.cancel()
        seekJob = null
        activeSeekTarget = null
        scrubbing = false
        draft = ReaderSeekDraft()
    }

    fun nextPageFromUi() {
        clearSeekState()
        touch()
        controller.goNextPage()
    }

    fun prevPageFromUi() {
        clearSeekState()
        touch()
        controller.goPreviousPage()
    }

    fun nextChapterFromUi() {
        clearSeekState()
        touch()
        controller.goNextChapter()
    }

    fun prevChapterFromUi() {
        clearSeekState()
        touch()
        controller.goPreviousChapter()
    }

    fun submitSeek(target: SeekTarget) {
        activeSeekTarget = target
        seekJob?.cancel()
        seekJob = null
        val token = seekGen.begin()
        scrubbing = false
        resetTick += 1
        touch()
        if (mode == ReaderMode.PAGED) {
            if (target.chapterId == chapter.id) {
                controller.setPagedPage(target.pageIndex)
            } else {
                activeSeekTarget = null
                draft = ReaderSeekDraft()
                val targetChapter = controller.chapters.firstOrNull { it.id == target.chapterId }
                if (targetChapter != null) controller.openChapter(targetChapter, target.pageIndex)
            }
            return
        }
        val index = findSeekIndex(entries, target)
        if (index < 0) {
            activeSeekTarget = null
            draft = ReaderSeekDraft()
            return
        }
        seekJob = scope.launch {
            var completed = false
            try {
                listState.animateScrollToItem(index)
                completed = true
            } finally {
                if (seekGen.isCurrent(token)) {
                    seekJob = null
                    if (!completed) activeSeekTarget = null
                }
            }
        }
    }

    fun scrollViewport(forward: Boolean, fraction: Float = 0.88f) {
        val viewport = listState.layoutInfo.viewportSize.height.takeIf { it > 0 } ?: containerSize.height
        if (viewport <= 0) return
        clearSeekState()
        touch()
        scope.launch {
            listState.animateScrollBy((if (forward) 1f else -1f) * viewport.toFloat() * fraction)
        }
    }

    fun zoomByStep(factor: Float) {
        if (containerSize.width <= 0 || containerSize.height <= 0) return
        touch()
        val targetScale = (zoom.scale * factor).coerceIn(READER_ZOOM_MIN, READER_ZOOM_MAX)
        val target = readerWheelZoomTarget(
            currentScale = zoom.scale,
            currentOffsetX = zoom.offsetX,
            currentOffsetY = zoom.offsetY,
            targetScale = targetScale,
            anchorX = containerSize.width / 2f,
            anchorY = containerSize.height / 2f,
            width = containerSize.width.toFloat(),
            height = containerSize.height.toFloat(),
        )
        animateZoom(target)
    }

    // Mode changes: rebuild sections and reset zoom.
    LaunchedEffect(mode) {
        if (mode != lastMode) {
            lastMode = mode
            clearSeekState()
            controller.onModeChanged()
            resetTick += 1
        }
    }

    // Reset zoom instantly on paged page change, chapter change, seek, or mode switch.
    val zoomResetKey = "${mode.name}:${chapter.id}:${if (mode == ReaderMode.PAGED) controller.currentPage else controller.windowVersion}:$resetTick"
    LaunchedEffect(zoomResetKey) { resetZoomInstant() }

    LaunchedEffect(containerSize) {
        if (containerSize.width > 0 && containerSize.height > 0 && zoom.scale > READER_ZOOM_THRESHOLD) {
            val (nx, ny) = clampReaderZoomOffset(
                zoom.offsetX, zoom.offsetY, zoom.scale,
                containerSize.width.toFloat(), containerSize.height.toFloat(),
            )
            if (nx != zoom.offsetX || ny != zoom.offsetY) zoom = zoom.copy(offsetX = nx, offsetY = ny)
        }
    }

    // Clear pending seek state when chapter/pages/mode changes.
    LaunchedEffect(chapter.id, totalPages, mode) {
        seekGen.begin()
        seekJob?.cancel()
        seekJob = null
        activeSeekTarget = null
        scrubbing = false
        draft = ReaderSeekDraft()
    }

    // Normalize pending previews; clear active target once the real page arrives or chapter changes.
    LaunchedEffect(activeSeekTarget, chapter.id, controller.currentPage, totalPages, atEndPage) {
        val active = activeSeekTarget
        if (active != null && shouldClearActiveSeekTarget(active, chapter.id, controller.currentPage, totalPages, atEndPage)) {
            activeSeekTarget = null
        }
        val normalized = normalizeDraft(draft, chapter.id, controller.currentPage, totalPages, atEndPage, activeSeekTarget)
        if (normalized != draft) draft = normalized
    }

    // Position the vertical LazyColumn after chapter reset and gate position reporting until settled.
    LaunchedEffect(controller.windowVersion, mode) {
        if (mode == ReaderMode.VERTICAL && entries.isNotEmpty() && !controller.chapterLoading) {
            verticalReportingEnabled = false
            val targetIndex = restoreVerticalPosition(chapter.id, controller.currentPage, 0, entries)
            if (targetIndex != null) {
                val targetEntry = entries[targetIndex]
                val offset = if (
                    targetEntry is PageEntry &&
                    targetEntry.chapterId == chapter.id &&
                    targetEntry.pageIndex == controller.currentPage
                ) {
                    controller.currentVerticalOffset
                } else {
                    0
                }
                listState.scrollToItem(targetIndex, offset)
            }
            withFrameNanos { }
            withFrameNanos { }
            if (mode == ReaderMode.VERTICAL) verticalReportingEnabled = true
        } else if (mode == ReaderMode.PAGED) {
            verticalReportingEnabled = false
        }
    }

    // Vertical position reporting uses the current entry at the visible index (never a stale index).
    LaunchedEffect(listState, verticalReportingEnabled, mode) {
        if (mode != ReaderMode.VERTICAL || !verticalReportingEnabled) return@LaunchedEffect
        snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
            .collect { (index, offset) ->
                val entry = latestEntries.getOrNull(index)
                if (entry is PageEntry) {
                    val active = activeSeekTarget
                    if (active != null && seekJob == null && (entry.chapterId != active.chapterId || entry.pageIndex != active.pageIndex)) {
                        seekGen.begin()
                        activeSeekTarget = null
                        draft = ReaderSeekDraft()
                    }
                    controller.onVerticalPosition(entry, offset)
                }
            }
    }

    // Trigger next-chapter manifest load + image prefetch near the end of the vertical list.
    LaunchedEffect(
        listState,
        entries,
        verticalReportingEnabled,
        mode,
        controller.nextLoading,
        controller.nextError,
        controller.activeChapter?.id,
    ) {
        if (mode != ReaderMode.VERTICAL || !verticalReportingEnabled) return@LaunchedEffect
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
            .distinctUntilChanged()
            .collect { lastVisible ->
                if (
                    lastVisible >= 0 &&
                    !controller.nextLoading &&
                    controller.nextError == null &&
                    shouldPreloadNextVertical(latestEntries, lastVisible, threshold = 2)
                ) {
                    controller.preloadNextVertical()
                }
            }
    }

    // Trigger previous-chapter manifest load when the vertical list reaches the start of the
    // first loaded chapter. Prepending keeps existing keys, so the LazyColumn stays on the
    // current page instead of jumping back to the newly inserted chapter.
    LaunchedEffect(
        listState,
        entries,
        verticalReportingEnabled,
        mode,
        controller.previousLoading,
        controller.previousError,
        controller.activeChapter?.id,
    ) {
        if (mode != ReaderMode.VERTICAL || !verticalReportingEnabled) return@LaunchedEffect
        snapshotFlow { listState.firstVisibleItemIndex }
            .distinctUntilChanged()
            .collect { firstVisible ->
                if (
                    firstVisible >= 0 &&
                    !controller.previousLoading &&
                    controller.previousError == null &&
                    shouldPreloadPreviousVertical(latestEntries, firstVisible, threshold = 1)
                ) {
                    controller.preloadPreviousVertical()
                }
            }
    }

    // Horizontal prefetch of the next/previous chapter manifests near the chapter boundaries.
    LaunchedEffect(mode, chapter.id, controller.currentPage, totalPages, readerSettings.preloadPages) {
        if (mode == ReaderMode.PAGED) {
            controller.prefetchNextHorizontal()
            controller.prefetchPreviousHorizontal()
        }
    }

    // Chrome auto-hide after 3.2s; suppressed while dragging the scrubber, loading, or panels are open.
    LaunchedEffect(chromeVisible, interactionTick, scrubbing, panel, controller.chapterLoading) {
        if (chromeVisible && !scrubbing && panel == null && !controller.chapterLoading) {
            delay(3_200L)
            chromeVisible = false
        }
    }

    LaunchedEffect(panel, controller.activeChapter?.id, controller.chapters) {
        if (panel == ReaderPanel.CATALOG) {
            catalogProgress = runCatching { container.library.getProgress(controller.sourceId, controller.mangaId) }.getOrDefault(emptyMap())
        }
        if (panel != null) {
            runCatching { panelFocus.requestFocus() }
        } else {
            runCatching { readerFocus.requestFocus() }
        }
    }

    LaunchedEffect(Unit) { runCatching { readerFocus.requestFocus() } }

    // If auto-hide removes a focused chrome button, return focus to the reader so keyboard
    // shortcuts (Space/arrows/H/Esc) keep working while the bars are hidden.
    LaunchedEffect(chromeVisible, panel) {
        if (!chromeVisible && panel == null) {
            runCatching { readerFocus.requestFocus() }
        }
    }

    fun clearSeekForExternalScroll() {
        if (activeSeekTarget != null || seekJob != null) {
            seekGen.begin()
            seekJob?.cancel()
            seekJob = null
            activeSeekTarget = null
            draft = ReaderSeekDraft()
        }
    }

    fun handleTap(position: Offset, chromeBefore: Boolean) {
        if (panel != null) return
        val resolution = resolveReaderTap(
            chromeVisibleBefore = chromeBefore,
            zone = tapZoneFor(position.x, containerSize.width.toFloat()),
            mode = mode,
            direction = direction,
            zoomed = isZoomed,
        )
        if (resolution.chromeVisible) {
            touch()
        } else {
            chromeVisible = false
        }
        when (resolution.pageTurn) {
            PageTurn.NEXT -> nextPageFromUi()
            PageTurn.PREVIOUS -> prevPageFromUi()
            PageTurn.NONE -> Unit
        }
    }

    fun handleDoubleTap(position: Offset) {
        touch()
        if (panel != null) return
        if (containerSize.width <= 0 || containerSize.height <= 0) return
        val target = readerDoubleTapTarget(
            currentScale = zoom.scale,
            tapX = position.x,
            tapY = position.y,
            width = containerSize.width.toFloat(),
            height = containerSize.height.toFloat(),
        )
        animateZoom(target)
    }

    val tapHandler by rememberUpdatedState<(Offset, Boolean) -> Unit> { position, chromeBefore ->
        handleTap(position, chromeBefore)
    }
    val doubleTapHandler by rememberUpdatedState<(Offset) -> Unit> { handleDoubleTap(it) }

    val dragModifier = if (isZoomed) {
        Modifier.pointerInput(isZoomed, mode, containerSize) {
            detectDragGestures(
                onDragStart = {
                    cancelZoomAnimation()
                    touch()
                },
                onDrag = { change, dragAmount ->
                    change.consume()
                    if (containerSize.width > 0 && containerSize.height > 0) {
                        val (nx, ny) = clampReaderZoomOffset(
                            zoom.offsetX + dragAmount.x,
                            zoom.offsetY + dragAmount.y,
                            zoom.scale,
                            containerSize.width.toFloat(),
                            containerSize.height.toFloat(),
                        )
                        zoom = zoom.copy(offsetX = nx, offsetY = ny)
                    }
                },
            )
        }
    } else {
        Modifier
    }

    // Unzoomed paged mode: a horizontal single-finger / mouse drag past 64dp turns one page.
    // detectHorizontalDragGestures only starts consuming after touch slop, so plain clicks and
    // small movements still reach the tap/double-tap detector untouched.
    val swipeModifier = if (mode == ReaderMode.PAGED && !isZoomed) {
        Modifier.pointerInput(mode, isZoomed, direction, chapter.id, containerSize) {
            val threshold = READER_SWIPE_TURN_THRESHOLD_DP.dp.toPx()
            var accumulated = 0f
            var triggered = false
            detectHorizontalDragGestures(
                onDragStart = {
                    accumulated = 0f
                    triggered = false
                    cancelZoomAnimation()
                },
                onDragEnd = {
                    accumulated = 0f
                    triggered = false
                },
                onDragCancel = {
                    accumulated = 0f
                    triggered = false
                },
                onHorizontalDrag = { change, dragAmount ->
                    change.consume()
                    if (!triggered) {
                        accumulated += dragAmount
                        if (abs(accumulated) >= threshold) {
                            triggered = true
                            val turn = swipePageTurn(accumulated, direction)
                            accumulated = 0f
                            when (turn) {
                                PageTurn.NEXT -> nextPageFromUi()
                                PageTurn.PREVIOUS -> prevPageFromUi()
                                PageTurn.NONE -> Unit
                            }
                        }
                    }
                },
            )
        }
    } else {
        Modifier
    }

    // Multi-pointer pinch zoom + pan (touchscreen / multi-pointer touchpad). It observes the
    // Initial pass so consuming multi-pointer changes happens before the LazyColumn, tap and
    // swipe handlers see them; single-pointer events pass through untouched.
    val pinchModifier = Modifier.pointerInput(mode, chapter.id) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val changes = event.changes
                if (changes.any { it.pressed && !it.previousPressed }) {
                    cancelZoomAnimation()
                }
                val pressedCount = changes.count { it.pressed }
                if (pressedCount > 1) {
                    val zoomChange = event.calculateZoom()
                    val pan = event.calculatePan()
                    val centroid = event.calculateCentroid()
                    val width = containerSize.width.toFloat()
                    val height = containerSize.height.toFloat()
                    if (width > 0f && height > 0f) {
                        val current = zoom
                        val target = pinchZoomTarget(
                            currentScale = current.scale,
                            currentOffsetX = current.offsetX,
                            currentOffsetY = current.offsetY,
                            zoomChange = zoomChange,
                            panX = pan.x,
                            panY = pan.y,
                            centroidX = if (centroid.x.isFinite()) centroid.x else width / 2f,
                            centroidY = if (centroid.y.isFinite()) centroid.y else height / 2f,
                            width = width,
                            height = height,
                        )
                        if (target != current) {
                            zoom = target
                        }
                    }
                    touch()
                    changes.forEach { change ->
                        if (change.pressed || change.positionChanged()) change.consume()
                    }
                }
            }
        }
    }

    // Seek bar derived values.
    val settled = settledPageIndex(controller.currentPage, totalPages, atEndPage)
    val preview = previewPageIndex(draft, chapter.id, controller.currentPage, totalPages, atEndPage, activeSeekTarget)
    val sliderValue = seekBarValue(draft, chapter.id, controller.currentPage, totalPages, atEndPage, activeSeekTarget)
    val seekState = stateDescription(preview, controller.currentPage, totalPages, atEndPage)
    val bottomPageLabel = (
        if (preview != null) {
            pageLabel(true, preview, controller.currentPage, totalPages, atEndPage)
        } else {
            pageLabel(readerSettings.showPageNumber, null, controller.currentPage, totalPages, atEndPage)
        }
        ) ?: ""

    val errorBannerText = when {
        controller.chapterError != null -> "章节切换失败，当前进度已保留：${controller.chapterError}"
        controller.nextError != null -> "下一话加载失败，当前进度已保留：${controller.nextError}"
        controller.previousError != null -> "上一话加载失败，当前进度已保留：${controller.previousError}"
        else -> null
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(palette.canvas)
            .onPointerEvent(PointerEventType.Move, pass = PointerEventPass.Initial) { event ->
                if (panel != null || controller.chapterLoading) return@onPointerEvent
                val realMouseMove = event.changes.any { change ->
                    change.type == PointerType.Mouse && change.positionChanged()
                }
                val now = System.nanoTime() / 1_000_000L
                if (
                    shouldTouchChromeForMouseMove(
                        chromeVisible = chromeVisible,
                        lastMouseTouchAtMs = chromeMouseMoveState.lastTouchAtMs,
                        nowMs = now,
                        isRealMouseMove = realMouseMove,
                    )
                ) {
                    chromeMouseMoveState.lastTouchAtMs = now
                    touch()
                }
            }
            .focusRequester(readerFocus)
            .focusable()
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val key = event.key
                if (panel != null) {
                    if (key == Key.Escape) {
                        panel = null
                        touch()
                        true
                    } else {
                        false
                    }
                } else {
                    if (event.isCtrlPressed || event.isAltPressed) return@onPreviewKeyEvent false
                    when (key) {
                        Key.Escape -> {
                            if (isFullscreen) onToggleFullscreen() else controller.leave(onBack)
                            true
                        }
                        Key.F11, Key.F -> {
                            onToggleFullscreen()
                            true
                        }
                        Key.Spacebar -> {
                            if (event.isShiftPressed) {
                                if (mode == ReaderMode.PAGED) prevPageFromUi() else scrollViewport(false)
                            } else {
                                if (mode == ReaderMode.PAGED) nextPageFromUi() else scrollViewport(true)
                            }
                            true
                        }
                        Key.PageDown -> {
                            if (mode == ReaderMode.PAGED) nextPageFromUi() else scrollViewport(true)
                            true
                        }
                        Key.PageUp -> {
                            if (mode == ReaderMode.PAGED) prevPageFromUi() else scrollViewport(false)
                            true
                        }
                        Key.DirectionLeft, Key.DirectionRight, Key.DirectionUp, Key.DirectionDown -> {
                            val arrow = when (key) {
                                Key.DirectionLeft -> ArrowKey.LEFT
                                Key.DirectionRight -> ArrowKey.RIGHT
                                Key.DirectionUp -> ArrowKey.UP
                                else -> ArrowKey.DOWN
                            }
                            when (arrowPageTurn(mode, direction, arrow)) {
                                PageTurn.NEXT -> if (mode == ReaderMode.PAGED) nextPageFromUi() else scrollViewport(true, 0.4f)
                                PageTurn.PREVIOUS -> if (mode == ReaderMode.PAGED) prevPageFromUi() else scrollViewport(false, 0.4f)
                                PageTurn.NONE -> Unit
                            }
                            true
                        }
                        Key.MoveHome -> {
                            clearSeekState()
                            touch()
                            if (mode == ReaderMode.PAGED) {
                                controller.setPagedPage(0)
                                resetTick += 1
                            } else if (totalPages > 0) {
                                val target = SeekTarget(chapter.id, 0)
                                val currentSettled = settledPageIndex(controller.currentPage, totalPages, atEndPage)
                                draft = ReaderSeekDraft(pending = target.takeIf { target.pageIndex != currentSettled })
                                submitSeek(target)
                            }
                            true
                        }
                        Key.MoveEnd -> {
                            clearSeekState()
                            touch()
                            if (mode == ReaderMode.PAGED) {
                                controller.setPagedPage(totalPages - 1)
                                resetTick += 1
                            } else if (totalPages > 0) {
                                val target = SeekTarget(chapter.id, totalPages - 1)
                                val currentSettled = settledPageIndex(controller.currentPage, totalPages, atEndPage)
                                draft = ReaderSeekDraft(pending = target.takeIf { target.pageIndex != currentSettled })
                                submitSeek(target)
                            }
                            true
                        }
                        Key.LeftBracket -> {
                            prevChapterFromUi()
                            true
                        }
                        Key.RightBracket -> {
                            nextChapterFromUi()
                            true
                        }
                        Key.M -> {
                            touch()
                            panel = if (panel == ReaderPanel.CATALOG) null else ReaderPanel.CATALOG
                            true
                        }
                        Key.H -> {
                            if (chromeVisible) chromeVisible = false else touch()
                            true
                        }
                        Key.T -> {
                            touch()
                            panel = if (panel == ReaderPanel.CATALOG) null else ReaderPanel.CATALOG
                            true
                        }
                        Key.S -> {
                            touch()
                            panel = if (panel == ReaderPanel.SETTINGS) null else ReaderPanel.SETTINGS
                            true
                        }
                        Key.Plus, Key.Equals -> {
                            zoomByStep(1.25f)
                            true
                        }
                        Key.Minus -> {
                            zoomByStep(0.8f)
                            true
                        }
                        Key.Zero -> {
                            resetZoomInstant()
                            touch()
                            true
                        }
                        else -> false
                    }
                }
            },
    ) {
        // Page viewport with zoom, pan, tap zones, pinch/swipe and Ctrl+wheel zoom.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { containerSize = it }
                .then(dragModifier)
                .then(swipeModifier)
                .pointerInput(mode, direction, chapter.id, isZoomed, panel, containerSize) {
                    var chromeAtPress = chromeVisible
                    detectTapGestures(
                        onPress = {
                            chromeAtPress = chromeVisible
                            cancelZoomAnimation()
                            if (!chromeAtPress && panel == null) touch()
                        },
                        onDoubleTap = { position -> doubleTapHandler(position) },
                        onTap = { position -> tapHandler(position, chromeAtPress) },
                    )
                }
                .then(pinchModifier)
                .onPointerEvent(PointerEventType.Scroll, pass = PointerEventPass.Initial) { event ->
                    val change = event.changes.firstOrNull() ?: return@onPointerEvent
                    if (event.keyboardModifiers.isCtrlPressed) {
                        change.consume()
                        cancelZoomAnimation()
                        touch()
                        if (containerSize.width > 0 && containerSize.height > 0) {
                            val factor = wheelZoomFactor(change.scrollDelta.y)
                            val targetScale = (zoom.scale * factor).coerceIn(READER_ZOOM_MIN, READER_ZOOM_MAX)
                            val target = readerWheelZoomTarget(
                                currentScale = zoom.scale,
                                currentOffsetX = zoom.offsetX,
                                currentOffsetY = zoom.offsetY,
                                targetScale = targetScale,
                                anchorX = change.position.x,
                                anchorY = change.position.y,
                                width = containerSize.width.toFloat(),
                                height = containerSize.height.toFloat(),
                            )
                            zoom = target.asTransform()
                        }
                        return@onPointerEvent
                    }
                    if (mode == ReaderMode.PAGED && !isZoomed) {
                        if (panel != null) return@onPointerEvent
                        val deltaX = change.scrollDelta.x
                        val deltaY = change.scrollDelta.y
                        val useX = deltaX.isFinite() && abs(deltaX) >= READER_SCROLL_TURN_EPSILON
                        val useY = !useX && deltaY.isFinite() && abs(deltaY) >= READER_SCROLL_TURN_EPSILON
                        if (!useX && !useY) return@onPointerEvent
                        change.consume()
                        val turn = horizontalScrollPageTurn(
                            deltaX = if (useX) deltaX else 0f,
                            deltaY = if (useY) deltaY else 0f,
                            direction = direction,
                        )
                        if (turn == PageTurn.NONE) return@onPointerEvent
                        val magnitude = if (useX) abs(deltaX) else abs(deltaY)
                        val now = System.nanoTime() / 1_000_000L
                        if (
                            scrollTurnState.hasTurned &&
                            now - scrollTurnState.lastTurnAtMs < READER_SCROLL_TURN_COOLDOWN_MS
                        ) {
                            return@onPointerEvent
                        }
                        if (scrollTurnState.turn != PageTurn.NONE && scrollTurnState.turn != turn) {
                            scrollTurnState.accumulated = 0f
                        }
                        scrollTurnState.turn = turn
                        scrollTurnState.accumulated += magnitude
                        if (scrollTurnState.accumulated >= 1.0f) {
                            scrollTurnState.reset()
                            scrollTurnState.lastTurnAtMs = now
                            scrollTurnState.hasTurned = true
                            when (turn) {
                                PageTurn.NEXT -> nextPageFromUi()
                                PageTurn.PREVIOUS -> prevPageFromUi()
                                PageTurn.NONE -> Unit
                            }
                        }
                        return@onPointerEvent
                    }
                    if (mode == ReaderMode.VERTICAL && (activeSeekTarget != null || seekJob != null)) {
                        clearSeekForExternalScroll()
                    }
                },
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = zoom.scale
                        scaleY = zoom.scale
                        translationX = zoom.offsetX
                        translationY = zoom.offsetY
                        transformOrigin = TransformOrigin.Center
                    },
            ) {
                if (mode == ReaderMode.VERTICAL) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxHeight()
                                .widthIn(max = 860.dp)
                                .fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(pageGap.dp),
                        ) {
                            items(entries, key = { it.key }) { entry ->
                                when (entry) {
                                    is DividerEntry -> ReaderChapterDivider(entry, palette)
                                    is PageEntry -> {
                                        val pageModel = modelsByKey[entry.key]
                                        VerticalPageView(
                                            page = pageModel,
                                            description = "第 ${entry.pageIndex + 1} 页，共 ${entry.pageCount} 页",
                                            imageLoader = imageLoader,
                                            palette = palette,
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    key(chapter.id, controller.currentPage) {
                        PagedPageView(
                            page = activePages.getOrNull(controller.currentPage),
                            pageIndex = controller.currentPage,
                            pageCount = totalPages,
                            imageFit = readerSettings.imageFit,
                            imageLoader = imageLoader,
                            palette = palette,
                        )
                    }
                }
            }
        }

        // Brightness dim overlay: covers only the page area (above the zoomed page content,
        // below chrome/error/panels), never intercepts pointer input, and never touches the app
        // theme. brightness < 0 means follow system and draws nothing.
        val dimAlpha = readerBrightnessDimAlpha(readerSettings.brightness)
        if (dimAlpha > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(1f)
                    .background(Color.Black.copy(alpha = dimAlpha)),
            )
        }

        // Top chrome
        AnimatedVisibility(
            visible = chromeVisible,
            modifier = Modifier.align(Alignment.TopCenter).zIndex(4f),
            enter = fadeIn(tween(160)) + slideInVertically(tween(180)) { -it / 2 },
            exit = fadeOut(tween(130)) + slideOutVertically(tween(160)) { -it / 2 },
        ) {
            ReaderTopBar(
                title = controller.comic?.title.orEmpty(),
                chapterTitle = chapter.displayTitle,
                offline = controller.offlineData || controller.isLocalChapter,
                isFullscreen = isFullscreen,
                palette = palette,
                onInteraction = { touch() },
                onBack = { controller.leave(onBack) },
                onCatalog = {
                    touch()
                    panel = ReaderPanel.CATALOG
                },
                onSettings = {
                    touch()
                    panel = ReaderPanel.SETTINGS
                },
                onFullscreen = {
                    touch()
                    onToggleFullscreen()
                },
            )
        }

        // Bottom chrome
        AnimatedVisibility(
            visible = chromeVisible,
            modifier = Modifier.align(Alignment.BottomCenter).zIndex(4f),
            enter = fadeIn(tween(160)) + slideInVertically(tween(180)) { it / 3 },
            exit = fadeOut(tween(130)) + slideOutVertically(tween(160)) { it / 3 },
        ) {
            ReaderBottomBar(
                palette = palette,
                chapterLabel = chapter.displayTitle,
                pageText = bottomPageLabel,
                modeLabel = when (mode) {
                    ReaderMode.VERTICAL -> "上下滚动"
                    ReaderMode.PAGED -> "左右翻页 · ${direction.label}"
                },
                sliderValue = sliderValue,
                totalPages = totalPages,
                previewPage = preview,
                seekState = seekState,
                scrubbingEnabled = totalPages > 1,
                hasPreviousChapter = controller.hasPreviousChapter,
                hasNextChapter = controller.hasNextChapter,
                canPreviousPage = controller.currentPage > 0 || controller.hasPreviousChapter,
                canNextPage = controller.currentPage < totalPages - 1 || controller.hasNextChapter,
                onPrevChapter = { prevChapterFromUi() },
                onNextChapter = { nextChapterFromUi() },
                onPrevPage = { prevPageFromUi() },
                onNextPage = { nextPageFromUi() },
                onInteraction = { touch() },
                onScrubStart = {
                    scrubbing = true
                    touch()
                },
                onDragValue = { raw ->
                    val update = readerSeekBarDrag(
                        draft = draft,
                        value = raw,
                        chapterId = chapter.id,
                        currentPage = controller.currentPage,
                        totalPages = totalPages,
                        atEndPage = atEndPage,
                        activeSeekTarget = activeSeekTarget,
                    )
                    draft = update.draft
                    if (update.startedDragging) {
                        scrubbing = true
                        touch()
                    }
                },
                onScrubEnd = {
                    val result = readerSeekBarFinish(
                        draft = draft,
                        chapterId = chapter.id,
                        currentPage = controller.currentPage,
                        totalPages = totalPages,
                        atEndPage = atEndPage,
                        activeSeekTarget = activeSeekTarget,
                    )
                    draft = result.draft
                    if (result.stoppedDragging) scrubbing = false
                    touch()
                    if (result.committedTargetChanged) {
                        submitSeek(result.target)
                    }
                },
            )
        }

        // Inline error banner for chapter switching / next- or previous-chapter preload failures.
        if (errorBannerText != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 68.dp, start = 14.dp, end = 14.dp)
                    .zIndex(6f)
                    .clip(RoundedCornerShape(4.dp))
                    .background(palette.sheet.copy(alpha = 0.97f))
                    .border(0.7.dp, palette.ink.copy(alpha = 0.22f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Outlined.ErrorOutline, contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp))
                    Text(
                        text = errorBannerText,
                        style = BaimiaoType.bodySmall,
                        color = palette.ink,
                        modifier = Modifier.weight(1f, fill = false),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    ReaderTextAction(
                        text = ReaderStrings.retryShort,
                        onClick = {
                            touch()
                            when {
                                controller.chapterError != null -> controller.retryChapter()
                                controller.nextError != null -> controller.preloadNextVertical()
                                controller.previousError != null -> controller.retryPrevious()
                            }
                        },
                        palette = palette,
                        accent = true,
                    )
                    ReaderTextAction(
                        text = ReaderStrings.close,
                        onClick = {
                            touch()
                            when {
                                controller.chapterError != null -> controller.dismissChapterError()
                                controller.nextError != null -> controller.dismissNextError()
                                controller.previousError != null -> controller.dismissPreviousError()
                            }
                        },
                        palette = palette,
                    )
                }
            }
        }

        // Chapter switching overlay; keeps the old page underneath.
        if (controller.chapterLoading) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .zIndex(8f)
                    .background(palette.canvas.copy(alpha = 0.74f))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {}),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(modifier = Modifier.size(26.dp), color = palette.accent, strokeWidth = 1.6.dp)
                    Spacer(Modifier.height(12.dp))
                    Text(ReaderStrings.chapterSwitching, style = BaimiaoType.bodyMedium, color = palette.ink)
                }
            }
        }

        // Catalog / settings drawer.
        if (panel != null) {
            ReaderPanelOverlay(
                panel = panel ?: ReaderPanel.CATALOG,
                controller = controller,
                settings = settings,
                palette = palette,
                catalogProgress = catalogProgress,
                panelFocus = panelFocus,
                onClose = {
                    panel = null
                    touch()
                },
                onDismissRequest = {
                    panel = null
                    touch()
                },
                onSelectChapter = { selected ->
                    panel = null
                    touch()
                    if (selected.id != chapter.id) {
                        clearSeekState()
                        controller.openChapter(selected)
                    }
                },
                onUpdateSettings = { transform ->
                    container.settingsStore.update(transform)
                    touch()
                },
            )
        }
    }
}

@Composable
private fun ReaderChapterDivider(entry: DividerEntry, palette: ReaderPalette) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp, horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.width(44.dp).height(1.dp).background(palette.accent.copy(alpha = 0.7f)))
        Spacer(Modifier.height(10.dp))
        Text(
            text = "下一话",
            style = BaimiaoType.labelSmall,
            color = palette.ink.copy(alpha = 0.55f),
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = entry.chapterTitle,
            fontFamily = BaimiaoSerif,
            fontSize = 18.sp,
            lineHeight = 26.sp,
            color = palette.ink.copy(alpha = 0.88f),
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun VerticalPageView(
    page: ReaderPageModel?,
    description: String,
    imageLoader: ImageLoader,
    palette: ReaderPalette,
) {
    if (page == null) {
        PageMessageBox(
            modifier = Modifier.fillMaxWidth().aspectRatio(0.62f),
            palette = palette,
            message = "这一页没有加载出来",
            loading = false,
            onRetry = null,
        )
        return
    }
    var retryKey by remember(page.model) { mutableIntStateOf(0) }
    key(page.model, retryKey) {
        var state by remember { mutableStateOf<AsyncImagePainter.State>(AsyncImagePainter.State.Empty) }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(palette.sheet.copy(alpha = 0.22f)),
        ) {
            AsyncImage(
                model = page.model,
                contentDescription = description,
                imageLoader = imageLoader,
                contentScale = ContentScale.FillWidth,
                modifier = Modifier.fillMaxWidth(),
                onState = { state = it },
            )
            when (state) {
                is AsyncImagePainter.State.Success -> Unit
                is AsyncImagePainter.State.Error -> PageMessageBox(
                    modifier = Modifier.fillMaxWidth().aspectRatio(0.62f),
                    palette = palette,
                    message = "这一页没有加载出来",
                    loading = false,
                    onRetry = { retryKey += 1 },
                )
                else -> PageMessageBox(
                    modifier = Modifier.fillMaxWidth().aspectRatio(0.62f),
                    palette = palette,
                    message = description,
                    loading = true,
                    onRetry = null,
                )
            }
        }
    }
}

@Composable
private fun PagedPageView(
    page: ReaderPageModel?,
    pageIndex: Int,
    pageCount: Int,
    imageFit: ImageFit,
    imageLoader: ImageLoader,
    palette: ReaderPalette,
) {
    val description = "第 ${pageIndex + 1} 页，共 $pageCount 页"
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (page == null) {
            PageMessageBox(
                modifier = Modifier.fillMaxSize(),
                palette = palette,
                message = "这一页没有加载出来",
                loading = false,
                onRetry = null,
            )
            return@Box
        }
        val pageModel = page
        var retryKey by remember(pageModel.model) { mutableIntStateOf(0) }
        key(pageModel.model, retryKey) {
            var state by remember { mutableStateOf<AsyncImagePainter.State>(AsyncImagePainter.State.Empty) }
            val contentScale = when (imageFit) {
                ImageFit.WIDTH -> ContentScale.Fit
                ImageFit.HEIGHT -> ContentScale.FillHeight
                ImageFit.ORIGINAL -> ContentScale.None
            }
            AsyncImage(
                model = pageModel.model,
                contentDescription = description,
                imageLoader = imageLoader,
                contentScale = contentScale,
                modifier = Modifier.fillMaxSize(),
                onState = { state = it },
            )
            when (state) {
                is AsyncImagePainter.State.Success -> Unit
                is AsyncImagePainter.State.Error -> PageMessageBox(
                    modifier = Modifier.fillMaxSize(),
                    palette = palette,
                    message = "这一页没有加载出来",
                    loading = false,
                    onRetry = { retryKey += 1 },
                )
                else -> PageMessageBox(
                    modifier = Modifier.fillMaxSize(),
                    palette = palette,
                    message = description,
                    loading = true,
                    onRetry = null,
                )
            }
        }
    }
}

@Composable
private fun PageMessageBox(
    modifier: Modifier,
    palette: ReaderPalette,
    message: String,
    loading: Boolean,
    onRetry: (() -> Unit)?,
) {
    Box(
        modifier = modifier.background(palette.sheet.copy(alpha = 0.30f)),
        contentAlignment = Alignment.Center,
    ) {
        if (loading) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(modifier = Modifier.size(22.dp), color = palette.ink.copy(alpha = 0.65f), strokeWidth = 1.5.dp)
                Spacer(Modifier.height(10.dp))
                Text(message, style = BaimiaoType.labelSmall, color = palette.ink.copy(alpha = 0.6f))
            }
        } else {
            Column(
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(palette.sheet.copy(alpha = 0.92f))
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("这一页没有加载出来", style = BaimiaoType.titleMedium, color = palette.ink)
                Spacer(Modifier.height(6.dp))
                if (onRetry != null) {
                    ReaderTextAction(text = ReaderStrings.retryShort, onClick = onRetry, palette = palette, accent = true)
                }
            }
        }
    }
}

@Composable
private fun ReaderTopBar(
    title: String,
    chapterTitle: String,
    offline: Boolean,
    isFullscreen: Boolean,
    palette: ReaderPalette,
    onInteraction: () -> Unit,
    onBack: () -> Unit,
    onCatalog: () -> Unit,
    onSettings: () -> Unit,
    onFullscreen: () -> Unit,
) {
    val latestOnInteraction by rememberUpdatedState(onInteraction)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    0f to palette.canvas.copy(alpha = 0.96f),
                    0.62f to palette.canvas.copy(alpha = 0.72f),
                    1f to Color.Transparent,
                ),
            )
            // Consume bar-surface clicks without stealing focus or merging child semantics.
            .pointerInput(Unit) {
                detectTapGestures(onPress = { latestOnInteraction() })
            }
            .padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 18.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            ReaderChromeButton(
                icon = Icons.Outlined.ArrowBack,
                description = ReaderStrings.back,
                onClick = onBack,
                palette = palette,
            )
            Spacer(Modifier.width(6.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = title.ifBlank { "白描" },
                    style = BaimiaoType.titleSmall,
                    color = palette.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = chapterTitle,
                    style = BaimiaoType.labelSmall,
                    color = palette.ink.copy(alpha = 0.68f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (offline) {
                Box(
                    modifier = Modifier
                        .padding(horizontal = 4.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .border(0.7.dp, palette.ink.copy(alpha = 0.35f), RoundedCornerShape(3.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(ReaderStrings.offline, style = BaimiaoType.labelSmall, color = palette.ink.copy(alpha = 0.8f))
                }
            }
            ReaderChromeButton(
                icon = Icons.Outlined.List,
                description = ReaderStrings.catalog,
                onClick = onCatalog,
                palette = palette,
            )
            ReaderChromeButton(
                icon = Icons.Outlined.Tune,
                description = ReaderStrings.settings,
                onClick = onSettings,
                palette = palette,
            )
            ReaderChromeButton(
                icon = if (isFullscreen) Icons.Outlined.FullscreenExit else Icons.Outlined.Fullscreen,
                description = if (isFullscreen) ReaderStrings.exitFullscreen else ReaderStrings.enterFullscreen,
                onClick = onFullscreen,
                palette = palette,
            )
        }
    }
}

@Composable
private fun ReaderBottomBar(
    palette: ReaderPalette,
    chapterLabel: String,
    pageText: String,
    modeLabel: String,
    sliderValue: Float,
    totalPages: Int,
    previewPage: Int?,
    seekState: String,
    scrubbingEnabled: Boolean,
    hasPreviousChapter: Boolean,
    hasNextChapter: Boolean,
    canPreviousPage: Boolean,
    canNextPage: Boolean,
    onPrevChapter: () -> Unit,
    onNextChapter: () -> Unit,
    onPrevPage: () -> Unit,
    onNextPage: () -> Unit,
    onInteraction: () -> Unit,
    onScrubStart: () -> Unit,
    onDragValue: (Float) -> Unit,
    onScrubEnd: () -> Unit,
) {
    val latestOnInteraction by rememberUpdatedState(onInteraction)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    0f to Color.Transparent,
                    0.30f to palette.canvas.copy(alpha = 0.86f),
                    1f to palette.canvas.copy(alpha = 0.98f),
                ),
            )
            // Consume bar-surface clicks without stealing focus or merging child semantics.
            .pointerInput(Unit) {
                detectTapGestures(onPress = { latestOnInteraction() })
            }
            .padding(start = 18.dp, end = 18.dp, top = 36.dp, bottom = 10.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = chapterLabel,
                style = BaimiaoType.labelSmall,
                color = palette.ink.copy(alpha = 0.68f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (pageText.isNotBlank()) {
                Spacer(Modifier.width(12.dp))
                Text(
                    text = pageText,
                    style = BaimiaoType.labelMedium,
                    color = if (previewPage != null) palette.accent else palette.ink.copy(alpha = 0.9f),
                    maxLines = 1,
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        if (scrubbingEnabled) {
            ReaderSeekBar(
                value = sliderValue,
                totalPages = totalPages,
                previewPage = previewPage,
                palette = palette,
                stateDesc = seekState,
                chapterIdKey = chapterLabel,
                onInteraction = onInteraction,
                onScrubStart = onScrubStart,
                onDragValue = onDragValue,
                onScrubEnd = onScrubEnd,
            )
        } else {
            Box(Modifier.fillMaxWidth().padding(vertical = 12.dp).height(1.5.dp).background(palette.ink.copy(alpha = 0.24f)))
        }
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = modeLabel,
                style = BaimiaoType.labelSmall,
                color = palette.ink.copy(alpha = 0.62f),
                modifier = Modifier.weight(1f),
                maxLines = 1,
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                ReaderTextAction(text = ReaderStrings.prevChapter, onClick = onPrevChapter, palette = palette, enabled = hasPreviousChapter)
                ReaderChromeButton(
                    icon = Icons.Outlined.KeyboardArrowLeft,
                    description = ReaderStrings.prevPage,
                    onClick = onPrevPage,
                    palette = palette,
                    enabled = canPreviousPage,
                )
                ReaderChromeButton(
                    icon = Icons.Outlined.KeyboardArrowRight,
                    description = ReaderStrings.nextPage,
                    onClick = onNextPage,
                    palette = palette,
                    enabled = canNextPage,
                )
                ReaderTextAction(text = ReaderStrings.nextChapter, onClick = onNextChapter, palette = palette, enabled = hasNextChapter)
            }
        }
    }
}

@Composable
private fun ReaderSeekBar(
    value: Float,
    totalPages: Int,
    previewPage: Int?,
    palette: ReaderPalette,
    stateDesc: String,
    chapterIdKey: String,
    onInteraction: () -> Unit,
    onScrubStart: () -> Unit,
    onDragValue: (Float) -> Unit,
    onScrubEnd: () -> Unit,
) {
    var trackWidth by remember { mutableStateOf(0f) }
    val dragHandler by rememberUpdatedState(onDragValue)
    val endHandler by rememberUpdatedState(onScrubEnd)
    val startHandler by rememberUpdatedState(onScrubStart)
    val interactionHandler by rememberUpdatedState(onInteraction)
    val maxIndex = max(totalPages - 1, 1).toFloat()
    val fraction = ((previewPage?.toFloat() ?: value).coerceIn(0f, maxIndex)) / maxIndex
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(30.dp)
            .onSizeChanged { trackWidth = it.width.toFloat() }
            .semantics {
                contentDescription = "阅读进度"
                stateDescription = stateDesc
            }
            .pointerInput(totalPages, chapterIdKey) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (totalPages <= 1 || trackWidth <= 0f) return@awaitEachGesture
                    down.consume()
                    interactionHandler()
                    startHandler()
                    fun valueAt(x: Float): Float {
                        val ratio = (x / trackWidth).coerceIn(0f, 1f)
                        return ratio * maxOf(totalPages - 1, 1).toFloat()
                    }
                    try {
                        dragHandler(valueAt(down.position.x))
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                dragHandler(valueAt(change.position.x))
                                change.consume()
                                break
                            }
                            change.consume()
                            dragHandler(valueAt(change.position.x))
                        }
                    } finally {
                        endHandler()
                    }
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Canvas(Modifier.fillMaxWidth().height(30.dp)) {
            val cy = size.height / 2f
            val trackHeight = 4.dp.toPx()
            val radius = CornerRadius(trackHeight / 2f, trackHeight / 2f)
            drawRoundRect(
                color = palette.ink.copy(alpha = 0.22f),
                topLeft = Offset(0f, cy - trackHeight / 2f),
                size = Size(size.width, trackHeight),
                cornerRadius = radius,
            )
            val x = (size.width * fraction).coerceIn(0f, size.width)
            if (x > 0f) {
                drawRoundRect(
                    color = palette.accent,
                    topLeft = Offset(0f, cy - trackHeight / 2f),
                    size = Size(x.coerceAtLeast(trackHeight), trackHeight),
                    cornerRadius = radius,
                )
            }
            drawCircle(
                color = palette.accent,
                radius = 6.dp.toPx(),
                center = Offset(x.coerceIn(6.dp.toPx(), (size.width - 6.dp.toPx()).coerceAtLeast(0f)), cy),
            )
        }
    }
}

@Composable
private fun ReaderBrightnessSlider(
    brightness: Float,
    palette: ReaderPalette,
    onBrightnessChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    var trackWidth by remember { mutableStateOf(0f) }
    val changeHandler by rememberUpdatedState(onBrightnessChange)
    val focusRequester = remember { FocusRequester() }
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val value = readerBrightnessSliderValue(brightness)
    val stateLabel = "${readerBrightnessPercent(brightness)}%"
    val shape = RoundedCornerShape(4.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(34.dp)
            .clip(shape)
            .border(if (focused) 2.dp else 0.dp, if (focused) palette.accent else Color.Transparent, shape)
            .focusRequester(focusRequester)
            .focusable(interactionSource = interaction)
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val current = readerBrightnessSliderValue(brightness)
                val next = when (event.key) {
                    Key.DirectionLeft, Key.DirectionDown -> (current - 0.05f).coerceIn(0f, 1f)
                    Key.DirectionRight, Key.DirectionUp -> (current + 0.05f).coerceIn(0f, 1f)
                    Key.MoveHome -> 0f
                    Key.MoveEnd -> 1f
                    else -> return@onPreviewKeyEvent false
                }
                changeHandler(next)
                true
            }
            .semantics {
                contentDescription = "屏幕亮度"
                stateDescription = stateLabel
                progressBarRangeInfo = ProgressBarRangeInfo(value, 0f..1f)
            }
            .onSizeChanged { trackWidth = it.width.toFloat() }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    runCatching { focusRequester.requestFocus() }
                    if (trackWidth <= 0f) return@awaitEachGesture
                    down.consume()
                    fun valueAt(x: Float): Float = (x / trackWidth).coerceIn(0f, 1f)
                    changeHandler(valueAt(down.position.x))
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            changeHandler(valueAt(change.position.x))
                            change.consume()
                            break
                        }
                        change.consume()
                        changeHandler(valueAt(change.position.x))
                    }
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Canvas(Modifier.fillMaxWidth().height(34.dp)) {
            val cy = size.height / 2f
            val trackHeight = 4.dp.toPx()
            val radius = CornerRadius(trackHeight / 2f, trackHeight / 2f)
            drawRoundRect(
                color = palette.ink.copy(alpha = 0.22f),
                topLeft = Offset(0f, cy - trackHeight / 2f),
                size = Size(size.width, trackHeight),
                cornerRadius = radius,
            )
            val x = (size.width * value).coerceIn(0f, size.width)
            if (x > 0f) {
                drawRoundRect(
                    color = palette.accent,
                    topLeft = Offset(0f, cy - trackHeight / 2f),
                    size = Size(x.coerceAtLeast(trackHeight), trackHeight),
                    cornerRadius = radius,
                )
            }
            drawCircle(
                color = palette.accent,
                radius = 6.dp.toPx(),
                center = Offset(x.coerceIn(6.dp.toPx(), (size.width - 6.dp.toPx()).coerceAtLeast(0f)), cy),
            )
        }
    }
}

@Composable
private fun ReaderChromeButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    palette: ReaderPalette,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(4.dp)
    Box(
        modifier = modifier
            .size(40.dp)
            .clip(shape)
            .border(if (focused) 2.dp else 0.dp, if (focused) palette.accent else Color.Transparent, shape)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClickLabel = description,
                onClick = onClick,
            )
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = palette.ink.copy(alpha = if (enabled) 0.88f else 0.30f),
            modifier = Modifier.size(21.dp),
        )
    }
}

@Composable
private fun ReaderTextAction(
    text: String,
    onClick: () -> Unit,
    palette: ReaderPalette,
    modifier: Modifier = Modifier,
    accent: Boolean = false,
    enabled: Boolean = true,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(4.dp)
    Box(
        modifier = modifier
            .heightIn(min = 34.dp)
            .clip(shape)
            .border(if (focused) 2.dp else 0.dp, if (focused) palette.accent else Color.Transparent, shape)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 8.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = BaimiaoType.labelMedium,
            color = when {
                !enabled -> palette.ink.copy(alpha = 0.30f)
                accent -> palette.accent
                else -> palette.ink.copy(alpha = 0.8f)
            },
            maxLines = 1,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReaderPanelOverlay(
    panel: ReaderPanel,
    controller: ReaderSessionController,
    settings: AppSettings,
    palette: ReaderPalette,
    catalogProgress: Map<String, ChapterProgress>,
    panelFocus: FocusRequester,
    onClose: () -> Unit,
    onDismissRequest: () -> Unit,
    onSelectChapter: (com.baimiao.desktop.core.model.Chapter) -> Unit,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
) {
    val scrimInteraction = remember { MutableInteractionSource() }
    val panelInteraction = remember { MutableInteractionSource() }
    val panelWidth = if (panel == ReaderPanel.CATALOG) 380.dp else 430.dp
    val activeChapter = controller.activeChapter
    Box(Modifier.fillMaxSize().zIndex(30f)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.scrim.copy(alpha = 0.58f))
                .clickable(interactionSource = scrimInteraction, indication = null, onClick = onDismissRequest),
        )
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .width(panelWidth)
                .fillMaxHeight()
                .background(palette.sheet)
                .border(0.6.dp, palette.ink.copy(alpha = 0.18f))
                .clickable(interactionSource = panelInteraction, indication = null, onClick = {})
                .focusRequester(panelFocus)
                .focusable(),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 18.dp, end = 8.dp, top = 14.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        text = if (panel == ReaderPanel.CATALOG) ReaderStrings.catalog else ReaderStrings.settings,
                        fontFamily = BaimiaoSerif,
                        fontSize = 20.sp,
                        lineHeight = 28.sp,
                        color = palette.ink,
                        modifier = Modifier.semantics { heading() },
                    )
                    Text(
                        text = if (panel == ReaderPanel.CATALOG) {
                            "${controller.chapters.size} 话 · 当前 ${activeChapter?.displayTitle.orEmpty()}"
                        } else {
                            ReaderStrings.settingsNote
                        },
                        style = BaimiaoType.labelSmall,
                        color = palette.ink.copy(alpha = 0.6f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                ReaderChromeButton(
                    icon = Icons.Outlined.Close,
                    description = ReaderStrings.close,
                    onClick = onClose,
                    palette = palette,
                )
            }
            Box(Modifier.fillMaxWidth().height(0.6.dp).background(palette.ink.copy(alpha = 0.14f)))
            if (panel == ReaderPanel.CATALOG) {
                var catalogQuery by remember { mutableStateOf("") }
                val activeIndex = controller.currentChapterIndex.coerceAtLeast(0)
                val filteredChapters = remember(controller.chapters, catalogQuery) {
                    filterReaderChapters(controller.chapters, catalogQuery)
                }
                val catalogState = remember(controller.chapters, activeChapter?.id, catalogQuery) {
                    val initial = if (catalogQuery.isBlank()) (activeIndex - 2).coerceAtLeast(0) else 0
                    LazyListState(initial, 0)
                }
                if (controller.chapters.isEmpty()) {
                    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Text(ReaderStrings.catalogEmpty, style = BaimiaoType.bodyMedium, color = palette.ink.copy(alpha = 0.65f))
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(palette.canvas.copy(alpha = 0.55f))
                            .border(0.7.dp, palette.ink.copy(alpha = 0.22f), RoundedCornerShape(4.dp))
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BasicTextField(
                            value = catalogQuery,
                            onValueChange = { catalogQuery = it },
                            singleLine = true,
                            textStyle = BaimiaoType.bodyMedium.copy(color = palette.ink),
                            cursorBrush = SolidColor(palette.accent),
                            modifier = Modifier
                                .weight(1f)
                                .semantics { contentDescription = ReaderStrings.catalogSearchHint },
                            decorationBox = { innerTextField ->
                                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterStart) {
                                    if (catalogQuery.isEmpty()) {
                                        Text(
                                            text = ReaderStrings.catalogSearchHint,
                                            style = BaimiaoType.bodySmall,
                                            color = palette.ink.copy(alpha = 0.45f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    innerTextField()
                                }
                            },
                        )
                        if (catalogQuery.isNotEmpty()) {
                            Spacer(Modifier.width(6.dp))
                            ReaderTextAction(
                                text = "清除",
                                onClick = { catalogQuery = "" },
                                palette = palette,
                            )
                        }
                    }
                    Box(Modifier.fillMaxWidth().height(0.6.dp).background(palette.ink.copy(alpha = 0.10f)))
                    if (filteredChapters.isEmpty()) {
                        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Text(
                                ReaderStrings.catalogNoMatch,
                                style = BaimiaoType.bodyMedium,
                                color = palette.ink.copy(alpha = 0.65f),
                            )
                        }
                    } else {
                        LazyColumn(state = catalogState, modifier = Modifier.weight(1f).fillMaxWidth()) {
                            itemsIndexed(filteredChapters, key = { _, chapter -> chapter.id }) { filteredIndex, chapter ->
                                val index = controller.chapters.indexOfFirst { it.id == chapter.id }
                                    .takeIf { it >= 0 } ?: filteredIndex
                                val isCurrent = chapter.id == activeChapter?.id
                                val progress = catalogProgress[chapter.id]
                                val rowInteraction = remember(chapter.id) { MutableInteractionSource() }
                                val rowFocused by rowInteraction.collectIsFocusedAsState()
                                val shape = RoundedCornerShape(3.dp)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 46.dp)
                                        .padding(horizontal = 8.dp, vertical = 2.dp)
                                        .clip(shape)
                                        .background(if (isCurrent) palette.accent.copy(alpha = 0.12f) else Color.Transparent)
                                        .border(if (rowFocused) 2.dp else 0.dp, if (rowFocused) palette.accent else Color.Transparent, shape)
                                        .clickable(
                                            interactionSource = rowInteraction,
                                            indication = null,
                                            role = Role.Button,
                                            onClick = { onSelectChapter(chapter) },
                                        )
                                        .padding(horizontal = 10.dp, vertical = 7.dp)
                                        .semantics {
                                            if (isCurrent) stateDescription = "当前章节"
                                        },
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Box(
                                        Modifier
                                            .width(3.dp)
                                            .height(18.dp)
                                            .background(if (isCurrent) palette.accent else Color.Transparent, RoundedCornerShape(1.5.dp)),
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            text = "${index + 1}. ${chapter.displayTitle}",
                                            style = BaimiaoType.bodyMedium,
                                            color = if (isCurrent) palette.accent else palette.ink,
                                            fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (chapter.pageCount > 0) {
                                            Text(
                                                text = "${chapter.pageCount} 页",
                                                style = BaimiaoType.labelSmall,
                                                color = palette.ink.copy(alpha = 0.5f),
                                            )
                                        }
                                    }
                                    if (progress?.isRead == true) {
                                        Icon(
                                            imageVector = Icons.Outlined.Check,
                                            contentDescription = "已读",
                                            tint = palette.ink.copy(alpha = 0.55f),
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                ReaderSettingsPanel(
                    settings = settings,
                    palette = palette,
                    onUpdateSettings = onUpdateSettings,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReaderSettingsPanel(
    settings: AppSettings,
    palette: ReaderPalette,
    onUpdateSettings: ((AppSettings) -> AppSettings) -> Unit,
    modifier: Modifier = Modifier,
) {
    val reader = settings.reader
    fun update(transform: (com.baimiao.desktop.data.settings.ReaderSettings) -> com.baimiao.desktop.data.settings.ReaderSettings) {
        onUpdateSettings { current -> current.copy(reader = transform(current.reader)) }
    }
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 14.dp),
    ) {
        ReaderSettingSection("阅读方式", palette) {
            ReaderChoiceFlow(palette) {
                ReaderMode.entries.forEach { option ->
                    ReaderChoiceChip(
                        text = option.label,
                        selected = reader.mode == option,
                        onClick = { update { it.copy(mode = option) } },
                        palette = palette,
                    )
                }
            }
        }
        ReaderSettingSection("翻页方向", palette, "仅左右翻页模式生效") {
            ReaderChoiceFlow(palette) {
                ReadingDirection.entries.forEach { option ->
                    ReaderChoiceChip(
                        text = option.label,
                        selected = reader.direction == option,
                        onClick = { update { it.copy(direction = option) } },
                        palette = palette,
                    )
                }
            }
        }
        ReaderSettingSection("预加载页数", palette, "左右翻页模式按此处页数预取下一话图片") {
            ReaderChoiceFlow(palette) {
                (0..4).forEach { count ->
                    ReaderChoiceChip(
                        text = if (count == 0) "不预加载" else "$count 页",
                        selected = reader.preloadPages == count,
                        onClick = { update { it.copy(preloadPages = count) } },
                        palette = palette,
                    )
                }
            }
        }
        ReaderSettingSection("阅读背景", palette) {
            ReaderChoiceFlow(palette) {
                ReaderBackground.entries.forEach { option ->
                    ReaderChoiceChip(
                        text = option.label,
                        selected = reader.background == option,
                        onClick = { update { it.copy(background = option) } },
                        palette = palette,
                        swatch = ReaderPalette.of(option).canvas,
                    )
                }
            }
        }
        ReaderSettingSection("图片适配", palette, "左右翻页模式生效；纵向连续始终适配宽度") {
            ReaderChoiceFlow(palette) {
                ImageFit.entries.forEach { option ->
                    ReaderChoiceChip(
                        text = option.label,
                        selected = reader.imageFit == option,
                        onClick = { update { it.copy(imageFit = option) } },
                        palette = palette,
                    )
                }
            }
        }
        ReaderSettingSection("页面间距", palette, "当前 ${reader.pageGapDp} dp，纵向连续模式生效") {
            ReaderChoiceFlow(palette) {
                listOf(0 to "无缝", 6 to "窄", 12 to "适中", 20 to "宽").forEach { (gap, label) ->
                    ReaderChoiceChip(
                        text = label,
                        selected = reader.pageGapDp == gap,
                        onClick = { update { it.copy(pageGapDp = gap) } },
                        palette = palette,
                    )
                }
            }
        }
        ReaderSettingSection("屏幕亮度", palette, "跟随系统不改变画面；自定义会压暗阅读页面，不影响应用主题") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = readerBrightnessLabel(reader.brightness),
                    style = BaimiaoType.labelMedium,
                    color = palette.ink.copy(alpha = 0.84f),
                    modifier = Modifier.weight(1f),
                )
                ReaderChoiceChip(
                    text = "跟随系统",
                    selected = reader.brightness < 0f,
                    onClick = { update { it.copy(brightness = -1f) } },
                    palette = palette,
                )
            }
            Spacer(Modifier.height(6.dp))
            ReaderBrightnessSlider(
                brightness = reader.brightness,
                palette = palette,
                onBrightnessChange = { value ->
                    // Snap to whole percent so dragging stays smooth and avoids useless disk writes.
                    val snapped = (value.coerceIn(0f, 1f) * 100f).roundToInt() / 100f
                    update { it.copy(brightness = snapped) }
                },
            )
        }
        ReaderSettingSection("阅读时", palette) {
            ReaderSwitchRow(
                title = "保持屏幕常亮",
                description = "Windows 使用防休眠 API，失败会静默降级",
                checked = reader.keepAwake,
                onCheckedChange = { value -> update { it.copy(keepAwake = value) } },
                palette = palette,
            )
            ReaderSwitchRow(
                title = "使用省流图片",
                description = "仅 MangaDex 生效，其他来源忽略",
                checked = reader.dataSaver,
                onCheckedChange = { value -> update { it.copy(dataSaver = value) } },
                palette = palette,
            )
            ReaderSwitchRow(
                title = "显示页码",
                description = "在底部控制栏显示页码与总页数",
                checked = reader.showPageNumber,
                onCheckedChange = { value -> update { it.copy(showPageNumber = value) } },
                palette = palette,
            )
        }
        Text(
            text = "双击页面可放大，Ctrl + 滚轮或双指捏合缩放，放大后拖动平移；左右翻页模式可横向滑动、触控板横向滚动或滚轮翻页；再次双击还原。",
            style = BaimiaoType.bodySmall,
            color = palette.ink.copy(alpha = 0.58f),
            modifier = Modifier.padding(top = 6.dp, bottom = 16.dp),
        )
    }
}

@Composable
private fun ReaderSettingSection(
    title: String,
    palette: ReaderPalette,
    description: String? = null,
    content: @Composable () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(bottom = 18.dp)) {
        Text(title, style = BaimiaoType.titleSmall, color = palette.ink)
        if (description != null) {
            Spacer(Modifier.height(2.dp))
            Text(description, style = BaimiaoType.labelSmall, color = palette.ink.copy(alpha = 0.58f))
        }
        Spacer(Modifier.height(8.dp))
        content()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReaderChoiceFlow(palette: ReaderPalette, content: @Composable () -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        content()
    }
}

@Composable
private fun ReaderChoiceChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    palette: ReaderPalette,
    swatch: Color? = null,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(3.dp)
    val onAccent = if (palette.isLight) Color(0xFFFBFAF5) else Color(0xFF1A1512)
    Row(
        modifier = Modifier
            .heightIn(min = 34.dp)
            .clip(shape)
            .background(if (selected) palette.accent else Color.Transparent)
            .border(
                width = if (focused) 2.dp else 0.8.dp,
                color = when {
                    focused -> palette.ink
                    selected -> palette.accent
                    else -> palette.ink.copy(alpha = 0.28f)
                },
                shape = shape,
            )
            .selectable(
                selected = selected,
                interactionSource = interaction,
                indication = null,
                role = Role.RadioButton,
                onClick = onClick,
            )
            .padding(horizontal = 11.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (swatch != null) {
            Box(
                Modifier
                    .size(11.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(swatch)
                    .border(0.6.dp, palette.ink.copy(alpha = 0.4f), RoundedCornerShape(2.dp)),
            )
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = text,
            style = BaimiaoType.labelMedium,
            color = if (selected) onAccent else palette.ink.copy(alpha = 0.86f),
            maxLines = 1,
        )
    }
}

@Composable
private fun ReaderSwitchRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    palette: ReaderPalette,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(4.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 46.dp)
            .clip(shape)
            .border(if (focused) 2.dp else 0.dp, if (focused) palette.accent else Color.Transparent, shape)
            .toggleable(
                value = checked,
                interactionSource = interaction,
                indication = null,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = BaimiaoType.bodyMedium, color = palette.ink)
            Text(description, style = BaimiaoType.labelSmall, color = palette.ink.copy(alpha = 0.56f))
        }
        Spacer(Modifier.width(10.dp))
        Box(
            modifier = Modifier
                .width(36.dp)
                .height(20.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(if (checked) palette.accent else palette.ink.copy(alpha = 0.20f)),
            contentAlignment = Alignment.CenterStart,
        ) {
            Box(
                modifier = Modifier
                    .padding(horizontal = 3.dp)
                    .width(14.dp)
                    .height(14.dp)
                    .graphicsLayer { translationX = if (checked) 16.dp.toPx() else 0f }
                    .clip(RoundedCornerShape(2.dp))
                    .background(palette.sheet),
            )
        }
    }
}
