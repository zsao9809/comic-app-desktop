package com.baimiao.desktop.preview.demo

import com.baimiao.desktop.core.model.Comic
import com.baimiao.desktop.core.model.MangaSort
import com.baimiao.desktop.core.model.PublicationStatus
import com.baimiao.desktop.core.model.SearchFilters
import com.baimiao.desktop.core.model.SourceException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DemoSourceTest {
    private val fixedNow = 1_766_000_000_000L
    private val source = DemoSource(clock = { fixedNow })

    private val expectedTitles = listOf(
        "月落青崖",
        "夜航",
        "无声雨",
        "纸上城",
        "白鸟",
        "荔枝巷",
        "风停之前",
        "深海来信",
    )

    private val expectedChapterCounts = mapOf(
        "demo-yamatsuki" to 12,
        "demo-night-flight" to 8,
        "demo-silent-rain" to 16,
        "demo-paper-city" to 10,
        "demo-white-bird" to 6,
        "demo-lychee-lane" to 24,
        "demo-before-wind-stops" to 9,
        "demo-deep-sea-letter" to 7,
    )

    @Test
    fun `catalog exposes eight original fictional titles with demo covers`() = runTest {
        val popular = source.popular(limit = 20, offset = 0)
        val latest = source.latest(limit = 20, offset = 0)

        assertEquals(8, popular.total)
        assertEquals(8, popular.items.size)
        assertFalse(popular.hasMore)
        assertEquals(expectedTitles, popular.items.map { it.title })
        assertEquals(8, latest.total)
        assertTrue(latest.items.all { it.sourceId == "demo" })
        assertTrue(latest.items.all { it.coverUrl?.startsWith("demoimg://cover/demo_cover_") == true })
        assertTrue(latest.items.all { it.coverUrl?.endsWith(".webp") == true })
        assertTrue(latest.items.all { it.description?.contains("原创") == true })
        assertTrue(latest.items.all { !it.author.isNullOrBlank() && it.tags.isNotEmpty() })

        // latest is ordered by updatedAt descending: 2h, 6h, 8h, 1d, 2d, 3d, 4d, 5d ago.
        val expectedLatestOrder = listOf(
            "月落青崖",
            "夜航",
            "荔枝巷",
            "无声雨",
            "纸上城",
            "风停之前",
            "白鸟",
            "深海来信",
        )
        assertEquals(expectedLatestOrder, latest.items.map { it.title })
        val updatedTimes = latest.items.map { it.updatedAt ?: error("missing updatedAt") }
        assertEquals(updatedTimes.sortedDescending(), updatedTimes)
    }

    @Test
    fun `source identity capabilities and tags match preview demo contract`() = runTest {
        assertEquals("demo", source.id)
        assertEquals("演示书库", source.name)
        assertTrue(source.description.contains("仅预览版"))
        assertTrue(source.description.contains("原创"))
        assertEquals("", source.websiteUrl)
        assertFalse(source.isOfficial)
        assertTrue(source.isPreviewOnly)
        assertFalse(source.isAdultContent)
        assertTrue(source.diagnosticEndpoints().isEmpty())
        source.clearTransientCache()

        val capabilities = source.capabilities
        assertTrue(capabilities.supportsLatest)
        assertTrue(capabilities.supportsSort)
        assertEquals(MangaSort.entries, capabilities.supportedSorts)
        assertTrue(capabilities.supportsStatusFilter)
        assertTrue(capabilities.supportsStatusWithQuery)
        assertTrue(capabilities.supportsTagFilter)
        assertTrue(capabilities.supportsTagWithQuery)
        assertFalse(capabilities.supportsMultiTagFilter)
        assertFalse(capabilities.supportsDataSaver)
        assertTrue(capabilities.supportsAuthorSearch)
        assertTrue(capabilities.supportsTagSearch)
        assertFalse(capabilities.supportsDownload)
        assertEquals(MangaSort.RELEVANCE, capabilities.defaultSort)
        assertTrue(capabilities.searchHint.isNotBlank())
        assertTrue(capabilities.sourceNote.contains("原创"))
        assertTrue(capabilities.sourceNote.contains("预览"))

        val tags = source.tags()
        assertEquals(7, tags.size)
        assertEquals(
            listOf("fantasy", "mystery", "romance", "slice", "drama", "healing", "youth"),
            tags.map { it.id },
        )
        assertEquals(5, tags.count { it.group == "题材" })
        assertEquals(2, tags.count { it.group == "主题" })
        assertTrue(tags.all { it.name.isNotBlank() })
    }

    @Test
    fun `chapters total ninety two descending with four demo pages each`() = runTest {
        var totalChapters = 0
        for ((mangaId, expectedCount) in expectedChapterCounts) {
            val manga = source.detail(mangaId)
            assertEquals(mangaId, manga.id)

            val page = source.chapters(mangaId, offset = 0, limit = 100)
            assertEquals(expectedCount, page.total)
            assertEquals(expectedCount, page.items.size)
            assertFalse(page.hasMore)
            totalChapters += page.total ?: 0

            val numbers = page.items.mapNotNull { it.number?.toInt() }
            assertEquals((expectedCount downTo 1).toList(), numbers)
            assertEquals("第 $expectedCount 话", page.items.first().title)
            assertEquals("$mangaId-chapter-$expectedCount", page.items.first().id)
            assertEquals("第 1 话", page.items.last().title)
            assertTrue(page.items.all { it.mangaId == mangaId && it.pageCount == DemoSource.PAGE_COUNT })
            assertTrue(page.items.all { it.externalUrl == null && it.isReadable })
        }
        assertEquals(92, totalChapters)

        val chapters = source.chapters("demo-yamatsuki", offset = 0, limit = 5)
        val pages = source.pages(chapters.items.first().id, dataSaver = false)
        assertEquals(4, pages.size)
        assertEquals(listOf(0, 1, 2, 3), pages.map { it.index })
        assertEquals(
            listOf(
                "demoimg://page/demo_page_1.webp",
                "demoimg://page/demo_page_2.webp",
                "demoimg://page/demo_page_3.webp",
                "demoimg://page/demo_page_4.webp",
            ),
            pages.map { it.imageUrl },
        )
        assertTrue(pages.all { it.width == 900 && it.height == 1320 })
        assertEquals(4, source.pages(chapters.items.last().id, dataSaver = true).size)

        val known = source.detail("demo-yamatsuki")
        assertEquals("月落青崖", known.title)
        assertEquals("Moon Over the Green Cliff", known.altTitle)
        assertEquals("砚舟", known.author)
        assertEquals(PublicationStatus.ONGOING, known.status)
        assertEquals(fixedNow - 2 * 3_600_000L, known.updatedAt)

        val detailError = runCatching { source.detail("missing-title") }.exceptionOrNull()
        assertTrue(detailError is SourceException.NotFound)
        val chaptersError = runCatching { source.chapters("missing-title", 0, 10) }.exceptionOrNull()
        assertTrue(chaptersError is SourceException.NotFound)
    }

    @Test
    fun `search matches title alt title author and tags ignoring case`() = runTest {
        assertEquals(
            listOf("月落青崖"),
            source.search(SearchFilters(query = "砚舟"), limit = 20, offset = 0).items.map { it.title },
        )
        assertEquals(
            listOf("夜航"),
            source.search(SearchFilters(query = "night passage"), limit = 20, offset = 0).items.map { it.title },
        )
        assertEquals(
            listOf("月落青崖"),
            source.search(SearchFilters(query = "  moon over "), limit = 20, offset = 0).items.map { it.title },
        )
        val mystery = source.search(SearchFilters(query = "悬疑"), limit = 20, offset = 0).items.map { it.title }
        assertEquals(listOf("夜航", "深海来信"), mystery)
        assertEquals(8, source.search(SearchFilters(query = "   "), limit = 20, offset = 0).items.size)
    }

    @Test
    fun `search filters by tag id and publication status`() = runTest {
        val fantasy = source.search(SearchFilters(tagIds = setOf("fantasy")), limit = 20, offset = 0)
        assertEquals(3, fantasy.total)
        assertEquals(listOf("月落青崖", "夜航", "深海来信"), fantasy.items.map { it.title })
        assertTrue(fantasy.items.all { "奇幻" in it.tags })

        val completed = source.search(
            SearchFilters(statuses = setOf(PublicationStatus.COMPLETED)),
            limit = 20,
            offset = 0,
        )
        assertEquals(listOf("纸上城", "白鸟"), completed.items.map { it.title })
        assertTrue(completed.items.all { it.status == PublicationStatus.COMPLETED })

        val combined = source.search(
            SearchFilters(
                query = "悬疑",
                tagIds = setOf("fantasy"),
                statuses = setOf(PublicationStatus.ONGOING),
            ),
            limit = 20,
            offset = 0,
        )
        assertEquals(listOf("夜航", "深海来信"), combined.items.map { it.title })

        val noMatch = source.search(
            SearchFilters(query = "悬疑", statuses = setOf(PublicationStatus.COMPLETED)),
            limit = 20,
            offset = 0,
        )
        assertEquals(0, noMatch.total)
        assertTrue(noMatch.items.isEmpty())
        assertFalse(noMatch.hasMore)
    }

    @Test
    fun `search sorts by latest popular title and year`() = runTest {
        val popularOrder = source.popular(20, 0).items.map { it.title }
        assertEquals(
            popularOrder,
            source.search(SearchFilters(sort = MangaSort.POPULAR), 20, 0).items.map { it.title },
        )
        assertEquals(
            popularOrder,
            source.search(SearchFilters(sort = MangaSort.RELEVANCE), 20, 0).items.map { it.title },
        )
        assertEquals(
            listOf("月落青崖", "夜航", "荔枝巷", "无声雨", "纸上城", "风停之前", "白鸟", "深海来信"),
            source.search(SearchFilters(sort = MangaSort.LATEST), 20, 0).items.map { it.title },
        )

        val byTitle: List<Comic> = source.search(SearchFilters(sort = MangaSort.TITLE), 20, 0).items
        assertEquals(8, byTitle.size)
        assertEquals(byTitle.map { it.title }.sorted(), byTitle.map { it.title })

        val byYear: List<Comic> = source.search(SearchFilters(sort = MangaSort.YEAR), 20, 0).items
        assertEquals(
            listOf(2026, 2026, 2026, 2026, 2026, 2026, 2025, 2025),
            byYear.map { it.year },
        )
        // Equal years keep declaration order because the sort is stable.
        assertEquals(
            listOf("月落青崖", "夜航", "无声雨", "荔枝巷", "风停之前", "深海来信", "纸上城", "白鸟"),
            byYear.map { it.title },
        )
    }

    @Test
    fun `pagination keeps has more total and next offset consistent`() = runTest {
        val first = source.popular(limit = 3, offset = 0)
        assertEquals(3, first.items.size)
        assertTrue(first.hasMore)
        assertEquals(8, first.total)
        assertEquals(3, first.nextOffset)

        val second = source.popular(limit = 3, offset = 3)
        assertEquals(3, second.items.size)
        assertTrue(second.hasMore)
        assertEquals(8, second.total)
        assertEquals(6, second.nextOffset)

        val third = source.popular(limit = 3, offset = 6)
        assertEquals(2, third.items.size)
        assertFalse(third.hasMore)
        assertEquals(8, third.total)
        assertEquals(8, third.nextOffset)
        assertEquals(
            source.popular(limit = 20, offset = 0).items.map { it.id },
            (first.items + second.items + third.items).map { it.id },
        )

        val allChapters = source.chapters("demo-yamatsuki", offset = 0, limit = 100).items
        val chapterPage = source.chapters("demo-yamatsuki", offset = 2, limit = 5)
        assertEquals(5, chapterPage.items.size)
        assertTrue(chapterPage.hasMore)
        assertEquals(12, chapterPage.total)
        assertEquals(7, chapterPage.nextOffset)
        assertEquals(listOf("10", "9", "8", "7", "6"), chapterPage.items.map { it.number })

        val chapterTail = source.chapters("demo-yamatsuki", offset = 7, limit = 10)
        assertEquals(5, chapterTail.items.size)
        assertFalse(chapterTail.hasMore)
        assertEquals(12, chapterTail.total)
        assertEquals(12, chapterTail.nextOffset)
        assertEquals(
            allChapters.drop(2).map { it.id },
            (chapterPage.items + chapterTail.items).map { it.id },
        )
    }
}
