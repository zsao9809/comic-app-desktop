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
    baseUrl: String = "https://www.311s.com",
    private val parser: ManhuasheParser = ManhuasheParser(),
    private val rateLimiter: SourceRateLimiter = SourceRateLimiter(maxRequests = 2, windowMillis = 1_000L),
) : ComicSource {
    private val siteBaseUrl: String = baseUrl.trimEnd('/')

    override val id: String = SOURCE_ID
    override val name: String = "漫画社"
    override val description: String = "中文全本漫画聚合 · 非官方公开页面 · 仅个人使用"
    override val websiteUrl: String = siteBaseUrl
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

    private val cacheLock = Any()
    private val cacheEpoch = AtomicLong(0L)
    private val pageCache = object : LinkedHashMap<String, String>(PAGE_CACHE_SIZE, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean =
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
            categoryUrl(page, tagId = null)
        }
        ComicListPage(
            items = items,
            hasMore = hasMore,
            total = null,
            nextOffset = safeOffset + items.size,
        )
    }

    override suspend fun latest(limit: Int, offset: Int): ComicListPage = guardedSource {
        val all = parser.parseCards(fetchText("$siteBaseUrl/custom/new"), siteBaseUrl)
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
                    searchUrl(query, page)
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
                    categoryUrl(page, tagId = tagId)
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
                    categoryUrl(page, tagId = null)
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
        val pages = parser.parsePages(fetchText("$siteBaseUrl/chapter_$chapterId.html"), siteBaseUrl)
        if (pages.isEmpty()) throw SourceException.NotFound()
        pages
    }

    override suspend fun tags(): List<SourceTag> = guardedSource {
        val snapshot = synchronized(cacheLock) {
            tagsCache to cacheEpoch.get()
        }
        snapshot.first?.let { return@guardedSource it }
        val epoch = snapshot.second
        val tags = parser.parseTags(fetchText(categoryUrl(page = 1, tagId = null)))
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

    override fun diagnosticEndpoints(): List<SourceEndpointProbe> {
        val pageHeaders = mapOf(
            "Referer" to "$siteBaseUrl/",
            "Accept-Language" to PREVIEW_ACCEPT_LANGUAGE,
        )
        return listOf(
            SourceEndpointProbe(
                id = "manhuashe-category-api",
                name = "分类列表 API",
                url = "$siteBaseUrl/category/",
                kind = SourceEndpointKind.API,
                headers = pageHeaders,
            ),
            SourceEndpointProbe(
                id = "manhuashe-new-api",
                name = "新作 API",
                url = "$siteBaseUrl/custom/new",
                kind = SourceEndpointKind.API,
                headers = pageHeaders,
            ),
            SourceEndpointProbe(
                id = "manhuashe-website",
                name = "网站首页",
                url = "$siteBaseUrl/",
                kind = SourceEndpointKind.API,
                headers = pageHeaders,
            ),
            SourceEndpointProbe(
                id = "manhuashe-cdn-comic",
                name = "图片 CDN · comic.5um.net",
                url = "https://comic.5um.net/",
                kind = SourceEndpointKind.IMAGE,
                headers = mapOf("Referer" to "$siteBaseUrl/"),
                note = "图片 CDN",
            ),
            SourceEndpointProbe(
                id = "manhuashe-cdn-manhua",
                name = "图片 CDN · manhua.5um.net",
                url = "https://manhua.5um.net/",
                kind = SourceEndpointKind.IMAGE,
                headers = mapOf("Referer" to "$siteBaseUrl/"),
                note = "图片 CDN",
            ),
        )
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
            val parsed = parser.parseMangaPage(
                fetchText("$siteBaseUrl/comic_$mangaId.html"),
                mangaId,
                siteBaseUrl,
            )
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
        buildUrl: (Int) -> String,
    ): Pair<List<Comic>, Boolean> {
        val safeOffset = offset.coerceAtLeast(0)
        val safeLimit = limit.coerceAtLeast(1)
        var page = safeOffset / pageSize + 1
        var skip = safeOffset % pageSize
        val items = mutableListOf<Comic>()
        var lastPageFull = false
        var pagesFetched = 0
        while (items.size < safeLimit && pagesFetched < MAX_COLLECT_PAGES) {
            val cards = parser.parseCards(fetchText(buildUrl(page)), siteBaseUrl)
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

    private fun categoryUrl(page: Int, tagId: String?): String {
        val base = if (tagId == null) {
            "$siteBaseUrl/category/"
        } else {
            "$siteBaseUrl/category/tags/$tagId/"
        }
        return if (page <= 1) base else "${base.trimEnd('/')}/page/$page"
    }

    private fun searchUrl(query: String, page: Int): String {
        val encodedQuery = encodeQueryComponent(query)
        val base = "$siteBaseUrl/search/$encodedQuery"
        return if (page <= 1) base else "$base/page/$page"
    }

    private suspend fun fetchText(url: String): String {
        val snapshot = synchronized(cacheLock) {
            pageCache[url] to cacheEpoch.get()
        }
        snapshot.first?.let { return it }
        val epoch = snapshot.second
        rateLimiter.acquire()
        val request = Request.Builder()
            .url(url)
            .header("Referer", "$siteBaseUrl/")
            .baimiaoLanguage()
            .build()
        val html = client.awaitSourceText(request)
        synchronized(cacheLock) {
            if (cacheEpoch.get() == epoch) pageCache[url] = html
        }
        return html
    }

    companion object {
        const val SOURCE_ID = "manhuashe"
        const val DEFAULT_BASE_URL = "https://www.311s.com"
        private const val CATEGORY_PAGE_SIZE = 34
        private const val SEARCH_PAGE_SIZE = 30
        private const val PAGE_CACHE_SIZE = 6
        private const val DETAIL_CACHE_SIZE = 4
        private const val MAX_COLLECT_PAGES = 50
        private val CHAPTER_ID = Regex("""^\d+_\d+$""")
        private val TAG_ID = Regex("""^\d+$""")
    }
}
