package com.baimiao.desktop.core.reader

import com.baimiao.desktop.core.model.Chapter
import com.baimiao.desktop.core.model.ComicPage
import com.baimiao.desktop.data.settings.ReaderMode

const val READER_MAX_LOADED_SECTIONS = 3
const val READER_MAX_LOADED_PAGES = 600
const val READER_NEXT_CHAPTER_PREFETCH_PAGES = 2
const val READER_HORIZONTAL_MAX_PRELOAD_PAGES = 4

/** A chapter whose page manifest has been loaded (from the network or from local downloads). */
data class LoadedChapter(
    val chapter: Chapter,
    val pages: List<ComicPage>,
    val isLocal: Boolean = false,
)

/**
 * One row of the vertical reader list. Keys are stable identities:
 * `page:<chapterId>:<pageIndex>` and `divider:<chapterId>`.
 */
sealed interface ReaderEntry {
    val key: String
    val chapterId: String
}

data class PageEntry(
    override val chapterId: String,
    val chapterIndex: Int,
    val pageIndex: Int,
    val pageCount: Int,
    val page: ComicPage,
) : ReaderEntry {
    override val key: String get() = "page:$chapterId:$pageIndex"
}

data class DividerEntry(
    override val chapterId: String,
    val chapterIndex: Int,
    val chapterTitle: String,
) : ReaderEntry {
    override val key: String get() = "divider:$chapterId"
}

/**
 * Flattens loaded sections into the vertical reader list.
 *
 * - Sections keep their input order; [PageEntry.chapterIndex] and [DividerEntry.chapterIndex]
 *   are the index in [sections] (even when earlier empty sections were skipped).
 * - Empty sections are skipped entirely, so they never produce an orphan divider.
 * - Duplicate chapter ids after the first occurrence are skipped to keep every key unique.
 * - A divider is inserted before every emitted section except the first emitted one.
 * - Divider titles use [Chapter.displayTitle].
 */
fun buildReaderEntries(sections: List<LoadedChapter>): List<ReaderEntry> {
    val entries = ArrayList<ReaderEntry>()
    val seenChapterIds = HashSet<String>()
    var emittedAnyPage = false
    sections.forEachIndexed { chapterIndex, section ->
        val pageCount = section.pages.size
        if (pageCount == 0) return@forEachIndexed
        val chapterId = section.chapter.id
        if (!seenChapterIds.add(chapterId)) return@forEachIndexed
        if (emittedAnyPage) {
            entries.add(
                DividerEntry(
                    chapterId = chapterId,
                    chapterIndex = chapterIndex,
                    chapterTitle = section.chapter.displayTitle,
                ),
            )
        }
        section.pages.forEachIndexed { pageIndex, page ->
            entries.add(
                PageEntry(
                    chapterId = chapterId,
                    chapterIndex = chapterIndex,
                    pageIndex = pageIndex,
                    pageCount = pageCount,
                    page = page,
                ),
            )
        }
        emittedAnyPage = true
    }
    return entries
}

/** Entry index of the page identified by [target]'s stable chapter id + page index, or `-1`. */
fun findSeekIndex(entries: List<ReaderEntry>, target: SeekTarget): Int =
    entries.indexOfFirst { entry ->
        entry is PageEntry && entry.chapterId == target.chapterId && entry.pageIndex == target.pageIndex
    }

/** Alias of [findSeekIndex] for callers that think in terms of resolving a pending seek target. */
fun resolveSeekIndex(entries: List<ReaderEntry>, target: SeekTarget): Int = findSeekIndex(entries, target)

/**
 * Trims loaded sections to a bounded window around the current chapter.
 *
 * Section window:
 * - If `sections.size <= maxSections`, all sections are kept.
 * - `towardEnd = true`: prefer the current chapter and what follows. If the last `maxSections`
 *   sections contain the current chapter, keep that tail; otherwise keep the contiguous window
 *   starting at the current chapter (current + next `maxSections - 1`).
 * - `towardEnd = false`: symmetric, preferring the current chapter and what precedes it. If the
 *   first `maxSections` sections contain the current chapter, keep that head; otherwise keep the
 *   contiguous window ending at the current chapter (previous `maxSections - 1` + current).
 * - If `currentChapterId` is not loaded, or `sections` is empty, sections are returned unchanged.
 *
 * Page budget:
 * - While more than one section remains and total pages exceed `maxPages`, whole sections are
 *   dropped from the end farther from the current chapter (measured in chapter distance; ties
 *   drop the earlier section when `towardEnd = true` and the later section when
 *   `towardEnd = false`). A section that is an endpoint and is the current chapter is never
 *   dropped, so the current chapter is always preserved in full even if it alone exceeds
 *   `maxPages`.
 *
 * Order and uniqueness of the input are preserved; the result is always a contiguous slice.
 */
