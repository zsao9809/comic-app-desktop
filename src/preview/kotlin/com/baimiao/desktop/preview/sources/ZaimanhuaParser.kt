package com.baimiao.desktop.preview.sources

import com.baimiao.desktop.core.model.Chapter
import com.baimiao.desktop.core.model.Comic
import com.baimiao.desktop.core.model.ComicPage
import com.baimiao.desktop.core.model.ContentRating
import com.baimiao.desktop.core.model.PublicationStatus
import com.baimiao.desktop.core.model.SourceException
import com.baimiao.desktop.data.source.decodeSourceJson
import kotlinx.serialization.Serializable

@Serializable
internal data class ZaimanhuaListResponse(
    val errno: Int = 0,
    val errmsg: String? = null,
    val data: ZaimanhuaListData? = null,
)

@Serializable
internal data class ZaimanhuaListData(
    val comicList: List<ZaimanhuaListItem> = emptyList(),
    val list: List<ZaimanhuaListItem> = emptyList(),
    val total: Int? = null,
)

@Serializable
internal data class ZaimanhuaListItem(
    val id: Long = 0,
    val comic_id: Long = 0,
    val title: String? = null,
    val name: String? = null,
    val authors: String? = null,
    val types: String? = null,
    val status: String? = null,
    val cover: String? = null,
    val last_updatetime: Long? = null,
    val last_update_chapter_name: String? = null,
    val last_name: String? = null,
)

@Serializable
internal data class ZaimanhuaDetailResponse(
    val errno: Int = 0,
    val errmsg: String? = null,
    val data: ZaimanhuaDetailWrapper? = null,
)

@Serializable
internal data class ZaimanhuaDetailWrapper(
    val data: ZaimanhuaDetail? = null,
)

@Serializable
internal data class ZaimanhuaDetail(
    val id: Long = 0,
    val title: String = "",
    val cover: String? = null,
    val description: String? = null,
    val types: List<ZaimanhuaTag>? = null,
    val status: List<ZaimanhuaTag>? = null,
    val authors: List<ZaimanhuaTag>? = null,
    val chapters: List<ZaimanhuaChapterGroup>? = null,
    val last_update_chapter_name: String? = null,
    val last_updatetime: Long? = null,
)

@Serializable
internal data class ZaimanhuaTag(
    val tag_name: String = "",
)

@Serializable
internal data class ZaimanhuaChapterGroup(
    val title: String? = null,
    val data: List<ZaimanhuaChapter>? = null,
)

@Serializable
internal data class ZaimanhuaChapter(
    val chapter_id: Long = 0,
    val chapter_title: String? = null,
    val chapter_name: String? = null,
    val chapter_order: Int? = null,
    val canRead: Boolean? = null,
)

@Serializable
internal data class ZaimanhuaPagesResponse(
    val errno: Int = 0,
    val errmsg: String? = null,
    val data: ZaimanhuaPagesWrapper? = null,
)

@Serializable
internal data class ZaimanhuaPagesWrapper(
    val data: ZaimanhuaPages? = null,
)

@Serializable
internal data class ZaimanhuaPages(
    val page_url: List<String> = emptyList(),
    val page_url_hd: List<String> = emptyList(),
)

internal data class ZaimanhuaMangaPage(
    val manga: Comic,
    val chapters: List<Chapter>,
)

internal data class ZaimanhuaListPage(
    val items: List<Comic>,
    val total: Int?,
)

