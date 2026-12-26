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

data class DongmanSearchPage(
    val total: Int,
    val items: List<Comic>,
    val rawCount: Int = items.size,
)

/** HTML/JSON parsing rules ported from the Android app; fixtures live in DongmanParserTest. */
object DongmanParser {
    private const val SOURCE_ID = "dongman"
    private const val COVER_CDN_BASE = "https://cdn.dongmanmanhua.cn/"
    private const val VIEWER_CDN_BASE = "https://cdn.dongmanmanhua.cn/"
    private const val MOBILE_BASE_URL = "https://m.dongmanmanhua.cn"
    private val GENRE_SPLIT = Regex("[\\s/、,，]+")
    private val VIEWER_URL = Regex(
        """(?i)(?<![A-Za-z0-9_$])["']?url["']?\s*:\s*(?:"((?:\\.|[^"\\])*)"|'((?:\\.|[^'\\])*)')""",
    )
    private val MISSING_PATTERN = Regex(
        """(?i)(?<!\d)404(?!\d)|not\s+found|page\s+not\s+found|does\s+not\s+exist|no\s+longer\s+(?:available|exists?)|已删除|已被删除|已下架|不存在|找不到|无法找到|已失效|作品已删除|作品不存在|内容不存在|deleted|removed""",
    )
    private val NON_CONTENT_TITLE_PATTERN = Regex(
        """(?i)just\s+a\s+moment|attention\s+required|checking\s+your\s+browser|access\s+denied|verify\s+you\s+are\s+human|登录|\blogin\b|\bsign\s*in\b|\berror\b|\bfailed\b|something\s+went\s+wrong|page\s+not\s+found|internal\s+server\s+error|service\s+unavailable""",
    )
    private val BLOCKED_PAGE_PATTERN = Regex(
        """(?i)just\s+a\s+moment|attention\s+required|checking\s+your\s+browser|verify\s+you\s+are\s+human|cf-chl|challenge-platform|access\s+denied|请登录|登录后|请先登录|\blogin\b|\bsign\s*in\b|captcha|验证码""",
    )
    private val GENERIC_TITLES = setOf(
        "未命名作品", "咚漫", "咚漫漫画", "咚漫漫画网", "dongman", "dongmanmanhua",
        "首页", "登录", "login", "sign in", "error", "错误", "404", "not found",
        "出错了", "出错", "页面出错", "系统错误", "系统繁忙", "加载失败", "访问失败",
        "服务异常", "维护中", "稍后再试",
    )
    private val CARD_CONTAINER_SELECTOR =
        "ul.card_list, .card_list, #card_list, ul.list, .daily_list, #dailyList, #cardList, " +
            ".ranking_list, .card_list_wrap, .list_wrap"

    fun parseSearch(json: String): DongmanSearchPage {
        val response = decodeSourceJson<DongmanSearchResponseDto>(json)
        return DongmanSearchPage(
            total = response.total,
            items = response.titleList.mapNotNull(::toComicFromSearch),
            rawCount = response.titleList.size,
        )
    }

