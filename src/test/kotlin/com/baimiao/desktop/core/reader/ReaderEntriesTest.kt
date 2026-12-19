package com.baimiao.desktop.core.reader

import com.baimiao.desktop.core.model.Chapter
import com.baimiao.desktop.core.model.ComicPage
import com.baimiao.desktop.data.settings.ReaderMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderEntriesTest {
    private fun chapter(
        id: String,
        title: String = "Chapter $id",
        number: String? = null,
        pageCount: Int = 0,
    ): Chapter = Chapter(
        sourceId = "dongman",
        id = id,
        mangaId = "manga-1",
        title = title,
        number = number,
        pageCount = pageCount,
    )

    private fun comicPages(
        chapterId: String,
        count: Int,
        urlPrefix: String = "https://img.test/$chapterId",
    ): List<ComicPage> = (0 until count).map { index ->
        ComicPage(index = index, imageUrl = "$urlPrefix/$index.jpg")
    }

    private fun loaded(
        id: String,
        pageCount: Int,
        isLocal: Boolean = false,
        title: String = "Chapter $id",
        number: String? = null,
    ): LoadedChapter = LoadedChapter(
        chapter = chapter(id = id, title = title, number = number, pageCount = pageCount),
        pages = comicPages(id, pageCount),
        isLocal = isLocal,
    )

    private fun loadedWithUrls(
        id: String,
        urls: List<String>,
        isLocal: Boolean = false,
    ): LoadedChapter = LoadedChapter(
        chapter = chapter(id = id, pageCount = urls.size),
        pages = urls.mapIndexed { index, url -> ComicPage(index = index, imageUrl = url) },
        isLocal = isLocal,
    )

    private fun ids(sections: List<LoadedChapter>): List<String> = sections.map { it.chapter.id }

    // ---------------------------------------------------------------------
    // buildReaderEntries
    // ---------------------------------------------------------------------

    @Test
    fun `buildReaderEntries interleaves dividers before every section after the first`() {
        val a = loaded("a", 2, title = "启程", number = "1")
        val b = loaded("b", 1, title = "第2话 相遇", number = "2")
        val c = loaded("c", 3, title = "终章")

        val entries = buildReaderEntries(listOf(a, b, c))

        assertEquals("第 1 话 · 启程", a.chapter.displayTitle)
        assertEquals("第2话 相遇", b.chapter.displayTitle)

        val expected = listOf(
            PageEntry("a", 0, 0, 2, a.pages[0]),
            PageEntry("a", 0, 1, 2, a.pages[1]),
            DividerEntry(chapterId = "b", chapterIndex = 1, chapterTitle = "第2话 相遇"),
            PageEntry("b", 1, 0, 1, b.pages[0]),
            DividerEntry(chapterId = "c", chapterIndex = 2, chapterTitle = c.chapter.displayTitle),
            PageEntry("c", 2, 0, 3, c.pages[0]),
            PageEntry("c", 2, 1, 3, c.pages[1]),
            PageEntry("c", 2, 2, 3, c.pages[2]),
        )
        assertEquals(expected, entries)

        assertEquals(
            listOf(
                "page:a:0",
                "page:a:1",
                "divider:b",
                "page:b:0",
                "divider:c",
                "page:c:0",
                "page:c:1",
                "page:c:2",
            ),
            entries.map { it.key },
        )
        assertEquals(entries.size, entries.map { it.key }.toSet().size)
        assertEquals(
            listOf("a", "a", "b", "b", "c", "c", "c", "c"),
            entries.map { it.chapterId },
        )
    }

    @Test
    fun `buildReaderEntries skips empty sections without orphan dividers and keeps original chapter index`() {
        val emptyA = loaded("a", 0)
        val b = loaded("b", 2)
        val emptyC = loaded("c", 0)
        val d = loaded("d", 1)

        val entries = buildReaderEntries(listOf(emptyA, b, emptyC, d))

        val expected = listOf(
            PageEntry("b", 1, 0, 2, b.pages[0]),
            PageEntry("b", 1, 1, 2, b.pages[1]),
            DividerEntry(chapterId = "d", chapterIndex = 3, chapterTitle = d.chapter.displayTitle),
            PageEntry("d", 3, 0, 1, d.pages[0]),
        )
        assertEquals(expected, entries)
        assertEquals(
            listOf("page:b:0", "page:b:1", "divider:d", "page:d:0"),
            entries.map { it.key },
        )
        assertTrue(entries.none { it.chapterId == "a" || it.chapterId == "c" })
        assertEquals(entries.size, entries.map { it.key }.toSet().size)
    }

    @Test
    fun `buildReaderEntries handles empty input single section and duplicate chapter ids`() {
        assertEquals(emptyList<ReaderEntry>(), buildReaderEntries(emptyList()))
        assertEquals(emptyList<ReaderEntry>(), buildReaderEntries(listOf(loaded("a", 0), loaded("b", 0))))

        val single = loaded("solo", 2)
        val singleEntries = buildReaderEntries(listOf(single))
        assertEquals(
            listOf(
                PageEntry("solo", 0, 0, 2, single.pages[0]),
                PageEntry("solo", 0, 1, 2, single.pages[1]),
            ),
            singleEntries,
        )
        assertTrue(singleEntries.none { it is DividerEntry })

        // Repeated chapter ids are skipped after the first occurrence so keys stay unique.
        val duplicateEntries = buildReaderEntries(listOf(loaded("a", 1), loaded("a", 2), loaded("b", 1)))
        assertEquals(
            listOf("page:a:0", "divider:b", "page:b:0"),
            duplicateEntries.map { it.key },
        )
        assertEquals(duplicateEntries.size, duplicateEntries.map { it.key }.toSet().size)
    }

    // ---------------------------------------------------------------------
    // findSeekIndex / resolveSeekIndex
    // ---------------------------------------------------------------------

    @Test
    fun `findSeekIndex resolves pages by stable chapter id and page index`() {
        val entries = buildReaderEntries(listOf(loaded("a", 2), loaded("b", 1), loaded("c", 3)))

        assertEquals(0, findSeekIndex(entries, SeekTarget("a", 0)))
        assertEquals(1, findSeekIndex(entries, SeekTarget("a", 1)))
        // Divider for b sits at index 2; the page resolves past it.
        assertTrue(entries[2] is DividerEntry)
        assertEquals(3, findSeekIndex(entries, SeekTarget("b", 0)))
        assertEquals(5, findSeekIndex(entries, SeekTarget("c", 0)))
        assertEquals(7, findSeekIndex(entries, SeekTarget("c", 2)))

        assertEquals(3, resolveSeekIndex(entries, SeekTarget("b", 0)))
        assertEquals(7, resolveSeekIndex(entries, SeekTarget("c", 2)))

        assertEquals(-1, findSeekIndex(entries, SeekTarget("b", -1)))
        assertEquals(-1, findSeekIndex(entries, SeekTarget("b", 1)))
        assertEquals(-1, findSeekIndex(entries, SeekTarget("c", 3)))
        assertEquals(-1, findSeekIndex(entries, SeekTarget("missing", 0)))
        assertEquals(-1, resolveSeekIndex(entries, SeekTarget("a", 2)))
        assertEquals(-1, findSeekIndex(emptyList(), SeekTarget("a", 0)))
    }

    @Test
    fun `seek targets stop resolving after the chapter is trimmed or replaced`() {
        val before = buildReaderEntries(listOf(loaded("a", 2), loaded("b", 1), loaded("c", 3)))
        assertEquals(5, findSeekIndex(before, SeekTarget("c", 0)))

        val after = buildReaderEntries(listOf(loaded("b", 1), loaded("c", 3)))
        assertEquals(-1, findSeekIndex(after, SeekTarget("a", 0)))
        assertEquals(-1, findSeekIndex(after, SeekTarget("a", 1)))
        // c:0 moved from index 5 to index 2 in the rebuilt list; the target follows the identity.
        assertEquals(
            listOf("page:b:0", "divider:c", "page:c:0", "page:c:1", "page:c:2"),
            after.map { it.key },
        )
        assertEquals(2, findSeekIndex(after, SeekTarget("c", 0)))
        assertEquals(4, resolveSeekIndex(after, SeekTarget("c", 2)))
    }

    // ---------------------------------------------------------------------
    // trimLoadedSections
    // ---------------------------------------------------------------------

    @Test
    fun `trim keeps a short list unchanged and returns unknown current chapter unchanged`() {
        val a = loaded("a", 1)
        val b = loaded("b", 1)
        val c = loaded("c", 1)
        val three = listOf(a, b, c)
        assertEquals(three, trimLoadedSections(three, currentChapterId = "b", towardEnd = true))
        assertEquals(three, trimLoadedSections(three, currentChapterId = "b", towardEnd = false))

        val five = listOf("a", "b", "c", "d", "e").map { loaded(it, 1) }
        assertEquals(five, trimLoadedSections(five, currentChapterId = "zzz", towardEnd = true))
        assertEquals(five, trimLoadedSections(five, currentChapterId = "a", towardEnd = true, maxSections = 5))
        assertEquals(emptyList<LoadedChapter>(), trimLoadedSections(emptyList(), currentChapterId = "a", towardEnd = true))
    }

    @Test
    fun `trim toward end prefers current and following chapters`() {
        val five = listOf("a", "b", "c", "d", "e").map { loaded(it, 1) }

        // >=3 chapters follow a: keep a + next two.
        assertEquals(listOf("a", "b", "c"), ids(trimLoadedSections(five, "a", towardEnd = true)))
        assertEquals(listOf("b", "c", "d"), ids(trimLoadedSections(five, "b", towardEnd = true)))
        // Near the tail: keep the last three, which contain the current chapter.
        assertEquals(listOf("c", "d", "e"), ids(trimLoadedSections(five, "c", towardEnd = true)))
        assertEquals(listOf("c", "d", "e"), ids(trimLoadedSections(five, "d", towardEnd = true)))
        assertEquals(listOf("c", "d", "e"), ids(trimLoadedSections(five, "e", towardEnd = true)))

        val four = listOf("a", "b", "c", "d").map { loaded(it, 1) }
        assertEquals(listOf("a", "b", "c"), ids(trimLoadedSections(four, "a", towardEnd = true)))
        assertEquals(listOf("b", "c", "d"), ids(trimLoadedSections(four, "b", towardEnd = true)))
        assertEquals(listOf("b", "c", "d"), ids(trimLoadedSections(four, "c", towardEnd = true)))
        assertEquals(listOf("b", "c", "d"), ids(trimLoadedSections(four, "d", towardEnd = true)))
    }

    @Test
    fun `trim toward start is symmetric and prefers current and preceding chapters`() {
        val five = listOf("a", "b", "c", "d", "e").map { loaded(it, 1) }

        // Current inside the leading window: keep the first three.
        assertEquals(listOf("a", "b", "c"), ids(trimLoadedSections(five, "a", towardEnd = false)))
        assertEquals(listOf("a", "b", "c"), ids(trimLoadedSections(five, "b", towardEnd = false)))
        assertEquals(listOf("a", "b", "c"), ids(trimLoadedSections(five, "c", towardEnd = false)))
        // >=3 chapters precede d/e: keep previous two + current.
        assertEquals(listOf("b", "c", "d"), ids(trimLoadedSections(five, "d", towardEnd = false)))
        assertEquals(listOf("c", "d", "e"), ids(trimLoadedSections(five, "e", towardEnd = false)))

        val four = listOf("a", "b", "c", "d").map { loaded(it, 1) }
        assertEquals(listOf("a", "b", "c"), ids(trimLoadedSections(four, "a", towardEnd = false)))
        assertEquals(listOf("a", "b", "c"), ids(trimLoadedSections(four, "b", towardEnd = false)))
        assertEquals(listOf("a", "b", "c"), ids(trimLoadedSections(four, "c", towardEnd = false)))
        assertEquals(listOf("b", "c", "d"), ids(trimLoadedSections(four, "d", towardEnd = false)))
    }

    @Test
    fun `trim respects custom maxSections`() {
        val six = listOf("a", "b", "c", "d", "e", "f").map { loaded(it, 1) }

        assertEquals(listOf("a", "b"), ids(trimLoadedSections(six, "a", towardEnd = true, maxSections = 2)))
        assertEquals(listOf("b", "c"), ids(trimLoadedSections(six, "b", towardEnd = true, maxSections = 2)))
        assertEquals(listOf("e", "f"), ids(trimLoadedSections(six, "e", towardEnd = true, maxSections = 2)))
        assertEquals(listOf("e", "f"), ids(trimLoadedSections(six, "f", towardEnd = true, maxSections = 2)))

        assertEquals(listOf("a", "b"), ids(trimLoadedSections(six, "a", towardEnd = false, maxSections = 2)))
        assertEquals(listOf("a", "b"), ids(trimLoadedSections(six, "b", towardEnd = false, maxSections = 2)))
        assertEquals(listOf("d", "e"), ids(trimLoadedSections(six, "e", towardEnd = false, maxSections = 2)))
        assertEquals(listOf("e", "f"), ids(trimLoadedSections(six, "f", towardEnd = false, maxSections = 2)))

        // Non-positive section limits still keep exactly the current chapter.
        assertEquals(listOf("c"), ids(trimLoadedSections(six, "c", towardEnd = true, maxSections = 0)))
        assertEquals(listOf("c"), ids(trimLoadedSections(six, "c", towardEnd = false, maxSections = -2)))
    }

    @Test
    fun `trim drops whole sections when the page budget is exceeded`() {
        // Five chapters of 250 pages each: window of three is 750 pages, budget 600.
        val five = listOf("a", "b", "c", "d", "e").map { loaded(it, 250) }

        assertEquals(
            listOf("c", "d"),
            ids(trimLoadedSections(five, currentChapterId = "c", towardEnd = true)),
        )
        // Tie between c and e: towardEnd keeps current + following.
        assertEquals(
            listOf("d", "e"),
            ids(trimLoadedSections(five, currentChapterId = "d", towardEnd = true)),
        )
        assertEquals(
            listOf("d", "e"),
            ids(trimLoadedSections(five, currentChapterId = "e", towardEnd = true)),
        )
        // Symmetric toward start: tie keeps preceding + current.
        assertEquals(
            listOf("a", "b"),
            ids(trimLoadedSections(five, currentChapterId = "b", towardEnd = false)),
        )
        assertEquals(
            listOf("b", "c"),
            ids(trimLoadedSections(five, currentChapterId = "c", towardEnd = false)),
        )
        assertEquals(
            listOf("a", "b"),
            ids(trimLoadedSections(five, currentChapterId = "a", towardEnd = false)),
        )
    }

    @Test
    fun `trim tie breaking keeps the preferred reading direction when only one side fits`() {
        // a=100, b=300 (current), c=100, budget 400: dropping either side fits exactly.
        val three = listOf(loaded("a", 100), loaded("b", 300), loaded("c", 100))

        val forward = trimLoadedSections(three, currentChapterId = "b", towardEnd = true, maxPages = 400)
        assertEquals(listOf("b", "c"), ids(forward))
        assertEquals(400, forward.sumOf { it.pages.size })

        val backward = trimLoadedSections(three, currentChapterId = "b", towardEnd = false, maxPages = 400)
        assertEquals(listOf("a", "b"), ids(backward))
        assertEquals(400, backward.sumOf { it.pages.size })
    }

    @Test
    fun `trim removes pages from the end farther from the current chapter`() {
        // Six chapters of 150 pages, maxSections=5, current c: initial window [b, c, d, e, f]
        // (750 pages). c is one step from b and three steps from f, so f must go first.
        val six = listOf("a", "b", "c", "d", "e", "f").map { loaded(it, 150) }
        val trimmed = trimLoadedSections(
            sections = six,
            currentChapterId = "c",
            towardEnd = true,
            maxSections = 5,
            maxPages = 600,
        )
        assertEquals(listOf("b", "c", "d", "e"), ids(trimmed))
        assertEquals(600, trimmed.sumOf { it.pages.size })
    }

    @Test
    fun `trim never truncates or drops the current chapter even beyond the page budget`() {
        val alone = loaded("big", 1000)
        assertEquals(listOf(alone), trimLoadedSections(listOf(alone), "big", towardEnd = true, maxPages = 600))
        assertEquals(listOf(alone), trimLoadedSections(listOf(alone), "big", towardEnd = false, maxPages = 600))

        val two = listOf(loaded("a", 100), loaded("big", 900))
        val twoTrimmed = trimLoadedSections(two, currentChapterId = "big", towardEnd = true, maxPages = 600)
        assertEquals(listOf("big"), ids(twoTrimmed))
        assertEquals(900, twoTrimmed.single().pages.size)

        val three = listOf(loaded("a", 50), loaded("big", 700), loaded("c", 50))
        listOf(true, false).forEach { towardEnd ->
            val trimmed = trimLoadedSections(three, currentChapterId = "big", towardEnd = towardEnd, maxPages = 600)
            assertEquals("towardEnd=$towardEnd", listOf("big"), ids(trimmed))
            assertEquals(700, trimmed.single().pages.size)
        }

        val four = listOf(loaded("a", 10), loaded("big", 1000), loaded("c", 10), loaded("d", 10))
        val fourTrimmed = trimLoadedSections(four, currentChapterId = "big", towardEnd = true, maxPages = 600)
        assertEquals(listOf("big"), ids(fourTrimmed))
        assertEquals(1000, fourTrimmed.single().pages.size)

        // A non-positive budget still leaves exactly the intact current chapter.
        val zeroBudget = trimLoadedSections(four, currentChapterId = "big", towardEnd = false, maxPages = 0)
        assertEquals(listOf("big"), ids(zeroBudget))
        assertEquals(1000, zeroBudget.single().pages.size)
    }

    @Test
    fun `trim invariants hold across currents and directions`() {
        val pageCounts = listOf(120, 300, 80, 450, 40, 260, 90)
        val sections = pageCounts.mapIndexed { index, count -> loaded("s$index", count) }
        val inputIds = ids(sections)
        val maxSections = 3
        val maxPages = 600

        for (towardEnd in listOf(true, false)) {
            for ((index, total) in pageCounts.withIndex()) {
                val current = "s$index"
                val result = trimLoadedSections(
                    sections = sections,
                    currentChapterId = current,
                    towardEnd = towardEnd,
                    maxSections = maxSections,
                    maxPages = maxPages,
                )
                val resultIds = ids(result)
                val message = "towardEnd=$towardEnd current=$current result=$resultIds"

                assertTrue("$message must not be empty", result.isNotEmpty())
                assertTrue("$message size <= $maxSections", result.size <= maxSections)
                assertTrue("$message contains current", resultIds.contains(current))
                assertEquals("$message has no duplicates", resultIds.size, resultIds.toSet().size)
                assertEquals("$message keeps original order", resultIds.sortedBy { inputIds.indexOf(it) }, resultIds)

                val start = inputIds.indexOf(resultIds.first())
                assertEquals(
                    "$message must be a contiguous slice of the input",
                    inputIds.subList(start, start + resultIds.size),
                    resultIds,
                )
                if (result.size > 1) {
                    val totalPages = result.sumOf { it.pages.size }
                    assertTrue("$message pages=$totalPages exceed $maxPages", totalPages <= maxPages)
                }
                if (total > maxPages) {
                    // The oversized current chapter itself is kept in full.
                    assertEquals("$message current pages intact", total, result.first { it.chapter.id == current }.pages.size)
                }
            }
        }
    }

    @Test
    fun `trimmed entries rebuild with the same stable keys in new positions`() {
        val sections = listOf(loaded("a", 2), loaded("b", 3), loaded("c", 2))
        val fullEntries = buildReaderEntries(sections)
        val beforeIndex = findSeekIndex(fullEntries, SeekTarget("c", 1))
        assertEquals(8, beforeIndex)

        val trimmedSections = trimLoadedSections(sections, currentChapterId = "c", towardEnd = true)
        assertEquals(listOf("a", "b", "c"), ids(trimmedSections))
        val trimmedEntries = buildReaderEntries(trimmedSections)
        val afterIndex = findSeekIndex(trimmedEntries, SeekTarget("c", 1))
        assertEquals(beforeIndex, afterIndex)

        val removed = trimLoadedSections(
            sections = sections + loaded("d", 1) + loaded("e", 1),
            currentChapterId = "e",
            towardEnd = true,
        )
        assertEquals(listOf("c", "d", "e"), ids(removed))
        val rebuilt = buildReaderEntries(removed)
        assertEquals(listOf("page:c:0", "page:c:1", "divider:d", "page:d:0", "divider:e", "page:e:0"), rebuilt.map { it.key })
        assertEquals(-1, findSeekIndex(rebuilt, SeekTarget("a", 0)))
        assertEquals(1, findSeekIndex(rebuilt, SeekTarget("c", 1)))
    }

    // ---------------------------------------------------------------------
    // Prefetching
    // ---------------------------------------------------------------------

    @Test
    fun `vertical prefetch returns remote urls from the manifest in order without duplicates`() {
        val next = loadedWithUrls(
            id = "next",
            urls = listOf(
                "",
                "   ",
                "file:///tmp/local-0.png",
                "FILE:///tmp/local-1.png",
                "https://cdn.test/0.jpg",
                "https://cdn.test/1.jpg",
                "https://cdn.test/0.jpg",
                "https://cdn.test/2.jpg",
                "https://cdn.test/3.jpg",
            ),
        )

        assertEquals(
            listOf("https://cdn.test/0.jpg", "https://cdn.test/1.jpg"),
            nextChapterPrefetchUrls(ReaderMode.VERTICAL, next),
        )
        assertEquals(
            listOf("https://cdn.test/0.jpg", "https://cdn.test/1.jpg", "https://cdn.test/2.jpg"),
            nextChapterPrefetchUrls(ReaderMode.VERTICAL, next, maxPages = 3),
        )
        assertEquals(
            listOf(
                "https://cdn.test/0.jpg",
                "https://cdn.test/1.jpg",
                "https://cdn.test/2.jpg",
                "https://cdn.test/3.jpg",
            ),
            nextChapterPrefetchUrls(ReaderMode.VERTICAL, next, maxPages = 10),
        )
        assertEquals(emptyList<String>(), nextChapterPrefetchUrls(ReaderMode.VERTICAL, next, maxPages = 0))
        assertEquals(emptyList<String>(), nextChapterPrefetchUrls(ReaderMode.VERTICAL, next, maxPages = -3))
    }

    @Test
    fun `vertical prefetch is empty for paged mode local chapters or no remote urls`() {
        val remote = loadedWithUrls("remote", listOf("https://cdn.test/0.jpg", "https://cdn.test/1.jpg"))

        assertEquals(emptyList<String>(), nextChapterPrefetchUrls(ReaderMode.PAGED, remote))
        assertEquals(
            emptyList<String>(),
            nextChapterPrefetchUrls(ReaderMode.PAGED, remote.copy(isLocal = false), maxPages = 2),
        )

        val local = loadedWithUrls("local", listOf("https://cdn.test/0.jpg", "https://cdn.test/1.jpg"), isLocal = true)
        assertEquals(emptyList<String>(), nextChapterPrefetchUrls(ReaderMode.VERTICAL, local))

        val onlyLocalFiles = loadedWithUrls("files", listOf("file:///a.png", "file:///b.png", ""))
        assertEquals(emptyList<String>(), nextChapterPrefetchUrls(ReaderMode.VERTICAL, onlyLocalFiles))

        assertEquals(emptyList<String>(), nextChapterPrefetchUrls(ReaderMode.VERTICAL, loaded("empty", 0)))
    }

    @Test
    fun `loaded chapter defaults to remote and vertical prefetch works with default flags`() {
        val next = loadedWithUrls("next", listOf("https://cdn.test/0.jpg", "https://cdn.test/1.jpg"))
        assertFalse(next.isLocal)
        assertEquals(
            listOf("https://cdn.test/0.jpg", "https://cdn.test/1.jpg"),
            nextChapterPrefetchUrls(ReaderMode.VERTICAL, next),
        )
    }

    @Test
    fun `horizontal preload clamps preload count and caps by max pages`() {
        val next = loadedWithUrls(
            id = "next",
            urls = listOf(
                "",
                "file:///x.png",
                "https://cdn.test/0.jpg",
                "https://cdn.test/1.jpg",
                "https://cdn.test/0.jpg",
                "https://cdn.test/2.jpg",
                "https://cdn.test/3.jpg",
                "https://cdn.test/4.jpg",
            ),
        )

        assertEquals(
            listOf("https://cdn.test/0.jpg", "https://cdn.test/1.jpg"),
            horizontalPreloadUrls(next, preloadPages = 2),
        )
        assertEquals(
            listOf("https://cdn.test/0.jpg", "https://cdn.test/1.jpg", "https://cdn.test/2.jpg"),
            horizontalPreloadUrls(next, preloadPages = 3),
        )
        assertEquals(
            listOf(
                "https://cdn.test/0.jpg",
                "https://cdn.test/1.jpg",
                "https://cdn.test/2.jpg",
                "https://cdn.test/3.jpg",
            ),
            horizontalPreloadUrls(next, preloadPages = 4),
        )
        // preloadPages is clamped to 0..4 before applying maxPages.
        assertEquals(
            listOf("https://cdn.test/0.jpg", "https://cdn.test/1.jpg", "https://cdn.test/2.jpg", "https://cdn.test/3.jpg"),
            horizontalPreloadUrls(next, preloadPages = 99),
        )
        assertEquals(emptyList<String>(), horizontalPreloadUrls(next, preloadPages = 0))
        assertEquals(emptyList<String>(), horizontalPreloadUrls(next, preloadPages = -5))

        assertEquals(
            listOf("https://cdn.test/0.jpg", "https://cdn.test/1.jpg"),
            horizontalPreloadUrls(next, preloadPages = 4, maxPages = 2),
        )
        assertEquals(
            listOf("https://cdn.test/0.jpg"),
            horizontalPreloadUrls(next, preloadPages = 1, maxPages = 10),
        )
        assertEquals(emptyList<String>(), horizontalPreloadUrls(next, preloadPages = 4, maxPages = 0))
        assertEquals(emptyList<String>(), horizontalPreloadUrls(next, preloadPages = 4, maxPages = -1))
        assertEquals(
            listOf("https://cdn.test/0.jpg", "https://cdn.test/1.jpg", "https://cdn.test/2.jpg", "https://cdn.test/3.jpg"),
            horizontalPreloadUrls(next, preloadPages = 4, maxPages = 10),
        )
    }

    @Test
    fun `horizontal preload is empty for missing local or non-remote chapters`() {
        val remote = loadedWithUrls("remote", listOf("https://cdn.test/0.jpg", "https://cdn.test/1.jpg"))
        assertEquals(emptyList<String>(), horizontalPreloadUrls(null, preloadPages = 2))
        assertEquals(emptyList<String>(), horizontalPreloadUrls(remote.copy(isLocal = true), preloadPages = 2))
        assertEquals(
            emptyList<String>(),
            horizontalPreloadUrls(loadedWithUrls("localonly", listOf("file:///a.png", "", " ")), preloadPages = 2),
        )
        assertEquals(emptyList<String>(), horizontalPreloadUrls(loaded("empty", 0), preloadPages = 2))
    }

    // ---------------------------------------------------------------------
    // shouldPreloadNextVertical
    // ---------------------------------------------------------------------

    @Test
    fun `vertical prefetch trigger ignores dividers and triggers near the end of the last chapter`() {
        // 0..2: A pages, 3: divider B, 4..8: B pages (last loaded chapter).
        val entries = buildReaderEntries(listOf(loaded("a", 3), loaded("b", 5)))
        assertEquals(0, findSeekIndex(entries, SeekTarget("a", 0)))
        assertEquals(4, findSeekIndex(entries, SeekTarget("b", 0)))
        assertEquals(8, findSeekIndex(entries, SeekTarget("b", 4)))

        assertTrue(entries[3] is DividerEntry)
        assertEquals(9, entries.size)

        assertFalse(shouldPreloadNextVertical(emptyList(), lastVisibleIndex = 0))
        assertFalse(shouldPreloadNextVertical(entries, lastVisibleIndex = -1))
        assertFalse(shouldPreloadNextVertical(entries, lastVisibleIndex = -100))

        // Earlier loaded chapter never triggers, even on its last page.
        assertFalse(shouldPreloadNextVertical(entries, lastVisibleIndex = 0))
        assertFalse(shouldPreloadNextVertical(entries, lastVisibleIndex = 2))

        // The divider of the last loaded chapter counts as reaching its tail.
        assertTrue(shouldPreloadNextVertical(entries, lastVisibleIndex = 3))

        // Last chapter pages: remaining page steps must be <= threshold (default 2).
        assertFalse(shouldPreloadNextVertical(entries, lastVisibleIndex = 4)) // B0: 4 steps left
        assertFalse(shouldPreloadNextVertical(entries, lastVisibleIndex = 5)) // B1: 3 steps left
        assertTrue(shouldPreloadNextVertical(entries, lastVisibleIndex = 6)) // B2: 2 steps left
        assertTrue(shouldPreloadNextVertical(entries, lastVisibleIndex = 7)) // B3: 1 step left
        assertTrue(shouldPreloadNextVertical(entries, lastVisibleIndex = 8)) // B4: last page
        assertTrue(shouldPreloadNextVertical(entries, lastVisibleIndex = 999)) // clamps to the end
    }

    @Test
    fun `vertical prefetch trigger honors custom thresholds for last chapter pages`() {
        val entries = buildReaderEntries(listOf(loaded("a", 3), loaded("b", 5)))

        assertFalse(shouldPreloadNextVertical(entries, lastVisibleIndex = 6, threshold = 0))
        assertFalse(shouldPreloadNextVertical(entries, lastVisibleIndex = 7, threshold = 0))
        assertTrue(shouldPreloadNextVertical(entries, lastVisibleIndex = 8, threshold = 0))
        // Divider visibility still triggers at the tail regardless of threshold.
        assertTrue(shouldPreloadNextVertical(entries, lastVisibleIndex = 3, threshold = 0))

        assertFalse(shouldPreloadNextVertical(entries, lastVisibleIndex = 6, threshold = 1))
        assertTrue(shouldPreloadNextVertical(entries, lastVisibleIndex = 7, threshold = 1))
        assertTrue(shouldPreloadNextVertical(entries, lastVisibleIndex = 8, threshold = 1))

        assertTrue(shouldPreloadNextVertical(entries, lastVisibleIndex = 4, threshold = 4))
        assertTrue(shouldPreloadNextVertical(entries, lastVisibleIndex = 5, threshold = 4))

        assertFalse(shouldPreloadNextVertical(entries, lastVisibleIndex = 8, threshold = -1))
    }

    @Test
    fun `vertical prefetch trigger only fires for the last loaded chapter and its divider`() {
        // 0: A0, 1: divider B, 2: B0, 3: divider C, 4..8: C0..C4.
        val entries = buildReaderEntries(listOf(loaded("a", 1), loaded("b", 1), loaded("c", 5)))
        assertEquals(
            listOf(
                "page:a:0",
                "divider:b",
                "page:b:0",
                "divider:c",
                "page:c:0",
                "page:c:1",
                "page:c:2",
                "page:c:3",
                "page:c:4",
            ),
            entries.map { it.key },
        )

        assertFalse(shouldPreloadNextVertical(entries, lastVisibleIndex = 0))
        // Divider b and page b:0 are close to b's own end, but b is not the last loaded chapter.
        assertTrue(entries[1] is DividerEntry)
        assertFalse(shouldPreloadNextVertical(entries, lastVisibleIndex = 1))
        assertFalse(shouldPreloadNextVertical(entries, lastVisibleIndex = 2))
        // Divider of the last loaded chapter triggers.
        assertTrue(entries[3] is DividerEntry)
        assertTrue(shouldPreloadNextVertical(entries, lastVisibleIndex = 3))
        // C pages: C0 has 4 steps left, C1 3, C2 2 -> triggers from C2 on.
        assertFalse(shouldPreloadNextVertical(entries, lastVisibleIndex = 4))
        assertFalse(shouldPreloadNextVertical(entries, lastVisibleIndex = 5))
        assertTrue(shouldPreloadNextVertical(entries, lastVisibleIndex = 6))
        assertTrue(shouldPreloadNextVertical(entries, lastVisibleIndex = 7))
        assertTrue(shouldPreloadNextVertical(entries, lastVisibleIndex = 8))
    }

    @Test
    fun `vertical prefetch trigger handles dividers without pages and empty entries`() {
        val page = ComicPage(index = 0, imageUrl = "https://img.test/a/0.jpg")

        // A malformed list whose trailing divider has no pages: that chapter is not loaded with pages.
        val orphanDividerEntries = listOf(
            PageEntry(chapterId = "a", chapterIndex = 0, pageIndex = 0, pageCount = 1, page = page),
            DividerEntry(chapterId = "b", chapterIndex = 1, chapterTitle = "B"),
        )
        assertFalse(shouldPreloadNextVertical(orphanDividerEntries, lastVisibleIndex = 1))
        // The last page entry still belongs to the last chapter that actually has pages (a).
        assertTrue(shouldPreloadNextVertical(orphanDividerEntries, lastVisibleIndex = 0))

        val dividersOnly = listOf(
            DividerEntry(chapterId = "a", chapterIndex = 0, chapterTitle = "A"),
            DividerEntry(chapterId = "b", chapterIndex = 1, chapterTitle = "B"),
        )
        assertFalse(shouldPreloadNextVertical(dividersOnly, lastVisibleIndex = 0))
        assertFalse(shouldPreloadNextVertical(dividersOnly, lastVisibleIndex = 1))
    }

    // ---------------------------------------------------------------------
    // restoreVerticalPosition
    // ---------------------------------------------------------------------

    @Test
    fun `restoreVerticalPosition resolves the saved page by stable identity`() {
        // 0..2: A0..A2, 3: divider B, 4..7: B0..B3, 8: divider C, 9..10: C0..C1.
        val entries = buildReaderEntries(listOf(loaded("a", 3), loaded("b", 4), loaded("c", 2)))
        assertEquals(11, entries.size)
        assertEquals(
            listOf(
                "page:a:0",
                "page:a:1",
                "page:a:2",
                "divider:b",
                "page:b:0",
                "page:b:1",
                "page:b:2",
                "page:b:3",
                "divider:c",
                "page:c:0",
                "page:c:1",
            ),
            entries.map { it.key },
        )

        assertEquals(0, restoreVerticalPosition("a", 0, 0, entries))
        assertEquals(4, restoreVerticalPosition("b", 0, 40, entries))
        assertEquals(6, restoreVerticalPosition("b", 2, 40, entries))
        assertEquals(10, restoreVerticalPosition("c", 1, 999, entries))
        // The saved offset does not affect the index lookup, including a negative one.
        assertEquals(5, restoreVerticalPosition("b", 1, -50, entries))
        assertEquals(6, restoreVerticalPosition("b", 2, 0, entries))

        assertNull(restoreVerticalPosition("b", 4, 0, entries))
        assertNull(restoreVerticalPosition("b", -1, 0, entries))
        assertNull(restoreVerticalPosition("missing", 0, 0, entries))
        assertNull(restoreVerticalPosition("", 0, 0, entries))
        assertNull(restoreVerticalPosition("a", 0, 0, emptyList()))
    }

    @Test
    fun `restoreVerticalPosition follows the page into its new index after trimming`() {
        val fullEntries = buildReaderEntries(listOf(loaded("a", 3), loaded("b", 4), loaded("c", 2)))
        val trimmedEntries = buildReaderEntries(listOf(loaded("b", 4), loaded("c", 2)))

        assertEquals(
            listOf(
                "page:b:0",
                "page:b:1",
                "page:b:2",
                "page:b:3",
                "divider:c",
                "page:c:0",
                "page:c:1",
            ),
            trimmedEntries.map { it.key },
        )

        // b:2 was index 6 in the full list; after a is trimmed it must resolve to index 2, not 6.
        assertEquals(6, restoreVerticalPosition("b", 2, 40, fullEntries))
        assertEquals(2, restoreVerticalPosition("b", 2, 40, trimmedEntries))
        // Index 6 in the trimmed list is a different entry (c:1), proving the lookup is stable.
        assertEquals("page:c:1", trimmedEntries[6].key)

        assertEquals(5, restoreVerticalPosition("c", 0, 0, trimmedEntries))
        assertEquals(6, restoreVerticalPosition("c", 1, 0, trimmedEntries))
        // The trimmed chapter no longer resolves.
        assertNull(restoreVerticalPosition("a", 0, 0, trimmedEntries))
        assertNull(restoreVerticalPosition("a", 2, 0, trimmedEntries))
    }

    // ---------------------------------------------------------------------
    // shouldPreloadPreviousVertical
    // ---------------------------------------------------------------------

    @Test
    fun `vertical previous prefetch triggers only near the start of the first loaded chapter`() {
        // 0..2: A0..A2, 3: divider B, 4..8: B0..B4.
        val entries = buildReaderEntries(listOf(loaded("a", 3), loaded("b", 5)))
        assertEquals(9, entries.size)
        assertTrue(entries[0] is PageEntry)
        assertTrue(entries[3] is DividerEntry)

        assertFalse(shouldPreloadPreviousVertical(emptyList(), firstVisibleIndex = 0))
        assertFalse(shouldPreloadPreviousVertical(entries, firstVisibleIndex = -1))
        assertFalse(shouldPreloadPreviousVertical(entries, firstVisibleIndex = -100))

        // First loaded chapter is A; its first two pages are within threshold = 1 page step.
        assertTrue(shouldPreloadPreviousVertical(entries, firstVisibleIndex = 0))
        assertTrue(shouldPreloadPreviousVertical(entries, firstVisibleIndex = 1))
        assertFalse(shouldPreloadPreviousVertical(entries, firstVisibleIndex = 2))
        // Divider before B and any B page never trigger loading before A.
        assertFalse(shouldPreloadPreviousVertical(entries, firstVisibleIndex = 3))
        for (index in 4..8) {
            assertFalse("index=$index", shouldPreloadPreviousVertical(entries, firstVisibleIndex = index))
        }
        // Out of range clamps to the last entry (a B page) -> false.
        assertFalse(shouldPreloadPreviousVertical(entries, firstVisibleIndex = 999))
    }

    @Test
    fun `vertical previous prefetch honors thresholds and clamps past the end of a single chapter`() {
        val entries = buildReaderEntries(listOf(loaded("a", 3)))
        assertTrue(entries[0] is PageEntry)

        assertTrue(shouldPreloadPreviousVertical(entries, firstVisibleIndex = 0, threshold = 0))
        assertFalse(shouldPreloadPreviousVertical(entries, firstVisibleIndex = 1, threshold = 0))
        assertTrue(shouldPreloadPreviousVertical(entries, firstVisibleIndex = 1, threshold = 1))
        assertFalse(shouldPreloadPreviousVertical(entries, firstVisibleIndex = 2, threshold = 1))
        assertTrue(shouldPreloadPreviousVertical(entries, firstVisibleIndex = 2, threshold = 2))
        assertFalse(shouldPreloadPreviousVertical(entries, firstVisibleIndex = 2, threshold = -1))
        // Past the end clamps to the last entry (A2), whose distance from the chapter start is 2.
        assertFalse(shouldPreloadPreviousVertical(entries, firstVisibleIndex = 999))
        assertTrue(shouldPreloadPreviousVertical(entries, firstVisibleIndex = 999, threshold = 2))
    }

    @Test
    fun `vertical previous prefetch treats only a leading divider of the first chapter as a trigger`() {
        // buildReaderEntries never puts a divider before the first loaded chapter: divider B sits
        // after A and belongs to B, so it must not trigger loading the chapter before A.
        val entries = buildReaderEntries(listOf(loaded("a", 2), loaded("b", 2)))
        assertEquals(
            listOf("page:a:0", "page:a:1", "divider:b", "page:b:0", "page:b:1"),
            entries.map { it.key },
        )
        assertTrue(shouldPreloadPreviousVertical(entries, firstVisibleIndex = 0))
        assertTrue(shouldPreloadPreviousVertical(entries, firstVisibleIndex = 1))
        assertFalse(shouldPreloadPreviousVertical(entries, firstVisibleIndex = 2)) // divider B
        assertFalse(shouldPreloadPreviousVertical(entries, firstVisibleIndex = 3)) // B0
        assertFalse(shouldPreloadPreviousVertical(entries, firstVisibleIndex = 4)) // B1

        // A handcrafted leading divider whose chapterId equals the first loaded chapter sits
        // directly before that chapter's pages and therefore counts as reaching its start.
        val a = loaded("a", 2)
        val b = loaded("b", 1)
        val handcrafted = listOf(
            DividerEntry(chapterId = "a", chapterIndex = 0, chapterTitle = "A"),
            PageEntry("a", 0, 0, 2, a.pages[0]),
            PageEntry("a", 0, 1, 2, a.pages[1]),
            DividerEntry(chapterId = "b", chapterIndex = 1, chapterTitle = "B"),
            PageEntry("b", 1, 0, 1, b.pages[0]),
        )
        assertTrue(shouldPreloadPreviousVertical(handcrafted, firstVisibleIndex = 0))
        assertTrue(shouldPreloadPreviousVertical(handcrafted, firstVisibleIndex = 0, threshold = -1))
        assertTrue(shouldPreloadPreviousVertical(handcrafted, firstVisibleIndex = 1))
        // A1 is one page step from A0, within the default threshold = 1; threshold = 0 excludes it.
        assertTrue(shouldPreloadPreviousVertical(handcrafted, firstVisibleIndex = 2))
        assertFalse(shouldPreloadPreviousVertical(handcrafted, firstVisibleIndex = 2, threshold = 0))
        assertFalse(shouldPreloadPreviousVertical(handcrafted, firstVisibleIndex = 3)) // divider B
        assertFalse(shouldPreloadPreviousVertical(handcrafted, firstVisibleIndex = 4))

        val dividersOnly = listOf(
            DividerEntry(chapterId = "a", chapterIndex = 0, chapterTitle = "A"),
            DividerEntry(chapterId = "b", chapterIndex = 1, chapterTitle = "B"),
        )
        assertFalse(shouldPreloadPreviousVertical(dividersOnly, firstVisibleIndex = 0))
        assertFalse(shouldPreloadPreviousVertical(dividersOnly, firstVisibleIndex = 1))
    }

    @Test
    fun `vertical previous prefetch after prepending tracks the new first loaded chapter by key`() {
        // Prepending P rebuilds entries as [P pages, divider A, A pages]; keys stay stable so the
        // LazyColumn keeps its visible page, and the trigger now guards the start of P.
        val entries = buildReaderEntries(listOf(loaded("p", 2), loaded("a", 3)))
        assertEquals(
            listOf("page:p:0", "page:p:1", "divider:a", "page:a:0", "page:a:1", "page:a:2"),
            entries.map { it.key },
        )
        assertTrue(shouldPreloadPreviousVertical(entries, firstVisibleIndex = 0))
        assertTrue(shouldPreloadPreviousVertical(entries, firstVisibleIndex = 1))
        assertFalse(shouldPreloadPreviousVertical(entries, firstVisibleIndex = 2)) // divider A
        assertFalse(shouldPreloadPreviousVertical(entries, firstVisibleIndex = 3)) // A0
        assertFalse(shouldPreloadPreviousVertical(entries, firstVisibleIndex = 5)) // A2
        assertFalse(shouldPreloadPreviousVertical(entries, firstVisibleIndex = 99))
    }
}
