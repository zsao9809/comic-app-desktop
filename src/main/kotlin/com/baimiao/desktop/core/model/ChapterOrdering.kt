package com.baimiao.desktop.core.model

import java.math.BigDecimal

/**
 * Provider feeds are not a display contract: languages, scanlation groups and missing numbers
 * vary. Ported from the Android project's deterministic ordering rules.
 */
object ChapterOrdering {

    fun dedupe(chapters: List<Chapter>): List<Chapter> = chapters
        .groupBy { chapter -> "${chapter.volume.orEmpty()}|${chapter.number ?: chapter.title}" }
        .map { (_, options) ->
            options.sortedWith(
                compareByDescending<Chapter> { languagePriority(it.language) }
                    .thenByDescending { it.pageCount }
                    .thenByDescending { it.publishedAt ?: 0L },
            ).first()
        }

    fun sortedAscending(chapters: List<Chapter>): List<Chapter> =
        sorted(chapters, descending = false)

    fun sorted(chapters: List<Chapter>, descending: Boolean): List<Chapter> {
        val (numbered, unnumbered) = chapters.partition { it.number?.toBigDecimalOrNull() != null }
        val numberedComparator = Comparator<Chapter> { first, second ->
            val numberComparison = requireNumber(first).compareTo(requireNumber(second))
            if (numberComparison != 0) {
                numberComparison
            } else {
                val volumeComparison = compareOptionalNumbers(first.volume, second.volume)
                if (volumeComparison != 0) {
                    volumeComparison
                } else {
                    (first.publishedAt ?: 0L).compareTo(second.publishedAt ?: 0L)
                }
            }
        }.let { comparator -> if (descending) comparator.reversed() else comparator }

        val extras = if (descending) {
            unnumbered.sortedByDescending { it.publishedAt ?: 0L }
        } else {
            unnumbered.sortedBy { it.publishedAt ?: 0L }
        }
        return numbered.sortedWith(numberedComparator) + extras
    }

    fun dedupeAndSort(chapters: List<Chapter>, descending: Boolean = false): List<Chapter> =
        sorted(dedupe(chapters), descending)

    private fun requireNumber(chapter: Chapter): BigDecimal =
        checkNotNull(chapter.number?.toBigDecimalOrNull())

    private fun compareOptionalNumbers(first: String?, second: String?): Int {
        val firstNumber = first?.toBigDecimalOrNull()
        val secondNumber = second?.toBigDecimalOrNull()
        return when {
            firstNumber != null && secondNumber != null -> firstNumber.compareTo(secondNumber)
            firstNumber != null -> -1
            secondNumber != null -> 1
            else -> 0
        }
    }

    private fun String.toBigDecimalOrNull(): BigDecimal? =
        runCatching { BigDecimal(this) }.getOrNull()

    private fun languagePriority(language: String): Int = when (language) {
        "zh", "zh-hans", "zh-cn" -> 2
        "zh-hk", "zh-hant", "zh-tw" -> 1
        else -> 0
    }
}

/**
 * Paging helpers keep `hasMore`, `total` and offsets consistent with the actual returned slice.
 * Display code that filters items client-side must use [sliceFiltered].
 */
object Paging {
    const val DEFAULT_PAGE_SIZE = 20

    fun <T> slice(all: List<T>, offset: Int, limit: Int): PageSlice<T> {
        val safeOffset = offset.coerceAtLeast(0)
        val safeLimit = limit.coerceAtLeast(1)
        val slice = all.drop(safeOffset).take(safeLimit)
        return PageSlice(
            items = slice,
            hasMore = safeOffset + slice.size < all.size,
            total = all.size,
            nextOffset = safeOffset + slice.size,
        )
    }

    /**
     * Filters one raw server page while keeping offsets aligned with what was actually consumed.
     * `rawPageItems` is the page returned for `requestedOffset` (size <= requestedLimit).
     * `hasMore` is derived from consumed raw items and `rawTotal`, never from an unrelated buffer.
     */
    fun <T> sliceFiltered(
        requestedOffset: Int,
        requestedLimit: Int,
        rawPageItems: List<T>,
        rawTotal: Int?,
        predicate: (T) -> Boolean,
    ): PageSlice<T> {
        val safeOffset = requestedOffset.coerceAtLeast(0)
        val safeLimit = requestedLimit.coerceAtLeast(1)
        val consumed = rawPageItems.size
        val filtered = rawPageItems.filter(predicate)
        return PageSlice(
            items = filtered,
            hasMore = rawTotal?.let { consumed > 0 && safeOffset + consumed < it } ?: (consumed >= safeLimit),
            total = rawTotal,
            nextOffset = safeOffset + consumed,
        )
    }
}

data class PageSlice<T>(
    val items: List<T>,
    val hasMore: Boolean,
    val total: Int? = null,
    val nextOffset: Int? = null,
)
