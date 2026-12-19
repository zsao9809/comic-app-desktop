package com.baimiao.desktop.ui.screens.discover

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.baimiao.desktop.AppContainer
import com.baimiao.desktop.core.model.Comic
import com.baimiao.desktop.core.model.ComicListPage
import com.baimiao.desktop.core.model.ComicSource
import com.baimiao.desktop.core.model.ExploreSection
import com.baimiao.desktop.core.model.MangaSort
import com.baimiao.desktop.core.model.PublicationStatus
import com.baimiao.desktop.core.model.SearchFilters
import com.baimiao.desktop.core.model.SourceCapabilities
import com.baimiao.desktop.core.model.SourceErrorMessages
import com.baimiao.desktop.core.model.SourceId
import com.baimiao.desktop.data.db.LibraryRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal const val DISCOVER_PAGE_SIZE = 20

internal enum class DiscoverMode { BROWSE, RESULTS }

internal data class DiscoverCriteria(
    val mode: DiscoverMode,
    val section: ExploreSection,
    val query: String,
    val filters: SearchFilters,
)

/** 归一化后该来源实际生效的默认排序。 */
internal fun defaultSortFor(caps: SourceCapabilities): MangaSort {
    if (!caps.supportsSort) return caps.defaultSort
    return caps.defaultSort.takeIf { it in caps.supportedSorts } ?: caps.supportedSorts.firstOrNull() ?: MangaSort.POPULAR
}

/**
 * 按来源能力与关键词归一化筛选条件（不含 query 字段，query 由调用方单独保存）：
 * - 不支持排序 → 回到来源默认排序；不支持某排序 → 回到默认排序；
 * - 空关键词下 RELEVANCE 映射为默认排序（MangaDex 为 POPULAR）；
 * - 不支持题材/状态、或关键词搜索不支持状态时，对应集合清空。
 */
internal fun normalizeFilters(caps: SourceCapabilities, query: String, filters: SearchFilters): SearchFilters {
    val trimmed = query.trim()
    val sortOptions = if (caps.supportsSort) caps.supportedSorts else emptyList()
    val fallbackSort = defaultSortFor(caps)
    var sort = filters.sort.takeIf { it in sortOptions } ?: fallbackSort
    if (sort == MangaSort.RELEVANCE && trimmed.isEmpty()) {
        sort = fallbackSort.takeIf { it != MangaSort.RELEVANCE }
            ?: sortOptions.firstOrNull { it != MangaSort.RELEVANCE }
            ?: fallbackSort
    }
    val statuses = if (caps.supportsStatusFilter && (trimmed.isEmpty() || caps.supportsStatusWithQuery)) {
        filters.statuses.filterTo(LinkedHashSet()) { it in PublicationStatus.filterable }
    } else {
        emptySet()
    }
    val tagIds = if (caps.supportsTagFilter && (trimmed.isEmpty() || caps.supportsTagWithQuery)) {
        val cleaned = filters.tagIds.filterTo(LinkedHashSet()) { it.isNotBlank() }
        if (caps.supportsMultiTagFilter) cleaned else cleaned.take(1).toCollection(LinkedHashSet())
    } else {
        emptySet()
    }
    return SearchFilters(query = "", tagIds = tagIds, statuses = statuses, sort = sort)
}

internal fun defaultFilters(caps: SourceCapabilities): SearchFilters =
    normalizeFilters(caps, "", SearchFilters(sort = defaultSortFor(caps)))

/** 是否存在显式的筛选条件（题材、状态，或非默认的排序）。 */
internal fun hasFacetFilters(caps: SourceCapabilities, filters: SearchFilters): Boolean =
    filters.tagIds.isNotEmpty() || filters.statuses.isNotEmpty() ||
        (caps.supportsSort && filters.sort != defaultSortFor(caps))

/**
 * 发现页状态机：持有浏览/结果数据、分页与刷新任务、搜索历史。
 * 所有协程运行在界面作用域（[scope]），每次新请求递增 generation，旧结果与迟到错误一律丢弃。
 */
