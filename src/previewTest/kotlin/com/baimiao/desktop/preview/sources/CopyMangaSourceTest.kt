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
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class CopyMangaSourceTest {
    private lateinit var server: MockWebServer
    private lateinit var apiBase: String
    private lateinit var webBase: String
    private lateinit var source: CopyMangaSource

    private class RecordingEndpointStore : EndpointPreferenceStore {
        val entries = mutableMapOf<String, String>()

        override fun get(key: String): String? = entries[key]

        override fun put(key: String, value: String) {
            entries[key] = value
        }

        override fun remove(key: String) {
            entries.remove(key)
        }
    }

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        apiBase = server.url("/api/v3").toString().trimEnd('/')
        webBase = server.url("/").toString().trimEnd('/')
        source = newSource()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun newSource(
        rateLimiter: SourceRateLimiter = SourceRateLimiter(maxRequests = 1000, windowMillis = 1_000L),
        endpointStore: EndpointPreferenceStore = NoOpEndpointPreferenceStore,
    ): CopyMangaSource = CopyMangaSource(
        client = OkHttpClient.Builder()
            .callTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .build(),
        apiBaseUrl = apiBase,
        webBaseUrl = webBase,
        rateLimiter = rateLimiter,
        endpointStore = endpointStore,
    )

    private fun jsonResponse(body: String, code: Int = 200): MockResponse = MockResponse()
        .setResponseCode(code)
        .setHeader("Content-Type", "application/json")
        .setBody(body)

    private fun htmlResponse(body: String, code: Int = 200): MockResponse = MockResponse()
        .setResponseCode(code)
        .setHeader("Content-Type", "text/html; charset=utf-8")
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
    fun `capabilities flags and diagnostics expose contract and injected base urls`(): Unit = runBlocking {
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
        assertEquals("copymanga", source.id)
        assertEquals("拷贝漫画", source.name)
        assertEquals(webBase, source.websiteUrl)
        assertTrue(source.description.contains("非官方"))
        assertEquals(MangaSort.POPULAR, source.sortFor("", MangaSort.RELEVANCE))
        assertEquals(MangaSort.RELEVANCE, source.sortFor("x", MangaSort.RELEVANCE))

        val endpoints = source.diagnosticEndpoints()
        assertEquals(3, endpoints.size)
        assertEquals(endpoints.size, endpoints.map { it.id }.toSet().size)
        assertTrue(endpoints.all { it.id.isNotBlank() && it.name.isNotBlank() && it.url.isNotBlank() })
        assertEquals(
            listOf("copymanga-comics-api", "copymanga-website", "copymanga-cover-cdn"),
            endpoints.map { it.id },
        )
        val byId = endpoints.associateBy { it.id }
        val api = byId.getValue("copymanga-comics-api")
        assertEquals(SourceEndpointKind.API, api.kind)
        assertEquals("$apiBase/comics?ordering=-datetime_updated&limit=1&offset=0", api.url)
        assertEquals("application/json", api.headers["Accept"])
        assertEquals("zh-CN,zh;q=0.9", api.headers["Accept-Language"])
        assertEquals("1", api.headers["platform"])
        assertEquals("2026.10.16", api.headers["version"])
        assertEquals(CopyMangaSource.WEB_VERSION, api.headers["version"])
        assertDesktopUserAgent(api.headers["User-Agent"])

        val web = byId.getValue("copymanga-website")
        assertEquals(SourceEndpointKind.API, web.kind)
        assertEquals("$webBase/", web.url)
        assertEquals("text/html,application/xhtml+xml", web.headers["Accept"])
        assertEquals("zh-CN,zh;q=0.9", web.headers["Accept-Language"])
        assertDesktopUserAgent(web.headers["User-Agent"])

        val cdn = byId.getValue("copymanga-cover-cdn")
        assertEquals(SourceEndpointKind.IMAGE, cdn.kind)
        assertEquals("https://sh.mangafunb.fun/", cdn.url)
        assertTrue(cdn.note!!.contains("封面"))
    }

    @Test
    fun `default diagnostics list every api and web candidate with stable backup probes`() {
        val defaultSource = CopyMangaSource(client = OkHttpClient())
        val endpoints = defaultSource.diagnosticEndpoints()

        assertEquals("https://www.copy4000.com", defaultSource.websiteUrl)
        assertEquals(CopyMangaSource.DEFAULT_WEB_BASE_URLS.first(), defaultSource.websiteUrl)
        assertEquals(10, endpoints.size)
        assertEquals(endpoints.size, endpoints.map { it.id }.toSet().size)
        assertEquals(
            listOf(
                "copymanga-comics-api",
                "copymanga-comics-api-2",
                "copymanga-comics-api-3",
                "copymanga-comics-api-4",
                "copymanga-comics-api-5",
                "copymanga-website",
                "copymanga-website-2",
                "copymanga-website-3",
                "copymanga-website-4",
                "copymanga-cover-cdn",
            ),
            endpoints.map { it.id },
        )

        val apiProbes = endpoints.filter { it.id.startsWith("copymanga-comics-api") }
        assertEquals(5, apiProbes.size)
        assertEquals(
            CopyMangaSource.DEFAULT_API_BASE_URLS.map {
                "$it/comics?ordering=-datetime_updated&limit=1&offset=0"
            },
            apiProbes.map { it.url },
        )
        assertEquals(
            listOf(
                "作品列表 API",
                "作品列表 API（备用 1）",
                "作品列表 API（备用 2）",
                "作品列表 API（备用 3）",
                "作品列表 API（备用 4）",
            ),
            apiProbes.map { it.name },
        )
        assertEquals(SourceEndpointKind.API, apiProbes.first().kind)
        apiProbes.drop(1).forEach { assertEquals(SourceEndpointKind.BACKUP, it.kind) }
        apiProbes.forEach { probe ->
            assertEquals("application/json", probe.headers["Accept"])
            assertEquals("zh-CN,zh;q=0.9", probe.headers["Accept-Language"])
            assertEquals("1", probe.headers["platform"])
            assertEquals(CopyMangaSource.WEB_VERSION, probe.headers["version"])
            assertDesktopUserAgent(probe.headers["User-Agent"])
        }

        val webProbes = endpoints.filter { it.id.startsWith("copymanga-website") }
        assertEquals(4, webProbes.size)
        assertEquals(
            CopyMangaSource.DEFAULT_WEB_BASE_URLS.map { "$it/" },
            webProbes.map { it.url },
        )
        assertEquals(
            listOf(
                "网站首页",
                "网站首页（备用 1）",
                "网站首页（备用 2）",
                "网站首页（备用 3）",
            ),
            webProbes.map { it.name },
        )
        assertEquals(SourceEndpointKind.API, webProbes.first().kind)
        webProbes.drop(1).forEach { assertEquals(SourceEndpointKind.BACKUP, it.kind) }
        webProbes.forEach { probe ->
            assertEquals("text/html,application/xhtml+xml", probe.headers["Accept"])
            assertEquals("zh-CN,zh;q=0.9", probe.headers["Accept-Language"])
            assertDesktopUserAgent(probe.headers["User-Agent"])
        }

        val cdn = endpoints.last()
        assertEquals("copymanga-cover-cdn", cdn.id)
        assertEquals(SourceEndpointKind.IMAGE, cdn.kind)
        assertEquals("https://sh.mangafunb.fun/", cdn.url)
    }

    @Test
    fun `search encodes keyword sends api headers and blank query uses latest list`(): Unit = runBlocking {
        server.enqueue(jsonResponse(SEARCH_JSON))

        val page = source.search(SearchFilters(query = "海 贼"), limit = 30, offset = 0)
        val request = nextRequest()

        assertEquals("/api/v3/search/comic", request.requestUrl!!.encodedPath)
        assertEquals("application/json", request.getHeader("Accept"))
        assertEquals("zh-CN,zh;q=0.9", request.getHeader("Accept-Language"))
        assertEquals("1", request.getHeader("platform"))
        assertEquals("2026.10.16", request.getHeader("version"))
        assertDesktopUserAgent(request)
        assertEquals("1", request.requestUrl!!.queryParameter("platform"))
        assertEquals("海 贼", request.requestUrl!!.queryParameter("q"))
        assertTrue(request.requestUrl!!.encodedQuery!!.contains("q=%E6%B5%B7%20%E8%B4%BC"))
        assertTrue(request.requestUrl!!.encodedQuery!!.contains("q_type="))
        assertEquals("30", request.requestUrl!!.queryParameter("limit"))
        assertEquals("0", request.requestUrl!!.queryParameter("offset"))
        assertEquals(listOf("haizeiwang"), page.items.map { it.id })
        assertEquals("海贼王", page.items.single().title)
        assertFalse(page.hasMore)
        assertEquals(1, page.total)
        assertEquals(1, page.nextOffset)

        server.enqueue(jsonResponse(SEARCH_JSON))
        val blank = source.search(SearchFilters(query = "  "), limit = 10, offset = 0)
        val blankRequest = nextRequest()
        assertEquals("/api/v3/comics", blankRequest.requestUrl!!.encodedPath)
        assertEquals("-datetime_updated", blankRequest.requestUrl!!.queryParameter("ordering"))
        assertEquals("10", blankRequest.requestUrl!!.queryParameter("limit"))
        assertEquals("0", blankRequest.requestUrl!!.queryParameter("offset"))
        assertEquals("1", blankRequest.getHeader("platform"))
        assertEquals("2026.10.16", blankRequest.getHeader("version"))
        assertDesktopUserAgent(blankRequest)
        assertEquals(listOf("haizeiwang"), blank.items.map { it.id })
    }

    @Test
    fun `popular and latest use list ordering and clamp limit`(): Unit = runBlocking {
        server.enqueue(jsonResponse(listJson(total = 10)))
        val popular = source.popular(limit = 200, offset = 0)
        val popularRequest = nextRequest()

        assertEquals("/api/v3/comics", popularRequest.requestUrl!!.encodedPath)
        assertEquals("-popular", popularRequest.requestUrl!!.queryParameter("ordering"))
        assertEquals("100", popularRequest.requestUrl!!.queryParameter("limit"))
        assertEquals("0", popularRequest.requestUrl!!.queryParameter("offset"))
        assertEquals("1", popularRequest.getHeader("platform"))
        assertEquals("2026.10.16", popularRequest.getHeader("version"))
        assertDesktopUserAgent(popularRequest)
        assertEquals(listOf("haizeiwang"), popular.items.map { it.id })
        assertEquals(10, popular.total)
        assertTrue(popular.hasMore)
        assertEquals(1, popular.nextOffset)

        server.enqueue(jsonResponse(listJson(total = 1)))
        val latest = source.latest(limit = 5, offset = 0)
        val latestRequest = nextRequest()
        assertEquals("-datetime_updated", latestRequest.requestUrl!!.queryParameter("ordering"))
        assertEquals("5", latestRequest.requestUrl!!.queryParameter("limit"))
        assertEquals("0", latestRequest.requestUrl!!.queryParameter("offset"))
        assertDesktopUserAgent(latestRequest)
        assertFalse(latest.hasMore)
        assertEquals(1, latest.total)
        assertEquals(1, latest.nextOffset)
    }

    @Test
    fun `list pagination guards empty pages and missing totals`(): Unit = runBlocking {
        server.enqueue(jsonResponse(listJson(total = 100, items = emptyList())))
        val empty = source.popular(limit = 10, offset = 0)
        nextRequest()
        assertTrue(empty.items.isEmpty())
        assertFalse("empty page must not advertise more pages", empty.hasMore)
        assertEquals(0, empty.nextOffset)

        server.enqueue(
            jsonResponse(
                listJson(
                    total = 0,
                    items = listOf("""{"name":"海贼王","path_word":"haizeiwang"}"""),
                ),
            ),
        )
        val missingTotal = source.latest(limit = 10, offset = 0)
        nextRequest()
        assertEquals(1, missingTotal.items.size)
        assertEquals(0, missingTotal.total)
        assertFalse("zero/omitted total must not advertise more pages", missingTotal.hasMore)
        assertEquals(1, missingTotal.nextOffset)

        server.enqueue(
            jsonResponse(
                listJson(
                    total = 3,
                    items = listOf("""{"name":"海贼王","path_word":"haizeiwang"}"""),
                ),
            ),
        )
        val progress = source.popular(limit = 10, offset = 0)
        nextRequest()
        assertEquals(1, progress.items.size)
        assertTrue(progress.hasMore)
        assertEquals(1, progress.nextOffset)
    }

    @Test
    fun `chapters concatenate groups dedupe and paginate group chapters`(): Unit = runBlocking {
        server.enqueue(jsonResponse(DETAIL_GROUPS_JSON))
        server.enqueue(
            jsonResponse(
                """{"code":200,"results":{"list":[{"uuid":"a","name":"第1话 启程","comic_path_word":"haizeiwang"}],"total":2,"limit":500,"offset":0}}""",
            ),
        )
        server.enqueue(
            jsonResponse(
                """{"code":200,"results":{"list":[{"uuid":"b","name":"第2话 夜航","comic_path_word":"haizeiwang"}],"total":2,"limit":500,"offset":1}}""",
            ),
        )
        server.enqueue(
            jsonResponse(
                """{"code":200,"results":{"list":[{"uuid":"b","name":"第2话 夜航","comic_path_word":"haizeiwang"},{"uuid":"c","name":"番外篇","comic_path_word":"haizeiwang"}],"total":2,"limit":500,"offset":0}}""",
            ),
        )

        val chapters = source.chapters("haizeiwang", offset = 1, limit = 1)
        val detailRequest = nextRequest()
        val mainFirstRequest = nextRequest()
        val mainSecondRequest = nextRequest()
        val sideRequest = nextRequest()

        assertEquals("/api/v3/comic2/haizeiwang", detailRequest.requestUrl!!.encodedPath)
        assertEquals("1", detailRequest.requestUrl!!.queryParameter("platform"))
        assertEquals("/api/v3/comic/haizeiwang/group/main/chapters", mainFirstRequest.requestUrl!!.encodedPath)
        assertEquals("500", mainFirstRequest.requestUrl!!.queryParameter("limit"))
        assertEquals("0", mainFirstRequest.requestUrl!!.queryParameter("offset"))
        assertEquals("1", mainFirstRequest.requestUrl!!.queryParameter("platform"))
        assertEquals("1", mainSecondRequest.requestUrl!!.queryParameter("offset"))
        assertEquals("/api/v3/comic/haizeiwang/group/side/chapters", sideRequest.requestUrl!!.encodedPath)
        assertEquals("0", sideRequest.requestUrl!!.queryParameter("offset"))
        assertEquals("1", sideRequest.requestUrl!!.queryParameter("platform"))
        listOf(detailRequest, mainFirstRequest, mainSecondRequest, sideRequest)
            .forEach(::assertDesktopUserAgent)

        assertEquals(1, chapters.items.size)
        val chapter = chapters.items.single()
        assertEquals("haizeiwang/b", chapter.id)
        assertEquals("主线：第2话 夜航", chapter.title)
        assertEquals("主线", chapter.scanlationGroup)
        assertEquals("2", chapter.number)
        assertTrue(chapters.hasMore)
        assertEquals(3, chapters.total)
        assertEquals(2, chapters.nextOffset)
        assertEquals(4, server.requestCount)
    }

    @Test
    fun `chapter pagination stops on repeated pages and handles omitted total`(): Unit = runBlocking {
        server.enqueue(jsonResponse(DETAIL_JSON))
        server.enqueue(
            jsonResponse(
                """{"code":200,"results":{"list":[{"uuid":"a","name":"第1话 启程","comic_path_word":"haizeiwang"}],"limit":500,"offset":0}}""",
            ),
        )
        val omittedTotal = source.chapters("haizeiwang", offset = 0, limit = 10)
        assertEquals(listOf("haizeiwang/a"), omittedTotal.items.map { it.id })
        assertEquals(1, omittedTotal.total)
        assertEquals(2, server.requestCount)
        val omittedRequests = (1..2).map { nextRequest() }
        omittedRequests.forEach(::assertDesktopUserAgent)
        assertEquals(
            listOf(
                "/api/v3/comic2/haizeiwang",
                "/api/v3/comic/haizeiwang/group/default/chapters",
            ),
            omittedRequests.map { it.requestUrl!!.encodedPath },
        )
        assertEquals("0", omittedRequests[1].requestUrl!!.queryParameter("offset"))

        val repeating = newSource()
        server.enqueue(jsonResponse(DETAIL_JSON))
        server.enqueue(
            jsonResponse(
                """{"code":200,"results":{"list":[{"uuid":"a","name":"第1话 启程","comic_path_word":"haizeiwang"}],"total":5,"limit":500,"offset":0}}""",
            ),
        )
        server.enqueue(
            jsonResponse(
                """{"code":200,"results":{"list":[{"uuid":"a","name":"第1话 启程","comic_path_word":"haizeiwang"}],"total":5,"limit":500,"offset":1}}""",
            ),
        )
        val repeated = repeating.chapters("haizeiwang", offset = 0, limit = 10)
        assertEquals(listOf("haizeiwang/a"), repeated.items.map { it.id })
        assertEquals(1, repeated.items.size)
        assertEquals(5, server.requestCount)
        val repeatingRequests = (1..3).map { nextRequest() }
        repeatingRequests.forEach(::assertDesktopUserAgent)
        assertEquals(
            listOf(
                "/api/v3/comic2/haizeiwang",
                "/api/v3/comic/haizeiwang/group/default/chapters",
                "/api/v3/comic/haizeiwang/group/default/chapters",
            ),
            repeatingRequests.map { it.requestUrl!!.encodedPath },
        )
        assertEquals("0", repeatingRequests[1].requestUrl!!.queryParameter("offset"))
        assertEquals("1", repeatingRequests[2].requestUrl!!.queryParameter("offset"))
    }

    @Test
    fun `pages use chapter2 api first with desktop headers and no web fallback`(): Unit = runBlocking {
        server.enqueue(jsonResponse(API_PAGES_JSON))

        val pages = source.pages("haizeiwang/abc-123")
        val request = nextRequest()

        assertEquals("/api/v3/comic/haizeiwang/chapter2/abc-123", request.requestUrl!!.encodedPath)
        assertEquals("1", request.requestUrl!!.queryParameter("platform"))
        assertEquals("application/json", request.getHeader("Accept"))
        assertEquals("1", request.getHeader("platform"))
        assertEquals("2026.10.16", request.getHeader("version"))
        assertEquals("zh-CN,zh;q=0.9", request.getHeader("Accept-Language"))
        assertDesktopUserAgent(request)
        assertEquals(listOf("https://img.example/api/1.jpg"), pages.map { it.imageUrl })
        assertEquals(0, pages.single().index)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `pages with explicit desktop user agent override default client header on all request types`(): Unit = runBlocking {
        val androidDefaultClient = OkHttpClient.Builder()
            .callTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                val original = chain.request()
                val request = if (original.header("User-Agent") == null) {
                    original.newBuilder()
                        .header("User-Agent", "Baimiao/1.0.0-preview (Android; test)")
                        .build()
                } else {
                    original
                }
                chain.proceed(request)
            }
            .build()
        val uaSource = CopyMangaSource(
            client = androidDefaultClient,
            apiBaseUrl = apiBase,
            webBaseUrl = webBase,
            rateLimiter = SourceRateLimiter(maxRequests = 1000, windowMillis = 1_000L),
        )

        server.enqueue(jsonResponse(SEARCH_JSON))
        uaSource.search(SearchFilters(query = "海贼"), limit = 30, offset = 0)
        server.enqueue(jsonResponse(DETAIL_JSON))
        uaSource.detail("haizeiwang")
        server.enqueue(jsonResponse(CHAPTERS_JSON))
        uaSource.chapters("haizeiwang", offset = 0, limit = 10)
        server.enqueue(MockResponse().setResponseCode(500))
        server.enqueue(htmlResponse(webReaderHtml()))
        uaSource.pages("haizeiwang/abc-123")

        val requests = (1..5).map { nextRequest() }
        requests.forEach(::assertDesktopUserAgent)
        assertEquals(
            listOf(
                "/api/v3/search/comic",
                "/api/v3/comic2/haizeiwang",
                "/api/v3/comic/haizeiwang/group/default/chapters",
                "/api/v3/comic/haizeiwang/chapter2/abc-123",
                "/comic/haizeiwang/chapter/abc-123",
            ),
            requests.map { it.requestUrl!!.encodedPath },
        )
        assertEquals(5, server.requestCount)
    }

    @Test
    fun `pages fall back to web reader with desktop headers when chapter2 fails`(): Unit = runBlocking {
        server.enqueue(MockResponse().setResponseCode(500).setBody("api down"))
        server.enqueue(htmlResponse(webReaderHtml()))

        val pages = source.pages("haizeiwang/abc-123")
        val apiRequest = nextRequest()
        val webRequest = nextRequest()

        assertEquals("/api/v3/comic/haizeiwang/chapter2/abc-123", apiRequest.requestUrl!!.encodedPath)
        assertEquals("/comic/haizeiwang/chapter/abc-123", webRequest.requestUrl!!.encodedPath)
        assertEquals("application/json", apiRequest.getHeader("Accept"))
        assertEquals("text/html,application/xhtml+xml", webRequest.getHeader("Accept"))
        assertEquals("zh-CN,zh;q=0.9", webRequest.getHeader("Accept-Language"))
        assertDesktopUserAgent(apiRequest)
        assertDesktopUserAgent(webRequest)
        assertEquals(
            listOf("https://img.example/1.webp", "https://img.example/2.webp"),
            pages.map { it.imageUrl },
        )
        assertEquals(listOf(0, 1), pages.map { it.index })
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `pages fail over between api candidates and persist healthy preference before touching web`(): Unit = runBlocking {
        val first = MockWebServer().apply { start() }
        val second = MockWebServer().apply { start() }
        val web = MockWebServer().apply { start() }
        try {
            val firstApi = first.url("/api/v3").toString().trimEnd('/')
            val secondApi = second.url("/api/v3").toString().trimEnd('/')
            val store = RecordingEndpointStore()
            val pooled = CopyMangaSource(
                client = OkHttpClient.Builder()
                    .callTimeout(5, TimeUnit.SECONDS)
                    .readTimeout(5, TimeUnit.SECONDS)
                    .build(),
                apiBaseUrls = listOf(firstApi, secondApi),
                webBaseUrls = listOf(web.url("/").toString().trimEnd('/')),
                endpointStore = store,
            )
            first.enqueue(MockResponse().setResponseCode(500))
            second.enqueue(jsonResponse(API_PAGES_JSON))

            val pages = pooled.pages("haizeiwang/abc-123")
            assertEquals(listOf("https://img.example/api/1.jpg"), pages.map { it.imageUrl })
            assertEquals(1, first.requestCount)
            assertEquals(1, second.requestCount)
            assertEquals(0, web.requestCount)
            val firstRequest = first.takeRequest()
            val secondRequest = second.takeRequest()
            assertEquals("/api/v3/comic/haizeiwang/chapter2/abc-123", firstRequest.requestUrl!!.encodedPath)
            assertEquals("/api/v3/comic/haizeiwang/chapter2/abc-123", secondRequest.requestUrl!!.encodedPath)
            assertDesktopUserAgent(firstRequest)
            assertDesktopUserAgent(secondRequest)
            assertEquals(listOf(secondApi), store.entries.values.toList())

            // The working endpoint becomes sticky for subsequent requests.
            second.enqueue(jsonResponse(API_PAGES_JSON))
            pooled.pages("haizeiwang/abc-123")
            assertEquals(1, first.requestCount)
            assertEquals(2, second.requestCount)
            assertEquals(0, web.requestCount)
            assertDesktopUserAgent(second.takeRequest())

            // Resetting network state clears the preference and returns to the primary host.
            assertTrue(pooled.resetNetworkState())
            assertTrue(store.entries.isEmpty())
            first.enqueue(jsonResponse(API_PAGES_JSON))
            pooled.pages("haizeiwang/abc-123")
            assertEquals(2, first.requestCount)
            assertEquals(2, second.requestCount)
            assertEquals(0, web.requestCount)
            assertDesktopUserAgent(first.takeRequest())
        } finally {
            first.shutdown()
            second.shutdown()
            web.shutdown()
        }
    }

    @Test
    fun `pages treat empty api payload as candidate failure and fail over to backup api`(): Unit = runBlocking {
        val first = MockWebServer().apply { start() }
        val second = MockWebServer().apply { start() }
        val web = MockWebServer().apply { start() }
        try {
            val pooled = CopyMangaSource(
                client = OkHttpClient.Builder()
                    .callTimeout(5, TimeUnit.SECONDS)
                    .readTimeout(5, TimeUnit.SECONDS)
                    .build(),
                apiBaseUrls = listOf(
                    first.url("/api/v3").toString().trimEnd('/'),
                    second.url("/api/v3").toString().trimEnd('/'),
                ),
                webBaseUrls = listOf(web.url("/").toString().trimEnd('/')),
            )
            first.enqueue(jsonResponse(EMPTY_CHAPTER2_JSON))
            second.enqueue(jsonResponse(API_PAGES_JSON))

            val pages = pooled.pages("haizeiwang/abc-123")

            assertEquals(listOf("https://img.example/api/1.jpg"), pages.map { it.imageUrl })
            assertEquals(1, first.requestCount)
            assertEquals(1, second.requestCount)
            assertEquals(0, web.requestCount)
            assertDesktopUserAgent(first.takeRequest())
            assertDesktopUserAgent(second.takeRequest())
        } finally {
            first.shutdown()
            second.shutdown()
            web.shutdown()
        }
    }

    @Test
    fun `pages treat empty api pages as failure and fall back to web when all api payloads are empty`(): Unit = runBlocking {
        val api1 = MockWebServer().apply { start() }
        val api2 = MockWebServer().apply { start() }
        val web = MockWebServer().apply { start() }
        try {
            val pooled = CopyMangaSource(
                client = OkHttpClient.Builder()
                    .callTimeout(5, TimeUnit.SECONDS)
                    .readTimeout(5, TimeUnit.SECONDS)
                    .build(),
                apiBaseUrls = listOf(
                    api1.url("/api/v3").toString().trimEnd('/'),
                    api2.url("/api/v3").toString().trimEnd('/'),
                ),
                webBaseUrls = listOf(web.url("/").toString().trimEnd('/')),
            )
            api1.enqueue(jsonResponse(EMPTY_CHAPTER2_JSON))
            api2.enqueue(jsonResponse(EMPTY_CHAPTER2_JSON))
            web.enqueue(htmlResponse(webReaderHtml()))

            val pages = pooled.pages("haizeiwang/abc-123")

            assertEquals(
                listOf("https://img.example/1.webp", "https://img.example/2.webp"),
                pages.map { it.imageUrl },
            )
            assertEquals(1, api1.requestCount)
            assertEquals(1, api2.requestCount)
            assertEquals(1, web.requestCount)
            assertDesktopUserAgent(api1.takeRequest())
            assertDesktopUserAgent(api2.takeRequest())
            val webRequest = web.takeRequest()
            assertEquals("/comic/haizeiwang/chapter/abc-123", webRequest.requestUrl!!.encodedPath)
            assertDesktopUserAgent(webRequest)
        } finally {
            api1.shutdown()
            api2.shutdown()
            web.shutdown()
        }
    }

    @Test
    fun `pages fall back to web candidates when all api candidates fail`(): Unit = runBlocking {
        val api1 = MockWebServer().apply { start() }
        val api2 = MockWebServer().apply { start() }
        val web1 = MockWebServer().apply { start() }
        val web2 = MockWebServer().apply { start() }
        try {
            val pooled = CopyMangaSource(
                client = OkHttpClient.Builder()
                    .callTimeout(5, TimeUnit.SECONDS)
                    .readTimeout(5, TimeUnit.SECONDS)
                    .build(),
                apiBaseUrls = listOf(
                    api1.url("/api/v3").toString().trimEnd('/'),
                    api2.url("/api/v3").toString().trimEnd('/'),
                ),
                webBaseUrls = listOf(
                    web1.url("/").toString().trimEnd('/'),
                    web2.url("/").toString().trimEnd('/'),
                ),
            )
            api1.enqueue(MockResponse().setResponseCode(500))
            api2.enqueue(MockResponse().setResponseCode(404))
            web1.enqueue(MockResponse().setResponseCode(500))
            web2.enqueue(htmlResponse(webReaderHtml()))

            val pages = pooled.pages("haizeiwang/abc-123")

            assertEquals(
                listOf("https://img.example/1.webp", "https://img.example/2.webp"),
                pages.map { it.imageUrl },
            )
            assertEquals(1, api1.requestCount)
            assertEquals(1, api2.requestCount)
            assertEquals(1, web1.requestCount)
            assertEquals(1, web2.requestCount)
            val requests = listOf(
                api1.takeRequest(),
                api2.takeRequest(),
                web1.takeRequest(),
                web2.takeRequest(),
            )
            requests.forEach(::assertDesktopUserAgent)
            assertEquals(
                listOf(
                    "/api/v3/comic/haizeiwang/chapter2/abc-123",
                    "/api/v3/comic/haizeiwang/chapter2/abc-123",
                    "/comic/haizeiwang/chapter/abc-123",
                    "/comic/haizeiwang/chapter/abc-123",
                ),
                requests.map { it.requestUrl!!.encodedPath },
            )
        } finally {
            api1.shutdown()
            api2.shutdown()
            web1.shutdown()
            web2.shutdown()
        }
    }

    @Test
    fun `pages error precedence keeps real errors over not found and later web errors`(): Unit = runBlocking {
        // API NotFound + web Http(500) => web real error.
        server.enqueue(MockResponse().setResponseCode(404))
        server.enqueue(MockResponse().setResponseCode(500).setBody("web down"))
        val webHttp = expectSourceError(SourceException.Http::class.java) {
            source.pages("haizeiwang/case-1")
        } as SourceException.Http
        assertEquals(500, webHttp.code)

        // API Http(500) + web NotFound => API real error.
        server.enqueue(MockResponse().setResponseCode(500).setBody("api down"))
        server.enqueue(MockResponse().setResponseCode(404))
        val apiHttp = expectSourceError(SourceException.Http::class.java) {
            source.pages("haizeiwang/case-2")
        } as SourceException.Http
        assertEquals(500, apiHttp.code)

        // Both NotFound => NotFound.
        server.enqueue(MockResponse().setResponseCode(404))
        server.enqueue(MockResponse().setResponseCode(404))
        expectSourceError(SourceException.NotFound::class.java) {
            source.pages("haizeiwang/case-3")
        }

        // API Http(500) + web parse failure => later web real error.
        server.enqueue(MockResponse().setResponseCode(500).setBody("api down"))
        server.enqueue(htmlResponse("<html><body>no reader payload</body></html>"))
        expectSourceError(SourceException.Parse::class.java) {
            source.pages("haizeiwang/case-4")
        }

        // API Parse (empty pages) + web NotFound keeps the earlier real API error.
        server.enqueue(jsonResponse(EMPTY_CHAPTER2_JSON))
        server.enqueue(MockResponse().setResponseCode(404))
        expectSourceError(SourceException.Parse::class.java) {
            source.pages("haizeiwang/case-5")
        }

        val requests = (1..10).map { nextRequest() }
        requests.forEach(::assertDesktopUserAgent)
        assertEquals(10, server.requestCount)
    }

    @Test
    fun `pages treat empty api and empty web payloads as parse errors`(): Unit = runBlocking {
        server.enqueue(jsonResponse(EMPTY_CHAPTER2_JSON))
        server.enqueue(htmlResponse(webReaderHtml(plain = "[]")))

        expectSourceError(SourceException.Parse::class.java) {
            source.pages("haizeiwang/empty-both")
        }
        val apiRequest = nextRequest()
        val webRequest = nextRequest()
        assertEquals("/api/v3/comic/haizeiwang/chapter2/empty-both", apiRequest.requestUrl!!.encodedPath)
        assertEquals("/comic/haizeiwang/chapter/empty-both", webRequest.requestUrl!!.encodedPath)
        assertDesktopUserAgent(apiRequest)
        assertDesktopUserAgent(webRequest)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `invalid ids traversal rejected and safe ids are path encoded`(): Unit = runBlocking {
        expectSourceError(SourceException.NotFound::class.java) { source.detail("..") }
        expectSourceError(SourceException.NotFound::class.java) { source.detail("a/b") }
        expectSourceError(SourceException.NotFound::class.java) { source.detail("a b") }
        expectSourceError(SourceException.NotFound::class.java) { source.chapters("../x", 0, 10) }
        expectSourceError(SourceException.NotFound::class.java) { source.pages("../x/uuid") }
        expectSourceError(SourceException.NotFound::class.java) { source.pages("haizeiwang/..") }
        expectSourceError(SourceException.NotFound::class.java) { source.pages("haizeiwang/") }
        expectSourceError(SourceException.NotFound::class.java) { source.pages("/uuid") }
        expectSourceError(SourceException.NotFound::class.java) { source.pages("haizeiwang/a/b") }
        expectSourceError(SourceException.NotFound::class.java) { source.pages("haizeiwang") }
        assertEquals(0, server.requestCount)

        server.enqueue(
            jsonResponse(
                """{"code":200,"results":{"comic":{"name":"海贼","path_word":"海贼"},"groups":{}}}""",
            ),
        )
        val comic = source.detail("海贼")
        val detailRequest = nextRequest()
        assertEquals("/api/v3/comic2/%E6%B5%B7%E8%B4%BC", detailRequest.requestUrl!!.encodedPath)
        assertEquals("1", detailRequest.requestUrl!!.queryParameter("platform"))
        assertDesktopUserAgent(detailRequest)
        assertEquals("海贼", comic.id)
        assertEquals("海贼", comic.title)

        server.enqueue(MockResponse().setResponseCode(500))
        server.enqueue(htmlResponse(webReaderHtml()))
        val pages = source.pages("海贼/abc-123")
        val apiRequest = nextRequest()
        val webRequest = nextRequest()
        assertEquals("/api/v3/comic/%E6%B5%B7%E8%B4%BC/chapter2/abc-123", apiRequest.requestUrl!!.encodedPath)
        assertEquals("/comic/%E6%B5%B7%E8%B4%BC/chapter/abc-123", webRequest.requestUrl!!.encodedPath)
        assertDesktopUserAgent(apiRequest)
        assertDesktopUserAgent(webRequest)
        assertEquals(
            listOf("https://img.example/1.webp", "https://img.example/2.webp"),
            pages.map { it.imageUrl },
        )
        assertEquals(3, server.requestCount)
    }

    @Test
    fun `http business and malformed payload errors map to source exceptions`(): Unit = runBlocking {
        server.enqueue(MockResponse().setResponseCode(404).setBody("not found"))
        expectSourceError(SourceException.NotFound::class.java) { source.detail("m404") }

        server.enqueue(
            MockResponse()
                .setResponseCode(429)
                .addHeader("Retry-After", "5")
                .setBody("slow down"),
        )
        val rateLimited = expectSourceError(SourceException.RateLimited::class.java) {
            source.search(SearchFilters(query = "a"), 10, 0)
        } as SourceException.RateLimited
        assertEquals(5L, rateLimited.retryAfterSeconds)

        server.enqueue(MockResponse().setResponseCode(503).setBody("unavailable"))
        val http = expectSourceError(SourceException.Http::class.java) { source.popular(10, 0) } as SourceException.Http
        assertEquals(503, http.code)
        assertTrue(http.isRetryable)

        server.enqueue(MockResponse().setResponseCode(200).setBody("   "))
        expectSourceError(SourceException.Parse::class.java) { source.latest(10, 0) }

        server.enqueue(jsonResponse("{not-json"))
        expectSourceError(SourceException.Parse::class.java) {
            source.search(SearchFilters(query = "b"), 10, 0)
        }

        server.enqueue(jsonResponse("""{"code":404,"message":"not found"}"""))
        expectSourceError(SourceException.NotFound::class.java) { source.detail("b404") }

        server.enqueue(jsonResponse("""{"code":400,"message":"内容不存在"}"""))
        expectSourceError(SourceException.NotFound::class.java) { source.detail("b400nf") }

        server.enqueue(jsonResponse("""{"code":429,"message":"slow","retry_after":4}"""))
        val businessLimited = expectSourceError(SourceException.RateLimited::class.java) {
            source.detail("b429")
        } as SourceException.RateLimited
        assertEquals(4L, businessLimited.retryAfterSeconds)

        server.enqueue(jsonResponse("""{"code":500,"message":"server error"}"""))
        val businessHttp = expectSourceError(SourceException.Http::class.java) {
            source.detail("b500")
        } as SourceException.Http
        assertEquals(500, businessHttp.code)
        assertTrue(businessHttp.isRetryable)

        server.enqueue(jsonResponse("""{"code":1,"message":"bad"}"""))
        expectSourceError(SourceException.Parse::class.java) { source.detail("b1") }

        server.enqueue(jsonResponse("""{"code":200,"results":null}"""))
        expectSourceError(SourceException.Parse::class.java) { source.detail("bnull") }
        assertEquals(11, server.requestCount)
    }

    @Test
    fun `search fails over to backup endpoint and reset returns to primary`(): Unit = runBlocking {
        val first = MockWebServer().apply { start() }
        val second = MockWebServer().apply { start() }
        try {
            val pooled = CopyMangaSource(
                client = OkHttpClient.Builder()
                    .callTimeout(5, TimeUnit.SECONDS)
                    .readTimeout(5, TimeUnit.SECONDS)
                    .build(),
                apiBaseUrls = listOf(
                    first.url("/api/v3").toString().trimEnd('/'),
                    second.url("/api/v3").toString().trimEnd('/'),
                ),
                webBaseUrls = listOf("https://web.test.invalid"),
            )
            first.enqueue(MockResponse().setResponseCode(500))
            second.enqueue(jsonResponse(SEARCH_JSON))

            val page = pooled.search(SearchFilters(query = "海贼"), limit = 30, offset = 0)
            assertEquals(listOf("haizeiwang"), page.items.map { it.id })
            assertEquals(1, first.requestCount)
            assertEquals(1, second.requestCount)
            assertEquals("/api/v3/search/comic", first.takeRequest().requestUrl!!.encodedPath)
            val secondRequest = second.takeRequest()
            assertEquals("/api/v3/search/comic", secondRequest.requestUrl!!.encodedPath)
            assertDesktopUserAgent(secondRequest)

            // The working endpoint is sticky for subsequent requests.
            second.enqueue(jsonResponse(SEARCH_JSON))
            pooled.search(SearchFilters(query = "海贼"), limit = 30, offset = 0)
            assertEquals(1, first.requestCount)
            assertEquals(2, second.requestCount)
            assertDesktopUserAgent(second.takeRequest())

            // Reset returns to the primary host.
            assertTrue(pooled.resetNetworkState())
            first.enqueue(jsonResponse(SEARCH_JSON))
            second.enqueue(jsonResponse(SEARCH_JSON))
            pooled.search(SearchFilters(query = "海贼"), limit = 30, offset = 0)
            assertEquals(2, first.requestCount)
            assertEquals(2, second.requestCount)
            assertDesktopUserAgent(first.takeRequest())
        } finally {
            first.shutdown()
            second.shutdown()
        }
    }

    @Test
    fun `business validation failures and malformed payloads fail over to next candidate`(): Unit = runBlocking {
        val first = MockWebServer().apply { start() }
        val second = MockWebServer().apply { start() }
        try {
            val pooled = CopyMangaSource(
                client = OkHttpClient.Builder()
                    .callTimeout(5, TimeUnit.SECONDS)
                    .readTimeout(5, TimeUnit.SECONDS)
                    .build(),
                apiBaseUrls = listOf(
                    first.url("/api/v3").toString().trimEnd('/'),
                    second.url("/api/v3").toString().trimEnd('/'),
                ),
                webBaseUrls = listOf("https://web.test.invalid"),
            )
            // code != 200 fails validation on first candidate.
            first.enqueue(jsonResponse("""{"code":500,"message":"server error"}"""))
            second.enqueue(jsonResponse(DETAIL_JSON))
            val firstDetail = pooled.detail("haizeiwang")
            assertEquals("海贼王", firstDetail.title)
            assertEquals(1, first.requestCount)
            assertEquals(1, second.requestCount)
            assertDesktopUserAgent(first.takeRequest())
            assertDesktopUserAgent(second.takeRequest())

            // Reset so the next case starts from the primary candidate again.
            assertTrue(pooled.resetNetworkState())

            // Missing results and invalid JSON fail validation on first candidate.
            first.enqueue(jsonResponse("""{"code":200,"results":null}"""))
            second.enqueue(jsonResponse(listJson(total = 1)))
            val page = pooled.popular(limit = 10, offset = 0)
            assertEquals(listOf("haizeiwang"), page.items.map { it.id })
            first.takeRequest()
            second.takeRequest()

            assertTrue(pooled.resetNetworkState())
            first.enqueue(jsonResponse("{not-json"))
            second.enqueue(jsonResponse(SEARCH_JSON))
            val search = pooled.search(SearchFilters(query = "海贼"), limit = 10, offset = 0)
            assertEquals(listOf("haizeiwang"), search.items.map { it.id })
            val paths = listOf(first.takeRequest(), second.takeRequest()).map { it.requestUrl!!.encodedPath }
            assertEquals(listOf("/api/v3/search/comic", "/api/v3/search/comic"), paths)
        } finally {
            first.shutdown()
            second.shutdown()
        }
    }

    @Test
    fun `resetNetworkState clears detail cache and returns true`(): Unit = runBlocking {
        val pooled = newSource()
        server.enqueue(jsonResponse(DETAIL_JSON))
        assertEquals("海贼王", pooled.detail("haizeiwang").title)
        assertEquals("海贼王", pooled.detail("haizeiwang").title)
        assertEquals(1, server.requestCount)

        assertTrue(pooled.supportsNetworkReset)
        assertTrue(pooled.resetNetworkState())

        server.enqueue(jsonResponse(DETAIL_JSON))
        assertEquals("海贼王", pooled.detail("haizeiwang").title)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `concurrent detail requests share a single fetch`(): Unit = runBlocking {
        server.enqueue(jsonResponse(DETAIL_JSON))
        coroutineScope {
            val first = async { source.detail("haizeiwang") }
            val second = async { source.detail("haizeiwang") }
            assertEquals("海贼王", first.await().title)
            assertEquals("海贼王", second.await().title)
        }
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `clearTransientCache drops detail and prevents stale in-flight caching`(): Unit = runBlocking {
        server.enqueue(jsonResponse(DETAIL_JSON))
        assertEquals("海贼王", source.detail("haizeiwang").title)
        assertEquals("海贼王", source.detail("haizeiwang").title)
        assertEquals(1, server.requestCount)

        source.clearTransientCache()
        server.enqueue(jsonResponse(DETAIL_JSON))
        assertEquals("海贼王", source.detail("haizeiwang").title)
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
        val first = async(Dispatchers.Default) { staleSource.detail("haizeiwang") }
        withTimeout(5_000L) { started.await() }
        staleSource.clearTransientCache()
        assertEquals("海贼王", first.await().title)
        assertEquals("海贼王", staleSource.detail("haizeiwang").title)
        assertEquals(2, calls.get())
        assertEquals(4, server.requestCount)
    }

    @Test
    fun `cancelling in-flight request is prompt`(): Unit = runBlocking {
        val started = CompletableDeferred<Unit>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                started.complete(Unit)
                return jsonResponse(SEARCH_JSON).setBodyDelay(2, TimeUnit.SECONDS)
            }
        }
        val job = async(Dispatchers.Default) {
            source.search(SearchFilters(query = "海贼"), 30, 0)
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
        server.enqueue(jsonResponse(SEARCH_JSON))
        server.enqueue(jsonResponse(SEARCH_JSON))

        limitedSource.search(SearchFilters(query = "a"), 10, 0)
        val startedAt = System.nanoTime()
        limitedSource.search(SearchFilters(query = "b"), 10, 0)
        val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000L

        assertTrue("expected rate limiter wait, took ${elapsedMs}ms", elapsedMs >= 100L)
        assertEquals(2, server.requestCount)
    }

    private fun assertDesktopUserAgent(request: RecordedRequest) {
        assertDesktopUserAgent(request.getHeader("User-Agent"))
    }

    private fun assertDesktopUserAgent(userAgent: String?) {
        val actual = userAgent.orEmpty()
        assertEquals(
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36",
            actual,
        )
        assertEquals(CopyMangaSource.DESKTOP_CHROME_UA, actual)
        assertTrue(
            "expected desktop Chrome UA, was $actual",
            actual.startsWith("Mozilla/5.0 (Windows NT 10.0; Win64; x64)"),
        )
        assertTrue("expected Chrome UA, was $actual", actual.contains("Chrome/"))
        assertFalse("app/mobile Android UA must not be sent, was $actual", actual.contains("Android", ignoreCase = true))
    }

    private fun webReaderHtml(
        key: String = "0123456789abcdef",
        iv: String = "fedcba9876543210",
        plain: String = """[{"url":"https://img.example/1.webp"},{"url":"https://img.example/2.webp"}]""",
    ): String {
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(key.toByteArray(Charsets.UTF_8), "AES"),
            IvParameterSpec(iv.toByteArray(Charsets.UTF_8)),
        )
        val encrypted = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        val contentKey = iv + encrypted.joinToString("") { "%02x".format(it.toInt() and 0xff) }
        return "<html><script>var cct = '$key'; var contentKey = '$contentKey';</script></html>"
    }

    private fun listJson(total: Int, items: List<String> = listOf(DEFAULT_LIST_ITEM)): String {
        val listBody = items.joinToString(",\n")
        return """
            {
              "code": 200,
              "message": "ok",
              "results": {
                "list": [$listBody],
                "total": $total,
                "offset": 0
              }
            }
        """.trimIndent()
    }

    private companion object {
        const val DEFAULT_LIST_ITEM = """
            {
              "name": "海贼王",
              "path_word": "haizeiwang",
              "cover": "https://sh.mangafunb.fun/h/haizeiwang/cover/1.jpg.328x422.jpg",
              "author": [{"name": "尾田荣一郎"}],
              "theme": [{"name": "冒险"}],
              "status": {"value": 0, "display": "连载中"}
            }
        """

        val SEARCH_JSON = """
            {
              "code": 200,
              "message": "ok",
              "results": {
                "list": [$DEFAULT_LIST_ITEM],
                "total": 1,
                "offset": 0
              }
            }
        """.trimIndent()

        val DETAIL_JSON = """
            {
              "code": 200,
              "results": {
                "comic": {
                  "name": "海贼王",
                  "path_word": "haizeiwang",
                  "cover": "https://sh.mangafunb.fun/h/haizeiwang/cover/1.jpg.328x422.jpg",
                  "author": [{"name": "尾田荣一郎"}],
                  "theme": [{"name": "冒险"}],
                  "brief": "一段海上冒险",
                  "status": {"value": 0, "display": "连载中"}
                },
                "groups": {
                  "default": {"path_word": "default", "name": "默认"}
                }
              }
            }
        """.trimIndent()

        val DETAIL_GROUPS_JSON = """
            {
              "code": 200,
              "results": {
                "comic": {
                  "name": "海贼王",
                  "path_word": "haizeiwang",
                  "author": [{"name": "尾田荣一郎"}],
                  "status": {"value": 0, "display": "连载中"}
                },
                "groups": {
                  "main": {"path_word": "main", "name": "主线"},
                  "side": {"path_word": "side", "name": "番外"}
                }
              }
            }
        """.trimIndent()

        val CHAPTERS_JSON = """
            {
              "code": 200,
              "results": {
                "list": [
                  {
                    "uuid": "abc-123",
                    "name": "第12话 决战",
                    "comic_path_word": "haizeiwang",
                    "datetime_created": "2024-01-02"
                  }
                ],
                "total": 1,
                "limit": 500,
                "offset": 0
              }
            }
        """.trimIndent()

        val EMPTY_CHAPTER2_JSON = """
            {
              "code": 200,
              "results": {
                "chapter": {
                  "contents": []
                }
              }
            }
        """.trimIndent()

        val API_PAGES_JSON = """
            {
              "code": 200,
              "results": {
                "chapter": {
                  "contents": [{"url": "https://img.example/api/1.jpg"}]
                }
              }
            }
        """.trimIndent()
    }
}
