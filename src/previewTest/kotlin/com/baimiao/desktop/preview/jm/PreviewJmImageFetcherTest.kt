package com.baimiao.desktop.preview.jm

import coil3.ImageLoader
import coil3.PlatformContext
import coil3.decode.DataSource
import coil3.fetch.SourceFetchResult
import coil3.request.Options
import coil3.toUri
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

class PreviewJmImageFetcherTest {
    private lateinit var server: MockWebServer
    private lateinit var health: SingleHostHealth
    private lateinit var downloader: JmImageDownloader
    private lateinit var imageLoader: ImageLoader
    private lateinit var options: Options

    private val jpegBytes = byteArrayOf(
        0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(),
        0x00, 0x10, 'J'.code.toByte(), 'F'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(),
        0x00, 0x01, 0x01, 0x00, 0x00, 0x01,
    )
    private val gifBytes = "GIF89a".toByteArray() + ByteArray(16)

    @Before
    fun setUp() {
        server = MockWebServer().also { it.start() }
        health = SingleHostHealth("image.test")
        downloader = JmImageDownloader(
            client = OkHttpClient(),
            hosts = health,
            clock = { 5_000L },
            urlFor = { _, path -> server.url(path).toString() },
        )
        imageLoader = ImageLoader.Builder(PlatformContext.INSTANCE)
            .memoryCache { null }
            .diskCache { null }
            .build()
        options = Options(PlatformContext.INSTANCE)
    }

    @After
    fun tearDown() {
        imageLoader.shutdown()
        server.shutdown()
    }

    @Test
    fun `cover and gif urls pass through as raw bytes while other schemes are ignored`() = runBlocking {
        val fetcherFactory = JmImageFetcher(downloader)
        assertNull(fetcherFactory.create("https://example.com/a.jpg".toUri(), options, imageLoader))
        assertNull(fetcherFactory.create("demoimg://cover/demo_cover_1.webp".toUri(), options, imageLoader))
        assertNull(JmImageFetcher(null).create(JmImageUrl.buildCover("1493891").toUri(), options, imageLoader))

        server.enqueue(imageResponse(jpegBytes, "image/jpeg"))
        val coverUrl = JmImageUrl.buildCover("1493891")
        val coverFetcher = fetcherFactory.create(coverUrl.toUri(), options, imageLoader)
            ?: error("no fetcher for JM cover URL")
        val cover = coverFetcher.fetch() as SourceFetchResult
        assertEquals("image/jpeg", cover.mimeType)
        assertEquals(DataSource.NETWORK, cover.dataSource)
        assertArrayEquals(jpegBytes, cover.readBytes())
        assertEquals("/media/albums/1493891_3x4.jpg", server.takeRequest().requestUrl!!.encodedPath)
        assertEquals(1, health.successes.size)
        assertTrue(health.failures.isEmpty())

        server.enqueue(imageResponse(gifBytes, "image/gif"))
        val gifUrl = JmImageUrl.build(
            photoId = 350_234L,
            stripCount = 4,
            fileName = "00002.gif",
            path = "/media/photos/350234/00002.gif",
        )
        val gifFetcher = fetcherFactory.create(gifUrl.toUri(), options, imageLoader)
            ?: error("no fetcher for JM GIF URL")
        val gif = gifFetcher.fetch() as SourceFetchResult
        assertEquals("image/gif", gif.mimeType)
        assertEquals(DataSource.NETWORK, gif.dataSource)
        assertArrayEquals(gifBytes, gif.readBytes())
        assertEquals(2, health.successes.size)
        assertTrue(health.failures.isEmpty())
    }

    @Test
    fun `scrambled page is descrambled re-encoded as jpeg and keeps strip order`() = runBlocking {
        val stripCount = 3
        val width = 8
        val height = 12
        val segments = JmStripRules.layout(height, stripCount)
        val original = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        val bandColors = intArrayOf(
            Color(255, 0, 0).rgb,
            Color(0, 255, 0).rgb,
            Color(0, 0, 255).rgb,
        )
        segments.forEachIndexed { index, segment ->
            for (y in segment.targetTop until segment.targetTop + segment.height) {
                for (x in 0 until width) {
                    original.setRGB(x, y, bandColors[index])
                }
            }
        }
        val scrambled = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        segments.forEachIndexed { _, segment ->
            for (y in 0 until segment.height) {
                for (x in 0 until width) {
                    scrambled.setRGB(x, segment.sourceTop + y, original.getRGB(x, segment.targetTop + y))
                }
            }
        }
        val png = ByteArrayOutputStream().also { out ->
            assertTrue(ImageIO.write(scrambled, "png", out))
        }.toByteArray()

        server.enqueue(imageResponse(png, "image/png"))
        val url = JmImageUrl.build(
            photoId = 350_234L,
            stripCount = stripCount,
            fileName = "00001.png",
            path = "/media/photos/350234/00001.png",
        )
        val fetcher = JmImageFetcher(downloader).create(url.toUri(), options, imageLoader)
            ?: error("no fetcher for JM page URL")
        val result = fetcher.fetch() as SourceFetchResult
        assertEquals("image/jpeg", result.mimeType)
        assertEquals(DataSource.NETWORK, result.dataSource)
        assertEquals("/media/photos/350234/00001.png", server.takeRequest().requestUrl!!.encodedPath)

        val output = result.readBytes()
        assertTrue(JmImageCodec.looksLikeImage(output))
        val decoded = JmImageCodec.decode(output, 0)
            ?: error("processed JPEG should decode")
        assertEquals(width, decoded.width)
        assertEquals(height, decoded.height)

        // Top band must be red, middle green, bottom blue again (JPEG lossy, so use tolerances).
        val top = Color(decoded.getRGB(width / 2, 2))
        val middle = Color(decoded.getRGB(width / 2, 6))
        val bottom = Color(decoded.getRGB(width / 2, 10))
        assertTrue("top=$top", top.red > 170 && top.green < 90 && top.blue < 90)
        assertTrue("middle=$middle", middle.green > 170 && middle.red < 90 && middle.blue < 90)
        assertTrue("bottom=$bottom", bottom.blue > 170 && bottom.red < 90 && bottom.green < 90)
        assertEquals(1, health.successes.size)
        assertTrue(health.failures.isEmpty())
    }

    private fun imageResponse(bytes: ByteArray, contentType: String): MockResponse =
        MockResponse()
            .setResponseCode(200)
            .setHeader("Content-Type", contentType)
            .setBody(Buffer().write(bytes))

    private fun SourceFetchResult.readBytes(): ByteArray {
        try {
            return source.source().readByteArray()
        } finally {
            source.close()
        }
    }

    private class SingleHostHealth(private val host: String) : JmImageHostHealth {
        val successes = mutableListOf<Long>()
        val failures = mutableListOf<Long>()

        override fun orderedImageHosts(exclude: Set<String>): List<String> =
            if (host in exclude) emptyList() else listOf(host)

        override fun nextImageHost(exclude: Set<String>): String? =
            orderedImageHosts(exclude).firstOrNull()

        override fun markImageSuccess(host: String, latencyMs: Long) {
            successes += latencyMs
        }

        override fun markImageFailure(host: String, retryAfterMs: Long) {
            failures += retryAfterMs
        }
    }
}
