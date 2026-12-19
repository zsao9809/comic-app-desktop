package com.baimiao.desktop.data.db

import com.baimiao.desktop.core.model.Chapter
import com.baimiao.desktop.core.model.Comic
import com.baimiao.desktop.core.model.PublicationStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LibraryRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var db: AppDatabase
    private lateinit var repository: LibraryRepository
    private var now: Long = 1_000L

    @Before
    fun setUp() {
        db = AppDatabase(tempFolder.root.toPath().resolve("baimiao.db"))
        repository = LibraryRepository(db) { now }
    }

    @After
    fun tearDown() {
        runBlocking { db.close() }
    }

    // ---------------------------------------------------------------------
    // 测试辅助
    // ---------------------------------------------------------------------

    private fun comic(
        id: String,
        title: String,
        sourceId: String = "dongman",
    ) = Comic(
        sourceId = sourceId,
        id = id,
        title = title,
        author = "作者$id",
        coverUrl = "https://example.com/$id/cover.jpg",
        description = "简介$id",
        status = PublicationStatus.ONGOING,
        tags = listOf("标签$id", "通用"),
    )

    private fun chapter(
        mangaId: String,
        id: String,
        title: String = "章节$id",
        number: String? = null,
        pageCount: Int = 10,
        sourceId: String = "dongman",
    ) = Chapter(
        sourceId = sourceId,
        id = id,
        mangaId = mangaId,
        title = title,
        number = number,
        pageCount = pageCount,
    )

    private fun update(
        comic: Comic,
        chapter: Chapter,
        pageIndex: Int,
        pageCount: Int = chapter.pageCount,
        verticalOffset: Int = 0,
        chapterIndex: Int = 0,
        chapterNumber: String? = chapter.number,
        updatedAt: Long,
    ) = ProgressUpdate(
        sourceId = comic.sourceId,
        mangaId = comic.id,
        comicTitle = comic.title,
        comicAuthor = comic.author,
        comicCoverUrl = comic.coverUrl,
        comicDescription = comic.description,
        comicStatus = comic.status,
        comicTags = comic.tags,
        chapterId = chapter.id,
        chapterTitle = chapter.title,
        chapterNumber = chapterNumber,
        chapterIndex = chapterIndex,
        pageIndex = pageIndex,
        pageCount = pageCount,
        verticalOffset = verticalOffset,
        updatedAt = updatedAt,
    )

    // ---------------------------------------------------------------------
    // 书架
    // ---------------------------------------------------------------------

    @Test
    fun addToBookshelfKeepsAddedAtOnDuplicateAndRefreshesMetadata() = runBlocking {
        val original = comic("m1", "原始标题")
        now = 100L
        repository.addToBookshelf(original)
        assertTrue(repository.isInBookshelf("dongman", "m1"))

        val item = repository.getBookshelfItem("dongman", "m1")
        assertNotNull(item)
        assertEquals(original, item!!.comic)
        assertEquals(100L, item.addedAt)
        assertNull(item.lastReadAt)
        assertNull(item.history)
        assertFalse(item.hasProgress)
        assertFalse(item.isReading)

        now = 250L
        val updated = original.copy(title = "更新标题", tags = listOf("新标签"))
        repository.addToBookshelf(updated)
        val after = repository.getBookshelfItem("dongman", "m1")!!
        assertEquals("更新标题", after.comic.title)
        assertEquals(listOf("新标签"), after.comic.tags)
        assertEquals(100L, after.addedAt)
        assertEquals(1, repository.listBookshelf().size)
        assertFalse(repository.isInBookshelf("dongman", "other"))
        assertNull(repository.getBookshelfItem("dongman", "other"))
    }

    @Test
    fun removeFromBookshelfKeepsHistoryAndProgress() = runBlocking {
        val c = comic("m1", "书架作品")
        val ch = chapter("m1", "c1", number = "1")
        repository.addToBookshelf(c)
        repository.saveProgress(update(c, ch, pageIndex = 3, verticalOffset = 30, updatedAt = 500L))

        repository.removeFromBookshelf("dongman", "m1")
        assertFalse(repository.isInBookshelf("dongman", "m1"))
        assertTrue(repository.listBookshelf().isEmpty())
        val history = repository.listHistory().single()
        assertEquals("c1", history.chapterId)
        assertFalse(history.inBookshelf)
        assertEquals(3, repository.getProgressForChapter("dongman", "c1")!!.pageIndex)
    }

    @Test
    fun listBookshelfSortsByRecentReadAddedAndTitle() = runBlocking {
        val a = comic("a", "banana")
        val b = comic("b", "Apple")
        val cComic = comic("c", "cherry")
        val d = comic("d", "date")
        now = 100L
        repository.addToBookshelf(a)
        now = 200L
        repository.addToBookshelf(b)
        now = 300L
        repository.addToBookshelf(cComic)
        now = 350L
        repository.addToBookshelf(d)

        repository.saveProgress(update(a, chapter("a", "ca"), pageIndex = 1, updatedAt = 400L))
        repository.saveProgress(update(b, chapter("b", "cb"), pageIndex = 2, updatedAt = 500L))

        assertEquals(
            listOf("b", "a", "d", "c"),
            repository.listBookshelf(BookshelfSort.RECENT_READ).map { it.comic.id },
        )
        assertEquals(
            listOf("d", "c", "b", "a"),
            repository.listBookshelf(BookshelfSort.ADDED).map { it.comic.id },
        )
        assertEquals(
            listOf("b", "a", "c", "d"),
            repository.listBookshelf(BookshelfSort.TITLE).map { it.comic.id },
        )

        val recent = repository.getBookshelfItem("dongman", "b")!!
        assertEquals(500L, recent.lastReadAt)
        assertEquals("cb", recent.history!!.chapterId)
        assertEquals(2, recent.history!!.pageIndex)
        assertEquals(10, recent.history!!.pageCount)
        assertEquals(0, recent.history!!.verticalOffset)
        assertTrue(recent.hasProgress)
        assertTrue(recent.isReading)
        assertNull(repository.getBookshelfItem("dongman", "d")!!.lastReadAt)

        // 默认参数：最近阅读 + 全部
        assertEquals(listOf("b", "a", "d", "c"), repository.listBookshelf().map { it.comic.id })
        // 未读项之间按加入时间降序
        assertEquals(
            listOf("d", "c"),
            repository.listBookshelf(BookshelfSort.RECENT_READ, BookshelfFilter.UNREAD).map { it.comic.id },
        )
        assertEquals(
            listOf("b", "a"),
            repository.listBookshelf(BookshelfSort.RECENT_READ, BookshelfFilter.READING).map { it.comic.id },
        )
    }

    @Test
    fun listBookshelfFiltersReadingAndUnreadIncludingProgressWithoutHistory() = runBlocking {
        val a = comic("a", "未读")
        val b = comic("b", "仅进度")
        val c = comic("c", "有历史")
        now = 100L
        repository.addToBookshelf(a)
        now = 200L
        repository.addToBookshelf(b)
        now = 300L
        repository.addToBookshelf(c)

        repository.saveProgress(update(b, chapter("b", "cb"), pageIndex = 2, updatedAt = 400L))
        repository.hideHistory("dongman", "b")
        repository.saveProgress(update(c, chapter("c", "cc"), pageIndex = 1, updatedAt = 450L))

        assertEquals(setOf("a", "b", "c"), repository.listBookshelf(filter = BookshelfFilter.ALL).map { it.comic.id }.toSet())
        assertEquals(
            setOf("b", "c"),
            repository.listBookshelf(filter = BookshelfFilter.READING).map { it.comic.id }.toSet(),
        )
        assertEquals(listOf("a"), repository.listBookshelf(filter = BookshelfFilter.UNREAD).map { it.comic.id })

        val bItem = repository.getBookshelfItem("dongman", "b")!!
        assertNull(bItem.lastReadAt)
        assertNull(bItem.history)
        assertTrue(bItem.hasProgress)
        assertTrue(bItem.isReading)

        repository.removeHistoryAndProgress("dongman", "b")
        assertEquals(
            setOf("c"),
            repository.listBookshelf(filter = BookshelfFilter.READING).map { it.comic.id }.toSet(),
        )
        assertEquals(
            setOf("a", "b"),
            repository.listBookshelf(filter = BookshelfFilter.UNREAD).map { it.comic.id }.toSet(),
        )
    }

    // ---------------------------------------------------------------------
    // 进度与历史
    // ---------------------------------------------------------------------

    @Test
    fun saveProgressWritesProgressAndHistoryWithMetadata() = runBlocking {
        val c = comic("m1", "进度作品")
        val ch = chapter("m1", "c1", title = "第一话", number = "1.5", pageCount = 10)
        repository.saveProgress(
            update(c, ch, pageIndex = 2, verticalOffset = 88, chapterIndex = 3, updatedAt = 1_234L),
        )

        val progress = repository.getProgressForChapter("dongman", "c1")
        assertNotNull(progress)
        assertEquals("m1", progress!!.mangaId)
        assertEquals("dongman", progress.sourceId)
        assertEquals(2, progress.pageIndex)
        assertEquals(10, progress.pageCount)
        assertEquals(88, progress.verticalOffset)
        assertFalse(progress.completed)
        assertFalse(progress.markedRead)
        assertFalse(progress.isRead)
        assertEquals(1_234L, progress.updatedAt)

        val allProgress = repository.getProgress("dongman", "m1")
        assertEquals(setOf("c1"), allProgress.keys)
        assertEquals(2, allProgress.getValue("c1").pageIndex)

        val history = repository.listHistory().single()
        assertEquals("dongman", history.sourceId)
        assertEquals("m1", history.mangaId)
        assertEquals("进度作品", history.comicTitle)
        assertEquals(c.author, history.comicAuthor)
        assertEquals(c.coverUrl, history.comicCoverUrl)
        assertEquals(c.description, history.comicDescription)
        assertEquals(c.status, history.comicStatus)
        assertEquals(c.tags, history.comicTags)
        assertEquals("c1", history.chapterId)
        assertEquals("第一话", history.chapterTitle)
        assertEquals("1.5", history.chapterNumber)
        assertEquals(3, history.chapterIndex)
        assertEquals(2, history.pageIndex)
        assertEquals(10, history.pageCount)
        assertEquals(88, history.verticalOffset)
        assertEquals(1_234L, history.updatedAt)
        assertFalse(history.inBookshelf)
        assertEquals("进度作品", history.comic.title)
        assertEquals("m1", history.comic.id)

        repository.addToBookshelf(c)
        assertTrue(repository.listHistory().single().inBookshelf)
        assertTrue(repository.getHistory("dongman", "m1")!!.inBookshelf)
        assertNull(repository.getHistory("dongman", "missing"))

        val item = repository.getBookshelfItem("dongman", "m1")!!
        assertEquals(1_234L, item.lastReadAt)
        assertEquals("c1", item.history!!.chapterId)
        assertEquals(2, item.history!!.pageIndex)
        assertEquals(10, item.history!!.pageCount)
        assertEquals(88, item.history!!.verticalOffset)
        assertEquals(1_234L, item.history!!.updatedAt)
    }

    @Test
    fun saveProgressClampsPagesMarksLastPageCompletedAndIgnoresInvalidUpdates() = runBlocking {
        val c = comic("m1", "边界")
        val ch = chapter("m1", "c1", pageCount = 5)
        repository.saveProgress(update(c, ch, pageIndex = -3, pageCount = 5, updatedAt = 100L))
        var p = repository.getProgressForChapter("dongman", "c1")!!
        assertEquals(0, p.pageIndex)
        assertFalse(p.completed)
        assertEquals(0, repository.listHistory().single().pageIndex)

        repository.saveProgress(update(c, ch, pageIndex = 99, pageCount = 5, updatedAt = 200L))
        p = repository.getProgressForChapter("dongman", "c1")!!
        assertEquals(4, p.pageIndex)
        assertTrue(p.completed)
        assertTrue(p.isRead)
        assertEquals(4, repository.listHistory().single().pageIndex)
        assertEquals(200L, repository.listHistory().single().updatedAt)

        // 忽略：chapterId 空白
        repository.saveProgress(update(c, ch.copy(id = "  "), pageIndex = 1, updatedAt = 300L))
        // 忽略：pageCount <= 0
        repository.saveProgress(update(c, ch.copy(id = "c2"), pageIndex = 1, pageCount = 0, updatedAt = 300L))
        repository.saveProgress(update(c, ch.copy(id = "c3"), pageIndex = 1, pageCount = -4, updatedAt = 300L))
        assertEquals(setOf("c1"), repository.getProgress("dongman", "m1").keys)
        assertEquals("c1", repository.listHistory().single().chapterId)
    }

    @Test
    fun completedIsStickyAndHistoryProtectionKeepsCompletedChapterPage() = runBlocking {
        val c = comic("m1", "回看")
        val ch = chapter("m1", "c1", pageCount = 10)
        repository.saveProgress(
            update(c, ch, pageIndex = 9, pageCount = 10, verticalOffset = 500, updatedAt = 100L),
        )
        assertTrue(repository.getProgressForChapter("dongman", "c1")!!.completed)
        assertEquals(9, repository.listHistory().single().pageIndex)

        // 已读完章节回看第 0 页：进度写 0，completed 保持；历史页码保留 9，但 updatedAt 刷新
        repository.saveProgress(
            update(c, ch, pageIndex = 0, pageCount = 10, verticalOffset = 0, updatedAt = 200L),
        )
        val progress = repository.getProgressForChapter("dongman", "c1")!!
        assertEquals(0, progress.pageIndex)
        assertTrue(progress.completed)
        val history = repository.listHistory().single()
        assertEquals("c1", history.chapterId)
        assertEquals(9, history.pageIndex)
        assertEquals(200L, history.updatedAt)

        // 回看中间页：不触发保护，历史页码跟随
        repository.saveProgress(
            update(c, ch, pageIndex = 3, pageCount = 10, verticalOffset = 30, updatedAt = 300L),
        )
        assertEquals(3, repository.listHistory().single().pageIndex)
        assertEquals(30, repository.listHistory().single().verticalOffset)
        assertTrue(repository.getProgressForChapter("dongman", "c1")!!.completed)

        // 页数变化时保护失效
        repository.saveProgress(
            update(c, ch, pageIndex = 0, pageCount = 8, verticalOffset = 0, updatedAt = 400L),
        )
        assertEquals(0, repository.listHistory().single().pageIndex)
        assertEquals(8, repository.listHistory().single().pageCount)
        assertEquals(8, repository.getProgressForChapter("dongman", "c1")!!.pageCount)
        assertTrue(repository.getProgressForChapter("dongman", "c1")!!.completed)
    }

    @Test
    fun historyProtectionRequiresSameChapterAndExistingHistory() = runBlocking {
        val c = comic("m1", "保护规则")
        val ch1 = chapter("m1", "c1", pageCount = 10)
        val ch2 = chapter("m1", "c2", pageCount = 10)
        repository.saveProgress(update(c, ch1, pageIndex = 9, pageCount = 10, updatedAt = 100L))
        assertEquals(9, repository.listHistory().single().pageIndex)

        // 历史指向另一章时，第 0 页正常写入
        repository.saveProgress(update(c, ch2, pageIndex = 0, pageCount = 10, updatedAt = 200L))
        var history = repository.listHistory().single()
        assertEquals("c2", history.chapterId)
        assertEquals(0, history.pageIndex)

        // 历史切回已完成的 c1 第 0 页，但原历史不是 c1 → 不保护
        repository.saveProgress(update(c, ch1, pageIndex = 0, pageCount = 10, updatedAt = 300L))
        history = repository.listHistory().single()
        assertEquals("c1", history.chapterId)
        assertEquals(0, history.pageIndex)
        assertTrue(repository.getProgressForChapter("dongman", "c1")!!.completed)

        // 隐藏历史后，c1 回看第 0 页无旧历史可保留 → 写 0
        repository.saveProgress(update(c, ch1, pageIndex = 9, pageCount = 10, updatedAt = 400L))
        assertEquals(9, repository.listHistory().single().pageIndex)
        repository.hideHistory("dongman", "m1")
        repository.saveProgress(update(c, ch1, pageIndex = 0, pageCount = 10, updatedAt = 500L))
        history = repository.listHistory().single()
        assertEquals("c1", history.chapterId)
        assertEquals(0, history.pageIndex)
        assertEquals(500L, history.updatedAt)
    }

    @Test
    fun historyOnlyOverwrittenByNewerOrEqualTimestamp() = runBlocking {
        val c = comic("m1", "时间戳")
        val ch1 = chapter("m1", "c1", number = "1")
        val ch2 = chapter("m1", "c2", number = "2")
        repository.saveProgress(update(c, ch2, pageIndex = 3, updatedAt = 500L))
        repository.saveProgress(update(c, ch1, pageIndex = 1, updatedAt = 400L))

        // 迟到的旧章节更新：进度照写，历史不变
        var current = repository.listHistory().single()
        assertEquals("c2", current.chapterId)
        assertEquals(3, current.pageIndex)
        assertEquals(500L, current.updatedAt)
        assertEquals(setOf("c1", "c2"), repository.getProgress("dongman", "m1").keys)
        assertEquals(1, repository.getProgressForChapter("dongman", "c1")!!.pageIndex)

        // 更新时间相同：允许覆盖
        repository.saveProgress(update(c, ch1, pageIndex = 5, updatedAt = 500L))
        current = repository.listHistory().single()
        assertEquals("c1", current.chapterId)
        assertEquals(5, current.pageIndex)
        assertEquals(500L, current.updatedAt)

        // 更新的时间：覆盖并刷新作品元数据
        val newerComic = c.copy(
            title = "新标题",
            author = "新作者",
            coverUrl = "https://example.com/new.jpg",
            description = "新简介",
            status = PublicationStatus.COMPLETED,
            tags = listOf("完结"),
        )
        repository.saveProgress(
            update(
                newerComic,
                ch2,
                pageIndex = 4,
                verticalOffset = 64,
                chapterIndex = 1,
                updatedAt = 700L,
            ),
        )
        current = repository.listHistory().single()
        assertEquals("c2", current.chapterId)
        assertEquals(4, current.pageIndex)
        assertEquals(700L, current.updatedAt)
        assertEquals("新标题", current.comicTitle)
        assertEquals("新作者", current.comicAuthor)
        assertEquals("https://example.com/new.jpg", current.comicCoverUrl)
        assertEquals("新简介", current.comicDescription)
        assertEquals(PublicationStatus.COMPLETED, current.comicStatus)
        assertEquals(listOf("完结"), current.comicTags)
        assertEquals(64, current.verticalOffset)
        assertEquals(1, current.chapterIndex)
        assertEquals("2", current.chapterNumber)

        // 再写更旧时间：历史被忽略，但对应章节进度仍写入
        repository.saveProgress(update(c, ch1, pageIndex = 6, updatedAt = 650L))
        current = repository.listHistory().single()
        assertEquals("c2", current.chapterId)
        assertEquals(4, current.pageIndex)
        assertEquals(700L, current.updatedAt)
        assertEquals(6, repository.getProgressForChapter("dongman", "c1")!!.pageIndex)
    }

    @Test
    fun listHistoryOrdersByUpdatedAtDescending() = runBlocking {
        val a = comic("a", "作品A")
        val b = comic("b", "作品B")
        val cComic = comic("c", "作品C")
        repository.saveProgress(update(a, chapter("a", "ca"), pageIndex = 1, updatedAt = 100L))
        repository.saveProgress(update(cComic, chapter("c", "cc"), pageIndex = 1, updatedAt = 300L))
        repository.saveProgress(update(b, chapter("b", "cb"), pageIndex = 1, updatedAt = 200L))
        assertEquals(listOf("c", "b", "a"), repository.listHistory().map { it.mangaId })

        repository.saveProgress(update(a, chapter("a", "ca2"), pageIndex = 2, updatedAt = 400L))
        assertEquals(listOf("a", "c", "b"), repository.listHistory().map { it.mangaId })
    }

    @Test
    fun hideHistoryKeepsProgressAndBookshelf() = runBlocking {
        val c = comic("m1", "隐藏历史")
        val ch = chapter("m1", "c1", pageCount = 10)
        repository.addToBookshelf(c)
        repository.saveProgress(update(c, ch, pageIndex = 4, verticalOffset = 40, updatedAt = 100L))

        repository.hideHistory("dongman", "m1")
        assertTrue(repository.listHistory().isEmpty())
        assertNull(repository.getHistory("dongman", "m1"))
        val progress = repository.getProgressForChapter("dongman", "c1")!!
        assertEquals(4, progress.pageIndex)
        assertEquals(40, progress.verticalOffset)

        val item = repository.getBookshelfItem("dongman", "m1")!!
        assertNull(item.lastReadAt)
        assertNull(item.history)
        assertTrue(item.hasProgress)
        assertEquals(listOf("m1"), repository.listBookshelf(filter = BookshelfFilter.READING).map { it.comic.id })
        assertTrue(repository.listBookshelf(filter = BookshelfFilter.UNREAD).isEmpty())

        // 继续阅读会重新生成历史
        repository.saveProgress(update(c, ch, pageIndex = 5, updatedAt = 200L))
        assertEquals(5, repository.listHistory().single().pageIndex)
        assertEquals("c1", repository.getBookshelfItem("dongman", "m1")!!.history!!.chapterId)
        assertEquals(200L, repository.getBookshelfItem("dongman", "m1")!!.lastReadAt)
    }

    @Test
    fun removeHistoryAndProgressOnlyAffectsSelectedTitle() = runBlocking {
        val a = comic("a", "作品A")
        val b = comic("b", "作品B")
        repository.addToBookshelf(a)
        repository.addToBookshelf(b)
        repository.upsertComicCache(a, listOf(chapter("a", "ca1")))
        repository.upsertComicCache(b, listOf(chapter("b", "cb1")))
        repository.saveProgress(update(a, chapter("a", "ca1"), pageIndex = 2, updatedAt = 100L))
        repository.saveProgress(update(a, chapter("a", "ca2"), pageIndex = 1, updatedAt = 150L))
        repository.saveProgress(update(b, chapter("b", "cb1"), pageIndex = 3, updatedAt = 200L))
        repository.addSearchQuery("保留的搜索")

        repository.removeHistoryAndProgress("dongman", "a")
        val remainingHistory = repository.listHistory().single()
        assertEquals("b", remainingHistory.mangaId)
        assertTrue(remainingHistory.inBookshelf)
        assertTrue(repository.getProgress("dongman", "a").isEmpty())
        assertNull(repository.getProgressForChapter("dongman", "ca1"))
        assertEquals(1, repository.getProgress("dongman", "b").size)
        assertEquals(3, repository.getProgressForChapter("dongman", "cb1")!!.pageIndex)
        assertTrue(repository.isInBookshelf("dongman", "a"))
        assertTrue(repository.isInBookshelf("dongman", "b"))
        assertNotNull(repository.getCachedComic("dongman", "a"))
        assertEquals(listOf("保留的搜索"), repository.getSearchHistory().map { it.query })
    }

    @Test
    fun clearHistoryAndProgressKeepsBookshelfCacheAndSearchHistory() = runBlocking {
        val a = comic("a", "作品A")
        val b = comic("b", "作品B")
        val chaptersA = listOf(chapter("a", "ca1"), chapter("a", "ca2", pageCount = 7))
        repository.addToBookshelf(a)
        repository.addToBookshelf(b)
        repository.upsertComicCache(a, chaptersA)
        repository.upsertComicCache(b)
        repository.saveProgress(update(a, chapter("a", "ca1"), pageIndex = 2, updatedAt = 100L))
        repository.saveProgress(update(b, chapter("b", "cb1"), pageIndex = 1, updatedAt = 200L))
        repository.addSearchQuery("abc")

        repository.clearHistoryAndProgress()
        assertTrue(repository.listHistory().isEmpty())
        assertTrue(repository.getProgress("dongman", "a").isEmpty())
        assertTrue(repository.getProgress("dongman", "b").isEmpty())
        assertEquals(setOf("a", "b"), repository.listBookshelf().map { it.comic.id }.toSet())
        assertEquals(chaptersA, repository.getCachedComic("dongman", "a")!!.chapters)
        assertNotNull(repository.getCachedComic("dongman", "b"))
        assertEquals(listOf("abc"), repository.getSearchHistory().map { it.query })

        // clearAllReadingProgress 与 clearHistoryAndProgress 语义一致
        repository.saveProgress(update(a, chapter("a", "ca1"), pageIndex = 4, updatedAt = 300L))
        repository.saveProgress(update(b, chapter("b", "cb1"), pageIndex = 2, updatedAt = 310L))
        repository.clearAllReadingProgress()
        assertTrue(repository.listHistory().isEmpty())
        assertTrue(repository.getProgress("dongman", "a").isEmpty())
        assertTrue(repository.getProgress("dongman", "b").isEmpty())
        assertEquals(2, repository.listBookshelf().size)
        assertEquals(listOf("abc"), repository.getSearchHistory().map { it.query })
    }

    // ---------------------------------------------------------------------
    // 手动标记已读
    // ---------------------------------------------------------------------

    @Test
    fun markChapterReadTrueSetsCompletedAndMarkedRead() = runBlocking {
        val c = comic("m1", "标记已读")
        now = 700L
        repository.markChapterRead(c, chapter("m1", "c1", pageCount = 0), true)
        var progress = repository.getProgressForChapter("dongman", "c1")!!
        assertTrue(progress.completed)
        assertTrue(progress.markedRead)
        assertTrue(progress.isRead)
        assertEquals(0, progress.pageCount)
        assertEquals(0, progress.pageIndex)
        assertEquals(0, progress.verticalOffset)
        assertEquals(700L, progress.updatedAt)
        assertTrue(repository.listHistory().isEmpty())

        // 已有进度、章节页数未知：保留现有 pageCount 并推进 pageIndex 到末页，保留偏移
        val chKnown = chapter("m1", "c2", pageCount = 12)
        repository.saveProgress(update(c, chKnown, pageIndex = 5, verticalOffset = 77, updatedAt = 100L))
        now = 800L
        repository.markChapterRead(c, chKnown.copy(pageCount = 0), true)
        progress = repository.getProgressForChapter("dongman", "c2")!!
        assertEquals(12, progress.pageCount)
        assertEquals(11, progress.pageIndex)
        assertEquals(77, progress.verticalOffset)
        assertTrue(progress.completed)
        assertTrue(progress.markedRead)
        assertEquals(800L, progress.updatedAt)
        // 手动标记不改写历史页码
        assertEquals(5, repository.listHistory().single().pageIndex)
        assertEquals(100L, repository.listHistory().single().updatedAt)

        // 新章节、页数已知：pageIndex = pageCount - 1
        now = 900L
        repository.markChapterRead(c, chapter("m1", "c3", pageCount = 5), true)
        progress = repository.getProgressForChapter("dongman", "c3")!!
        assertEquals(5, progress.pageCount)
        assertEquals(4, progress.pageIndex)
        assertTrue(progress.isRead)

        // 空白 chapterId 忽略
        repository.markChapterRead(c, chapter("m1", "  ", pageCount = 5), true)
        assertEquals(setOf("c1", "c2", "c3"), repository.getProgress("dongman", "m1").keys)
    }

    @Test
    fun markChapterReadFalseClearsStateAndResetsOnlyMatchingHistory() = runBlocking {
        val c = comic("m1", "标记未读")
        val ch1 = chapter("m1", "c1", pageCount = 10)
        val ch2 = chapter("m1", "c2", pageCount = 5)
        repository.saveProgress(update(c, ch1, pageIndex = 6, verticalOffset = 66, updatedAt = 100L))

        // ch2 已读，但历史仍指向 c1
        now = 150L
        repository.markChapterRead(c, ch2, true)
        assertTrue(repository.getProgressForChapter("dongman", "c2")!!.isRead)
        assertEquals("c1", repository.listHistory().single().chapterId)

        // 取消 c2 已读：c2 进度清零，c1 历史不受影响
        now = 200L
        repository.markChapterRead(c, ch2, false)
        var p2 = repository.getProgressForChapter("dongman", "c2")!!
        assertFalse(p2.completed)
        assertFalse(p2.markedRead)
        assertFalse(p2.isRead)
        assertEquals(0, p2.pageIndex)
        assertEquals(0, p2.verticalOffset)
        assertEquals(5, p2.pageCount)
        assertEquals(200L, p2.updatedAt)
        var history = repository.listHistory().single()
        assertEquals("c1", history.chapterId)
        assertEquals(6, history.pageIndex)
        assertEquals(66, history.verticalOffset)

        // 历史指向 c2 时取消已读：同步重置历史页码与偏移，历史行与时间不变
        repository.saveProgress(update(c, ch2, pageIndex = 4, verticalOffset = 50, updatedAt = 300L))
        history = repository.listHistory().single()
        assertEquals("c2", history.chapterId)
        assertEquals(4, history.pageIndex)
        now = 350L
        repository.markChapterRead(c, ch2, false)
        p2 = repository.getProgressForChapter("dongman", "c2")!!
        assertFalse(p2.isRead)
        assertEquals(0, p2.pageIndex)
        assertEquals(0, p2.verticalOffset)
        history = repository.listHistory().single()
        assertEquals("c2", history.chapterId)
        assertEquals(0, history.pageIndex)
        assertEquals(0, history.verticalOffset)
        assertEquals(300L, history.updatedAt)
        assertEquals(1, repository.listHistory().size)

        // 从未有进度的章节取消已读：不创建进度行
        now = 400L
        repository.markChapterRead(c, chapter("m1", "c3", pageCount = 5), false)
        assertNull(repository.getProgressForChapter("dongman", "c3"))
        assertEquals(setOf("c1", "c2"), repository.getProgress("dongman", "m1").keys)
    }

    @Test
    fun saveProgressPreservesCompletedFromManualMarkRead() = runBlocking {
        val c = comic("m1", "保持已读")
        val ch = chapter("m1", "c1", pageCount = 10)
        repository.markChapterRead(c, ch, true)
        repository.saveProgress(update(c, ch, pageIndex = 0, verticalOffset = 0, updatedAt = 500L))
        val progress = repository.getProgressForChapter("dongman", "c1")!!
        assertEquals(0, progress.pageIndex)
        assertTrue(progress.completed)
        assertTrue(progress.markedRead)
        // 历史首次创建，无旧历史可保护，写入第 0 页
        assertEquals(0, repository.listHistory().single().pageIndex)
        assertEquals(500L, repository.listHistory().single().updatedAt)
    }

    // ---------------------------------------------------------------------
    // 搜索历史
    // ---------------------------------------------------------------------

    @Test
    fun searchHistoryDeduplicatesMovesToTopAndIgnoresBlank() = runBlocking {
        now = 100L
        repository.addSearchQuery("  hello  ")
        now = 200L
        repository.addSearchQuery("world")
        now = 300L
        repository.addSearchQuery("hello")
        repository.addSearchQuery("   ")
        repository.addSearchQuery("")

        val history = repository.getSearchHistory()
        assertEquals(listOf("hello", "world"), history.map { it.query })
        assertEquals(300L, history[0].searchedAt)
        assertEquals(200L, history[1].searchedAt)
    }

    @Test
    fun searchHistoryIsCappedAtTwentyAndKeepsMostRecent() = runBlocking {
        for (i in 1..25) {
            now = 1_000L + i
            repository.addSearchQuery("q$i")
        }
        var history = repository.getSearchHistory()
        assertEquals(20, history.size)
        assertEquals("q25", history.first().query)
        assertEquals("q6", history.last().query)
        assertEquals((25 downTo 6).map { "q$it" }, history.map { it.query })

        now = 5_000L
        repository.addSearchQuery("q6")
        history = repository.getSearchHistory()
        assertEquals(20, history.size)
        assertEquals("q6", history.first().query)
        assertEquals(5_000L, history.first().searchedAt)
        assertEquals(1, history.count { it.query == "q6" })
        assertEquals("q25", history[1].query)
        assertEquals("q7", history.last().query)
        assertEquals(listOf("q6") + (7..25).map { "q$it" }.reversed(), history.map { it.query })
    }

    @Test
    fun searchHistoryOrderIsDeterministicWithSameTimestamp() = runBlocking {
        now = 500L
        repository.addSearchQuery("first")
        repository.addSearchQuery("second")
        repository.addSearchQuery("third")
        assertEquals(listOf("third", "second", "first"), repository.getSearchHistory().map { it.query })

        repository.addSearchQuery("first")
        assertEquals(listOf("first", "third", "second"), repository.getSearchHistory().map { it.query })

        for (i in 1..25) repository.addSearchQuery("same-$i")
        val queries = repository.getSearchHistory().map { it.query }
        assertEquals(20, queries.size)
        assertEquals("same-25", queries.first())
        assertEquals("same-6", queries.last())
    }

    @Test
    fun searchHistoryRemoveAndClear() = runBlocking {
        now = 100L
        repository.addSearchQuery("a")
        now = 200L
        repository.addSearchQuery("b")
        now = 300L
        repository.addSearchQuery("c")

        repository.removeSearchQuery("  b ")
        assertEquals(listOf("c", "a"), repository.getSearchHistory().map { it.query })
        repository.removeSearchQuery("不存在")
        assertEquals(listOf("c", "a"), repository.getSearchHistory().map { it.query })
        repository.removeSearchQuery("   ")
        assertEquals(2, repository.getSearchHistory().size)

        repository.clearSearchHistory()
        assertTrue(repository.getSearchHistory().isEmpty())

        now = 400L
        repository.addSearchQuery("d")
        assertEquals(listOf("d"), repository.getSearchHistory().map { it.query })
    }

    // ---------------------------------------------------------------------
    // 作品缓存
    // ---------------------------------------------------------------------

    @Test
    fun comicCachePreservesOrReplacesChapters() = runBlocking {
        val c = comic("m1", "缓存作品", sourceId = "mangadex")
        val ch1 = chapter("m1", "c1", number = "1", pageCount = 12, sourceId = "mangadex")
        val ch2 = chapter("m1", "c2", number = "2", pageCount = 18, sourceId = "mangadex")
        val ch3 = chapter("m1", "c3", number = "3", pageCount = 20, sourceId = "mangadex")

        assertNull(repository.getCachedComic("mangadex", "m1"))

        now = 100L
        repository.upsertComicCache(c, listOf(ch1, ch2))
        var cached = repository.getCachedComic("mangadex", "m1")!!
        assertEquals(c, cached.comic)
        assertEquals(listOf(ch1, ch2), cached.chapters)
        assertEquals(100L, cached.updatedAt)

        // chapters=null：保留章节缓存，只更新作品与时间
        now = 200L
        val renamed = c.copy(title = "缓存作品·新", latestChapter = "2", updatedAt = 9_999L)
        repository.upsertComicCache(renamed)
        cached = repository.getCachedComic("mangadex", "m1")!!
        assertEquals(renamed, cached.comic)
        assertEquals(listOf(ch1, ch2), cached.chapters)
        assertEquals(200L, cached.updatedAt)

        // 显式章节列表：整体替换
        now = 300L
        val replaced = renamed.copy(title = "缓存作品·再新")
        repository.upsertComicCache(replaced, listOf(ch3))
        cached = repository.getCachedComic("mangadex", "m1")!!
        assertEquals(replaced, cached.comic)
        assertEquals(listOf(ch3), cached.chapters)
        assertEquals(300L, cached.updatedAt)

        // 新作品 chapters=null：章节为空列表
        val other = comic("m2", "另一部", sourceId = "mangadex")
        now = 400L
        repository.upsertComicCache(other)
        cached = repository.getCachedComic("mangadex", "m2")!!
        assertEquals(other, cached.comic)
        assertTrue(cached.chapters.isEmpty())
        assertEquals(400L, cached.updatedAt)
        assertNull(repository.getCachedComic("mangadex", "missing"))
    }

    @Test
    fun updateCachedComicSummaryUpdatesLatestChapterAndOptionalTimestamp() = runBlocking {
        val c = comic("m1", "摘要更新", sourceId = "mangadex").copy(latestChapter = "1", updatedAt = 10L)
        val chapters = listOf(chapter("m1", "c1", pageCount = 12, sourceId = "mangadex"))
        now = 100L
        repository.upsertComicCache(c, chapters)

        now = 500L
        assertFalse(repository.updateCachedComicSummary("mangadex", "missing", "9", 99L))

        assertTrue(repository.updateCachedComicSummary("mangadex", "m1", "55", 9_999L))
        var cached = repository.getCachedComic("mangadex", "m1")!!
        assertEquals("55", cached.comic.latestChapter)
        assertEquals(9_999L, cached.comic.updatedAt)
        assertEquals(chapters, cached.chapters)
        assertEquals(100L, cached.updatedAt)

        // updatedAt=null：保留 Comic.updatedAt 原值
        assertTrue(repository.updateCachedComicSummary("mangadex", "m1", "60"))
        cached = repository.getCachedComic("mangadex", "m1")!!
        assertEquals("60", cached.comic.latestChapter)
        assertEquals(9_999L, cached.comic.updatedAt)
        assertEquals(chapters, cached.chapters)
        assertEquals(100L, cached.updatedAt)
    }

    // ---------------------------------------------------------------------
    // 快照
    // ---------------------------------------------------------------------

    @Test
    fun exportAndImportSnapshotReplacesAllReadingData() = runBlocking {
        val a = comic("a", "作品A")
        val ch = chapter("a", "ca1", pageCount = 10)
        now = 100L
        repository.addToBookshelf(a)
        repository.upsertComicCache(a, listOf(ch))
        repository.saveProgress(update(a, ch, pageIndex = 2, updatedAt = 150L))
        now = 200L
        repository.addSearchQuery("snap")
        val snapshot = repository.exportSnapshot()
        assertEquals(1, snapshot.bookshelf.size)
        assertEquals(1, snapshot.history.size)
        assertEquals(1, snapshot.progress.size)
        assertEquals(1, snapshot.comicCache.size)
        assertEquals(listOf("snap"), snapshot.searchHistory.map { it.query })

        // 改动后导入旧快照可完整恢复
        val b = comic("b", "作品B")
        repository.addToBookshelf(b)
        repository.saveProgress(update(b, chapter("b", "cb1"), pageIndex = 1, updatedAt = 300L))
        repository.clearSearchHistory()
        repository.upsertComicCache(b, listOf(chapter("b", "cb1")))

        repository.importSnapshot(snapshot)
        assertEquals(snapshot, repository.exportSnapshot())
        assertTrue(repository.isInBookshelf("dongman", "a"))
        assertFalse(repository.isInBookshelf("dongman", "b"))
        assertNull(repository.getProgressForChapter("dongman", "cb1"))
        assertNull(repository.getCachedComic("dongman", "b"))
        assertEquals(listOf("snap"), repository.getSearchHistory().map { it.query })
        assertTrue(repository.isInBookshelf("dongman", "a"))
    }

    @Test
    fun concurrentWritesAreSerializedSafely() = runBlocking {
        now = 100L
        (1..20).map { i ->
            async(Dispatchers.Default) {
                repository.addToBookshelf(comic("m$i", "作品$i"))
                repository.addSearchQuery("query-$i")
                repository.saveProgress(
                    update(comic("m$i", "作品$i"), chapter("m$i", "c$i"), pageIndex = 1, updatedAt = 100L + i),
                )
            }
        }.awaitAll()

        assertEquals(20, repository.listBookshelf().size)
        assertEquals(20, repository.listHistory().size)
        assertEquals(20, repository.getSearchHistory().size)
        assertTrue((1..20).all { repository.getProgressForChapter("dongman", "c$it")?.pageIndex == 1 })
    }

    @Test
    fun importSnapshotRollsBackOnInvalidRecord() = runBlocking {
        val a = comic("a", "原作品")
        now = 100L
        repository.addToBookshelf(a)
        repository.addSearchQuery("keep")
        val before = repository.exportSnapshot()

        val invalid = LibrarySnapshot(
            bookshelf = listOf(BookshelfRecord(comic = comic("b", "新作品"), addedAt = 200L)),
            history = listOf(
                HistoryRecord(
                    sourceId = "dongman",
                    mangaId = "b",
                    comicTitle = "新作品",
                    chapterId = "  ",
                    chapterTitle = "章节",
                    updatedAt = 300L,
                ),
            ),
        )
        try {
            repository.importSnapshot(invalid)
            fail("无效快照应导致导入失败")
        } catch (e: IllegalArgumentException) {
            assertTrue(!e.message.isNullOrBlank())
        }
        assertEquals(before, repository.exportSnapshot())
        assertTrue(repository.isInBookshelf("dongman", "a"))
        assertFalse(repository.isInBookshelf("dongman", "b"))
        assertEquals(listOf("keep"), repository.getSearchHistory().map { it.query })
    }

    // ---------------------------------------------------------------------
    // 批量标记已读 / 未读
    // ---------------------------------------------------------------------

    @Test
    fun markChaptersReadTrueAppliesSingleChapterSemanticsInOneTransaction() = runBlocking {
        val c = comic("m1", "批量已读")
        val ch1 = chapter("m1", "c1", pageCount = 8)
        repository.saveProgress(update(c, ch1, pageIndex = 3, verticalOffset = 33, updatedAt = 100L))

        now = 500L
        repository.markChaptersRead(
            c,
            listOf(
                chapter("m1", "c1", pageCount = 0),
                chapter("m1", "c2", pageCount = 5),
                chapter("m1", "c3", pageCount = 4),
                chapter("m1", "  ", pageCount = 9),
            ),
            read = true,
        )

        val progress = repository.getProgress("dongman", "m1")
        assertEquals(setOf("c1", "c2", "c3"), progress.keys)
        val p1 = progress.getValue("c1")
        assertTrue(p1.completed)
        assertTrue(p1.markedRead)
        assertEquals(8, p1.pageCount)
        assertEquals(7, p1.pageIndex)
        assertEquals(33, p1.verticalOffset)
        assertEquals(500L, p1.updatedAt)
        val p2 = progress.getValue("c2")
        assertTrue(p2.isRead)
        assertEquals(5, p2.pageCount)
        assertEquals(4, p2.pageIndex)
        assertEquals(500L, p2.updatedAt)
        val p3 = progress.getValue("c3")
        assertTrue(p3.isRead)
        assertEquals(4, p3.pageCount)
        assertEquals(3, p3.pageIndex)
        assertEquals(500L, p3.updatedAt)

        // 手动批量标记不改写历史页码/偏移/时间
        val history = repository.listHistory().single()
        assertEquals("c1", history.chapterId)
        assertEquals(3, history.pageIndex)
        assertEquals(33, history.verticalOffset)
        assertEquals(100L, history.updatedAt)

        // 章节页数大于现有进度时取较大值，已有 pageIndex 不被回退
        now = 600L
        repository.markChaptersRead(c, listOf(chapter("m1", "c2", pageCount = 20)), true)
        val p2b = repository.getProgressForChapter("dongman", "c2")!!
        assertEquals(20, p2b.pageCount)
        assertEquals(19, p2b.pageIndex)
        assertEquals(600L, p2b.updatedAt)
    }

    @Test
    fun markChaptersReadFalseClearsStateAndResetsOnlyMatchingHistory() = runBlocking {
        val c = comic("m1", "批量未读")
        val ch1 = chapter("m1", "c1", pageCount = 10)
        val ch2 = chapter("m1", "c2", pageCount = 5)
        val ch3 = chapter("m1", "c3", pageCount = 4)
        repository.saveProgress(update(c, ch1, pageIndex = 6, verticalOffset = 66, updatedAt = 100L))

        now = 150L
        repository.markChaptersRead(c, listOf(ch1, ch2, ch3), true)
        assertTrue(repository.getProgress("dongman", "m1").values.all { it.isRead })
        var history = repository.listHistory().single()
        assertEquals("c1", history.chapterId)
        assertEquals(6, history.pageIndex)
        assertEquals(66, history.verticalOffset)

        // 历史改指向 c2
        repository.saveProgress(update(c, ch2, pageIndex = 4, verticalOffset = 44, updatedAt = 300L))
        history = repository.listHistory().single()
        assertEquals("c2", history.chapterId)

        now = 350L
        repository.markChaptersRead(c, listOf(ch1, ch2, ch3, chapter("m1", "  ", pageCount = 9)), false)
        val progress = repository.getProgress("dongman", "m1")
        assertEquals(setOf("c1", "c2", "c3"), progress.keys)
        val p1 = progress.getValue("c1")
        assertFalse(p1.completed)
        assertFalse(p1.markedRead)
        assertFalse(p1.isRead)
        assertEquals(0, p1.pageIndex)
        assertEquals(0, p1.verticalOffset)
        assertEquals(10, p1.pageCount)
        assertEquals(350L, p1.updatedAt)
        val p2 = progress.getValue("c2")
        assertFalse(p2.isRead)
        assertEquals(0, p2.pageIndex)
        assertEquals(0, p2.verticalOffset)
        assertEquals(5, p2.pageCount)
        assertEquals(350L, p2.updatedAt)
        val p3 = progress.getValue("c3")
        assertFalse(p3.isRead)
        assertEquals(0, p3.pageIndex)
        assertEquals(4, p3.pageCount)

        history = repository.listHistory().single()
        assertEquals("c2", history.chapterId)
        assertEquals(0, history.pageIndex)
        assertEquals(0, history.verticalOffset)
        assertEquals(300L, history.updatedAt)

        // 从未有进度的章节取消已读：不创建进度行
        now = 400L
        repository.markChaptersRead(c, listOf(chapter("m1", "c4", pageCount = 5)), false)
        assertNull(repository.getProgressForChapter("dongman", "c4"))
        assertEquals(setOf("c1", "c2", "c3"), repository.getProgress("dongman", "m1").keys)

        // 历史指向未被操作的章节时不受影响
        val d = comic("m2", "另一部")
        val d1 = chapter("m2", "d1", pageCount = 10)
        repository.saveProgress(update(d, d1, pageIndex = 5, verticalOffset = 55, updatedAt = 500L))
        now = 550L
        repository.markChaptersRead(d, listOf(chapter("m2", "d2", pageCount = 5)), false)
        val unaffected = repository.listHistory().first { it.mangaId == "m2" }
        assertEquals("d1", unaffected.chapterId)
        assertEquals(5, unaffected.pageIndex)
        assertEquals(55, unaffected.verticalOffset)
        assertEquals(500L, unaffected.updatedAt)
    }

    @Test
    fun markChaptersReadEmptyOrBlankListIsNoOp() = runBlocking {
        val c = comic("m1", "空批量")
        now = 100L
        repository.markChaptersRead(c, emptyList(), true)
        repository.markChaptersRead(c, emptyList(), false)
        repository.markChaptersRead(c, listOf(chapter("m1", "  "), chapter("m1", "")), true)
        assertTrue(repository.getProgress("dongman", "m1").isEmpty())
        assertTrue(repository.listHistory().isEmpty())
    }

    @Test
    fun markChaptersReadDeduplicatesIdsAndAliasDelegates() = runBlocking {
        val c = comic("m1", "去重")
        val ch1 = chapter("m1", "c1", pageCount = 6)
        val ch2 = chapter("m1", "c2", pageCount = 3)
        now = 250L
        repository.markAllChaptersRead(c, listOf(ch1, ch1, ch2, ch1), true)

        val progress = repository.getProgress("dongman", "m1")
        assertEquals(setOf("c1", "c2"), progress.keys)
        assertEquals(2, progress.size)
        assertTrue(progress.values.all { it.isRead })
        assertTrue(progress.values.all { it.updatedAt == 250L })
        assertEquals(6, progress.getValue("c1").pageCount)
        assertEquals(5, progress.getValue("c1").pageIndex)
        assertTrue(repository.listHistory().isEmpty())

        now = 300L
        repository.markAllChaptersRead(c, listOf(ch1, ch1, ch2), false)
        val cleared = repository.getProgress("dongman", "m1")
        assertEquals(setOf("c1", "c2"), cleared.keys)
        assertTrue(cleared.values.all { !it.isRead && it.pageIndex == 0 && it.verticalOffset == 0 })
        assertTrue(cleared.values.all { it.updatedAt == 300L })
        assertTrue(repository.listHistory().isEmpty())
    }
}
