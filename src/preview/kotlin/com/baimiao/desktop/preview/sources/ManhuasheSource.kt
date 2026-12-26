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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.atomic.AtomicLong

/**
 * Preview-only Manhuashe source, ported from the Android app (MIT) and adapted to the desktop
 * [ComicSource] contract. Never compiled or packaged into release builds.
 */
class ManhuasheSource internal constructor(
    private val client: OkHttpClient = defaultSourceHttpClient(),
    baseUrl: String = DEFAULT_BASE_URL,
    private val parser: ManhuasheParser = ManhuasheParser(),
    private val rateLimiter: SourceRateLimiter = SourceRateLimiter(maxRequests = 2, windowMillis = 1_000L),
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
    override val name: String = "漫画社"
    override val description: String = "中文全本漫画聚合 · 非官方公开页面 · 仅个人使用"
    override val websiteUrl: String = candidateBaseUrls.first()
    override val capabilities: SourceCapabilities = SourceCapabilities(
        supportsLatest = true,
        supportsSort = false,
        supportedSorts = emptyList(),
        supportsStatusFilter = false,
        supportsStatusWithQuery = true,
        supportsTagFilter = true,
        supportsTagWithQuery = false,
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

    private val cacheLock = Any()
    private val cacheEpoch = AtomicLong(0L)
    private val pageCache = object : LinkedHashMap<String, CachedPage>(PAGE_CACHE_SIZE, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedPage>?): Boolean =
            size > PAGE_CACHE_SIZE
    }
    private val detailCache = object : LinkedHashMap<String, ManhuasheMangaPage>(DETAIL_CACHE_SIZE, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ManhuasheMangaPage>?): Boolean =
            size > DETAIL_CACHE_SIZE
    }
    private val detailMutex = Mutex()

    @Volatile
    private var tagsCache: List<SourceTag>? = null

    override suspend fun popular(limit: Int, offset: Int): ComicListPage = guardedSource {
        val safeOffset = offset.coerceAtLeast(0)
        val (items, hasMore) = collect(safeOffset, limit, CATEGORY_PAGE_SIZE) { page ->
            categoryPath(page, tagId = null)
        }
        ComicListPage(
            items = items,
            hasMore = hasMore,
            total = null,
            nextOffset = safeOffset + items.size,
        )
    }

    override suspend fun latest(limit: Int, offset: Int): ComicListPage = guardedSource {
        val all = fetchParsed("/custom/new") { html, base -> parseCards(html, base) }
        val slice = Paging.slice(all, offset, limit)
        ComicListPage(slice.items, slice.hasMore, slice.total, slice.nextOffset)
    }

    override suspend fun search(
        filters: SearchFilters,
        limit: Int,
        offset: Int,
    ): ComicListPage = guardedSource {
        val query = filters.query.trim()
        val tagId = filters.tagIds.sorted().firstOrNull()
        val safeOffset = offset.coerceAtLeast(0)
        when {
            query.isNotEmpty() -> {
                val (items, hasMore) = collect(safeOffset, limit, SEARCH_PAGE_SIZE) { page ->
                    searchPath(query, page)
                }
                ComicListPage(
                    items = items,
                    hasMore = hasMore,
                    total = null,
                    nextOffset = safeOffset + items.size,
                )
            }

            tagId != null -> {
                if (!TAG_ID.matches(tagId)) throw SourceException.Parse()
                val (items, hasMore) = collect(safeOffset, limit, CATEGORY_PAGE_SIZE) { page ->
                    categoryPath(page, tagId = tagId)
                }
                ComicListPage(
                    items = items,
                    hasMore = hasMore,
                    total = null,
                    nextOffset = safeOffset + items.size,
                )
            }

            else -> {
                val (items, hasMore) = collect(safeOffset, limit, CATEGORY_PAGE_SIZE) { page ->
                    categoryPath(page, tagId = null)
                }
                ComicListPage(
                    items = items,
                    hasMore = hasMore,
                    total = null,
                    nextOffset = safeOffset + items.size,
                )
            }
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
        if (!CHAPTER_ID.matches(chapterId)) throw SourceException.NotFound()
        fetchParsed("/chapter_$chapterId.html") { html, base ->
            val pages = parser.parsePages(html, base)
            when {
                pages.isNotEmpty() -> pages
                "comic-content" !in html && "comic-image" !in html -> throw SourceException.Parse()
                else -> throw SourceException.NotFound()
            }
        }
    }

    override suspend fun tags(): List<SourceTag> = guardedSource {
        val snapshot = synchronized(cacheLock) {
            tagsCache to cacheEpoch.get()
        }
        snapshot.first?.let { return@guardedSource it }
        val epoch = snapshot.second
        val tagsPath = categoryPath(page = 1, tagId = null)
        val tags = fetchParsed(tagsPath, cacheKey = "tags:$tagsPath") { html, _ ->
            val parsed = parser.parseTags(html)
            if (parsed.isEmpty() && "category/tags/" !in html) throw SourceException.Parse()
            parsed
        }
        synchronized(cacheLock) {
            if (cacheEpoch.get() == epoch) tagsCache = tags
        }
        tags
    }

    override fun clearTransientCache() {
        synchronized(cacheLock) {
            cacheEpoch.incrementAndGet()
            pageCache.clear()
            detailCache.clear()
            tagsCache = null
        }
    }

    override fun resetNetworkState(): Boolean {
        endpoints.reset()
        clearTransientCache()
        return true
    }

    override fun diagnosticEndpoints(): List<SourceEndpointProbe> {
        val candidates = endpoints.candidates()
        val probes = mutableListOf<SourceEndpointProbe>()
        candidates.forEachIndexed { index, base ->
            val primary = index == 0
            val idSuffix = if (primary) "" else "-${index + 1}"
            val nameSuffix = if (primary) "" else "（备用 $index）"
            val pageHeaders = mapOf(
                "Referer" to "$base/",
                "Accept-Language" to PREVIEW_ACCEPT_LANGUAGE,
            )
            probes += SourceEndpointProbe(
                id = "manhuashe-category-api$idSuffix",
                name = "分类列表 API$nameSuffix",
                url = "$base/category/",
                kind = SourceEndpointKind.API,
                headers = pageHeaders,
            )
            probes += SourceEndpointProbe(
                id = "manhuashe-new-api$idSuffix",
                name = "新作 API$nameSuffix",
                url = "$base/custom/new",
                kind = SourceEndpointKind.API,
                headers = pageHeaders,
            )
            probes += SourceEndpointProbe(
                id = "manhuashe-website$idSuffix",
                name = "网站首页$nameSuffix",
                url = "$base/",
                kind = SourceEndpointKind.API,
                headers = pageHeaders,
            )
        }
        val imageReferer = "${endpoints.preferred() ?: candidates.first()}/"
        probes += SourceEndpointProbe(
            id = "manhuashe-cdn-comic",
            name = "图片 CDN · comic.5um.net",
            url = "https://comic.5um.net/",
            kind = SourceEndpointKind.IMAGE,
            headers = mapOf("Referer" to imageReferer),
            note = "图片 CDN",
        )
        probes += SourceEndpointProbe(
            id = "manhuashe-cdn-manhua",
            name = "图片 CDN · manhua.5um.net",
            url = "https://manhua.5um.net/",
            kind = SourceEndpointKind.IMAGE,
            headers = mapOf("Referer" to imageReferer),
            note = "图片 CDN",
        )
        return probes
    }

    private suspend fun detailPage(mangaId: String): ManhuasheMangaPage {
        requireNumericId(mangaId)
        synchronized(cacheLock) { detailCache[mangaId] }?.let { return it }
        return detailMutex.withLock {
            val snapshot = synchronized(cacheLock) {
                detailCache[mangaId] to cacheEpoch.get()
            }
            snapshot.first?.let { return@withLock it }
            val epoch = snapshot.second
            val parsed = fetchParsed("/comic_$mangaId.html") { html, base ->
                val page = parser.parseMangaPage(html, mangaId, base)
                if (page.manga.title == "未命名作品" && page.chapters.isEmpty()) {
                    throw SourceException.Parse()
                }
                page
            }
            synchronized(cacheLock) {
                if (cacheEpoch.get() == epoch) detailCache[mangaId] = parsed
            }
            parsed
        }
    }

    private suspend fun collect(
        offset: Int,
        limit: Int,
        pageSize: Int,
        buildPath: (Int) -> String,
    ): Pair<List<Comic>, Boolean> {
        val safeOffset = offset.coerceAtLeast(0)
        val safeLimit = limit.coerceAtLeast(1)
        var page = safeOffset / pageSize + 1
        var skip = safeOffset % pageSize
        val items = mutableListOf<Comic>()
        var lastPageFull = false
        var pagesFetched = 0
        while (items.size < safeLimit && pagesFetched < MAX_COLLECT_PAGES) {
            val cards = fetchParsed(buildPath(page)) { html, base -> parseCards(html, base) }
            pagesFetched++
            if (cards.isEmpty()) break
            lastPageFull = cards.size >= pageSize
            items += cards.drop(skip).take(safeLimit - items.size)
            skip = 0
            page++
            if (!lastPageFull) break
        }
        return items.toList() to (items.size >= safeLimit && lastPageFull)
    }

    private suspend fun <T> fetchParsed(
        path: String,
        cacheKey: String = path,
        parse: (html: String, baseUrl: String) -> T,
    ): T {
        val snapshot = synchronized(cacheLock) {
            pageCache[cacheKey] to cacheEpoch.get()
        }
        snapshot.first?.let { cached ->
            return parse(cached.html, cached.baseUrl)
        }
        val epoch = snapshot.second
        val fetched = endpoints.execute { base ->
            val html = fetchText(base + path, base)
            val value = parse(html, base)
            FetchedPage(base, html, value)
        }
        synchronized(cacheLock) {
            if (cacheEpoch.get() == epoch) {
                pageCache[cacheKey] = CachedPage(fetched.baseUrl, fetched.html)
            }
        }
        return fetched.value
    }

    private fun parseCards(html: String, baseUrl: String): List<Comic> {
        val cards = parser.parseCards(html, baseUrl)
        if (cards.isEmpty() && "comic-list" !in html && "comic-item" !in html) {
            throw SourceException.Parse()
        }
        return cards
    }

    private fun categoryPath(page: Int, tagId: String?): String {
        val base = if (tagId == null) {
            "/category/"
        } else {
            "/category/tags/$tagId/"
        }
        return if (page <= 1) base else "${base.trimEnd('/')}/page/$page"
    }

    private fun searchPath(query: String, page: Int): String {
        val encodedQuery = encodeQueryComponent(query)
        val base = "/search/$encodedQuery"
        return if (page <= 1) base else "$base/page/$page"
    }

    private suspend fun fetchText(url: String, baseUrl: String): String {
        rateLimiter.acquire()
        val request = Request.Builder()
            .url(url)
            .header("Referer", "$baseUrl/")
            .baimiaoLanguage()
            .build()
        return client.awaitSourceText(request)
    }

    private data class CachedPage(val baseUrl: String, val html: String)

    private data class FetchedPage<T>(val baseUrl: String, val html: String, val value: T)

    companion object {
        const val SOURCE_ID = "manhuashe"
        const val DEFAULT_BASE_URL = "https://www.311s.com"
        val DEFAULT_BASE_URLS: List<String> = listOf(
            DEFAULT_BASE_URL,
            "https://311s.com",
        )
        private const val CATEGORY_PAGE_SIZE = 34
        private const val SEARCH_PAGE_SIZE = 30
        private const val PAGE_CACHE_SIZE = 6
        private const val DETAIL_CACHE_SIZE = 4
        private const val MAX_COLLECT_PAGES = 50
        private const val POOL_ATTEMPT_TIMEOUT_MS = 8_000L
        private const val POOL_TOTAL_TIMEOUT_MS = 20_000L
        private val CHAPTER_ID = Regex("""^\d+_\d+$""")
        private val TAG_ID = Regex("""^\d+$""")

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
