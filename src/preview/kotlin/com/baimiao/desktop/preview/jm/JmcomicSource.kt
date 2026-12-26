package com.baimiao.desktop.preview.jm

import com.baimiao.desktop.core.model.ChapterListPage
import com.baimiao.desktop.core.model.Comic
import com.baimiao.desktop.core.model.ComicListPage
import com.baimiao.desktop.core.model.ComicPage
import com.baimiao.desktop.core.model.ComicSource
import com.baimiao.desktop.core.model.MangaSort
import com.baimiao.desktop.core.model.SearchFilters
import com.baimiao.desktop.core.model.SourceCapabilities
import com.baimiao.desktop.core.model.SourceEndpointKind
import com.baimiao.desktop.core.model.SourceEndpointProbe
import com.baimiao.desktop.core.model.SourceException
import com.baimiao.desktop.core.model.SourceTag
import com.baimiao.desktop.data.source.guardedSource
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject

/**
 * Preview-only JMComic source.
 *
 * It talks to the official app's mobile API (signed JSON + AES responses), supports browsing,
 * search and online reading, and deliberately has no download support: the app does not ship
 * offline content for this source.
 */
class JmcomicSource(
    val api: JmApi,
    val domains: JmDomainManager,
) : ComicSource {

    override val id: String = JmConstants.SOURCE_ID
    override val name: String = "JMComic"
    override val description: String = "仅预览构建 · 非官方 · 成人内容 · 仅个人调试"
    override val websiteUrl: String = JmConstants.WEBSITE_URL
    override val isAdultContent: Boolean = true
    override val supportsNetworkReset: Boolean = true
    override val networkResetLabel: String = "图床"

    override val capabilities: SourceCapabilities = SourceCapabilities(
        supportsLatest = true,
        supportsSort = true,
        supportedSorts = listOf(MangaSort.POPULAR, MangaSort.LATEST),
        supportsStatusFilter = false,
        supportsStatusWithQuery = true,
        supportsTagFilter = true,
        supportsTagWithQuery = false,
        supportsMultiTagFilter = false,
        supportsDataSaver = false,
        supportsAuthorSearch = false,
        supportsTagSearch = true,
        supportsDownload = false,
        defaultSort = MangaSort.POPULAR,
        searchHint = "搜索 JMComic 作品、作者或粘贴链接（仅预览 · 成人内容）",
        sourceNote = "仅预览构建 · 非官方接口 · 成人内容 · 仅个人调试；不提供离线下载与状态筛选。",
    )

    override fun resetNetworkState(): Boolean {
        domains.resetImageHealth()
        return true
    }

    private val listCache = object : LinkedHashMap<String, ListPage>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ListPage>?): Boolean =
            size > 8
    }

    private val albumCache = object : LinkedHashMap<String, JsonObject>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, JsonObject>?): Boolean =
            size > 8
    }

    private val albumMutex = Mutex()
    private val cacheLock = Any()
    private val cacheEpoch = AtomicLong(0L)

    override fun clearTransientCache() {
        synchronized(cacheLock) {
            cacheEpoch.incrementAndGet()
            listCache.clear()
            albumCache.clear()
        }
    }

    override fun diagnosticEndpoints(): List<SourceEndpointProbe> {
        val apiEndpoints = domains.apiCandidates().mapIndexed { index, host ->
            val (token, tokenParam) = JmCrypto.token(System.currentTimeMillis() / 1_000L)
            SourceEndpointProbe(
                id = "jm-api-${endpointSlug(host)}",
                name = if (index == 0) "核心 API · $host" else "备用 API · $host",
                url = "https://$host/setting",
                kind = if (index == 0) SourceEndpointKind.API else SourceEndpointKind.BACKUP,
                headers = mapOf(
                    "user-agent" to JmConstants.USER_AGENT,
                    "token" to token,
                    "tokenparam" to tokenParam,
                    "accept" to "*/*",
                ),
            )
        }
        val domainEndpoints = JmConstants.DOMAIN_SERVER_URLS.mapIndexed { index, url ->
            SourceEndpointProbe(
                id = "jm-domain-server-${index + 1}",
                name = "域名分发服务器 ${index + 1}",
                url = url,
                kind = SourceEndpointKind.DOMAIN,
                headers = mapOf("user-agent" to JmConstants.USER_AGENT),
                note = "官方域名分发列表",
            )
        }
        val imageHeaders = mapOf(
            "user-agent" to JmConstants.USER_AGENT,
            "x-requested-with" to JmConstants.X_REQUESTED_WITH,
            "referer" to JmConstants.DEFAULT_REFERER,
            "accept" to "image/*,*/*;q=0.8",
        )
        val imageEndpoints = domains.imageCandidates().map { host ->
            SourceEndpointProbe(
                id = "jm-image-${endpointSlug(host)}",
                name = "图片 CDN · $host",
                url = "https://$host/",
                kind = SourceEndpointKind.IMAGE,
                headers = imageHeaders,
            )
        }
        return apiEndpoints + domainEndpoints + imageEndpoints
    }

    private fun endpointSlug(host: String): String =
        host.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')

    override suspend fun popular(limit: Int, offset: Int): ComicListPage = guardedSource {
        categoryPage(category = "0", order = JmConstants.ORDER_MONTH, limit = limit, offset = offset)
    }

    override suspend fun latest(limit: Int, offset: Int): ComicListPage = guardedSource {
        categoryPage(category = "0", order = JmConstants.ORDER_LATEST, limit = limit, offset = offset)
    }

    override suspend fun search(
        filters: SearchFilters,
        limit: Int,
        offset: Int,
    ): ComicListPage = guardedSource {
        val order = orderFor(filters.sort)
        val category = filters.tagIds.firstOrNull()
        val query = filters.query.trim()
        when {
            category != null -> categoryPage(category, order, limit, offset)
            query.isNotEmpty() -> searchPage(query, order, limit, offset)
            else -> latest(limit, offset)
        }
    }

    override suspend fun detail(mangaId: String): Comic = guardedSource {
        val detail = album(mangaId) ?: throw SourceException.NotFound()
        val albumId = detail.jmText("id") ?: mangaId
        val seriesId = detail.jmText("series_id")
        if (!seriesId.isNullOrBlank() && seriesId != "0" && seriesId != albumId) {
            // The requested id is a chapter id; the mobile API points at the parent album.
            val redirected = album(seriesId) ?: throw SourceException.NotFound()
            JmMapper.mangaFromAlbum(redirected)
        } else {
            JmMapper.mangaFromAlbum(detail)
        }
    }

    override suspend fun chapters(
        mangaId: String,
        offset: Int,
        limit: Int,
    ): ChapterListPage = guardedSource {
        val detail = album(mangaId) ?: throw SourceException.NotFound()
        val albumId = detail.jmText("id") ?: mangaId
        val all = JmMapper.chaptersFromAlbum(detail, albumId)
        val safeOffset = offset.coerceAtLeast(0)
        val items = all.drop(safeOffset).take(limit.coerceAtLeast(1))
        ChapterListPage(
            items = items,
            hasMore = safeOffset + items.size < all.size,
            total = all.size,
        )
    }

    override suspend fun pages(chapterId: String, dataSaver: Boolean): List<ComicPage> = guardedSource {
        val (chapter, scrambleId) = coroutineScope {
            val chapterDeferred = async { api.chapter(chapterId) }
            val scrambleDeferred = async { api.scrambleId(chapterId) }
            chapterDeferred.await() to scrambleDeferred.await()
        }
        if (chapter == null) throw SourceException.NotFound()
        val effectiveScramble = scrambleId ?: JmConstants.SCRAMBLE_220980
        val pages = JmMapper.pagesFromChapter(
            chapter = chapter,
            chapterId = chapterId,
            scrambleId = effectiveScramble,
        )
        if (pages.isEmpty()) throw SourceException.NotFound()
        pages
    }

    override suspend fun tags(): List<SourceTag> = JmConstants.CATEGORIES.drop(1).map { (categoryId, title) ->
        SourceTag(id = categoryId, name = title, group = "题材")
    }

    private suspend fun categoryPage(
        category: String,
        order: String,
        limit: Int,
        offset: Int,
    ): ComicListPage = paged("category:$category:$order", limit, offset) { page ->
        api.categories(category = category, page = page, order = order)?.toListPage()
    }

    private suspend fun searchPage(
        query: String,
        order: String,
        limit: Int,
        offset: Int,
    ): ComicListPage {
        val linkedId = JmQuery.parseLinkedAlbumId(query)
        if (linkedId != null) {
            val linked = comicOrNull(linkedId)
            if (linked != null) {
                return if (offset > 0) {
                    ComicListPage(items = emptyList(), hasMore = false, total = 1)
                } else {
                    ComicListPage(items = listOf(linked), hasMore = false, total = 1)
                }
            }
        }
        return paged("search:$query:$order", limit, offset) { page ->
            val data = api.search(query = query, page = page, order = order) ?: return@paged null
            val redirectId = JmQuery.redirectAlbumId(data)
            if (redirectId != null) {
                // Searching by album/chapter id makes the API answer with a redirect instead of
                // a result list; resolve it to a single-item page.
                val redirected = comicOrNull(redirectId)
                if (redirected != null) listOf(redirected) to 1 else emptyList<Comic>() to 0
            } else {
                data.toListPage()
            }
        }
    }

    private suspend fun comicOrNull(mangaId: String): Comic? = try {
        detail(mangaId)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: SourceException) {
        null
    }

    private suspend fun paged(
        key: String,
        limit: Int,
        offset: Int,
        load: suspend (Int) -> Pair<List<Comic>, Int?>?,
    ): ComicListPage {
        val pageSize = JmConstants.API_PAGE_SIZE
        val safeOffset = offset.coerceAtLeast(0)
        val page = safeOffset / pageSize + 1
        val innerOffset = safeOffset % pageSize
        val cacheKey = "$key:$page"

        val snapshot = synchronized(cacheLock) {
            listCache[cacheKey] to cacheEpoch.get()
        }
        val loaded = snapshot.first ?: run {
            val epoch = snapshot.second
            val fresh = load(page) ?: throw SourceException.NotFound()
            val value = ListPage(fresh.first, fresh.second)
            synchronized(cacheLock) {
                if (cacheEpoch.get() == epoch) listCache[cacheKey] = value
            }
            value
        }

        val slice = loaded.items.drop(innerOffset).take(limit.coerceAtLeast(1))
        val consumed = (page - 1) * pageSize + innerOffset + slice.size
        val hasMore = when {
            loaded.total != null -> consumed < loaded.total
            loaded.items.size < pageSize -> false
            else -> true
        }
        return ComicListPage(items = slice, hasMore = hasMore, total = loaded.total)
    }

    private suspend fun album(albumId: String): JsonObject? {
        synchronized(cacheLock) { albumCache[albumId] }?.let { return it }
        return albumMutex.withLock {
            val snapshot = synchronized(cacheLock) {
                albumCache[albumId] to cacheEpoch.get()
            }
            snapshot.first?.let { return@withLock it }
            val epoch = snapshot.second
            api.album(albumId)?.also { loaded ->
                synchronized(cacheLock) {
                    if (cacheEpoch.get() == epoch) albumCache[albumId] = loaded
                }
            }
        }
    }

    private fun JsonObject.toListPage(): Pair<List<Comic>, Int?> {
        val items = jmObjects("content").map { JmMapper.mangaFromListItem(it) }
        return items to jmInt("total")
    }

    private fun orderFor(sort: MangaSort): String = when (sort) {
        MangaSort.POPULAR -> JmConstants.ORDER_POPULAR
        MangaSort.LATEST, MangaSort.RELEVANCE, MangaSort.TITLE, MangaSort.YEAR -> JmConstants.ORDER_LATEST
    }

    private data class ListPage(val items: List<Comic>, val total: Int?)
}
