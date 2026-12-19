package com.baimiao.desktop.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChapterOrderingTest {
    private fun chapter(id: String, number: String?, volume: String? = null, lang: String = "zh", pages: Int = 10, publishedAt: Long? = null) =
        Chapter(
            sourceId = "mangadex",
            id = id,
            mangaId = "m1",
            title = "t-$id",
            number = number,
            volume = volume,
            language = lang,
            pageCount = pages,
            publishedAt = publishedAt,
        )

    @Test
    fun `dedupe prefers simplified chinese then pages then newest`() {
        val deduped = ChapterOrdering.dedupe(
            listOf(
                chapter("tw", "1", lang = "zh-hk", pages = 20, publishedAt = 300),
                chapter("en", "1", lang = "en", pages = 99, publishedAt = 500),
                chapter("cn-old", "1", lang = "zh", pages = 20, publishedAt = 100),
                chapter("cn-new", "1", lang = "zh", pages = 20, publishedAt = 200),
            ),
        )
        assertEquals(listOf("cn-new"), deduped.map { it.id })
    }

    @Test
    fun `sort handles decimal numbers, volumes and trailing unnumbered extras in both directions`() {
        val list = listOf(
            chapter("extra-late", null, publishedAt = 300),
            chapter("ch10", "10", publishedAt = 10),
            chapter("ch2", "2", publishedAt = 10),
            chapter("ch57-2", "57.2", volume = "10", publishedAt = 20),
            chapter("ch57-1", "57.1", volume = "10", publishedAt = 10),
            chapter("extra-early", null, publishedAt = 100),
        )
        assertEquals(listOf("ch2", "ch10", "ch57-1", "ch57-2", "extra-early", "extra-late"), ChapterOrdering.sorted(list, false).map { it.id })
        assertEquals(listOf("ch57-2", "ch57-1", "ch10", "ch2", "extra-late", "extra-early"), ChapterOrdering.sorted(list, true).map { it.id })
    }

    @Test
    fun `display title avoids duplicated chapter number and falls back to untitled`() {
        assertEquals("第 12 话 · 夜航", chapter("a", "12").copy(title = "夜航").displayTitle)
        assertEquals("第12话 夜航", chapter("b", "12").copy(title = "第12话 夜航").displayTitle)
        assertEquals("第 12 话", chapter("c", "12").copy(title = " ").displayTitle)
        assertEquals("番外", chapter("d", null).copy(title = "番外").displayTitle)
        assertEquals("无标题章节", chapter("e", null).copy(title = " ").displayTitle)
    }

    @Test
    fun `paging slices total hasMore and next offset from actual slice`() {
        val all = (1..5).toList()
        val first = Paging.slice(all, offset = 0, limit = 2)
        assertEquals(listOf(1, 2), first.items)
        assertEquals(5, first.total)
        assertTrue(first.hasMore)
        assertEquals(2, first.nextOffset)
        val last = Paging.slice(all, offset = 4, limit = 2)
        assertEquals(listOf(5), last.items)
        assertFalse(last.hasMore)
        assertEquals(5, last.nextOffset)
        val beyond = Paging.slice(all, offset = 9, limit = 2)
        assertTrue(beyond.items.isEmpty())
        assertFalse(beyond.hasMore)
    }

    @Test
    fun `filtered paging counts only consumed raw slice`() {
        // Server returned page [3, 4] for offset 2; item 3 is filtered out client-side.
        val rawPage = listOf(3, 4)
        val page = Paging.sliceFiltered(requestedOffset = 2, requestedLimit = 2, rawPageItems = rawPage, rawTotal = 10) { it % 2 == 0 }
        assertEquals(listOf(4), page.items)
        assertEquals(10, page.total)
        assertTrue(page.hasMore)
        assertEquals(4, page.nextOffset)
    }
}
