package com.baimiao.desktop.data.db

import com.baimiao.desktop.core.model.Chapter
import com.baimiao.desktop.core.model.Comic
import com.baimiao.desktop.core.model.ContentRating
import com.baimiao.desktop.core.model.PublicationStatus
import com.baimiao.desktop.data.sync.SyncBookshelfRow
import com.baimiao.desktop.data.sync.SyncComic
import com.baimiao.desktop.data.sync.SyncException
import com.baimiao.desktop.data.sync.SyncHistoryRow
import com.baimiao.desktop.data.sync.SyncProgressRow
import com.baimiao.desktop.data.sync.SyncTableCounts
import com.baimiao.desktop.data.sync.SyncTables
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

class SyncRepositoryTest {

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

    private fun comic(
        id: String,
        title: String,
        sourceId: String = "dongman",
    ) = Comic(
        sourceId = sourceId,
        id = id,
        title = title,
        altTitle = "别名$id",
        description = "简介$id",
        coverUrl = "https://example.test/$id.jpg",
        author = "作者$id",
        artist = "画师$id",
        status = PublicationStatus.ONGOING,
        contentRating = ContentRating.SUGGESTIVE,
        tags = listOf("标签$id"),
        year = 2024,
        originalLanguage = "zh",
        availableLanguages = listOf("zh", "en"),
        latestChapter = "第 1 话",
        followedCount = 12,
        updatedAt = 8_888L,
    )

