package com.baimiao.desktop.preview.sources

import com.baimiao.desktop.core.model.ChapterListPage
import com.baimiao.desktop.core.model.Comic
import com.baimiao.desktop.core.model.ComicListPage
import com.baimiao.desktop.core.model.ComicPage
import com.baimiao.desktop.core.model.ComicSource
import com.baimiao.desktop.core.model.MangaSort
import com.baimiao.desktop.core.model.Paging
import com.baimiao.desktop.core.model.SearchFilters
import com.baimiao.desktop.core.model.SourceCapabilities
import com.baimiao.desktop.core.model.SourceEndpointKind
import com.baimiao.desktop.core.model.SourceEndpointProbe
import com.baimiao.desktop.core.model.SourceException
import com.baimiao.desktop.core.model.SourceTag
import com.baimiao.desktop.data.source.SourceRateLimiter
import com.baimiao.desktop.data.source.awaitSourceText
import com.baimiao.desktop.data.source.baimiaoLanguage
import com.baimiao.desktop.data.source.defaultSourceHttpClient
import com.baimiao.desktop.data.source.guardedSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.atomic.AtomicLong

/**
 * Preview-only Zaimanhua source, ported from the Android app (MIT) and adapted to the desktop
 * [ComicSource] contract. Never compiled or packaged into release builds.
 */
