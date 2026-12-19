package com.baimiao.desktop.data.sync

import kotlinx.serialization.Serializable

/** Wire format identifier for the `baimiao-sync` v1 package. */
const val SYNC_FORMAT: String = "baimiao-sync"

/** Current supported format version. */
const val SYNC_FORMAT_VERSION: Int = 1

/** Upper bound for the raw UTF-8 JSON size of one sync package (32 MiB). */
const val MAX_SYNC_BYTES: Long = 32L * 1024L * 1024L

/** Raised for any validation, parsing, file or WebDAV orchestration failure; messages are user-readable Chinese. */
class SyncException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Valid wire values for [SyncComic.status] and [SyncHistoryRow.comicStatus]. */
internal val PUBLICATION_STATUS_WIRE_VALUES: Set<String> = setOf(
    "ongoing",
    "completed",
    "hiatus",
    "cancelled",
    "unknown",
)

/** Valid wire values for [SyncComic.contentRating]. */
internal val CONTENT_RATING_WIRE_VALUES: Set<String> = setOf(
    "safe",
    "suggestive",
    "erotica",
    "pornographic",
)

@Serializable
data class SyncComic(
    val sourceId: String,
    val id: String,
    val title: String,
    val altTitle: String? = null,
    val description: String? = null,
    val coverUrl: String? = null,
    val author: String? = null,
    val artist: String? = null,
    val status: String,
    val contentRating: String,
    val tags: List<String> = emptyList(),
    val year: Int? = null,
    val originalLanguage: String? = null,
    val availableLanguages: List<String> = emptyList(),
    val latestChapter: String? = null,
    val followedCount: Int? = null,
    val updatedAt: Long? = null,
)

@Serializable
data class SyncBookshelfRow(
    val comic: SyncComic,
    val addedAt: Long,
    val updatedAt: Long,
)

@Serializable
data class SyncHistoryRow(
    val sourceId: String,
    val mangaId: String,
    val comicTitle: String,
    val comicAuthor: String? = null,
    val comicCoverUrl: String? = null,
    val comicDescription: String? = null,
    val comicStatus: String = "unknown",
    val comicTags: List<String> = emptyList(),
    val chapterId: String,
    val chapterTitle: String,
    val chapterNumber: String? = null,
    val chapterIndex: Int = 0,
    val pageIndex: Int = 0,
    val pageCount: Int = 0,
    val verticalOffset: Int = 0,
    val updatedAt: Long = 0,
)

@Serializable
data class SyncProgressRow(
    val sourceId: String,
    val chapterId: String,
    val mangaId: String,
    val mangaTitle: String,
    val chapterTitle: String,
    val pageIndex: Int = 0,
    val pageCount: Int = 0,
    val verticalOffset: Int = 0,
    val completed: Boolean = false,
    val markedRead: Boolean = false,
    val updatedAt: Long = 0,
)

@Serializable
data class SyncTables(
    val bookshelf: List<SyncBookshelfRow> = emptyList(),
    val history: List<SyncHistoryRow> = emptyList(),
    val chapterProgress: List<SyncProgressRow> = emptyList(),
)

@Serializable
data class SyncSummary(
    val bookshelf: Int = 0,
    val history: Int = 0,
    val chapterProgress: Int = 0,
)

@Serializable
data class SyncPackage(
    val format: String = SYNC_FORMAT,
    val formatVersion: Int = SYNC_FORMAT_VERSION,
    val source: String = "windows",
    val exportedAt: Long? = null,
    val tables: SyncTables = SyncTables(),
    val summary: SyncSummary = SyncSummary(),
)

/** Row counts for the three synchronized tables. */
data class SyncTableCounts(
    val bookshelf: Int,
    val history: Int,
    val chapterProgress: Int,
)

/** Result of a sync operation: table counts and a user-facing Chinese message. */
data class SyncOperationResult(
    val counts: SyncTableCounts,
    val message: String,
)

/** Unicode code point order (not UTF-16 code unit order), as required by protocol §3.1. */
internal fun compareSyncCodePoints(a: String, b: String): Int {
    var i = 0
    var j = 0
    while (i < a.length && j < b.length) {
        val cpA = a.codePointAt(i)
        val cpB = b.codePointAt(j)
        if (cpA != cpB) return cpA.compareTo(cpB)
        i += Character.charCount(cpA)
        j += Character.charCount(cpB)
    }
    return when {
        i < a.length -> 1
        j < b.length -> -1
        else -> 0
    }
}

