package com.baimiao.desktop.ui.screens.search

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.baimiao.desktop.core.model.ComicSource
import com.baimiao.desktop.core.model.MangaSort
import com.baimiao.desktop.core.model.PublicationStatus
import com.baimiao.desktop.core.model.SearchFilters
import com.baimiao.desktop.core.model.SourceErrorMessages
import com.baimiao.desktop.core.model.SourceTag
import com.baimiao.desktop.ui.components.BaimiaoButton
import com.baimiao.desktop.ui.components.BaimiaoChoiceChip
import com.baimiao.desktop.ui.components.BaimiaoTextButton
import com.baimiao.desktop.ui.components.Hairline
import com.baimiao.desktop.ui.components.InlineLoading
import com.baimiao.desktop.ui.components.InlineNotice
import com.baimiao.desktop.ui.components.NoticeTone
import com.baimiao.desktop.ui.theme.BaimiaoTheme
import com.baimiao.desktop.ui.theme.BaimiaoType
import kotlinx.coroutines.CancellationException

/** 搜索结果页的题材标签缓存（来源标签列表较大，关闭再打开筛选时无需重新请求/闪烁）。 */
internal class SearchTagCache {
    val bySource: SnapshotStateMap<String, List<SourceTag>> = mutableStateMapOf()
}

