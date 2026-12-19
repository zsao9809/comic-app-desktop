package com.baimiao.desktop.data.download

import com.baimiao.desktop.core.model.ComicPage
import com.baimiao.desktop.core.model.SourceException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

class DownloadRetryTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun retryPolicyBackoffDefaultsAndCap() {
        val policy = DownloadRetryPolicy()
        assertEquals(4, policy.maxAttempts)
        assertEquals(5_000L, policy.initialDelayMs)
        assertEquals(2.0, policy.factor, 0.0)
        assertEquals(60_000L, policy.maxDelayMs)
        assertEquals(4, policy.normalizedMaxAttempts)
        assertEquals(
            listOf(5_000L, 10_000L, 20_000L, 40_000L, 60_000L, 60_000L),
            (0..5).map { policy.delayBeforeRetry(it) },
        )
        val zeroAttempts = DownloadRetryPolicy(
            maxAttempts = 0,
            initialDelayMs = 100L,
            maxDelayMs = 80L,
            delay = { _ -> },
        )
        assertEquals(1, zeroAttempts.normalizedMaxAttempts)
        assertEquals(80L, zeroAttempts.delayBeforeRetry(0))
        assertEquals(1, DownloadRetryPolicy(maxAttempts = -5).normalizedMaxAttempts)
    }

    @Test(timeout = 30_000L)
    fun pageListFetchRetriesExponentiallyThenSucceeds() = runBlocking {
        val source = FakeComicSource()
        val fetchAttempts = AtomicInteger(0)
        source.pagesHandler = { _, _ ->
            if (fetchAttempts.incrementAndGet() <= 2) {
                throw SourceException.Network(IOException("offline"))
            }
            listOf(ComicPage(0, "https://fake.test/retry-list-0.jpg"))
        }
        val downloader = RecordingPageDownloader()
        val delays = CopyOnWriteArrayList<Long>()
        val retryPolicy = DownloadRetryPolicy(delay = { millis -> delays += millis })
        val localEnv = TestEnv(
            tempFolder,
            source = source,
            downloader = downloader,
            retryPolicy = retryPolicy,
        )
        try {
            localEnv.manager.start()
            val id = localEnv.manager.enqueue(testComic(), testChapter(pageCount = 1))!!
            localEnv.manager.awaitIdle(10_000)
            val task = localEnv.store.getTask(id)!!
            assertEquals(DownloadState.COMPLETED, task.state)
            assertEquals(3, fetchAttempts.get())
            assertEquals(3, source.pageRequests.size)
            assertEquals(listOf(5_000L, 10_000L), delays.toList())
            assertEquals(1, downloader.totalAttempts)
            assertEquals(1, task.completedPages)
            assertNull(task.error)
        } finally {
            localEnv.close()
        }
    }

    @Test(timeout = 30_000L)
    fun pageDownloadRetriesAndCompletesOnThirdAttempt() = runBlocking {
        val source = FakeComicSource()
        source.pagesHandler = { _, _ ->
            listOf(ComicPage(0, "https://fake.test/retry-page-0.jpg"))
        }
        val downloader = RecordingPageDownloader(behavior = { _, attempt, _, _ ->
            if (attempt <= 2) throw SourceException.Http(503)
            null
        })
        val delays = CopyOnWriteArrayList<Long>()
        val localEnv = TestEnv(
            tempFolder,
            source = source,
            downloader = downloader,
            retryPolicy = DownloadRetryPolicy(delay = { millis -> delays += millis }),
        )
        try {
            localEnv.manager.start()
            val id = localEnv.manager.enqueue(testComic(), testChapter(pageCount = 1))!!
            localEnv.manager.awaitIdle(10_000)
            val task = localEnv.store.getTask(id)!!
            assertEquals(DownloadState.COMPLETED, task.state)
            assertEquals(3, downloader.totalAttempts)
            assertEquals(listOf(5_000L, 10_000L), delays.toList())
            assertNull(task.error)
            assertEquals(1, task.completedPages)
            assertEquals(1, source.pageRequests.size)
        } finally {
            localEnv.close()
        }
    }

    @Test(timeout = 30_000L)
    fun pageDownloadExhaustsFourAttemptsThenFailsReadable() = runBlocking {
        val source = FakeComicSource()
        source.pagesHandler = { _, _ ->
            listOf(ComicPage(0, "https://fake.test/exhaust-0.jpg"))
        }
        val downloader = RecordingPageDownloader(behavior = { _, _, _, _ ->
            throw SourceException.Http(503)
        })
        val delays = CopyOnWriteArrayList<Long>()
        val localEnv = TestEnv(
            tempFolder,
            source = source,
            downloader = downloader,
            retryPolicy = DownloadRetryPolicy(delay = { millis -> delays += millis }),
        )
        try {
            localEnv.manager.start()
            val id = localEnv.manager.enqueue(testComic(), testChapter(pageCount = 1))!!
            localEnv.manager.awaitIdle(10_000)
            val task = localEnv.store.getTask(id)!!
            assertEquals(DownloadState.FAILED, task.state)
            assertEquals("内容源暂时不可用，请稍后重试。", task.error)
            assertEquals(4, downloader.totalAttempts)
            assertEquals(listOf(5_000L, 10_000L, 20_000L), delays.toList())
            assertEquals(1, source.pageRequests.size)
            assertEquals(0, task.completedPages)
            assertEquals(PageState.PENDING, localEnv.store.getTaskPages(id).single().state)
            assertEquals("内容源暂时不可用，请稍后重试。", localEnv.manager.lastMessage.value)
        } finally {
            localEnv.close()
        }
    }

    @Test(timeout = 30_000L)
    fun ioTimeoutAndHttp408ErrorsAreRetried() = runBlocking {
        val source = FakeComicSource()
        source.pagesHandler = { _, _ ->
            listOf(ComicPage(0, "https://fake.test/retryable-kinds-0.jpg"))
        }
        val downloader = RecordingPageDownloader(behavior = { _, attempt, _, _ ->
            when (attempt) {
                1 -> throw IOException("connection reset")
                2 -> throw SourceException.Timeout()
                3 -> throw SourceException.Http(408)
                else -> null
            }
        })
        val delays = CopyOnWriteArrayList<Long>()
        val localEnv = TestEnv(
            tempFolder,
            source = source,
            downloader = downloader,
            retryPolicy = DownloadRetryPolicy(delay = { millis -> delays += millis }),
        )
        try {
            localEnv.manager.start()
            val id = localEnv.manager.enqueue(testComic(), testChapter(pageCount = 1))!!
            localEnv.manager.awaitIdle(10_000)
            val task = localEnv.store.getTask(id)!!
            assertEquals(DownloadState.COMPLETED, task.state)
            assertEquals(4, downloader.totalAttempts)
            assertEquals(listOf(5_000L, 10_000L, 20_000L), delays.toList())
            assertNull(task.error)
        } finally {
            localEnv.close()
        }
    }

    @Test(timeout = 60_000L)
    fun http404NotFoundAndParseErrorsAreNotRetried() = runBlocking {
        val cases: List<Pair<Throwable, String>> = listOf(
            SourceException.Http(404) to "没有找到这本作品。",
            SourceException.NotFound() to "没有找到这本作品。",
            SourceException.Parse(IllegalArgumentException("bad json")) to "内容暂时无法读取，请稍后重试。",
        )
        for ((failure, expectedMessage) in cases) {
            val source = FakeComicSource()
            source.pagesHandler = { _, _ ->
                listOf(ComicPage(0, "https://fake.test/non-retryable.jpg"))
            }
            val downloader = RecordingPageDownloader(behavior = { _, _, _, _ -> throw failure })
            val delays = CopyOnWriteArrayList<Long>()
            val localEnv = TestEnv(
                tempFolder,
                source = source,
                downloader = downloader,
                retryPolicy = DownloadRetryPolicy(delay = { millis -> delays += millis }),
            )
            try {
                localEnv.manager.start()
                val id = localEnv.manager.enqueue(testComic(), testChapter(pageCount = 1))!!
                localEnv.manager.awaitIdle(10_000)
                val task = localEnv.store.getTask(id)!!
                assertEquals(DownloadState.FAILED, task.state)
                assertEquals(expectedMessage, task.error)
                assertEquals(1, downloader.totalAttempts)
                assertTrue(delays.isEmpty())
            } finally {
                localEnv.close()
            }
        }
    }

    @Test(timeout = 30_000L)
    fun nonImageResponsesFromRealDownloaderFailWithoutRetry() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val source = FakeComicSource()
            source.pagesHandler = { _, _ ->
                listOf(ComicPage(0, server.url("/bad/non-image.jpg").toString()))
            }
            val delays = CopyOnWriteArrayList<Long>()
            val localEnv = TestEnv(
                tempFolder,
                source = source,
                retryPolicy = DownloadRetryPolicy(delay = { millis -> delays += millis }),
            )
            try {
                server.enqueue(
                    MockResponse()
                        .setResponseCode(200)
                        .setHeader("Content-Type", "image/jpeg")
                        .setBody(
                            Buffer().write("<html>not an image at all</html>".toByteArray(Charsets.UTF_8)),
                        ),
                )
                localEnv.manager.start()
                val comic = testComic()
                val chapter = testChapter(id = "ch-real-non-image", pageCount = 1)
                val id = localEnv.manager.enqueue(comic, chapter)!!
                localEnv.manager.awaitIdle(10_000)
                val task = localEnv.store.getTask(id)!!
                assertEquals(DownloadState.FAILED, task.state)
                assertEquals("这一页不是有效的图片数据", task.error)
                assertTrue(delays.isEmpty())
                assertEquals(1, server.requestCount)
                assertEquals(PageState.PENDING, localEnv.store.getTaskPages(id).single().state)
                val chapterDir = chapterDirectory(localEnv.paths, "test", comic.id, chapter.id)
                assertTrue(listAllFiles(chapterDir).isEmpty())
                assertTrue(listPartFiles(localEnv.paths.downloadsDir).isEmpty())
            } finally {
                localEnv.close()
            }
        } finally {
            server.shutdown()
        }
    }

    @Test(timeout = 30_000L)
    fun customDownloaderInvalidImageIsRejectedAndCleanedWithoutRetry() = runBlocking {
        val downloader = RecordingPageDownloader()
        downloader.behavior = { _, _, directory, baseName ->
            Files.createDirectories(directory)
            val file = directory.resolve("$baseName.jpg")
            val bytes = "<html>not a valid image payload</html>".toByteArray(Charsets.UTF_8)
            Files.write(file, bytes)
            DownloadedPage(file, bytes.size.toLong())
        }
        val source = FakeComicSource()
        source.pagesHandler = { _, _ ->
            listOf(ComicPage(0, "https://fake.test/custom-invalid.jpg"))
        }
        val delays = CopyOnWriteArrayList<Long>()
        val localEnv = TestEnv(
            tempFolder,
            source = source,
            downloader = downloader,
            retryPolicy = DownloadRetryPolicy(delay = { millis -> delays += millis }),
        )
        try {
            localEnv.manager.start()
            val comic = testComic()
            val chapter = testChapter(id = "ch-custom-invalid", pageCount = 1)
            val id = localEnv.manager.enqueue(comic, chapter)!!
            localEnv.manager.awaitIdle(10_000)
            val task = localEnv.store.getTask(id)!!
            assertEquals(DownloadState.FAILED, task.state)
            assertEquals("这一页不是有效的图片数据", task.error)
            assertEquals(1, downloader.totalAttempts)
            assertTrue(delays.isEmpty())
            assertEquals(1, source.pageRequests.size)
            assertEquals(PageState.PENDING, localEnv.store.getTaskPages(id).single().state)
            val chapterDir = chapterDirectory(localEnv.paths, "test", comic.id, chapter.id)
            assertTrue(listAllFiles(chapterDir).isEmpty())
            assertTrue(listPartFiles(localEnv.paths.downloadsDir).isEmpty())
        } finally {
            localEnv.close()
        }
    }

    @Test(timeout = 30_000L)
    fun failedPageDoesNotRedownloadVerifiedPagesOnManualRetry() = runBlocking {
        val page0Url = "https://fake.test/verified-0.jpg"
        val page1Url = "https://fake.test/retry-1.jpg"
        val source = FakeComicSource()
        source.pagesHandler = { _, _ ->
            listOf(ComicPage(0, page0Url), ComicPage(1, page1Url))
        }
        val downloader = RecordingPageDownloader()
        downloader.behavior = { url, attempt, _, _ ->
            if (url == page1Url && attempt <= 4) throw SourceException.Http(503)
            null
        }
        val delays = CopyOnWriteArrayList<Long>()
        val localEnv = TestEnv(
            tempFolder,
            source = source,
            downloader = downloader,
            retryPolicy = DownloadRetryPolicy(delay = { millis -> delays += millis }),
        )
        try {
            localEnv.manager.start()
            val id = localEnv.manager.enqueue(testComic(), testChapter(pageCount = 2))!!
            localEnv.manager.awaitIdle(10_000)

            val failed = localEnv.store.getTask(id)!!
            assertEquals(DownloadState.FAILED, failed.state)
            assertEquals("内容源暂时不可用，请稍后重试。", failed.error)
            assertEquals(1, downloader.attemptsByUrl[page0Url])
            assertEquals(4, downloader.attemptsByUrl[page1Url])
            assertEquals(listOf(5_000L, 10_000L, 20_000L), delays.toList())
            assertEquals(1, failed.completedPages)
            val failedPages = localEnv.store.getTaskPages(id)
            assertEquals(PageState.DONE, failedPages[0].state)
            assertEquals(PageState.PENDING, failedPages[1].state)

            downloader.behavior = { _, _, _, _ -> null }
            localEnv.manager.retry(id)
            localEnv.manager.awaitIdle(10_000)
            val done = localEnv.store.getTask(id)!!
            assertEquals(DownloadState.COMPLETED, done.state)
            assertEquals(2, done.completedPages)
            assertNull(done.error)
            assertEquals(1, downloader.attemptsByUrl[page0Url])
            assertEquals(5, downloader.attemptsByUrl[page1Url])
            assertEquals(3, delays.size)
            assertEquals(1, source.pageRequests.size)
            val local = localEnv.manager.localPages("test", "comic-1", "ch-1")!!
            assertTrue(local.all { it.downloaded && it.localFile != null })
            assertTrue(listPartFiles(localEnv.paths.downloadsDir).isEmpty())
        } finally {
            localEnv.close()
        }
    }

    @Test(timeout = 30_000L)
    fun perPageRetryBudgetsAreIndependent() = runBlocking {
        val pageUrls = (0..2).map { "https://fake.test/budget-$it.jpg" }
        val source = FakeComicSource()
        source.pagesHandler = { _, _ -> pageUrls.mapIndexed { index, url -> ComicPage(index, url) } }
        val downloader = RecordingPageDownloader(behavior = { _, attempt, _, _ ->
            if (attempt <= 3) throw SourceException.Http(503)
            null
        })
        val delays = CopyOnWriteArrayList<Long>()
        val localEnv = TestEnv(
            tempFolder,
            source = source,
            downloader = downloader,
            retryPolicy = DownloadRetryPolicy(delay = { millis -> delays += millis }),
        )
        try {
            localEnv.manager.start()
            val id = localEnv.manager.enqueue(testComic(), testChapter(pageCount = 3))!!
            localEnv.manager.awaitIdle(10_000)
            val task = localEnv.store.getTask(id)!!
            assertEquals(DownloadState.COMPLETED, task.state)
            assertEquals(3, task.completedPages)
            assertNull(task.error)
            assertEquals(12, downloader.totalAttempts)
            for (url in pageUrls) {
                assertEquals(4, downloader.attemptsByUrl[url])
            }
            val expectedDelays = List(3) { listOf(5_000L, 10_000L, 20_000L) }.flatten()
            assertEquals(expectedDelays, delays.toList())
            assertEquals(1, source.pageRequests.size)
            assertTrue(listPartFiles(localEnv.paths.downloadsDir).isEmpty())
        } finally {
            localEnv.close()
        }
    }

    @Test(timeout = 30_000L)
    fun pauseAndDeleteDuringBackoffCancelDelayWithoutStateWrite() = runBlocking {
        val source = FakeComicSource()
        source.pagesHandler = { chapterId, _ ->
            listOf(ComicPage(0, "https://fake.test/backoff-$chapterId.jpg"))
        }
        val downloader = RecordingPageDownloader(behavior = { _, _, _, _ ->
            throw IOException("connection reset")
        })
        val entered = AtomicInteger(0)
        val bothEntered = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val retryPolicy = DownloadRetryPolicy(maxAttempts = 4, delay = { _ ->
            if (entered.incrementAndGet() == 2) bothEntered.complete(Unit)
            gate.await()
        })
        val localEnv = TestEnv(
            tempFolder,
            source = source,
            downloader = downloader,
            retryPolicy = retryPolicy,
            concurrency = 2,
        )
        try {
            localEnv.manager.start()
            val comic = testComic()
            val id1 = localEnv.manager.enqueue(
                comic,
                testChapter(id = "ch-pause", title = "暂停章节", pageCount = 1),
            )!!
            val id2 = localEnv.manager.enqueue(
                comic,
                testChapter(id = "ch-delete", title = "删除章节", pageCount = 1),
            )!!
            withTimeout(5_000) { bothEntered.await() }
            assertEquals(DownloadState.DOWNLOADING, localEnv.store.getTask(id1)?.state)
            assertEquals(DownloadState.DOWNLOADING, localEnv.store.getTask(id2)?.state)
            assertEquals(1, downloader.attemptsByUrl["https://fake.test/backoff-ch-pause.jpg"])
            assertEquals(1, downloader.attemptsByUrl["https://fake.test/backoff-ch-delete.jpg"])

            localEnv.manager.pause(id1)
            val pausedImmediately = localEnv.store.getTask(id1)!!
            assertEquals(DownloadState.PAUSED, pausedImmediately.state)
            assertNull(pausedImmediately.error)
            localEnv.manager.delete(id2)
            assertNull(localEnv.store.getTask(id2))

            localEnv.manager.awaitIdle(5_000)
            delay(100)
            val paused = localEnv.store.getTask(id1)!!
            assertEquals(DownloadState.PAUSED, paused.state)
            assertNull(paused.error)
            assertEquals(0, paused.completedPages)
            assertNull(localEnv.store.getTask(id2))
            assertEquals(2, downloader.totalAttempts)
            assertTrue(localEnv.manager.tasks.value.none { it.id == id2 })
            assertEquals(DownloadState.PAUSED, localEnv.manager.tasks.value.first { it.id == id1 }.state)
            assertTrue(listPartFiles(localEnv.paths.downloadsDir).isEmpty())
        } finally {
            localEnv.close()
        }
    }

    @Test(timeout = 30_000L)
    fun shutdownDuringBackoffRequeuesWithoutFailingWrite() = runBlocking {
        val source = FakeComicSource()
        source.pagesHandler = { _, _ ->
            listOf(ComicPage(0, "https://fake.test/shutdown-backoff.jpg"))
        }
        val downloader = RecordingPageDownloader(behavior = { _, _, _, _ ->
            throw IOException("connection reset")
        })
        val entered = CompletableDeferred<Unit>()
        val gate = CompletableDeferred<Unit>()
        val retryPolicy = DownloadRetryPolicy(maxAttempts = 4, delay = { _ ->
            entered.complete(Unit)
            gate.await()
        })
        val localEnv = TestEnv(
            tempFolder,
            source = source,
            downloader = downloader,
            retryPolicy = retryPolicy,
        )
        try {
            localEnv.manager.start()
            val id = localEnv.manager.enqueue(testComic(), testChapter(pageCount = 1))!!
            withTimeout(5_000) { entered.await() }
            assertEquals(DownloadState.DOWNLOADING, localEnv.store.getTask(id)?.state)
            assertEquals(1, downloader.totalAttempts)

            localEnv.manager.shutdown()
            val after = localEnv.store.getTask(id)!!
            assertEquals(DownloadState.QUEUED, after.state)
            assertNull(after.error)
            assertEquals(DownloadState.QUEUED, localEnv.manager.tasks.value.first { it.id == id }.state)
            delay(100)
            assertEquals(1, downloader.totalAttempts)
        } finally {
            localEnv.close()
        }
    }
}
