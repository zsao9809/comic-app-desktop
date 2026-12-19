package com.baimiao.desktop.data.db

import com.baimiao.desktop.core.model.Chapter
import com.baimiao.desktop.core.model.Comic
import com.baimiao.desktop.core.model.PublicationStatus
import kotlinx.serialization.Serializable

/** 书架排序方式。 */
enum class BookshelfSort {
    /** 最近阅读时间降序（未读过排最后），相同则按加入时间降序。 */
    RECENT_READ,
    /** 加入书架时间降序。 */
    ADDED,
    /** 标题不区分大小写升序。 */
    TITLE,
}

/** 书架过滤方式。 */
enum class BookshelfFilter {
    ALL,

    /** 有阅读历史或章节进度（或 lastReadAt 非空）。 */
    READING,

    /** 尚未开始阅读。 */
    UNREAD,
}

/** 书架条目附带的历史摘要（最近一次阅读位置）。 */
@Serializable
data class ReadingHistorySummary(
    val chapterId: String,
    val chapterTitle: String,
    val chapterNumber: String? = null,
    val chapterIndex: Int = 0,
    val pageIndex: Int = 0,
    val pageCount: Int = 0,
    val verticalOffset: Int = 0,
    val updatedAt: Long = 0L,
)

/**
 * 书架条目。
 *
 * [lastReadAt] 取历史记录的 updatedAt；历史被隐藏（hideHistory）后为 null，但 [hasProgress] 仍可能为 true。
 */
data class BookshelfItem(
    val comic: Comic,
    val addedAt: Long,
    val lastReadAt: Long?,
    val history: ReadingHistorySummary?,
    val hasProgress: Boolean = false,
) {
    val isReading: Boolean get() = lastReadAt != null || history != null || hasProgress
}

/** 历史表原始记录（持久化 / 备份用，不含派生的“是否在书架”）。 */
@Serializable
data class HistoryRecord(
    val sourceId: String,
    val mangaId: String,
    val comicTitle: String,
    val comicAuthor: String? = null,
    val comicCoverUrl: String? = null,
    val comicDescription: String? = null,
    val comicStatus: PublicationStatus = PublicationStatus.UNKNOWN,
    val comicTags: List<String> = emptyList(),
    val chapterId: String,
    val chapterTitle: String,
    val chapterNumber: String? = null,
    val chapterIndex: Int = 0,
    val pageIndex: Int = 0,
    val pageCount: Int = 0,
    val verticalOffset: Int = 0,
    val updatedAt: Long,
)

/** 阅读历史条目（含作品元数据与是否在书架）。 */
data class HistoryItem(
    val sourceId: String,
    val mangaId: String,
    val comicTitle: String,
    val comicAuthor: String?,
    val comicCoverUrl: String?,
    val comicDescription: String?,
    val comicStatus: PublicationStatus,
    val comicTags: List<String>,
    val chapterId: String,
    val chapterTitle: String,
    val chapterNumber: String?,
    val chapterIndex: Int,
    val pageIndex: Int,
    val pageCount: Int,
    val verticalOffset: Int,
    val updatedAt: Long,
    val inBookshelf: Boolean,
) {
    val comic: Comic
        get() = Comic(
            sourceId = sourceId,
            id = mangaId,
            title = comicTitle,
            author = comicAuthor,
            coverUrl = comicCoverUrl,
            description = comicDescription,
            status = comicStatus,
            tags = comicTags,
        )

    fun toRecord(): HistoryRecord = HistoryRecord(
        sourceId = sourceId,
        mangaId = mangaId,
        comicTitle = comicTitle,
        comicAuthor = comicAuthor,
        comicCoverUrl = comicCoverUrl,
        comicDescription = comicDescription,
        comicStatus = comicStatus,
        comicTags = comicTags,
        chapterId = chapterId,
        chapterTitle = chapterTitle,
        chapterNumber = chapterNumber,
        chapterIndex = chapterIndex,
        pageIndex = pageIndex,
        pageCount = pageCount,
        verticalOffset = verticalOffset,
        updatedAt = updatedAt,
    )
}

/** 阅读器写回的进度更新。 */
data class ProgressUpdate(
    val sourceId: String,
    val mangaId: String,
    val comicTitle: String,
    val comicAuthor: String? = null,
    val comicCoverUrl: String? = null,
    val comicDescription: String? = null,
    val comicStatus: PublicationStatus = PublicationStatus.UNKNOWN,
    val comicTags: List<String> = emptyList(),
    val chapterId: String,
    val chapterTitle: String,
    val chapterNumber: String? = null,
    val chapterIndex: Int = 0,
    val pageIndex: Int = 0,
    val pageCount: Int = 0,
    val verticalOffset: Int = 0,
    val updatedAt: Long,
)

/** 单章阅读进度。 */
@Serializable
data class ChapterProgress(
    val sourceId: String = "",
    val chapterId: String = "",
    val mangaId: String = "",
    val pageIndex: Int = 0,
    val pageCount: Int = 0,
    val verticalOffset: Int = 0,
    val completed: Boolean = false,
    val markedRead: Boolean = false,
    val updatedAt: Long = 0L,
) {
    /** 读完或手动标记已读都算已读。 */
    val isRead: Boolean get() = completed || markedRead
}

/** 阅读统计（对齐手机端个人页）：书架收藏数、已读完章节数、本周更新章节数与本周活跃天数。 */
data class ReadingStats(
    val libraryCount: Int,
    val completedChapters: Int,
    val chaptersThisWeek: Int,
    val activeDaysThisWeek: Int = 0,
)

@Serializable
data class SearchHistoryEntry(
    val query: String,
    val searchedAt: Long,
)

/** 作品详情 + 章节列表缓存。 */
@Serializable
data class CachedComic(
    val comic: Comic,
    val chapters: List<Chapter> = emptyList(),
    val updatedAt: Long = 0L,
)

/** 书架表原始记录（备份用，保留 addedAt/updatedAt）。 */
@Serializable
data class BookshelfRecord(
    val comic: Comic,
    val addedAt: Long,
    val updatedAt: Long = addedAt,
)

/** 本地阅读数据快照（不含 settings 与下载任务）。 */
@Serializable
data class LibrarySnapshot(
    val bookshelf: List<BookshelfRecord> = emptyList(),
    val history: List<HistoryRecord> = emptyList(),
    val progress: List<ChapterProgress> = emptyList(),
    val comicCache: List<CachedComic> = emptyList(),
    val searchHistory: List<SearchHistoryEntry> = emptyList(),
)
