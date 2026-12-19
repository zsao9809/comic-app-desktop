package com.baimiao.desktop.data.source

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
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

class MangaDexSource(
    private val http: OkHttpClient = defaultSourceHttpClient(),
    baseUrl: String = DEFAULT_BASE_URL,
    private val rateLimiter: SourceRateLimiter = SourceRateLimiter(),
    private val clock: () -> Long = System::currentTimeMillis,
    private val mapper: MangaDexMapper = MangaDexMapper(),
) : ComicSource {
    override val id: String = "mangadex"
    override val name: String = "MangaDex"
    override val description: String = "MangaDex 公共 API · 仅中文与繁体中文章节 · 仅展示安全内容分级"
    override val websiteUrl: String = "https://mangadex.org"
    override val capabilities: SourceCapabilities = SourceCapabilities(
        supportsLatest = true,
        supportsSort = true,
        supportedSorts = listOf(
            MangaSort.RELEVANCE,
            MangaSort.POPULAR,
            MangaSort.LATEST,
            MangaSort.TITLE,
            MangaSort.YEAR,
        ),
        supportsStatusFilter = true,
        supportsStatusWithQuery = true,
        supportsTagFilter = true,
        supportsMultiTagFilter = true,
        supportsDataSaver = true,
        supportsAuthorSearch = false,
        supportsTagSearch = false,
        supportsDownload = true,
        defaultSort = MangaSort.POPULAR,
        searchHint = "搜索 MangaDex 作品（中文 / 繁中）",
        sourceNote = "MangaDex 公共 API，仅请求安全分级与中文 / 繁中章节。",
    )

    private val baseUrl = baseUrl.trimEnd('/')

    private val tagsLock = Any()
    private var cacheEpoch = 0L
    private var cachedTags: List<SourceTag>? = null

    override suspend fun popular(limit: Int, offset: Int): ComicListPage = guardedSource {
        val response = getMangaList(
            limit = limit.coerceIn(1, MAX_LIMIT),
            offset = offset.coerceAtLeast(0),
            order = MangaSort.POPULAR,
        )
        response.toDomainPage(offset.coerceAtLeast(0))
    }

    override suspend fun latest(limit: Int, offset: Int): ComicListPage = guardedSource {
        val response = getMangaList(
            limit = limit.coerceIn(1, MAX_LIMIT),
            offset = offset.coerceAtLeast(0),
            order = MangaSort.LATEST,
        )
        response.toDomainPage(offset.coerceAtLeast(0))
    }

    override suspend fun search(filters: SearchFilters, limit: Int, offset: Int): ComicListPage = guardedSource {
        val title = filters.query.trim().takeIf { it.isNotEmpty() }
        val order = effectiveSort(title, filters.sort)
        val response = getMangaList(
            limit = limit.coerceIn(1, MAX_LIMIT),
            offset = offset.coerceAtLeast(0),
            title = title,
            tags = filters.tagIds,
            statuses = filters.statuses,
            order = order,
        )
        response.toDomainPage(offset.coerceAtLeast(0))
    }

    override suspend fun detail(mangaId: String): Comic = guardedSource {
        val url = "$baseUrl/manga/".toHttpUrlOrNull()
            ?.newBuilder()
            ?.addPathSegment(mangaId)
            ?.build()
            ?.toString()
            ?: throw SourceException.Parse()
        val response = decodeSourceJson<MdMangaResponse>(
            fetchText(url, listOf("includes[]" to "cover_art", "includes[]" to "author", "includes[]" to "artist")),
        )
        if (response.data.id.isBlank()) throw SourceException.Parse()
        mapper.toManga(response.data)
    }

    override suspend fun chapters(mangaId: String, offset: Int, limit: Int): ChapterListPage = guardedSource {
        val safeOffset = offset.coerceAtLeast(0)
        val url = "$baseUrl/manga/".toHttpUrlOrNull()
            ?.newBuilder()
            ?.addPathSegment(mangaId)
            ?.addPathSegment("feed")
            ?.build()
            ?.toString()
            ?: throw SourceException.Parse()
        val params = buildList {
            add("limit" to limit.coerceIn(1, MAX_CHAPTER_LIMIT).toString())
            add("offset" to safeOffset.toString())
            add("translatedLanguage[]" to "zh")
            add("translatedLanguage[]" to "zh-hk")
            add("contentRating[]" to "safe")
            add("includes[]" to "scanlation_group")
            add("order[volume]" to "desc")
            add("order[chapter]" to "desc")
            add("includeExternalUrl" to "0")
            add("includeEmptyPages" to "0")
            add("includeFutureUpdates" to "0")
            add("includeUnavailable" to "0")
        }
        val response = decodeSourceJson<MdChapterFeedResponse>(fetchText(url, params))
        val items = response.data
            .map { mapper.toChapter(it, mangaId) }
            .filter { it.isReadable && it.pageCount > 0 }
        val resolvedOffset = if (response.offset > 0) response.offset else safeOffset
        val consumed = resolvedOffset + response.data.size
        ChapterListPage(
            items = items,
            hasMore = response.data.isNotEmpty() && consumed < response.total,
            total = response.total,
            nextOffset = consumed,
        )
    }

    override suspend fun pages(chapterId: String, dataSaver: Boolean): List<ComicPage> = guardedSource {
        val url = "$baseUrl/at-home/server/".toHttpUrlOrNull()
            ?.newBuilder()
            ?.addPathSegment(chapterId)
            ?.build()
            ?.toString()
            ?: throw SourceException.Parse()
        val response = decodeSourceJson<MdAtHomeResponse>(fetchText(url))
        val useSaver = dataSaver && response.chapter.dataSaver.isNotEmpty()
        val filenames = if (useSaver) response.chapter.dataSaver else response.chapter.data
        if (response.baseUrl.isBlank() || response.chapter.hash.isBlank() || filenames.isEmpty()) {
            throw SourceException.NotFound()
        }
        val mode = if (useSaver) "data-saver" else "data"
        val base = response.baseUrl.trimEnd('/')
        filenames.mapIndexed { index, filename ->
            ComicPage(index = index, imageUrl = "$base/$mode/${response.chapter.hash}/$filename")
        }
    }

    override suspend fun tags(): List<SourceTag> {
        val snapshot = synchronized(tagsLock) { cachedTags to cacheEpoch }
        snapshot.first?.let { return it }
        val epoch = snapshot.second
        return guardedSource {
            val response = decodeSourceJson<MdTagListResponse>(fetchText("$baseUrl/manga/tag"))
            val mapped = mapper.toTags(response.data)
            synchronized(tagsLock) {
                if (cacheEpoch == epoch) cachedTags = mapped
            }
            mapped
        }
    }

    override fun clearTransientCache() {
        synchronized(tagsLock) {
            cacheEpoch += 1
            cachedTags = null
        }
    }

    override fun diagnosticEndpoints(): List<SourceEndpointProbe> = listOf(
        SourceEndpointProbe(
            id = "mangadex-manga-list-api",
            name = "作品列表 API",
            url = "$baseUrl/manga?limit=1",
            kind = SourceEndpointKind.API,
            headers = mapOf("Accept" to "application/json"),
        ),
        SourceEndpointProbe(
            id = "mangadex-tags-api",
            name = "标签 API",
            url = "$baseUrl/manga/tag",
            kind = SourceEndpointKind.API,
            headers = mapOf("Accept" to "application/json"),
        ),
        SourceEndpointProbe(
            id = "mangadex-uploads",
            name = "封面 CDN",
            url = "https://uploads.mangadex.org/",
            kind = SourceEndpointKind.IMAGE,
            note = "章节图片由 @Home 接口返回的动态节点提供，需实际阅读时验证",
        ),
        SourceEndpointProbe(
            id = "mangadex-website",
            name = "MangaDex 网站",
            url = "https://mangadex.org/",
            kind = SourceEndpointKind.API,
        ),
    )

    override fun sortFor(query: String, sort: MangaSort): MangaSort =
        if (sort == MangaSort.RELEVANCE && query.isBlank()) MangaSort.POPULAR else sort

    private fun effectiveSort(query: String?, requested: MangaSort): MangaSort =
        if (requested == MangaSort.RELEVANCE && query.isNullOrBlank()) MangaSort.POPULAR else requested

    private suspend fun getMangaList(
        limit: Int,
        offset: Int,
        title: String? = null,
        tags: Set<String> = emptySet(),
        statuses: Set<com.baimiao.desktop.core.model.PublicationStatus> = emptySet(),
        order: MangaSort,
    ): MdMangaListResponse {
        val params = buildList {
            add("limit" to limit.toString())
            add("offset" to offset.toString())
            if (!title.isNullOrBlank()) add("title" to title.trim())
            tags.sorted().forEach { add("includedTags[]" to it) }
            add("includedTagsMode" to "AND")
            statuses.forEach { add("status[]" to it.wireValue) }
            add("availableTranslatedLanguage[]" to "zh")
            add("availableTranslatedLanguage[]" to "zh-hk")
            add("contentRating[]" to "safe")
            add("includes[]" to "cover_art")
            add("includes[]" to "author")
            add("includes[]" to "artist")
            when (order) {
                MangaSort.POPULAR -> add("order[followedCount]" to "desc")
                MangaSort.LATEST -> add("order[latestUploadedChapter]" to "desc")
                MangaSort.RELEVANCE -> if (!title.isNullOrBlank()) add("order[relevance]" to "desc")
                MangaSort.TITLE -> add("order[title]" to "asc")
                MangaSort.YEAR -> add("order[year]" to "desc")
            }
            add("hasAvailableChapters" to "true")
        }
        return decodeSourceJson(fetchText("$baseUrl/manga", params))
    }

    private suspend fun fetchText(url: String, params: List<Pair<String, String>> = emptyList()): String {
        rateLimiter.acquire()
        val builder = url.toHttpUrlOrNull()?.newBuilder() ?: throw SourceException.Parse()
        params.forEach { (name, value) -> builder.addQueryParameter(name, value) }
        val request = Request.Builder()
            .url(builder.build())
            .baimiaoLanguage()
            .header("Accept", "application/json")
            .get()
            .build()
        return http.awaitSourceText(request)
    }

    private fun MdMangaListResponse.toDomainPage(requestedOffset: Int): ComicListPage {
        val items = data.map(mapper::toManga)
        val resolvedOffset = if (offset > 0) offset else requestedOffset
        val consumed = resolvedOffset + data.size
        return ComicListPage(
            items = items,
            hasMore = items.isNotEmpty() && consumed < total,
            total = total,
            nextOffset = consumed,
        )
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://api.mangadex.org"
        private const val MAX_LIMIT = 100
        private const val MAX_CHAPTER_LIMIT = 100
    }
}