/**
 * 搜索结果页的筛选与排序覆盖层：固定头部（标题 + 重置）、可滚动筛选区、固定底部（取消 + 应用筛选）。
 * 选项完全由来源能力与当前关键词驱动；以全屏覆盖层渲染在搜索结果页根 Box 的最后，Esc 或点击遮罩关闭。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SearchFilterSheet(
    source: ComicSource,
    query: String,
    initialFilters: SearchFilters,
    tagCache: SearchTagCache,
    onDismiss: () -> Unit,
    onApply: (SearchFilters) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BaimiaoTheme.colors
    val caps = source.capabilities
    val trimmedQuery = query.trim()
    val queryBlank = trimmedQuery.isEmpty()
    val defaultSort = searchDefaultSort(caps, trimmedQuery)
    val sortOptions = if (caps.supportsSort) {
        caps.supportedSorts.filter { it != MangaSort.RELEVANCE || !queryBlank }
    } else {
        emptyList()
    }
    val showSortSection = caps.supportsSort && sortOptions.isNotEmpty()
    val showStatusSection = caps.supportsStatusFilter
    val statusEnabled = caps.supportsStatusFilter && (queryBlank || caps.supportsStatusWithQuery)
    val showTagSection = caps.supportsTagFilter && (queryBlank || caps.supportsTagWithQuery)
    val showTagsDisabledNotice = caps.supportsTagFilter && !queryBlank && !caps.supportsTagWithQuery
    val hasAnySection = showSortSection || showStatusSection || showTagSection

    val normalizedInitial = remember(source.id, trimmedQuery, initialFilters) {
        normalizeSearchFilters(caps, trimmedQuery, initialFilters).copy(query = trimmedQuery)
    }
    val initialSort = normalizedInitial.sort.takeIf { it in sortOptions }
        ?: defaultSort.takeIf { it in sortOptions }
        ?: sortOptions.firstOrNull()
        ?: defaultSort

    var draftSort by remember(source.id, trimmedQuery) { mutableStateOf(initialSort) }
    var draftStatuses by remember(source.id, trimmedQuery) { mutableStateOf(normalizedInitial.statuses) }
    var draftTagIds by remember(source.id, trimmedQuery) { mutableStateOf(normalizedInitial.tagIds) }

    val cachedTags = tagCache.bySource[source.id]
    var tags by remember(source.id) { mutableStateOf(cachedTags.orEmpty()) }
    var tagsLoaded by remember(source.id) { mutableStateOf(cachedTags != null) }
    var tagsLoading by remember(source.id) { mutableStateOf(false) }
    var tagsError by remember(source.id) { mutableStateOf<String?>(null) }
    var tagsTick by remember(source.id) { mutableStateOf(0) }

    LaunchedEffect(source.id, tagsTick, showTagSection) {
        if (!showTagSection) return@LaunchedEffect
        val cached = tagCache.bySource[source.id]
        if (cached != null && tagsTick == 0) {
            if (tags != cached) tags = cached
            if (!tagsLoaded) tagsLoaded = true
            return@LaunchedEffect
        }
        tagsLoading = true
        tagsError = null
        try {
            val loaded = source.tags()
            tags = loaded
            tagsLoaded = true
            tagsError = null
            tagCache.bySource[source.id] = loaded
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            tagsError = SourceErrorMessages.message(e)
            tagsLoaded = false
        } finally {
            tagsLoading = false
        }
    }

    val selectedSort = draftSort.takeIf { it in sortOptions }
        ?: defaultSort.takeIf { it in sortOptions }
        ?: sortOptions.firstOrNull()
        ?: defaultSort

    val groupedTags = remember(tags) {
        tags.groupBy { tag -> tag.group.trim().ifEmpty { SearchStrings.UNGROUPED } }.toList()
    }

    fun resetDraft() {
        draftSort = defaultSort.takeIf { it in sortOptions }
            ?: sortOptions.firstOrNull { it != MangaSort.RELEVANCE }
            ?: sortOptions.firstOrNull()
            ?: defaultSort
        draftStatuses = emptySet()
        draftTagIds = emptySet()
    }

    fun buildDraftFilters(): SearchFilters {
        val facets = SearchFilters(
            query = trimmedQuery,
            tagIds = if (showTagSection) draftTagIds else emptySet(),
            statuses = if (statusEnabled) draftStatuses else emptySet(),
            sort = selectedSort,
        )
        return normalizeSearchFilters(caps, trimmedQuery, facets).copy(query = trimmedQuery)
    }

    val focusRequester = remember { FocusRequester() }
    val scrimInteraction = remember { MutableInteractionSource() }
    val panelShape = RoundedCornerShape(6.dp)

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    Box(modifier.fillMaxSize().zIndex(80f)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.scrim.copy(alpha = 0.44f))
                .clickable(
                    interactionSource = scrimInteraction,
                    indication = null,
                    onClickLabel = SearchStrings.CLOSE_FILTER,
                    onClick = onDismiss,
                ),
        )
        BoxWithConstraints(
            modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 24.dp),
            contentAlignment = Alignment.Center,
        ) {
            val maxPanelHeight = maxHeight * 0.86f
            Column(
                modifier = Modifier
                    .widthIn(max = 560.dp)
                    .fillMaxWidth()
                    .heightIn(max = maxPanelHeight)
                    .shadow(8.dp, panelShape)
                    .clip(panelShape)
                    .background(colors.paperRaised)
                    .border(0.6.dp, colors.rule, panelShape)
                    .focusRequester(focusRequester)
                    .focusable()
                    .onPreviewKeyEvent { event ->
                        if (event.type == KeyEventType.KeyDown && event.key == Key.Escape) {
                            onDismiss()
                            true
                        } else {
                            false
                        }
                    }
                    // 吞掉面板空白区域的指针事件，避免穿透到遮罩触发关闭。
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            while (true) {
                                awaitPointerEvent()
                            }
                        }
                    },
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 10.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = SearchStrings.FILTER_TITLE,
                            style = BaimiaoType.headlineSmall,
                            color = colors.ink,
                            modifier = Modifier.semantics { heading() },
                        )
                        Text(
                            text = if (queryBlank) {
                                SearchStrings.SHEET_SUBTITLE_BROWSE
                            } else {
                                SearchStrings.sheetSubtitleQuery(trimmedQuery)
                            },
                            style = BaimiaoType.bodySmall,
                            color = colors.inkMuted,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    BaimiaoTextButton(
                        text = SearchStrings.RESET,
                        onClick = { resetDraft() },
                    )
                }
                Hairline(color = colors.rule)
                LazyColumn(
                    modifier = Modifier.weight(1f, fill = false).fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    if (!hasAnySection && !showTagsDisabledNotice) {
                        item(key = "search-filters-none") {
                            Text(
                                text = SearchStrings.NO_FILTERS,
                                style = BaimiaoType.bodyMedium,
                                color = colors.inkMuted,
                            )
                        }
                    }
                    if (showSortSection) {
                        item(key = "search-section-sort") {
                            SearchFilterSection(
                                title = SearchStrings.SECTION_SORT,
                                hint = SearchStrings.SINGLE_CHOICE,
                            ) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    sortOptions.forEach { option ->
                                        BaimiaoChoiceChip(
                                            text = option.label,
                                            selected = option == selectedSort,
                                            onClick = { draftSort = option },
                                            multiSelect = false,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (showStatusSection) {
                        item(key = "search-section-status") {
                            SearchFilterSection(
                                title = SearchStrings.SECTION_STATUS,
                                hint = if (statusEnabled) SearchStrings.MULTI_CHOICE else null,
                            ) {
                                if (statusEnabled) {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        PublicationStatus.filterable.forEach { status ->
                                            val selected = status in draftStatuses
                                            BaimiaoChoiceChip(
                                                text = status.label,
                                                selected = selected,
                                                multiSelect = true,
                                                onClick = {
                                                    draftStatuses = if (selected) {
                                                        draftStatuses - status
                                                    } else {
                                                        draftStatuses + status
                                                    }
                                                },
                                            )
                                        }
                                    }
                                } else {
                                    InlineNotice(
                                        message = SearchStrings.STATUS_DISABLED_WITH_QUERY,
                                        tone = NoticeTone.INFO,
                                    )
                                }
                            }
                        }
                    }
                    if (showTagsDisabledNotice) {
                        item(key = "search-tags-disabled") {
                            InlineNotice(
                                message = SearchStrings.TAGS_DISABLED_WITH_QUERY,
                                tone = NoticeTone.INFO,
                            )
                        }
                    }
                    if (showTagSection) {
                        when {
                            tags.isNotEmpty() -> {
                                item(key = "search-tags-heading") {
                                    val hint = buildString {
                                        append(
                                            if (caps.supportsMultiTagFilter) {
                                                SearchStrings.MULTI_CHOICE
                                            } else {
                                                SearchStrings.SINGLE_CHOICE
                                            },
                                        )
                                        if (draftTagIds.isNotEmpty()) {
                                            append(" · ")
                                            append(SearchStrings.selectedCount(draftTagIds.size))
                                        }
                                    }
                                    SearchFilterSectionTitle(
                                        title = SearchStrings.SECTION_TAGS,
                                        hint = hint,
                                    )
                                }
                                items(
                                    items = groupedTags,
                                    key = { pair -> "search-tag-group:${pair.first}" },
                                ) { pair ->
                                    val groupName = pair.first
                                    val groupTags = pair.second
                                    Column(Modifier.fillMaxWidth()) {
                                        Text(
                                            text = groupName,
                                            style = BaimiaoType.labelMedium,
                                            color = colors.inkMuted,
                                            modifier = Modifier.padding(bottom = 7.dp),
                                        )
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            groupTags.forEach { tag ->
                                                val selected = tag.id in draftTagIds
                                                BaimiaoChoiceChip(
                                                    text = tag.name,
                                                    selected = selected,
                                                    multiSelect = caps.supportsMultiTagFilter,
                                                    onClick = {
                                                        draftTagIds = if (caps.supportsMultiTagFilter) {
                                                            if (selected) draftTagIds - tag.id else draftTagIds + tag.id
                                                        } else {
                                                            if (selected) emptySet() else setOf(tag.id)
                                                        }
                                                    },
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            tagsError != null -> {
                                item(key = "search-tags-error") {
                                    SearchFilterSection(title = SearchStrings.SECTION_TAGS) {
                                        InlineNotice(
                                            message = tagsError ?: SearchStrings.TAGS_LOAD_FAILED,
                                            tone = NoticeTone.ERROR,
                                            actionText = SearchStrings.RETRY,
                                            onAction = { tagsTick += 1 },
                                        )
                                    }
                                }
                            }
                            tagsLoading || !tagsLoaded -> {
                                item(key = "search-tags-loading") {
                                    SearchFilterSection(title = SearchStrings.SECTION_TAGS) {
                                        InlineLoading(SearchStrings.TAGS_LOADING)
                                    }
                                }
                            }
                            else -> {
                                item(key = "search-tags-empty") {
                                    SearchFilterSection(title = SearchStrings.SECTION_TAGS) {
                                        Text(
                                            text = SearchStrings.TAGS_EMPTY,
                                            style = BaimiaoType.bodySmall,
                                            color = colors.inkFaint,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                Hairline(color = colors.rule)
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                ) {
                    BaimiaoButton(
                        text = SearchStrings.CANCEL,
                        onClick = onDismiss,
                        primary = false,
                        minHeight = 42.dp,
                    )
                    BaimiaoButton(
                        text = SearchStrings.APPLY,
                        onClick = { onApply(buildDraftFilters()) },
                        minHeight = 42.dp,
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchFilterSectionTitle(
    title: String,
    hint: String? = null,
    modifier: Modifier = Modifier,
) {
    val colors = BaimiaoTheme.colors
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .width(3.dp)
                .height(14.dp)
                .clip(RoundedCornerShape(1.5.dp))
                .background(colors.indigo),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = title,
            style = BaimiaoType.titleSmall,
            color = colors.ink,
            modifier = Modifier.weight(1f),
        )
        if (!hint.isNullOrBlank()) {
            Text(
                text = hint,
                style = BaimiaoType.labelSmall,
                color = colors.inkFaint,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
    }
}

@Composable
private fun SearchFilterSection(
    title: String,
    hint: String? = null,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Column(modifier.fillMaxWidth()) {
        SearchFilterSectionTitle(title = title, hint = hint)
        Spacer(Modifier.height(9.dp))
        content()
    }
}
