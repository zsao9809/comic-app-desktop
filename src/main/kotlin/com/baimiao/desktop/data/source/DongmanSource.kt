package com.baimiao.desktop.data.source

import com.baimiao.desktop.core.model.Chapter
import com.baimiao.desktop.core.model.ChapterListPage
import com.baimiao.desktop.core.model.Comic
import com.baimiao.desktop.core.model.ComicListPage
import com.baimiao.desktop.core.model.ComicPage
import com.baimiao.desktop.core.model.ComicSource
import com.baimiao.desktop.core.model.ContentRating
import com.baimiao.desktop.core.model.MangaSort
import com.baimiao.desktop.core.model.Paging
import com.baimiao.desktop.core.model.PublicationStatus
import com.baimiao.desktop.core.model.SearchFilters
import com.baimiao.desktop.core.model.SourceCapabilities
import com.baimiao.desktop.core.model.SourceEndpointKind
import com.baimiao.desktop.core.model.SourceEndpointProbe
import com.baimiao.desktop.core.model.SourceException
import kotlinx.serialization.Serializable
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

@Serializable
data class DongmanGenreDto(val gnName: String? = null, val gnTitle: String? = null)

@Serializable
data class DongmanTitleDto(
    val titleNo: Int = 0,
    val title: String = "",
    val writingAuthorName: String? = null,
    val pictureAuthorName: String? = null,
    val thumbnailMobile: String? = null,
    val synopsis: String? = null,
    val shortSynopsis: String? = null,
    val serviceStatus: String? = null,
    val totalServiceEpisodeCount: Int = 0,
    val lastEpisodeRegisterYmdt: Long? = null,
    val genreNew: DongmanGenreDto? = null,
)

@Serializable
data class DongmanSearchResponseDto(
    val total: Int = 0,
    val titleList: List<DongmanTitleDto> = emptyList(),
)

data class DongmanSearchPage(val total: Int, val items: List<Comic>)

/** HTML/JSON parsing rules ported from the Android app; fixtures live in DongmanParserTest. */
object DongmanParser {
    private const val SOURCE_ID = "dongman"
    private val GENRE_SPLIT = Regex("[\\s/、,，]+")
    // Real viewer HTML uses JS object literals (`url : "..."`), while older fixtures use JSON keys.
    private val VIEWER_URL = Regex("\"?url\"?\\s*:\\s*\"([^\"]+)\"")

    fun parseSearch(json: String): DongmanSearchPage {
        val response = decodeSourceJson<DongmanSearchResponseDto>(json)
        return DongmanSearchPage(
            total = response.total,
            items = response.titleList.mapNotNull(::toComicFromSearch),
        )
    }

    fun parseCards(html: String, baseUrl: String = "https://m.dongmanmanhua.cn"): List<Comic> {
        val document = Jsoup.parse(html, baseUrl)
        val seen = mutableSetOf<String>()
        val result = mutableListOf<Comic>()
        for (item in document.select("li[data-title-no]")) {
            val id = item.attr("data-title-no").trim()
            if (id.isEmpty() || !seen.add(id)) continue
            val title = (item.selectFirst(".subj .ellipsis") ?: item.selectFirst(".subj"))
                ?.text()?.trim().orEmpty()
            if (title.isEmpty()) continue
            val cover = item.selectFirst("img[src]")?.attr("src")?.let(::absoluteCover)
            val status = when {
                item.selectFirst(".ico_complete_cn") != null -> PublicationStatus.COMPLETED
                item.selectFirst(".ico_hiatus_cn") != null -> PublicationStatus.HIATUS
                else -> PublicationStatus.ONGOING
            }
            val tags = item.select(".genre").flatMap { genreTags(it.text()) }.distinct()
            result += Comic(
                sourceId = SOURCE_ID,
                id = id,
                title = title,
                coverUrl = cover,
                status = status,
                contentRating = ContentRating.SAFE,
                tags = tags,
                originalLanguage = "zh",
                availableLanguages = listOf("zh"),
            )
        }
        return result
    }

