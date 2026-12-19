package com.baimiao.desktop.data.download

import com.baimiao.desktop.core.model.ComicPage
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.InvalidPathException
import java.util.concurrent.CopyOnWriteArrayList

private data class WorkerSpaceScenario(
    val pageCount: Int,
    val freeAtWorker: Long,
    val expectedMessage: String,
)

class DownloadSpaceTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test(timeout = 30_000L)
    fun enqueueFailsTaskWithRoundedDiskMessageBelow32MiB() = runBlocking {
        var freeSpace = MIN_ENQUEUE_FREE_BYTES - 2L * TEST_MIB
        val source = FakeComicSource()
        source.pagesHandler = { _, _ -> listOf(ComicPage(0, "https://fake.test/low-disk-never.jpg")) }
        val downloader = RecordingPageDownloader()
        val localEnv = TestEnv(
            tempFolder,
            source = source,
            downloader = downloader,
            freeSpaceProvider = { freeSpace },
        )
        try {
            localEnv.manager.start()
            val comic = testComic()
            val id1 = localEnv.manager.enqueue(
                comic,
                testChapter(id = "ch-low-2mb", pageCount = 1),
            )!!
            val task1 = localEnv.store.getTask(id1)!!
            assertEquals(DownloadState.FAILED, task1.state)
            assertEquals("磁盘空间不足，请清理约 2 MB 后重试。", task1.error)
            assertEquals("磁盘空间不足，请清理约 2 MB 后重试。", localEnv.manager.lastMessage.value)
            assertEquals(DownloadState.FAILED, localEnv.manager.tasks.value.first { it.id == id1 }.state)

            freeSpace = MIN_ENQUEUE_FREE_BYTES - 1L
            val id2 = localEnv.manager.enqueue(
                comic,
                testChapter(id = "ch-low-1mb", title = "第 2 话", pageCount = 1),
            )!!
            val task2 = localEnv.store.getTask(id2)!!
            assertEquals(DownloadState.FAILED, task2.state)
            assertEquals("磁盘空间不足，请清理约 1 MB 后重试。", task2.error)
            assertEquals("磁盘空间不足，请清理约 1 MB 后重试。", localEnv.manager.lastMessage.value)

            assertEquals(2, localEnv.store.listTasks().size)
            assertTrue(downloader.startedUrls.isEmpty())
            assertTrue(source.pageRequests.isEmpty())
            assertTrue(localEnv.store.getTaskPages(id1).isEmpty())
            assertTrue(localEnv.store.getTaskPages(id2).isEmpty())
        } finally {
            localEnv.close()
        }
    }

    @Test(timeout = 30_000L)
    fun enqueueAllowsDownloadAtExactly32MiBFreeSpace() = runBlocking {
        val source = FakeComicSource()
        source.pagesHandler = { _, _ -> listOf(ComicPage(0, "https://fake.test/exact-space-0.jpg")) }
        val downloader = RecordingPageDownloader()
        val localEnv = TestEnv(
            tempFolder,
            source = source,
            downloader = downloader,
            freeSpaceProvider = { MIN_ENQUEUE_FREE_BYTES },
        )
        try {
            localEnv.manager.start()
            val id = localEnv.manager.enqueue(testComic(), testChapter(pageCount = 1))!!
            localEnv.manager.awaitIdle(10_000)
            val task = localEnv.store.getTask(id)!!
            assertEquals(DownloadState.COMPLETED, task.state)
            assertNull(task.error)
            assertEquals(1, task.completedPages)
            assertEquals(1, downloader.totalAttempts)
        } finally {
            localEnv.close()
        }
    }

    @Test(timeout = 30_000L)
    fun retryWithInsufficientSpaceKeepsTaskFailedThenRecovers() = runBlocking {
        var freeSpace = TEST_FREE_SPACE_BYTES
        val source = FakeComicSource()
        source.pagesHandler = { _, _ -> emptyList() }
        val downloader = RecordingPageDownloader()
        val localEnv = TestEnv(
            tempFolder,
            source = source,
            downloader = downloader,
            freeSpaceProvider = { freeSpace },
        )
        try {
            localEnv.manager.start()
            val id = localEnv.manager.enqueue(testComic(), testChapter(pageCount = 1))!!
            localEnv.manager.awaitIdle(10_000)
            val initiallyFailed = localEnv.store.getTask(id)!!
            assertEquals(DownloadState.FAILED, initiallyFailed.state)
            assertEquals("没有找到这本作品。", initiallyFailed.error)
            assertEquals(1, source.pageRequests.size)

            freeSpace = MIN_ENQUEUE_FREE_BYTES - TEST_MIB
            localEnv.manager.retry(id)
            val stillFailed = localEnv.store.getTask(id)!!
            assertEquals(DownloadState.FAILED, stillFailed.state)
            assertEquals("磁盘空间不足，请清理约 1 MB 后重试。", stillFailed.error)
            assertEquals("磁盘空间不足，请清理约 1 MB 后重试。", localEnv.manager.lastMessage.value)
            assertEquals(1, source.pageRequests.size)
            assertTrue(downloader.startedUrls.isEmpty())
            assertEquals(DownloadState.FAILED, localEnv.manager.tasks.value.first { it.id == id }.state)

            freeSpace = TEST_FREE_SPACE_BYTES
            source.pagesHandler = { _, _ ->
                listOf(ComicPage(0, "https://fake.test/retry-space-recovered.jpg"))
            }
            localEnv.manager.retry(id)
            localEnv.manager.awaitIdle(10_000)
            val done = localEnv.store.getTask(id)!!
            assertEquals(DownloadState.COMPLETED, done.state)
            assertNull(done.error)
            assertEquals(1, done.completedPages)
            assertEquals(1, downloader.totalAttempts)
            assertEquals(2, source.pageRequests.size)
        } finally {
            localEnv.close()
        }
    }

    @Test(timeout = 30_000L)
    fun resumeWithInsufficientSpaceFailsTaskWithDiskMessage() = runBlocking {
        val policy = FakeNetworkPolicy(initialUnmetered = false)
        var freeSpace = TEST_FREE_SPACE_BYTES
        val source = FakeComicSource()
        source.pagesHandler = { _, _ -> listOf(ComicPage(0, "https://fake.test/paused-never.jpg")) }
        val downloader = RecordingPageDownloader()
        val localEnv = TestEnv(
            tempFolder,
            source = source,
            downloader = downloader,
            networkPolicy = policy,
            freeSpaceProvider = { freeSpace },
            networkPollIntervalMs = 20L,
        )
        try {
            localEnv.manager.start()
            val id = localEnv.manager.enqueue(testComic(), testChapter(id = "ch-resume-space", pageCount = 1))!!
            assertEquals(DownloadState.QUEUED, localEnv.store.getTask(id)?.state)
            localEnv.manager.pause(id)
            assertEquals(DownloadState.PAUSED, localEnv.store.getTask(id)?.state)

            freeSpace = MIN_ENQUEUE_FREE_BYTES - TEST_MIB
            localEnv.manager.resume(id)
            val failed = localEnv.store.getTask(id)!!
            assertEquals(DownloadState.FAILED, failed.state)
            assertEquals("磁盘空间不足，请清理约 1 MB 后重试。", failed.error)
            assertEquals("磁盘空间不足，请清理约 1 MB 后重试。", localEnv.manager.lastMessage.value)
            assertTrue(downloader.startedUrls.isEmpty())
            assertTrue(source.pageRequests.isEmpty())
            assertEquals(DownloadState.FAILED, localEnv.manager.tasks.value.first { it.id == id }.state)
        } finally {
            localEnv.close()
        }
    }

    @Test(timeout = 30_000L)
    fun workerFailsWithoutRetryUsingEstimatedSpaceRequirement() = runBlocking {
        val scenarios = listOf(
            WorkerSpaceScenario(
                pageCount = 2,
                freeAtWorker = 7L * TEST_MIB,
                expectedMessage = "磁盘空间不足，请清理约 1 MB 后重试。",
            ),
            WorkerSpaceScenario(
                pageCount = 20,
                freeAtWorker = 7L * TEST_MIB,
                expectedMessage = "磁盘空间不足，请清理约 3 MB 后重试。",
            ),
        )
        for (scenario in scenarios) {
            val source = FakeComicSource()
            var freeSpace = TEST_FREE_SPACE_BYTES
            val pages = (0 until scenario.pageCount).map { index ->
                ComicPage(index, "https://fake.test/worker-space-${scenario.pageCount}-$index.jpg")
            }
            source.pagesHandler = { _, _ ->
                freeSpace = scenario.freeAtWorker
                pages
            }
            val downloader = RecordingPageDownloader()
            val localEnv = TestEnv(
                tempFolder,
                source = source,
                downloader = downloader,
                freeSpaceProvider = { freeSpace },
            )
            try {
                localEnv.manager.start()
                val id = localEnv.manager.enqueue(
                    testComic(),
                    testChapter(id = "ch-worker-space-${scenario.pageCount}", pageCount = scenario.pageCount),
                )!!
                localEnv.manager.awaitIdle(10_000)
                delay(80)
                val task = localEnv.store.getTask(id)!!
                assertEquals(DownloadState.FAILED, task.state)
                assertEquals(scenario.expectedMessage, task.error)
                assertEquals(scenario.expectedMessage, localEnv.manager.lastMessage.value)
                assertEquals(scenario.pageCount, task.totalPages)
                assertEquals(0, task.completedPages)
                assertTrue(downloader.startedUrls.isEmpty())
                assertEquals(1, source.pageRequests.size)
                assertEquals(scenario.pageCount, localEnv.store.getTaskPages(id).size)
            } finally {
                localEnv.close()
            }
        }
    }

    @Test(timeout = 30_000L)
    fun workerPerPageSpaceCheckFailsFatalMidTask() = runBlocking {
        val source = FakeComicSource()
        val pages = listOf(
            ComicPage(0, "https://fake.test/per-page-0.jpg"),
            ComicPage(1, "https://fake.test/per-page-1.jpg"),
        )
        source.pagesHandler = { _, _ -> pages }
        val downloader = RecordingPageDownloader()
        var freeCalls = 0
        val freeSpaceProvider: () -> Long = {
            freeCalls++
            if (freeCalls <= 3) TEST_FREE_SPACE_BYTES else 2L * TEST_MIB
        }
        val localEnv = TestEnv(
            tempFolder,
            source = source,
            downloader = downloader,
            freeSpaceProvider = freeSpaceProvider,
        )
        try {
            localEnv.manager.start()
            val comic = testComic()
            val chapter = testChapter(id = "ch-per-page", pageCount = 2)
            val id = localEnv.manager.enqueue(comic, chapter)!!
            localEnv.manager.awaitIdle(10_000)
            val task = localEnv.store.getTask(id)!!
            assertEquals(DownloadState.FAILED, task.state)
            assertEquals("磁盘空间不足，请清理约 6 MB 后重试。", task.error)
            assertEquals(1, task.completedPages)
            val storedPages = localEnv.store.getTaskPages(id)
            assertEquals(PageState.DONE, storedPages[0].state)
            assertEquals(PageState.PENDING, storedPages[1].state)
            assertEquals(listOf(pages[0].imageUrl), downloader.startedUrls.toList())
            assertEquals(1, downloader.totalAttempts)
            assertEquals(1, source.pageRequests.size)
            assertEquals(4, freeCalls)
        } finally {
            localEnv.close()
        }
    }

    @Test(timeout = 60_000L)
    fun diskFailuresAreFatalAndNotRetried() = runBlocking {
        val cases: List<Pair<Throwable, String>> = listOf(
            java.nio.file.FileSystemException("/tmp/page.part", null, "No space left on device") to
                "无法写入本地文件，请检查磁盘空间与权限。",
            java.sql.SQLException("disk I/O error") to "本地数据读写失败，请稍后重试。",
            InvalidPathException("bad", "Nul character not allowed") to "本地数据操作失败，请稍后重试。",
            SecurityException("read-only file system") to "本地数据操作失败，请稍后重试。",
            java.io.IOException("No space left on device (ENOSPC)") to "本地数据操作失败，请稍后重试。",
            java.io.IOException("disk full while writing page") to "本地数据操作失败，请稍后重试。",
            java.io.IOException("磁盘空间不足") to "本地数据操作失败，请稍后重试。",
        )
        for ((failure, expectedMessage) in cases) {
            val source = FakeComicSource()
            source.pagesHandler = { _, _ ->
                listOf(ComicPage(0, "https://fake.test/disk-failure.jpg"))
            }
            val downloader = RecordingPageDownloader(behavior = { _, _, _, _ -> throw failure })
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
                assertEquals(DownloadState.FAILED, task.state)
                assertEquals(expectedMessage, task.error)
                assertEquals(1, downloader.totalAttempts)
                assertTrue(delays.isEmpty())
                assertEquals(DownloadState.FAILED, localEnv.manager.tasks.value.first { it.id == id }.state)
            } finally {
                localEnv.close()
            }
        }
    }
}
