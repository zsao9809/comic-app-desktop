package com.baimiao.desktop.preview.sources

import com.baimiao.desktop.core.model.Chapter
import com.baimiao.desktop.core.model.Comic
import com.baimiao.desktop.core.model.ComicPage
import com.baimiao.desktop.core.model.ContentRating
import com.baimiao.desktop.core.model.PublicationStatus
import com.baimiao.desktop.core.model.SourceTag
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.Jsoup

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
            Comic(
                sourceId = sourceId,
                id = id,
                title = title,
                coverUrl = absolute(item.selectFirst("a.comic-cover img[src]")?.attr("src"), baseUrl),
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
        val cover = absolute(
            document.selectFirst(".comic-cover-large img[src]")?.attr("src")
                ?: document.selectFirst("meta[property=\"og:image\"]")?.attr("content"),
            baseUrl,
        )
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
            .mapNotNull { image ->
                absolute(
                    image.attr("src").takeIf { it.isNotBlank() } ?: image.attr("data-src"),
                    baseUrl,
                )
            }
            .distinct()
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
        return when {
            value.startsWith("//") -> "$scheme:$value"
            value.startsWith("/") -> "$origin$value"
            value.startsWith("http://") -> "https://" + value.removePrefix("http://")
            value.startsWith("https://") -> value
            else -> "$origin/$value"
        }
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
    }
}