    fun parseMangaPage(html: String, mangaId: String, baseUrl: String = "https://m.dongmanmanhua.cn"): DongmanDetail {
        val document = Jsoup.parse(html, baseUrl)
        val title = document.selectFirst("h1.subj")?.text()?.trim()?.takeIf { it.isNotEmpty() }
            ?: metaContent(document, "og:title")?.substringBefore("_")?.trim()?.takeIf { it.isNotEmpty() }
            ?: "未命名作品"
        val cover = metaContent(document, "og:image")
            ?: document.selectFirst(".detail_info img[src]")?.attr("src")
        val author = metaContent(document, "com-dongman:webtoon:author")?.trim()?.takeIf { it.isNotEmpty() }
            ?: document.selectFirst(".author")?.text()?.substringBefore("作家信息")?.trim()?.takeIf { it.isNotEmpty() }
        val description = metaContent(document, "og:description")?.trim()?.takeIf { it.isNotEmpty() }
            ?: document.selectFirst(".summary")?.text()?.trim()?.takeIf { it.isNotEmpty() }
        val tags = document.select("h2.genre").flatMap { genreTags(it.text()) }.distinct()

        val chapters = mutableListOf<Chapter>()
        val seen = mutableSetOf<String>()
        for (anchor in document.select("a.workEpisodeListItem")) {
            val number = anchor.attr("data-episodeNo").trim()
            if (number.isEmpty()) continue
            val id = "$mangaId:$number"
            if (!seen.add(id)) continue
            val chapterTitle = anchor.selectFirst(".sub_title .ellipsis")?.text()?.trim()?.takeIf { it.isNotEmpty() }
                ?: anchor.selectFirst(".sub_title")?.text()?.trim()?.takeIf { it.isNotEmpty() }
                ?: "第 $number 话"
            chapters += Chapter(
                sourceId = SOURCE_ID,
                id = id,
                mangaId = mangaId,
                title = chapterTitle,
                number = number,
                language = "zh",
                pageCount = 0,
            )
        }
        val latestNumber = chapters.mapNotNull { it.number?.toIntOrNull() }.maxOrNull()
        val comic = Comic(
            sourceId = SOURCE_ID,
            id = mangaId,
            title = title,
            description = description,
            coverUrl = absoluteCover(cover),
            author = author,
            status = PublicationStatus.UNKNOWN,
            contentRating = ContentRating.SAFE,
            tags = tags,
            originalLanguage = "zh",
            availableLanguages = listOf("zh"),
            latestChapter = latestNumber?.let { "第 $it 话" },
        )
        return DongmanDetail(comic = comic, chapters = chapters)
    }

    fun parseViewerPages(html: String): List<ComicPage> {
        val marker = html.indexOf("imageList")
        if (marker < 0) return emptyList()
        val start = marker + "imageList".length
        val end = html.indexOf("];", start).let { if (it < 0) html.length else it }
        val segment = html.substring(start, end)
        return VIEWER_URL.findAll(segment)
            .map { it.groupValues[1].trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .mapIndexed { index, url -> ComicPage(index = index, imageUrl = url) }
            .toList()
    }

    fun absoluteCover(raw: String?): String? {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty()) return null
        return when {
            value.startsWith("//") -> "https:$value"
            value.startsWith("/") -> "https://cdn.dongmanmanhua.cn$value"
            value.startsWith("http://") -> "https://" + value.removePrefix("http://")
            else -> value
        }
    }

    private fun toComicFromSearch(dto: DongmanTitleDto): Comic? {
        if (dto.titleNo <= 0 || dto.title.isBlank()) return null
        val author = listOfNotNull(dto.writingAuthorName, dto.pictureAuthorName)
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() }
        val description = listOfNotNull(dto.synopsis, dto.shortSynopsis)
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() }
        val status = when (dto.serviceStatus?.trim()?.uppercase()) {
            "SERVICE" -> PublicationStatus.ONGOING
            "REST" -> PublicationStatus.HIATUS
            "COMPLETE", "COMPLETED" -> PublicationStatus.COMPLETED
            "CANCEL", "CANCELLED" -> PublicationStatus.CANCELLED
            else -> PublicationStatus.UNKNOWN
        }
        return Comic(
            sourceId = SOURCE_ID,
            id = dto.titleNo.toString(),
            title = dto.title.trim(),
            description = description,
            coverUrl = absoluteCover(dto.thumbnailMobile),
            author = author,
            status = status,
            contentRating = ContentRating.SAFE,
            tags = listOfNotNull(dto.genreNew?.gnName?.trim()?.takeIf { it.isNotEmpty() }),
            originalLanguage = "zh",
            availableLanguages = listOf("zh"),
            latestChapter = dto.totalServiceEpisodeCount.takeIf { it > 0 }?.let { "第 $it 话" },
            updatedAt = dto.lastEpisodeRegisterYmdt,
        )
    }

    private fun metaContent(document: Document, property: String): String? =
        document.selectFirst("meta[property=\"$property\"]")?.attr("content")?.trim()?.takeIf { it.isNotEmpty() }

    private fun genreTags(text: String): List<String> =
        text.split(GENRE_SPLIT).map { it.trim() }.filter { it.isNotEmpty() }
}

