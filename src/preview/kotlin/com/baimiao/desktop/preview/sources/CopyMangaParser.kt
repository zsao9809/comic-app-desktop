package com.baimiao.desktop.preview.sources

import com.baimiao.desktop.core.model.Chapter
import com.baimiao.desktop.core.model.Comic
import com.baimiao.desktop.core.model.ComicPage
import com.baimiao.desktop.core.model.ContentRating
import com.baimiao.desktop.core.model.PublicationStatus
import com.baimiao.desktop.core.model.SourceException
import com.baimiao.desktop.data.source.decodeSourceJson
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

@Serializable
internal data class CopyMangaResponse<T>(
    val code: Int = 0,
    val message: String? = null,
    val results: T? = null,
    @SerialName("retry_after") val retryAfter: Long? = null,
    @SerialName("retry_after_seconds") val retryAfterSeconds: Long? = null,
)

@Serializable
internal data class CopyMangaList(
    val list: List<CopyMangaComic> = emptyList(),
    val total: Int = 0,
    val offset: Int = 0,
)

@Serializable
internal data class CopyMangaComic(
    val name: String? = null,
    @SerialName("path_word") val pathWord: String = "",
    val cover: String? = null,
    val alias: String? = null,
    val author: List<CopyMangaTag> = emptyList(),
    val theme: List<CopyMangaTag> = emptyList(),
    val females: List<CopyMangaTag> = emptyList(),
    val males: List<CopyMangaTag> = emptyList(),
    val brief: String? = null,
    val status: CopyMangaValue? = null,
    val region: CopyMangaValue? = null,
    val restrict: CopyMangaValue? = null,
)

@Serializable
internal data class CopyMangaTag(val name: String = "")

@Serializable
internal data class CopyMangaValue(
    val value: Int = 0,
    val display: String? = null,
)

@Serializable
internal data class CopyMangaDetails(
    val comic: CopyMangaComic = CopyMangaComic(),
    val groups: Map<String, CopyMangaGroup> = emptyMap(),
)

@Serializable
internal data class CopyMangaGroup(
    @SerialName("path_word") val pathWord: String = "",
    val name: String = "",
)

@Serializable
internal data class CopyMangaChapterList(
    val list: List<CopyMangaChapter> = emptyList(),
    val total: Int = 0,
    val limit: Int = 0,
    val offset: Int = 0,
)

@Serializable
internal data class CopyMangaChapter(
    val uuid: String = "",
    val name: String = "",
    @SerialName("comic_path_word") val comicPathWord: String = "",
    @SerialName("datetime_created") val datetimeCreated: String? = null,
)

@Serializable
internal data class CopyMangaImage(val url: String = "")

@Serializable
internal data class CopyMangaChapterPayload(
    val chapter: CopyMangaChapterPayloadData? = null,
)

@Serializable
internal data class CopyMangaChapterPayloadData(
    val contents: List<CopyMangaImage> = emptyList(),
)

internal data class CopyMangaDetailPage(
    val manga: Comic,
    val groups: List<CopyMangaGroup>,
)

