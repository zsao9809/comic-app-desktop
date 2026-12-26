package com.baimiao.desktop.preview.sources

import com.baimiao.desktop.core.model.Chapter
import com.baimiao.desktop.core.model.Comic
import com.baimiao.desktop.core.model.ComicPage
import com.baimiao.desktop.core.model.ContentRating
import com.baimiao.desktop.core.model.PublicationStatus
import com.baimiao.desktop.core.model.SourceTag
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.Jsoup
import org.jsoup.nodes.Element

internal data class ManhuasheMangaPage(
    val manga: Comic,
    val chapters: List<Chapter>,
)

/**
 * HTML parser ported from the Android Manhuashe source (MIT). Relative URLs are resolved against
 * the configured/source origin instead of a hardcoded host.
 */
internal class ManhuasheParser(
    private val sourceId: String = "manhuashe",
    private val origin: String = "https://www.311s.com",
) {
    fun parseCards(html: String, baseUrl: String = origin): List<Comic> {
        val document = Jsoup.parse(html)
        return document.select("div.comic-item").mapNotNull { item ->
            val link = item.selectFirst("h3 a[href*=/comic_]")
                ?: item.selectFirst("a.comic-cover[href*=/comic_]")
                ?: return@mapNotNull null
            val id = COMIC_LINK.find(link.attr("href"))?.groupValues?.get(1) ?: return@mapNotNull null
            val title = item.selectFirst("h3 a")?.attr("title")?.trim()?.takeIf { it.isNotEmpty() }
                ?: item.selectFirst("h3 a")?.text()?.trim()?.takeIf { it.isNotEmpty() }
                ?: return@mapNotNull null
            val badge = item.selectFirst("span.update-badge")?.text().orEmpty()
            val cover = item.selectFirst("a.comic-cover img") ?: item.selectFirst("img")
            Comic(
                sourceId = sourceId,
                id = id,
                title = title,
                coverUrl = imageUrl(cover, baseUrl),
                author = item.selectFirst("p.comic-author")?.text()?.trim()?.takeIf { it.isNotEmpty() },
                status = when {
                    badge.contains("完结") -> PublicationStatus.COMPLETED
                    badge.contains("连载") -> PublicationStatus.ONGOING
                    else -> PublicationStatus.UNKNOWN
                },
                contentRating = ContentRating.SAFE,
                originalLanguage = "zh",
                availableLanguages = listOf("zh"),
            )
        }.distinctBy { it.id }
    }

    fun parseMangaPage(html: String, mangaId: String, baseUrl: String = origin): ManhuasheMangaPage {
        val document = Jsoup.parse(html)
        val title = document.selectFirst(".comic-main-info h1")?.text()?.trim()?.takeIf { it.isNotEmpty() }
            ?: document.selectFirst("h1")?.text()?.trim()?.takeIf { it.isNotEmpty() }
            ?: "未命名作品"
        val coverImage = document.selectFirst(".comic-cover-large img")
        val cover = imageUrl(coverImage, baseUrl)
            ?: document.selectFirst("meta[property=\"og:image\"]")?.attr("content")
                ?.trim()
                ?.takeIf(::isUsableImageUrl)
                ?.let { absolute(it, baseUrl) }
        val stats = document.select(".comic-stats .stat-item span").map { it.text().trim() }
        val author = stats.firstOrNull { it.startsWith("作者") }
            ?.substringAfter("作者")
            ?.trimStart('：', ':', ' ')
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
        val description = document.select(".comic-description p")
            .map { it.text().trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")
            .takeIf { it.isNotEmpty() }
        val tagSpans = document.select(".comic-tags span.tag")
            .map { it.text().trim() }
            .filter { it.isNotEmpty() }
        // Collect every genre span (not only the first one), split combined tags, exclude status
        // words, then dedupe.
        val genreTags = tagSpans
            .flatMap { it.split(TAG_SPLIT) }
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .filterNot { it.contains("连载") || it.contains("完结") }
            .distinct()
        val status = when {
            tagSpans.any { it.contains("完结") } -> PublicationStatus.COMPLETED
            tagSpans.any { it.contains("连载") } -> PublicationStatus.ONGOING
            else -> PublicationStatus.UNKNOWN
        }
        val chapters = document.select(".chapter-list .chapter-item a[href*=/chapter_]").mapNotNull { link ->
            val key = CHAPTER_LINK.find(link.attr("href"))?.groupValues?.get(1) ?: return@mapNotNull null
            val rawTitle = link.attr("title").trim().takeIf { it.isNotEmpty() }
                ?: link.text().trim().takeIf { it.isNotEmpty() }
                ?: "第 $key 话"
            val number = chapterNumber(rawTitle)
            Chapter(
                sourceId = sourceId,
                id = key,
                mangaId = mangaId,
                title = cleanChapterTitle(rawTitle, number),
                number = number,
                language = "zh",
                pageCount = 0,
            )
        }.distinctBy { it.id }
        val latest = chapters.maxByOrNull { it.number?.toDoubleOrNull() ?: 0.0 } ?: chapters.lastOrNull()
        val manga = Comic(
            sourceId = sourceId,
            id = mangaId,
            title = title,
            description = description,
            coverUrl = cover,
            author = author,
            status = status,
            contentRating = ContentRating.SAFE,
            tags = genreTags,
            originalLanguage = "zh",
            availableLanguages = listOf("zh"),
            latestChapter = latest?.number?.let { "第 $it 话" } ?: latest?.title,
        )
        return ManhuasheMangaPage(manga = manga, chapters = chapters)
    }

    fun parsePages(html: String, baseUrl: String = origin): List<ComicPage> {
        val document = Jsoup.parse(html)
        return document.select("div.comic-content img.comic-image")
            .mapNotNull { image -> imageUrl(image, baseUrl) }
            .mapIndexed { index, url -> ComicPage(index = index, imageUrl = url) }
    }

    fun parseTags(html: String): List<SourceTag> {
        val document = Jsoup.parse(html)
        return document.select("a[href]").mapNotNull { link ->
            val href = link.attr("href")
            if (!href.contains("/category/tags/")) return@mapNotNull null
            val id = TAG_LINK.find(href)?.groupValues?.get(1) ?: return@mapNotNull null
            val name = link.text().trim().takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            SourceTag(id = id, name = name, group = "题材")
        }.distinctBy { it.id }
    }

    private fun imageUrl(image: Element?, baseUrl: String): String? {
        if (image == null) return null
        for (attr in LAZY_IMAGE_ATTRS) {
            val raw = image.attr(attr).trim()
            if (isUsableImageUrl(raw)) return absolute(raw, baseUrl)
        }
        for (attr in SRCSET_ATTRS) {
            val rawSet = image.attr(attr)
            if (rawSet.isBlank()) continue
            val candidate = srcsetCandidates(rawSet).firstOrNull(::isUsableImageUrl) ?: continue
            return absolute(candidate, baseUrl)
        }
        val src = image.attr("src").trim()
        if (isUsableImageUrl(src)) return absolute(src, baseUrl)
        return null
    }

    private fun srcsetCandidates(srcset: String): List<String> {
        val result = mutableListOf<String>()
        val text = srcset.trim()
        var i = 0
        while (i < text.length) {
            while (i < text.length && (text[i].isWhitespace() || text[i] == ',')) i++
            if (i >= text.length) break
            val start = i
            val isData = text.regionMatches(i, "data:", 0, 5, ignoreCase = true) ||
                text.regionMatches(i, "blob:", 0, 5, ignoreCase = true)
            while (i < text.length && !text[i].isWhitespace() && (isData || text[i] != ',')) i++
            val url = text.substring(start, i).trimEnd(',')
            if (url.isNotEmpty()) result += url
            val endedWithComma = i > start && text[i - 1] == ','
            while (i < text.length && text[i].isWhitespace()) i++
            if (i < text.length && text[i] == ',') {
                i++
                continue
            }
            if (endedWithComma) continue
            while (i < text.length && text[i] != ',') i++
        }
        return result
    }

    private fun isUsableImageUrl(raw: String): Boolean {
        val value = raw.trim()
        if (value.isEmpty()) return false
        val lower = value.lowercase()
        if (lower == "#" || lower == "null" || lower == "undefined") return false
        if (lower.startsWith("data:") || lower.startsWith("blob:") ||
            lower.startsWith("javascript:") || lower.startsWith("about:")
        ) {
            return false
        }
        if (PLACEHOLDER_MARKERS.any { lower.contains(it) }) return false
        val colon = lower.indexOf(':')
        val slash = lower.indexOf('/')
        if (colon >= 0 && (slash < 0 || colon < slash)) {
            return lower.startsWith("http://") || lower.startsWith("https://")
        }
        return true
    }

    private fun chapterNumber(title: String): String? {
        val leading = Regex("""^\s*(\d+(?:\.\d+)?)\s*[-—:：·]?\s*""").find(title)
            ?.groupValues?.get(1)
        if (!leading.isNullOrBlank()) return leading
        return Regex("""第\s*(\d+(?:\.\d+)?)\s*[话話章节節回]""").find(title)
            ?.groupValues?.get(1)
    }

    private fun cleanChapterTitle(title: String, number: String?): String {
        if (number == null) return title
        val leading = Regex("""^\s*${Regex.escape(number)}\s*[-—:：·]?\s*""").find(title)
        if (leading != null && leading.range.first == 0) {
            return title.substring(leading.range.last + 1).trim().ifBlank { title }
        }
        return title
    }

    private fun absolute(raw: String?, baseUrl: String): String? {
        val value = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val origin = originOf(baseUrl)
        val scheme = origin.substringBefore("://", "https").ifBlank { "https" }
        val lower = value.lowercase()
        return when {
            value.startsWith("//") -> "$scheme:$value"
            value.startsWith("/") -> "$origin$value"
            lower.startsWith("http://") -> if (isLocalUrl(value)) value else "https://" + value.substring(7)
            lower.startsWith("https://") -> value
            else -> "$origin/$value"
        }
    }

    private fun isLocalUrl(url: String): Boolean {
        val host = url.toHttpUrlOrNull()?.host?.lowercase() ?: return true
        return host == "localhost" || host == "127.0.0.1" || host == "::1" ||
            host.startsWith("127.") || host.startsWith("192.168.") || host.startsWith("10.") ||
            host == "0.0.0.0"
    }

    private fun originOf(baseUrl: String): String {
        val parsed = baseUrl.trim().toHttpUrlOrNull() ?: return baseUrl.trim().trimEnd('/')
        return parsed.newBuilder()
            .encodedPath("/")
            .query(null)
            .fragment(null)
            .build()
            .toString()
            .trimEnd('/')
    }

    private companion object {
        val TAG_SPLIT = Regex("""[\s　/、,，]+""")
        val COMIC_LINK = Regex("""/comic_(\d+)\.html""")
        val CHAPTER_LINK = Regex("""/chapter_(\d+_\d+)\.html""")
        val TAG_LINK = Regex("""/category/tags/(\d+)""")
        val LAZY_IMAGE_ATTRS = listOf("data-src", "data-original", "data-lazy-src")
        val SRCSET_ATTRS = listOf("data-srcset", "srcset")
        val PLACEHOLDER_MARKERS = listOf(
            "placeholder",
            "loading",
            "lazyload",
            "lazy-load",
            "lazy.gif",
            "lazy.png",
            "lazy.jpg",
            "lazy.jpeg",
            "lazy.webp",
            "spacer",
            "blank.gif",
            "blank.png",
            "transparent.gif",
            "transparent.png",
            "base64",
            "no-image",
            "noimage",
            "grey.gif",
            "gray.gif",
            "empty.gif",
            "empty.png",
            "load.gif",
            "load.png",
        )
    }
}
