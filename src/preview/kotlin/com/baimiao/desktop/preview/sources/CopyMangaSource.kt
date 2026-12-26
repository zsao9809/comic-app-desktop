package com.baimiao.desktop.preview.sources

import com.baimiao.desktop.core.model.Chapter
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.atomic.AtomicLong

/**
 * Preview-only CopyManga source, ported from the Android app (MIT) and adapted to the desktop
 * [ComicSource] contract. Never compiled or packaged into release builds.
 */
class CopyMangaSource internal constructor(
    private val client: OkHttpClient = defaultSourceHttpClient(),
    apiBaseUrl: String = DEFAULT_API_BASE_URL,
    webBaseUrl: String = DEFAULT_WEB_BASE_URL,
    private val parser: CopyMangaParser = CopyMangaParser(),
    private val rateLimiter: SourceRateLimiter = SourceRateLimiter(maxRequests = 2, windowMillis = 1_000L),
    private val endpointStore: EndpointPreferenceStore = NoOpEndpointPreferenceStore,
    apiBaseUrls: List<String>? = null,
    webBaseUrls: List<String>? = null,
) : ComicSource {
    private val candidateApiBaseUrls: List<String> =
        apiBaseUrls
            ?.map { it.trimEnd('/') }
            ?.filter { it.isNotBlank() }
            ?.distinct()
            ?.takeIf { it.isNotEmpty() }
            ?: if (apiBaseUrl.trimEnd('/') == DEFAULT_API_BASE_URL) {
                DEFAULT_API_BASE_URLS
            } else {
                listOf(apiBaseUrl.trimEnd('/'))
            }

    private val candidateWebBaseUrls: List<String> =
        webBaseUrls
            ?.map { it.trimEnd('/') }
            ?.filter { it.isNotBlank() }
            ?.distinct()
            ?.takeIf { it.isNotEmpty() }
            ?: if (webBaseUrl.trimEnd('/') == DEFAULT_WEB_BASE_URL) {
                DEFAULT_WEB_BASE_URLS
            } else {
                listOf(webBaseUrl.trimEnd('/'))
            }

    private val apiEndpoints = SourceEndpointPool(
        sourceId = "$SOURCE_ID-api",
        candidates = candidateApiBaseUrls,
        store = endpointStore,
    )

    private val webEndpoints = SourceEndpointPool(
        sourceId = "$SOURCE_ID-web",
        candidates = candidateWebBaseUrls,
        store = endpointStore,
        attemptTimeoutMs = WEB_ATTEMPT_TIMEOUT_MS,
        totalTimeoutMs = WEB_TOTAL_TIMEOUT_MS,
    )

    override val id: String = SOURCE_ID
    override val name: String = "拷贝漫画"
    override val description: String = "中文漫画聚合 · 非官方公开页面 · 仅个人使用"
    override val websiteUrl: String = candidateWebBaseUrls.first()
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

    private val detailCache = object : LinkedHashMap<String, CopyMangaDetailPage>(DETAIL_CACHE_SIZE, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CopyMangaDetailPage>?): Boolean =
            size > DETAIL_CACHE_SIZE
    }
    private val cacheEpoch = AtomicLong(0L)
    private val detailMutex = Mutex()

    override suspend fun popular(limit: Int, offset: Int): ComicListPage = guardedSource {
        listPage(limit, offset, ordering = "-popular")
    }

    override suspend fun latest(limit: Int, offset: Int): ComicListPage = guardedSource {
        listPage(limit, offset, ordering = "-datetime_updated")
    }

    override suspend fun search(
        filters: SearchFilters,
        limit: Int,
        offset: Int,
    ): ComicListPage = guardedSource {
        val query = filters.query.trim()
        if (query.isEmpty()) {
            listPage(limit, offset, ordering = "-datetime_updated")
        } else {
            val encoded = encodeQueryComponent(query)
            val safeOffset = offset.coerceAtLeast(0)
            val safeLimit = limit.coerceIn(1, MAX_LIMIT)
            val (items, total) = fetchApi(
                "/search/comic?platform=1&q=$encoded&q_type=&limit=$safeLimit&offset=$safeOffset",
            ) { parser.parseListItems(it) }
            listPageResult(items, total, safeOffset, safeLimit)
        }
    }

    override suspend fun detail(mangaId: String): Comic = guardedSource {
        detailPage(mangaId).manga
    }

    override suspend fun chapters(mangaId: String, offset: Int, limit: Int): ChapterListPage = guardedSource {
        val detail = detailPage(mangaId)
        val all = detail.groups.flatMap { group ->
            fetchChapters(mangaId, group).first
        }.distinctBy { it.id }
        val slice = Paging.slice(all, offset, limit)
        ChapterListPage(slice.items, slice.hasMore, slice.total, slice.nextOffset)
    }

    override suspend fun pages(chapterId: String, dataSaver: Boolean): List<ComicPage> = guardedSource {
        val separator = chapterId.indexOf('/')
        if (separator <= 0 || separator >= chapterId.lastIndex) throw SourceException.NotFound()
        val mangaId = chapterId.substring(0, separator)
        val uuid = chapterId.substring(separator + 1)
        val safeMangaId = encodePathSegment(mangaId) ?: throw SourceException.NotFound()
        val safeUuid = encodePathSegment(uuid) ?: throw SourceException.NotFound()

        var apiError: Exception? = null
        try {
            val apiPages = apiEndpoints.execute { base ->
                val body = fetchText(
                    "$base/comic/$safeMangaId/chapter2/$safeUuid?platform=1",
                    api = true,
                )
                val pages = parser.parsePages(body)
                if (pages.isEmpty()) throw SourceException.Parse()
                pages
            }
            return@guardedSource apiPages
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (cancelled: SourceException.Cancelled) {
            throw cancelled
        } catch (error: Exception) {
            apiError = error
        }

        try {
            return@guardedSource webEndpoints.execute { base ->
                val html = fetchText(
                    "$base/comic/$safeMangaId/chapter/$safeUuid",
                    api = false,
                )
                val key = CCT_REGEX.find(html)?.groupValues?.get(1)
                val contentKey = CONTENT_KEY_REGEX.find(html)?.groupValues?.get(1).orEmpty()
                if (key.isNullOrBlank() || contentKey.isEmpty()) throw SourceException.Parse()
                val pages = parser.parseWebPages(key, contentKey)
                if (pages.isEmpty()) throw SourceException.Parse()
                pages
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (cancelled: SourceException.Cancelled) {
            throw cancelled
        } catch (error: Exception) {
            if (apiError is SourceException.NotFound || error !is SourceException.NotFound) {
                throw error
            }
        }
        throw apiError ?: SourceException.NotFound()
    }

    override suspend fun tags(): List<SourceTag> = emptyList()

    override fun clearTransientCache() {
        synchronized(detailCache) {
            cacheEpoch.incrementAndGet()
            detailCache.clear()
        }
    }

    override fun resetNetworkState(): Boolean {
        apiEndpoints.reset()
        webEndpoints.reset()
        clearTransientCache()
        return true
    }

    override fun diagnosticEndpoints(): List<SourceEndpointProbe> {
        val apiProbes = apiEndpoints.candidates().mapIndexed { index, base ->
            SourceEndpointProbe(
                id = if (index == 0) "copymanga-comics-api" else "copymanga-comics-api-${index + 1}",
                name = if (index == 0) "作品列表 API" else "作品列表 API（备用 $index）",
                url = "$base/comics?ordering=-datetime_updated&limit=1&offset=0",
                kind = if (index == 0) SourceEndpointKind.API else SourceEndpointKind.BACKUP,
                headers = mapOf(
                    "Accept" to "application/json",
                    "Accept-Language" to PREVIEW_ACCEPT_LANGUAGE,
                    "User-Agent" to DESKTOP_CHROME_UA,
                    "platform" to "1",
                    "version" to WEB_VERSION,
                ),
            )
        }
        val webProbes = webEndpoints.candidates().mapIndexed { index, base ->
            SourceEndpointProbe(
                id = if (index == 0) "copymanga-website" else "copymanga-website-${index + 1}",
                name = if (index == 0) "网站首页" else "网站首页（备用 $index）",
                url = "$base/",
                kind = if (index == 0) SourceEndpointKind.API else SourceEndpointKind.BACKUP,
                headers = mapOf(
                    "Accept" to "text/html,application/xhtml+xml",
                    "Accept-Language" to PREVIEW_ACCEPT_LANGUAGE,
                    "User-Agent" to DESKTOP_CHROME_UA,
                ),
            )
        }
        return apiProbes + webProbes + SourceEndpointProbe(
            id = "copymanga-cover-cdn",
            name = "图片 CDN",
            url = "https://sh.mangafunb.fun/",
            kind = SourceEndpointKind.IMAGE,
            note = "封面域名可能动态调整，以接口返回为准",
        )
    }

    private suspend fun listPage(limit: Int, offset: Int, ordering: String): ComicListPage {
        val safeOffset = offset.coerceAtLeast(0)
        val safeLimit = limit.coerceIn(1, MAX_LIMIT)
        val (items, total) = fetchApi(
            "/comics?ordering=$ordering&limit=$safeLimit&offset=$safeOffset",
        ) { parser.parseListItems(it) }
        return listPageResult(items, total, safeOffset, safeLimit)
    }

    private fun listPageResult(
        items: List<Comic>,
        total: Int,
        safeOffset: Int,
        safeLimit: Int,
    ): ComicListPage {
        val pageItems = items.take(safeLimit)
        val nextOffset = safeOffset + pageItems.size
        return ComicListPage(
            items = pageItems,
            hasMore = pageItems.isNotEmpty() && nextOffset < total,
            total = total,
            nextOffset = nextOffset,
        )
    }

    private suspend fun <T> fetchApi(path: String, parse: (String) -> T): T =
        apiEndpoints.execute { base ->
            parse(fetchText("$base$path", api = true))
        }

    private suspend fun detailPage(mangaId: String): CopyMangaDetailPage {
        val safeMangaId = encodePathSegment(mangaId) ?: throw SourceException.NotFound()
        synchronized(detailCache) { detailCache[mangaId] }?.let { return it }
        return detailMutex.withLock {
            val snapshot = synchronized(detailCache) {
                detailCache[mangaId] to cacheEpoch.get()
            }
            snapshot.first?.let { return@withLock it }
            val epoch = snapshot.second
            val parsed = fetchApi("/comic2/$safeMangaId?platform=1") { parser.parseDetail(it) }
            synchronized(detailCache) {
                if (cacheEpoch.get() == epoch) detailCache[mangaId] = parsed
            }
            parsed
        }
    }

    private suspend fun fetchChapters(mangaId: String, group: CopyMangaGroup): Pair<List<Chapter>, Int> {
        val safeMangaId = encodePathSegment(mangaId) ?: throw SourceException.NotFound()
        val safeGroup = encodePathSegment(group.pathWord) ?: throw SourceException.Parse(
            IllegalStateException("Invalid CopyManga group path"),
        )
        val chapters = mutableListOf<Chapter>()
        val seenIds = HashSet<String>()
        var total = 0
        var pagesFetched = 0
        while (pagesFetched < MAX_CHAPTER_PAGES) {
            val (page, pageTotal) = fetchApi(
                "/comic/$safeMangaId/group/$safeGroup/chapters" +
                    "?limit=$CHAPTER_PAGE_SIZE&offset=${chapters.size}&platform=1",
            ) { parser.parseChapters(it, mangaId, group) }
            pagesFetched++
            if (pageTotal > 0) total = pageTotal
            val before = chapters.size
            for (chapter in page) {
                if (seenIds.add(chapter.id)) chapters += chapter
            }
            val progressed = chapters.size > before
            if (page.isEmpty() || !progressed) break
            if (total > 0 && chapters.size >= total) break
            if (total <= 0 && page.size < CHAPTER_PAGE_SIZE) break
        }
        return chapters to total
    }

    private suspend fun fetchText(url: String, api: Boolean): String {
        rateLimiter.acquire()
        val builder = Request.Builder()
            .url(url)
            .header("Accept", if (api) "application/json" else "text/html,application/xhtml+xml")
            .baimiaoLanguage()
            // The chapter2 API returns only the first 5 pages for mobile/Android UAs; a desktop UA
            // receives the full chapter (e.g. 29 vs 5 pages for the same chapter). Always override
            // caller/default client headers on every API and web request.
            .header("User-Agent", DESKTOP_CHROME_UA)
        if (api) {
            builder.header("platform", "1")
            builder.header("version", WEB_VERSION)
        }
        return client.awaitSourceText(builder.build())
    }

    companion object {
        const val SOURCE_ID = "copymanga"
        const val DEFAULT_API_BASE_URL = "https://api.copy4000.com/api/v3"
        const val DEFAULT_WEB_BASE_URL = "https://www.copy4000.com"
        val DEFAULT_API_BASE_URLS = listOf(
            "https://api.copy202601.com/api/v3",
            "https://api.copy202602.com/api/v3",
            "https://api.copy4000.com/api/v3",
            "https://api.manga2026.xyz/api/v3",
            "https://api.mangacopy.com/api/v3",
        )
        val DEFAULT_WEB_BASE_URLS = listOf(
            "https://www.copy4000.com",
            "https://www.mangacopy.com",
            "https://www.copy202601.com",
            "https://www.copy202602.com",
        )
        const val WEB_VERSION = "2026.10.16"
        const val DESKTOP_CHROME_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        private const val WEB_ATTEMPT_TIMEOUT_MS = 4_000L
        private const val WEB_TOTAL_TIMEOUT_MS = 8_000L
        private const val MAX_LIMIT = 100
        private const val CHAPTER_PAGE_SIZE = 500
        private const val DETAIL_CACHE_SIZE = 4
        private const val MAX_CHAPTER_PAGES = 50
        private val CCT_REGEX = Regex("""(?:var|let|const)\s+cct\s*=\s*['"]([^'"]*)['"]""")
        private val CONTENT_KEY_REGEX = Regex("""(?:var|let|const)\s+contentKey\s*=\s*['"]([^'"]*)['"]""")
    }
}
