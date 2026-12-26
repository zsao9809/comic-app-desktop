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
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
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
        if (mangaId.isBlank()) throw SourceException.NotFound()
        val url = "$baseUrl/manga/".toHttpUrlOrNull()
            ?.newBuilder()
            ?.addPathSegment(mangaId)
            ?.build()
            ?.toString()
            ?: throw SourceException.Parse()
        val text = fetchText(url, listOf("includes[]" to "cover_art", "includes[]" to "author", "includes[]" to "artist"))
        validateMangaDexEnvelope(text)
        val response = decodeSourceJson<MdMangaResponse>(text)
        if (response.data.id.isBlank()) throw SourceException.Parse()
        mapper.toManga(response.data)
    }

    override suspend fun chapters(mangaId: String, offset: Int, limit: Int): ChapterListPage = guardedSource {
        if (mangaId.isBlank()) throw SourceException.NotFound()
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
        val text = fetchText(url, params)
        validateMangaDexEnvelope(text, expectData = true, dataMustBeArray = true)
        val response = decodeSourceJson<MdChapterFeedResponse>(text)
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
        if (chapterId.isBlank()) throw SourceException.NotFound()
        val url = "$baseUrl/at-home/server/".toHttpUrlOrNull()
            ?.newBuilder()
            ?.addPathSegment(chapterId)
            ?.build()
            ?.toString()
            ?: throw SourceException.Parse()
        val text = fetchText(url)
        validateMangaDexEnvelope(text, expectData = false)
        val response = decodeSourceJson<MdAtHomeResponse>(text)

        val hash = response.chapter.hash.trim()
        val primary = response.chapter.data.map { it.trim() }.filter { it.isNotEmpty() }
        val saver = response.chapter.dataSaver.map { it.trim() }.filter { it.isNotEmpty() }
        if (hash.isEmpty() || (primary.isEmpty() && saver.isEmpty())) {
            throw SourceException.NotFound()
        }

        val rawBase = response.baseUrl.trim().trimEnd('/')
        val base = rawBase.toHttpUrlOrNull()
        if (base == null || (base.scheme != "http" && base.scheme != "https")) {
            throw SourceException.Parse()
        }

        val useSaver = when {
            dataSaver && saver.isNotEmpty() -> true
            !dataSaver && primary.isEmpty() && saver.isNotEmpty() -> true
            else -> false
        }
        val filenames = if (useSaver) saver else primary
        if (filenames.isEmpty()) throw SourceException.NotFound()
        val mode = if (useSaver) "data-saver" else "data"
        filenames.mapIndexed { index, filename ->
            val imageUrl = base.newBuilder()
                .addPathSegment(mode)
                .addPathSegment(hash)
                .addPathSegment(filename)
                .build()
                .toString()
            ComicPage(index = index, imageUrl = imageUrl)
        }
    }

    override suspend fun tags(): List<SourceTag> {
        val snapshot = synchronized(tagsLock) { cachedTags to cacheEpoch }
        snapshot.first?.let { return it }
        val epoch = snapshot.second
        return guardedSource {
            val text = fetchText("$baseUrl/manga/tag")
            validateMangaDexEnvelope(
                text,
                expectData = true,
                dataMustBeArray = true,
                requireNonEmptyData = true,
            )
            val response = decodeSourceJson<MdTagListResponse>(text)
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
        val text = fetchText("$baseUrl/manga", params)
        validateMangaDexEnvelope(text, expectData = true, dataMustBeArray = true)
        return decodeSourceJson(text)
    }

    private suspend fun fetchText(url: String, params: List<Pair<String, String>> = emptyList()): String {
        val builder = url.toHttpUrlOrNull()?.newBuilder() ?: throw SourceException.Parse()
        params.forEach { (name, value) -> builder.addQueryParameter(name, value) }
        rateLimiter.acquire()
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

private fun validateMangaDexEnvelope(
    text: String,
    expectData: Boolean = true,
    dataMustBeArray: Boolean = false,
    requireNonEmptyData: Boolean = false,
): JsonObject {
    val element = try {
        sourceJson.parseToJsonElement(text)
    } catch (e: SerializationException) {
        throw SourceException.Parse(e)
    } catch (e: IllegalArgumentException) {
        throw SourceException.Parse(e)
    }
    val root = element as? JsonObject ?: throw SourceException.Parse()
    val result = (root["result"] as? JsonPrimitive)?.content?.trim()
    if (!result.equals("ok", ignoreCase = true)) {
        throw mangaDexEnvelopeError(root)
    }
    if (expectData) {
        val data = root["data"]
        if (data == null || data === JsonNull) throw SourceException.Parse()
        if (dataMustBeArray) {
            val array = data as? JsonArray ?: throw SourceException.Parse()
            if (requireNonEmptyData && array.isEmpty()) throw SourceException.Parse()
        }
    }
    return root
}

private fun mangaDexEnvelopeError(root: JsonObject): SourceException {
    val errors = root["errors"] as? JsonArray
    if (errors != null) {
        var fallbackMessage: String? = null
        for (element in errors) {
            val error = element as? JsonObject ?: continue
            val message = sequenceOf("detail", "title", "message", "id")
                .mapNotNull { key ->
                    (error[key] as? JsonPrimitive)
                        ?.takeIf { it.isString }
                        ?.content?.trim()
                        ?.takeIf { it.isNotEmpty() }
                }
                .firstOrNull()
                ?.take(512)
            if (fallbackMessage == null) fallbackMessage = message
            val status = (error["status"] as? JsonPrimitive)?.content?.trim()?.toIntOrNull()
            if (status != null && status in 400..599) {
                return when (status) {
                    404, 410 -> SourceException.NotFound()
                    429 -> SourceException.RateLimited()
                    else -> SourceException.Http(status, message)
                }
            }
        }
        if (fallbackMessage != null) return SourceException.Parse(IllegalStateException(fallbackMessage))
    }
    return SourceException.Parse()
}
