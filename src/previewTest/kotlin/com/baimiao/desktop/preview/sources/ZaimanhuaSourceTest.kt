package com.baimiao.desktop.preview.sources

import com.baimiao.desktop.core.model.MangaSort
import com.baimiao.desktop.core.model.SearchFilters
import com.baimiao.desktop.core.model.SourceEndpointKind
import com.baimiao.desktop.core.model.SourceException
import com.baimiao.desktop.data.source.SourceRateLimiter
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class ZaimanhuaSourceTest {
    private lateinit var server: MockWebServer
    private lateinit var apiBase: String
    private lateinit var source: ZaimanhuaSource
    private val retryDelays = mutableListOf<Long>()

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        apiBase = server.url("/app/v1").toString().trimEnd('/')
        retryDelays.clear()
        source = newSource()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun newSource(
        rateLimiter: SourceRateLimiter = SourceRateLimiter(maxRequests = 1000, windowMillis = 1_000L),
    ): ZaimanhuaSource = ZaimanhuaSource(
        client = OkHttpClient.Builder()
            .callTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .build(),
        baseUrl = apiBase,
        rateLimiter = rateLimiter,
        retryDelay = { retryDelays += it },
    )

    private fun jsonResponse(body: String, code: Int = 200): MockResponse = MockResponse()
        .setResponseCode(code)
        .setHeader("Content-Type", "application/json")
        .setBody(body)

    private fun nextRequest(): RecordedRequest =
        server.takeRequest(2, TimeUnit.SECONDS) ?: error("expected a request")

    private suspend fun expectSourceError(
        expected: Class<out SourceException>,
        block: suspend () -> Unit,
    ): SourceException {
        try {
            block()
        } catch (error: SourceException) {
            assertTrue("Expected ${expected.simpleName}, got ${error::class.simpleName}", expected.isInstance(error))
            return error
        }
        fail("Expected ${expected.simpleName}")
        throw AssertionError("unreachable")
    }

    @Test
    fun `capabilities flags and diagnostics expose contract and injected base url`(): Unit = runBlocking {
        val caps = source.capabilities
        assertTrue(caps.supportsLatest)
        assertFalse(caps.supportsSort)
        assertEquals(emptyList<MangaSort>(), caps.supportedSorts)
        assertFalse(caps.supportsStatusFilter)
        assertTrue(caps.supportsStatusWithQuery)
        assertFalse(caps.supportsTagFilter)
        assertTrue(caps.supportsTagWithQuery)
        assertFalse(caps.supportsMultiTagFilter)
        assertFalse(caps.supportsDataSaver)
        assertFalse(caps.supportsAuthorSearch)
        assertFalse(caps.supportsTagSearch)
        assertTrue(caps.supportsDownload)
        assertEquals(MangaSort.POPULAR, caps.defaultSort)
        assertTrue(caps.searchHint.isNotBlank())
        assertTrue(caps.sourceNote.contains("预览源"))
        assertTrue(caps.sourceNote.contains("正式版不包含"))

        assertFalse(source.isOfficial)
        assertTrue(source.isPreviewOnly)
        assertFalse(source.isAdultContent)
        assertTrue(source.supportsNetworkReset)
        assertEquals("zaimanhua", source.id)
        assertEquals("再漫画", source.name)
        assertEquals("https://www.zaimanhua.com", source.websiteUrl)
        assertTrue(source.description.contains("非官方"))
        assertEquals(MangaSort.POPULAR, source.sortFor("", MangaSort.RELEVANCE))

        val endpoints = source.diagnosticEndpoints()
        assertEquals(4, endpoints.size)
        assertEquals(endpoints.size, endpoints.map { it.id }.toSet().size)
        assertTrue(endpoints.all { it.id.isNotBlank() && it.name.isNotBlank() && it.url.isNotBlank() })
        val byId = endpoints.associateBy { it.id }
        val filter = byId.getValue("zaimanhua-filter-api")
        assertEquals(SourceEndpointKind.API, filter.kind)
        assertEquals("分类列表 API", filter.name)
        assertEquals(
            "$apiBase/comic/filter/list?status=0&theme=0&zone=0&cate=0&sortType=1&page=1&size=20",
            filter.url,
        )
        assertEquals("application/json", filter.headers["Accept"])
        assertTrue(filter.headers.getValue("Accept-Language").startsWith("zh-CN"))
        assertEquals("https://www.zaimanhua.com/", byId.getValue("zaimanhua-website").url)
        assertEquals(SourceEndpointKind.IMAGE, byId.getValue("zaimanhua-images").kind)
        assertEquals("https://images.zaimanhua.com/", byId.getValue("zaimanhua-images").url)
        assertEquals(SourceEndpointKind.IMAGE, byId.getValue("zaimanhua-i").kind)
        assertEquals("https://i.zaimanhua.com/", byId.getValue("zaimanhua-i").url)
    }

    @Test
    fun `diagnostic endpoints include backup filter probes with preserved primary ids and names`() {
        val primaryBase = "https://v4api.test.invalid/app/v1"
        val backupBase = "https://v3api.test.invalid/app/v1"
        val custom = ZaimanhuaSource(
            client = OkHttpClient(),
            baseUrls = listOf(primaryBase, "", backupBase, primaryBase),
        )

        val endpoints = custom.diagnosticEndpoints()
        val filterProbes = endpoints.filter { it.id.startsWith("zaimanhua-filter-api") }
        val query = "status=0&theme=0&zone=0&cate=0&sortType=1&page=1&size=20"

        assertEquals(5, endpoints.size)
        assertEquals(endpoints.size, endpoints.map { it.id }.toSet().size)
        assertEquals(listOf("zaimanhua-filter-api", "zaimanhua-filter-api-2"), filterProbes.map { it.id })
        assertEquals(listOf("分类列表 API", "分类列表 API（备用 1）"), filterProbes.map { it.name })
        assertEquals(
            listOf(
                "$primaryBase/comic/filter/list?$query",
                "$backupBase/comic/filter/list?$query",
            ),
            filterProbes.map { it.url },
        )
        filterProbes.forEach {
            assertEquals(SourceEndpointKind.API, it.kind)
            assertEquals("application/json", it.headers["Accept"])
            assertEquals("zh-CN,zh;q=0.9", it.headers["Accept-Language"])
        }
        val byId = endpoints.associateBy { it.id }
        assertEquals("https://www.zaimanhua.com/", byId.getValue("zaimanhua-website").url)
        assertEquals(listOf("https://images.zaimanhua.com/", "https://i.zaimanhua.com/"), endpoints.filter { it.kind == SourceEndpointKind.IMAGE }.map { it.url })
    }

    @Test
    fun `default endpoints use primary and backup api bases`() {
        val defaultSource = ZaimanhuaSource(client = OkHttpClient())

        assertEquals(
            listOf(
                "https://v4api.zaimanhua.com/app/v1",
                "https://v3api.zaimanhua.com/app/v1",
            ),
            ZaimanhuaSource.DEFAULT_BASE_URLS,
        )
        val filterProbes = defaultSource.diagnosticEndpoints().filter { it.id.startsWith("zaimanhua-filter-api") }
        assertEquals(listOf("zaimanhua-filter-api", "zaimanhua-filter-api-2"), filterProbes.map { it.id })
        assertEquals(
            listOf(
                "https://v4api.zaimanhua.com/app/v1/comic/filter/list?status=0&theme=0&zone=0&cate=0&sortType=1&page=1&size=20",
                "https://v3api.zaimanhua.com/app/v1/comic/filter/list?status=0&theme=0&zone=0&cate=0&sortType=1&page=1&size=20",
            ),
            filterProbes.map { it.url },
        )
    }

    @Test
    fun `search sends current catalog endpoint keyword page size and headers without sort`(): Unit = runBlocking {
        server.enqueue(jsonResponse(listJson(listOf(42), total = 1, useComicList = true)))

        val page = source.search(SearchFilters(query = "星 海/夜"), limit = 20, offset = 0)
        val request = nextRequest()

        assertEquals("/api/v1/comic2/search", request.requestUrl!!.encodedPath)
        assertEquals("星 海/夜", request.requestUrl!!.queryParameter("keyword"))
        assertTrue(request.requestUrl!!.encodedQuery!!.contains("keyword=%E6%98%9F%20%E6%B5%B7%2F%E5%A4%9C"))
        assertEquals("1", request.requestUrl!!.queryParameter("page"))
        assertEquals("20", request.requestUrl!!.queryParameter("size"))
        assertNull(request.requestUrl!!.queryParameter("sort"))
        assertEquals("application/json", request.getHeader("Accept"))
        assertEquals("zh-CN,zh;q=0.9", request.getHeader("Accept-Language"))
        assertEquals(listOf("42"), page.items.map { it.id })
        assertEquals("作品42", page.items.single().title)
        assertEquals(1, page.total)
        assertFalse(page.hasMore)
        assertEquals(1, page.nextOffset)
    }

    @Test
    fun `blank query keeps filter list behavior`(): Unit = runBlocking {
        server.enqueue(jsonResponse(listJson(listOf(42), total = 1)))

        val page = source.search(SearchFilters(query = "   "), limit = 20, offset = 0)
        val request = nextRequest()

        assertEquals("/app/v1/comic/filter/list", request.requestUrl!!.encodedPath)
        assertEquals("1", request.requestUrl!!.queryParameter("sortType"))
        assertEquals("1", request.requestUrl!!.queryParameter("page"))
        assertEquals("20", request.requestUrl!!.queryParameter("size"))
        assertEquals(listOf("42"), page.items.map { it.id })
    }

    @Test
    fun `popular and latest use filter list sort types`(): Unit = runBlocking {
        server.enqueue(jsonResponse(listJson(listOf(42), total = 1)))
        val popular = source.popular(limit = 20, offset = 0)
        val popularRequest = nextRequest()

        assertEquals("/app/v1/comic/filter/list", popularRequest.requestUrl!!.encodedPath)
        assertEquals("2", popularRequest.requestUrl!!.queryParameter("sortType"))
        assertEquals("1", popularRequest.requestUrl!!.queryParameter("page"))
        assertEquals("20", popularRequest.requestUrl!!.queryParameter("size"))
        assertEquals("0", popularRequest.requestUrl!!.queryParameter("status"))
        assertEquals("0", popularRequest.requestUrl!!.queryParameter("theme"))
        assertEquals("0", popularRequest.requestUrl!!.queryParameter("zone"))
        assertEquals("0", popularRequest.requestUrl!!.queryParameter("cate"))
        assertEquals("application/json", popularRequest.getHeader("Accept"))
        assertTrue(popularRequest.getHeader("Accept-Language")!!.startsWith("zh-CN"))
        assertEquals(listOf("42"), popular.items.map { it.id })

        server.enqueue(jsonResponse(listJson(listOf(43), total = 1)))
        val latest = source.latest(limit = 20, offset = 0)
        val latestRequest = nextRequest()
        assertEquals("1", latestRequest.requestUrl!!.queryParameter("sortType"))
        assertEquals("1", latestRequest.requestUrl!!.queryParameter("page"))
        assertEquals(listOf("43"), latest.items.map { it.id })
    }

    @Test
    fun `non aligned offset drops skipped items and keeps total hasMore nextOffset`(): Unit = runBlocking {
        server.enqueue(jsonResponse(listJson((1..20).toList(), total = 25)))

        val page = source.popular(limit = 10, offset = 5)
        val request = nextRequest()

        assertEquals("1", request.requestUrl!!.queryParameter("page"))
        assertEquals("20", request.requestUrl!!.queryParameter("size"))
        assertEquals((6..15).map { it.toString() }, page.items.map { it.id })
        assertEquals(25, page.total)
        assertEquals(15, page.nextOffset)
        assertTrue(page.hasMore)
    }

    @Test
    fun `multi page collection respects skip limit and total exhaustion`(): Unit = runBlocking {
        server.enqueue(jsonResponse(listJson((1..20).toList(), total = 30)))
        server.enqueue(jsonResponse(listJson((21..30).toList(), total = 30)))

        val first = source.popular(limit = 20, offset = 5)
        val firstPageRequest = nextRequest()
        val secondPageRequest = nextRequest()

        assertEquals("1", firstPageRequest.requestUrl!!.queryParameter("page"))
        assertEquals("2", secondPageRequest.requestUrl!!.queryParameter("page"))
        assertEquals((6..25).map { it.toString() }, first.items.map { it.id })
        assertEquals(20, first.items.size)
        assertEquals(25, first.nextOffset)
        assertEquals(30, first.total)
        assertTrue(first.hasMore)

        server.enqueue(jsonResponse(listJson((21..30).toList(), total = 30)))
        val tail = source.popular(limit = 10, offset = 25)
        val tailRequest = nextRequest()
        assertEquals("2", tailRequest.requestUrl!!.queryParameter("page"))
        assertEquals((26..30).map { it.toString() }, tail.items.map { it.id })
        assertEquals(30, tail.nextOffset)
        assertEquals(30, tail.total)
        assertFalse(tail.hasMore)
    }

    @Test
    fun `positive total is preserved when later pages report null or zero`(): Unit = runBlocking {
        server.enqueue(jsonResponse(listJson((1..20).toList(), total = 30)))
        server.enqueue(jsonResponse(listJson((21..30).toList(), total = null)))

        val first = source.popular(limit = 25, offset = 0)
        assertEquals("1", nextRequest().requestUrl!!.queryParameter("page"))
        assertEquals("2", nextRequest().requestUrl!!.queryParameter("page"))
        assertEquals((1..25).map { it.toString() }, first.items.map { it.id })
        assertEquals(25, first.items.size)
        assertEquals(30, first.total)
        assertEquals(25, first.nextOffset)
        assertTrue(first.hasMore)

        server.enqueue(jsonResponse(listJson((1..20).toList(), total = 30)))
        server.enqueue(jsonResponse(listJson((21..30).toList(), total = 0)))

        val second = source.popular(limit = 25, offset = 0)
        assertEquals("1", nextRequest().requestUrl!!.queryParameter("page"))
        assertEquals("2", nextRequest().requestUrl!!.queryParameter("page"))
        assertEquals(25, second.items.size)
        assertEquals(30, second.total)
        assertEquals(25, second.nextOffset)
        assertTrue(second.hasMore)
    }

    @Test
    fun `page with dropped invalid rows keeps collecting using raw row count`(): Unit = runBlocking {
        val validRows = (1..19).joinToString(",") { id ->
            """{"id":$id,"title":"作品$id","authors":"作者$id","types":"奇幻,冒险","status":"连载中","cover":"https://images.zaimanhua.com/$id.png"}"""
        }
        val rawPageOne = """{"errno":0,"data":{"list":[$validRows,{"id":0,"title":"无效"}]}}"""
        server.enqueue(jsonResponse(rawPageOne))
        server.enqueue(jsonResponse(listJson((21..26).toList(), total = null)))

        val page = source.popular(limit = 25, offset = 0)
        val firstRequest = nextRequest()
        val secondRequest = nextRequest()

        assertEquals("1", firstRequest.requestUrl!!.queryParameter("page"))
        assertEquals("2", secondRequest.requestUrl!!.queryParameter("page"))
        assertEquals((1..19).toList() + (21..26).toList(), page.items.map { it.id.toInt() })
        assertEquals(25, page.items.size)
        assertEquals(25, page.nextOffset)
        assertFalse(page.hasMore)
        assertNull(page.total)
    }

    @Test
    fun `missing total uses full page and non empty slice for hasMore`(): Unit = runBlocking {
        server.enqueue(jsonResponse(listJson((1..20).toList(), total = null)))
        val full = source.popular(limit = 20, offset = 0)
        assertEquals(20, full.items.size)
        assertNull(full.total)
        assertTrue(full.hasMore)
        assertEquals(20, full.nextOffset)

        server.enqueue(jsonResponse(listJson((1..5).toList(), total = null)))
        val partial = source.popular(limit = 20, offset = 0)
        assertEquals(5, partial.items.size)
        assertNull(partial.total)
        assertFalse(partial.hasMore)
        assertEquals(5, partial.nextOffset)

        server.enqueue(jsonResponse(listJson(emptyList(), total = null)))
        val empty = source.popular(limit = 20, offset = 0)
        assertTrue(empty.items.isEmpty())
        assertNull(empty.total)
        assertFalse(empty.hasMore)
        assertEquals(0, empty.nextOffset)
        assertEquals(3, server.requestCount)
    }

    @Test
    fun `detail chapters and pages cache detail and reject invalid ids`(): Unit = runBlocking {
        server.enqueue(jsonResponse(DETAIL_JSON))

        val chapters = source.chapters("42", offset = 0, limit = 1)
        val detailRequest = nextRequest()
        assertEquals("/app/v1/comic/detail/42", detailRequest.requestUrl!!.encodedPath)
        assertEquals("android", detailRequest.requestUrl!!.queryParameter("channel"))
        assertEquals("application/json", detailRequest.getHeader("Accept"))
        assertTrue(detailRequest.getHeader("Accept-Language")!!.startsWith("zh-CN"))
        assertEquals(listOf("42:101"), chapters.items.map { it.id })
        assertTrue(chapters.hasMore)
        assertEquals(2, chapters.total)
        assertEquals(1, chapters.nextOffset)

        val chaptersTail = source.chapters("42", offset = 1, limit = 1)
        assertEquals(listOf("42:100"), chaptersTail.items.map { it.id })
        assertFalse(chaptersTail.hasMore)
        assertEquals("星海", source.detail("42").title)
        assertEquals(1, server.requestCount)

        server.enqueue(jsonResponse(PAGES_JSON))
        val pages = source.pages("42:101")
        val readerRequest = nextRequest()
        assertEquals("/app/v1/comic/chapter/42/101", readerRequest.requestUrl!!.encodedPath)
        assertEquals("application/json", readerRequest.getHeader("Accept"))
        assertTrue(readerRequest.getHeader("Accept-Language")!!.startsWith("zh-CN"))
        assertEquals(
            listOf("https://images.zaimanhua.com/hd/1.jpg", "https://images.zaimanhua.com/hd/2.jpg"),
            pages.map { it.imageUrl },
        )

        val requestCount = server.requestCount
        expectSourceError(SourceException.NotFound::class.java) { source.detail("../42") }
        expectSourceError(SourceException.NotFound::class.java) { source.detail("abc") }
        expectSourceError(SourceException.NotFound::class.java) { source.chapters("42/../x", 0, 10) }
        expectSourceError(SourceException.NotFound::class.java) { source.pages("42") }
        expectSourceError(SourceException.NotFound::class.java) { source.pages("42:") }
        expectSourceError(SourceException.NotFound::class.java) { source.pages(":101") }
        expectSourceError(SourceException.NotFound::class.java) { source.pages("../x:101") }
        expectSourceError(SourceException.NotFound::class.java) { source.pages("42:../x") }
        expectSourceError(SourceException.NotFound::class.java) { source.pages("42:abc") }
        assertEquals(requestCount, server.requestCount)
    }

    @Test
    fun `pages maps missing data and empty pages to parse and not found`(): Unit = runBlocking {
        server.enqueue(jsonResponse("""{"errno":0,"data":null}"""))
        expectSourceError(SourceException.Parse::class.java) { source.pages("42:101") }

        server.enqueue(jsonResponse("""{"errno":0,"data":{"data":{"page_url":[],"page_url_hd":[]}}}"""))
        expectSourceError(SourceException.NotFound::class.java) { source.pages("42:101") }

        server.enqueue(jsonResponse("""{"errno":2,"errmsg":"gone"}"""))
        expectSourceError(SourceException.NotFound::class.java) { source.pages("42:101") }
    }

    @Test
    fun `detail retries once with injected delay and skips retry for not found or rate limited`(): Unit = runBlocking {
        server.enqueue(jsonResponse("""{"errno":500,"errmsg":"boom"}"""))
        server.enqueue(jsonResponse(DETAIL_JSON))

        val detail = source.detail("42")
        assertEquals("星海", detail.title)
        assertEquals(listOf(250L), retryDelays)
        assertEquals(2, server.requestCount)
        nextRequest()
        nextRequest()

        retryDelays.clear()
        server.enqueue(jsonResponse("""{"errno":2,"errmsg":"gone"}"""))
        expectSourceError(SourceException.NotFound::class.java) { source.detail("45") }
        assertTrue(retryDelays.isEmpty())
        assertEquals(3, server.requestCount)

        server.enqueue(
            MockResponse()
                .setResponseCode(429)
                .addHeader("Retry-After", "7")
                .setBody("slow"),
        )
        val limited = expectSourceError(SourceException.RateLimited::class.java) {
            source.detail("44")
        } as SourceException.RateLimited
        assertEquals(7L, limited.retryAfterSeconds)
        assertTrue(retryDelays.isEmpty())
        assertEquals(4, server.requestCount)
    }

    @Test
    fun `http json and business errors map to source exceptions`(): Unit = runBlocking {
        server.enqueue(MockResponse().setResponseCode(404).setBody("not found"))
        expectSourceError(SourceException.NotFound::class.java) { source.popular(10, 0) }

        server.enqueue(
            MockResponse()
                .setResponseCode(429)
                .addHeader("Retry-After", "3")
                .setBody("slow down"),
        )
        val limited = expectSourceError(SourceException.RateLimited::class.java) {
            source.search(SearchFilters(query = "a"), 10, 0)
        } as SourceException.RateLimited
        assertEquals(3L, limited.retryAfterSeconds)

        server.enqueue(MockResponse().setResponseCode(503).setBody("unavailable"))
        val http = expectSourceError(SourceException.Http::class.java) { source.latest(10, 0) } as SourceException.Http
        assertEquals(503, http.code)
        assertTrue(http.isRetryable)

        server.enqueue(jsonResponse("   "))
        expectSourceError(SourceException.Parse::class.java) {
            source.search(SearchFilters(query = "b"), 10, 0)
        }

        server.enqueue(jsonResponse("{not-json"))
        expectSourceError(SourceException.Parse::class.java) {
            source.search(SearchFilters(query = "c"), 10, 0)
        }

        server.enqueue(jsonResponse("""{"errno":1,"errmsg":"bad"}"""))
        expectSourceError(SourceException.Parse::class.java) {
            source.search(SearchFilters(query = "d"), 10, 0)
        }
        assertEquals(6, server.requestCount)
    }

    @Test
    fun `search fails over on invalid json and reset clears sticky preference`(): Unit = runBlocking {
        val primary = MockWebServer()
        val backup = MockWebServer()
        primary.start()
        backup.start()
        try {
            val primaryPaths = CopyOnWriteArrayList<String>()
            val backupPaths = CopyOnWriteArrayList<String>()
            val primaryHealthy = AtomicBoolean(false)
            primary.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    primaryPaths += request.requestUrl!!.encodedPath
                    return if (primaryHealthy.get()) {
                        jsonResponse(listJson(listOf(42), total = 1, useComicList = true))
                    } else {
                        MockResponse()
                            .setResponseCode(200)
                            .setHeader("Content-Type", "text/html")
                            .setBody("<html>not json</html>")
                    }
                }
            }
            backup.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    backupPaths += request.requestUrl!!.encodedPath
                    return jsonResponse(listJson(listOf(42), total = 1, useComicList = true))
                }
            }
            val resilient = ZaimanhuaSource(
                client = OkHttpClient.Builder().callTimeout(5, TimeUnit.SECONDS).build(),
                baseUrls = listOf(
                    primary.url("/app/v1").toString().trimEnd('/'),
                    backup.url("/app/v1").toString().trimEnd('/'),
                ),
            )
            assertTrue(resilient.supportsNetworkReset)

            val first = resilient.search(SearchFilters(query = "星海"), limit = 20, offset = 0)
            assertEquals(listOf("42"), first.items.map { it.id })
            assertEquals(listOf("/api/v1/comic2/search"), primaryPaths)
            assertEquals(listOf("/api/v1/comic2/search"), backupPaths)

            val second = resilient.search(SearchFilters(query = "星海"), limit = 20, offset = 0)
            assertEquals(listOf("42"), second.items.map { it.id })
            assertEquals(listOf("/api/v1/comic2/search"), primaryPaths)
            assertEquals(listOf("/api/v1/comic2/search", "/api/v1/comic2/search"), backupPaths)

            primaryHealthy.set(true)
            assertTrue(resilient.resetNetworkState())
            val third = resilient.search(SearchFilters(query = "星海"), limit = 20, offset = 0)
            assertEquals(listOf("42"), third.items.map { it.id })
            assertEquals(listOf("/api/v1/comic2/search", "/api/v1/comic2/search"), primaryPaths)
            assertEquals(listOf("/api/v1/comic2/search", "/api/v1/comic2/search"), backupPaths)
        } finally {
            primary.shutdown()
            backup.shutdown()
        }
    }

    @Test
    fun `endpoint store remembers backup preference and reset clears it`(): Unit = runBlocking {
        val primary = MockWebServer()
        val backup = MockWebServer()
        primary.start()
        backup.start()
        try {
            val primaryPaths = CopyOnWriteArrayList<String>()
            val backupPaths = CopyOnWriteArrayList<String>()
            val primaryHealthy = AtomicBoolean(false)
            primary.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    primaryPaths += request.requestUrl!!.encodedPath
                    return if (primaryHealthy.get()) {
                        jsonResponse(DETAIL_JSON)
                    } else {
                        MockResponse().setResponseCode(500)
                    }
                }
            }
            backup.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    backupPaths += request.requestUrl!!.encodedPath
                    return jsonResponse(DETAIL_JSON)
                }
            }
            val store = RecordingEndpointStore()
            val baseUrls = listOf(
                primary.url("/app/v1").toString().trimEnd('/'),
                backup.url("/app/v1").toString().trimEnd('/'),
            )
            val client = OkHttpClient.Builder().callTimeout(5, TimeUnit.SECONDS).build()

            val first = ZaimanhuaSource(client = client, baseUrls = baseUrls, endpointStore = store)
            assertEquals("星海", first.detail("42").title)
            assertEquals(listOf("/app/v1/comic/detail/42"), primaryPaths)
            assertEquals(listOf("/app/v1/comic/detail/42"), backupPaths)
            assertTrue(store.values.isNotEmpty())

            primaryHealthy.set(true)
            val second = ZaimanhuaSource(client = client, baseUrls = baseUrls, endpointStore = store)
            assertEquals("星海", second.detail("43").title)
            assertEquals(listOf("/app/v1/comic/detail/42"), primaryPaths)
            assertEquals(listOf("/app/v1/comic/detail/42", "/app/v1/comic/detail/43"), backupPaths)

            assertTrue(second.resetNetworkState())
            assertTrue(store.values.isEmpty())
            assertEquals("星海", second.detail("44").title)
            assertEquals(listOf("/app/v1/comic/detail/42", "/app/v1/comic/detail/44"), primaryPaths)
            assertEquals(listOf("/app/v1/comic/detail/42", "/app/v1/comic/detail/43"), backupPaths)
        } finally {
            primary.shutdown()
            backup.shutdown()
        }
    }

    @Test
    fun `concurrent detail requests share a single fetch`(): Unit = runBlocking {
        server.enqueue(jsonResponse(DETAIL_JSON))
        coroutineScope {
            val detail = async { source.detail("42") }
            val chapters = async { source.chapters("42", 0, 10) }
            assertEquals("星海", detail.await().title)
            assertEquals(2, chapters.await().items.size)
        }
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `detail fetch for different ids can proceed concurrently across stripes`(): Unit = runBlocking {
        val started = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                when (request.requestUrl?.encodedPath) {
                    "/app/v1/comic/detail/1" -> {
                        started.complete(Unit)
                        release.await(3, TimeUnit.SECONDS)
                        jsonResponse(DETAIL_JSON)
                    }
                    "/app/v1/comic/detail/2" -> jsonResponse(DETAIL_JSON)
                    else -> jsonResponse("""{"errno":2}""")
                }
        }
        val first = async(Dispatchers.Default) { source.detail("1") }
        try {
            withTimeout(5_000L) { started.await() }
            val second = withTimeout(1_500L) { source.detail("2") }
            assertEquals("2", second.id)
        } finally {
            release.countDown()
        }
        assertEquals("1", first.await().id)
    }

    @Test
    fun `clearTransientCache drops detail and prevents stale in-flight caching`(): Unit = runBlocking {
        server.enqueue(jsonResponse(DETAIL_JSON))
        assertEquals("星海", source.detail("42").title)
        assertEquals("星海", source.detail("42").title)
        assertEquals(1, server.requestCount)

        source.clearTransientCache()
        server.enqueue(jsonResponse(DETAIL_JSON))
        assertEquals("星海", source.detail("42").title)
        assertEquals(2, server.requestCount)

        val started = CompletableDeferred<Unit>()
        val calls = AtomicInteger(0)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (calls.incrementAndGet() == 1) {
                    started.complete(Unit)
                    jsonResponse(DETAIL_JSON).setBodyDelay(300, TimeUnit.MILLISECONDS)
                } else {
                    jsonResponse(DETAIL_JSON)
                }
        }
        val staleSource = newSource()
        val first = async(Dispatchers.Default) { staleSource.detail("42") }
        withTimeout(5_000L) { started.await() }
        staleSource.clearTransientCache()
        assertEquals("星海", first.await().title)
        assertEquals("星海", staleSource.detail("42").title)
        assertEquals(2, calls.get())
        assertEquals(4, server.requestCount)
    }

    @Test
    fun `cancelling in-flight request is prompt`(): Unit = runBlocking {
        val started = CompletableDeferred<Unit>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                started.complete(Unit)
                return jsonResponse(listJson(listOf(42), total = 1)).setBodyDelay(2, TimeUnit.SECONDS)
            }
        }
        val job = async(Dispatchers.Default) {
            source.search(SearchFilters(query = "星海"), limit = 20, offset = 0)
        }
        withTimeout(5_000L) { started.await() }
        delay(100L)

        val cancelStartedAt = System.nanoTime()
        job.cancelAndJoin()
        val elapsedMs = (System.nanoTime() - cancelStartedAt) / 1_000_000L
        assertTrue("cancellation should be prompt, took ${elapsedMs}ms", elapsedMs < 1_000L)
    }

    @Test
    fun `injected rate limiter throttles consecutive requests`(): Unit = runBlocking {
        val limitedSource = newSource(rateLimiter = SourceRateLimiter(maxRequests = 1, windowMillis = 150L))
        server.enqueue(jsonResponse(listJson(listOf(42), total = 1)))
        server.enqueue(jsonResponse(listJson(listOf(43), total = 1)))

        limitedSource.search(SearchFilters(query = "a"), 20, 0)
        val startedAt = System.nanoTime()
        limitedSource.search(SearchFilters(query = "b"), 20, 0)
        val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000L

        assertTrue("expected rate limiter wait, took ${elapsedMs}ms", elapsedMs >= 100L)
        assertEquals(2, server.requestCount)
    }

    private fun listJson(
        ids: List<Int>,
        total: Int? = null,
        useComicList: Boolean = false,
    ): String {
        val items = ids.joinToString(",") { id ->
            """{"id":$id,"title":"作品$id","authors":"作者$id","types":"奇幻,冒险","status":"连载中","cover":"https://images.zaimanhua.com/$id.png","last_updatetime":1700000000,"last_update_chapter_name":"第2话"}"""
        }
        val key = if (useComicList) "comicList" else "list"
        val totalPart = if (total != null) ""","total":$total""" else ""
        return """{"errno":0,"data":{"$key":[$items]$totalPart}}"""
    }

    private class RecordingEndpointStore : EndpointPreferenceStore {
        val values = mutableMapOf<String, String>()

        override fun get(key: String): String? = values[key]

        override fun put(key: String, value: String) {
            values[key] = value
        }

        override fun remove(key: String) {
            values.remove(key)
        }
    }

    private companion object {
        val DETAIL_JSON = """
            {
              "errno": 0,
              "data": {
                "data": {
                  "id": 42,
                  "title": "星海",
                  "cover": "https://images.zaimanhua.com/42.png",
                  "description": "一段故事",
                  "types": [{"tag_name": "奇幻"}],
                  "status": [{"tag_name": "连载中"}],
                  "authors": [{"tag_name": "作者甲"}],
                  "last_update_chapter_name": "第2话",
                  "last_updatetime": 1700000000,
                  "chapters": [
                    {
                      "title": "连载",
                      "data": [
                        {"chapter_id": 101, "chapter_name": "第2话 夜航"},
                        {"chapter_id": 100, "chapter_name": "第1话 启程"}
                      ]
                    }
                  ]
                }
              }
            }
        """.trimIndent()

        val PAGES_JSON = """
            {
              "errno": 0,
              "data": {
                "data": {
                  "page_url": ["https://images.zaimanhua.com/sd/1.jpg"],
                  "page_url_hd": ["https://images.zaimanhua.com/hd/1.jpg", "https://images.zaimanhua.com/hd/2.jpg"]
                }
              }
            }
        """.trimIndent()
    }
}
