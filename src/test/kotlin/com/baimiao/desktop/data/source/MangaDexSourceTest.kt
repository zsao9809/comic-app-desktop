package com.baimiao.desktop.data.source

import com.baimiao.desktop.core.model.MangaSort
import com.baimiao.desktop.core.model.PublicationStatus
import com.baimiao.desktop.core.model.SearchFilters
import com.baimiao.desktop.core.model.SourceException
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.decodeFromString
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import okio.BufferedSource
import okio.Source
import okio.Timeout
import okio.buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.EOFException
import java.io.IOException
import java.time.Instant
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

class MangaDexSourceTest {
    private lateinit var server: MockWebServer
    private lateinit var source: MangaDexSource

    private fun fixture(name: String): String =
        checkNotNull(javaClass.getResource("/fixtures/mangadex/$name")) { "missing fixture $name" }.readText()

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        source = MangaDexSource(
            http = defaultSourceHttpClient("Baimiao-Test/1.0"),
            baseUrl = server.url("/").toString().trimEnd('/'),
            rateLimiter = SourceRateLimiter(maxRequests = 1000, windowMillis = 1_000L),
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun json(body: String, code: Int = 200) = MockResponse().setResponseCode(code).setBody(body)

    private suspend fun assertSourceError(expected: Class<out SourceException>, block: suspend () -> Unit): SourceException {
        try {
            block()
            fail("Expected ${expected.simpleName}")
            throw AssertionError()
        } catch (e: SourceException) {
            assertTrue("Expected ${expected.simpleName}, got ${e::class.simpleName}", expected.isInstance(e))
            return e
        }
    }

    @Test
    fun `popular sends chinese safe and popular query and maps page`() = runBlocking {
        server.enqueue(json(fixture("manga_list_zh.json")))
        val page = source.popular(limit = 2, offset = 0)
        assertEquals(2, page.items.size)
        assertEquals(42, page.total)
        assertTrue(page.hasMore)
        assertEquals(2, page.nextOffset)
        assertEquals("山月记", page.items.first().title)
        val request = server.takeRequest()
        assertEquals("/manga", request.requestUrl!!.encodedPath)
        assertEquals("Baimiao-Test/1.0", request.getHeader("User-Agent"))
        val url = request.requestUrl!!
        assertEquals("2", url.queryParameter("limit"))
        assertEquals("0", url.queryParameter("offset"))
        assertEquals("desc", url.queryParameter("order[followedCount]"))
        assertEquals(listOf("safe"), url.queryParameterValues("contentRating[]"))
        assertEquals(listOf("zh", "zh-hk"), url.queryParameterValues("availableTranslatedLanguage[]"))
        assertEquals(listOf("cover_art", "author", "artist"), url.queryParameterValues("includes[]"))
        assertEquals("true", url.queryParameter("hasAvailableChapters"))
    }

    @Test
    fun `search applies title tags statuses and requested sort`() = runBlocking {
        server.enqueue(json(fixture("manga_list_zh.json")))
        val page = source.search(
            filters = SearchFilters(
                query = " 山月 ",
                tagIds = setOf("tag-fantasy"),
                statuses = setOf(PublicationStatus.ONGOING),
                sort = MangaSort.RELEVANCE,
            ),
            limit = 2,
            offset = 0,
        )
        assertEquals("山月记", page.items.first().title)
        val url = server.takeRequest().requestUrl!!
        assertEquals("山月", url.queryParameter("title"))
        assertEquals(listOf("tag-fantasy"), url.queryParameterValues("includedTags[]"))
        assertEquals("AND", url.queryParameter("includedTagsMode"))
        assertEquals(listOf("ongoing"), url.queryParameterValues("status[]"))
        assertEquals("desc", url.queryParameter("order[relevance]"))
    }

    @Test
    fun `search without query maps relevance to popular order`() = runBlocking {
        server.enqueue(json(fixture("manga_list_zh.json")))
        source.search(SearchFilters(query = "", sort = MangaSort.RELEVANCE), limit = 2, offset = 0)
        val url = server.takeRequest().requestUrl!!
        assertEquals("desc", url.queryParameter("order[followedCount]"))
        assertEquals(null, url.queryParameter("order[relevance]"))
    }

    @Test
    fun `chapters filter external and empty page chapters and send safe params`() = runBlocking {
        server.enqueue(json(fixture("chapter_feed_zh.json")))
        val page = source.chapters("manga-1", 0, 10)
        assertEquals(listOf("ch-57-1", "ch-oneshot", "ch-57-2"), page.items.map { it.id })
        assertEquals(4, page.total)
        assertFalse(page.hasMore)
        assertTrue(page.items.all { it.externalUrl == null && it.pageCount > 0 })
        val request = server.takeRequest()
        assertEquals("/manga/manga-1/feed", request.requestUrl!!.encodedPath)
        val url = request.requestUrl!!
        assertEquals("0", url.queryParameter("includeExternalUrl"))
        assertEquals("0", url.queryParameter("includeEmptyPages"))
        assertEquals("0", url.queryParameter("includeUnavailable"))
        assertEquals("0", url.queryParameter("includeFutureUpdates"))
        assertEquals(listOf("zh", "zh-hk"), url.queryParameterValues("translatedLanguage[]"))
        assertEquals(listOf("safe"), url.queryParameterValues("contentRating[]"))
        assertEquals(listOf("scanlation_group"), url.queryParameterValues("includes[]"))
    }

    @Test
    fun `at home builds data saver urls and preserves base path`() = runBlocking {
        server.enqueue(json(fixture("at_home.json")))
        val pages = source.pages("chapter-1", dataSaver = true)
        assertEquals(2, pages.size)
        assertEquals(
            "https://cdn.example.invalid/temporary-token/data-saver/redactedhash/1-redacted-saver.jpg",
            pages.first().imageUrl,
        )
        assertEquals(listOf(0, 1), pages.map { it.index })
        assertEquals("/at-home/server/chapter-1", server.takeRequest().path)
    }

    @Test
    fun `empty data saver list falls back to original images`() = runBlocking {
        server.enqueue(
            json(
                """{"result":"ok","baseUrl":"https://cdn.example.invalid/token/","chapter":{"hash":"h","data":["a.jpg"],"dataSaver":[]}}""",
            ),
        )
        val pages = source.pages("chapter-1", dataSaver = true)
        assertEquals(listOf("https://cdn.example.invalid/token/data/h/a.jpg"), pages.map { it.imageUrl })
    }

    @Test
    fun `empty at home chapter maps to not found`() = runBlocking {
        server.enqueue(json("""{"result":"ok","baseUrl":"https://cdn.example.invalid","chapter":{"hash":"","data":[],"dataSaver":[]}}"""))
        assertSourceError(SourceException.NotFound::class.java) { source.pages("chapter-1", false) }
        Unit
    }

    @Test
    fun `rate limit not found server error and malformed body map correctly`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(429).addHeader("Retry-After", "12").setBody("slow"))
        val limited = assertSourceError(SourceException.RateLimited::class.java) { source.popular(10, 0) } as SourceException.RateLimited
        assertEquals(12L, limited.retryAfterSeconds)
        assertTrue(limited.isRetryable)

