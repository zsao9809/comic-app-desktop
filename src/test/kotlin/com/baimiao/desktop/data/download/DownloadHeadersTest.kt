package com.baimiao.desktop.data.download

import com.baimiao.desktop.core.model.ComicPage
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

class DownloadHeadersTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun imageResponse(bytes: ByteArray, contentType: String = "image/jpeg"): MockResponse =
        MockResponse()
            .setResponseCode(200)
            .setHeader("Content-Type", contentType)
            .setBody(Buffer().write(bytes))

    @Test(timeout = 30_000L)
    fun managerPassesInjectedHeadersToDefaultDownloader() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val requestedUrls = CopyOnWriteArrayList<String>()
            val source = FakeComicSource()
            val imageUrl = server.url("/headers/page-0.jpg").toString()
            source.pagesHandler = { _, _ -> listOf(ComicPage(0, imageUrl)) }
            val localEnv = TestEnv(
                tempFolder,
                source = source,
                extraImageHeaders = { url ->
                    requestedUrls += url
                    mapOf(
                        "Referer" to "https://preview.test/chapter/1",
                        "X-Image-Token" to "token-123",
                    )
                },
            )
            try {
                server.enqueue(imageResponse(validJpegBytes("header-page-0")))
                localEnv.manager.start()
                val id = localEnv.manager.enqueue(testComic(), testChapter(pageCount = 1))!!
                localEnv.manager.awaitIdle(10_000)
                val task = localEnv.store.getTask(id)!!
                assertEquals(DownloadState.COMPLETED, task.state)
                assertNull(task.error)
                assertEquals(listOf(imageUrl), requestedUrls.toList())

                val request = server.takeRequest(1, TimeUnit.SECONDS)!!
                assertEquals("/headers/page-0.jpg", request.path)
                assertEquals("https://preview.test/chapter/1", request.getHeader("Referer"))
                assertEquals("token-123", request.getHeader("X-Image-Token"))
                assertTrue(request.getHeader("User-Agent")!!.startsWith("Baimiao/"))
                assertTrue(request.getHeader("Accept")!!.contains("image/"))
            } finally {
                localEnv.close()
            }
        } finally {
            server.shutdown()
        }
    }

    @Test(timeout = 30_000L)
    fun injectedUserHeadersOverrideDefaultUserAgentAndAccept() = runBlocking {
        val server = MockWebServer()
        server.start()
        try {
            val source = FakeComicSource()
            val imageUrl = server.url("/headers/page-0").toString()
            source.pagesHandler = { _, _ -> listOf(ComicPage(0, imageUrl)) }
            val localEnv = TestEnv(
                tempFolder,
                source = source,
                extraImageHeaders = {
                    mapOf(
                        "User-Agent" to "CustomUA/9.0",
                        "Accept" to "image/webp",
                        "Referer" to "https://preview.test/ref",
                    )
                },
            )
            try {
                server.enqueue(imageResponse(validWebpBytes("header-webp"), "image/webp"))
                localEnv.manager.start()
                val id = localEnv.manager.enqueue(testComic(), testChapter(pageCount = 1))!!
                localEnv.manager.awaitIdle(10_000)
                val task = localEnv.store.getTask(id)!!
                assertEquals(DownloadState.COMPLETED, task.state)
                assertNull(task.error)
                val request = server.takeRequest(1, TimeUnit.SECONDS)!!
                assertEquals("CustomUA/9.0", request.getHeader("User-Agent"))
                assertEquals("image/webp", request.getHeader("Accept"))
                assertEquals("https://preview.test/ref", request.getHeader("Referer"))
                val storedPage = localEnv.store.getTaskPages(id).single()
                assertEquals(PageState.DONE, storedPage.state)
                assertTrue(storedPage.localPath!!.endsWith(".webp"))
            } finally {
                localEnv.close()
            }
        } finally {
            server.shutdown()
        }
    }
}
