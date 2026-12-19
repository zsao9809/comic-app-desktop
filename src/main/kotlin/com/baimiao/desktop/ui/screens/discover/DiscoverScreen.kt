package com.baimiao.desktop.ui.screens.discover

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.zIndex
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.baimiao.desktop.AppContainer
import com.baimiao.desktop.core.model.Comic
import com.baimiao.desktop.core.model.ExploreSection
import com.baimiao.desktop.core.model.PublicationStatus
import com.baimiao.desktop.core.model.SearchFilters
import com.baimiao.desktop.core.model.SourceCapabilities
import com.baimiao.desktop.core.model.SourceErrorMessages
import com.baimiao.desktop.ui.components.BaimiaoButton
import com.baimiao.desktop.ui.components.BaimiaoChoiceChip
import com.baimiao.desktop.ui.components.BaimiaoConfirmDialog
import com.baimiao.desktop.ui.components.BaimiaoIconButton
import com.baimiao.desktop.ui.components.BaimiaoTextButton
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
import java.util.Locale
import kotlin.math.roundToInt

/**
 * 发现页：官方来源切换、热门/最新浏览、关键词搜索、来源能力驱动的筛选弹层与搜索历史浮层。
 * 所有网络/数据库调用都经 [DiscoverController] 在协程中执行，旧请求会随新请求取消并被 generation 丢弃。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DiscoverScreen(
    container: AppContainer,
    onOpenComic: (Comic) -> Unit,
    onMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BaimiaoTheme.colors
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val currentOnMessage by rememberUpdatedState(onMessage)
    val controller = remember(container) {
        DiscoverController(container, scope) { message -> currentOnMessage(message) }
    }
    val tagCache = remember { DiscoverTagCache() }
    // 新的查询/筛选/来源/浏览分区会生成新的网格状态，自然回到顶部；刷新不改变 criteria，保留滚动位置。
    val gridState = remember(controller.currentCriteria) { LazyGridState() }

    LaunchedEffect(controller) {
        controller.ensureStarted()
        controller.refreshHistory()
    }

    var searchFocused by remember { mutableStateOf(false) }
    var historySuppressed by remember { mutableStateOf(false) }
    var showFilterSheet by remember { mutableStateOf(false) }
    var pendingAdultSourceId by remember { mutableStateOf<String?>(null) }
    var rootOrigin by remember { mutableStateOf(Offset.Zero) }
    var rootSize by remember { mutableStateOf(IntSize.Zero) }
    var searchRowRect by remember { mutableStateOf(Rect.Zero) }
    var searchFieldRect by remember { mutableStateOf(Rect.Zero) }

    LaunchedEffect(searchFocused) {
        if (searchFocused) controller.refreshHistory()
    }

    val source = controller.source
    val caps = source.capabilities
    val mode = controller.mode
    val historyVisible = searchFocused && !historySuppressed && !showFilterSheet && controller.history.isNotEmpty()
    val filterCount = controller.appliedFilters.tagIds.size +
        controller.appliedFilters.statuses.size +
        (if (caps.supportsSort && controller.appliedFilters.sort != defaultSortFor(caps)) 1 else 0)

    val dismissHistory = {
        historySuppressed = true
        focusManager.clearFocus()
    }
    val openFilterSheet = {
        historySuppressed = true
        focusManager.clearFocus()
        showFilterSheet = true
    }

    CompositionLocalProvider(LocalImageLoader provides container.imageLoader) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.paper)
            .onGloballyPositioned { coords ->
                val origin = coords.positionInRoot()
                if (origin != rootOrigin) rootOrigin = origin
                if (coords.size != rootSize) rootSize = coords.size
            },
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .widthIn(max = 1180.dp)
                .fillMaxWidth()
                .fillMaxHeight()
                .padding(horizontal = 28.dp),
        ) {
            Spacer(Modifier.height(20.dp))

            // 页头：衬线大标题 + 当前来源说明 + 刷新（刷新中禁用并显示细进度）
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .width(4.dp)
                                .height(26.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(colors.seal),
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = DiscoverStrings.TITLE,
                            style = BaimiaoType.displaySmall,
                            color = colors.ink,
                            modifier = Modifier.semantics { heading() },
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = DiscoverStrings.subtitle(source.name, source.description),
                        style = BaimiaoType.bodyMedium,
                        color = colors.inkMuted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.width(16.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (controller.refreshing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            color = colors.indigo,
                            strokeWidth = 1.5.dp,
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    BaimiaoButton(
                        text = if (controller.refreshing) DiscoverStrings.REFRESHING else DiscoverStrings.REFRESH,
                        onClick = {
                            if (controller.initialError != null) controller.retryInitial() else controller.refresh()
                        },
                        leadingIcon = Icons.Outlined.Refresh,
                        primary = false,
                        enabled = !controller.refreshing && !controller.initialLoading,
                        minHeight = 42.dp,
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            // 来源切换：写入默认来源，取消旧请求并重置搜索/筛选/浏览分区；成人预览源需先完成年龄确认
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                Text(DiscoverStrings.SOURCE_LABEL, style = BaimiaoType.labelMedium, color = colors.inkMuted, modifier = Modifier.padding(top = 9.dp))
                Spacer(Modifier.width(10.dp))
                FlowRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    controller.sources.forEach { item ->
                        val confirmed = item.id in container.settingsStore.current.confirmedAdultSourceIds
                        val suffix = when {
                            item.isAdultContent && !confirmed -> " · 成人"
                            item.isPreviewOnly -> " · 预览"
                            else -> ""
                        }
                        BaimiaoChoiceChip(
                            text = item.name + suffix,
                            selected = item.id == controller.sourceId,
                            onClick = {
                                if (item.id == controller.sourceId) return@BaimiaoChoiceChip
                                if (item.isAdultContent && !confirmed) {
                                    pendingAdultSourceId = item.id
                                } else {
                                    controller.switchSource(item.id)
                                }
                            },
                            multiSelect = false,
                        )
                    }
                }
                if (mode == DiscoverMode.BROWSE && !controller.initialLoading && controller.items.isNotEmpty()) {
                    val total = controller.total
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = if (total != null) DiscoverStrings.totalCount(total) else DiscoverStrings.loadedCount(controller.items.size),
                        style = BaimiaoType.labelSmall,
                        color = colors.inkFaint,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 9.dp),
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            // 搜索行：自绘搜索框 + 筛选按钮（带已选数量）
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .onGloballyPositioned { coords ->
                        val rect = coords.boundsInRoot()
                        if (rect != searchRowRect) searchRowRect = rect
                    },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .onGloballyPositioned { coords ->
                            val rect = coords.boundsInRoot()
                            if (rect != searchFieldRect) searchFieldRect = rect
                        },
                ) {
                    DiscoverSearchField(
                        value = controller.queryInput,
                        placeholder = caps.searchHint,
                        focused = searchFocused,
                        onValueChange = { controller.updateQueryInput(it) },
                        onSubmit = {
                            historySuppressed = true
                            focusManager.clearFocus()
                            controller.submitKeyword()
                        },
                        onClear = { controller.updateQueryInput("") },
                        onEscape = {
                            historySuppressed = true
                            focusManager.clearFocus()
                        },
                        onFocusChanged = { isFocused ->
                            searchFocused = isFocused
                            if (isFocused) historySuppressed = false
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                FilterButton(count = filterCount, onClick = openFilterSheet)
            }

            Spacer(Modifier.height(10.dp))

            // 刷新失败提示：保留旧结果，在顶部/列表上方提供重试
            if (controller.refreshError != null) {
                InlineNotice(
                    message = controller.refreshError ?: "",
                    actionText = DiscoverStrings.RETRY,
                    onAction = { controller.refresh() },
                    tone = NoticeTone.ERROR,
                    modifier = Modifier.padding(bottom = 10.dp),
                )
            }

            // 模式条：浏览态显示热门/最新；结果态显示关键词/总数/筛选摘要与清除动作
            if (mode == DiscoverMode.BROWSE) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BaimiaoChoiceChip(
                        text = ExploreSection.POPULAR.label,
                        selected = controller.section == ExploreSection.POPULAR,
                        onClick = { controller.selectSection(ExploreSection.POPULAR) },
                        multiSelect = false,
                    )
                    if (caps.supportsLatest) {
                        Spacer(Modifier.width(8.dp))
                        BaimiaoChoiceChip(
                            text = ExploreSection.LATEST.label,
                            selected = controller.section == ExploreSection.LATEST,
                            onClick = { controller.selectSection(ExploreSection.LATEST) },
                            multiSelect = false,
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = if (controller.section == ExploreSection.POPULAR) {
                            DiscoverStrings.BROWSE_POPULAR_HINT
                        } else {
                            DiscoverStrings.BROWSE_LATEST_HINT
                        },
                        style = BaimiaoType.labelSmall,
                        color = colors.inkFaint,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            } else {
                ResultsSummaryBar(
                    query = controller.appliedQuery,
                    total = if (controller.initialLoading) null else controller.total,
                    summary = filterSummary(caps, controller.appliedFilters),
                    canClearKeyword = controller.appliedQuery.isNotEmpty(),
                    canClearFilters = hasFacetFilters(caps, controller.appliedFilters),
                    onClearKeyword = { controller.clearKeyword() },
                    onClearFilters = { controller.clearAllFilters() },
                    modifier = Modifier.padding(bottom = 10.dp),
                )
            }

            // 列表区域：加载骨架 / 首屏错误 / 空态 / 结果网格
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    controller.initialLoading -> SkeletonGrid(Modifier.fillMaxSize())
                    controller.initialError != null -> {
                        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                            ErrorState(
                                message = controller.initialError ?: "",
                                title = DiscoverStrings.ERROR_TITLE,
                                onRetry = { controller.retryInitial() },
                                modifier = Modifier.padding(top = 24.dp),
                            )
                        }
                    }
                    controller.items.isEmpty() -> {
                        DiscoverEmptyContent(
                            inResults = mode == DiscoverMode.RESULTS,
                            query = controller.appliedQuery,
                            hasKeyword = controller.appliedQuery.isNotEmpty(),
                            hasFilters = hasFacetFilters(caps, controller.appliedFilters),
                            onClearFilters = { controller.clearAllFilters() },
                            onClearKeyword = { controller.clearKeyword() },
                            onReload = { controller.retryInitial() },
                        )
                    }
                    else -> {
                        LazyVerticalGrid(
                            columns = GridCells.Adaptive(minSize = 150.dp),
                            state = gridState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(top = 4.dp, bottom = 28.dp),
                            horizontalArrangement = Arrangement.spacedBy(18.dp),
                            verticalArrangement = Arrangement.spacedBy(20.dp),
                        ) {
                            items(
                                items = controller.items,
                                key = { comic -> "${comic.sourceId}:${comic.id}" },
                            ) { comic ->
                                ComicCard(
                                    comic = comic,
                                    sourceName = source.name,
                                    onClick = { onOpenComic(comic) },
                                )
                            }
                            if (controller.hasMore || controller.loadingMore || controller.loadMoreError != null) {
                                item(
                                    key = "load-more-footer",
                                    span = { GridItemSpan(maxLineSpan) },
                                ) {
                                    LoadMoreFooter(
                                        loading = controller.loadingMore,
                                        error = controller.loadMoreError,
                                        canLoadMore = controller.hasMore && !controller.refreshing,
                                        onLoadMore = { controller.loadMore() },
                                    )
                                }
                            } else if (controller.items.isNotEmpty()) {
                                item(
                                    key = "load-more-end",
                                    span = { GridItemSpan(maxLineSpan) },
                                ) {
                                    Text(
                                        text = DiscoverStrings.LOAD_END,
                                        style = BaimiaoType.labelSmall,
                                        color = colors.inkFaint,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // ---------------- 搜索历史浮层（透明遮罩只挖出搜索行，面板贴在搜索框正下方） ----------------
        if (historyVisible) {
            val rootW = rootSize.width
            val rootH = rootSize.height
            if (rootW > 0 && rootH > 0 && searchRowRect.width > 0f && searchFieldRect.width > 0f) {
                val holeLeft = (searchRowRect.left - rootOrigin.x).roundToInt().coerceIn(0, rootW)
                val holeTop = (searchRowRect.top - rootOrigin.y).roundToInt().coerceIn(0, rootH)
                val holeRight = (searchRowRect.right - rootOrigin.x).roundToInt().coerceIn(holeLeft, rootW)
                val holeBottom = (searchRowRect.bottom - rootOrigin.y).roundToInt().coerceIn(holeTop, rootH)

                DismissScrim(x = 0, y = 0, widthPx = rootW, heightPx = holeTop, onClick = dismissHistory)
                DismissScrim(
                    x = 0,
                    y = holeBottom,
                    widthPx = rootW,
                    heightPx = rootH - holeBottom,
                    onClick = dismissHistory,
                )
                DismissScrim(
                    x = 0,
                    y = holeTop,
                    widthPx = holeLeft,
                    heightPx = holeBottom - holeTop,
                    onClick = dismissHistory,
                )
                DismissScrim(
                    x = holeRight,
                    y = holeTop,
                    widthPx = rootW - holeRight,
                    heightPx = holeBottom - holeTop,
                    onClick = dismissHistory,
                )

                val density = LocalDensity.current
                val dropdownOffset = IntOffset(
                    x = (searchFieldRect.left - rootOrigin.x).roundToInt().coerceAtLeast(0),
                    y = (searchFieldRect.bottom - rootOrigin.y + with(density) { 6.dp.toPx() }).roundToInt(),
                )
                val dropdownWidth = with(density) { searchFieldRect.width.toDp().coerceAtMost(520.dp) }
                Box(
                    modifier = Modifier
                        .offset { dropdownOffset }
                        .width(dropdownWidth)
                        .zIndex(11f),
                ) {
                    SearchHistoryPanel(
                        history = controller.history,
                        onPick = { entry ->
                            historySuppressed = true
                            focusManager.clearFocus()
                            controller.submitKeyword(entry)
                        },
                        onDelete = { entry -> controller.deleteHistory(entry) },
                        onClearAll = { controller.clearHistory() },
                    )
                }
            }
        }

        // ---------------- 筛选弹层（来源能力驱动，最后绘制） ----------------
        if (showFilterSheet) {
            DiscoverFilterSheet(
                source = source,
                query = controller.appliedQuery,
                initialFilters = controller.appliedFilters,
                tagCache = tagCache,
                onDismiss = { showFilterSheet = false },
                onApply = { filters ->
                    showFilterSheet = false
                    controller.applyFilters(filters)
                },
            )
        }

        val pendingAdult = pendingAdultSourceId
        if (pendingAdult != null) {
            val adultSource = controller.sources.firstOrNull { it.id == pendingAdult }
            BaimiaoConfirmDialog(
                title = "确认进入成人内容源？",
                message = "「${adultSource?.name ?: pendingAdult}」是非官方成人内容预览源，仅在预览版提供，正式版不包含。" +
                    "请确认你已年满 18 岁（或所在地区法定成年年龄），并仅在个人调试范围内使用。",
                confirmText = "我已成年，继续",
                dismissText = "取消",
                dangerous = true,
                onDismissRequest = { pendingAdultSourceId = null },
                onConfirm = {
                    pendingAdultSourceId = null
                    val result = runCatching {
                        container.settingsStore.update {
                            it.copy(
                                confirmedAdultSourceIds = it.confirmedAdultSourceIds + pendingAdult,
                                defaultSource = pendingAdult,
                            )
                        }
                    }
                    result.onSuccess {
                        controller.switchSource(pendingAdult)
                        onMessage("已切换到「${adultSource?.name ?: pendingAdult}」（已确认成人内容）")
                    }.onFailure {
                        onMessage("切换内容源失败：${SourceErrorMessages.message(it)}")
                    }
                },
            )
        }
    }
    }
}

@Composable
private fun DiscoverSearchField(
    value: String,
    placeholder: String,
    focused: Boolean,
    onValueChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onClear: () -> Unit,
    onEscape: () -> Unit,
    onFocusChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BaimiaoTheme.colors
    val shape = RoundedCornerShape(4.dp)
    val borderColor = if (focused) colors.indigo else colors.ink.copy(alpha = 0.32f)
    val borderWidth = if (focused) 1.6.dp else 0.8.dp
    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(shape)
            .background(colors.paperRaised)
            .border(borderWidth, borderColor, shape)
            .padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Outlined.Search,
            contentDescription = null,
            tint = if (focused) colors.indigo else colors.inkMuted,
            modifier = Modifier.size(19.dp),
        )
        Spacer(Modifier.width(9.dp))
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier
                .weight(1f)
                .onFocusChanged { onFocusChanged(it.isFocused) }
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown) {
                        when (event.key) {
                            Key.Enter, Key.NumPadEnter -> {
                                onSubmit()
                                true
                            }
                            Key.Escape -> {
                                onEscape()
                                true
                            }
                            else -> false
                        }
                    } else {
                        false
                    }
                },
            singleLine = true,
            textStyle = BaimiaoType.bodyLarge.copy(color = colors.ink),
            cursorBrush = SolidColor(colors.seal),
            decorationBox = { innerTextField ->
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (value.isEmpty()) {
                        Text(
                            text = placeholder.ifBlank { DiscoverStrings.DEFAULT_SEARCH_HINT },
                            style = BaimiaoType.bodyLarge,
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
                contentDescription = DiscoverStrings.CLEAR_KEYWORD,
                onClick = onClear,
                size = 34.dp,
                iconSize = 17.dp,
                tint = colors.inkMuted,
            )
        } else {
            Spacer(Modifier.width(4.dp))
        }
        BaimiaoButton(
            text = DiscoverStrings.SEARCH_ACTION,
            onClick = onSubmit,
            minHeight = 36.dp,
            modifier = Modifier.padding(start = 2.dp),
        )
    }
}

@Composable
private fun FilterButton(
    count: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BaimiaoTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(4.dp)
    val active = count > 0
    Row(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(shape)
            .background(if (active) colors.indigoSoft else colors.paperRaised)
            .border(
                width = if (focused) 2.dp else if (active) 1.2.dp else 0.8.dp,
                color = when {
                    focused -> colors.seal
                    active -> colors.indigo
                    else -> colors.rule
                },
                shape = shape,
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClickLabel = DiscoverStrings.filterCountDescription(count),
                onClick = onClick,
            )
            .semantics { contentDescription = DiscoverStrings.filterCountDescription(count) }
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Outlined.Tune,
            contentDescription = null,
            tint = if (active) colors.indigo else colors.ink,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(7.dp))
        Text(
            text = DiscoverStrings.FILTER,
            style = BaimiaoType.labelLarge,
            color = if (active) colors.indigo else colors.ink,
            maxLines = 1,
        )
        if (active) {
            Spacer(Modifier.width(7.dp))
            Box(
                modifier = Modifier
                    .heightIn(min = 20.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.indigo)
                    .padding(horizontal = 6.dp, vertical = 1.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = count.toString(),
                    style = BaimiaoType.labelSmall,
                    color = colors.onIndigo,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun ResultsSummaryBar(
    query: String,
    total: Int?,
    summary: String,
    canClearKeyword: Boolean,
    canClearFilters: Boolean,
    onClearKeyword: () -> Unit,
    onClearFilters: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BaimiaoTheme.colors
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                text = if (query.isNotBlank()) DiscoverStrings.resultTitle(query) else DiscoverStrings.FILTER_RESULTS,
                style = BaimiaoType.headlineSmall,
                color = colors.ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() },
            )
            val subtitle = listOfNotNull(
                total?.let { DiscoverStrings.resultCount(it) },
                summary.takeIf { it.isNotBlank() },
            ).joinToString(" · ")
            if (subtitle.isNotEmpty()) {
                Text(
                    text = subtitle,
                    style = BaimiaoType.bodySmall,
                    color = colors.inkMuted,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        if (canClearKeyword) {
            BaimiaoTextButton(text = DiscoverStrings.CLEAR_KEYWORD, onClick = onClearKeyword)
        }
        if (canClearFilters) {
            BaimiaoTextButton(text = DiscoverStrings.CLEAR_ALL_FILTERS, onClick = onClearFilters)
        }
    }
}

@Composable
private fun ComicCard(
    comic: Comic,
    sourceName: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BaimiaoTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(4.dp)
    val creator = comic.author?.trim()?.takeIf { it.isNotEmpty() } ?: sourceName
    val meta = remember(comic.author, comic.status, comic.latestChapter, sourceName) {
        buildList {
            comic.author?.trim()?.takeIf { it.isNotEmpty() }?.let { add(it) }
            if (comic.status != PublicationStatus.UNKNOWN) add(comic.status.label)
            comic.latestChapter?.trim()?.takeIf { it.isNotEmpty() }?.let { add(DiscoverStrings.updatedTo(it)) }
        }.ifEmpty { listOf(sourceName) }.joinToString(" · ")
    }
    val description = DiscoverStrings.cardDescription(comic.title, creator)
    Column(
        modifier = modifier
            .clip(shape)
            .border(
                width = 2.dp,
                color = if (focused) colors.indigo else Color.Transparent,
                shape = shape,
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClickLabel = DiscoverStrings.OPEN_DETAIL,
                onClick = onClick,
            )
            .semantics(mergeDescendants = true) { contentDescription = description }
            .padding(3.dp),
    ) {
        MangaCover(
            title = comic.title,
            coverUrl = comic.coverUrl,
            modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f),
            cornerRadius = 3.dp,
            contentDescription = null,
        )
        Text(
            text = comic.title,
            style = BaimiaoType.titleSmall,
            color = colors.ink,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp).heightIn(min = 40.dp),
        )
        Text(
            text = meta,
            style = BaimiaoType.labelSmall,
            color = colors.inkFaint,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

@Composable
private fun LoadMoreFooter(
    loading: Boolean,
    error: String?,
    canLoadMore: Boolean,
    onLoadMore: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        when {
            error != null -> InlineNotice(
                message = error,
                actionText = DiscoverStrings.RETRY,
                onAction = onLoadMore,
                tone = NoticeTone.ERROR,
            )
            loading -> Row(
                modifier = Modifier.heightIn(min = 44.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                InlineLoading(text = DiscoverStrings.LOADING_MORE)
            }
            canLoadMore -> BaimiaoButton(
                text = DiscoverStrings.LOAD_MORE,
                onClick = onLoadMore,
                primary = false,
                minHeight = 42.dp,
            )
            else -> Box(Modifier.height(12.dp).fillMaxWidth())
        }
    }
}

@Composable
private fun DiscoverEmptyContent(
    inResults: Boolean,
    query: String,
    hasKeyword: Boolean,
    hasFilters: Boolean,
    onClearFilters: () -> Unit,
    onClearKeyword: () -> Unit,
    onReload: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        when {
            !inResults -> EmptyState(
                title = DiscoverStrings.EMPTY_BROWSE_TITLE,
                message = DiscoverStrings.EMPTY_BROWSE_MESSAGE,
                actionText = DiscoverStrings.RELOAD,
                onAction = onReload,
                modifier = Modifier.padding(top = 24.dp),
            )
            hasFilters -> {
                EmptyState(
                    title = if (hasKeyword) DiscoverStrings.EMPTY_RESULTS_FILTERED_TITLE else DiscoverStrings.EMPTY_FILTERS_TITLE,
                    message = if (hasKeyword) {
                        DiscoverStrings.emptyResultsQueryAndFilters(query)
                    } else {
                        DiscoverStrings.EMPTY_FILTERS_MESSAGE
                    },
                    actionText = DiscoverStrings.CLEAR_ALL_FILTERS,
                    onAction = onClearFilters,
                    modifier = Modifier.padding(top = 24.dp),
                )
                if (hasKeyword) {
                    BaimiaoTextButton(text = DiscoverStrings.CLEAR_KEYWORD, onClick = onClearKeyword)
                }
            }
            hasKeyword -> EmptyState(
                title = DiscoverStrings.EMPTY_RESULTS_TITLE,
                message = DiscoverStrings.emptyResultsQuery(query),
                actionText = DiscoverStrings.CLEAR_KEYWORD,
                onAction = onClearKeyword,
                modifier = Modifier.padding(top = 24.dp),
            )
            else -> EmptyState(
                title = DiscoverStrings.EMPTY_RESULTS_TITLE,
                message = DiscoverStrings.EMPTY_RESULTS_MESSAGE,
                actionText = DiscoverStrings.RELOAD,
                onAction = onReload,
                modifier = Modifier.padding(top = 24.dp),
            )
        }
    }
}

@Composable
private fun SkeletonGrid(modifier: Modifier = Modifier) {
    val colors = BaimiaoTheme.colors
    val transition = rememberInfiniteTransition(label = "discoverSkeleton")
    val pulse by transition.animateFloat(
        initialValue = 0.45f,
        targetValue = 0.85f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "discoverSkeletonAlpha",
    )
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 150.dp),
        modifier = modifier.semantics { contentDescription = DiscoverStrings.SKELETON_LOADING },
        contentPadding = PaddingValues(top = 4.dp, bottom = 28.dp),
        horizontalArrangement = Arrangement.spacedBy(18.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
        userScrollEnabled = false,
    ) {
        items(count = 12, key = { index -> "skeleton-$index" }) {
            Column(
                modifier = Modifier
                    .padding(3.dp),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(2f / 3f)
                        .clip(RoundedCornerShape(4.dp))
                        .background(colors.paperRaised.copy(alpha = pulse))
                        .border(0.6.dp, colors.rule.copy(alpha = 0.8f), RoundedCornerShape(4.dp)),
                )
                Spacer(Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.82f)
                        .height(13.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(colors.rule.copy(alpha = pulse)),
                )
                Spacer(Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.55f)
                        .height(11.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(colors.rule.copy(alpha = pulse * 0.8f)),
                )
            }
        }
    }
}

@Composable
private fun DismissScrim(
    x: Int,
    y: Int,
    widthPx: Int,
    heightPx: Int,
    onClick: () -> Unit,
) {
    if (widthPx <= 0 || heightPx <= 0) return
    val density = LocalDensity.current
    val interaction = remember { MutableInteractionSource() }
    val widthDp = with(density) { widthPx.toDp() }
    val heightDp = with(density) { heightPx.toDp() }
    Box(
        modifier = Modifier
            .offset { IntOffset(x, y) }
            .size(widthDp, heightDp)
            .zIndex(10f)
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClickLabel = DiscoverStrings.CLOSE_HISTORY,
                onClick = onClick,
            ),
    )
}

@Composable
private fun SearchHistoryPanel(
    history: List<String>,
    onPick: (String) -> Unit,
    onDelete: (String) -> Unit,
    onClearAll: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BaimiaoTheme.colors
    val shape = RoundedCornerShape(4.dp)
    Column(
        modifier = modifier
            .shadow(6.dp, shape)
            .clip(shape)
            .background(colors.paperRaised)
            .border(0.6.dp, colors.rule, shape)
            .heightIn(max = 360.dp)
            // 吞掉面板空白区域的指针事件，避免点标题/留白穿透到遮罩关闭浮层。
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        awaitPointerEvent()
                    }
                }
            },
    ) {
        // 固定头部：不随历史列表滚动
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = DiscoverStrings.HISTORY_TITLE,
                style = BaimiaoType.labelMedium,
                color = colors.inkMuted,
                modifier = Modifier.weight(1f),
            )
            BaimiaoTextButton(
                text = DiscoverStrings.HISTORY_CLEAR,
                onClick = onClearAll,
                color = colors.seal,
            )
        }
        Hairline(modifier = Modifier.padding(horizontal = 12.dp), color = colors.rule)
        // 仅历史列表滚动；短列表按内容收起高度
        Column(
            modifier = Modifier
                .weight(1f, fill = false)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(vertical = 4.dp),
        ) {
            history.forEach { entry ->
                HistoryRow(
                    query = entry,
                    onClick = { onPick(entry) },
                    onDelete = { onDelete(entry) },
                )
            }
        }
    }
}

@Composable
private fun HistoryRow(
    query: String,
    onClick: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = BaimiaoTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(3.dp)
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 40.dp)
                .clip(shape)
                .border(
                    width = if (focused) 2.dp else 0.dp,
                    color = if (focused) colors.indigo else Color.Transparent,
                    shape = shape,
                )
                .clickable(
                    interactionSource = interaction,
                    indication = null,
                    role = Role.Button,
                    onClickLabel = DiscoverStrings.historyPickLabel(query),
                    onClick = onClick,
                )
                .padding(horizontal = 6.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Outlined.History,
                contentDescription = null,
                tint = colors.inkFaint,
                modifier = Modifier.size(17.dp),
            )
            Spacer(Modifier.width(9.dp))
            Text(
                text = query,
                style = BaimiaoType.bodyMedium,
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        BaimiaoIconButton(
            icon = Icons.Outlined.Delete,
            contentDescription = DiscoverStrings.deleteHistoryDescription(query),
            onClick = onDelete,
            size = 40.dp,
            iconSize = 18.dp,
            tint = colors.inkMuted,
        )
    }
}

private fun filterSummary(caps: SourceCapabilities, filters: SearchFilters): String {
    val parts = ArrayList<String>(3)
    if (caps.supportsSort && filters.sort != defaultSortFor(caps)) {
        parts += DiscoverStrings.sortSummary(filters.sort.label)
    }
    if (filters.statuses.isNotEmpty()) {
        val labels = PublicationStatus.filterable.filter { it in filters.statuses }.joinToString("、") { it.label }
        if (labels.isNotEmpty()) parts += DiscoverStrings.statusSummary(labels)
    }
    if (filters.tagIds.isNotEmpty()) {
        parts += DiscoverStrings.tagSummary(filters.tagIds.size)
    }
    return parts.joinToString(" · ")
}

private object DiscoverStrings {
    const val TITLE = "发现"
    const val SOURCE_LABEL = "内容源"
    const val REFRESH = "刷新"
    const val REFRESHING = "刷新中…"
    const val RETRY = "重试"
    const val RELOAD = "重新加载"
    const val SEARCH_ACTION = "搜索"
    const val CLEAR_KEYWORD = "清除关键词"
    const val DEFAULT_SEARCH_HINT = "搜索作品、作者"
    const val FILTER = "筛选"
    const val CLEAR_ALL_FILTERS = "清除全部筛选"
    const val FILTER_RESULTS = "筛选结果"
    const val CLOSE_HISTORY = "关闭搜索历史"
    const val HISTORY_TITLE = "最近搜索"
    const val HISTORY_CLEAR = "清空"
    const val OPEN_DETAIL = "查看作品详情"
    const val LOAD_MORE = "加载更多"
    const val LOADING_MORE = "正在加载更多…"
    const val LOAD_END = "已经到底了"
    const val SKELETON_LOADING = "正在加载作品列表"
    const val BROWSE_POPULAR_HINT = "按人气浏览"
    const val BROWSE_LATEST_HINT = "按最近更新浏览"
    const val ERROR_TITLE = "内容没能加载"
    const val EMPTY_BROWSE_TITLE = "暂时没有可展示的作品"
    const val EMPTY_BROWSE_MESSAGE = "当前内容源暂时没有返回作品，可以稍后重新加载或切换内容源。"
    const val EMPTY_RESULTS_TITLE = "没有找到相关作品"
    const val EMPTY_RESULTS_MESSAGE = "换个关键词或筛选条件再试试。"
    const val EMPTY_FILTERS_TITLE = "没有符合筛选条件的作品"
    const val EMPTY_FILTERS_MESSAGE = "当前筛选条件下没有作品，可以清除筛选后再试。"
    const val EMPTY_RESULTS_FILTERED_TITLE = "没有找到匹配的作品"

    fun subtitle(sourceName: String, description: String) = "当前来源：$sourceName · $description"
    fun totalCount(total: Int) = "共 ${formatCount(total)} 部作品"
    fun resultCount(total: Int) = "共 ${formatCount(total)} 部相关作品"
    fun loadedCount(count: Int) = "已加载 $count 部"
    fun updatedTo(text: String) = "更新至 $text"
    fun cardDescription(title: String, creator: String) = "《$title》，$creator"
    fun deleteHistoryDescription(query: String) = "删除搜索记录：$query"
    fun historyPickLabel(query: String) = "搜索 $query"
    fun filterCountDescription(count: Int) = if (count > 0) "筛选，已选 $count 项" else "筛选，未选择条件"
    fun resultTitle(query: String) = "「$query」"
    fun sortSummary(label: String) = "排序：$label"
    fun statusSummary(labels: String) = "状态：$labels"
    fun tagSummary(count: Int) = "题材：已选 $count 项"
    fun emptyResultsQuery(query: String) = "没有找到与“$query”匹配的作品，换个关键词试试。"
    fun emptyResultsQueryAndFilters(query: String) = "没有同时匹配“$query”与当前筛选条件的作品，可以清除关键词或筛选后再试。"

    private fun formatCount(value: Int): String = String.format(Locale.CHINA, "%,d", value)
}
