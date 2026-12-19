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
    apiBaseUrl: String = "https://api.copy4000.com/api/v3",
    webBaseUrl: String = "https://www.copy4000.com",
    private val parser: CopyMangaParser = CopyMangaParser(),
    private val rateLimiter: SourceRateLimiter = SourceRateLimiter(maxRequests = 2, windowMillis = 1_000L),
) : ComicSource {
    private val apiBase: String = apiBaseUrl.trimEnd('/')
    private val webBase: String = webBaseUrl.trimEnd('/')

    override val id: String = SOURCE_ID
    override val name: String = "拷贝漫画"
    override val description: String = "中文漫画聚合 · 非官方公开页面 · 仅个人使用"
    override val websiteUrl: String = webBase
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
            val body = fetchText(
                "$apiBase/search/comic?platform=1&q=$encoded&q_type=&limit=$safeLimit&offset=$safeOffset",
                api = true,
            )
            val (items, total) = parser.parseListItems(body)
            val pageItems = items.take(safeLimit)
            ComicListPage(
                items = pageItems,
                hasMore = safeOffset + pageItems.size < total,
                total = total,
                nextOffset = safeOffset + pageItems.size,
            )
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

        val decryptedPages = try {
            webPages(safeMangaId, safeUuid)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (cancelled: SourceException.Cancelled) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
        if (!decryptedPages.isNullOrEmpty()) return@guardedSource decryptedPages

        val body = fetchText(
            "$apiBase/comic/$safeMangaId/chapter2/$safeUuid?platform=1",
            api = true,
        )
        val pages = parser.parsePages(body)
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
            id = "copymanga-comics-api",
            name = "作品列表 API",
            url = "$apiBase/comics?ordering=-datetime_updated&limit=1&offset=0",
            kind = SourceEndpointKind.API,
            headers = mapOf(
                "Accept" to "application/json",
                "Accept-Language" to PREVIEW_ACCEPT_LANGUAGE,
                "platform" to "1",
                "version" to WEB_VERSION,
            ),
        ),
        SourceEndpointProbe(
            id = "copymanga-website",
            name = "网站首页",
            url = "$webBase/",
            kind = SourceEndpointKind.API,
            headers = mapOf(
                "Accept" to "text/html,application/xhtml+xml",
                "Accept-Language" to PREVIEW_ACCEPT_LANGUAGE,
                "User-Agent" to DESKTOP_CHROME_UA,
            ),
        ),
        SourceEndpointProbe(
            id = "copymanga-cover-cdn",
            name = "图片 CDN",
            url = "https://sh.mangafunb.fun/",
            kind = SourceEndpointKind.IMAGE,
            note = "封面域名可能动态调整，以接口返回为准",
        ),
    )

    private suspend fun listPage(limit: Int, offset: Int, ordering: String): ComicListPage {
        val safeOffset = offset.coerceAtLeast(0)
        val safeLimit = limit.coerceIn(1, MAX_LIMIT)
        val body = fetchText(
            "$apiBase/comics?ordering=$ordering&limit=$safeLimit&offset=$safeOffset",
            api = true,
        )
        val (items, total) = parser.parseListItems(body)
        val pageItems = items.take(safeLimit)
        return ComicListPage(
            items = pageItems,
            hasMore = safeOffset + pageItems.size < total,
            total = total,
            nextOffset = safeOffset + pageItems.size,
        )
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
            val parsed = parser.parseDetail(
                fetchText("$apiBase/comic2/$safeMangaId?platform=1", api = true),
            )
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
        var total = 0
        var pagesFetched = 0
        while (pagesFetched < MAX_CHAPTER_PAGES) {
            val body = fetchText(
                "$apiBase/comic/$safeMangaId/group/$safeGroup/chapters" +
                    "?limit=$CHAPTER_PAGE_SIZE&offset=${chapters.size}&platform=1",
                api = true,
            )
            val (page, pageTotal) = parser.parseChapters(body, mangaId, group)
            pagesFetched++
            total = pageTotal
            chapters += page
            if (page.isEmpty() || chapters.size >= total) break
        }
        return chapters to total
    }

    private suspend fun webPages(encodedMangaId: String, encodedUuid: String): List<ComicPage> {
        val html = fetchText(
            "$webBase/comic/$encodedMangaId/chapter/$encodedUuid",
            api = false,
            desktop = true,
        )
        val key = CCT_REGEX.find(html)?.groupValues?.get(1) ?: return emptyList()
        val contentKey = CONTENT_KEY_REGEX.find(html)?.groupValues?.get(1).orEmpty()
        if (key.isBlank() || contentKey.isEmpty()) return emptyList()
        return parser.parseWebPages(key, contentKey)
    }

    private suspend fun fetchText(url: String, api: Boolean, desktop: Boolean = false): String {
        rateLimiter.acquire()
        val builder = Request.Builder()
            .url(url)
            .header("Accept", if (api) "application/json" else "text/html,application/xhtml+xml")
            .baimiaoLanguage()
        if (api) {
            builder.header("platform", "1")
            builder.header("version", WEB_VERSION)
        }
        if (desktop) {
            builder.header("User-Agent", DESKTOP_CHROME_UA)
        }
        return client.awaitSourceText(builder.build())
    }

    companion object {
        const val SOURCE_ID = "copymanga"
        const val DEFAULT_API_BASE_URL = "https://api.copy4000.com/api/v3"
        const val DEFAULT_WEB_BASE_URL = "https://www.copy4000.com"
        const val WEB_VERSION = "2026.10.16"
        const val DESKTOP_CHROME_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        private const val MAX_LIMIT = 100
        private const val CHAPTER_PAGE_SIZE = 500
        private const val DETAIL_CACHE_SIZE = 4
        private const val MAX_CHAPTER_PAGES = 50
        private val CCT_REGEX = Regex("""(?:var|let|const)\s+cct\s*=\s*['"]([^'"]*)['"]""")
        private val CONTENT_KEY_REGEX = Regex("""(?:var|let|const)\s+contentKey\s*=\s*['"]([^'"]*)['"]""")
    }
}
