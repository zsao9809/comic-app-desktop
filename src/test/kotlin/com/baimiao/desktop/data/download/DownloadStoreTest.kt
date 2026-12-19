package com.baimiao.desktop.data.download

import com.baimiao.desktop.core.model.ComicPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.sql.DriverManager

class DownloadStoreTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun newStore(clock: () -> Long = System::currentTimeMillis): DownloadStore {
        val root = tempFolder.newFolder().toPath()
        return DownloadStore(root.resolve("downloads.db"), clock)
    }

    @Test
    fun enqueuePersistsFieldsAndDeduplicatesChapter() = runBlocking {
        val store = newStore()
        val comic = testComic(title = "测试标题")
        val chapter = testChapter(title = "第 1 话", number = "12", pageCount = 3)
        val id1 = store.enqueueTask(comic, chapter)
        val id2 = store.enqueueTask(comic, chapter)
        assertEquals(id1, id2)
        assertTrue(id1 > 0L)

        val task = store.getTask(id1)!!
        assertEquals("test", task.sourceId)
        assertEquals(comic.id, task.comicId)
        assertEquals(chapter.id, task.chapterId)
        assertEquals("测试标题", task.comicTitle)
        assertEquals("第 1 话", task.chapterTitle)
        assertEquals("12", task.chapterNumber)
        assertEquals("https://example.test/cover.jpg", task.coverUrl)
        assertEquals(DownloadState.QUEUED, task.state)
        assertEquals(0, task.totalPages)
        assertEquals(0, task.completedPages)
        assertEquals(0L, task.bytesDownloaded)
        assertEquals(0f, task.progress, 0f)
        assertNull(task.error)
        assertEquals(task.createdAt, task.updatedAt)
        assertEquals(id1, store.getTask("test", comic.id, chapter.id)?.id)
        assertNull(store.getTask(999_999L))
        assertNull(store.getTask("test", comic.id, "missing"))
    }

    @Test
    fun claimNextQueuedIsFifoAndSetsDownloading() = runBlocking {
        var now = 1_000L
        val store = newStore { now }
        val comic = testComic()
        val id1 = store.enqueueTask(comic, testChapter(id = "ch-1"))
        now += 10
        val id2 = store.enqueueTask(comic, testChapter(id = "ch-2"))
        now += 10
        val id3 = store.enqueueTask(comic, testChapter(id = "ch-3"))

        val first = store.claimNextQueued()!!
        assertEquals(id1, first.id)
        assertEquals(DownloadState.DOWNLOADING, first.state)
        assertEquals(DownloadState.DOWNLOADING, store.getTask(id1)?.state)
        val second = store.claimNextQueued()!!
        assertEquals(id2, second.id)
        assertEquals(DownloadState.QUEUED, store.getTask(id3)?.state)
        assertEquals(id3, store.claimNextQueued()?.id)
        assertNull(store.claimNextQueued())
    }

    @Test
    fun concurrentClaimsAreUniqueAndComplete() = runBlocking {
        val store = newStore()
        val comic = testComic()
        val ids = (1..12).map { store.enqueueTask(comic, testChapter(id = "ch-$it")) }

        val claimed = coroutineScope {
            (1..12).map {
                async(Dispatchers.Default) {
                    val collected = mutableListOf<Long>()
                    while (true) {
                        val task = store.claimNextQueued() ?: break
                        collected += task.id
                    }
                    collected
                }
            }.awaitAll().flatten()
        }

        assertEquals(12, claimed.size)
        assertEquals(ids.toSet(), claimed.toSet())
        assertNull(store.claimNextQueued())
        assertTrue(store.listTasks().all { it.state == DownloadState.DOWNLOADING })
    }

    @Test
    fun setPageListAndMarkPageDoneRecomputeProgressWithoutChangingState() = runBlocking {
        val store = newStore()
        val id = store.enqueueTask(testComic(), testChapter(pageCount = 3))
        store.claimNextQueued()
        val pages = listOf(
            ComicPage(0, "https://img.test/0.jpg"),
            ComicPage(1, "https://img.test/1.jpg"),
            ComicPage(2, "https://img.test/2.png"),
        )
        store.setPageList(id, pages)
        var task = store.getTask(id)!!
        assertEquals(3, task.totalPages)
        assertEquals(0, task.completedPages)
        val stored = store.getTaskPages(id)
        assertEquals(listOf(0, 1, 2), stored.map { it.pageIndex })
        assertTrue(stored.all { it.state == PageState.PENDING && it.bytes == 0L && it.localPath == null })
        assertEquals("https://img.test/1.jpg", stored[1].imageUrl)

        store.markPageDone(id, 0, "/tmp/0.jpg", 100L)
        store.markPageDone(id, 1, "/tmp/1.jpg", 250L)
        task = store.getTask(id)!!
        assertEquals(DownloadState.DOWNLOADING, task.state)
        assertEquals(2, task.completedPages)
        assertEquals(350L, task.bytesDownloaded)
        assertEquals(2f / 3f, task.progress, 0.0001f)
        val p0 = store.getTaskPages(id).first { it.pageIndex == 0 }
        assertEquals(PageState.DONE, p0.state)
        assertEquals("/tmp/0.jpg", p0.localPath)
        assertEquals(100L, p0.bytes)

        // Marking the same page again must not double count bytes.
        store.markPageDone(id, 0, "/tmp/0b.jpg", 120L)
        task = store.getTask(id)!!
        assertEquals(2, task.completedPages)
        assertEquals(370L, task.bytesDownloaded)
        assertEquals(370L, store.diskUsageBytes())

        // Existing page list must be preserved; a second setPageList is ignored.
        store.setPageList(id, listOf(ComicPage(0, "x"), ComicPage(1, "y"), ComicPage(2, "z"), ComicPage(3, "w")))
        assertEquals(3, store.getTaskPages(id).size)
        assertEquals(3, store.getTask(id)!!.totalPages)
        assertEquals(PageState.DONE, store.getTaskPages(id).first { it.pageIndex == 0 }.state)
        assertEquals("/tmp/0b.jpg", store.getTaskPages(id).first { it.pageIndex == 0 }.localPath)

        assertTrue(store.transition(id, setOf(DownloadState.DOWNLOADING), DownloadState.COMPLETED))
        assertEquals(1f, store.getTask(id)!!.progress, 0f)
        assertEquals(DownloadState.COMPLETED, store.getTask(id)!!.state)
    }

    @Test
    fun setPageListOnMissingTaskIsNoOp() = runBlocking {
        val store = newStore()
        store.setPageList(42L, listOf(ComicPage(0, "https://img.test/0.jpg")))
        assertTrue(store.getTaskPages(42L).isEmpty())
        assertNull(store.getTask(42L))
    }

    @Test
    fun casTransitionsRejectIllegalMovesAndPauseCannotBeOverwritten() = runBlocking {
        val store = newStore()
        val id = store.enqueueTask(testComic(), testChapter())

        // Illegal from QUEUED
        assertFalse(store.transition(id, setOf(DownloadState.QUEUED), DownloadState.COMPLETED))
        assertFalse(store.transition(id, setOf(DownloadState.DOWNLOADING), DownloadState.DOWNLOADING))
        assertFalse(store.requestResume(id))

        assertEquals(id, store.claimNextQueued()?.id)
        assertTrue(store.pause(id))
        assertEquals(DownloadState.PAUSED, store.getTask(id)?.state)
        assertNull(store.getTask(id)?.error)

        // Worker CAS attempts after pause must fail and leave PAUSED untouched.
        assertFalse(store.transition(id, setOf(DownloadState.DOWNLOADING), DownloadState.COMPLETED))
        assertFalse(store.transition(id, setOf(DownloadState.DOWNLOADING), DownloadState.FAILED, "late failure"))
        assertFalse(store.transition(id, setOf(DownloadState.DOWNLOADING), DownloadState.DOWNLOADING))
        // PAUSED -> DOWNLOADING is illegal even if allowedFrom claims otherwise.
        assertFalse(store.transition(id, setOf(DownloadState.PAUSED), DownloadState.DOWNLOADING))
        assertFalse(store.transition(id, setOf(DownloadState.PAUSED), DownloadState.COMPLETED))
        val paused = store.getTask(id)!!
        assertEquals(DownloadState.PAUSED, paused.state)
        assertNull(paused.error)
        assertFalse(store.pause(id))
        assertNull(store.claimNextQueued())

        assertTrue(store.requestResume(id))
        val requeued = store.getTask(id)!!
        assertEquals(DownloadState.QUEUED, requeued.state)
        assertNull(requeued.error)
        assertEquals(id, store.claimNextQueued()?.id)

        assertTrue(store.transition(id, setOf(DownloadState.DOWNLOADING), DownloadState.FAILED, "网络连接失败"))
        val failed = store.getTask(id)!!
        assertEquals(DownloadState.FAILED, failed.state)
        assertEquals("网络连接失败", failed.error)
        assertFalse(store.transition(id, setOf(DownloadState.FAILED), DownloadState.DOWNLOADING))
        assertFalse(store.transition(id, setOf(DownloadState.FAILED), DownloadState.COMPLETED))
        assertFalse(store.transition(id, setOf(DownloadState.DOWNLOADING), DownloadState.QUEUED))
        assertFalse(store.pause(id))

        assertTrue(store.requestResume(id))
        val resumedFromFailure = store.getTask(id)!!
        assertEquals(DownloadState.QUEUED, resumedFromFailure.state)
        assertNull(resumedFromFailure.error)

        assertEquals(id, store.claimNextQueued()?.id)
        assertTrue(store.transition(id, setOf(DownloadState.DOWNLOADING), DownloadState.COMPLETED))
        assertEquals(DownloadState.COMPLETED, store.getTask(id)?.state)
        assertFalse(store.transition(id, setOf(DownloadState.COMPLETED), DownloadState.QUEUED))
        assertFalse(
            store.transition(
                id,
                setOf(
                    DownloadState.QUEUED,
                    DownloadState.DOWNLOADING,
                    DownloadState.PAUSED,
                    DownloadState.FAILED,
                    DownloadState.COMPLETED,
                ),
                DownloadState.DOWNLOADING,
            ),
        )
        assertEquals(DownloadState.COMPLETED, store.getTask(id)?.state)

        // Unknown id
        assertFalse(store.transition(12_345L, setOf(DownloadState.QUEUED), DownloadState.DOWNLOADING))
        assertFalse(store.pause(12_345L))
        assertFalse(store.requestResume(12_345L))
    }

    @Test
    fun pauseWorksFromQueued() = runBlocking {
        val store = newStore()
        val id = store.enqueueTask(testComic(), testChapter())
        assertTrue(store.pause(id))
        assertEquals(DownloadState.PAUSED, store.getTask(id)?.state)
        assertNull(store.claimNextQueued())
        assertTrue(store.requestResume(id))
        assertEquals(id, store.claimNextQueued()?.id)
    }

    @Test
    fun recoverInterruptedAndPauseAllRequeueDownloadingAndKeepProgress() = runBlocking {
        var now = 10L
        val store = newStore { now }
        val comic = testComic()
        val id1 = store.enqueueTask(comic, testChapter(id = "ch-1", pageCount = 2))
        now += 5
        val id2 = store.enqueueTask(comic, testChapter(id = "ch-2", pageCount = 1))
        now += 5
        val id3 = store.enqueueTask(comic, testChapter(id = "ch-3", pageCount = 1))
        now += 5
        val id4 = store.enqueueTask(comic, testChapter(id = "ch-4", pageCount = 1))

        assertEquals(id1, store.claimNextQueued()?.id)
        assertEquals(id2, store.claimNextQueued()?.id)
        store.setPageList(id1, listOf(ComicPage(0, "u0"), ComicPage(1, "u1")))
        store.markPageDone(id1, 0, "/tmp/page0.jpg", 42L)
        assertTrue(store.pause(id4))

        // Startup recovery: both DOWNLOADING tasks return to QUEUED; progress and PAUSED task stay intact.
        assertEquals(2, store.recoverInterrupted())
        assertEquals(DownloadState.QUEUED, store.getTask(id1)?.state)
        assertEquals(DownloadState.QUEUED, store.getTask(id2)?.state)
        assertEquals(DownloadState.QUEUED, store.getTask(id3)?.state)
        assertEquals(DownloadState.PAUSED, store.getTask(id4)?.state)
        val recovered = store.getTask(id1)!!
        assertEquals(1, recovered.completedPages)
        assertEquals(42L, recovered.bytesDownloaded)
        assertEquals(PageState.DONE, store.getTaskPages(id1).first { it.pageIndex == 0 }.state)
        assertEquals(id1, store.claimNextQueued()?.id) // oldest queued first

        assertEquals(id2, store.claimNextQueued()?.id)
        // Shutdown requeue: active tasks go back to QUEUED, paused stays PAUSED.
        assertEquals(2, store.pauseAllActiveForShutdown())
        assertEquals(DownloadState.QUEUED, store.getTask(id1)?.state)
        assertEquals(DownloadState.QUEUED, store.getTask(id2)?.state)
        assertEquals(DownloadState.PAUSED, store.getTask(id4)?.state)
        assertEquals(PageState.DONE, store.getTaskPages(id1).first { it.pageIndex == 0 }.state)
        assertEquals(0, store.recoverInterrupted())
    }

    @Test
    fun enqueueDoesNotResetExistingPagesOrCompletedState() = runBlocking {
        val store = newStore()
        val comic = testComic()
        val chapter = testChapter(pageCount = 2)
        val id = store.enqueueTask(comic, chapter)
        store.claimNextQueued()
        store.setPageList(id, listOf(ComicPage(0, "u0"), ComicPage(1, "u1")))
        store.markPageDone(id, 0, "/tmp/0.jpg", 77L)
        assertTrue(store.pause(id))

        assertEquals(id, store.enqueueTask(comic, chapter))
        var task = store.getTask(id)!!
        assertEquals(DownloadState.PAUSED, task.state)
        assertEquals(2, task.totalPages)
        assertEquals(1, task.completedPages)
        assertEquals(77L, task.bytesDownloaded)
        val pages = store.getTaskPages(id)
        assertEquals(PageState.DONE, pages[0].state)
        assertEquals(77L, pages[0].bytes)
        assertEquals("/tmp/0.jpg", pages[0].localPath)
        assertEquals(PageState.PENDING, pages[1].state)

        assertTrue(store.requestResume(id))
        store.claimNextQueued()
        store.markPageDone(id, 1, "/tmp/1.jpg", 23L)
        assertTrue(store.transition(id, setOf(DownloadState.DOWNLOADING), DownloadState.COMPLETED))

        assertEquals(id, store.enqueueTask(comic, chapter))
        task = store.getTask(id)!!
        assertEquals(DownloadState.COMPLETED, task.state)
        assertEquals(2, task.completedPages)
        assertEquals(100L, task.bytesDownloaded)
        assertNull(store.claimNextQueued())
    }

    @Test
    fun deleteTaskCascadesPagesAndDiskUsageSumsTasks() = runBlocking {
        val store = newStore()
        val comic = testComic()
        val id1 = store.enqueueTask(comic, testChapter(id = "ch-1"))
        val id2 = store.enqueueTask(comic, testChapter(id = "ch-2"))

        assertEquals(id1, store.claimNextQueued()?.id)
        store.setPageList(id1, listOf(ComicPage(0, "a"), ComicPage(1, "b")))
        store.markPageDone(id1, 0, "/tmp/a.jpg", 100L)
        assertTrue(store.pause(id1))

        assertEquals(id2, store.claimNextQueued()?.id)
        store.setPageList(id2, listOf(ComicPage(0, "c")))
        store.markPageDone(id2, 0, "/tmp/c.jpg", 55L)
        assertEquals(155L, store.diskUsageBytes())
        assertEquals(2, store.findTaskPages("test", comic.id, "ch-1").size)
        assertEquals(listOf(0), store.findTaskPages("test", comic.id, "ch-2").map { it.pageIndex })

        store.deleteTask(id1)
        assertNull(store.getTask(id1))
        assertNull(store.getTask("test", comic.id, "ch-1"))
        assertTrue(store.getTaskPages(id1).isEmpty())
        assertTrue(store.findTaskPages("test", comic.id, "ch-1").isEmpty())
        assertEquals(55L, store.diskUsageBytes())
        assertEquals(1, store.getTaskPages(id2).size)
        assertEquals(PageState.DONE, store.getTaskPages(id2)[0].state)

        assertTrue(store.findTaskPages("missing", comic.id, "ch-2").isEmpty())
        assertTrue(store.findTaskPages("test", comic.id, "missing").isEmpty())

        store.deleteTask(id2)
        assertNull(store.getTask(id2))
        assertTrue(store.getTaskPages(id2).isEmpty())
        assertEquals(0L, store.diskUsageBytes())
        assertTrue(store.listTasks().isEmpty())
    }

    @Test
    fun listTasksOrdersByComicTitleThenCreatedAt() = runBlocking {
        var now = 1_000L
        val store = newStore { now }
        val idB = store.enqueueTask(testComic(id = "comic-b", title = "Beta"), testChapter(mangaId = "comic-b", id = "ch-b1"))
        now += 10
        val idA1 = store.enqueueTask(testComic(id = "comic-a", title = "Alpha"), testChapter(mangaId = "comic-a", id = "ch-a1"))
        now += 10
        val idA2 = store.enqueueTask(testComic(id = "comic-a", title = "Alpha"), testChapter(mangaId = "comic-a", id = "ch-a2"))
        now += 10
        val idC = store.enqueueTask(testComic(id = "comic-c", title = "Gamma"), testChapter(mangaId = "comic-c", id = "ch-c1"))

        val listed = store.listTasks()
        assertEquals(listOf(idA1, idA2, idB, idC), listed.map { it.id })
        assertEquals("Alpha", listed[0].comicTitle)
        assertTrue(listed[1].createdAt > listed[0].createdAt)
        assertEquals("Beta", listed[2].comicTitle)
    }

    @Test
    fun schemaSetsUserVersionAndWalMode() = runBlocking {
        val root = tempFolder.newFolder().toPath()
        val dbFile = root.resolve("downloads.db")
        val store = DownloadStore(dbFile)
        store.enqueueTask(testComic(), testChapter())
        DriverManager.getConnection("jdbc:sqlite:${dbFile.toAbsolutePath()}").use { conn ->
            conn.createStatement().use { st ->
                st.executeQuery("PRAGMA user_version").use { rs ->
                    assertTrue(rs.next())
                    assertEquals(1, rs.getInt(1))
                }
                st.executeQuery("PRAGMA journal_mode").use { rs ->
                    assertTrue(rs.next())
                    assertEquals("wal", rs.getString(1).lowercase())
                }
            }
        }
    }
}
