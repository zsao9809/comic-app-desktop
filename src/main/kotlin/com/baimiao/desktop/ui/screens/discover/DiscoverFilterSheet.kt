package com.baimiao.desktop.ui.screens.discover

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
import androidx.compose.ui.zIndex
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

/** 发现页内共享的题材标签缓存（MangaDex 标签列表较大，关闭再打开筛选时无需重新请求/闪烁）。 */
internal class DiscoverTagCache {
    val bySource: SnapshotStateMap<String, List<SourceTag>> = mutableStateMapOf()
}

/**
 * 来源能力驱动的筛选弹层：固定头部（标题 + 重置）、可滚动筛选区、固定底部操作区（取消 + 应用）。
 * 以全屏覆盖层形式渲染在发现页根 Box 的最后，Esc 或点击遮罩关闭（不应用）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DiscoverFilterSheet(
    source: ComicSource,
    query: String,
    initialFilters: SearchFilters,
    tagCache: DiscoverTagCache,
    onDismiss: () -> Unit,
    onApply: (SearchFilters) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BaimiaoTheme.colors
    val caps = source.capabilities
    val trimmedQuery = query.trim()
    val queryBlank = trimmedQuery.isEmpty()
    val defaultSort = defaultSortFor(caps)
    val sortOptions = if (caps.supportsSort) {
        caps.supportedSorts.filter { it != MangaSort.RELEVANCE || !queryBlank }
    } else {
        emptyList()
    }
    val showSortSection = caps.supportsSort && sortOptions.isNotEmpty()
    val showStatusSection = caps.supportsStatusFilter
    val tagsAllowedWithQuery = queryBlank || caps.supportsTagWithQuery
    val showTagSection = caps.supportsTagFilter && tagsAllowedWithQuery
    val hasAnySection = showSortSection || showStatusSection || showTagSection
    val statusEnabled = caps.supportsStatusFilter && (queryBlank || caps.supportsStatusWithQuery)

    val normalizedInitial = remember(source.id, trimmedQuery, initialFilters) {
        normalizeFilters(caps, trimmedQuery, initialFilters)
    }

    var draftSort by remember(source.id) { mutableStateOf(normalizedInitial.sort) }
    var draftStatuses by remember(source.id) { mutableStateOf(normalizedInitial.statuses) }
    var draftTagIds by remember(source.id) { mutableStateOf(normalizedInitial.tagIds) }

    val cachedTags = tagCache.bySource[source.id]
    var tags by remember(source.id) { mutableStateOf(cachedTags.orEmpty()) }
    var tagsLoaded by remember(source.id) { mutableStateOf(cachedTags != null) }
    var tagsLoading by remember(source.id) { mutableStateOf(false) }
    var tagsError by remember(source.id) { mutableStateOf<String?>(null) }
    var tagsTick by remember(source.id) { mutableStateOf(0) }

    LaunchedEffect(source.id, tagsTick) {
        if (!caps.supportsTagFilter || !tagsAllowedWithQuery) return@LaunchedEffect
        if (tagsLoaded && tagsTick == 0) return@LaunchedEffect
        tagsLoading = true
        tagsError = null
        try {
            val loaded = source.tags()
            tags = loaded
            tagsLoaded = true
            tagCache.bySource[source.id] = loaded
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            tagsLoaded = true
            tagsError = SourceErrorMessages.message(e)
        } finally {
            tagsLoading = false
        }
    }

    val selectedSort: MangaSort? = draftSort.takeIf { it in sortOptions }
        ?: sortOptions.firstOrNull { it == defaultSort }
        ?: sortOptions.firstOrNull()

    val groupedTags = remember(tags) {
        tags.groupBy { tag -> tag.group.trim().ifEmpty { FilterStrings.UNGROUPED } }.toList()
    }

    fun resetDraft() {
        draftSort = defaultSort.takeIf { it in sortOptions && (it != MangaSort.RELEVANCE || !queryBlank) }
            ?: sortOptions.firstOrNull { it != MangaSort.RELEVANCE }
            ?: sortOptions.firstOrNull()
            ?: defaultSort
        draftStatuses = emptySet()
        draftTagIds = emptySet()
    }

    fun buildDraftFilters(): SearchFilters = SearchFilters(
        query = "",
        tagIds = if (caps.supportsTagFilter && tagsAllowedWithQuery) draftTagIds else emptySet(),
        statuses = if (statusEnabled) draftStatuses else emptySet(),
        sort = selectedSort ?: defaultSort,
    )

    val focusRequester = remember { FocusRequester() }
    val scrimInteraction = remember { MutableInteractionSource() }
    val panelShape = RoundedCornerShape(6.dp)

    LaunchedEffect(Unit) {
        runCatching { focusRequester.requestFocus() }
    }

    Box(modifier.fillMaxSize().zIndex(40f)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.scrim.copy(alpha = 0.44f))
                .clickable(
                    interactionSource = scrimInteraction,
                    indication = null,
                    onClickLabel = FilterStrings.CLOSE_OVERLAY,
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
                    // 吞掉面板空白区域的指针事件，避免穿透到遮罩触发关闭（不引入额外可点击语义）。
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
                            text = FilterStrings.SHEET_TITLE,
                            style = BaimiaoType.headlineSmall,
                            color = colors.ink,
                            modifier = Modifier.semantics { heading() },
                        )
                        Text(
                            text = if (queryBlank) {
                                FilterStrings.SHEET_SUBTITLE_BROWSE
                            } else {
                                FilterStrings.sheetSubtitleQuery(trimmedQuery)
                            },
                            style = BaimiaoType.bodySmall,
                            color = colors.inkMuted,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    BaimiaoTextButton(text = FilterStrings.RESET, onClick = { resetDraft() })
                }
                Hairline(color = colors.rule)
                LazyColumn(
                    modifier = Modifier.weight(1f, fill = false).fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    if (!hasAnySection) {
                        item(key = "no-filters") {
                            Text(
                                text = FilterStrings.NO_FILTERS,
                                style = BaimiaoType.bodyMedium,
                                color = colors.inkMuted,
                            )
                        }
                    } else {
                        if (showSortSection) {
                            item(key = "section-sort") {
                                FilterSection(title = FilterStrings.SECTION_SORT, hint = FilterStrings.SINGLE_CHOICE) {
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
                            item(key = "section-status") {
                                FilterSection(
                                    title = FilterStrings.SECTION_STATUS,
                                    hint = if (statusEnabled) FilterStrings.MULTI_CHOICE else null,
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
                                            message = FilterStrings.STATUS_DISABLED_WITH_QUERY,
                                            tone = NoticeTone.INFO,
                                        )
                                    }
                                }
                            }
                        }
                        if (showTagSection) {
                            when {
                                tags.isNotEmpty() -> {
                                    item(key = "tags-heading") {
                                        val hint = buildString {
                                            append(
                                                if (caps.supportsMultiTagFilter) {
                                                    FilterStrings.MULTI_CHOICE
                                                } else {
                                                    FilterStrings.SINGLE_CHOICE
                                                },
                                            )
                                            if (draftTagIds.isNotEmpty()) {
                                                append(" · ")
                                                append(FilterStrings.selectedCount(draftTagIds.size))
                                            }
                                        }
                                        FilterSectionTitle(title = FilterStrings.SECTION_TAGS, hint = hint)
                                    }
                                    items(
                                        items = groupedTags,
                                        key = { pair -> "tag-group:${pair.first}" },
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
                                    item(key = "tags-error") {
                                        FilterSection(title = FilterStrings.SECTION_TAGS) {
                                            InlineNotice(
                                                message = tagsError ?: FilterStrings.TAGS_LOAD_FAILED,
                                                tone = NoticeTone.ERROR,
                                                actionText = FilterStrings.RETRY,
                                                onAction = { tagsTick += 1 },
                                            )
                                        }
                                    }
                                }
                                tagsLoaded && !tagsLoading -> {
                                    item(key = "tags-empty") {
                                        FilterSection(title = FilterStrings.SECTION_TAGS) {
                                            Text(
                                                text = FilterStrings.TAGS_EMPTY,
                                                style = BaimiaoType.bodySmall,
                                                color = colors.inkFaint,
                                            )
                                        }
                                    }
                                }
                                else -> {
                                    item(key = "tags-loading") {
                                        FilterSection(title = FilterStrings.SECTION_TAGS) {
                                            InlineLoading(FilterStrings.TAGS_LOADING)
                                        }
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
                        text = FilterStrings.CANCEL,
                        onClick = onDismiss,
                        primary = false,
                        minHeight = 42.dp,
                    )
                    BaimiaoButton(
                        text = FilterStrings.APPLY,
                        onClick = { onApply(buildDraftFilters()) },
                        minHeight = 42.dp,
                    )
                }
            }
        }
    }
}

@Composable
private fun FilterSectionTitle(title: String, hint: String? = null, modifier: Modifier = Modifier) {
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
private fun FilterSection(
    title: String,
    hint: String? = null,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Column(modifier.fillMaxWidth()) {
        FilterSectionTitle(title = title, hint = hint)
        Spacer(Modifier.height(9.dp))
        content()
    }
}

private object FilterStrings {
    const val SHEET_TITLE = "筛选与排序"
    const val SHEET_SUBTITLE_BROWSE = "按当前内容源支持的条件下筛选作品"
    const val RESET = "重置"
    const val CANCEL = "取消"
    const val APPLY = "应用"
    const val CLOSE_OVERLAY = "关闭筛选"
    const val NO_FILTERS = "当前内容源仅支持关键词搜索，暂无可用的筛选条件。"
    const val SECTION_SORT = "排序"
    const val SECTION_STATUS = "状态"
    const val SECTION_TAGS = "题材"
    const val SINGLE_CHOICE = "单选"
    const val MULTI_CHOICE = "可多选"
    const val STATUS_DISABLED_WITH_QUERY = "关键词搜索时不支持状态筛选，清除关键词后可按状态筛选。"
    const val TAGS_LOADING = "正在加载题材标签…"
    const val TAGS_LOAD_FAILED = "题材标签加载失败，请稍后重试。"
    const val TAGS_EMPTY = "暂无可用的题材标签。"
    const val RETRY = "重试"
    const val UNGROUPED = "其他"
    fun sheetSubtitleQuery(query: String) = "当前关键词：「$query」"
    fun selectedCount(count: Int) = "已选 $count 项"
}