data class DongmanDetail(val comic: Comic, val chapters: List<Chapter>)

class DongmanSource(
    private val http: OkHttpClient = defaultSourceHttpClient(),
    baseUrl: String = DEFAULT_BASE_URL,
    private val clock: () -> Long = System::currentTimeMillis,
) : ComicSource {
    override val id: String = "dongman"
    override val name: String = "咚漫"
    override val description: String = "咚漫官方免费章节 · 简体中文条漫"
    override val websiteUrl: String = "https://www.dongmanmanhua.cn"
    override val capabilities: SourceCapabilities = SourceCapabilities(
        supportsLatest = true,
        supportsSort = false,
        supportedSorts = emptyList(),
        supportsStatusFilter = true,
        supportsStatusWithQuery = false,
        supportsTagFilter = false,
        supportsMultiTagFilter = false,
        supportsDataSaver = false,
        supportsAuthorSearch = true,
        supportsTagSearch = true,
        supportsDownload = true,
        defaultSort = MangaSort.POPULAR,
        searchHint = "搜索咚漫作品、作者",
        sourceNote = "只读取咚漫官网公开免费页面，不绕过登录、付费或地区限制。",
    )

    private val baseUrl = baseUrl.trimEnd('/')

    private data class Timed<T>(val value: T, val loadedAt: Long)

    private val cacheLock = Any()
    private var cacheEpoch = 0L
    private var rankingCache: Timed<List<Comic>>? = null
    private var latestCache: Timed<List<Comic>>? = null
    private val detailCache = object : LinkedHashMap<String, Timed<DongmanDetail>>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Timed<DongmanDetail>>?): Boolean =
            size > DETAIL_CACHE_SIZE
    }

    override suspend fun popular(limit: Int, offset: Int): ComicListPage = guardedSource {
        val slice = Paging.slice(loadRanking(), offset, limit)
        ComicListPage(slice.items, slice.hasMore, slice.total, slice.nextOffset)
    }

    override suspend fun latest(limit: Int, offset: Int): ComicListPage = guardedSource {
        val slice = Paging.slice(loadLatest(), offset, limit)
        ComicListPage(slice.items, slice.hasMore, slice.total, slice.nextOffset)
    }

    override suspend fun search(filters: SearchFilters, limit: Int, offset: Int): ComicListPage = guardedSource {
        val query = filters.query.trim()
        if (query.isEmpty()) {
            val all = loadRanking().filter { filters.statuses.isEmpty() || it.status in filters.statuses }
            val slice = Paging.slice(all, offset, limit)
            ComicListPage(slice.items, slice.hasMore, slice.total, slice.nextOffset)
        } else {
            val safeLimit = limit.coerceIn(1, MAX_SEARCH_LIMIT)
            val safeOffset = offset.coerceAtLeast(0)
            var start = safeOffset + 1
            val collected = mutableListOf<Comic>()
            var total = 0
            var previousStart = -1
            var guard = 0
            while (collected.size < safeLimit && guard++ < MAX_SEARCH_PAGES) {
                if (start == previousStart) break
                previousStart = start
                val page = fetchSearchPage(query, start)
                total = maxOf(total, page.total)
                if (page.items.isEmpty()) break
                collected += page.items
                start += page.items.size
                if (page.total > 0 && start > page.total) break
            }
            val items = collected.take(safeLimit)
            val nextOffset = safeOffset + items.size
            ComicListPage(
                items = items,
                hasMore = items.isNotEmpty() && nextOffset < total,
                total = total,
                nextOffset = nextOffset,
            )
        }
    }

    override suspend fun detail(mangaId: String): Comic = loadDetail(mangaId).comic

    override suspend fun chapters(mangaId: String, offset: Int, limit: Int): ChapterListPage {
        val detail = loadDetail(mangaId)
        val slice = Paging.slice(detail.chapters, offset, limit)
        return ChapterListPage(slice.items, slice.hasMore, slice.total, slice.nextOffset)
    }

    override suspend fun pages(chapterId: String, dataSaver: Boolean): List<ComicPage> {
        val separator = chapterId.indexOf(':')
        if (separator <= 0 || separator >= chapterId.length - 1) throw SourceException.NotFound()
        val titleNo = chapterId.substring(0, separator)
        val episodeNo = chapterId.substring(separator + 1)
        val url = "$baseUrl/viewer".toHttpUrlOrNull()
            ?.newBuilder()
            ?.addQueryParameter("titleNo", titleNo)
            ?.addQueryParameter("episodeNo", episodeNo)
            ?.build()
            ?: throw SourceException.Parse()
        val html = http.awaitSourceText(Request.Builder().url(url).baimiaoLanguage().build())
        val pages = DongmanParser.parseViewerPages(html)
        if (pages.isEmpty()) throw SourceException.NotFound()
        return pages
    }

    override fun clearTransientCache() {
        synchronized(cacheLock) {
            cacheEpoch += 1
            rankingCache = null
            latestCache = null
            detailCache.clear()
        }
    }

    override fun diagnosticEndpoints(): List<SourceEndpointProbe> = listOf(
        SourceEndpointProbe(
            id = "dongman-ranking",
            name = "榜单接口",
            url = "$baseUrl/ranking",
            kind = SourceEndpointKind.API,
            headers = mapOf("Accept-Language" to "zh-CN,zh;q=0.9"),
        ),
        SourceEndpointProbe(
            id = "dongman-daily",
            name = "日更接口",
            url = "$baseUrl/dailySchedule",
            kind = SourceEndpointKind.API,
            headers = mapOf("Accept-Language" to "zh-CN,zh;q=0.9"),
        ),
        SourceEndpointProbe(
            id = "dongman-web",
            name = "咚漫官网",
            url = "https://www.dongmanmanhua.cn/",
            kind = SourceEndpointKind.API,
        ),
        SourceEndpointProbe(
            id = "dongman-cdn",
            name = "图片 CDN",
            url = "https://cdn.dongmanmanhua.cn/",
            kind = SourceEndpointKind.IMAGE,
        ),
        SourceEndpointProbe(
            id = "dongman-sns-cdn",
            name = "封面 CDN",
            url = "https://cdn-sns.dongmanmanhua.cn/",
            kind = SourceEndpointKind.IMAGE,
        ),
    )

    private suspend fun loadRanking(): List<Comic> {
        val now = clock()
        synchronized(cacheLock) {
            rankingCache?.takeIf { now - it.loadedAt < CACHE_TTL_MS }?.let { return it.value }
        }
        val epoch = synchronized(cacheLock) { cacheEpoch }
        val html = http.awaitSourceText(Request.Builder().url("$baseUrl/ranking").baimiaoLanguage().build())
        val parsed = DongmanParser.parseCards(html, baseUrl)
        synchronized(cacheLock) {
            if (cacheEpoch == epoch) rankingCache = Timed(parsed, clock())
        }
        return parsed
    }

    private suspend fun loadLatest(): List<Comic> {
        val now = clock()
        synchronized(cacheLock) {
            latestCache?.takeIf { now - it.loadedAt < CACHE_TTL_MS }?.let { return it.value }
        }
        val epoch = synchronized(cacheLock) { cacheEpoch }
        val html = http.awaitSourceText(Request.Builder().url("$baseUrl/dailySchedule").baimiaoLanguage().build())
        val parsed = DongmanParser.parseCards(html, baseUrl)
        synchronized(cacheLock) {
            if (cacheEpoch == epoch) latestCache = Timed(parsed, clock())
        }
        return parsed
    }

    private suspend fun loadDetail(mangaId: String): DongmanDetail {
        val now = clock()
        synchronized(cacheLock) {
            detailCache[mangaId]?.takeIf { now - it.loadedAt < CACHE_TTL_MS }?.let { return it.value }
        }
        val epoch = synchronized(cacheLock) { cacheEpoch }
        val url = "$baseUrl/episodeList".toHttpUrlOrNull()
            ?.newBuilder()
            ?.addQueryParameter("titleNo", mangaId)
            ?.build()
            ?: throw SourceException.Parse()
        val html = http.awaitSourceText(Request.Builder().url(url).baimiaoLanguage().build())
        val parsed = DongmanParser.parseMangaPage(html, mangaId, baseUrl)
        synchronized(cacheLock) {
            if (cacheEpoch == epoch) detailCache[mangaId] = Timed(parsed, clock())
        }
        return parsed
    }

    private suspend fun fetchSearchPage(query: String, start: Int): DongmanSearchPage {
        val body = FormBody.Builder()
            .add("keyword", query)
            .add("searchType", "WEBTOON")
            .add("start", start.toString())
            .build()
        val request = Request.Builder()
            .url("$baseUrl/searchResult")
            .baimiaoLanguage()
            .post(body)
            .build()
        val text = http.awaitSourceText(request)
        return guardedSource { DongmanParser.parseSearch(text) }
    }

    companion object {
        const val DEFAULT_BASE_URL = "https://m.dongmanmanhua.cn"
        private const val CACHE_TTL_MS = 60_000L
        private const val DETAIL_CACHE_SIZE = 4
        private const val MAX_SEARCH_LIMIT = 100
        private const val MAX_SEARCH_PAGES = 50
    }
}
