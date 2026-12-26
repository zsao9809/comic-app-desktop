package com.baimiao.desktop.data.source

import com.baimiao.desktop.core.model.ContentRating
import com.baimiao.desktop.core.model.PublicationStatus
import kotlinx.serialization.decodeFromString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

class MangaDexMapperTest {
    private val mapper = MangaDexMapper()

    private fun fixture(name: String): String =
        checkNotNull(javaClass.getResource("/fixtures/mangadex/$name")) { "missing fixture $name" }.readText()

    @Test
    fun `prefers chinese alt title over romanised title and maps metadata`() {
        val response = sourceJson.decodeFromString<MdMangaListResponse>(fixture("manga_list_zh.json"))
        val manga = mapper.toManga(response.data.first())
        assertEquals("山月记", manga.title)
        assertEquals("Mountain Moon", manga.altTitle)
        assertEquals("Shen Yan", manga.author)
        assertEquals("Shen Yan", manga.artist)
        assertEquals(PublicationStatus.ONGOING, manga.status)
        assertEquals(ContentRating.SAFE, manga.contentRating)
        assertEquals(2026, manga.year)
        assertEquals("12", manga.latestChapter)
        assertNotNull(manga.updatedAt)
        assertEquals(
            "https://uploads.mangadex.org/covers/11111111-1111-4111-8111-111111111111/cover-redacted.jpg.512.jpg",
            manga.coverUrl,
        )
    }

    @Test
    fun `description strips markup and preserves paragraph breaks`() {
        val response = sourceJson.decodeFromString<MdMangaListResponse>(fixture("manga_list_zh.json"))
        val description = mapper.toManga(response.data.first()).description!!
        assertTrue(description.contains("A quiet story about mountains."))
        assertTrue(description.contains("\nSecond line."))
        assertFalse(description.contains("<p>"))
        assertFalse(description.contains("<strong>"))
    }

    @Test
    fun `maps known and unknown tags without dropping unknown labels`() {
        val response = sourceJson.decodeFromString<MdMangaListResponse>(fixture("manga_list_zh.json"))
        assertEquals(listOf("奇幻", "Unmapped Feeling"), mapper.toManga(response.data.first()).tags)
    }

    @Test
    fun `missing title cover and description use safe defaults`() {
        val response = sourceJson.decodeFromString<MdMangaListResponse>(fixture("manga_list_zh.json"))
        val manga = mapper.toManga(response.data[1])
        assertEquals("Paper City", manga.title)
        assertNull(manga.description)
        assertNull(manga.altTitle)
        assertTrue(manga.tags.isEmpty())
        assertEquals(PublicationStatus.COMPLETED, manga.status)
        assertNull(manga.coverUrl)
    }

    @Test
    fun `chapter title falls back to chapter number and captures group`() {
        val feed = sourceJson.decodeFromString<MdChapterFeedResponse>(fixture("chapter_feed_zh.json"))
        val first = mapper.toChapter(feed.data[0], "manga-1")
        assertEquals("The first gate", first.title)
        assertEquals("57.1", first.number)
        assertEquals("10", first.volume)
        assertEquals(18, first.pageCount)
        assertEquals("Example Group", first.scanlationGroup)
        assertTrue(first.isReadable)

        val untitled = mapper.toChapter(feed.data[3], "manga-1")
        assertEquals("第 57.2 话", untitled.title)
        assertTrue(untitled.isReadable)

        val external = mapper.toChapter(feed.data[2], "manga-1")
        assertFalse(external.isReadable)
        assertEquals("https://example.invalid/read", external.externalUrl)
    }

    @Test
    fun `tags are localized and adult filter tags are excluded`() {
        val tags = listOf(
            MdTagDto("t1", attributes = MdTagAttributesDto(name = mapOf("en" to "Romance"), group = "genre")),
            MdTagDto("t2", attributes = MdTagAttributesDto(name = mapOf("en" to "Hentai"), group = "content")),
        )
        val mapped = mapper.toTags(tags)
        assertEquals(1, mapped.size)
        assertEquals("恋爱", mapped.single().name)
        assertEquals("题材", mapped.single().group)
    }

    @Test
    fun `cover art uses first relationship with a valid non blank file name`() {
        val dto = MdMangaDto(
            id = "manga-1",
            attributes = MdMangaAttributes(title = mapOf("en" to "Title")),
            relationships = listOf(
                MdRelationship(id = "cover-1", type = "cover_art", attributes = MdRelationshipAttributes(fileName = "  ")),
                MdRelationship(id = "cover-2", type = "cover_art", attributes = null),
                MdRelationship(
                    id = "cover-3",
                    type = "cover_art",
                    attributes = MdRelationshipAttributes(fileName = "real cover.jpg"),
                ),
                MdRelationship(
                    id = "cover-4",
                    type = "cover_art",
                    attributes = MdRelationshipAttributes(fileName = "other.jpg"),
                ),
            ),
        )
        val comic = mapper.toManga(dto)
        assertEquals(
            "https://uploads.mangadex.org/covers/manga-1/real%20cover.jpg.512.jpg",
            comic.coverUrl,
        )
    }

    @Test
    fun `description unescapes html entities after stripping markup`() {
        val dto = MdMangaDto(
            id = "manga-2",
            attributes = MdMangaAttributes(
                title = mapOf("en" to "Entities"),
                description = mapOf(
                    "en" to "<p>Tom &amp; Jerry &quot;quoted&quot; &#39;x&#39; &lt;tag&gt;&nbsp;end</p>",
                ),
            ),
        )
        val description = mapper.toManga(dto).description
        assertEquals("Tom & Jerry \"quoted\" 'x' <tag> end", description)
    }

    @Test
    fun `timestamps accept zulu offset and local date time variants`() {
        val zulu = MdMangaDto(
            id = "manga-3",
            attributes = MdMangaAttributes(
                title = mapOf("en" to "Time"),
                updatedAt = "2026-12-01T12:30:00Z",
            ),
        )
        assertEquals(
            Instant.parse("2026-12-01T12:30:00Z").toEpochMilli(),
            mapper.toManga(zulu).updatedAt,
        )

        val local = zulu.copy(attributes = zulu.attributes.copy(updatedAt = "2026-12-01T12:30:00"))
        assertEquals(
            Instant.parse("2026-12-01T12:30:00Z").toEpochMilli(),
            mapper.toManga(local).updatedAt,
        )

        val chapter = mapper.toChapter(
            MdChapterDto(
                id = "ch-1",
                attributes = MdChapterAttributes(
                    title = "Chapter",
                    readableAt = "",
                    publishAt = "2026-01-01T00:00:00Z",
                    pages = 1,
                ),
            ),
            "manga-3",
        )
        assertEquals(Instant.parse("2026-01-01T00:00:00Z").toEpochMilli(), chapter.publishedAt)

        val invalid = zulu.copy(attributes = zulu.attributes.copy(updatedAt = "not-a-timestamp"))
        assertNull(mapper.toManga(invalid).updatedAt)
    }
}