/** Lexicographic `(first, second)` primary-key comparison in Unicode code point order. */
internal fun compareSyncKeys(a1: String, a2: String, b1: String, b2: String): Int {
    val first = compareSyncCodePoints(a1, b1)
    return if (first != 0) first else compareSyncCodePoints(a2, b2)
}

/** Shared model-level validation for the writer (codec encode) and repository direct-write entry points. */
internal object SyncModelValidator {

    fun validatePackageForWrite(pkg: SyncPackage) {
        if (pkg.source.isBlank()) fail("source 不能为空")
        pkg.exportedAt?.let { if (it < 0L) fail("exportedAt 不能为负数") }
        validateTables(pkg.tables)
        rejectDuplicateKeys(pkg.tables)
    }

    /** Validates every record in all three tables; duplicate primary keys are allowed (merge handles rows sequentially). */
    fun validateTables(tables: SyncTables) {
        tables.bookshelf.forEachIndexed { index, row ->
            validateBookshelf(row, "tables.bookshelf[$index]")
        }
        tables.history.forEachIndexed { index, row ->
            validateHistory(row, "tables.history[$index]")
        }
        tables.chapterProgress.forEachIndexed { index, row ->
            validateProgress(row, "tables.chapterProgress[$index]")
        }
    }

    private fun validateBookshelf(row: SyncBookshelfRow, path: String) {
        val comic = row.comic
        if (comic.sourceId.isBlank()) fail("$path.comic.sourceId 不能为空")
        if (comic.id.isBlank()) fail("$path.comic.id 不能为空")
        if (comic.status !in PUBLICATION_STATUS_WIRE_VALUES) {
            fail("$path.comic.status 取值非法：${comic.status}")
        }
        if (comic.contentRating !in CONTENT_RATING_WIRE_VALUES) {
            fail("$path.comic.contentRating 取值非法：${comic.contentRating}")
        }
        if (row.addedAt < 0L) fail("$path.addedAt 不能为负数")
        if (row.updatedAt < 0L) fail("$path.updatedAt 不能为负数")
        comic.updatedAt?.let { if (it < 0L) fail("$path.comic.updatedAt 不能为负数") }
    }

    private fun validateHistory(row: SyncHistoryRow, path: String) {
        if (row.sourceId.isBlank()) fail("$path.sourceId 不能为空")
        if (row.mangaId.isBlank()) fail("$path.mangaId 不能为空")
        if (row.chapterId.isBlank()) fail("$path.chapterId 不能为空")
        if (row.comicStatus !in PUBLICATION_STATUS_WIRE_VALUES) {
            fail("$path.comicStatus 取值非法：${row.comicStatus}")
        }
        if (row.chapterIndex < 0) fail("$path.chapterIndex 不能为负数")
        if (row.verticalOffset < 0) fail("$path.verticalOffset 不能为负数")
        if (row.updatedAt < 0L) fail("$path.updatedAt 不能为负数")
        validatePageState(row.pageIndex, row.pageCount, path)
    }

    private fun validateProgress(row: SyncProgressRow, path: String) {
        if (row.sourceId.isBlank()) fail("$path.sourceId 不能为空")
        if (row.chapterId.isBlank()) fail("$path.chapterId 不能为空")
        if (row.mangaId.isBlank()) fail("$path.mangaId 不能为空")
        if (row.verticalOffset < 0) fail("$path.verticalOffset 不能为负数")
        if (row.updatedAt < 0L) fail("$path.updatedAt 不能为负数")
        validatePageState(row.pageIndex, row.pageCount, path)
    }

    private fun validatePageState(pageIndex: Int, pageCount: Int, path: String) {
        if (pageIndex < 0) fail("$path.pageIndex 不能为负数")
        if (pageCount < 0) fail("$path.pageCount 不能为负数")
        if (pageCount > 0) {
            if (pageIndex >= pageCount) fail("$path.pageIndex 必须小于 pageCount")
        } else if (pageIndex != 0) {
            fail("$path.pageCount 为 0 时 pageIndex 必须为 0")
        }
    }

    private fun rejectDuplicateKeys(tables: SyncTables) {
        fun <K> check(table: String, keys: List<K>) {
            val seen = HashSet<K>()
            for (key in keys) {
                if (!seen.add(key)) fail("$table 包含重复主键")
            }
        }
        check("tables.bookshelf", tables.bookshelf.map { it.comic.sourceId to it.comic.id })
        check("tables.history", tables.history.map { it.sourceId to it.mangaId })
        check("tables.chapterProgress", tables.chapterProgress.map { it.sourceId to it.chapterId })
    }

    private fun fail(detail: String): Nothing = throw SyncException("同步包无效：$detail")
}