internal class DiscoverController(
    private val container: AppContainer,
    private val scope: CoroutineScope,
    private val onMessage: (String) -> Unit,
) {
    val sources: List<ComicSource> = container.sources.all

    private var initialJob: Job? = null
    private var refreshJob: Job? = null
    private var loadMoreJob: Job? = null
    private var generation: Long = 0L
    private var started: Boolean = false

    var sourceId: String by mutableStateOf(resolveInitialSourceId())
        private set

    val source: ComicSource
        get() = sources.firstOrNull { it.id == sourceId } ?: sources.first()

    var section: ExploreSection by mutableStateOf(ExploreSection.POPULAR)
        private set

    var queryInput: String by mutableStateOf("")
        private set

    var appliedQuery: String by mutableStateOf("")
        private set

    var appliedFilters: SearchFilters by mutableStateOf(defaultFilters(source.capabilities))
        private set

    var currentCriteria: DiscoverCriteria? by mutableStateOf(null)
        private set

    val mode: DiscoverMode
        get() = currentCriteria?.mode ?: DiscoverMode.BROWSE

    var items: List<Comic> by mutableStateOf(emptyList())
        private set

    var total: Int? by mutableStateOf(null)
        private set

    var hasMore: Boolean by mutableStateOf(false)
        private set

    var nextOffset: Int by mutableStateOf(0)
        private set

    var initialLoading: Boolean by mutableStateOf(true)
        private set

    var initialError: String? by mutableStateOf(null)
        private set

    var loadingMore: Boolean by mutableStateOf(false)
        private set

    var loadMoreError: String? by mutableStateOf(null)
        private set

    var refreshing: Boolean by mutableStateOf(false)
        private set

    var refreshError: String? by mutableStateOf(null)
        private set

    var history: List<String> by mutableStateOf(emptyList())
        private set

    private fun resolveInitialSourceId(): String {
        val settings = container.settingsStore.current
        val saved = settings.defaultSource
        return saved.takeIf { id -> sources.any { it.id == id } }
            ?: sources.firstOrNull { it.id == SourceId.DONGMAN.wire }?.id
            ?: sources.first().id
    }

    fun ensureStarted() {
        if (started) return
        started = true
        appliedQuery = ""
        queryInput = ""
        appliedFilters = defaultFilters(source.capabilities)
        start(criteriaFor("", appliedFilters))
    }

    fun updateQueryInput(value: String) {
        queryInput = value
    }

    fun submitKeyword(raw: String = queryInput) {
        val text = raw.trim()
        queryInput = text
        val caps = source.capabilities
        val facets = normalizeFilters(caps, text, appliedFilters)
        if (text.isNotEmpty()) recordHistory(text)
        start(criteriaFor(text, facets))
    }

    fun clearKeyword() {
        val caps = source.capabilities
        queryInput = ""
        val facets = normalizeFilters(caps, "", appliedFilters)
        start(criteriaFor("", facets))
    }

    fun clearAllFilters() {
        val caps = source.capabilities
        val facets = defaultFilters(caps)
        start(criteriaFor(appliedQuery, facets))
    }

    fun applyFilters(filters: SearchFilters) {
        val caps = source.capabilities
        val query = appliedQuery
        val facets = normalizeFilters(caps, query, filters)
        val criteria = criteriaFor(query, facets)
        val current = currentCriteria
        // 与当前应用状态一致且没有初始错误：不重复请求（进行中的请求或已有结果都保持）。
        if (current != null && criteria == current && initialError == null) return
        queryInput = query
        start(criteria)
    }

    fun selectSection(next: ExploreSection) {
        if (mode == DiscoverMode.RESULTS) return
        val caps = source.capabilities
        if (next == section && currentCriteria != null && initialError == null) return
        section = next
        val facets = normalizeFilters(caps, "", appliedFilters)
        start(criteriaFor("", facets, section = next))
    }

    fun switchSource(newId: String) {
        if (newId == sourceId) return
        val next = sources.firstOrNull { it.id == newId } ?: return
        sourceId = next.id
        runCatching { container.settingsStore.update { it.copy(defaultSource = next.id) } }
            .onFailure { onMessage(ControllerStrings.sourceSaveFailed(SourceErrorMessages.message(it))) }
        section = ExploreSection.POPULAR
        queryInput = ""
        appliedQuery = ""
        val facets = defaultFilters(next.capabilities)
        appliedFilters = facets
        start(criteriaFor("", facets, section = ExploreSection.POPULAR))
    }

    fun retryInitial() {
        val criteria = currentCriteria ?: criteriaFor(
            appliedQuery,
            normalizeFilters(source.capabilities, appliedQuery, appliedFilters),
        )
        start(criteria)
    }

    fun refresh() {
        val criteria = currentCriteria ?: return
        if (initialLoading || refreshing) return
        val gen = generation
        val src = source
        loadMoreJob?.cancel()
        loadMoreJob = null
        loadingMore = false
        loadMoreError = null
        refreshJob?.cancel()
        refreshing = true
        refreshError = null
        refreshJob = scope.launch {
            try {
                val page = fetchPage(src, criteria, DISCOVER_PAGE_SIZE, 0)
                if (gen != generation) return@launch
                refreshing = false
                refreshError = null
                applyFirstPage(page, offset = 0)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (gen != generation) return@launch
                refreshing = false
                refreshError = SourceErrorMessages.message(e)
            }
        }
    }

    fun loadMore() {
        if (initialLoading || refreshing || loadingMore || !hasMore) return
        val criteria = currentCriteria ?: return
        val gen = generation
        val offset = nextOffset
        val src = source
        loadMoreJob?.cancel()
        loadingMore = true
        loadMoreError = null
        loadMoreJob = scope.launch {
            try {
                val page = fetchPage(src, criteria, DISCOVER_PAGE_SIZE, offset)
                if (gen != generation) return@launch
                val seen = items.mapTo(HashSet()) { it.id }
                val appended = page.items.filter { seen.add(it.id) }
                items = items + appended
                total = page.total ?: total
                val next = page.nextOffset?.takeIf { it > offset } ?: (offset + page.items.size)
                nextOffset = next
                hasMore = page.hasMore && next > offset
                loadingMore = false
                loadMoreError = null
                refreshError = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (gen != generation) return@launch
                loadingMore = false
                loadMoreError = SourceErrorMessages.message(e)
            }
        }
    }

    fun refreshHistory() {
        scope.launch {
            try {
                readHistoryIntoState()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                onMessage(ControllerStrings.historyReadFailed(SourceErrorMessages.message(e)))
            }
        }
    }

    fun deleteHistory(query: String) {
        val target = query.trim()
        if (target.isEmpty()) return
        scope.launch {
            try {
                container.library.removeSearchQuery(target)
                readHistoryIntoState()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                onMessage(ControllerStrings.historyDeleteFailed(SourceErrorMessages.message(e)))
            }
        }
    }

    fun clearHistory() {
        scope.launch {
            try {
                container.library.clearSearchHistory()
                history = emptyList()
                onMessage(ControllerStrings.HISTORY_CLEARED)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                onMessage(ControllerStrings.historyClearFailed(SourceErrorMessages.message(e)))
            }
        }
    }

    private fun recordHistory(text: String) {
        scope.launch {
            try {
                container.library.addSearchQuery(text)
                readHistoryIntoState()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                onMessage(ControllerStrings.historySaveFailed(SourceErrorMessages.message(e)))
            }
        }
    }

    private suspend fun readHistoryIntoState() {
        val entries = container.library.getSearchHistory()
        history = entries.asSequence()
            .map { it.query.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .take(LibraryRepository.MAX_SEARCH_HISTORY)
            .toList()
    }

    private fun criteriaFor(
        query: String,
        filters: SearchFilters,
        section: ExploreSection = this.section,
    ): DiscoverCriteria {
        val trimmed = query.trim()
        val results = trimmed.isNotEmpty() || hasFacetFilters(source.capabilities, filters)
        return DiscoverCriteria(
            mode = if (results) DiscoverMode.RESULTS else DiscoverMode.BROWSE,
            section = section,
            query = trimmed,
            filters = filters,
        )
    }

    private fun start(criteria: DiscoverCriteria) {
        val src = source
        val gen = ++generation
        cancelJobs()
        currentCriteria = criteria
        appliedQuery = criteria.query
        appliedFilters = criteria.filters
        items = emptyList()
        total = null
        hasMore = false
        nextOffset = 0
        initialLoading = true
        initialError = null
        loadingMore = false
        loadMoreError = null
        refreshing = false
        refreshError = null
        initialJob = scope.launch {
            try {
                val page = fetchPage(src, criteria, DISCOVER_PAGE_SIZE, 0)
                if (gen != generation) return@launch
                applyFirstPage(page, offset = 0)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (gen != generation) return@launch
                initialLoading = false
                initialError = SourceErrorMessages.message(e)
            }
        }
    }

    private fun cancelJobs() {
        initialJob?.cancel()
        refreshJob?.cancel()
        loadMoreJob?.cancel()
        initialJob = null
        refreshJob = null
        loadMoreJob = null
    }

    private fun applyFirstPage(page: ComicListPage, offset: Int) {
        items = page.items.distinctBy { it.id }
        total = page.total
        val next = page.nextOffset?.takeIf { it > offset } ?: (offset + page.items.size)
        nextOffset = next
        hasMore = page.hasMore && next > offset
        initialLoading = false
        initialError = null
    }

    private suspend fun fetchPage(
        src: ComicSource,
        criteria: DiscoverCriteria,
        limit: Int,
        offset: Int,
    ): ComicListPage = when (criteria.mode) {
        DiscoverMode.BROWSE -> when (criteria.section) {
            ExploreSection.POPULAR -> src.popular(limit, offset)
            ExploreSection.LATEST -> src.latest(limit, offset)
        }
        DiscoverMode.RESULTS -> src.search(
            filters = criteria.filters.copy(query = criteria.query),
            limit = limit,
            offset = offset,
        )
    }
}

private object ControllerStrings {
    fun sourceSaveFailed(reason: String) = "没能保存默认内容源：$reason"
    fun historySaveFailed(reason: String) = "没能保存搜索记录：$reason"
    fun historyReadFailed(reason: String) = "读取搜索历史失败：$reason"
    fun historyDeleteFailed(reason: String) = "删除搜索记录失败：$reason"
    fun historyClearFailed(reason: String) = "清空搜索历史失败：$reason"
    const val HISTORY_CLEARED = "已清空搜索历史"
}
