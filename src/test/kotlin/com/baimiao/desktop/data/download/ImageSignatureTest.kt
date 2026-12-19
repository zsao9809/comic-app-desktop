package com.baimiao.desktop.data.download

import com.baimiao.desktop.core.AppPaths
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.nio.file.Files
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

class ImageSignatureTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun newClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .writeTimeout(5, TimeUnit.SECONDS)
        .build()

    private fun closeClient(client: OkHttpClient) {
        runCatching { client.dispatcher.executorService.shutdown() }
        runCatching { client.connectionPool.evictAll() }
    }

    @Test
    fun sniffImageFormatRecognizesSupportedFormatsAndRejectsInvalidInputs() {
        assertEquals(ImageFormat.JPEG, sniffImageFormat(validJpegBytes("j")))
        assertEquals(ImageFormat.PNG, sniffImageFormat(validPngBytes("p")))
        assertEquals(ImageFormat.GIF, sniffImageFormat(validGifBytes("g")))
        assertEquals(ImageFormat.WEBP, sniffImageFormat(validWebpBytes("w")))
        assertEquals(ImageFormat.AVIF, sniffImageFormat(validAvifBytes("a")))

        assertEquals("jpg", extension(ImageFormat.JPEG))
        assertEquals("png", extension(ImageFormat.PNG))
        assertEquals("gif", extension(ImageFormat.GIF))
        assertEquals("webp", extension(ImageFormat.WEBP))
        assertEquals("avif", extension(ImageFormat.AVIF))

        assertNull(sniffImageFormat(ByteArray(0)))
        assertNull(sniffImageFormat(validJpegBytes("short").copyOf(11)))
        assertNull(sniffImageFormat("not-an-image".toByteArray(Charsets.UTF_8)))
        assertNull(sniffImageFormat("<html><body>nope</body></html>".toByteArray(Charsets.UTF_8)))
        val riffNotWebp = "RIFF0000WAVE".toByteArray(Charsets.US_ASCII)
        assertEquals(12, riffNotWebp.size)
        assertNull(sniffImageFormat(riffNotWebp))
        val ftypAtZero = "ftypavif0000".toByteArray(Charsets.US_ASCII)
        assertEquals(12, ftypAtZero.size)
        assertNull(sniffImageFormat(ftypAtZero))
    }

    @Test
    fun sniffFileReadsHeaderAndHandlesMissingShortAndDirectory() {
        val dir = tempFolder.newFolder("sniff").toPath()
        val pngFile = dir.resolve("a.bin")
        Files.write(pngFile, validPngBytes("file-png"))
        assertEquals(ImageFormat.PNG, sniffFile(pngFile))
        val avifFile = dir.resolve("b.dat")
        Files.write(avifFile, validAvifBytes("file-avif"))
        assertEquals(ImageFormat.AVIF, sniffFile(avifFile))
        val shortFile = dir.resolve("short.jpg")
        Files.write(shortFile, byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte()))
        assertNull(sniffFile(shortFile))
        assertNull(sniffFile(dir.resolve("missing.jpg")))
        assertNull(sniffFile(dir))
    }

    @Test(timeout = 30_000L)
    fun okHttpDownloaderChoosesExtensionFromMagicNotUrlOrContentType() = runBlocking {
        val server = MockWebServer()
        server.start()
        val client = newClient()
        val paths = AppPaths(tempFolder.newFolder("magic-paths").toPath())
        val downloader = OkHttpPageDownloader(client, paths)
        val cases = listOf(
            ImageFormat.JPEG to validJpegBytes("magic-jpeg"),
            ImageFormat.PNG to validPngBytes("magic-png"),
            ImageFormat.GIF to validGifBytes("magic-gif"),
            ImageFormat.WEBP to validWebpBytes("magic-webp"),
            ImageFormat.AVIF to validAvifBytes("magic-avif"),
        )
        try {
            for ((format, bytes) in cases) {
                val wrongContentType = if (format == ImageFormat.JPEG) "image/png" else "image/jpeg"
                server.enqueue(
                    MockResponse()
                        .setResponseCode(200)
                        .setHeader("Content-Type", wrongContentType)
                        .setBody(Buffer().write(bytes)),
                )
                val dir = tempFolder.newFolder("magic-${format.name.lowercase(Locale.ROOT)}").toPath()
                val downloaded = downloader.download(
                    imageUrl = server.url("/img/${format.name.lowercase(Locale.ROOT)}.wrong").toString(),
                    directory = dir,
                    baseName = "page_0000",
                )
                val expectedName = "page_0000.${extension(format)}"
                assertEquals(expectedName, downloaded.file.fileName.toString())
                assertEquals(bytes.size.toLong(), downloaded.bytes)
                assertArrayEquals(bytes, Files.readAllBytes(downloaded.file))
                assertEquals(format, sniffFile(downloaded.file))
                assertTrue(listPartFiles(dir).isEmpty())
            }
        } finally {
            server.shutdown()
            closeClient(client)
        }
    }

    @Test(timeout = 30_000L)
    fun okHttpDownloaderRejectsNonImageBodyWithoutLeavingFiles() = runBlocking {
        val server = MockWebServer()
        server.start()
        val client = newClient()
        val paths = AppPaths(tempFolder.newFolder("reject-paths").toPath())
        val downloader = OkHttpPageDownloader(client, paths)
        try {
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setHeader("Content-Type", "image/jpeg")
                    .setBody(Buffer().write("<html>not an image at all</html>".toByteArray(Charsets.UTF_8))),
            )
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setHeader("Content-Type", "image/png")
                    .setBody(Buffer().write(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte()))),
            )

            val dir1 = tempFolder.newFolder("bad-html").toPath()
            val error1 = runCatching {
                downloader.download(server.url("/bad/one.jpg").toString(), dir1, "page_0000")
            }.exceptionOrNull()
            assertTrue(error1 is FatalDownloadException)
            assertEquals("这一页不是有效的图片数据", error1?.message)
            assertEquals("这一页不是有效的图片数据", (error1 as FatalDownloadException).userMessage)
            assertTrue(listAllFiles(dir1).isEmpty())
            assertTrue(listPartFiles(dir1).isEmpty())

            val dir2 = tempFolder.newFolder("bad-short").toPath()
            val error2 = runCatching {
                downloader.download(server.url("/bad/two.jpg").toString(), dir2, "page_0000")
            }.exceptionOrNull()
            assertTrue(error2 is FatalDownloadException)
            assertEquals("这一页不是有效的图片数据", error2?.message)
            assertTrue(listAllFiles(dir2).isEmpty())
            assertFalse(Files.exists(dir2.resolve("page_0000.jpg")))
        } finally {
            server.shutdown()
            closeClient(client)
        }
    }

    @Test(timeout = 30_000L)
    fun okHttpDownloaderSendsExtraHeadersPerUrlAndOverridesDefaults() = runBlocking {
        val server = MockWebServer()
        server.start()
        val client = newClient()
        val paths = AppPaths(tempFolder.newFolder("header-paths").toPath())
        val resolvedUrls = CopyOnWriteArrayList<String>()
        val downloader = OkHttpPageDownloader(
            httpClient = client,
            paths = paths,
            extraHeaders = { url ->
                resolvedUrls += url
                mapOf(
                    "Referer" to "https://preview.test/ref",
                    "User-Agent" to "CustomAgent/1.0",
                    "X-Page-Url" to url,
                )
            },
        )
        try {
            val url1 = server.url("/hdr/one.jpg").toString()
            val url2 = server.url("/hdr/two.jpg").toString()
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setHeader("Content-Type", "image/jpeg")
                    .setBody(Buffer().write(validJpegBytes("hdr-1"))),
            )
            server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setHeader("Content-Type", "image/jpeg")
                    .setBody(Buffer().write(validJpegBytes("hdr-2"))),
            )
            val dir = tempFolder.newFolder("headers").toPath()
            val first = downloader.download(url1, dir, "page_0000")
            val second = downloader.download(url2, dir, "page_0001")
            assertTrue(Files.isRegularFile(first.file))
            assertTrue(Files.isRegularFile(second.file))
            assertEquals(listOf(url1, url2), resolvedUrls.toList())

            val request1 = server.takeRequest(1, TimeUnit.SECONDS)!!
            val request2 = server.takeRequest(1, TimeUnit.SECONDS)!!
            assertEquals("/hdr/one.jpg", request1.path)
            assertEquals("https://preview.test/ref", request1.getHeader("Referer"))
            assertEquals("CustomAgent/1.0", request1.getHeader("User-Agent"))
            assertEquals(url1, request1.getHeader("X-Page-Url"))
            assertTrue(request1.getHeader("Accept")!!.contains("image/"))
            assertEquals("/hdr/two.jpg", request2.path)
            assertEquals(url2, request2.getHeader("X-Page-Url"))
            assertEquals("CustomAgent/1.0", request2.getHeader("User-Agent"))
        } finally {
            server.shutdown()
            closeClient(client)
        }
    }
}
