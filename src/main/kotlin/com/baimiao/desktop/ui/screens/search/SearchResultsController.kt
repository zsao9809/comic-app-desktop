package com.baimiao.desktop.ui.screens.search

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.baimiao.desktop.AppContainer
import com.baimiao.desktop.core.model.Comic
import com.baimiao.desktop.core.model.ComicSource
import com.baimiao.desktop.core.model.MangaSort
import com.baimiao.desktop.core.model.PublicationStatus
import com.baimiao.desktop.core.model.SearchFilters
import com.baimiao.desktop.core.model.SourceCapabilities
import com.baimiao.desktop.core.model.SourceErrorMessages
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal const val SEARCH_PAGE_SIZE: Int = 20
internal const val SEARCH_REFRESH_MIN_VISIBLE_MS: Long = 350L

internal fun comicResultKey(comic: Comic): String = "${comic.sourceId}:${comic.id}"

/**
 * 搜索结果页的默认排序（来源能力驱动）：
 * - 来源不支持排序：回到来源默认排序（RELEVANCE 归为 POPULAR）；
 * - 有关键词：优先 RELEVANCE（MangaDex 搜索默认相关度）；
 * - 无关键词：优先 POPULAR，其次最新等；
 * - 不支持排序或列表为空时退回来源 defaultSort / 首个支持的排序。
 */
internal fun searchDefaultSort(caps: SourceCapabilities, query: String): MangaSort {
    val trimmed = query.trim()
    if (!caps.supportsSort) {
        return caps.defaultSort.takeIf { it != MangaSort.RELEVANCE } ?: MangaSort.POPULAR
    }
    val supported = caps.supportedSorts
    if (supported.isEmpty()) {
        return if (trimmed.isEmpty()) MangaSort.POPULAR else MangaSort.RELEVANCE
    }
    val preferred = if (trimmed.isEmpty()) {
        listOf(MangaSort.POPULAR, MangaSort.LATEST, MangaSort.TITLE, MangaSort.YEAR)
    } else {
        listOf(MangaSort.RELEVANCE, MangaSort.POPULAR, MangaSort.LATEST, MangaSort.TITLE, MangaSort.YEAR)
    }
    return preferred.firstOrNull { it in supported }
        ?: caps.defaultSort.takeIf { it in supported }
        ?: supported.first()
}

/**
 * 按来源能力与关键词归一化搜索筛选条件（query 保持为归一化后的 trim 值）：
 * - 不支持排序 → sort 回到默认；无关键词时 RELEVANCE 回退到默认排序；
 * - 不支持状态筛选、或带关键词但来源不支持状态+关键词 → 清空 statuses；
 * - 不支持题材筛选、或带关键词但来源不支持题材+关键词 → 清空 tagIds；
 * - 不支持多选题材时只保留首个 tagId。
 */
internal fun normalizeSearchFilters(
    caps: SourceCapabilities,
    query: String,
    filters: SearchFilters,
): SearchFilters {
    val trimmed = query.trim()
    val defaultSort = searchDefaultSort(caps, trimmed)
    val sort = if (!caps.supportsSort) {
        defaultSort
    } else {
        val supported = caps.supportedSorts
        val picked = filters.sort.takeIf { it in supported } ?: defaultSort
        if (picked == MangaSort.RELEVANCE && trimmed.isEmpty()) {
            defaultSort.takeIf { it != MangaSort.RELEVANCE }
                ?: supported.firstOrNull { it != MangaSort.RELEVANCE }
                ?: picked
        } else {
            picked
        }
    }
    val statusesAllowed = caps.supportsStatusFilter && (trimmed.isEmpty() || caps.supportsStatusWithQuery)
    val statuses = if (statusesAllowed) {
        filters.statuses.filterTo(LinkedHashSet()) { it in PublicationStatus.filterable }
    } else {
        emptySet()
    }
    val tagsAllowed = caps.supportsTagFilter && (trimmed.isEmpty() || caps.supportsTagWithQuery)
    var tagIds = if (tagsAllowed) {
        filters.tagIds.filterTo(LinkedHashSet()) { it.isNotBlank() }
    } else {
        emptySet()
    }
    if (!caps.supportsMultiTagFilter && tagIds.size > 1) {
        tagIds = linkedSetOf(tagIds.first())
    }
    return SearchFilters(query = trimmed, tagIds = tagIds, statuses = statuses, sort = sort)
}