fun trimLoadedSections(
    sections: List<LoadedChapter>,
    currentChapterId: String,
    towardEnd: Boolean,
    maxSections: Int = READER_MAX_LOADED_SECTIONS,
    maxPages: Int = READER_MAX_LOADED_PAGES,
): List<LoadedChapter> {
    if (sections.isEmpty()) return sections
    val currentIndex = sections.indexOfFirst { it.chapter.id == currentChapterId }
    if (currentIndex < 0) return sections

    val sectionLimit = maxSections.coerceAtLeast(1)
    var result: List<LoadedChapter> = if (sections.size <= sectionLimit) {
        sections
    } else if (towardEnd) {
        val tail = sections.subList(sections.size - sectionLimit, sections.size)
        if (tail.any { it.chapter.id == currentChapterId }) {
            tail
        } else {
            sections.subList(currentIndex, (currentIndex + sectionLimit).coerceAtMost(sections.size))
        }
    } else {
        val head = sections.subList(0, sectionLimit)
        if (head.any { it.chapter.id == currentChapterId }) {
            head
        } else {
            sections.subList((currentIndex - sectionLimit + 1).coerceAtLeast(0), currentIndex + 1)
        }
    }

    while (result.size > 1 && result.sumOf { it.pages.size } > maxPages) {
        val position = result.indexOfFirst { it.chapter.id == currentChapterId }
        if (position < 0) break
        val distanceToStart = position
        val distanceToEnd = result.lastIndex - position
        if (distanceToStart == 0 && distanceToEnd == 0) break
        result = when {
            distanceToStart == 0 -> result.subList(0, result.size - 1)
            distanceToEnd == 0 -> result.subList(1, result.size)
            distanceToStart > distanceToEnd -> result.subList(1, result.size)
            distanceToEnd > distanceToStart -> result.subList(0, result.size - 1)
            towardEnd -> result.subList(1, result.size)
            else -> result.subList(0, result.size - 1)
        }
    }
    return result.toList()
}

private fun isRemoteImageUrl(url: String): Boolean =
    url.isNotBlank() && !url.startsWith("file:", ignoreCase = true)

private fun remoteImageUrls(pages: List<ComicPage>): List<String> =
    pages.asSequence()
        .map { it.imageUrl }
        .filter(::isRemoteImageUrl)
        .distinct()
        .toList()

/**
 * Remote image URLs to prefetch for the next chapter (default: first 2) in vertical mode.
 * Reads the page manifest directly, so divider placeholders never consume a slot. Local chapters
 * (downloaded files) and [ReaderMode.PAGED] yield an empty list.
 */
fun nextChapterPrefetchUrls(
    mode: ReaderMode,
    next: LoadedChapter,
    maxPages: Int = READER_NEXT_CHAPTER_PREFETCH_PAGES,
): List<String> {
    if (mode != ReaderMode.VERTICAL) return emptyList()
    if (next.isLocal) return emptyList()
    return remoteImageUrls(next.pages).take(maxPages.coerceAtLeast(0))
}

/**
 * Remote image URLs to preload for the next chapter in paged mode.
 *
 * `preloadPages` is clamped to `0..4` and further capped by `maxPages`;
 * returns empty for a missing/local chapter. Blank, `file:` and duplicate URLs are ignored.
 */
fun horizontalPreloadUrls(
    next: LoadedChapter?,
    preloadPages: Int,
    maxPages: Int = READER_HORIZONTAL_MAX_PRELOAD_PAGES,
): List<String> {
    if (next == null || next.isLocal) return emptyList()
    val limit = preloadPages.coerceIn(0, READER_HORIZONTAL_MAX_PRELOAD_PAGES)
        .coerceAtMost(maxPages.coerceAtLeast(0))
    if (limit <= 0) return emptyList()
    return remoteImageUrls(next.pages).take(limit)
}

