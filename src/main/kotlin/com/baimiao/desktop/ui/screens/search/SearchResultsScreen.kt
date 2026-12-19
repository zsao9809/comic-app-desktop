package com.baimiao.desktop.ui.screens.search

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.baimiao.desktop.AppContainer
import com.baimiao.desktop.core.model.Comic
import com.baimiao.desktop.core.model.PublicationStatus
import com.baimiao.desktop.ui.components.BaimiaoButton
import com.baimiao.desktop.ui.components.BaimiaoIconButton
import com.baimiao.desktop.ui.components.BaimiaoTextButton
import com.baimiao.desktop.ui.components.EmptyState
import com.baimiao.desktop.ui.components.ErrorState
import com.baimiao.desktop.ui.components.InlineLoading
import com.baimiao.desktop.ui.components.InlineNotice
import com.baimiao.desktop.ui.components.LocalImageLoader
import com.baimiao.desktop.ui.components.MangaCover
import com.baimiao.desktop.ui.components.NoticeTone
import com.baimiao.desktop.ui.components.SubpageHeader
import com.baimiao.desktop.ui.theme.BaimiaoTheme
import com.baimiao.desktop.ui.theme.BaimiaoType

/**
 * 独立搜索结果页：固定 sourceId 上下文，来源能力驱动的筛选与排序浮层、刷新保留旧结果（最短 350ms 反馈）、
 * 刷新失败重试横幅并阻断加载更多、分页加载更多失败按原 offset 重试且保留已加载结果与滚动位置。
 */