class ZaimanhuaSource internal constructor(
    private val client: OkHttpClient = defaultSourceHttpClient(),
    baseUrl: String = DEFAULT_BASE_URL,
    private val parser: ZaimanhuaParser = ZaimanhuaParser(),
    private val rateLimiter: SourceRateLimiter = SourceRateLimiter(maxRequests = 2, windowMillis = 1_000L),
    private val retryDelay: suspend (Long) -> Unit = { delay(it) },
    baseUrls: List<String>? = null,
    private val endpointStore: EndpointPreferenceStore = NoOpEndpointPreferenceStore,
) : ComicSource {
    private val candidateBaseUrls: List<String> = resolveCandidateBaseUrls(baseUrl, baseUrls)
    private val endpoints = SourceEndpointPool(
        sourceId = SOURCE_ID,
        candidates = candidateBaseUrls,
        store = endpointStore,
        attemptTimeoutMs = POOL_ATTEMPT_TIMEOUT_MS,
        totalTimeoutMs = POOL_TOTAL_TIMEOUT_MS,
    )

    override val id: String = SOURCE_ID
    override val name: String = "再漫画"
    override val description: String = "中文漫画聚合 · 非官方公开 API · 仅个人使用"
    override val websiteUrl: String = "https://www.zaimanhua.com"
    override val capabilities: SourceCapabilities = SourceCapabilities(
        supportsLatest = true,
        supportsSort = false,
        supportedSorts = emptyList(),
        supportsStatusFilter = false,
        supportsStatusWithQuery = true,
        supportsTagFilter = false,
        supportsTagWithQuery = true,
        supportsMultiTagFilter = false,
        supportsDataSaver = false,
        supportsAuthorSearch = false,
        supportsTagSearch = false,
        supportsDownload = true,
        defaultSort = MangaSort.POPULAR,
        searchHint = "搜索作品标题或关键词",
        sourceNote = PREVIEW_SOURCE_NOTE,
    )
    override val supportsNetworkReset: Boolean = true

    private val detailCache = object : LinkedHashMap<String, ZaimanhuaMangaPage>(DETAIL_CACHE_SIZE, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ZaimanhuaMangaPage>?): Boolean =
            size > DETAIL_CACHE_SIZE
    }
    private val cacheEpoch = AtomicLong(0L)
    private val detailLocks = Array(DETAIL_LOCK_STRIPES) { Mutex() }

    override suspend fun popular(limit: Int, offset: Int): ComicListPage = guardedSource {
        listPage(limit, offset) { page -> filterPath(page, sortType = 2) }
    }

    override suspend fun latest(limit: Int, offset: Int): ComicListPage = guardedSource {
        listPage(limit, offset) { page -> filterPath(page, sortType = 1) }
    }

    override suspend fun search(
        filters: SearchFilters,
        limit: Int,
        offset: Int,
    ): ComicListPage = guardedSource {
        val query = filters.query.trim()
        if (query.isNotEmpty()) {
            val encoded = encodeQueryComponent(query)
            listPage(limit, offset, pcApi = true) { page ->
                "/api/v1/comic2/search?keyword=$encoded&page=$page&size=$PAGE_SIZE"
            }
        } else {
            listPage(limit, offset) { page -> filterPath(page, sortType = 1) }
        }
    }

    override suspend fun detail(mangaId: String): Comic = guardedSource {
        detailPage(mangaId).manga
    }

    override suspend fun chapters(mangaId: String, offset: Int, limit: Int): ChapterListPage = guardedSource {
        val all = detailPage(mangaId).chapters
        val slice = Paging.slice(all, offset, limit)
        ChapterListPage(slice.items, slice.hasMore, slice.total, slice.nextOffset)
    }

    override suspend fun pages(chapterId: String, dataSaver: Boolean): List<ComicPage> = guardedSource {
        val match = CHAPTER_ID.matchEntire(chapterId) ?: throw SourceException.NotFound()
        val mangaId = match.groupValues[1]
        val chapter = match.groupValues[2]
        fetchParsed("/comic/chapter/$mangaId/$chapter") { body ->
            val pages = parser.parsePages(body)
            if (pages.isEmpty()) throw SourceException.NotFound()
            pages
        }
    }

    override suspend fun tags(): List<SourceTag> = emptyList()

    override fun clearTransientCache() {
        synchronized(detailCache) {
            cacheEpoch.incrementAndGet()
            detailCache.clear()
        }
    }

    override fun resetNetworkState(): Boolean {
        endpoints.reset()
        clearTransientCache()
        return true
    }

    override fun diagnosticEndpoints(): List<SourceEndpointProbe> {
        val filterProbes = endpoints.candidates().mapIndexed { index, base ->
            val primary = index == 0
            val idSuffix = if (primary) "" else "-${index + 1}"
            val nameSuffix = if (primary) "" else "（备用 $index）"
            SourceEndpointProbe(
                id = "zaimanhua-filter-api$idSuffix",
                name = "分类列表 API$nameSuffix",
                url = base + filterPath(page = 1, sortType = 1),
                kind = SourceEndpointKind.API,
                headers = mapOf(
                    "Accept" to "application/json",
                    "Accept-Language" to PREVIEW_ACCEPT_LANGUAGE,
                ),
            )
        }
        return filterProbes + listOf(
            SourceEndpointProbe(
                id = "zaimanhua-website",
                name = "网站首页",
                url = "https://www.zaimanhua.com/",
                kind = SourceEndpointKind.API,
                headers = mapOf(
                    "Accept" to "text/html,application/xhtml+xml",
                    "Accept-Language" to PREVIEW_ACCEPT_LANGUAGE,
                ),
            ),
            SourceEndpointProbe(
                id = "zaimanhua-images",
                name = "图片 CDN · images.zaimanhua.com",
                url = "https://images.zaimanhua.com/",
                kind = SourceEndpointKind.IMAGE,
            ),
            SourceEndpointProbe(
                id = "zaimanhua-i",
                name = "图片 CDN · i.zaimanhua.com",
                url = "https://i.zaimanhua.com/",
                kind = SourceEndpointKind.IMAGE,
            ),
        )
    }

    private suspend fun listPage(
        limit: Int,
        offset: Int,
        pcApi: Boolean = false,
        buildPath: (Int) -> String,
    ): ComicListPage {
        val safeOffset = offset.coerceAtLeast(0)
        val safeLimit = limit.coerceAtLeast(1)
        var page = safeOffset / PAGE_SIZE + 1
        var skip = safeOffset % PAGE_SIZE
        val collected = mutableListOf<Comic>()
        var total: Int? = null
        var lastPageFull = false
        var lastPageEmpty = false
        var stalledEmptyPage = false
        var rowsFetched = 0
        var pagesFetched = 0
        while (collected.size < safeLimit && pagesFetched < MAX_COLLECT_PAGES) {
            val parsed = fetchParsed(buildPath(page), pcApi = pcApi) { body ->
                parser.parseListPage(body)
            }
            pagesFetched++
            parsed.total?.takeIf { it > 0 }?.let { total = it }
            val rawCount = parsed.rawCount.coerceAtLeast(parsed.items.size)
            lastPageFull = rawCount >= PAGE_SIZE
            lastPageEmpty = rawCount == 0
            if (lastPageEmpty) break
            rowsFetched += rawCount
            collected += parsed.items.drop(skip).take(safeLimit - collected.size)
            skip = 0
            val knownTotal = total
            val rowsThroughPage = (page - 1).toLong() * PAGE_SIZE + rowsFetched
            page++
            if (!lastPageFull) break
            if (parsed.items.isEmpty()) {
                stalledEmptyPage = true
                break
            }
            if (knownTotal != null && rowsThroughPage >= knownTotal.toLong()) break
        }
        val nextOffset = safeOffset + collected.size
        val knownTotal = total
        val hasMore = when {
            lastPageEmpty || stalledEmptyPage -> false
            knownTotal != null -> nextOffset < knownTotal
            else -> lastPageFull && collected.isNotEmpty()
        }
        return ComicListPage(
            items = collected,
            hasMore = hasMore,
            total = knownTotal,
            nextOffset = nextOffset,
        )
    }

    private fun filterPath(page: Int, sortType: Int): String =
        "/comic/filter/list?status=0&theme=0&zone=0&cate=0&sortType=$sortType&page=$page&size=$PAGE_SIZE"

    private suspend fun detailPage(mangaId: String): ZaimanhuaMangaPage {
        requireNumericId(mangaId)
        synchronized(detailCache) { detailCache[mangaId] }?.let { return it }
        val lock = detailLocks[Math.floorMod(mangaId.hashCode(), detailLocks.size)]
        return lock.withLock {
            val snapshot = synchronized(detailCache) {
                detailCache[mangaId] to cacheEpoch.get()
            }
            snapshot.first?.let { return@withLock it }
            val epoch = snapshot.second
            val parsed = fetchDetail(mangaId)
            synchronized(detailCache) {
                if (cacheEpoch.get() == epoch) detailCache[mangaId] = parsed
            }
            parsed
        }
    }

    private suspend fun fetchDetail(mangaId: String): ZaimanhuaMangaPage {
        var last: Exception? = null
        repeat(2) { attempt ->
            try {
                return fetchParsed("/comic/detail/$mangaId?channel=android") { body ->
                    parser.parseDetail(body, mangaId)
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (source: SourceException) {
                if (source is SourceException.NotFound ||
                    source is SourceException.RateLimited ||
                    source is SourceException.Cancelled
                ) {
                    throw source
                }
                last = source
                if (attempt == 0) retryDelay(RETRY_DELAY_MS)
            } catch (error: Exception) {
                last = error
                if (attempt == 0) retryDelay(RETRY_DELAY_MS)
            }
        }
        throw last ?: SourceException.Parse()
    }

    private suspend fun <T> fetchParsed(
        path: String,
        pcApi: Boolean = false,
        parse: (String) -> T,
    ): T = endpoints.execute { base ->
        val url = if (pcApi) pcApiUrl(base, path) else base + path
        parse(fetchText(url))
    }

    // The legacy /search/index API returns many removed works whose /comic/detail answer is
    // errno=2; the PC catalog search keeps IDs in sync with the current detail catalog.
    private fun pcApiUrl(base: String, path: String): String =
        base.trimEnd('/').removeSuffix("/app/v1") + path

    private suspend fun fetchText(url: String): String {
        rateLimiter.acquire()
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .baimiaoLanguage()
            .build()
        return client.awaitSourceText(request)
    }

    companion object {
        const val SOURCE_ID = "zaimanhua"
        const val DEFAULT_BASE_URL = "https://v4api.zaimanhua.com/app/v1"
        val DEFAULT_BASE_URLS: List<String> = listOf(
            DEFAULT_BASE_URL,
            "https://v3api.zaimanhua.com/app/v1",
        )
        private const val PAGE_SIZE = 20
        private const val DETAIL_CACHE_SIZE = 4
        private const val DETAIL_LOCK_STRIPES = 16
        private const val MAX_COLLECT_PAGES = 50
        private const val RETRY_DELAY_MS = 250L
        private const val POOL_ATTEMPT_TIMEOUT_MS = 8_000L
        private const val POOL_TOTAL_TIMEOUT_MS = 20_000L
        private val CHAPTER_ID = Regex("""^(\d+):(\d+)$""")

        private fun resolveCandidateBaseUrls(baseUrl: String, baseUrls: List<String>?): List<String> {
            val explicit = baseUrls
                ?.map { it.trim().trimEnd('/') }
                ?.filter { it.isNotEmpty() }
                ?.distinct()
                .orEmpty()
            if (explicit.isNotEmpty()) return explicit
            val normalized = baseUrl.trim().trimEnd('/')
            return if (normalized == DEFAULT_BASE_URL || normalized.isEmpty()) {
                DEFAULT_BASE_URLS
            } else {
                listOf(normalized)
            }
        }
    }
}
