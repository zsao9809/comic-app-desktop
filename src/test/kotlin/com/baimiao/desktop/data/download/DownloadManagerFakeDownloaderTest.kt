package com.baimiao.desktop.data.download

import com.baimiao.desktop.core.model.ComicPage
import com.baimiao.desktop.core.model.SourceCapabilities
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files

class DownloadManagerFakeDownloaderTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test(timeout = 30_000L)
    fun concurrencySettingAppliesLiveForIncreaseAndDecrease() = runBlocking {
        val downloader = GatedPageDownloader()
        val fakeSource = FakeComicSource()
        fakeSource.pagesHandler = { chapterId, _ ->
            listOf(ComicPage(0, "https://fake.test/$chapterId-0.jpg"))
        }
        val localEnv = TestEnv(tempFolder, source = fakeSource, concurrency = 1, downloader = downloader)
        try {
            localEnv.manager.start()
            val comic = testComic()
            val chapters = (1..3).map { testChapter(id = "ch-$it", title = "第 $it 话", pageCount = 1) }
            val ids = chapters.map { localEnv.manager.enqueue(comic, it)!! }

            awaitUntil(5_000, "single download active at concurrency=1") {
                downloader.startedUrls.size == 1 && downloader.activeCount == 1
            }
            delay(200)
            assertEquals(1, downloader.startedUrls.size)
            assertEquals(1, downloader.maxActiveCount)
            var states = localEnv.store.listTasks().associate { it.id to it.state }
            assertEquals(DownloadState.DOWNLOADING, states[ids[0]])
            assertEquals(DownloadState.QUEUED, states[ids[1]])
            assertEquals(DownloadState.QUEUED, states[ids[2]])

            // Increasing concurrency must immediately claim another queued task.
            localEnv.settings.update { it.copy(downloadConcurrency = 2) }
            awaitUntil(5_000, "two downloads active after increasing concurrency") {
                downloader.startedUrls.size == 2 && downloader.activeCount == 2
            }
            delay(200)
            assertEquals(2, downloader.maxActiveCount)
            assertEquals(2, downloader.startedUrls.size)
            states = localEnv.store.listTasks().associate { it.id to it.state }
            assertEquals(DownloadState.DOWNLOADING, states[ids[0]])
            assertEquals(DownloadState.DOWNLOADING, states[ids[1]])
            assertEquals(DownloadState.QUEUED, states[ids[2]])
            awaitUntil(3_000, "tasks flow reports two downloading") {
                localEnv.manager.tasks.value.count { it.state == DownloadState.DOWNLOADING } == 2
            }

            // Decreasing concurrency must requeue and cancel the excess active task (without losing progress or failing).
            localEnv.settings.update { it.copy(downloadConcurrency = 1) }
            awaitUntil(5_000, "excess task requeued and cancelled") {
                downloader.activeCount == 1 &&
                    localEnv.store.listTasks().count { it.state == DownloadState.DOWNLOADING } == 1 &&
                    localEnv.store.listTasks().count { it.state == DownloadState.QUEUED } == 2
            }
            delay(200)
            assertEquals(2, downloader.startedUrls.size)
            assertEquals(2, downloader.maxActiveCount)
            states = localEnv.store.listTasks().associate { it.id to it.state }
            assertEquals(DownloadState.DOWNLOADING, states[ids[0]])
            assertEquals(DownloadState.QUEUED, states[ids[1]])
            assertEquals(DownloadState.QUEUED, states[ids[2]])
            assertTrue(
                localEnv.store.listTasks().none {
                    it.state == DownloadState.FAILED || it.state == DownloadState.COMPLETED
                },
            )
            awaitUntil(3_000, "tasks flow reports requeued states") {
                localEnv.manager.tasks.value.count { it.state == DownloadState.DOWNLOADING } == 1 &&
                    localEnv.manager.tasks.value.count { it.state == DownloadState.QUEUED } == 2
            }
            // Task 1 is still actively downloading (its own .part may exist); the cancelled task 2 must be clean.
            val cancelledDir = chapterDirectory(localEnv.paths, "test", comic.id, "ch-2")
            awaitUntil(2_000, "cancelled task cleans its .part file") {
                listPartFiles(cancelledDir).isEmpty()
            }

            // Let task 1 finish; task 2 (oldest queued) runs next, still only one at a time.
            downloader.releaseAll()
            awaitUntil(5_000, "task 1 completes and task 2 starts") {
                localEnv.store.getTask(ids[0])?.state == DownloadState.COMPLETED &&
                    downloader.startedUrls.size == 3 &&
                    downloader.activeCount == 1
            }
            assertEquals(DownloadState.COMPLETED, localEnv.store.getTask(ids[0])?.state)
            assertEquals(DownloadState.DOWNLOADING, localEnv.store.getTask(ids[1])?.state)
            assertEquals(DownloadState.QUEUED, localEnv.store.getTask(ids[2])?.state)
            assertEquals(2, downloader.maxActiveCount)

            downloader.releaseAll()
            awaitUntil(5_000, "task 2 completes and task 3 starts") {
                localEnv.store.getTask(ids[1])?.state == DownloadState.COMPLETED &&
                    downloader.startedUrls.size == 4 &&
                    downloader.activeCount == 1
            }
            downloader.releaseAll()
            localEnv.manager.awaitIdle(10_000)

            val finalTasks = localEnv.store.listTasks()
            assertEquals(3, finalTasks.size)
            assertTrue(finalTasks.all { it.state == DownloadState.COMPLETED })
            assertTrue(finalTasks.all { it.completedPages == 1 && it.bytesDownloaded > 0L })
            assertEquals(2, downloader.maxActiveCount)
            assertTrue(listPartFiles(localEnv.paths.downloadsDir).isEmpty())
            assertTrue(localEnv.manager.localPages("test", comic.id, "ch-1")!!.all { it.downloaded })
            awaitUntil(3_000, "tasks flow shows all completed") {
                localEnv.manager.tasks.value.size == 3 &&
                    localEnv.manager.tasks.value.all { it.state == DownloadState.COMPLETED }
            }
        } finally {
            localEnv.close()
        }
    }

    @Test(timeout = 30_000L)
    fun shutdownRequeuesActiveTasksCleansPartsAndNextStartResumes() = runBlocking {
        val downloader = GatedPageDownloader()
        val fakeSource = FakeComicSource()
        fakeSource.pagesHandler = { chapterId, _ ->
            listOf(ComicPage(0, "https://fake.test/$chapterId.jpg"))
        }
        val localEnv = TestEnv(tempFolder, source = fakeSource, concurrency = 2, downloader = downloader)
        try {
            val strayDir = localEnv.paths.downloadsDir.resolve("stray")
            Files.createDirectories(strayDir)
            val strayPart = strayDir.resolve("page_0000.part")
            Files.write(strayPart, byteArrayOf(9, 9))

            localEnv.manager.start()
            assertFalse(Files.exists(strayPart))

            val comic = testComic()
            val ids = listOf("ch-1", "ch-2").map { chapterId ->
                localEnv.manager.enqueue(comic, testChapter(id = chapterId, title = chapterId, pageCount = 1))!!
            }
            awaitUntil(5_000, "both tasks downloading") {
                downloader.startedUrls.size == 2 && downloader.activeCount == 2
            }
            assertTrue(listPartFiles(localEnv.paths.downloadsDir).isNotEmpty())

            localEnv.manager.shutdown()

            val afterShutdown = localEnv.store.listTasks().associate { it.id to it.state }
            assertEquals(DownloadState.QUEUED, afterShutdown[ids[0]])
            assertEquals(DownloadState.QUEUED, afterShutdown[ids[1]])
            assertTrue(listPartFiles(localEnv.paths.downloadsDir).isEmpty())
            assertEquals(2, localEnv.manager.tasks.value.size)
            assertTrue(localEnv.manager.tasks.value.all { it.state == DownloadState.QUEUED })

            // Next start resumes unfinished tasks from persisted state.
            downloader.autoRelease = true
            localEnv.manager.start()
            localEnv.manager.awaitIdle(10_000)

            val finalTasks = localEnv.store.listTasks()
            assertEquals(2, finalTasks.size)
            assertTrue(finalTasks.all { it.state == DownloadState.COMPLETED })
            assertTrue(finalTasks.all { it.completedPages == 1 && it.bytesDownloaded > 0L })
            assertTrue(listPartFiles(localEnv.paths.downloadsDir).isEmpty())
            awaitUntil(3_000, "tasks flow shows completed after restart") {
                localEnv.manager.tasks.value.size == 2 &&
                    localEnv.manager.tasks.value.all { it.state == DownloadState.COMPLETED }
            }
        } finally {
            localEnv.close()
        }
    }

    @Test(timeout = 30_000L)
    fun deleteCancelsActiveDownloadAndRemovesTaskDirectory() = runBlocking {
        val downloader = GatedPageDownloader()
        val fakeSource = FakeComicSource()
        fakeSource.pagesHandler = { _, _ -> listOf(ComicPage(0, "https://fake.test/delete-me.jpg")) }
        val localEnv = TestEnv(tempFolder, source = fakeSource, concurrency = 2, downloader = downloader)
        try {
            localEnv.manager.start()
            val comic = testComic()
            val chapter = testChapter(id = "ch-del", pageCount = 1)
            val id = localEnv.manager.enqueue(comic, chapter)!!
            awaitUntil(5_000, "download active") {
                downloader.activeCount == 1
            }
            val taskDir = chapterDirectory(localEnv.paths, "test", comic.id, chapter.id)
            assertTrue(Files.isDirectory(taskDir))
            assertTrue(listPartFiles(localEnv.paths.downloadsDir).isNotEmpty())

            localEnv.manager.delete(id)

            assertNull(localEnv.store.getTask(id))
            assertTrue(localEnv.store.getTaskPages(id).isEmpty())
            assertFalse(Files.exists(taskDir))
            assertEquals(0, downloader.activeCount)
            assertTrue(localEnv.manager.tasks.value.isEmpty())
            assertTrue(listPartFiles(localEnv.paths.downloadsDir).isEmpty())
            localEnv.manager.awaitIdle(2_000)
        } finally {
            localEnv.close()
        }
    }

    @Test(timeout = 30_000L)
    fun enqueueIgnoresUnsupportedSourcesAndUnreadableChapters() = runBlocking {
        val supported = FakeComicSource(id = "test")
        val unsupported = FakeComicSource(
            id = "nosupport",
            capabilities = SourceCapabilities(supportsDownload = false),
        )
        val localEnv = TestEnv(
            tempFolder,
            source = supported,
            sourcesOverride = mapOf("test" to supported, "nosupport" to unsupported),
        )
        try {
            localEnv.manager.start()
            assertNull(localEnv.manager.enqueue(testComic(sourceId = "nosupport"), testChapter(sourceId = "nosupport")))
            assertNull(localEnv.manager.enqueue(testComic(sourceId = "missing"), testChapter(sourceId = "missing")))
            assertNull(
                localEnv.manager.enqueue(
                    testComic(),
                    testChapter(externalUrl = "https://external.test/chapter"),
                ),
            )
            // pageCount == 0 is allowed at enqueue time: Dongman only learns page counts from the viewer HTML.
            assertTrue(localEnv.store.listTasks().isEmpty())
            assertTrue(localEnv.manager.tasks.value.isEmpty())
            assertEquals(0, supported.pageRequests.size)
            assertEquals(0, unsupported.pageRequests.size)
        } finally {
            localEnv.close()
        }
    }

    @Test(timeout = 30_000L)
    fun dataSaverSettingIsPassedWhenFetchingPageList() = runBlocking {
        val downloader = GatedPageDownloader().apply { autoRelease = true }
        val fakeSource = FakeComicSource()
        fakeSource.pagesHandler = { _, _ -> listOf(ComicPage(0, "https://fake.test/ds.jpg")) }
        val localEnv = TestEnv(tempFolder, source = fakeSource, downloader = downloader)
        try {
            localEnv.settings.update { it.copy(reader = it.reader.copy(dataSaver = true)) }
            localEnv.manager.start()
            val id = localEnv.manager.enqueue(testComic(), testChapter(pageCount = 1))!!
            localEnv.manager.awaitIdle(10_000)
            assertEquals(DownloadState.COMPLETED, localEnv.store.getTask(id)?.state)
            assertEquals(listOf("ch-1" to true), fakeSource.pageRequests.toList())
        } finally {
            localEnv.close()
        }
    }
}
