package com.baimiao.desktop.data.db

import com.baimiao.desktop.core.model.Chapter
import com.baimiao.desktop.core.model.Comic
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.TimeZone

class ReadingStatsTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var db: AppDatabase
    private lateinit var repository: LibraryRepository
    private var now: Long = 1_000L

    @Before
    fun setUp() {
        db = AppDatabase(tempFolder.root.toPath().resolve("stats.db"))
        repository = LibraryRepository(db) { now }
    }

    @After
    fun tearDown() {
        runBlocking { db.close() }
    }

    private fun comic(id: String, sourceId: String = "dongman") = Comic(
        sourceId = sourceId,
        id = id,
        title = "作品$id",
    )

    private fun chapter(
        mangaId: String,
        id: String,
        pageCount: Int = 10,
        sourceId: String = "dongman",
    ) = Chapter(
        sourceId = sourceId,
        id = id,
        mangaId = mangaId,
        title = "章节$id",
        pageCount = pageCount,
    )

    private fun update(
        comic: Comic,
        chapter: Chapter,
        pageIndex: Int,
        updatedAt: Long,
    ) = ProgressUpdate(
        sourceId = comic.sourceId,
        mangaId = comic.id,
        comicTitle = comic.title,
        chapterId = chapter.id,
        chapterTitle = chapter.title,
        pageIndex = pageIndex,
        pageCount = chapter.pageCount,
        updatedAt = updatedAt,
    )

    private fun localMillis(
        year: Int,
        month: Int,
        day: Int,
        hour: Int,
        minute: Int = 0,
        second: Int = 0,
    ): Long = ZonedDateTime.of(year, month, day, hour, minute, second, 0, ZoneId.systemDefault())
        .toInstant()
        .toEpochMilli()

    @Test
    fun emptyLibraryHasZeroStats() = runBlocking {
        val stats = repository.getReadingStats(nowMillis = localMillis(2026, 1, 7, 12))
        assertEquals(ReadingStats(0, 0, 0, 0), stats)
    }

    @Test
    fun countsBookshelfEntriesAcrossSourcesAndCompletedChapters() = runBlocking {
        val a = comic("a")
        val b = comic("b", sourceId = "mangadex")
        repository.addToBookshelf(a)
        repository.addToBookshelf(b)

        // 进行中：不计入 completedChapters
        repository.saveProgress(
            update(a, chapter("a", "ca1", pageCount = 10), pageIndex = 2, updatedAt = localMillis(2026, 1, 5, 9)),
        )
        // 读完最后一页：completed=1
        repository.saveProgress(
            update(
                b,
                chapter("b", "cb1", pageCount = 5, sourceId = "mangadex"),
                pageIndex = 4,
                updatedAt = localMillis(2026, 1, 6, 10),
            ),
        )
        // 手动标记已读：completed=1（updatedAt 取注入时钟，落在本周内）
        now = localMillis(2026, 1, 6, 11)
        repository.markChapterRead(a, chapter("a", "ca2", pageCount = 3), true)

        val stats = repository.getReadingStats(nowMillis = localMillis(2026, 1, 7, 12))
        assertEquals(2, stats.libraryCount)
        assertEquals(2, stats.completedChapters)
        assertEquals(3, stats.chaptersThisWeek)
        assertEquals(2, stats.activeDaysThisWeek)
    }

    @Test
    fun completedChaptersStayCountedAfterRevisit() = runBlocking {
        val c = comic("a")
        val ch = chapter("a", "c1", pageCount = 10)
        repository.saveProgress(
            update(c, ch, pageIndex = 9, updatedAt = localMillis(2026, 1, 5, 9)),
        )
        // 回看第 0 页：completed 粘性保持
        repository.saveProgress(
            update(c, ch, pageIndex = 0, updatedAt = localMillis(2026, 1, 5, 10)),
        )
        val stats = repository.getReadingStats(nowMillis = localMillis(2026, 1, 7, 12))
        assertEquals(1, stats.completedChapters)
        assertEquals(1, stats.chaptersThisWeek)
        assertEquals(1, stats.activeDaysThisWeek)
    }

    @Test
    fun weeklyChapterCountStartsAtLocalMondayMidnight() = runBlocking {
        val c = comic("a")
        val mondayStart = localMillis(2026, 1, 5, 0, 0, 0)
        // 周日 23:59:59.999（mondayStart - 1ms）不计入
        repository.saveProgress(
            update(c, chapter("a", "sunLast"), pageIndex = 1, updatedAt = mondayStart - 1L),
        )
        // 周日 23:59 不计入
        repository.saveProgress(
            update(c, chapter("a", "sun"), pageIndex = 1, updatedAt = mondayStart - 60_000L),
        )
        // 周一 00:00 计入
        repository.saveProgress(
            update(c, chapter("a", "mon"), pageIndex = 1, updatedAt = mondayStart),
        )

        val stats = repository.getReadingStats(nowMillis = localMillis(2026, 1, 7, 12))
        assertEquals(1, stats.chaptersThisWeek)
        assertEquals(1, stats.activeDaysThisWeek)
    }

    @Test
    fun activeDaysDedupesLocalDatesAndExcludesPreviousWeek() = runBlocking {
        val c = comic("a")
        repository.saveProgress(
            update(c, chapter("a", "c1"), pageIndex = 1, updatedAt = localMillis(2026, 1, 5, 9)),
        )
        repository.saveProgress(
            update(c, chapter("a", "c2"), pageIndex = 1, updatedAt = localMillis(2026, 1, 5, 23, 59, 59)),
        )
        repository.saveProgress(
            update(c, chapter("a", "c3"), pageIndex = 1, updatedAt = localMillis(2026, 1, 6, 0, 0, 0)),
        )
        // 上周日 23:59：不计入本周章节数与活跃天数
        repository.saveProgress(
            update(c, chapter("a", "old"), pageIndex = 1, updatedAt = localMillis(2026, 1, 4, 23, 59)),
        )

        val stats = repository.getReadingStats(nowMillis = localMillis(2026, 1, 6, 12))
        assertEquals(3, stats.chaptersThisWeek)
        assertEquals(2, stats.activeDaysThisWeek)
        assertEquals(0, stats.libraryCount)
        assertEquals(0, stats.completedChapters)
    }

    @Test
    fun defaultNowMillisUsesInjectedClock() = runBlocking {
        val c = comic("a")
        now = localMillis(2026, 1, 7, 12)
        repository.saveProgress(
            update(c, chapter("a", "c1"), pageIndex = 1, updatedAt = localMillis(2026, 1, 5, 10)),
        )
        repository.saveProgress(
            update(c, chapter("a", "old"), pageIndex = 1, updatedAt = localMillis(2026, 1, 4, 10)),
        )

        val stats = repository.getReadingStats()
        assertEquals(1, stats.chaptersThisWeek)
        assertEquals(1, stats.activeDaysThisWeek)
    }

    @Test
    fun weeklyBoundaryUsesDefaultLocalTimeZone() = runBlocking {
        val previousZone = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"))
            // Asia/Shanghai (UTC+8): 2026-01-05 00:00 周一 == 2026-01-04T16:00:00Z
            val mondayStart = Instant.parse("2026-01-04T16:00:00Z").toEpochMilli()
            val c = comic("a")
            // 上海周日 23:59（UTC 仍是周日 15:59）→ 不计入
            repository.saveProgress(
                update(
                    c,
                    chapter("a", "before"),
                    pageIndex = 1,
                    updatedAt = Instant.parse("2026-01-04T15:59:00Z").toEpochMilli(),
                ),
            )
            // 上海周一 00:00（UTC 仍是周日 16:00）→ 计入
            repository.saveProgress(
                update(c, chapter("a", "at"), pageIndex = 1, updatedAt = mondayStart),
            )
            val stats = repository.getReadingStats(
                nowMillis = Instant.parse("2026-01-05T04:00:00Z").toEpochMilli(),
            )
            assertEquals(1, stats.chaptersThisWeek)
            assertEquals(1, stats.activeDaysThisWeek)
        } finally {
            TimeZone.setDefault(previousZone)
        }
    }
}
