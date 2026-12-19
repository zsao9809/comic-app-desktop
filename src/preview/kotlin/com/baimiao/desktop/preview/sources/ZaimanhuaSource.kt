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
    baseUrl: String = "https://v4api.zaimanhua.com/app/v1",
    private val parser: ZaimanhuaParser = ZaimanhuaParser(),
    private val rateLimiter: SourceRateLimiter = SourceRateLimiter(maxRequests = 2, windowMillis = 1_000L),
    private val retryDelay: suspend (Long) -> Unit = { delay(it) },
) : ComicSource {
    private val apiBaseUrl: String = baseUrl.trimEnd('/')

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

    private val detailCache = object : LinkedHashMap<String, ZaimanhuaMangaPage>(DETAIL_CACHE_SIZE, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ZaimanhuaMangaPage>?): Boolean =
            size > DETAIL_CACHE_SIZE
    }
    private val cacheEpoch = AtomicLong(0L)
    private val detailMutex = Mutex()

    override suspend fun popular(limit: Int, offset: Int): ComicListPage = guardedSource {
        listPage(limit, offset) { page -> filterUrl(page, sortType = 2) }
    }

    override suspend fun latest(limit: Int, offset: Int): ComicListPage = guardedSource {
        listPage(limit, offset) { page -> filterUrl(page, sortType = 1) }
    }

    override suspend fun search(
        filters: SearchFilters,
        limit: Int,
        offset: Int,
    ): ComicListPage = guardedSource {
        val query = filters.query.trim()
        if (query.isNotEmpty()) {
            val encoded = encodeQueryComponent(query)
            listPage(limit, offset) { page ->
                "$apiBaseUrl/search/index?keyword=$encoded&page=$page&sort=0&size=$PAGE_SIZE"
            }
        } else {
            listPage(limit, offset) { page -> filterUrl(page, sortType = 1) }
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
        val pages = parser.parsePages(fetchText("$apiBaseUrl/comic/chapter/$mangaId/$chapter"))
        if (pages.isEmpty()) throw SourceException.NotFound()
        pages
    }

    override suspend fun tags(): List<SourceTag> = emptyList()

    override fun clearTransientCache() {
        synchronized(detailCache) {
            cacheEpoch.incrementAndGet()
            detailCache.clear()
        }
    }

    override fun diagnosticEndpoints(): List<SourceEndpointProbe> = listOf(
        SourceEndpointProbe(
            id = "zaimanhua-filter-api",
            name = "分类列表 API",
            url = "$apiBaseUrl/comic/filter/list?status=0&theme=0&zone=0&cate=0&sortType=1&page=1&size=20",
            kind = SourceEndpointKind.API,
            headers = mapOf(
                "Accept" to "application/json",
                "Accept-Language" to PREVIEW_ACCEPT_LANGUAGE,
            ),
        ),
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

    private suspend fun listPage(
        limit: Int,
        offset: Int,
        buildUrl: (Int) -> String,
    ): ComicListPage {
        val safeOffset = offset.coerceAtLeast(0)
        val safeLimit = limit.coerceAtLeast(1)
        var page = safeOffset / PAGE_SIZE + 1
        var skip = safeOffset % PAGE_SIZE
        val collected = mutableListOf<Comic>()
        var total: Int? = null
        var lastPageFull = false
        var lastPageEmpty = false
        var pagesFetched = 0
        while (collected.size < safeLimit && pagesFetched < MAX_COLLECT_PAGES) {
            val parsed = parser.parseListPage(fetchText(buildUrl(page)))
            pagesFetched++
            parsed.total?.let { total = it }
            val raw = parsed.items
            lastPageFull = raw.size >= PAGE_SIZE
            lastPageEmpty = raw.isEmpty()
            if (lastPageEmpty) break
            collected += raw.drop(skip).take(safeLimit - collected.size)
            skip = 0
            page++
            if (!lastPageFull) break
            val knownTotal = total
            if (knownTotal != null && (page - 1) * PAGE_SIZE >= knownTotal) break
        }
        val nextOffset = safeOffset + collected.size
        val knownTotal = total
        val hasMore = when {
            lastPageEmpty -> false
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

    private fun filterUrl(page: Int, sortType: Int): String =
        "$apiBaseUrl/comic/filter/list?status=0&theme=0&zone=0&cate=0&sortType=$sortType&page=$page&size=$PAGE_SIZE"

    private suspend fun detailPage(mangaId: String): ZaimanhuaMangaPage {
        requireNumericId(mangaId)
        synchronized(detailCache) { detailCache[mangaId] }?.let { return it }
        return detailMutex.withLock {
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
                return parser.parseDetail(
                    fetchText("$apiBaseUrl/comic/detail/$mangaId?channel=android"),
                    mangaId,
                )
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
        private const val PAGE_SIZE = 20
        private const val DETAIL_CACHE_SIZE = 4
        private const val MAX_COLLECT_PAGES = 50
        private const val RETRY_DELAY_MS = 250L
        private val CHAPTER_ID = Regex("""^(\d+):(\d+)$""")
    }
}
