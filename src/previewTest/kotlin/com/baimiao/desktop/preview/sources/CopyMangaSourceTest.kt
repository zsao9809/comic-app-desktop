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
    ): CopyMangaSource = CopyMangaSource(
        client = OkHttpClient.Builder()
            .callTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .build(),
        apiBaseUrl = apiBase,
        webBaseUrl = webBase,
        rateLimiter = rateLimiter,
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
        assertFalse(source.supportsNetworkReset)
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
        val byId = endpoints.associateBy { it.id }
        val api = byId.getValue("copymanga-comics-api")
        assertEquals(SourceEndpointKind.API, api.kind)
        assertEquals("$apiBase/comics?ordering=-datetime_updated&limit=1&offset=0", api.url)
        assertEquals("application/json", api.headers["Accept"])
        assertEquals("zh-CN,zh;q=0.9", api.headers["Accept-Language"])
        assertEquals("1", api.headers["platform"])
        assertEquals("2026.10.16", api.headers["version"])
        assertEquals(CopyMangaSource.WEB_VERSION, api.headers["version"])

        val web = byId.getValue("copymanga-website")
        assertEquals(SourceEndpointKind.API, web.kind)
        assertEquals("$webBase/", web.url)
        assertEquals("text/html,application/xhtml+xml", web.headers["Accept"])
        assertTrue(web.headers.getValue("User-Agent").contains("Chrome/"))

        val cdn = byId.getValue("copymanga-cover-cdn")
        assertEquals(SourceEndpointKind.IMAGE, cdn.kind)
        assertEquals("https://sh.mangafunb.fun/", cdn.url)
        assertTrue(cdn.note!!.contains("封面"))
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
        assertFalse(latest.hasMore)
        assertEquals(1, latest.total)
        assertEquals(1, latest.nextOffset)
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
    fun `web reader decrypts pages with desktop headers without api fallback`(): Unit = runBlocking {
        server.enqueue(htmlResponse(webReaderHtml("0123456789abcdef", "fedcba9876543210")))

        val pages = source.pages("haizeiwang/abc-123")
        val request = nextRequest()

        assertEquals("/comic/haizeiwang/chapter/abc-123", request.requestUrl!!.encodedPath)
        assertEquals("text/html,application/xhtml+xml", request.getHeader("Accept"))
        assertEquals("zh-CN,zh;q=0.9", request.getHeader("Accept-Language"))
        assertTrue(request.getHeader("User-Agent")!!.contains("Chrome/"))
        assertTrue(request.getHeader("User-Agent")!!.contains("Windows NT 10.0"))
        assertEquals(
            listOf("https://img.example/1.webp", "https://img.example/2.webp"),
            pages.map { it.imageUrl },
        )
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `web reader failures fall back to chapter2 api`(): Unit = runBlocking {
        server.enqueue(htmlResponse("<html><body>no reader payload</body></html>"))
        server.enqueue(jsonResponse(API_PAGES_JSON))
        val pages1 = source.pages("haizeiwang/no-key")
        val webRequest1 = nextRequest()
        val apiRequest1 = nextRequest()
        assertEquals("/comic/haizeiwang/chapter/no-key", webRequest1.requestUrl!!.encodedPath)
        assertEquals("/api/v3/comic/haizeiwang/chapter2/no-key", apiRequest1.requestUrl!!.encodedPath)
        assertEquals("1", apiRequest1.requestUrl!!.queryParameter("platform"))
        assertEquals("application/json", apiRequest1.getHeader("Accept"))
        assertEquals("1", apiRequest1.getHeader("platform"))
        assertEquals("2026.10.16", apiRequest1.getHeader("version"))
        assertEquals("zh-CN,zh;q=0.9", apiRequest1.getHeader("Accept-Language"))
        assertEquals(listOf("https://img.example/api/1.jpg"), pages1.map { it.imageUrl })

        server.enqueue(htmlResponse("<script>var cct = 'badkey'; var contentKey = 'fedcba9876543210zz';</script>"))
        server.enqueue(jsonResponse(API_PAGES_JSON))
        val pages2 = source.pages("haizeiwang/bad-key")
        nextRequest()
        nextRequest()
        assertEquals(listOf("https://img.example/api/1.jpg"), pages2.map { it.imageUrl })

        server.enqueue(MockResponse().setResponseCode(500).setBody("oops"))
        server.enqueue(jsonResponse(API_PAGES_JSON))
        val pages3 = source.pages("haizeiwang/web-500")
        nextRequest()
        nextRequest()
        assertEquals(listOf("https://img.example/api/1.jpg"), pages3.map { it.imageUrl })
        assertEquals(6, server.requestCount)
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
        assertEquals("海贼", comic.id)
        assertEquals("海贼", comic.title)

        server.enqueue(htmlResponse(webReaderHtml("0123456789abcdef", "fedcba9876543210")))
        val pages = source.pages("海贼/abc-123")
        val webRequest = nextRequest()
        assertEquals("/comic/%E6%B5%B7%E8%B4%BC/chapter/abc-123", webRequest.requestUrl!!.encodedPath)
        assertEquals(
            listOf("https://img.example/1.webp", "https://img.example/2.webp"),
            pages.map { it.imageUrl },
        )
        assertEquals(2, server.requestCount)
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

    private fun webReaderHtml(key: String, iv: String): String {
        val plain = """[{"url":"https://img.example/1.webp"},{"url":"https://img.example/2.webp"}]"""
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

    private fun listJson(total: Int): String = """
        {
          "code": 200,
          "message": "ok",
          "results": {
            "list": [
              {
                "name": "海贼王",
                "path_word": "haizeiwang",
                "cover": "https://sh.mangafunb.fun/h/haizeiwang/cover/1.jpg.328x422.jpg",
                "author": [{"name": "尾田荣一郎"}],
                "theme": [{"name": "冒险"}],
                "status": {"value": 0, "display": "连载中"}
              }
            ],
            "total": $total,
            "offset": 0
          }
        }
    """.trimIndent()

    private companion object {
        val SEARCH_JSON = """
            {
              "code": 200,
              "message": "ok",
              "results": {
                "list": [
                  {
                    "name": "海贼王",
                    "path_word": "haizeiwang",
                    "cover": "https://sh.mangafunb.fun/h/haizeiwang/cover/1.jpg.328x422.jpg",
                    "author": [{"name": "尾田荣一郎"}],
                    "theme": [{"name": "冒险"}],
                    "status": {"value": 0, "display": "连载中"}
                  }
                ],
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
