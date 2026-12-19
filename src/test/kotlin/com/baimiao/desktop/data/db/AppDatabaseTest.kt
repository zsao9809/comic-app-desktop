package com.baimiao.desktop.data.db

import com.baimiao.desktop.core.model.Chapter
import com.baimiao.desktop.core.model.Comic
import com.baimiao.desktop.core.model.PublicationStatus
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Path
import java.sql.DriverManager

class AppDatabaseTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var dbFile: Path

    @Before
    fun setUp() {
        dbFile = tempFolder.root.toPath().resolve("data").resolve("baimiao.db")
    }

    @Test
    fun schemaVersionTablesAndPragmasAreInitialized() = runBlocking {
        val db = AppDatabase(dbFile)
        try {
            assertEquals(1, db.schemaVersion)
            assertEquals(1, AppDatabase.SCHEMA_VERSION)
            assertFalse(db.isClosed)

            val userVersion = db.read { conn ->
                conn.createStatement().use { st ->
                    st.executeQuery("PRAGMA user_version").use { rs ->
                        assertTrue(rs.next())
                        rs.getInt(1)
                    }
                }
            }
            assertEquals(1, userVersion)

            val journalMode = db.read { conn ->
                conn.createStatement().use { st ->
                    st.executeQuery("PRAGMA journal_mode").use { rs ->
                        assertTrue(rs.next())
                        rs.getString(1)
                    }
                }
            }
            assertEquals("wal", journalMode.lowercase())

            val foreignKeys = db.read { conn ->
                conn.createStatement().use { st ->
                    st.executeQuery("PRAGMA foreign_keys").use { rs ->
                        assertTrue(rs.next())
                        rs.getInt(1)
                    }
                }
            }
            assertEquals(1, foreignKeys)

            val busyTimeout = db.read { conn ->
                conn.createStatement().use { st ->
                    st.executeQuery("PRAGMA busy_timeout").use { rs ->
                        assertTrue(rs.next())
                        rs.getInt(1)
                    }
                }
            }
            assertEquals(AppDatabase.BUSY_TIMEOUT_MS, busyTimeout)

            val tables = db.read { conn ->
                conn.createStatement().use { st ->
                    st.executeQuery("SELECT name FROM sqlite_master WHERE type = 'table'").use { rs ->
                        buildList {
                            while (rs.next()) add(rs.getString(1) ?: "")
                        }
                    }
                }
            }
            assertTrue(
                tables.containsAll(
                    listOf("bookshelf", "reading_history", "chapter_progress", "comic_cache", "search_history"),
                ),
            )
        } finally {
            db.close()
        }
    }

    @Test
    fun dataPersistsAcrossReopenAndReopenIsIdempotent() = runBlocking {
        var now = 1_000L
        val comic = Comic(
            sourceId = "dongman",
            id = "m1",
            title = "持久化测试",
            author = "作者",
            coverUrl = "https://example.com/c.jpg",
            description = "简介",
            status = PublicationStatus.ONGOING,
            tags = listOf("t1", "t2"),
        )
        val chapter = Chapter(
            sourceId = "dongman",
            id = "c1",
            mangaId = "m1",
            title = "第1话",
            number = "1",
            pageCount = 10,
        )

        val first = AppDatabase(dbFile)
        try {
            val repo1 = LibraryRepository(first) { now }
            now = 100L
            repo1.addToBookshelf(comic)
            repo1.upsertComicCache(comic, listOf(chapter))
            repo1.saveProgress(
                ProgressUpdate(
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
                    chapterNumber = chapter.number,
                    chapterIndex = 0,
                    pageIndex = 4,
                    pageCount = 10,
                    verticalOffset = 120,
                    updatedAt = 1_500L,
                ),
            )
            now = 2_000L
            repo1.addSearchQuery("测试关键词")
        } finally {
            first.close()
        }

        val second = AppDatabase(dbFile)
        try {
            assertEquals(1, second.schemaVersion)
            val repo2 = LibraryRepository(second) { now }
            assertTrue(repo2.isInBookshelf("dongman", "m1"))
            assertEquals(comic, repo2.getBookshelfItem("dongman", "m1")!!.comic)
            assertEquals(listOf("测试关键词"), repo2.getSearchHistory().map { it.query })
            val history = repo2.listHistory().single()
            assertEquals("c1", history.chapterId)
            assertEquals(4, history.pageIndex)
            assertEquals(120, history.verticalOffset)
            val progress = repo2.getProgressForChapter("dongman", "c1")
            assertNotNull(progress)
            assertEquals(4, progress!!.pageIndex)
            assertEquals(120, progress.verticalOffset)
            val cached = repo2.getCachedComic("dongman", "m1")
            assertNotNull(cached)
            assertEquals(listOf(chapter), cached!!.chapters)
        } finally {
            second.close()
        }
    }

    @Test
    fun futureSchemaVersionIsRejected() {
        val db = AppDatabase(dbFile)
        runBlocking { db.close() }

        DriverManager.getConnection("jdbc:sqlite:${dbFile.toAbsolutePath()}").use { conn ->
            conn.createStatement().use { st -> st.execute("PRAGMA user_version = 2") }
        }

        try {
            AppDatabase(dbFile)
            fail("应当拒绝打开未来版本的数据库")
        } catch (e: UnsupportedDatabaseVersionException) {
            assertEquals(2, e.foundVersion)
            assertEquals(1, e.supportedVersion)
            assertTrue(e.message!!.contains("v2"))
        }

        // 旧应用不应改写文件中的版本号
        DriverManager.getConnection("jdbc:sqlite:${dbFile.toAbsolutePath()}").use { conn ->
            conn.createStatement().use { st ->
                st.executeQuery("PRAGMA user_version").use { rs ->
                    assertTrue(rs.next())
                    assertEquals(2, rs.getInt(1))
                }
            }
        }
    }

    @Test
    fun transactionCommitsAndRollsBackOnFailure() = runBlocking {
        val db = AppDatabase(dbFile)
        try {
            try {
                db.transaction { conn ->
                    conn.createStatement().use { st ->
                        st.executeUpdate(
                            "INSERT INTO search_history (query, searched_at, seq) VALUES ('rollback', 1, 1)",
                        )
                    }
                    throw IllegalStateException("boom")
                }
                fail("事务应当抛出异常")
            } catch (e: IllegalStateException) {
                assertEquals("boom", e.message)
            }

            val repo = LibraryRepository(db)
            assertTrue(repo.getSearchHistory().isEmpty())

            db.transaction { conn ->
                conn.createStatement().use { st ->
                    st.executeUpdate(
                        "INSERT INTO search_history (query, searched_at, seq) VALUES ('committed', 1, 1)",
                    )
                }
            }
            assertEquals(listOf("committed"), repo.getSearchHistory().map { it.query })
        } finally {
            db.close()
        }
    }

    @Test
    fun closeIsIdempotentAndRejectsFurtherOperations() = runBlocking {
        val db = AppDatabase(dbFile)
        db.close()
        db.close()
        assertTrue(db.isClosed)

        val repo = LibraryRepository(db)
        try {
            repo.getSearchHistory()
            fail("关闭后的数据库操作应失败")
        } catch (e: IllegalStateException) {
            assertTrue(e.message!!.contains("关闭"))
        }
    }
}