    private fun chapter(
        mangaId: String,
        id: String,
        title: String = "章节$id",
        number: String? = "1",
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

    private fun progressUpdate(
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

    private fun syncComic(
        id: String,
        title: String,
        status: String = "ongoing",
        contentRating: String = "safe",
        sourceId: String = "dongman",
    ) = SyncComic(
        sourceId = sourceId,
        id = id,
        title = title,
        altTitle = "云端别名$id",
        description = "云端简介$id",
        coverUrl = "https://example.test/cloud/$id.jpg",
        author = "云端作者$id",
        artist = "云端画师$id",
        status = status,
        contentRating = contentRating,
        tags = listOf("云端标签$id"),
        year = 2025,
        originalLanguage = "ja",
        availableLanguages = listOf("zh", "ja"),
        latestChapter = "第 9 话",
        followedCount = 99,
        updatedAt = 7_777L,
    )

    @Test
    fun exportSyncTablesConvertsWireEnumsMapsHistoryAndSortsByPrimaryKey() {
        runBlocking {
            now = 100L
            repository.addToBookshelf(comic("b", "作品B"))
            now = 200L
            repository.addToBookshelf(comic("a", "作品A"))
            now = 300L
            repository.addToBookshelf(comic("c", "作品C", sourceId = "mangadex"))

            val historyComic = comic("b", "作品B").copy(
                status = PublicationStatus.COMPLETED,
                contentRating = ContentRating.EROTICA,
                tags = listOf("奇幻", "冒险"),
            )
            val historyChapter = chapter("b", "ch-b", title = "第二话", number = "2", pageCount = 10)
            repository.saveProgress(
                progressUpdate(
                    comic = historyComic,
                    chapter = historyChapter,
                    pageIndex = 3,
                    pageCount = 10,
                    verticalOffset = 77,
                    chapterIndex = 2,
                    chapterNumber = "2",
                    updatedAt = 1_234L,
                ),
            )

            val tables = repository.exportSyncTables()

            assertEquals(
                listOf("dongman" to "a", "dongman" to "b", "mangadex" to "c"),
                tables.bookshelf.map { it.comic.sourceId to it.comic.id },
            )
            val shelfB = tables.bookshelf.first { it.comic.id == "b" }
            assertEquals("作品B", shelfB.comic.title)
            assertEquals("ongoing", shelfB.comic.status)
            assertEquals("suggestive", shelfB.comic.contentRating)
            assertEquals(listOf("标签b"), shelfB.comic.tags)
            assertEquals(2024, shelfB.comic.year)
            assertEquals("zh", shelfB.comic.originalLanguage)
            assertEquals(listOf("zh", "en"), shelfB.comic.availableLanguages)
            assertEquals("第 1 话", shelfB.comic.latestChapter)
            assertEquals(12, shelfB.comic.followedCount)
            assertEquals(8_888L, shelfB.comic.updatedAt)
            assertEquals(100L, shelfB.addedAt)
            assertEquals(100L, shelfB.updatedAt)

            val history = tables.history.single()
            assertEquals("dongman", history.sourceId)
            assertEquals("b", history.mangaId)
            assertEquals("作品B", history.comicTitle)
            assertEquals("作者b", history.comicAuthor)
            assertEquals("https://example.test/b.jpg", history.comicCoverUrl)
            assertEquals("简介b", history.comicDescription)
            assertEquals("completed", history.comicStatus)
            assertEquals(listOf("奇幻", "冒险"), history.comicTags)
            assertEquals("ch-b", history.chapterId)
            assertEquals("第二话", history.chapterTitle)
            assertEquals("2", history.chapterNumber)
            assertEquals(2, history.chapterIndex)
            assertEquals(3, history.pageIndex)
            assertEquals(10, history.pageCount)
            assertEquals(77, history.verticalOffset)
            assertEquals(1_234L, history.updatedAt)

            val progress = tables.chapterProgress.single()
            assertEquals("dongman", progress.sourceId)
            assertEquals("ch-b", progress.chapterId)
            assertEquals("b", progress.mangaId)
            assertEquals("作品B", progress.mangaTitle)
            assertEquals("第二话", progress.chapterTitle)
            assertEquals(3, progress.pageIndex)
            assertEquals(10, progress.pageCount)
            assertEquals(77, progress.verticalOffset)
            assertFalse(progress.completed)
            assertFalse(progress.markedRead)
            assertEquals(1_234L, progress.updatedAt)
        }
    }

    @Test
    fun exportSyncTablesResolvesProgressTitlesFromCacheAndFallsBackToEmpty() {
        runBlocking {
            val cachedComic = comic("m-cache", "缓存作品")
            val cachedChapters = listOf(
                chapter("m-cache", "ch-cache-1", title = "缓存第一话", pageCount = 10),
                chapter("m-cache", "ch-cache-2", title = "缓存第二话", pageCount = 12),
            )
            repository.upsertComicCache(cachedComic, cachedChapters)
            repository.saveProgress(
                progressUpdate(
                    comic = cachedComic,
                    chapter = cachedChapters[1],
                    pageIndex = 4,
                    pageCount = 12,
                    verticalOffset = 40,
                    chapterIndex = 1,
                    updatedAt = 2_000L,
                ),
            )
            repository.hideHistory("dongman", "m-cache")

            val noCacheComic = comic("m-nocache", "无缓存作品")
            val noCacheChapter = chapter("m-nocache", "ch-nocache", title = "无缓存章节", pageCount = 8)
            repository.saveProgress(
                progressUpdate(
                    comic = noCacheComic,
                    chapter = noCacheChapter,
                    pageIndex = 1,
                    pageCount = 8,
                    updatedAt = 2_100L,
                ),
            )
            repository.hideHistory("dongman", "m-nocache")

            val progressRows = repository.exportSyncTables().chapterProgress
            assertEquals(
                listOf("dongman" to "ch-cache-2", "dongman" to "ch-nocache"),
                progressRows.map { it.sourceId to it.chapterId },
            )
            val cachedProgress = progressRows.first { it.chapterId == "ch-cache-2" }
            assertEquals("缓存作品", cachedProgress.mangaTitle)
            assertEquals("缓存第二话", cachedProgress.chapterTitle)
            assertEquals(4, cachedProgress.pageIndex)
            assertEquals(12, cachedProgress.pageCount)
            assertEquals(40, cachedProgress.verticalOffset)
            assertEquals(2_000L, cachedProgress.updatedAt)

            val noCacheProgress = progressRows.first { it.chapterId == "ch-nocache" }
            assertEquals("", noCacheProgress.mangaTitle)
            assertEquals("", noCacheProgress.chapterTitle)
            assertEquals("m-nocache", noCacheProgress.mangaId)
        }
    }

    @Test
    fun exportSyncTablesWithHistoryPointingAnotherChapterUsesCacheOnlyForChapterTitle() {
        runBlocking {
            val c = comic("m-mixed", "混合作品")
            val ch1 = chapter("m-mixed", "ch-1", title = "第一章", pageCount = 10)
            val ch2 = chapter("m-mixed", "ch-2", title = "第二章", pageCount = 10)
            repository.upsertComicCache(c, listOf(ch1, ch2))
            repository.saveProgress(
                progressUpdate(comic = c, chapter = ch1, pageIndex = 5, pageCount = 10, updatedAt = 100L),
            )
            // 历史指向 ch-2，进度 ch-1 仍在；ch-1 标题只能来自缓存
            repository.saveProgress(
                progressUpdate(comic = c, chapter = ch2, pageIndex = 2, pageCount = 10, updatedAt = 200L),
            )
            val progress = repository.exportSyncTables().chapterProgress.first { it.chapterId == "ch-1" }
            assertEquals("混合作品", progress.mangaTitle)
            assertEquals("第一章", progress.chapterTitle)
        }
    }

    @Test
    fun mergeSyncTablesAppliesStrictLwwPerTableAndPreservesOtherTables() {
        runBlocking {
            // 准备非同步表数据，合并后必须保持不变
            repository.addSearchQuery("保留搜索")
            val cacheComic = comic("cache-1", "缓存作品")
            val cacheChapters = listOf(chapter("cache-1", "cache-ch-1", title = "缓存章节"))
            now = 900L
            repository.upsertComicCache(cacheComic, cacheChapters)
            val cachedBefore = repository.getCachedComic("dongman", "cache-1")
            assertNotNull(cachedBefore)

            // 本地三表：全部 updatedAt=500
            now = 500L
            for (id in listOf("b-older", "b-equal", "b-newer")) {
                repository.addToBookshelf(comic(id, "本地$id"))
            }
            for (mangaId in listOf("h-older", "h-equal", "h-newer")) {
                repository.saveProgress(
                    progressUpdate(
                        comic = comic(mangaId, "本地历史-$mangaId"),
                        chapter = chapter(mangaId, "c-$mangaId", title = "本地章节-$mangaId", pageCount = 10),
                        pageIndex = 2,
                        pageCount = 10,
                        verticalOffset = 20,
                        chapterIndex = 1,
                        updatedAt = 500L,
                    ),
                )
            }
            // 清理历史新建产生的额外书架/缓存无影响
            now = 950L
            val countsBefore = repository.exportSyncTables()
            assertEquals(
                listOf("b-equal", "b-newer", "b-older"),
                countsBefore.bookshelf.map { it.comic.id }.sorted(),
            )

            val incoming = SyncTables(
                bookshelf = listOf(
                    SyncBookshelfRow(
                        comic = syncComic("b-older", "云端旧"),
                        addedAt = 901L,
                        updatedAt = 400L,
                    ),
                    SyncBookshelfRow(
                        comic = syncComic("b-equal", "云端平局"),
                        addedAt = 902L,
                        updatedAt = 500L,
                    ),
                    SyncBookshelfRow(
                        comic = syncComic(
                            id = "b-newer",
                            title = "云端新",
                            status = "completed",
                            contentRating = "erotica",
                        ),
                        addedAt = 903L,
                        updatedAt = 600L,
                    ),
                    SyncBookshelfRow(
                        comic = syncComic("b-fresh", "云端新增"),
                        addedAt = 904L,
                        updatedAt = 700L,
                    ),
                ),
                history = listOf(
                    SyncHistoryRow(
                        sourceId = "dongman",
                        mangaId = "h-older",
                        comicTitle = "云端旧历史",
                        comicStatus = "completed",
                        chapterId = "cloud-c1",
                        chapterTitle = "云端章节",
                        pageIndex = 9,
                        pageCount = 10,
                        updatedAt = 400L,
                    ),
                    SyncHistoryRow(
                        sourceId = "dongman",
                        mangaId = "h-equal",
                        comicTitle = "云端平局历史",
                        chapterId = "cloud-c2",
                        chapterTitle = "云端章节",
                        pageIndex = 0,
                        pageCount = 0,
                        updatedAt = 500L,
                    ),
                    SyncHistoryRow(
                        sourceId = "dongman",
                        mangaId = "h-newer",
                        comicTitle = "云端新历史",
                        comicAuthor = "云端作者",
                        comicCoverUrl = "https://example.test/new.jpg",
                        comicDescription = "云端简介",
                        comicStatus = "completed",
                        comicTags = listOf("云端"),
                        chapterId = "c-h-newer-new",
                        chapterTitle = "云端新章节",
                        chapterNumber = "9",
                        chapterIndex = 4,
                        pageIndex = 7,
                        pageCount = 10,
                        verticalOffset = 70,
                        updatedAt = 600L,
                    ),
                    SyncHistoryRow(
                        sourceId = "dongman",
                        mangaId = "h-fresh",
                        comicTitle = "云端新增历史",
                        chapterId = "c-fresh",
                        chapterTitle = "新增章节",
                        pageIndex = 1,
                        pageCount = 5,
                        updatedAt = 700L,
                    ),
                ),
                chapterProgress = listOf(
                    SyncProgressRow(
                        sourceId = "dongman",
                        chapterId = "c-h-older",
                        mangaId = "h-older",
                        mangaTitle = "云端旧进度",
                        chapterTitle = "云端章节",
                        pageIndex = 9,
                        pageCount = 10,
                        verticalOffset = 99,
                        completed = true,
                        markedRead = true,
                        updatedAt = 400L,
                    ),
                    SyncProgressRow(
                        sourceId = "dongman",
                        chapterId = "c-h-equal",
                        mangaId = "h-equal",
                        mangaTitle = "云端平局进度",
                        chapterTitle = "云端章节",
                        pageIndex = 8,
                        pageCount = 10,
                        verticalOffset = 88,
                        completed = true,
                        markedRead = true,
                        updatedAt = 500L,
                    ),
                    SyncProgressRow(
                        sourceId = "dongman",
                        chapterId = "c-h-newer",
                        mangaId = "h-newer",
                        mangaTitle = "云端新进度",
                        chapterTitle = "云端新章节",
                        pageIndex = 6,
                        pageCount = 10,
                        verticalOffset = 60,
                        completed = true,
                        markedRead = true,
                        updatedAt = 600L,
                    ),
                    SyncProgressRow(
                        sourceId = "dongman",
                        chapterId = "c-fresh",
                        mangaId = "h-fresh",
                        mangaTitle = "云端新增进度",
                        chapterTitle = "新增章节",
                        pageIndex = 2,
                        pageCount = 5,
                        verticalOffset = 15,
                        completed = false,
                        markedRead = true,
                        updatedAt = 700L,
                    ),
                ),
            )

            val counts = repository.mergeSyncTables(incoming)
            assertEquals(SyncTableCounts(bookshelf = 4, history = 4, chapterProgress = 4), counts)

            // 书架 LWW：旧/相等保留本地，新整行覆盖（含 addedAt），不存在插入
            val olderItem = repository.getBookshelfItem("dongman", "b-older")!!
            assertEquals("本地b-older", olderItem.comic.title)
            assertEquals(500L, olderItem.addedAt)
            val equalItem = repository.getBookshelfItem("dongman", "b-equal")!!
            assertEquals("本地b-equal", equalItem.comic.title)
            assertEquals(500L, equalItem.addedAt)
            val newerItem = repository.getBookshelfItem("dongman", "b-newer")!!
            assertEquals("云端新", newerItem.comic.title)
            assertEquals(PublicationStatus.COMPLETED, newerItem.comic.status)
            assertEquals(ContentRating.EROTICA, newerItem.comic.contentRating)
            assertEquals("云端别名b-newer", newerItem.comic.altTitle)
            assertEquals(903L, newerItem.addedAt)
            val freshItem = repository.getBookshelfItem("dongman", "b-fresh")!!
            assertEquals("云端新增", freshItem.comic.title)
            assertEquals(904L, freshItem.addedAt)

            val tablesAfter = repository.exportSyncTables()
            assertEquals(600L, tablesAfter.bookshelf.first { it.comic.id == "b-newer" }.updatedAt)
            assertEquals(700L, tablesAfter.bookshelf.first { it.comic.id == "b-fresh" }.updatedAt)
            assertEquals("completed", tablesAfter.bookshelf.first { it.comic.id == "b-newer" }.comic.status)
            assertEquals("erotica", tablesAfter.bookshelf.first { it.comic.id == "b-newer" }.comic.contentRating)

            // 桌面 comic_json 仍使用内部枚举大写名，而非 wire 小写
            val rawComicJson = db.read { conn ->
                conn.prepareStatement("SELECT comic_json FROM bookshelf WHERE source_id = ? AND manga_id = ?").use { st ->
                    st.setString(1, "dongman")
                    st.setString(2, "b-newer")
                    st.executeQuery().use { rs -> if (rs.next()) rs.getString(1) else null }
                }
            }
            assertNotNull(rawComicJson)
            assertTrue(rawComicJson!!.contains("\"status\":\"COMPLETED\""))
            assertTrue(rawComicJson.contains("\"contentRating\":\"EROTICA\""))

            // 历史 LWW
            val historyByManga = tablesAfter.history.associateBy { it.mangaId }
            assertEquals("本地历史-h-older", historyByManga.getValue("h-older").comicTitle)
            assertEquals("c-h-older", historyByManga.getValue("h-older").chapterId)
            assertEquals("本地历史-h-equal", historyByManga.getValue("h-equal").comicTitle)
            val newerHistory = historyByManga.getValue("h-newer")
            assertEquals("云端新历史", newerHistory.comicTitle)
            assertEquals("completed", newerHistory.comicStatus)
            assertEquals("c-h-newer-new", newerHistory.chapterId)
            assertEquals(4, newerHistory.chapterIndex)
            assertEquals(7, newerHistory.pageIndex)
            assertEquals(70, newerHistory.verticalOffset)
            assertEquals(600L, newerHistory.updatedAt)
            val freshHistory = historyByManga.getValue("h-fresh")
            assertEquals("云端新增历史", freshHistory.comicTitle)
            assertEquals(700L, freshHistory.updatedAt)

            // 进度 LWW
            val progressByChapter = tablesAfter.chapterProgress.associateBy { it.chapterId }
            val olderProgress = progressByChapter.getValue("c-h-older")
            assertEquals(2, olderProgress.pageIndex)
            assertEquals(20, olderProgress.verticalOffset)
            assertFalse(olderProgress.completed)
            assertFalse(olderProgress.markedRead)
            assertEquals("c-h-equal", progressByChapter.getValue("c-h-equal").chapterId)
            assertEquals(2, progressByChapter.getValue("c-h-equal").pageIndex)
            assertFalse(progressByChapter.getValue("c-h-equal").completed)
            val newerProgress = progressByChapter.getValue("c-h-newer")
            assertEquals(6, newerProgress.pageIndex)
            assertEquals(60, newerProgress.verticalOffset)
            assertTrue(newerProgress.completed)
            assertTrue(newerProgress.markedRead)
            assertEquals(600L, newerProgress.updatedAt)
            assertEquals("新增章节", progressByChapter.getValue("c-fresh").chapterTitle)
            assertEquals(700L, progressByChapter.getValue("c-fresh").updatedAt)

            // 非同步表未被触碰
            assertEquals(listOf("保留搜索"), repository.getSearchHistory().map { it.query })
            val cachedAfter = repository.getCachedComic("dongman", "cache-1")
            assertEquals(cachedBefore, cachedAfter)
        }
    }

    @Test
    fun mergeSyncTablesIsIndependentAcrossTablesAndTouchesOnlyMatchingKeys() {
        runBlocking {
            now = 100L
            repository.addToBookshelf(comic("local-shelf", "本地书架"))
            val tables = SyncTables(
                chapterProgress = listOf(
                    SyncProgressRow(
                        sourceId = "dongman",
                        chapterId = "only-progress",
                        mangaId = "m-only",
                        mangaTitle = "仅进度",
                        chapterTitle = "章节",
                        pageIndex = 2,
                        pageCount = 5,
                        updatedAt = 300L,
                    ),
                ),
            )
            val counts = repository.mergeSyncTables(tables)
            assertEquals(SyncTableCounts(1, 0, 1), counts)
            assertTrue(repository.isInBookshelf("dongman", "local-shelf"))
            assertTrue(repository.listHistory().isEmpty())
            val progress = repository.getProgressForChapter("dongman", "only-progress")!!
            assertEquals(2, progress.pageIndex)
            assertEquals(5, progress.pageCount)
            assertEquals(300L, progress.updatedAt)
            assertFalse(progress.completed)
        }
    }

    @Test
    fun mergeSyncTablesRejectsInvalidTablesBeforeTouchingLocalData() {
        runBlocking {
            now = 100L
            repository.addToBookshelf(comic("local", "本地"))
            repository.addSearchQuery("保留")
            val before = repository.exportSyncTables()
            val invalid = SyncTables(
                bookshelf = listOf(
                    SyncBookshelfRow(
                        SyncComic("dongman", "new-one", "新作品", status = "ongoing", contentRating = "safe"),
                        addedAt = 200L,
                        updatedAt = 200L,
                    ),
                    SyncBookshelfRow(
                        SyncComic("dongman", "bad", "坏作品", status = "bogus", contentRating = "safe"),
                        addedAt = 200L,
                        updatedAt = 200L,
                    ),
                ),
            )
            try {
                repository.mergeSyncTables(invalid)
                fail("非法同步表应被拒绝")
            } catch (e: SyncException) {
                assertFalse(e.message.isNullOrBlank())
            }
            assertEquals(before, repository.exportSyncTables())
            assertFalse(repository.isInBookshelf("dongman", "new-one"))
            assertEquals(listOf("保留"), repository.getSearchHistory().map { it.query })
        }
    }

    @Test
    fun replaceSyncTablesClearsAndImportsExactRowsWithoutTouchingOtherTables() {
        runBlocking {
            now = 100L
            repository.addToBookshelf(comic("old-shelf", "旧书架"))
            repository.saveProgress(
                progressUpdate(
                    comic = comic("old-manga", "旧作品"),
                    chapter = chapter("old-manga", "old-chapter", pageCount = 10),
                    pageIndex = 1,
                    pageCount = 10,
                    updatedAt = 150L,
                ),
            )
            repository.addSearchQuery("保留搜索")
            val cacheComic = comic("old-cache", "旧缓存")
            val cacheChapters = listOf(chapter("old-cache", "old-cache-ch", title = "旧缓存章"))
            now = 160L
            repository.upsertComicCache(cacheComic, cacheChapters)
            val cachedBefore = repository.getCachedComic("dongman", "old-cache")
            assertNotNull(cachedBefore)

            val replacementComic = comic("mx", "MangaX", sourceId = "mangadex").copy(
                status = PublicationStatus.HIATUS,
                contentRating = ContentRating.EROTICA,
                tags = listOf("替换标签"),
            )
            val replacement = SyncTables(
                bookshelf = listOf(
                    SyncBookshelfRow(
                        comic = SyncComic(
                            sourceId = "dongman",
                            id = "z-new",
                            title = "新书架",
                            altTitle = null,
                            description = "新简介",
                            coverUrl = null,
                            author = "新作者",
                            artist = null,
                            status = "cancelled",
                            contentRating = "pornographic",
                            tags = listOf("新标签"),
                            year = 2026,
                            originalLanguage = null,
                            availableLanguages = listOf("zh"),
                            latestChapter = null,
                            followedCount = null,
                            updatedAt = null,
                        ),
                        addedAt = 111L,
                        updatedAt = 222L,
                    ),
                    SyncBookshelfRow(
                        comic = SyncComic(
                            sourceId = replacementComic.sourceId,
                            id = replacementComic.id,
                            title = replacementComic.title,
                            altTitle = "MangaX 别名",
                            description = replacementComic.description,
                            coverUrl = replacementComic.coverUrl,
                            author = replacementComic.author,
                            artist = replacementComic.artist,
                            status = "hiatus",
                            contentRating = "erotica",
                            tags = replacementComic.tags,
                            year = 2026,
                            originalLanguage = "ja",
                            availableLanguages = listOf("zh", "ja"),
                            latestChapter = "第 5 话",
                            followedCount = 77,
                            updatedAt = 5_555L,
                        ),
                        addedAt = 333L,
                        updatedAt = 444L,
                    ),
                ),
                history = listOf(
                    SyncHistoryRow(
                        sourceId = "mangadex",
                        mangaId = "mx",
                        comicTitle = "MangaX",
                        comicAuthor = "作者X",
                        comicCoverUrl = "https://example.test/mx.jpg",
                        comicDescription = "简介X",
                        comicStatus = "cancelled",
                        comicTags = listOf("历史标签"),
                        chapterId = "ch-x",
                        chapterTitle = "章X",
                        chapterNumber = "4.5",
                        chapterIndex = 4,
                        pageIndex = 3,
                        pageCount = 8,
                        verticalOffset = 50,
                        updatedAt = 555L,
                    ),
                ),
                chapterProgress = listOf(
                    SyncProgressRow(
                        sourceId = "mangadex",
                        chapterId = "ch-x",
                        mangaId = "mx",
                        mangaTitle = "MangaX",
                        chapterTitle = "章X",
                        pageIndex = 3,
                        pageCount = 8,
                        verticalOffset = 50,
                        completed = true,
                        markedRead = true,
                        updatedAt = 555L,
                    ),
                ),
            )

            val counts = repository.replaceSyncTables(replacement)
            assertEquals(SyncTableCounts(bookshelf = 2, history = 1, chapterProgress = 1), counts)

            // 旧三表数据全部消失
            assertFalse(repository.isInBookshelf("dongman", "old-shelf"))
            assertNull(repository.getHistory("dongman", "old-manga"))
            assertNull(repository.getProgressForChapter("dongman", "old-chapter"))

            // 新数据保留主键与时间戳
            val zItem = repository.getBookshelfItem("dongman", "z-new")!!
            assertEquals("新书架", zItem.comic.title)
            assertEquals(PublicationStatus.CANCELLED, zItem.comic.status)
            assertEquals(ContentRating.PORNOGRAPHIC, zItem.comic.contentRating)
            assertNull(zItem.comic.altTitle)
            assertNull(zItem.comic.updatedAt)
            assertEquals(111L, zItem.addedAt)

            val mxItem = repository.getBookshelfItem("mangadex", "mx")!!
            assertEquals("MangaX", mxItem.comic.title)
            assertEquals(PublicationStatus.HIATUS, mxItem.comic.status)
            assertEquals(ContentRating.EROTICA, mxItem.comic.contentRating)
            assertEquals(listOf("替换标签"), mxItem.comic.tags)
            assertEquals(333L, mxItem.addedAt)

            val history = repository.getHistory("mangadex", "mx")!!
            assertEquals("MangaX", history.comicTitle)
            assertEquals("作者X", history.comicAuthor)
            assertEquals("https://example.test/mx.jpg", history.comicCoverUrl)
            assertEquals("简介X", history.comicDescription)
            assertEquals(PublicationStatus.CANCELLED, history.comicStatus)
            assertEquals(listOf("历史标签"), history.comicTags)
            assertEquals("ch-x", history.chapterId)
            assertEquals("章X", history.chapterTitle)
            assertEquals("4.5", history.chapterNumber)
            assertEquals(4, history.chapterIndex)
            assertEquals(3, history.pageIndex)
            assertEquals(8, history.pageCount)
            assertEquals(50, history.verticalOffset)
            assertEquals(555L, history.updatedAt)
            assertTrue(history.inBookshelf)

            val progress = repository.getProgressForChapter("mangadex", "ch-x")!!
            assertEquals("mx", progress.mangaId)
            assertEquals(3, progress.pageIndex)
            assertEquals(8, progress.pageCount)
            assertEquals(50, progress.verticalOffset)
            assertTrue(progress.completed)
            assertTrue(progress.markedRead)
            assertEquals(555L, progress.updatedAt)

            val exported = repository.exportSyncTables()
            assertEquals(2, exported.bookshelf.size)
            assertEquals(1, exported.history.size)
            assertEquals(1, exported.chapterProgress.size)
            assertEquals(222L, exported.bookshelf.first { it.comic.id == "z-new" }.updatedAt)
            assertEquals(444L, exported.bookshelf.first { it.comic.id == "mx" }.updatedAt)
            assertEquals("MangaX", exported.chapterProgress.single().mangaTitle)
            assertEquals("章X", exported.chapterProgress.single().chapterTitle)

            // 非同步表保持原样
            assertEquals(listOf("保留搜索"), repository.getSearchHistory().map { it.query })
            assertEquals(cachedBefore, repository.getCachedComic("dongman", "old-cache"))
            assertTrue(repository.isInBookshelf("mangadex", "mx"))
        }
    }

    @Test
    fun replaceSyncTablesRejectsInvalidInputWithoutChangingLocalData() {
        runBlocking {
            now = 100L
            repository.addToBookshelf(comic("keep", "保留"))
            repository.addSearchQuery("保留")
            val before = repository.exportSyncTables()
            val invalid = SyncTables(
                bookshelf = listOf(
                    SyncBookshelfRow(
                        SyncComic("dongman", "new", "新", status = "ongoing", contentRating = "safe"),
                        addedAt = 200L,
                        updatedAt = 200L,
                    ),
                ),
                chapterProgress = listOf(
                    SyncProgressRow(
                        sourceId = "dongman",
                        chapterId = "c",
                        mangaId = "m",
                        mangaTitle = "",
                        chapterTitle = "",
                        pageIndex = 5,
                        pageCount = 0,
                        updatedAt = 200L,
                    ),
                ),
            )
            try {
                repository.replaceSyncTables(invalid)
                fail("非法替换数据应被拒绝")
            } catch (e: SyncException) {
                assertFalse(e.message.isNullOrBlank())
            }
            assertEquals(before, repository.exportSyncTables())
            assertTrue(repository.isInBookshelf("dongman", "keep"))
            assertEquals(listOf("保留"), repository.getSearchHistory().map { it.query })
        }
    }

    @Test
    fun clearSyncTablesOnlyDeletesThreeSyncTables() {
        runBlocking {
            now = 100L
            repository.addToBookshelf(comic("shelf", "书架保留测试"))
            repository.saveProgress(
                progressUpdate(
                    comic = comic("manga", "历史测试"),
                    chapter = chapter("manga", "chapter", pageCount = 10),
                    pageIndex = 2,
                    pageCount = 10,
                    updatedAt = 110L,
                ),
            )
            repository.addSearchQuery("保留搜索")
            val cacheComic = comic("cache", "缓存保留")
            val cacheChapters = listOf(chapter("cache", "cache-ch", title = "缓存章"))
            now = 120L
            repository.upsertComicCache(cacheComic, cacheChapters)
            val cachedBefore = repository.getCachedComic("dongman", "cache")

            val counts = repository.clearSyncTables()
            assertEquals(SyncTableCounts(0, 0, 0), counts)
            val tables = repository.exportSyncTables()
            assertTrue(tables.bookshelf.isEmpty())
            assertTrue(tables.history.isEmpty())
            assertTrue(tables.chapterProgress.isEmpty())
            assertFalse(repository.isInBookshelf("dongman", "shelf"))
            assertTrue(repository.listHistory().isEmpty())
            assertNull(repository.getProgressForChapter("dongman", "chapter"))
            assertEquals(listOf("保留搜索"), repository.getSearchHistory().map { it.query })
            assertEquals(cachedBefore, repository.getCachedComic("dongman", "cache"))
        }
    }
}