/**
 * Whether the vertical reader should start loading the chapter after the last loaded one.
 *
 * The last loaded chapter is the chapter of the last [PageEntry] in [entries]. The check uses
 * [lastVisibleIndex] (typically `LazyListState.layoutInfo.visibleItemsInfo.last().index`):
 *
 * - Negative index or no page entries: `false`. Indices past the end clamp to the last entry.
 * - Visible entry is a [DividerEntry]: `true` only if the divider belongs to the last loaded
 *   chapter (its pages follow immediately, so the viewport has reached the final loaded section
 *   and the chapter after it can be prefetched). Dividers of earlier chapters return `false`.
 * - Visible entry is a [PageEntry]: `true` only when it belongs to the last loaded chapter and is
 *   at most [threshold] page steps away from that chapter's final page. Pages of earlier loaded
 *   chapters never trigger (their next chapter is already loaded).
 *
 * Divider placeholders therefore never shift or consume the distance calculation.
 */
fun shouldPreloadNextVertical(
    entries: List<ReaderEntry>,
    lastVisibleIndex: Int,
    threshold: Int = 2,
): Boolean {
    if (entries.isEmpty() || lastVisibleIndex < 0) return false
    val visibleIndex = lastVisibleIndex.coerceAtMost(entries.lastIndex)
    val lastPageEntry = entries.lastOrNull { it is PageEntry } as? PageEntry ?: return false
    val visible = entries[visibleIndex]
    if (visible is DividerEntry) {
        return visible.chapterId == lastPageEntry.chapterId
    }
    if (visible !is PageEntry) return false
    if (visible.chapterId != lastPageEntry.chapterId) return false
    val pagesAfterVisible = (lastPageEntry.pageIndex - visible.pageIndex).coerceAtLeast(0)
    return pagesAfterVisible <= threshold
}

/**
 * Resolves a persisted vertical position to the current entry index by stable
 * `(savedChapterId, savedPageIndex)` identity, never by a previously saved index. Returns `null`
 * when that page is not present in [entries] (e.g. the chapter was trimmed or switched).
 *
 * [savedOffset] is the pixel offset inside that page and does not influence the index lookup.
 */
@Suppress("UNUSED_PARAMETER")
fun restoreVerticalPosition(
    savedChapterId: String,
    savedPageIndex: Int,
    savedOffset: Int,
    entries: List<ReaderEntry>,
): Int? {
    val index = entries.indexOfFirst { entry ->
        entry is PageEntry && entry.chapterId == savedChapterId && entry.pageIndex == savedPageIndex
    }
    return index.takeIf { it >= 0 }
}

/**
 * Whether the vertical reader should start loading the chapter before the first loaded one.
 *
 * The first loaded chapter is the chapter of the first [PageEntry] in [entries]. The check uses
 * [firstVisibleIndex] (typically `LazyListState.firstVisibleItemIndex`):
 *
 * - Negative index, empty entries or no page entries: `false`. Indices past the end clamp to the
 *   last entry (mirroring [shouldPreloadNextVertical]).
 * - Visible entry is a [PageEntry]: `true` only when it belongs to the first loaded chapter and
 *   is at most [threshold] page steps from that chapter's first page. Pages of later chapters
 *   never trigger (their previous chapter is already loaded).
 * - Visible entry is a [DividerEntry]: `true` only when its `chapterId` equals the first loaded
 *   chapter. [buildReaderEntries] inserts a divider before every emitted section except the
 *   first, and a divider's `chapterId` is the chapter that follows it, so a valid built list
 *   never puts a divider in front of the first loaded chapter; this branch only matches a
 *   defensive leading divider placed directly before that chapter. Dividers of later chapters
 *   (the normal dividers after the first chapter) return `false`, so divider placeholders never
 *   create a false trigger at the boundary between chapters.
 */
fun shouldPreloadPreviousVertical(
    entries: List<ReaderEntry>,
    firstVisibleIndex: Int,
    threshold: Int = 1,
): Boolean {
    if (entries.isEmpty() || firstVisibleIndex < 0) return false
    val visibleIndex = firstVisibleIndex.coerceAtMost(entries.lastIndex)
    val firstPageEntry = entries.firstOrNull { it is PageEntry } as? PageEntry ?: return false
    val visible = entries[visibleIndex]
    if (visible is DividerEntry) {
        return visible.chapterId == firstPageEntry.chapterId
    }
    if (visible !is PageEntry) return false
    if (visible.chapterId != firstPageEntry.chapterId) return false
    val pagesBeforeVisible = (visible.pageIndex - firstPageEntry.pageIndex).coerceAtLeast(0)
    return pagesBeforeVisible <= threshold
}
