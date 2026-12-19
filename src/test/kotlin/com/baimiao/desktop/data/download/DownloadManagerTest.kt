package com.baimiao.desktop.data.download

import com.baimiao.desktop.core.model.ComicPage
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files
import java.nio.file.Paths
import java.util.concurrent.TimeUnit

class DownloadManagerTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var source: FakeComicSource
    private lateinit var env: TestEnv

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        source = FakeComicSource()
        env = TestEnv(tempFolder, source = source)
    }

    @After
    fun tearDown() {
        runCatching { env.close() }
        runCatching { server.shutdown() }
    }

    private fun okResponse(bytes: ByteArray, contentType: String = "image/jpeg"): MockResponse =
        MockResponse()
            .setResponseCode(200)
            .setHeader("Content-Type", contentType)
            .setBody(Buffer().write(bytes))

    @Test(timeout = 30_000L)
    fun downloadsAllPagesPersistsProgressAndDeduplicatesReEnqueue() = runBlocking {
        val pageBytes = listOf(
            validJpegBytes("page-0"),
            validPngBytes("page-1"),
            validWebpBytes("page-2"),
        )
        val pages = listOf(
            ComicPage(0, server.url("/img/page-0.jpg").toString()),
            ComicPage(1, server.url("/img/page-1.png").toString()),
            ComicPage(2, server.url("/img/page-2").toString()),
        )
        source.pagesHandler = { chapterId, dataSaver ->
            assertEquals("ch-1", chapterId)
            assertFalse(dataSaver)
            pages
        }
        server.enqueue(okResponse(pageBytes[0], "image/jpeg"))
        server.enqueue(okResponse(pageBytes[1], "image/png"))
        server.enqueue(okResponse(pageBytes[2], "image/webp"))

        val comic = testComic()
        val chapter = testChapter(pageCount = 3)
        env.manager.start()
        val taskId = env.manager.enqueue(comic, chapter)!!
        env.manager.awaitIdle(10_000)

        val task = env.store.getTask(taskId)!!
        assertEquals(DownloadState.COMPLETED, task.state)
        assertEquals(3, task.totalPages)
        assertEquals(3, task.completedPages)
        assertEquals(pageBytes.sumOf { it.size.toLong() }, task.bytesDownloaded)
        assertEquals(1f, task.progress, 0f)
        assertNull(task.error)
        val fromFlow = env.manager.tasks.value.firstOrNull { it.id == taskId }
        assertNotNull(fromFlow)
        assertEquals(DownloadState.COMPLETED, fromFlow!!.state)
        assertEquals(3, server.requestCount)

        val requestPaths = (1..3).map { server.takeRequest(1, TimeUnit.SECONDS)?.path }
        assertEquals(listOf("/img/page-0.jpg", "/img/page-1.png", "/img/page-2"), requestPaths)

        val local = env.manager.localPages("test", comic.id, chapter.id)
            ?: error("Expected local pages after download")
        assertEquals(3, local.size)
        local.forEachIndexed { index, page ->
            assertEquals(index, page.index)
            assertEquals(pages[index].imageUrl, page.imageUrl)
            assertTrue(page.downloaded)
            val file = page.localFile ?: error("Expected local file for downloaded page $index")
            assertTrue(Files.isRegularFile(file))
            assertArrayEquals(pageBytes[index], Files.readAllBytes(file))
            assertTrue(file.toAbsolutePath().startsWith(env.paths.downloadsDir.toAbsolutePath()))
        }
        assertEquals("page_0000.jpg", local[0].localFile!!.fileName.toString())
        assertEquals("page_0001.png", local[1].localFile!!.fileName.toString())
        assertEquals("page_0002.webp", local[2].localFile!!.fileName.toString())
        assertTrue(listPartFiles(env.paths.downloadsDir).isEmpty())

        // Re-enqueueing the same chapter must not restart downloads or refetch the page list.
        val again = env.manager.enqueue(comic, chapter)
        assertEquals(taskId, again)
        env.manager.awaitIdle(3_000)
        delay(150)
        assertEquals(3, server.requestCount)
        assertEquals(1, source.pageRequests.size)
        assertEquals(DownloadState.COMPLETED, env.store.getTask(taskId)!!.state)
        assertEquals(3, env.manager.localPages("test", comic.id, chapter.id)?.size)
        assertTrue(listPartFiles(env.paths.downloadsDir).isEmpty())
    }

    @Test(timeout = 30_000L)
    fun failureThenRetryResumesWithoutRedownloadingVerifiedPages() = runBlocking {
        val bytes0 = validJpegBytes("resume-page-0")
        val bytes1 = validJpegBytes("resume-page-1")
        val pages = listOf(
            ComicPage(0, server.url("/resume/page-0.jpg").toString()),
            ComicPage(1, server.url("/resume/page-1.jpg").toString()),
        )
        source.pagesHandler = { _, _ -> pages }
        server.enqueue(okResponse(bytes0, "image/jpeg"))
        repeat(4) {
            server.enqueue(MockResponse().setResponseCode(500).setBody("server error"))
        }

        env.manager.start()
        val id = env.manager.enqueue(testComic(), testChapter(pageCount = 2))!!
        env.manager.awaitIdle(10_000)

        val failed = env.store.getTask(id)!!
        assertEquals(DownloadState.FAILED, failed.state)
        assertEquals("内容源暂时不可用，请稍后重试。", failed.error)
        assertEquals(1, failed.completedPages)
        assertEquals(bytes0.size.toLong(), failed.bytesDownloaded)
        // Page 0 succeeded; page 1 exhausted its 4 attempts (1 initial + 3 retries) on HTTP 500.
        assertEquals(5, server.requestCount)
        val requestPaths = (1..5).mapNotNull { server.takeRequest(1, TimeUnit.SECONDS)?.path }
        assertEquals(
            listOf(
                "/resume/page-0.jpg",
                "/resume/page-1.jpg",
                "/resume/page-1.jpg",
                "/resume/page-1.jpg",
                "/resume/page-1.jpg",
            ),
            requestPaths,
        )

        val storedPages = env.store.getTaskPages(id)
        assertEquals(PageState.DONE, storedPages[0].state)
        assertEquals(PageState.PENDING, storedPages[1].state)
        val page0File = Paths.get(storedPages[0].localPath!!)
        assertArrayEquals(bytes0, Files.readAllBytes(page0File))
        val page0Modified = Files.getLastModifiedTime(page0File)
        assertTrue(listPartFiles(env.paths.downloadsDir).isEmpty())

        val localWhileFailed = env.manager.localPages("test", "comic-1", "ch-1")!!
        assertTrue(localWhileFailed[0].downloaded)
        assertEquals(page0File, localWhileFailed[0].localFile)
        assertFalse(localWhileFailed[1].downloaded)
        assertNull(localWhileFailed[1].localFile)
        assertEquals(pages[1].imageUrl, localWhileFailed[1].imageUrl)

        // Retry: only the missing second page is requested again.
        server.enqueue(okResponse(bytes1, "image/jpeg"))
        env.manager.retry(id)
        env.manager.awaitIdle(10_000)

        val done = env.store.getTask(id)!!
        assertEquals(DownloadState.COMPLETED, done.state)
        assertEquals(2, done.completedPages)
        assertEquals((bytes0.size + bytes1.size).toLong(), done.bytesDownloaded)
        assertNull(done.error)
        assertEquals(6, server.requestCount)
        assertEquals("/resume/page-1.jpg", server.takeRequest(1, TimeUnit.SECONDS)?.path)
        assertNull(server.takeRequest(150, TimeUnit.MILLISECONDS))
        assertArrayEquals(bytes0, Files.readAllBytes(page0File))
        assertEquals(page0Modified, Files.getLastModifiedTime(page0File))
        assertEquals(1, source.pageRequests.size)
        assertTrue(listPartFiles(env.paths.downloadsDir).isEmpty())
        val doneLocal = env.manager.localPages("test", "comic-1", "ch-1")!!
        assertTrue(doneLocal.all { it.downloaded && it.localFile != null && Files.size(it.localFile!!) > 0L })
        assertArrayEquals(bytes1, Files.readAllBytes(doneLocal[1].localFile!!))
    }

    @Test(timeout = 30_000L)
    fun emptyPageListFailsWithReadableMessageAndRetryRecovers() = runBlocking {
        source.pagesHandler = { _, _ -> emptyList() }
        env.manager.start()
        val id = env.manager.enqueue(testComic(), testChapter(pageCount = 1))!!
        env.manager.awaitIdle(10_000)

        val failed = env.store.getTask(id)!!
        assertEquals(DownloadState.FAILED, failed.state)
        assertNotNull(failed.error)
        assertTrue(failed.error!!.isNotBlank())
        assertEquals("没有找到这本作品。", failed.error)
        assertTrue(env.store.getTaskPages(id).isEmpty())

        val pageBytes = validJpegBytes("empty-retry-0")
        server.enqueue(okResponse(pageBytes, "image/jpeg"))
        source.pagesHandler = { _, _ -> listOf(ComicPage(0, server.url("/empty-retry/0.jpg").toString())) }
        env.manager.retry(id)
        env.manager.awaitIdle(10_000)

        val done = env.store.getTask(id)!!
        assertEquals(DownloadState.COMPLETED, done.state)
        assertEquals(1, done.completedPages)
        assertEquals(pageBytes.size.toLong(), done.bytesDownloaded)
        assertNull(done.error)
        assertEquals(2, source.pageRequests.size)
        assertEquals(1, server.requestCount)
    }

    @Test(timeout = 30_000L)
    fun pauseDuringBodyDownloadKeepsPausedCleansPartAndResumeCompletes() = runBlocking {
        val bytes0 = validJpegBytes("pause-page-0")
        val bytes1 = validJpegBytes("pause-page-1")
        val pages = listOf(
            ComicPage(0, server.url("/pause/page-0.jpg").toString()),
            ComicPage(1, server.url("/pause/page-1.jpg").toString()),
        )
        source.pagesHandler = { _, _ -> pages }
        server.enqueue(okResponse(bytes0, "image/jpeg"))
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "image/jpeg")
                .setBody(Buffer().write(bytes1))
                .setBodyDelay(3_000, TimeUnit.MILLISECONDS),
        )

        env.manager.start()
        val id = env.manager.enqueue(testComic(), testChapter(pageCount = 2))!!
        awaitUntil(8_000, "second page downloading with an active .part file") {
            env.store.getTask(id)?.state == DownloadState.DOWNLOADING &&
                env.store.getTaskPages(id).firstOrNull { it.pageIndex == 0 }?.state == PageState.DONE &&
                server.requestCount == 2 &&
                listPartFiles(env.paths.downloadsDir).isNotEmpty()
        }

        env.manager.pause(id)
        assertEquals(DownloadState.PAUSED, env.store.getTask(id)?.state)
        env.manager.awaitIdle(5_000)
        delay(200)

        val paused = env.store.getTask(id)!!
        assertEquals(DownloadState.PAUSED, paused.state)
        assertEquals(1, paused.completedPages)
        assertEquals(bytes0.size.toLong(), paused.bytesDownloaded)
        assertNull(paused.error)
        assertEquals(DownloadState.PAUSED, env.manager.tasks.value.first { it.id == id }.state)
        assertTrue(listPartFiles(env.paths.downloadsDir).isEmpty())
        assertEquals(2, server.requestCount)
        assertNull(env.store.claimNextQueued())

        // Resume: verified page 0 is skipped, only page 1 is downloaded again.
        server.enqueue(okResponse(bytes1, "image/jpeg"))
        env.manager.resume(id)
        env.manager.awaitIdle(10_000)

        val done = env.store.getTask(id)!!
        assertEquals(DownloadState.COMPLETED, done.state)
        assertEquals(2, done.completedPages)
        assertEquals((bytes0.size + bytes1.size).toLong(), done.bytesDownloaded)
        assertNull(done.error)
        assertEquals(3, server.requestCount)
        val pathsSeen = (1..3).mapNotNull { server.takeRequest(120, TimeUnit.MILLISECONDS)?.path }
        assertEquals(listOf("/pause/page-0.jpg", "/pause/page-1.jpg", "/pause/page-1.jpg"), pathsSeen)
        assertTrue(listPartFiles(env.paths.downloadsDir).isEmpty())
        val local = env.manager.localPages("test", "comic-1", "ch-1")!!
        assertTrue(local.all { it.downloaded && it.localFile != null && Files.size(it.localFile!!) > 0L })
        assertArrayEquals(bytes0, Files.readAllBytes(local[0].localFile!!))
        assertArrayEquals(bytes1, Files.readAllBytes(local[1].localFile!!))
    }

    @Test(timeout = 30_000L)
    fun startRecoversInterruptedTaskAndDownloadsOnlyMissingPages() = runBlocking {
        val comic = testComic()
        val chapter = testChapter(pageCount = 3)
        val existingPage0 = validJpegBytes("existing-page-0")
        val newPage1 = validJpegBytes("recovered-page-1")
        val newPage2 = validJpegBytes("recovered-page-2")
        val pages = listOf(
            ComicPage(0, server.url("/recover/0.jpg").toString()),
            ComicPage(1, server.url("/recover/1.jpg").toString()),
            ComicPage(2, server.url("/recover/2.jpg").toString()),
        )

        // Simulate a previous run that was interrupted mid-download.
        val id = env.store.enqueueTask(comic, chapter)
        env.store.claimNextQueued()
        env.store.setPageList(id, pages)
        val page0File = env.paths.downloadsDir.resolve("seeded").resolve("page_0000.jpg").toAbsolutePath()
        Files.createDirectories(page0File.parent)
        Files.write(page0File, existingPage0)
        env.store.markPageDone(id, 0, page0File.toString(), existingPage0.size.toLong())
        // Page 2 is marked DONE but its file does not exist, so it must be re-downloaded.
        env.store.markPageDone(
            id,
            2,
            env.paths.downloadsDir.resolve("seeded/missing-2.jpg").toAbsolutePath().toString(),
            999L,
        )
        assertEquals(DownloadState.DOWNLOADING, env.store.getTask(id)?.state)

        source.pagesHandler = { _, _ -> throw AssertionError("page list should come from the local store") }
        server.enqueue(okResponse(newPage1, "image/jpeg"))
        server.enqueue(okResponse(newPage2, "image/jpeg"))

        env.manager.start()
        env.manager.awaitIdle(10_000)

        val task = env.store.getTask(id)!!
        assertEquals(DownloadState.COMPLETED, task.state)
        assertEquals(3, task.totalPages)
        assertEquals(3, task.completedPages)
        assertEquals((existingPage0.size + newPage1.size + newPage2.size).toLong(), task.bytesDownloaded)
        assertEquals(0, source.pageRequests.size)
        assertEquals(2, server.requestCount)
        assertEquals("/recover/1.jpg", server.takeRequest(1, TimeUnit.SECONDS)?.path)
        assertEquals("/recover/2.jpg", server.takeRequest(1, TimeUnit.SECONDS)?.path)
        assertNull(server.takeRequest(150, TimeUnit.MILLISECONDS))
        assertArrayEquals(existingPage0, Files.readAllBytes(page0File))

        val local = env.manager.localPages("test", comic.id, chapter.id)!!
        assertTrue(local.all { it.downloaded })
        assertEquals(page0File.toString(), local[0].localFile.toString())
        assertArrayEquals(newPage1, Files.readAllBytes(local[1].localFile!!))
        assertArrayEquals(newPage2, Files.readAllBytes(local[2].localFile!!))
        assertTrue(listPartFiles(env.paths.downloadsDir).isEmpty())
    }

    @Test(timeout = 30_000L)
    fun localPagesWorksOfflineWithSavedPageListAndLocalFiles() = runBlocking {
        val comic = testComic()
        val chapter = testChapter(id = "ch-offline", pageCount = 3)
        val offlineUrls = listOf(
            "http://127.0.0.1:1/offline/0.jpg",
            "http://127.0.0.1:1/offline/1.jpg",
            "http://127.0.0.1:1/offline/2.jpg",
        )
        val id = env.store.enqueueTask(comic, chapter)
        env.store.claimNextQueued()
        env.store.setPageList(id, offlineUrls.mapIndexed { index, url -> ComicPage(index, url) })
        assertTrue(env.store.pause(id))

        val page0File = env.paths.downloadsDir.resolve("offline").resolve("page_0000.jpg").toAbsolutePath()
        Files.createDirectories(page0File.parent)
        val bytes0 = validJpegBytes("offline-page-0")
        Files.write(page0File, bytes0)
        env.store.markPageDone(id, 0, page0File.toString(), bytes0.size.toLong())
        // Page 1 is DONE in DB but its file is missing; page 2 is still PENDING.
        env.store.markPageDone(
            id,
            1,
            env.paths.downloadsDir.resolve("offline/missing-1.jpg").toAbsolutePath().toString(),
            10L,
        )

        // Manager is not even started; localPages must not touch the network.
        val local = env.manager.localPages("test", comic.id, chapter.id)
            ?: error("Expected persisted local pages while offline")
        assertEquals(3, local.size)
        assertEquals(0, local[0].index)
        assertEquals(offlineUrls[0], local[0].imageUrl)
        assertTrue(local[0].downloaded)
        assertEquals(page0File, local[0].localFile)
        assertEquals(1, local[1].index)
        assertEquals(offlineUrls[1], local[1].imageUrl)
        assertFalse(local[1].downloaded)
        assertNull(local[1].localFile)
        assertEquals(2, local[2].index)
        assertEquals(offlineUrls[2], local[2].imageUrl)
        assertFalse(local[2].downloaded)
        assertNull(local[2].localFile)
        assertNull(env.manager.localPages("test", comic.id, "no-such-chapter"))
        assertNull(env.manager.localPages("test", "no-such-comic", chapter.id))
        assertEquals(0, server.requestCount)
    }
}
