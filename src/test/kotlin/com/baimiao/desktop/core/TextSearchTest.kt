package com.baimiao.desktop.core

import com.baimiao.desktop.core.model.Chapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TextSearchTest {

    // ---- normalizeSelectedSearchQuery ----

    @Test
    fun `selected query trims surrounding whitespace`() {
        assertEquals("hello world", normalizeSelectedSearchQuery("  hello world \n\t"))
        assertEquals("夜航", normalizeSelectedSearchQuery("\u3000夜航\u3000"))
    }

    @Test
    fun `selected query collapses consecutive spaces tabs newlines and full-width spaces`() {
        assertEquals(
            "one two three four",
            normalizeSelectedSearchQuery("one \t\n two\u3000\u3000three\r\nfour"),
        )
        assertEquals("A B", normalizeSelectedSearchQuery("A\u3000B"))
    }

    @Test
    fun `selected query returns empty for blank selections`() {
        assertEquals("", normalizeSelectedSearchQuery(""))
        assertEquals("", normalizeSelectedSearchQuery("   \t\n\u3000  "))
    }

    @Test
    fun `selected query defaults to sixty UTF-16 units`() {
        val raw = "a".repeat(75)
        val normalized = normalizeSelectedSearchQuery(raw)
        assertEquals(60, normalized.length)
        assertEquals("a".repeat(60), normalized)
    }

    @Test
    fun `selected query truncation does not split a surrogate pair`() {
        // 59 'a' + emoji (2 UTF-16 units) = 61 units; cutting at 60 would split the pair.
        val raw = "a".repeat(59) + "\uD83D\uDE00"
        val normalized = normalizeSelectedSearchQuery(raw, maxLength = 60)
        assertEquals(59, normalized.length)
        assertEquals("a".repeat(59), normalized)
    }

    @Test
    fun `selected query keeps a full surrogate pair when the limit ends after it`() {
        val raw = "a".repeat(58) + "\uD83D\uDE00" + "b"
        val normalized = normalizeSelectedSearchQuery(raw, maxLength = 60)
        assertEquals(60, normalized.length)
        assertEquals("a".repeat(58) + "\uD83D\uDE00", normalized)
        assertTrue(normalized.endsWith("\uD83D\uDE00"))
    }

    @Test
    fun `selected query returns empty for non-positive max length`() {
        assertEquals("", normalizeSelectedSearchQuery("abc", maxLength = 0))
        assertEquals("", normalizeSelectedSearchQuery("abc", maxLength = -5))
    }

    @Test
    fun `selected query preserves case and punctuation`() {
        assertEquals(
            "Hello, World! — 白描：测试？",
            normalizeSelectedSearchQuery("  Hello,   World!  —\n白描：测试？ "),
        )
    }

    @Test
    fun `selected query keeps short custom max length`() {
        assertEquals("abcd", normalizeSelectedSearchQuery("abcdef", maxLength = 4))
        assertEquals("abc", normalizeSelectedSearchQuery("abc", maxLength = 10))
    }

    // ---- authorSearchQuery ----

    @Test
    fun `author query trims surrounding whitespace`() {
        assertEquals("猫腻", authorSearchQuery("  猫腻 \t"))
    }

    @Test
    fun `author query returns null for null or blank`() {
        assertNull(authorSearchQuery(null))
        assertNull(authorSearchQuery(""))
        assertNull(authorSearchQuery("   \t\n"))
    }

    @Test
    fun `author query keeps multi-author credits intact`() {
        assertEquals("A / B", authorSearchQuery("  A / B "))
        assertEquals("张三、李四", authorSearchQuery("张三、李四"))
        assertEquals("Alice, Bob; Carol", authorSearchQuery("Alice, Bob; Carol"))
        assertEquals("A  B", authorSearchQuery("A  B"))
    }

    @Test
    fun `author search object delegates to author query`() {
        assertEquals("某作者", AuthorSearch.query(" 某作者 "))
        assertNull(AuthorSearch.query("   "))
    }

    // ---- normalizeTagQuery ----

    @Test
    fun `tag query trims and strips a single leading hash`() {
        assertEquals("奇幻", normalizeTagQuery("  #奇幻  "))
        assertEquals("奇幻", normalizeTagQuery("# 奇幻"))
    }

    @Test
    fun `tag query strips all leading hashes like trimStart`() {
        assertEquals("奇幻", normalizeTagQuery("##奇幻"))
        assertEquals("奇幻", normalizeTagQuery("###  奇幻"))
    }

    @Test
    fun `tag query preserves internal hashes`() {
        assertEquals("奇幻#冒险", normalizeTagQuery(" #奇幻#冒险 "))
    }

    @Test
    fun `tag query returns null when nothing remains`() {
        assertNull(normalizeTagQuery(null))
        assertNull(normalizeTagQuery(""))
        assertNull(normalizeTagQuery("   "))
        assertNull(normalizeTagQuery("#"))
        assertNull(normalizeTagQuery("###   "))
    }

    // ---- chapter helpers ----

    @Test
    fun `chapter page count is at least one and clamps page size`() {
        assertEquals(1, chapterPageCount(0, 7))
        assertEquals(1, chapterPageCount(7, 7))
        assertEquals(2, chapterPageCount(8, 7))
        assertEquals(3, chapterPageCount(15, 7))
        // page sizes outside 5..20 are clamped before computing pages
        assertEquals(2, chapterPageCount(7, 2))
        assertEquals(1, chapterPageCount(20, 99))
    }

    @Test
    fun `chapter query matches display title title and number case-insensitively`() {
        val numbered = Chapter(
            sourceId = "mangadex",
            id = "c1",
            mangaId = "m1",
            title = "Night Voyage",
            number = "12",
            pageCount = 20,
        )
        assertTrue(chapterMatchesQuery(numbered, ""))
        assertTrue(chapterMatchesQuery(numbered, "   "))
        assertTrue(chapterMatchesQuery(numbered, "night"))
        assertTrue(chapterMatchesQuery(numbered, "VOYAGE"))
        assertTrue(chapterMatchesQuery(numbered, "12"))
        assertTrue(chapterMatchesQuery(numbered, "第 12 话"))
        assertFalse(chapterMatchesQuery(numbered, "13"))
        val extra = numbered.copy(id = "c2", title = "番外", number = null)
        assertTrue(chapterMatchesQuery(extra, "番外"))
        assertTrue(chapterMatchesQuery(extra, "番"))
        assertFalse(chapterMatchesQuery(extra, "12"))
    }
}
