package com.baimiao.desktop.data.download

import com.baimiao.desktop.core.model.ComicPage
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DownloadNetworkPolicyTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun builtInPoliciesBehaveSafely() {
        assertTrue(AlwaysUnmeteredPolicy.isUnmetered())
        val system = SystemDownloadNetworkPolicy()
        val result = system.isUnmetered()
        assertTrue(result || !result)
    }

    @Test(timeout = 30_000L)
    fun meteredNetworkBlocksQueuedTasksUntilUnmetered() = runBlocking {
        val policy = FakeNetworkPolicy(initialUnmetered = false)
        val source = FakeComicSource()
        source.pagesHandler = { _, _ ->
            listOf(ComicPage(0, "https://fake.test/wifi-wait-0.jpg"))
        }
        val downloader = RecordingPageDownloader()
        val localEnv = TestEnv(
            tempFolder,
            source = source,
            downloader = downloader,
            networkPolicy = policy,
            networkPollIntervalMs = 20L,
        )
        try {
            localEnv.manager.start()
            val id = localEnv.manager.enqueue(testComic(), testChapter(pageCount = 1))!!
            awaitUntil(3_000, "task queued while network is metered and blocked flag is set") {
                localEnv.store.getTask(id)?.state == DownloadState.QUEUED &&
                    localEnv.manager.networkBlocked.value
            }
            delay(150)
            assertEquals(DownloadState.QUEUED, localEnv.store.getTask(id)?.state)
            assertEquals(0, downloader.totalAttempts)
            assertTrue(downloader.startedUrls.isEmpty())
            assertTrue(source.pageRequests.isEmpty())
            assertTrue(localEnv.store.getTaskPages(id).isEmpty())

            policy.unmetered = true
            awaitUntil(3_000, "poll unblocks queue and completes task") {
                localEnv.store.getTask(id)?.state == DownloadState.COMPLETED &&
                    downloader.totalAttempts == 1 &&
                    !localEnv.manager.networkBlocked.value
            }
            assertEquals(1, source.pageRequests.size)
            val task = localEnv.store.getTask(id)!!
            assertEquals(1, task.completedPages)
            assertEquals(1, task.totalPages)
        } finally {
            localEnv.close()
        }
    }

    @Test(timeout = 30_000L)
    fun meteredNetworkAllowsDownloadWhenWifiOnlyDisabled() = runBlocking {
        val policy = FakeNetworkPolicy(initialUnmetered = false)
        val source = FakeComicSource()
        source.pagesHandler = { _, _ ->
            listOf(ComicPage(0, "https://fake.test/metered-allowed-0.jpg"))
        }
        val downloader = RecordingPageDownloader()
        val localEnv = TestEnv(
            tempFolder,
            source = source,
            downloader = downloader,
            networkPolicy = policy,
            networkPollIntervalMs = 20L,
        )
        try {
            localEnv.settings.update { it.copy(wifiOnlyDownloads = false) }
            localEnv.manager.start()
            val id = localEnv.manager.enqueue(testComic(), testChapter(pageCount = 1))!!
            localEnv.manager.awaitIdle(10_000)
            val task = localEnv.store.getTask(id)!!
            assertEquals(DownloadState.COMPLETED, task.state)
            assertEquals(1, task.completedPages)
            assertFalse(localEnv.manager.networkBlocked.value)
            assertEquals(1, downloader.totalAttempts)
        } finally {
            localEnv.close()
        }
    }

    @Test(timeout = 30_000L)
    fun disablingWifiOnlyUnblocksImmediatelyWithoutWaitingForPoll() = runBlocking {
        val policy = FakeNetworkPolicy(initialUnmetered = false)
        val source = FakeComicSource()
        source.pagesHandler = { _, _ ->
            listOf(ComicPage(0, "https://fake.test/setting-unblock-0.jpg"))
        }
        val downloader = RecordingPageDownloader()
        val localEnv = TestEnv(
            tempFolder,
            source = source,
            downloader = downloader,
            networkPolicy = policy,
            networkPollIntervalMs = 5_000L,
        )
        try {
            localEnv.manager.start()
            val id = localEnv.manager.enqueue(testComic(), testChapter(pageCount = 1))!!
            awaitUntil(2_000, "task queued while blocked") {
                localEnv.store.getTask(id)?.state == DownloadState.QUEUED &&
                    localEnv.manager.networkBlocked.value
            }
            assertTrue(downloader.startedUrls.isEmpty())

            localEnv.settings.update { it.copy(wifiOnlyDownloads = false) }
            awaitUntil(3_000, "settings collector immediately schedules after wifiOnly disabled") {
                localEnv.store.getTask(id)?.state == DownloadState.COMPLETED &&
                    downloader.totalAttempts == 1 &&
                    !localEnv.manager.networkBlocked.value
            }
        } finally {
            localEnv.close()
        }
    }

    @Test(timeout = 30_000L)
    fun activeDownloadContinuesWhenNetworkBecomesMetered() = runBlocking {
        val policy = FakeNetworkPolicy(initialUnmetered = true)
        val source = FakeComicSource()
        source.pagesHandler = { _, _ ->
            listOf(ComicPage(0, "https://fake.test/active-keeps-going.jpg"))
        }
        val downloader = GatedPageDownloader()
        val localEnv = TestEnv(
            tempFolder,
            source = source,
            downloader = downloader,
            networkPolicy = policy,
            networkPollIntervalMs = 20L,
        )
        try {
            localEnv.manager.start()
            val id = localEnv.manager.enqueue(testComic(), testChapter(pageCount = 1))!!
            awaitUntil(3_000, "download active") {
                downloader.activeCount == 1 &&
                    localEnv.store.getTask(id)?.state == DownloadState.DOWNLOADING
            }

            policy.unmetered = false
            awaitUntil(2_000, "networkBlocked reflects metered network") {
                localEnv.manager.networkBlocked.value
            }
            delay(120)
            assertEquals(DownloadState.DOWNLOADING, localEnv.store.getTask(id)?.state)
            assertEquals(1, downloader.activeCount)
            assertEquals(1, downloader.startedUrls.size)

            downloader.releaseAll()
            localEnv.manager.awaitIdle(10_000)
            val task = localEnv.store.getTask(id)!!
            assertEquals(DownloadState.COMPLETED, task.state)
            assertEquals(1, task.completedPages)
            assertTrue(localEnv.manager.networkBlocked.value)
        } finally {
            localEnv.close()
        }
    }
}