/** 当前已生效的筛选数量（题材 + 状态 + 非默认排序）。 */
internal fun searchActiveFilterCount(caps: SourceCapabilities, query: String, filters: SearchFilters): Int {
    val defaultSort = searchDefaultSort(caps, query)
    val sortCount = if (caps.supportsSort && filters.sort != defaultSort) 1 else 0
    return filters.tagIds.size + filters.statuses.size + sortCount
}

/** 已应用筛选的文字摘要（排序、状态、题材数量）。 */
internal fun searchFilterSummary(caps: SourceCapabilities, query: String, filters: SearchFilters): String {
    val parts = ArrayList<String>(3)
    val defaultSort = searchDefaultSort(caps, query)
    if (caps.supportsSort && filters.sort != defaultSort) {
        parts += SearchStrings.sortSummary(filters.sort.label)
    }
    if (filters.statuses.isNotEmpty()) {
        val labels = PublicationStatus.filterable.filter { it in filters.statuses }.joinToString("、") { it.label }
        if (labels.isNotEmpty()) parts += SearchStrings.statusSummary(labels)
    }
    if (filters.tagIds.isNotEmpty()) {
        parts += SearchStrings.tagSummary(filters.tagIds.size)
    }
    return parts.joinToString(" · ")
}

internal data class SearchUiState(
    val filters: SearchFilters = SearchFilters(),
    val defaultSort: MangaSort = MangaSort.POPULAR,
    val results: List<Comic> = emptyList(),
    val total: Int? = null,
    val hasMore: Boolean = false,
    val nextOffset: Int = 0,
    val isLoadingInitial: Boolean = false,
    val isRefreshing: Boolean = false,
    val refreshError: String? = null,
    val loadMoreError: String? = null,
    val loadingMore: Boolean = false,
    val initialized: Boolean = false,
    val initialError: String? = null,
)

/**
 * 搜索结果页状态机（固定 sourceId 上下文）：
 * - 首屏/筛选重载：generation 递增并取消旧任务，旧结果一律丢弃；
 * - 刷新：取消在飞加载更多，保留旧结果，至少展示 350ms；失败保留旧结果并给出可重试横幅，
 *   刷新期间与刷新失败未恢复时 loadMore 一律 no-op；旧结果为空时刷新失败进入首屏错误；
 * - 加载更多：按 nextOffset 请求并按 key 去重追加；失败保留已加载结果与 nextOffset，
 *   重试仍从原 offset 发起，不清空已有结果。
 */