    fun parseCards(html: String, baseUrl: String = MOBILE_BASE_URL): List<Comic> {
        if (html.isBlank()) throw SourceException.Parse()
        val document = Jsoup.parse(html, baseUrl)
        val seen = mutableSetOf<String>()
        val result = mutableListOf<Comic>()
        for (item in document.select("li[data-title-no]")) {
            val id = item.attr("data-title-no").trim()
            if (id.isEmpty() || !isPositiveNumericId(id) || !seen.add(id)) continue
            val title = (item.selectFirst(".subj .ellipsis") ?: item.selectFirst(".subj"))
                ?.text()?.trim().orEmpty()
            if (title.isEmpty()) continue
            val cover = extractCoverUrl(item)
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
        if (result.isNotEmpty()) return result
        if (document.select("li[data-title-no]").isNotEmpty()) return result
        if (pageSignalsMissing(document)) throw SourceException.NotFound()
        if (hasListStructure(document)) return emptyList()
        throw SourceException.Parse()
    }

    fun parseMangaPage(html: String, mangaId: String, baseUrl: String = MOBILE_BASE_URL): DongmanDetail {
        if (html.isBlank()) throw SourceException.Parse()
        val document = Jsoup.parse(html, baseUrl)
        val rawTitle = document.selectFirst("h1.subj")?.text()?.trim()?.takeIf { it.isNotEmpty() }
            ?: metaContent(document, "og:title")?.substringBefore("_")?.trim()?.takeIf { it.isNotEmpty() }
        val meaningfulTitle = isMeaningfulTitle(rawTitle)
        val ogCover = metaContent(document, "og:image")?.let(::absoluteCover)
        val detailCover = document.selectFirst(".detail_info")?.let(::extractCoverUrl)
        val cover = ogCover ?: detailCover
        val author = metaContent(document, "com-dongman:webtoon:author")?.trim()?.takeIf { it.isNotEmpty() }
            ?: document.selectFirst(".author")?.text()?.substringBefore("作家信息")?.trim()?.takeIf { it.isNotEmpty() }
        val description = metaContent(document, "og:description")?.trim()?.takeIf { it.isNotEmpty() }
            ?: document.selectFirst(".summary")?.text()?.trim()?.takeIf { it.isNotEmpty() }
        val tags = document.select("h2.genre").flatMap { genreTags(it.text()) }.distinct()

        val chapters = mutableListOf<Chapter>()
        val seen = mutableSetOf<String>()
        for (anchor in document.select("a.workEpisodeListItem")) {
            val number = anchor.attr("data-episodeNo").trim()
            if (!isPositiveNumericId(number)) continue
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

        val hasDetailMarkers = cover != null || author != null || description != null || tags.isNotEmpty() ||
            document.selectFirst(".detail_info, .summary, .author, h2.genre") != null
        if (chapters.isEmpty() && !meaningfulTitle) {
            throw if (pageSignalsMissing(document)) SourceException.NotFound() else SourceException.Parse()
        }
        if (chapters.isEmpty() && !hasDetailMarkers) {
            if (pageSignalsMissing(document)) throw SourceException.NotFound()
            if (pageSignalsBlocked(document)) throw SourceException.Parse()
        }

        val title = if (meaningfulTitle) rawTitle!! else "未命名作品"
        val latestNumber = chapters.mapNotNull { it.number?.toIntOrNull() }.maxOrNull()
        val comic = Comic(
            sourceId = SOURCE_ID,
            id = mangaId,
            title = title,
            description = description,
            coverUrl = cover,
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
        if (html.isBlank()) return emptyList()
        val document = Jsoup.parse(html)
        val urls = mutableListOf<String>()
        val scripts = document.select("script")
        for (script in scripts) {
            val block = findImageListBlock(script.data()) ?: continue
            urls += extractViewerUrls(block)
            if (urls.isNotEmpty()) break
        }
        if (urls.isEmpty()) {
            findImageListBlock(html)?.let { block -> urls += extractViewerUrls(block) }
        }
        return urls.distinct().mapIndexed { index, url -> ComicPage(index = index, imageUrl = url) }
    }

    fun absoluteCover(raw: String?): String? = SourceUrl.resolveImage(raw, COVER_CDN_BASE)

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

    private fun extractCoverUrl(element: Element): String? {
        for (img in element.select("img")) {
            val src = img.attr("src").trim()
            if (src.isNotEmpty()) absoluteCover(src)?.let { return it }
            for (attr in listOf("data-src", "data-original", "data-lazy-src")) {
                val value = img.attr(attr).trim()
                if (value.isNotEmpty()) absoluteCover(value)?.let { return it }
            }
            for (attr in listOf("srcset", "data-srcset")) {
                for (candidate in srcsetUrls(img.attr(attr))) {
                    absoluteCover(candidate)?.let { return it }
                }
            }
        }
        return null
    }

    private fun srcsetUrls(value: String): List<String> {
        val trimmed = value.trim()
        if (trimmed.isEmpty() || trimmed.startsWith("data:", ignoreCase = true)) return emptyList()
        return trimmed.split(',').mapNotNull { part ->
            part.trim().split(Regex("\\s+")).firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }
        }
    }

    private fun hasListStructure(document: Document): Boolean {
        if (document.selectFirst(CARD_CONTAINER_SELECTOR) != null) return true
        return document.select("ul, ol").any { element ->
            element.attr("data-list").isNotBlank() || element.classNames().any { name ->
                val lower = name.lowercase()
                lower.contains("card") || lower.contains("daily") || lower.contains("ranking")
            }
        }
    }

    private fun isMeaningfulTitle(raw: String?): Boolean {
        val title = raw?.trim().orEmpty()
        if (title.isEmpty() || title.length > 200) return false
        if (title.lowercase() in GENERIC_TITLES) return false
        if (MISSING_PATTERN.containsMatchIn(title)) return false
        if (NON_CONTENT_TITLE_PATTERN.containsMatchIn(title)) return false
        return true
    }

    private fun pageSignalsMissing(document: Document): Boolean {
        val title = document.title().orEmpty()
        val headings = document.select(
            "h1, h2, h3, .error, .error-page, .not_found, .not-found, .msg, .message, .info",
        ).map { it.text() }.joinToString(" ")
        val body = document.body()?.text()?.take(4000).orEmpty()
        return MISSING_PATTERN.containsMatchIn("$title $headings $body")
    }

    private fun pageSignalsBlocked(document: Document): Boolean {
        val title = document.title().orEmpty()
        val body = document.body()?.text()?.take(4000).orEmpty()
        return BLOCKED_PAGE_PATTERN.containsMatchIn("$title $body")
    }

    private fun extractViewerUrls(block: String): List<String> =
        VIEWER_URL.findAll(block).mapNotNull { match ->
            val raw = match.groups[1]?.value ?: match.groups[2]?.value ?: return@mapNotNull null
            val decoded = decodeJsString(raw).trim()
            if (decoded.isEmpty()) return@mapNotNull null
            SourceUrl.resolveImage(decoded, VIEWER_CDN_BASE)
        }.toList()

    private fun findImageListBlock(source: String): String? {
        var i = 0
        while (i < source.length) {
            val c = source[i]
            if (source.startsWith("<!--", i)) {
                val end = source.indexOf("-->", i + 4)
                if (end >= 0) {
                    i = end + 3
                    continue
                }
                i += 4
                while (i < source.length && source[i] != '\n' && source[i] != '\r') i++
                continue
            }
            if (c == '/' && i + 1 < source.length) {
                val next = source[i + 1]
                if (next == '/') {
                    i += 2
                    while (i < source.length && source[i] != '\n' && source[i] != '\r') i++
                    continue
                }
                if (next == '*') {
                    i += 2
                    while (i + 1 < source.length && !(source[i] == '*' && source[i + 1] == '/')) i++
                    if (i + 1 >= source.length) return null
                    i += 2
                    continue
                }
            }
            if (c == '"' || c == '\'' || c == '`') {
                val bracket = imageListBracketAfterQuotedKey(source, i, c)
                if (bracket >= 0) return extractBlock(source, bracket)
                i = skipStringLiteral(source, i, c)
                continue
            }
            if (source.startsWith("imageList", i) && (i == 0 || !isJsIdentifierChar(source[i - 1]))) {
                val bracket = imageListBracketAfterToken(source, i + "imageList".length)
                if (bracket >= 0) return extractBlock(source, bracket)
                i += "imageList".length
                continue
            }
            i++
        }
        return null
    }

    private fun imageListBracketAfterQuotedKey(source: String, start: Int, quote: Char): Int {
        val token = "imageList"
        if (!source.startsWith(token, start + 1)) return -1
        val afterToken = start + 1 + token.length
        if (afterToken >= source.length || source[afterToken] != quote) return -1
        return imageListBracketAfterToken(source, afterToken + 1)
    }

    private fun imageListBracketAfterToken(source: String, from: Int): Int {
        var j = from
        while (j < source.length && source[j].isWhitespace()) j++
        if (j >= source.length || (source[j] != ':' && source[j] != '=')) return -1
        j++
        while (j < source.length && source[j].isWhitespace()) j++
        return if (j < source.length && source[j] == '[') j else -1
    }

    private fun extractBlock(source: String, openIndex: Int): String? {
        var depth = 0
        var i = openIndex
        var inQuote: Char? = null
        var escape = false
        while (i < source.length) {
            val c = source[i]
            if (inQuote != null) {
                if (escape) escape = false
                else if (c == '\\') escape = true
                else if (c == inQuote) inQuote = null
                i++
                continue
            }
            if (source.startsWith("<!--", i)) {
                val end = source.indexOf("-->", i + 4)
                if (end >= 0) {
                    i = end + 3
                    continue
                }
                i += 4
                while (i < source.length && source[i] != '\n' && source[i] != '\r') i++
                continue
            }
            if (c == '/' && i + 1 < source.length) {
                val next = source[i + 1]
                if (next == '/') {
                    i += 2
                    while (i < source.length && source[i] != '\n' && source[i] != '\r') i++
                    continue
                }
                if (next == '*') {
                    i += 2
                    while (i + 1 < source.length && !(source[i] == '*' && source[i + 1] == '/')) i++
                    if (i + 1 >= source.length) return null
                    i += 2
                    continue
                }
            }
            when (c) {
                '"', '\'', '`' -> inQuote = c
                '[' -> depth++
                ']' -> {
                    depth--
                    if (depth == 0) return source.substring(openIndex + 1, i)
                }
            }
            i++
        }
        return null
    }

    private fun skipStringLiteral(source: String, start: Int, quote: Char): Int {
        var i = start + 1
        var escape = false
        while (i < source.length) {
            val c = source[i]
            if (escape) {
                escape = false
                i++
                continue
            }
            if (c == '\\') {
                escape = true
                i++
                continue
            }
            i++
            if (c == quote) return i
        }
        return source.length
    }

    private fun isJsIdentifierChar(c: Char): Boolean = c.isLetterOrDigit() || c == '_' || c == '$'

    private fun decodeJsString(raw: String): String {
        if ('\\' !in raw) return raw
        val builder = StringBuilder(raw.length)
        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            if (c != '\\' || i + 1 >= raw.length) {
                builder.append(c)
                i++
                continue
            }
            val next = raw[i + 1]
            when (next) {
                'n' -> { builder.append('\n'); i += 2 }
                'r' -> { builder.append('\r'); i += 2 }
                't' -> { builder.append('\t'); i += 2 }
                'b' -> { builder.append('\b'); i += 2 }
                'f' -> { builder.append('\u000C'); i += 2 }
                'u' -> {
                    if (i + 6 <= raw.length) {
                        val code = raw.substring(i + 2, i + 6).toIntOrNull(16)
                        if (code != null) {
                            builder.append(code.toChar())
                            i += 6
                            continue
                        }
                    }
                    builder.append(next)
                    i += 2
                }
                'x' -> {
                    if (i + 4 <= raw.length) {
                        val code = raw.substring(i + 2, i + 4).toIntOrNull(16)
                        if (code != null) {
                            builder.append(code.toChar())
                            i += 4
                            continue
                        }
                    }
                    builder.append(next)
                    i += 2
                }
                else -> {
                    builder.append(next)
                    i += 2
                }
            }
        }
        return builder.toString()
    }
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
            val seenIds = mutableSetOf<String>()
            var total = 0
            var previousStart = -1
            var guard = 0
            var stalled = false
            while (collected.size < safeLimit && guard++ < MAX_SEARCH_PAGES) {
                if (start == previousStart) break
                previousStart = start
                val page = fetchSearchPage(query, start)
                total = maxOf(total, page.total)
                val rawRows = if (page.rawCount > 0) page.rawCount else page.items.size
                if (rawRows <= 0) {
                    stalled = true
                    break
                }
                var addedNew = false
                for (item in page.items) {
                    if (!seenIds.add(item.id)) continue
                    collected += item
                    addedNew = true
                    if (collected.size >= safeLimit) break
                }
                start += rawRows
                if (!addedNew) {
                    stalled = true
                    break
                }
                if (page.total > 0 && start > page.total) break
            }
            val items = collected.take(safeLimit)
            val nextOffset = safeOffset + items.size
            ComicListPage(
                items = items,
                hasMore = items.isNotEmpty() && !stalled && nextOffset < total,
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
        if (!isPositiveNumericId(titleNo) || !isPositiveNumericId(episodeNo)) throw SourceException.NotFound()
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
        if (parsed.isEmpty()) throw SourceException.Parse()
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
        if (parsed.isEmpty()) throw SourceException.Parse()
        synchronized(cacheLock) {
            if (cacheEpoch == epoch) latestCache = Timed(parsed, clock())
        }
        return parsed
    }

    private suspend fun loadDetail(mangaId: String): DongmanDetail {
        if (!isPositiveNumericId(mangaId)) throw SourceException.NotFound()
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

private fun isPositiveNumericId(value: String): Boolean {
    if (value.isEmpty() || value.length > 18) return false
    if (!value.all { it in '0'..'9' }) return false
    return (value.toLongOrNull() ?: 0L) > 0L
}