@Composable
fun SearchResultsScreen(
    container: AppContainer,
    sourceId: String,
    initialQuery: String,
    onBack: () -> Unit,
    onOpenComic: (Comic) -> Unit,
    onMessage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BaimiaoTheme.colors
    val scope = rememberCoroutineScope()
    val currentOnMessage by rememberUpdatedState(onMessage)
    val query = initialQuery.trim()
    val source = remember(container, sourceId) { container.sources.get(sourceId) }
    val controller = remember(container, sourceId, query, source) {
        SearchResultsController(
            container = container,
            source = source,
            sourceId = sourceId,
            initialQuery = query,
            scope = scope,
            onMessage = { message -> currentOnMessage(message) },
        )
    }
    val tagCache = remember { SearchTagCache() }
    var showFilterSheet by remember(sourceId, query) { mutableStateOf(false) }

    LaunchedEffect(controller) {
        controller.ensureStarted()
    }
    DisposableEffect(controller) {
        onDispose { controller.dispose() }
    }

    val state = controller.state
    val caps = source?.capabilities
    val canSearch = source != null && query.isNotEmpty()
    val activeFilterCount = if (caps != null) searchActiveFilterCount(caps, query, state.filters) else 0
    val filterSummary = if (caps != null) searchFilterSummary(caps, query, state.filters) else ""
    // 筛选条件变化时回到网格顶部；刷新/加载更多/错误重试不改变 filters，滚动位置保持不变。
    val gridState = remember(controller, state.filters) { LazyGridState() }

    CompositionLocalProvider(LocalImageLoader provides container.imageLoader) {
        Box(modifier = modifier.fillMaxSize().background(colors.paper)) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .widthIn(max = 1180.dp)
                    .fillMaxWidth()
                    .fillMaxHeight(),
            ) {
                SubpageHeader(
                    title = SearchStrings.PAGE_TITLE,
                    onBack = onBack,
                    actions = {
                        SearchFilterButton(
                            activeCount = activeFilterCount,
                            enabled = canSearch && !state.isLoadingInitial,
                            onClick = { showFilterSheet = true },
                        )
                        Spacer(Modifier.width(4.dp))
                        if (state.isRefreshing) {
                            Spacer(Modifier.width(6.dp))
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                color = colors.indigo,
                                strokeWidth = 1.5.dp,
                            )
                        }
                        BaimiaoIconButton(
                            icon = Icons.Outlined.Refresh,
                            contentDescription = SearchStrings.REFRESH_SEARCH,
                            onClick = { controller.refresh() },
                            enabled = canSearch && !state.isRefreshing && !state.isLoadingInitial,
                            tint = colors.ink,
                        )
                    },
                )
                when {
                    source == null -> MissingSourceContent(onBack = onBack)
                    query.isEmpty() -> EmptyQueryContent(onBack = onBack)
                    else -> {
                        SearchSummarySection(
                            query = query,
                            total = state.total,
                            summary = filterSummary,
                            hasActiveFilters = activeFilterCount > 0,
                            isRefreshing = state.isRefreshing,
                            refreshError = state.refreshError,
                            onClearFilters = { controller.clearAllFilters() },
                            onRetryRefresh = { controller.refresh() },
                            enabledActions = !state.isLoadingInitial && !state.isRefreshing,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 28.dp),
                        )
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            when {
                                state.isLoadingInitial && state.results.isEmpty() -> {
                                    Box(
                                        modifier = Modifier.fillMaxSize(),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        InlineLoading(text = SearchStrings.LOADING_INITIAL)
                                    }
                                }
                                state.initialError != null && state.results.isEmpty() -> {
                                    Column(
                                        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                    ) {
                                        ErrorState(
                                            title = SearchStrings.ERROR_TITLE,
                                            message = state.initialError ?: "",
                                            onRetry = { controller.retryInitial() },
                                            modifier = Modifier.padding(top = 24.dp),
                                        )
                                    }
                                }
                                state.results.isEmpty() -> {
                                    Column(
                                        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                    ) {
                                        val hasFilters = activeFilterCount > 0
                                        EmptyState(
                                            title = SearchStrings.EMPTY_TITLE,
                                            message = if (hasFilters) {
                                                SearchStrings.emptyFilteredMessage(query)
                                            } else {
                                                SearchStrings.emptyResultsMessage(query)
                                            },
                                            actionText = if (hasFilters) {
                                                SearchStrings.CLEAR_ALL_FILTERS
                                            } else {
                                                SearchStrings.BACK
                                            },
                                            onAction = if (hasFilters) {
                                                { controller.clearAllFilters() }
                                            } else {
                                                onBack
                                            },
                                            modifier = Modifier.padding(top = 24.dp),
                                        )
                                    }
                                }
                                else -> {
                                    LazyVerticalGrid(
                                        columns = GridCells.Adaptive(minSize = 150.dp),
                                        state = gridState,
                                        modifier = Modifier.fillMaxSize(),
                                        contentPadding = PaddingValues(
                                            start = 28.dp,
                                            end = 28.dp,
                                            top = 4.dp,
                                            bottom = 28.dp,
                                        ),
                                        horizontalArrangement = Arrangement.spacedBy(18.dp),
                                        verticalArrangement = Arrangement.spacedBy(20.dp),
                                    ) {
                                        items(
                                            items = state.results,
                                            key = { comic -> comicResultKey(comic) },
                                            contentType = { "search-result" },
                                        ) { comic ->
                                            SearchResultCard(
                                                comic = comic,
                                                sourceName = source.name,
                                                onClick = { onOpenComic(comic) },
                                            )
                                        }
                                        item(
                                            key = "search-load-more-footer",
                                            span = { GridItemSpan(maxLineSpan) },
                                        ) {
                                            SearchLoadMoreFooter(
                                                state = state,
                                                onLoadMore = { controller.loadMore() },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (showFilterSheet && source != null && query.isNotEmpty()) {
                SearchFilterSheet(
                    source = source,
                    query = query,
                    initialFilters = state.filters,
                    tagCache = tagCache,
                    onDismiss = { showFilterSheet = false },
                    onApply = { filters ->
                        showFilterSheet = false
                        controller.applyFilters(filters)
                    },
                )
            }
        }
    }
}

@Composable
private fun MissingSourceContent(onBack: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ErrorState(
            title = SearchStrings.MISSING_SOURCE_TITLE,
            message = SearchStrings.MISSING_SOURCE_MESSAGE,
            modifier = Modifier.padding(top = 24.dp),
        )
        BaimiaoButton(
            text = SearchStrings.BACK,
            onClick = onBack,
            minHeight = 42.dp,
            modifier = Modifier.padding(bottom = 28.dp),
        )
    }
}

@Composable
private fun EmptyQueryContent(onBack: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        EmptyState(
            title = SearchStrings.EMPTY_QUERY_TITLE,
            message = SearchStrings.EMPTY_QUERY_MESSAGE,
            actionText = SearchStrings.BACK,
            onAction = onBack,
            modifier = Modifier.padding(top = 24.dp),
        )
    }
}

@Composable
private fun SearchFilterButton(
    activeCount: Int,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BaimiaoTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(4.dp)
    val active = activeCount > 0
    val description = SearchStrings.filterCountDescription(activeCount)
    val contentColor = when {
        !enabled -> colors.inkFaint.copy(alpha = 0.5f)
        active -> colors.indigo
        else -> colors.ink
    }
    Row(
        modifier = modifier
            .heightIn(min = 38.dp)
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
                enabled = enabled,
                role = Role.Button,
                onClickLabel = description,
                onClick = onClick,
            )
            .semantics { contentDescription = description }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = Icons.Outlined.Tune,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(18.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = SearchStrings.FILTER,
            style = BaimiaoType.labelLarge,
            color = contentColor,
            maxLines = 1,
        )
        if (active) {
            Spacer(Modifier.width(6.dp))
            Box(
                modifier = Modifier
                    .heightIn(min = 20.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (enabled) colors.indigo else colors.inkFaint)
                    .padding(horizontal = 6.dp, vertical = 1.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (activeCount > 99) "99+" else activeCount.toString(),
                    style = BaimiaoType.labelSmall,
                    color = colors.onIndigo,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun SearchSummarySection(
    query: String,
    total: Int?,
    summary: String,
    hasActiveFilters: Boolean,
    isRefreshing: Boolean,
    refreshError: String?,
    onClearFilters: () -> Unit,
    onRetryRefresh: () -> Unit,
    enabledActions: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = BaimiaoTheme.colors
    Column(modifier.padding(top = 12.dp, bottom = 8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = if (query.isNotBlank()) SearchStrings.resultTitle(query) else SearchStrings.FILTER_RESULTS,
                    style = BaimiaoType.headlineSmall,
                    color = colors.ink,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { heading() },
                )
                val subtitle = listOfNotNull(
                    total?.let { SearchStrings.totalCount(it) },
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
            if (hasActiveFilters) {
                BaimiaoTextButton(
                    text = SearchStrings.CLEAR_ALL_FILTERS,
                    onClick = onClearFilters,
                    enabled = enabledActions,
                )
            }
        }
        if (isRefreshing) {
            InlineLoading(
                text = SearchStrings.REFRESHING,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        if (refreshError != null) {
            InlineNotice(
                message = SearchStrings.refreshErrorBanner(refreshError),
                actionText = SearchStrings.RETRY,
                onAction = onRetryRefresh,
                tone = NoticeTone.ERROR,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

@Composable
private fun SearchResultCard(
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
            comic.latestChapter?.trim()?.takeIf { it.isNotEmpty() }?.let { add("更新至 $it") }
        }.ifEmpty { listOf(sourceName) }.joinToString(" · ")
    }
    val description = SearchStrings.cardDescription(comic.title, creator)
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
                onClickLabel = SearchStrings.OPEN_DETAIL,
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
private fun SearchLoadMoreFooter(
    state: SearchUiState,
    onLoadMore: () -> Unit,
) {
    val colors = BaimiaoTheme.colors
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        when {
            state.loadingMore -> {
                InlineLoading(
                    text = SearchStrings.LOADING_MORE,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            }
            state.loadMoreError != null -> {
                InlineNotice(
                    message = state.loadMoreError ?: "",
                    actionText = SearchStrings.RETRY,
                    onAction = onLoadMore,
                    tone = NoticeTone.ERROR,
                )
            }
            state.hasMore -> {
                BaimiaoButton(
                    text = SearchStrings.LOAD_MORE,
                    onClick = onLoadMore,
                    enabled = state.refreshError == null && !state.isRefreshing && !state.isLoadingInitial,
                    primary = false,
                    minHeight = 42.dp,
                )
                if (state.refreshError != null) {
                    Text(
                        text = SearchStrings.LOAD_MORE_BLOCKED,
                        style = BaimiaoType.labelSmall,
                        color = colors.inkFaint,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
            state.results.isNotEmpty() -> {
                Text(
                    text = SearchStrings.LOAD_END,
                    style = BaimiaoType.labelSmall,
                    color = colors.inkFaint,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}