internal class SearchResultsController(
    private val container: AppContainer,
    private val source: ComicSource?,
    private val sourceId: String,
    initialQuery: String,
    private val scope: CoroutineScope,
    private val onMessage: (String) -> Unit,
    private val clock: () -> Long = { System.nanoTime() },
) {
    private val query: String = initialQuery.trim()
    private val caps: SourceCapabilities? = source?.capabilities

    private val initialFilters: SearchFilters = if (source != null && caps != null && query.isNotEmpty()) {
        val defaultSort = searchDefaultSort(caps, query)
        normalizeSearchFilters(caps, query, SearchFilters(query = query, sort = defaultSort))
    } else {
        SearchFilters(query = query)
    }

    var state: SearchUiState by mutableStateOf(
        SearchUiState(
            filters = initialFilters,
            defaultSort = if (caps != null) searchDefaultSort(caps, query) else MangaSort.POPULAR,
            isLoadingInitial = source != null && query.isNotEmpty(),
        ),
    )
        private set

    private var started = false
    private var historyRecorded = false
    private var generation = 0L
    private var firstPageJob: Job? = null
    private var refreshJob: Job? = null
    private var loadMoreJob: Job? = null

    fun ensureStarted() {
        if (started) return
        started = true
        val src = source ?: return
        if (query.isEmpty()) {
            state = state.copy(isLoadingInitial = false, initialized = true)
            return
        }
        val srcCaps = src.capabilities
        val defaultSort = searchDefaultSort(srcCaps, query)
        val filters = normalizeSearchFilters(srcCaps, query, SearchFilters(query = query, sort = defaultSort))
        state = state.copy(
            filters = filters,
            defaultSort = defaultSort,
            isLoadingInitial = true,
            initialized = true,
            initialError = null,
            refreshError = null,
            loadMoreError = null,
        )
        recordSearchHistoryOnce()
        startFirstPage(filters, clear = true)
    }

    fun retryInitial() {
        if (source == null || query.isEmpty()) return
        startFirstPage(state.filters, clear = true)
    }

    fun refresh() {
        val src = source ?: return
        val srcCaps = src.capabilities
        if (query.isEmpty()) return
        val current = state
        if (!current.initialized || current.isLoadingInitial || current.isRefreshing) return
        val normalized = normalizeSearchFilters(srcCaps, query, current.filters).copy(query = query)
        val gen = ++generation
        refreshJob?.cancel()
        loadMoreJob?.cancel()
        refreshJob = null
        loadMoreJob = null
        state = state.copy(
            filters = normalized,
            isRefreshing = true,
            refreshError = null,
            loadingMore = false,
            loadMoreError = null,
            initialError = null,
            isLoadingInitial = current.results.isEmpty(),
        )
        val startedAt = clock()
        refreshJob = scope.launch {
            try {
                val page = src.search(normalized, SEARCH_PAGE_SIZE, 0)
                waitRefreshVisibleWindow(startedAt)
                if (gen != generation) return@launch
                val items = page.items.distinctBy { comicResultKey(it) }
                val nextOffset = page.nextOffset?.takeIf { it > 0 } ?: items.size
                state = state.copy(
                    results = items,
                    total = page.total,
                    hasMore = page.hasMore && items.isNotEmpty() && nextOffset > 0,
                    nextOffset = nextOffset,
                    isLoadingInitial = false,
                    isRefreshing = false,
                    refreshError = null,
                    loadMoreError = null,
                    loadingMore = false,
                    initialError = null,
                    initialized = true,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                waitRefreshVisibleWindow(startedAt)
                if (gen != generation) return@launch
                val failure = SourceErrorMessages.message(e)
                val hasOldResults = state.results.isNotEmpty()
                state = if (hasOldResults) {
                    state.copy(
                        isRefreshing = false,
                        refreshError = failure,
                        initialError = null,
                        loadingMore = false,
                        loadMoreError = null,
                    )
                } else {
                    state.copy(
                        isRefreshing = false,
                        refreshError = null,
                        initialError = failure,
                        isLoadingInitial = false,
                        loadingMore = false,
                        loadMoreError = null,
                    )
                }
            }
        }
    }

    fun loadMore() {
        val src = source ?: return
        if (query.isEmpty()) return
        val current = state
        if (!current.initialized) return
        if (current.isLoadingInitial || current.isRefreshing) return
        if (current.loadingMore || !current.hasMore) return
        if (current.refreshError != null) return
        val srcCaps = src.capabilities
        val offset = current.nextOffset.coerceAtLeast(0)
        val filters = normalizeSearchFilters(srcCaps, query, current.filters).copy(query = query)
        val gen = ++generation
        loadMoreJob?.cancel()
        state = state.copy(loadingMore = true, loadMoreError = null)
        loadMoreJob = scope.launch {
            try {
                val page = src.search(filters, SEARCH_PAGE_SIZE, offset)
                if (gen != generation) return@launch
                val currentState = state
                val seen = currentState.results.mapTo(HashSet()) { comicResultKey(it) }
                val appended = page.items.filter { seen.add(comicResultKey(it)) }
                val grew = appended.isNotEmpty()
                val merged = if (grew) currentState.results + appended else currentState.results
                val rawNext = page.nextOffset?.takeIf { it > offset } ?: (offset + page.items.size)
                val next = rawNext.coerceAtLeast(offset)
                val hasMore = page.hasMore && page.items.isNotEmpty() && grew && next > offset
                state = currentState.copy(
                    results = merged,
                    total = page.total ?: currentState.total,
                    hasMore = hasMore,
                    nextOffset = next,
                    loadingMore = false,
                    loadMoreError = null,
                    refreshError = null,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (gen != generation) return@launch
                state = state.copy(
                    loadingMore = false,
                    loadMoreError = SourceErrorMessages.message(e),
                )
            }
        }
    }

    fun applyFilters(filters: SearchFilters) {
        val src = source ?: return
        if (query.isEmpty()) return
        val srcCaps = src.capabilities
        val normalized = normalizeSearchFilters(srcCaps, query, filters).copy(query = query)
        val currentNormalized = normalizeSearchFilters(srcCaps, query, state.filters).copy(query = query)
        if (normalized == currentNormalized && state.initialError == null && !state.isLoadingInitial) return
        startFirstPage(normalized, clear = true)
    }

    fun clearAllFilters() {
        val src = source ?: return
        val defaultSort = searchDefaultSort(src.capabilities, query)
        applyFilters(SearchFilters(query = query, sort = defaultSort))
    }

    /** 离开组合或控制器替换时取消所有在飞请求，防止旧结果/错误再写回。 */
    fun dispose() {
        generation++
        firstPageJob?.cancel()
        refreshJob?.cancel()
        loadMoreJob?.cancel()
        firstPageJob = null
        refreshJob = null
        loadMoreJob = null
    }

    private fun recordSearchHistoryOnce() {
        if (historyRecorded || query.isEmpty()) return
        historyRecorded = true
        scope.launch {
            try {
                withContext(NonCancellable) {
                    container.library.addSearchQuery(query)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                onMessage(SearchStrings.historySaveFailed(SourceErrorMessages.message(e)))
            }
        }
    }

    private fun startFirstPage(filters: SearchFilters, clear: Boolean) {
        val src = source ?: return
        if (query.isEmpty()) return
        val srcCaps = src.capabilities
        val normalized = normalizeSearchFilters(srcCaps, query, filters).copy(query = query)
        val gen = ++generation
        firstPageJob?.cancel()
        refreshJob?.cancel()
        loadMoreJob?.cancel()
        firstPageJob = null
        refreshJob = null
        loadMoreJob = null
        state = state.copy(
            filters = normalized,
            results = if (clear) emptyList() else state.results,
            total = if (clear) null else state.total,
            hasMore = if (clear) false else state.hasMore,
            nextOffset = if (clear) 0 else state.nextOffset,
            isLoadingInitial = true,
            isRefreshing = false,
            refreshError = null,
            loadMoreError = null,
            loadingMore = false,
            initialError = if (clear) null else state.initialError,
            initialized = true,
        )
        firstPageJob = scope.launch {
            try {
                val page = src.search(normalized, SEARCH_PAGE_SIZE, 0)
                if (gen != generation) return@launch
                val items = page.items.distinctBy { comicResultKey(it) }
                val nextOffset = page.nextOffset?.takeIf { it > 0 } ?: items.size
                state = state.copy(
                    results = items,
                    total = page.total,
                    hasMore = page.hasMore && items.isNotEmpty() && nextOffset > 0,
                    nextOffset = nextOffset,
                    isLoadingInitial = false,
                    isRefreshing = false,
                    refreshError = null,
                    loadMoreError = null,
                    loadingMore = false,
                    initialError = null,
                    initialized = true,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (gen != generation) return@launch
                state = state.copy(
                    isLoadingInitial = false,
                    initialError = SourceErrorMessages.message(e),
                    initialized = true,
                    isRefreshing = false,
                    loadingMore = false,
                )
            }
        }
    }

    private suspend fun waitRefreshVisibleWindow(startedAtNanos: Long) {
        val elapsedMs = ((clock() - startedAtNanos) / 1_000_000L).coerceAtLeast(0L)
        val remainingMs = SEARCH_REFRESH_MIN_VISIBLE_MS - elapsedMs
        if (remainingMs > 0L) delay(remainingMs)
    }
}