/** JSON/AES parser ported from the Android CopyManga source (MIT). */
internal class CopyMangaParser(
    private val sourceId: String = "copymanga",
) {
    private val coverSize = Regex("""\.\d+x\d+\.\w+$""")
    private val offsetSuffix = Regex("""[+-]\d{2}:?\d{2}$""")
    private val zone = ZoneId.of("Asia/Shanghai")

    fun parseList(body: String): CopyMangaList {
        val response = decodeSourceJson<CopyMangaResponse<CopyMangaList>>(body)
        return requireResults(response, "list")
    }

    fun parseListItems(body: String): Pair<List<Comic>, Int> {
        val page = parseList(body)
        return page.list.mapNotNull(::toComic) to page.total
    }

    fun parseDetail(body: String): CopyMangaDetailPage {
        val response = decodeSourceJson<CopyMangaResponse<CopyMangaDetails>>(body)
        val detail = requireResults(response, "detail")
        val manga = toComic(detail.comic)
            ?: throw SourceException.Parse(IllegalStateException("Missing CopyManga comic"))
        val groups = detail.groups.values
            .filter { it.pathWord.isNotBlank() && encodePathSegment(it.pathWord) != null }
            .ifEmpty { listOf(CopyMangaGroup(pathWord = "default", name = "默认")) }
        return CopyMangaDetailPage(manga = manga, groups = groups)
    }

    fun parseChapters(body: String, mangaId: String, group: CopyMangaGroup): Pair<List<Chapter>, Int> {
        val response = decodeSourceJson<CopyMangaResponse<CopyMangaChapterList>>(body)
        val page = requireResults(response, "chapters")
        val chapters = page.list.mapNotNull { chapter ->
            if (chapter.uuid.isBlank() || chapter.name.isBlank()) return@mapNotNull null
            val title = if (group.pathWord == "default") chapter.name else "${group.name}：${chapter.name}"
            Chapter(
                sourceId = sourceId,
                id = "$mangaId/${chapter.uuid}",
                mangaId = mangaId,
                title = title,
                number = chapterNumber(chapter.name),
                language = "zh",
                publishedAt = parseDate(chapter.datetimeCreated),
                scanlationGroup = group.name.takeIf { group.pathWord != "default" },
            )
        }
        return chapters to page.total
    }

    fun parsePages(body: String): List<ComicPage> {
        val response = decodeSourceJson<CopyMangaResponse<CopyMangaChapterPayload>>(body)
        val payload = requireResults(response, "pages")
        val contents = payload.chapter?.contents
            ?: throw SourceException.Parse(IllegalStateException("Missing CopyManga chapter payload"))
        return contents.filter { it.url.isNotBlank() }
            .mapIndexed { index, image -> ComicPage(index = index, imageUrl = image.url) }
    }

    fun parseWebPages(key: String, contentKey: String): List<ComicPage> {
        if (key.length !in AES_KEY_LENGTHS || contentKey.length <= 16) {
            throw SourceException.Parse(IllegalArgumentException("Invalid CopyManga page key"))
        }
        try {
            val cipherText = hexToBytes(contentKey.drop(16))
            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                SecretKeySpec(key.toByteArray(Charsets.UTF_8), "AES"),
                IvParameterSpec(contentKey.take(16).toByteArray(Charsets.UTF_8)),
            )
            val plain = cipher.doFinal(cipherText).toString(Charsets.UTF_8)
            val images = decodeSourceJson<List<CopyMangaImage>>(plain)
            return images.filter { it.url.isNotBlank() }
                .mapIndexed { index, image -> ComicPage(index = index, imageUrl = image.url) }
        } catch (parse: SourceException) {
            throw parse
        } catch (error: Exception) {
            throw SourceException.Parse(error)
        }
    }

    private fun <T> requireResults(response: CopyMangaResponse<T>, label: String): T {
        if (response.code != SUCCESS_CODE) throw response.toSourceError()
        return response.results ?: throw SourceException.Parse(
            IllegalStateException("CopyManga $label missing results (code=${response.code})"),
        )
    }

    private fun CopyMangaResponse<*>.toSourceError(): SourceException {
        val detail = message?.trim()?.takeIf { it.isNotEmpty() }
        val notFoundMessage = detail != null && NOT_FOUND_HINTS.any { detail.contains(it, ignoreCase = true) }
        return when {
            code == 404 || code == 410 || notFoundMessage -> SourceException.NotFound()
            code == 429 -> SourceException.RateLimited(retryAfter ?: retryAfterSeconds)
            code in 400..599 -> SourceException.Http(code, detail?.take(512))
            else -> SourceException.Parse(
                IllegalStateException("CopyManga business error code=$code message=${detail.orEmpty()}"),
            )
        }
    }

    private fun toComic(comic: CopyMangaComic): Comic? {
        val id = comic.pathWord.trim()
        val title = comic.name?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (id.isEmpty()) return null
        val tags = (comic.theme + comic.females + comic.males)
            .map { it.name.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
        return Comic(
            sourceId = sourceId,
            id = id,
            title = title,
            altTitle = comic.alias?.trim()?.takeIf { it.isNotEmpty() },
            description = comic.brief?.trim()?.takeIf { it.isNotEmpty() },
            coverUrl = comic.cover
                ?.replace(coverSize, "")
                ?.takeIf { it.isNotBlank() },
            author = comic.author.map { it.name.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .joinToString(", ")
                .takeIf { it.isNotEmpty() },
            status = when (comic.status?.value) {
                0 -> PublicationStatus.ONGOING
                1 -> PublicationStatus.COMPLETED
                else -> PublicationStatus.UNKNOWN
            },
            contentRating = ContentRating.SAFE,
            tags = tags,
            originalLanguage = "zh",
            availableLanguages = listOf("zh"),
        )
    }

    private fun parseDate(value: String?): Long? {
        val text = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return runCatching {
            val normalized = text.replaceFirst(' ', 'T')
            when {
                normalized.endsWith("Z") || offsetSuffix.containsMatchIn(normalized) ->
                    OffsetDateTime.parse(normalized).toInstant().toEpochMilli()

                normalized.contains('T') ->
                    LocalDateTime.parse(normalized, DateTimeFormatter.ISO_LOCAL_DATE_TIME)
                        .atZone(zone)
                        .toInstant()
                        .toEpochMilli()

                else ->
                    LocalDate.parse(normalized, DateTimeFormatter.ISO_LOCAL_DATE)
                        .atStartOfDay(zone)
                        .toInstant()
                        .toEpochMilli()
            }
        }.getOrNull()
    }

    private fun chapterNumber(title: String): String? =
        Regex("""第\s*(\d+(?:\.\d+)?)\s*[话話回]""").find(title)?.groupValues?.get(1)
            ?: Regex("""^\s*(\d+(?:\.\d+)?)""").find(title)?.groupValues?.get(1)

    private fun hexToBytes(text: String): ByteArray {
        if (text.length % 2 != 0) {
            throw SourceException.Parse(IllegalArgumentException("Invalid hex"))
        }
        return ByteArray(text.length / 2) { index ->
            text.substring(index * 2, index * 2 + 2).toInt(16).toByte()
        }
    }

    private companion object {
        const val SUCCESS_CODE = 200
        val AES_KEY_LENGTHS = setOf(16, 24, 32)
        val NOT_FOUND_HINTS = listOf("不存在", "未找到", "已删除", "已被删除", "not found")
    }
}