        server.enqueue(MockResponse().setResponseCode(404).setBody("missing"))
        assertSourceError(SourceException.NotFound::class.java) { source.detail("missing") }

        server.enqueue(MockResponse().setResponseCode(503).setBody("down"))
        val http = assertSourceError(SourceException.Http::class.java) { source.popular(10, 0) } as SourceException.Http
        assertEquals(503, http.code)
        assertTrue(http.isRetryable)

        // OkHttp retries a 408 once automatically; answer both attempts so the HTTP error surfaces as Http(408).
        server.enqueue(MockResponse().setResponseCode(408).setBody("timeout"))
        server.enqueue(MockResponse().setResponseCode(408).setBody("timeout"))
        val http408 = assertSourceError(SourceException.Http::class.java) { source.popular(10, 0) } as SourceException.Http
        assertEquals(408, http408.code)
        assertTrue(http408.isRetryable)

        server.enqueue(json("""{"data":"oops"}"""))
        assertSourceError(SourceException.Parse::class.java) { source.popular(10, 0) }
        Unit
    }

    @Test
    fun `tags are localized cached and can be cleared`() = runBlocking {
        val body = """{"result":"ok","data":[
            {"id":"t1","attributes":{"name":{"en":"Action"},"group":"genre"}},
            {"id":"t2","attributes":{"name":{"en":"Hentai"},"group":"content"}},
            {"id":"t3","attributes":{"name":{"zh":"悬疑"},"group":"genre"}}
        ]}"""
        server.enqueue(json(body))
        val first = source.tags()
        val second = source.tags()
        assertEquals(first, second)
        assertEquals(1, server.requestCount)
        assertEquals(listOf("动作", "悬疑"), first.map { it.name }.sorted())
        assertEquals("题材", first.first { it.id == "t1" }.group)
        assertFalse(first.any { it.id == "t2" })
        assertEquals("/manga/tag", server.takeRequest().path)

        source.clearTransientCache()
        server.enqueue(json(body))
        source.tags()
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `detail includes cover author artist relationships`() = runBlocking {
        val list = sourceJson.decodeFromString<MdMangaListResponse>(fixture("manga_list_zh.json"))
        val dataJson = sourceJson.encodeToString(MdMangaDto.serializer(), list.data.first())
        server.enqueue(json("""{"result":"ok","data":$dataJson}"""))
        val comic = source.detail("11111111-1111-4111-8111-111111111111")
        assertEquals("山月记", comic.title)
        val url = server.takeRequest().requestUrl!!
        assertEquals("/manga/11111111-1111-4111-8111-111111111111", url.encodedPath)
        assertEquals(listOf("cover_art", "author", "artist"), url.queryParameterValues("includes[]"))
    }

    @Test
    fun `error envelopes map upstream status codes and messages`() = runBlocking {
        server.enqueue(
            json("""{"result":"error","errors":[{"id":"e1","status":404,"title":"Not Found","detail":"Manga not found"}]}"""),
        )
        assertSourceError(SourceException.NotFound::class.java) { source.popular(10, 0) }

        server.enqueue(json("""{"result":"error","errors":[{"id":"e2","status":429,"title":"Too Many Requests"}]}"""))
        assertSourceError(SourceException.RateLimited::class.java) { source.popular(10, 0) }

        server.enqueue(
            json("""{"result":"error","errors":[{"id":"e3","status":503,"title":"Service Unavailable","detail":"Maintenance"}]}"""),
        )
        val http = assertSourceError(SourceException.Http::class.java) { source.popular(10, 0) } as SourceException.Http
        assertEquals(503, http.code)
        assertEquals("Maintenance", http.body)
        assertTrue(http.isRetryable)

        server.enqueue(json("""{"result":"error"}"""))
        assertSourceError(SourceException.Parse::class.java) { source.popular(10, 0) }

        server.enqueue(json("""{"result":"error","errors":[{"status":404}]}"""))
        assertSourceError(SourceException.NotFound::class.java) { source.detail("missing") }
        Unit
    }

    @Test
    fun `missing data maps parse while valid empty lists remain empty success`() = runBlocking {
        server.enqueue(json("""{"result":"ok"}"""))
        assertSourceError(SourceException.Parse::class.java) { source.popular(10, 0) }

        server.enqueue(json("""{"result":"ok","data":null}"""))
        assertSourceError(SourceException.Parse::class.java) { source.chapters("manga-1", 0, 10) }

        server.enqueue(json("""{"result":"ok","data":{}}"""))
        assertSourceError(SourceException.Parse::class.java) { source.detail("manga-1") }

        server.enqueue(json("""{"result":"ok"}"""))
        assertSourceError(SourceException.Parse::class.java) { source.tags() }

        server.enqueue(json("""{"result":"ok","data":[]}"""))
        assertSourceError(SourceException.Parse::class.java) { source.tags() }

        server.enqueue(json("""{"result":"ok","data":[{"id":"t1","attributes":{"name":{"en":"Action"},"group":"genre"}}]}"""))
        assertEquals(listOf("动作"), source.tags().map { it.name })

        server.enqueue(json("""{"result":"ok","data":[],"limit":10,"offset":0,"total":0}"""))
        val popular = source.popular(10, 0)
        assertTrue(popular.items.isEmpty())
        assertFalse(popular.hasMore)
        assertEquals(0, popular.total)

        server.enqueue(json("""{"result":"ok","data":[],"limit":10,"offset":0,"total":0}"""))
        val chapters = source.chapters("manga-1", 0, 10)
        assertTrue(chapters.items.isEmpty())
        assertFalse(chapters.hasMore)
        Unit
    }

    @Test
    fun `at home filters blanks and falls back between primary and saver lists`() = runBlocking {
        server.enqueue(
            json(
                """{"result":"ok","baseUrl":"https://cdn.example.invalid/token/","chapter":{"hash":"h","data":[],"dataSaver":["s.jpg"]}}""",
            ),
        )
        val saverOnly = source.pages("chapter-1", dataSaver = false)
        assertEquals(listOf("https://cdn.example.invalid/token/data-saver/h/s.jpg"), saverOnly.map { it.imageUrl })

        server.enqueue(
            json(
                """{"result":"ok","baseUrl":"https://cdn.example.invalid/token","chapter":{"hash":"h","data":["", "  ", "a.jpg"],"dataSaver":["  "]}}""",
            ),
        )
        val primaryFallback = source.pages("chapter-1", dataSaver = true)
        assertEquals(listOf("https://cdn.example.invalid/token/data/h/a.jpg"), primaryFallback.map { it.imageUrl })

        server.enqueue(
            json(
                """{"result":"ok","baseUrl":"https://cdn.example.invalid/token","chapter":{"hash":"h","data":["a.jpg"],"dataSaver":["  ", "b.jpg"]}}""",
            ),
        )
        val saverFiltered = source.pages("chapter-1", dataSaver = true)
        assertEquals(listOf("https://cdn.example.invalid/token/data-saver/h/b.jpg"), saverFiltered.map { it.imageUrl })
        Unit
    }

    @Test
    fun `at home rejects invalid base urls and blank image lists`() = runBlocking {
        assertSourceError(SourceException.NotFound::class.java) { source.pages("  ", false) }
        assertEquals(0, server.requestCount)

        server.enqueue(
            json("""{"result":"ok","baseUrl":"javascript:alert(1)","chapter":{"hash":"h","data":["a.jpg"],"dataSaver":[]}}"""),
        )
        assertSourceError(SourceException.Parse::class.java) { source.pages("chapter-1", false) }

        server.enqueue(
            json("""{"result":"ok","baseUrl":"","chapter":{"hash":"h","data":["a.jpg"],"dataSaver":[]}}"""),
        )
        assertSourceError(SourceException.Parse::class.java) { source.pages("chapter-1", false) }

        server.enqueue(
            json("""{"result":"ok","baseUrl":"https://cdn.example.invalid","chapter":{"hash":"h","data":[" ", ""],"dataSaver":["  "]}}"""),
        )
        assertSourceError(SourceException.NotFound::class.java) { source.pages("chapter-1", false) }

        server.enqueue(json("""{"result":"error","errors":[{"status":404,"title":"Chapter not found"}]}"""))
        assertSourceError(SourceException.NotFound::class.java) { source.pages("chapter-1", false) }
        Unit
    }

    @Test
    fun `retry after parses seconds and http dates with clamping`() {
        val now = Instant.parse("2026-12-26T00:00:00Z").toEpochMilli()
        val formatter = DateTimeFormatter.RFC_1123_DATE_TIME
        val future = formatter.format(
            ZonedDateTime.ofInstant(Instant.ofEpochMilli(now).plusSeconds(90), ZoneOffset.UTC),
        )
        val past = formatter.format(
            ZonedDateTime.ofInstant(Instant.ofEpochMilli(now).minusSeconds(30), ZoneOffset.UTC),
        )
        assertEquals(90L, parseRetryAfterSeconds(future, now))
        assertEquals(0L, parseRetryAfterSeconds(past, now))
        assertEquals(0L, parseRetryAfterSeconds("-5", now))
        assertEquals(0L, parseRetryAfterSeconds("0", now))
        assertEquals(12L, parseRetryAfterSeconds("12", now))
        assertEquals(300L, parseRetryAfterSeconds("9999", now))
        assertEquals(300L, parseRetryAfterSeconds("99999999999999999999999", now))
        assertNull(parseRetryAfterSeconds("not-a-date", now))
        assertNull(parseRetryAfterSeconds(null, now))
    }

    @Test
    fun `rate limit http date header maps to retry after seconds`() = runBlocking {
        val header = DateTimeFormatter.RFC_1123_DATE_TIME.format(
            ZonedDateTime.ofInstant(Instant.ofEpochMilli(System.currentTimeMillis() + 120_000L), ZoneOffset.UTC),
        )
        server.enqueue(MockResponse().setResponseCode(429).addHeader("Retry-After", header).setBody("slow"))
        val limited = assertSourceError(SourceException.RateLimited::class.java) {
            source.popular(10, 0)
        } as SourceException.RateLimited
        val seconds = limited.retryAfterSeconds
        assertNotNull(seconds)
        assertTrue("Unexpected retryAfter $seconds", seconds!! in 118L..120L)
    }

    @Test
    fun `source http bounds bodies and maps truncation by status`() = runBlocking {
        val request = Request.Builder().url("https://example.invalid/resource").build()

        val truncatedSuccess = TrackingSource(totalBytes = Long.MAX_VALUE, failAfter = 5L)
        val successClient = syntheticClient(200, syntheticBody(truncatedSuccess))
        val parse = assertSourceError(SourceException.Parse::class.java) { successClient.awaitSourceText(request) }
        assertNotNull(parse.cause)

        val truncatedError = TrackingSource(totalBytes = Long.MAX_VALUE, failAfter = 5L)
        val errorClient = syntheticClient(503, syntheticBody(truncatedError))
        val http = assertSourceError(SourceException.Http::class.java) {
            errorClient.awaitSourceText(request)
        } as SourceException.Http
        assertEquals(503, http.code)

        val limitedSource = TrackingSource(totalBytes = Long.MAX_VALUE)
        val oversizedClient = syntheticClient(200, syntheticBody(limitedSource))
        val oversized = assertSourceError(SourceException.Parse::class.java) {
            oversizedClient.awaitSourceText(request)
        }
        // Coroutine stack-trace recovery may wrap the original Parse(cause) in a recovered
        // copy, so walk the full cause chain instead of requiring a direct IOException cause.
        val causeChain = generateSequence(oversized as Throwable?) { it.cause }
            .toList()
            .joinToString(" <- ") { "${it::class.qualifiedName}: ${it.message}" }
        assertTrue(
            "Expected oversize cause containing 'exceeds', chain=$causeChain bytesRead=${limitedSource.bytesRead}",
            generateSequence(oversized as Throwable?) { it.cause }.any { it.message.orEmpty().contains("exceeds") },
        )
        assertTrue("Read ${limitedSource.bytesRead}", limitedSource.bytesRead <= 16L * 1024L * 1024L + 8192L)

        val hugeErrorSource = TrackingSource(totalBytes = Long.MAX_VALUE)
        val hugeErrorClient = syntheticClient(503, syntheticBody(hugeErrorSource))
        val hugeError = assertSourceError(SourceException.Http::class.java) {
            hugeErrorClient.awaitSourceText(request)
        } as SourceException.Http
        assertEquals(503, hugeError.code)
        assertNotNull(hugeError.body)
        assertTrue(hugeError.body!!.length <= 512)
        assertTrue("Read ${hugeErrorSource.bytesRead}", hugeErrorSource.bytesRead <= 4096L + 8192L)
    }

    @Test
    fun `source http maps gone to not found and decodes utf8`() = runBlocking {
        val request = Request.Builder().url("https://example.invalid/resource").build()
        val goneClient = syntheticClient(410, "gone".toResponseBody("text/plain".toMediaType()))
        assertSourceError(SourceException.NotFound::class.java) { goneClient.awaitSourceText(request) }

        val utf8Client = syntheticClient(200, "咚漫测试".toResponseBody("text/plain; charset=utf-8".toMediaType()))
        assertEquals("咚漫测试", utf8Client.awaitSourceText(request))
    }

    @Test
    fun `source http cancellation cancels in-flight request`() = runBlocking {
        server.enqueue(MockResponse().setBody("late").setBodyDelay(2, TimeUnit.SECONDS))
        val client = defaultSourceHttpClient("Baimiao-Test/1.0")
        val started = System.nanoTime()
        val job = async {
            client.awaitSourceText(Request.Builder().url(server.url("/slow")).build())
        }
        delay(150)
        job.cancel()
        val result = runCatching { job.await() }
        assertTrue(result.isFailure)
        val elapsedMs = (System.nanoTime() - started) / 1_000_000
        assertTrue("Cancellation took ${elapsedMs}ms", elapsedMs < 1_500)
    }

    private class TrackingSource(
        private val totalBytes: Long,
        private val failAfter: Long? = null,
        private val failure: IOException = EOFException("truncated body"),
    ) : Source {
        var bytesRead: Long = 0L
            private set
        private var produced = 0L

        override fun read(sink: Buffer, byteCount: Long): Long {
            if (byteCount == 0L) return 0L
            if (failAfter != null && produced >= failAfter) throw failure
            if (produced >= totalBytes) return -1L
            var max = minOf(byteCount, totalBytes - produced)
            if (failAfter != null) max = minOf(max, failAfter - produced)
            val n = minOf(max, 8192L).toInt()
            if (n <= 0) return -1L
            sink.write(ByteArray(n) { 'a'.code.toByte() })
            produced += n
            bytesRead += n
            return n.toLong()
        }

        override fun timeout(): Timeout = Timeout.NONE

        override fun close() {}
    }

    private fun syntheticBody(rawSource: Source): ResponseBody = object : ResponseBody() {
        override fun contentType() = "text/plain; charset=utf-8".toMediaType()

        override fun contentLength(): Long = -1L

        override fun source(): BufferedSource = rawSource.buffer()
    }

    private fun syntheticClient(
        code: Int,
        body: ResponseBody,
        headers: Map<String, String> = emptyMap(),
    ): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor { chain ->
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(code)
                .message("synthetic")
                .apply {
                    headers.forEach { (name, value) -> header(name, value) }
                }
                .body(body)
                .build()
        }
        .build()
}