/** JSON parser ported from the Android Zaimanhua source (MIT). */
internal class ZaimanhuaParser(
    private val sourceId: String = "zaimanhua",
) {
    fun parseList(body: String): List<Comic> = parseListPage(body).items

    fun parseListPage(body: String): ZaimanhuaListPage {
        val response = decodeSourceJson<ZaimanhuaListResponse>(body)
        if (response.errno != 0) {
            throw SourceException.Parse(
                IllegalStateException("Zaimanhua list errno=${response.errno}: ${response.errmsg.orEmpty()}"),
            )
        }
        val data = response.data
        val items = data?.comicList.orEmpty() + data?.list.orEmpty()
        val comics = items
            .distinctBy { item -> item.comic_id.takeIf { id -> id > 0 } ?: item.id }
            .mapNotNull(::toManga)
        return ZaimanhuaListPage(items = comics, total = data?.total)
    }

    fun parseDetail(body: String, mangaId: String): ZaimanhuaMangaPage {
        val response = decodeSourceJson<ZaimanhuaDetailResponse>(body)
        when (response.errno) {
            0 -> Unit
            2 -> throw SourceException.NotFound()
            else -> throw SourceException.Parse(
                IllegalStateException("Zaimanhua detail errno=${response.errno}: ${response.errmsg.orEmpty()}"),
            )
        }
        val data = response.data?.data ?: throw SourceException.Parse(
            IllegalStateException("Missing Zaimanhua detail data"),
        )
        val chapters = data.chapters.orEmpty().flatMap { group ->
            group.data.orEmpty().mapNotNull { chapter ->
                if (chapter.chapter_id <= 0) return@mapNotNull null
                val title = chapter.chapter_name?.trim()?.takeIf { it.isNotEmpty() }
                    ?: chapter.chapter_title?.trim()?.takeIf { it.isNotEmpty() }
                    ?: "第 ${chapter.chapter_id} 话"
                val number = chapterNumber(title)
                Chapter(
                    sourceId = sourceId,
                    id = "$mangaId:${chapter.chapter_id}",
                    mangaId = mangaId,
                    title = title,
                    number = number,
                    language = "zh",
                    pageCount = 0,
                )
            }
        }.distinctBy { it.id }
        val status = when {
            data.status.orEmpty().any { it.tag_name.contains("完结") } -> PublicationStatus.COMPLETED
            data.status.orEmpty().any { it.tag_name.contains("连载") } -> PublicationStatus.ONGOING
            else -> PublicationStatus.UNKNOWN
        }
        val manga = Comic(
            sourceId = sourceId,
            id = mangaId,
            title = data.title.takeIf { it.isNotBlank() } ?: "未命名作品",
            description = data.description?.trim()?.takeIf { it.isNotEmpty() },
            coverUrl = data.cover?.takeIf { it.isNotBlank() },
            author = data.authors.orEmpty().map { it.tag_name }.filter { it.isNotBlank() }
                .distinct()
                .joinToString(", ")
                .takeIf { it.isNotEmpty() },
            status = status,
            contentRating = ContentRating.SAFE,
            tags = data.types.orEmpty().map { it.tag_name }.filter { it.isNotBlank() }.distinct(),
            originalLanguage = "zh",
            availableLanguages = listOf("zh"),
            latestChapter = data.last_update_chapter_name?.takeIf { it.isNotBlank() },
            updatedAt = data.last_updatetime?.takeIf { it > 0 }?.times(1000),
        )
        return ZaimanhuaMangaPage(manga = manga, chapters = chapters)
    }

    fun parsePages(body: String): List<ComicPage> {
        val response = decodeSourceJson<ZaimanhuaPagesResponse>(body)
        when (response.errno) {
            0 -> Unit
            2 -> throw SourceException.NotFound()
            else -> throw SourceException.Parse(
                IllegalStateException("Zaimanhua pages errno=${response.errno}: ${response.errmsg.orEmpty()}"),
            )
        }
        val data = response.data?.data ?: return emptyList()
        val hd = data.page_url_hd.filter { it.isNotBlank() }
        val sd = data.page_url.filter { it.isNotBlank() }
        val urls = hd.ifEmpty { sd }
        return urls.distinct()
            .mapIndexed { index, url -> ComicPage(index = index, imageUrl = url) }
    }

    private fun toManga(item: ZaimanhuaListItem): Comic? {
        val id = item.comic_id.takeIf { it > 0 } ?: item.id
        if (id <= 0) return null
        val title = (item.title?.takeIf { it.isNotBlank() } ?: item.name)?.trim() ?: return null
        if (title.isBlank()) return null
        return Comic(
            sourceId = sourceId,
            id = id.toString(),
            title = title.trim(),
            coverUrl = item.cover?.takeIf { it.isNotBlank() },
            author = item.authors?.trim()?.takeIf { it.isNotEmpty() },
            status = when {
                item.status?.contains("完结") == true -> PublicationStatus.COMPLETED
                item.status?.contains("连载") == true -> PublicationStatus.ONGOING
                else -> PublicationStatus.UNKNOWN
            },
            contentRating = ContentRating.SAFE,
            tags = item.types.orEmpty().split(',', '，', '/', '、')
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct(),
            originalLanguage = "zh",
            availableLanguages = listOf("zh"),
            latestChapter = (item.last_update_chapter_name ?: item.last_name)
                ?.trim()
                ?.takeIf { it.isNotEmpty() },
            updatedAt = item.last_updatetime?.takeIf { it > 0 }?.times(1000),
        )
    }

    private fun chapterNumber(title: String): String? {
        return Regex("""第\s*(\d+(?:\.\d+)?)\s*[话話章节節回]""").find(title)
            ?.groupValues?.get(1)
            ?: Regex("""^\s*(\d+(?:\.\d+)?)\s*[话話]?""").find(title)
                ?.groupValues?.get(1)
    }
}
