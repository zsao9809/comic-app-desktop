package com.baimiao.desktop.preview.jm

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import okio.Path.Companion.toPath
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.TimeUnit

class PreviewJmImageDownloaderTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var primary: MockWebServer
    private lateinit var secondary: MockWebServer
    private lateinit var client: OkHttpClient
    private lateinit var domains: JmDomainManager
    private lateinit var hosts: List<String>
    private lateinit var firstHost: String
    private lateinit var secondHost: String
    private var now: Long = 1_800_000_000_000L
    private var storageCounter: Int = 0

    private val target = JmImageRequest(
        path = "/media/photos/350234/00001.webp",
        photoId = 350_234L,
        stripCount = 2,
        fileName = "00001.webp",
    )

    private val jpegBytes = byteArrayOf(
        0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(),
        0x00, 0x10, 'J'.code.toByte(), 'F'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(),
        0x00, 0x01, 0x01, 0x00, 0x00, 0x01,
    )

    private val pngBytes = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
        0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52,
    )

    @Before
    fun setUp() {
        primary = MockWebServer().also { it.start() }
        secondary = MockWebServer().also { it.start() }
        client = OkHttpClient()
        domains = newDomains()
        hosts = domains.imageCandidates()
        require(hosts.size >= 4) { "expected at least four image hosts, got ${hosts.size}" }
        firstHost = hosts[0]
        secondHost = hosts[1]
    }

    @After
    fun tearDown() {
        primary.shutdown()
        secondary.shutdown()
    }

    private fun newDomains(clock: () -> Long = { now }): JmDomainManager =
        JmDomainManager(
            storageFile = tempFolder.root
                .resolve("domains-${storageCounter++}.json")
                .absolutePath
                .toPath(),
            clock = clock,
        )

    private fun imageResponse(bytes: ByteArray, contentType: String = "image/jpeg"): MockResponse =
        MockResponse()
            .setResponseCode(200)
            .setHeader("Content-Type", contentType)
            .setBody(Buffer().write(bytes))

    private fun newDownloader(
        domainManager: JmDomainManager = domains,
        clock: () -> Long = { now },
        maxAttempts: Int = JmImageDownloader.MAX_ATTEMPTS,
        maxBytes: Int = JmImageDownloader.MAX_IMAGE_BYTES,
        totalTimeoutMs: Long = JmImageDownloader.TOTAL_TIMEOUT_MS,
    ): JmImageDownloader {
        val primaryBase = primary.url("/").toString().trimEnd('/')
        val secondaryBase = secondary.url("/").toString().trimEnd('/')
        return JmImageDownloader(
            client = client,
            hosts = object : JmImageHostHealth {
                override fun orderedImageHosts(exclude: Set<String>): List<String> =
                    domainManager.orderedImageHosts(exclude)

                override fun nextImageHost(exclude: Set<String>): String? =
                    domainManager.nextImageHost(exclude)

                override fun markImageSuccess(host: String, latencyMs: Long) =
                    domainManager.markImageSuccess(host, latencyMs)

                override fun markImageFailure(host: String, retryAfterMs: Long) =
                    domainManager.markImageFailure(host, retryAfterMs)
            },
            clock = clock,
            urlFor = { host, path ->
                val base = if (host == firstHost) primaryBase else secondaryBase
                "$base$path"
            },
            maxAttempts = maxAttempts,
            maxBytes = maxBytes,
            totalTimeoutMs = totalTimeoutMs,
        )
    }

    @Test
    fun `successful download returns image bytes and sends JM headers`() = runBlocking {
        // Public constructor + default https URL builder; rewrite the selected host to MockWebServer.
        val rewriteClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val original = chain.request()
                assertEquals("https", original.url.scheme)
                assertEquals(target.path, original.url.encodedPath)
                assertEquals(firstHost, original.url.host)
                val rewritten = when (original.url.host) {
                    firstHost -> primary.url(original.url.encodedPath)
                    secondHost -> secondary.url(original.url.encodedPath)
                    else -> error("unexpected host ${original.url.host}")
                }
                chain.proceed(original.newBuilder().url(rewritten).build())
            }
            .build()
        primary.enqueue(imageResponse(jpegBytes))

        val bytes = JmImageDownloader(rewriteClient, domains, clock = { now }).download(target)

        assertArrayEquals(jpegBytes, bytes)
        val request = primary.takeRequest()
        assertEquals("GET", request.method)
        assertEquals(target.path, request.requestUrl!!.encodedPath)
        assertEquals(JmImageHeaders.USER_AGENT, request.getHeader("user-agent"))
        assertEquals(JmImageHeaders.X_REQUESTED_WITH, request.getHeader("x-requested-with"))
        assertEquals(JmImageHeaders.REFERER, request.getHeader("referer"))
        assertEquals("image/avif,image/webp,image/apng,image/*,*/*;q=0.8", request.getHeader("accept"))
        assertEquals(0, secondary.requestCount)
        assertEquals(firstHost, domains.orderedImageHosts().first())
    }

    @Test
    fun `successful download records elapsed latency and updates host ranking`() = runBlocking {
        domains.markImageSuccess(firstHost, latencyMs = 100L)
        domains.markImageSuccess(secondHost, latencyMs = 1_000L)
        assertEquals(listOf(firstHost, secondHost), domains.orderedImageHosts().take(2))

        primary.enqueue(imageResponse(jpegBytes))
        var tick = 0L
        val tickingClock = { now + (++tick) * 5_000L }

        val bytes = newDownloader(clock = tickingClock).download(target)

        assertArrayEquals(jpegBytes, bytes)
        assertEquals(1, primary.requestCount)
        assertEquals(0, secondary.requestCount)
        // firstHost's latency sample (5000ms) pushes its EWMA above secondHost's 1000ms.
        assertEquals(secondHost, domains.orderedImageHosts().first())
        assertTrue(domains.orderedImageHosts().indexOf(secondHost) < domains.orderedImageHosts().indexOf(firstHost))
    }

    @Test
    fun `not found and other client errors stop without failover or health penalty`() = runBlocking {
        primary.enqueue(MockResponse().setResponseCode(404).setBody("missing"))
        assertNull(newDownloader().download(target))

        primary.enqueue(MockResponse().setResponseCode(400).setBody("bad request"))
        assertNull(newDownloader().download(target))

        assertEquals(2, primary.requestCount)
        assertEquals(0, secondary.requestCount)
        assertEquals(hosts, domains.orderedImageHosts())
    }

    @Test
    fun `server error fails over and cools the bad host for later downloads`() = runBlocking {
        primary.enqueue(MockResponse().setResponseCode(500).setBody("boom"))
        secondary.enqueue(imageResponse(pngBytes, "image/png"))

        val bytes = newDownloader().download(target)

        assertArrayEquals(pngBytes, bytes)
        assertEquals(1, primary.requestCount)
        assertEquals(1, secondary.requestCount)
        val ordered = domains.orderedImageHosts()
        assertEquals(secondHost, ordered.first())
        assertEquals(firstHost, ordered.last())

        secondary.enqueue(imageResponse(jpegBytes, "image/jpeg"))
        val next = newDownloader().download(target)

        assertArrayEquals(jpegBytes, next)
        assertEquals(1, primary.requestCount)
        assertEquals(2, secondary.requestCount)
    }

    @Test
    fun `forbidden response fails over and cools the host`() = runBlocking {
        primary.enqueue(MockResponse().setResponseCode(403).setBody("blocked"))
        secondary.enqueue(imageResponse(jpegBytes))

        val bytes = newDownloader().download(target)

        assertArrayEquals(jpegBytes, bytes)
        assertEquals(1, primary.requestCount)
        assertEquals(1, secondary.requestCount)
        assertEquals(secondHost, domains.orderedImageHosts().first())
        assertEquals(firstHost, domains.orderedImageHosts().last())
    }

    @Test
    fun `rate limit honors Retry-After cooldown while failing over`() = runBlocking {
        primary.enqueue(
            MockResponse()
                .setResponseCode(429)
                .setHeader("Retry-After", "120")
                .setBody("slow down"),
        )
        secondary.enqueue(imageResponse(jpegBytes))

        val bytes = newDownloader().download(target)

        assertArrayEquals(jpegBytes, bytes)
        assertEquals(1, primary.requestCount)
        assertEquals(1, secondary.requestCount)
        assertEquals(secondHost, domains.orderedImageHosts().first())

        // A third host failing without Retry-After gets the default 60s cooldown. While both are
        // cooling, the 120s host must rank behind it; after 70s the default host becomes trial
        // while the Retry-After host is still cooling; after 125s both are trial with equal
        // failures and fall back to stored host order.
        val thirdHost = hosts[2]
        domains.markImageFailure(thirdHost)
        assertTrue(
            domains.orderedImageHosts().indexOf(firstHost) >
                domains.orderedImageHosts().indexOf(thirdHost),
        )
        now += 70_000L
        assertTrue(
            domains.orderedImageHosts().indexOf(firstHost) >
                domains.orderedImageHosts().indexOf(thirdHost),
        )
        now += 55_000L
        assertTrue(
            domains.orderedImageHosts().indexOf(firstHost) <
                domains.orderedImageHosts().indexOf(thirdHost),
        )
    }

    @Test
    fun `non image 200 response fails over and cools the host`() = runBlocking {
        primary.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setHeader("Content-Type", "text/html")
                .setBody("<html><body>portal login page</body></html>"),
        )
        secondary.enqueue(imageResponse(jpegBytes))

        val bytes = newDownloader().download(target)

        assertArrayEquals(jpegBytes, bytes)
        assertEquals(1, primary.requestCount)
        assertEquals(1, secondary.requestCount)
        assertEquals(secondHost, domains.orderedImageHosts().first())
        assertEquals(firstHost, domains.orderedImageHosts().last())
    }

    @Test
    fun `all attempts failing returns null after max attempts`() = runBlocking {
        primary.enqueue(MockResponse().setResponseCode(500))
        repeat(JmImageDownloader.MAX_ATTEMPTS) {
            secondary.enqueue(MockResponse().setResponseCode(503))
        }

        val bytes = newDownloader().download(target)

        assertNull(bytes)
        assertEquals(1, primary.requestCount)
        assertEquals(JmImageDownloader.MAX_ATTEMPTS - 1, secondary.requestCount)
        val ordered = domains.orderedImageHosts()
        assertEquals(hosts[3], ordered.first())
        assertEquals(
            setOf(firstHost, secondHost, hosts[2]),
            ordered.takeLast(JmImageDownloader.MAX_ATTEMPTS).toSet(),
        )
    }

    @Test
    fun `oversized response body is rejected and fails over`() = runBlocking {
        val tooLarge = ByteArray(64)
        tooLarge[0] = 0xFF.toByte()
        tooLarge[1] = 0xD8.toByte()
        tooLarge[2] = 0xFF.toByte()
        primary.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setChunkedBody(Buffer().write(tooLarge), 8),
        )
        secondary.enqueue(imageResponse(jpegBytes))

        val bytes = newDownloader(maxBytes = 32).download(target)

        assertArrayEquals(jpegBytes, bytes)
        assertEquals(1, primary.requestCount)
        assertEquals(1, secondary.requestCount)
        assertEquals(secondHost, domains.orderedImageHosts().first())
    }

    @Test
    fun `cancellation cancels in flight request without penalizing host`() = runBlocking {
        primary.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        var result: ByteArray? = null
        val job = launch(Dispatchers.Default) {
            result = newDownloader().download(target)
        }
        val request = primary.takeRequest(2, TimeUnit.SECONDS)
        assertNotNull(request)
        job.cancelAndJoin()

        assertTrue(job.isCancelled)
        assertNull(result)
        assertEquals(hosts, domains.orderedImageHosts())

        // The cancelled attempt must not consume the host or leave the downloader stuck.
        primary.enqueue(imageResponse(jpegBytes))
        val next = newDownloader().download(target)
        assertArrayEquals(jpegBytes, next)
        assertEquals(2, primary.requestCount)
        assertEquals(0, secondary.requestCount)
    }
}
