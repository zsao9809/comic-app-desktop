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
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class ManhuasheSourceTest {
    private lateinit var server: MockWebServer
    private lateinit var baseUrl: String
    private lateinit var source: ManhuasheSource

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        baseUrl = server.url("/").toString().trimEnd('/')
        source = newSource()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun newSource(
        rateLimiter: SourceRateLimiter = SourceRateLimiter(maxRequests = 1000, windowMillis = 1_000L),
    ): ManhuasheSource = ManhuasheSource(
        client = OkHttpClient.Builder()
            .callTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .build(),
        baseUrl = baseUrl,
        rateLimiter = rateLimiter,
    )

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
    fun `capabilities preview flags and default sort mapping match contract`(): Unit = runBlocking {
        val caps = source.capabilities
        assertTrue(caps.supportsLatest)
        assertFalse(caps.supportsSort)
        assertEquals(emptyList<MangaSort>(), caps.supportedSorts)
        assertFalse(caps.supportsStatusFilter)
        assertTrue(caps.supportsStatusWithQuery)
        assertTrue(caps.supportsTagFilter)
        assertFalse(caps.supportsTagWithQuery)
        assertFalse(caps.supportsMultiTagFilter)
        assertFalse(caps.supportsDataSaver)
        assertFalse(caps.supportsAuthorSearch)
        assertFalse(caps.supportsTagSearch)
        assertTrue(caps.supportsDownload)
        assertEquals(MangaSort.POPULAR, caps.defaultSort)
        assertTrue(caps.searchHint.isNotBlank())
        assertTrue(caps.sourceNote.contains("预览源"))
        assertTrue(caps.sourceNote.contains("非官方"))
        assertTrue(caps.sourceNote.contains("正式版不包含"))

        assertFalse(source.isOfficial)
        assertTrue(source.isPreviewOnly)
        assertFalse(source.isAdultContent)
        assertTrue(source.supportsNetworkReset)
        assertFalse(source.requiresAgeConfirmation)
        assertEquals("manhuashe", source.id)
        assertEquals("漫画社", source.name)
        assertEquals(baseUrl, source.websiteUrl)
        assertTrue(source.description.contains("非官方"))
        assertEquals(MangaSort.POPULAR, source.sortFor("", MangaSort.RELEVANCE))
        assertEquals(MangaSort.RELEVANCE, source.sortFor("x", MangaSort.RELEVANCE))
    }

    @Test
    fun `diagnostic endpoints and preview image headers reflect injected base url`(): Unit = runBlocking {
        val endpoints = source.diagnosticEndpoints()
        assertEquals(5, endpoints.size)
        assertEquals(endpoints.size, endpoints.map { it.id }.toSet().size)
        assertTrue(endpoints.all { it.id.isNotBlank() && it.name.isNotBlank() && it.url.isNotBlank() })
        val byId = endpoints.associateBy { it.id }

        val category = byId.getValue("manhuashe-category-api")
        assertEquals(SourceEndpointKind.API, category.kind)
        assertEquals("分类列表 API", category.name)
        assertEquals("$baseUrl/category/", category.url)
        assertEquals("$baseUrl/", category.headers["Referer"])
        assertTrue(category.headers.getValue("Accept-Language").startsWith("zh-CN"))

        assertEquals("$baseUrl/custom/new", byId.getValue("manhuashe-new-api").url)
        assertEquals("$baseUrl/", byId.getValue("manhuashe-website").url)

        val comicCdn = byId.getValue("manhuashe-cdn-comic")
        assertEquals(SourceEndpointKind.IMAGE, comicCdn.kind)
        assertEquals("https://comic.5um.net/", comicCdn.url)
        assertEquals("$baseUrl/", comicCdn.headers["Referer"])
        val manhuaCdn = byId.getValue("manhuashe-cdn-manhua")
        assertEquals(SourceEndpointKind.IMAGE, manhuaCdn.kind)
        assertEquals("https://manhua.5um.net/", manhuaCdn.url)
        assertEquals("$baseUrl/", manhuaCdn.headers["Referer"])

        val originalBase = PreviewImageHeaders.manhuasheBaseUrl
        try {
            PreviewImageHeaders.manhuasheBaseUrl = PreviewImageHeaders.DEFAULT_MANHUASHE_BASE_URL
            assertEquals(
                mapOf("Referer" to "https://www.311s.com/"),
                PreviewImageHeaders.forUrl("https://comic.5um.net/a/1.webp"),
            )
            assertEquals(
                mapOf("Referer" to "https://www.311s.com/"),
                PreviewImageHeaders.forUrl("https://manhua.5um.net/a/2.webp"),
            )
            assertEquals(
                mapOf("Referer" to "https://www.311s.com/"),
                PreviewImageHeaders.forUrl("https://5um.net/x"),
            )
            assertEquals(emptyMap<String, String>(), PreviewImageHeaders.forUrl("https://example.com/a.webp"))
            assertEquals(emptyMap<String, String>(), PreviewImageHeaders.forUrl("https://not5um.net/a.webp"))
            assertEquals(emptyMap<String, String>(), PreviewImageHeaders.forUrl("not a url"))
            PreviewImageHeaders.manhuasheBaseUrl = "https://mirror.example"
            assertEquals(
                mapOf("Referer" to "https://mirror.example/"),
                PreviewImageHeaders.forUrl("https://comic.5um.net/a/1.webp"),
            )
        } finally {
            PreviewImageHeaders.manhuasheBaseUrl = originalBase
        }
    }

    @Test
    fun `diagnostic endpoints include backup candidate probes with unique ids and names`() {
        val custom = ManhuasheSource(
            client = OkHttpClient(),
            baseUrls = listOf("https://a.invalid", "https://b.invalid", "https://c.invalid"),
        )
        val probes = custom.diagnosticEndpoints()
        val api = probes.filter { it.kind == SourceEndpointKind.API }
        val images = probes.filter { it.kind == SourceEndpointKind.IMAGE }

        assertEquals("https://a.invalid", custom.websiteUrl)
        assertEquals(11, probes.size)
        assertEquals(probes.size, probes.map { it.id }.toSet().size)
        assertEquals(
            listOf(
                "https://a.invalid/category/",
                "https://a.invalid/custom/new",
                "https://a.invalid/",
                "https://b.invalid/category/",
                "https://b.invalid/custom/new",
                "https://b.invalid/",
                "https://c.invalid/category/",
                "https://c.invalid/custom/new",
                "https://c.invalid/",
            ),
            api.map { it.url },
        )
        assertEquals(
            listOf(
                "manhuashe-category-api",
                "manhuashe-new-api",
                "manhuashe-website",
                "manhuashe-category-api-2",
                "manhuashe-new-api-2",
                "manhuashe-website-2",
                "manhuashe-category-api-3",
                "manhuashe-new-api-3",
                "manhuashe-website-3",
            ),
            api.map { it.id },
        )
        assertEquals(
            listOf(
                "分类列表 API",
                "新作 API",
                "网站首页",
                "分类列表 API（备用 1）",
                "新作 API（备用 1）",
                "网站首页（备用 1）",
                "分类列表 API（备用 2）",
                "新作 API（备用 2）",
                "网站首页（备用 2）",
            ),
            api.map { it.name },
        )
        val bases = listOf("https://a.invalid", "https://b.invalid", "https://c.invalid")
        api.chunked(3).forEachIndexed { index, group ->
            group.forEach {
                assertEquals("${bases[index]}/", it.headers["Referer"])
                assertEquals("zh-CN,zh;q=0.9", it.headers["Accept-Language"])
            }
        }
        assertEquals(
            listOf("https://comic.5um.net/", "https://manhua.5um.net/"),
            images.map { it.url },
        )
        images.forEach {
            assertEquals("https://a.invalid/", it.headers["Referer"])
        }
    }

    @Test
    fun `default endpoints use www primary and bare domain backup`() {
        val defaultSource = ManhuasheSource(client = OkHttpClient())

        assertEquals(listOf("https://www.311s.com", "https://311s.com"), ManhuasheSource.DEFAULT_BASE_URLS)
        assertEquals("https://www.311s.com", defaultSource.websiteUrl)
        val probes = defaultSource.diagnosticEndpoints()
        val api = probes.filter { it.kind == SourceEndpointKind.API }
        assertEquals(
            listOf(
                "https://www.311s.com/category/",
                "https://www.311s.com/custom/new",
                "https://www.311s.com/",
                "https://311s.com/category/",
                "https://311s.com/custom/new",
                "https://311s.com/",
            ),
            api.map { it.url },
        )
        assertEquals(
            listOf("manhuashe-category-api", "manhuashe-category-api-2"),
            api.filter { it.id.startsWith("manhuashe-category-api") }.map { it.id },
        )
        assertEquals(2, probes.count { it.kind == SourceEndpointKind.IMAGE })
    }

    @Test
    fun `search sends encoded keyword with referer and language headers`(): Unit = runBlocking {
        server.enqueue(htmlResponse(CARDS_HTML))

        val page = source.search(SearchFilters(query = "半夜 星"), limit = 20, offset = 0)
        val request = nextRequest()

        assertEquals(
            "/search/%E5%8D%8A%E5%A4%9C%20%E6%98%9F",
            request.requestUrl!!.encodedPath,
        )
        assertEquals("$baseUrl/", request.getHeader("Referer"))
        assertEquals("zh-CN,zh;q=0.9", request.getHeader("Accept-Language"))
        assertEquals(listOf("42"), page.items.map { it.id })
        assertEquals("星海", page.items.single().title)
        assertEquals("$baseUrl/cover.jpg", page.items.single().coverUrl)
        assertFalse(page.hasMore)
        assertNull(page.total)
        assertEquals(1, page.nextOffset)
    }

    @Test
    fun `search tag uses category path and rejects unsafe tag id`(): Unit = runBlocking {
        server.enqueue(htmlResponse(CARDS_HTML))

        val page = source.search(SearchFilters(tagIds = setOf("8")), limit = 20, offset = 0)
        val request = nextRequest()

        assertEquals("/category/tags/8/", request.requestUrl!!.encodedPath)
        assertEquals(listOf("42"), page.items.map { it.id })
        assertEquals(1, server.requestCount)

        expectSourceError(SourceException.Parse::class.java) {
            source.search(SearchFilters(tagIds = setOf("../8")), limit = 20, offset = 0)
        }
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `popular collects unaligned offset across pages and latest slices new list`(): Unit = runBlocking {
        server.enqueue(htmlResponse(cardsHtml((1..34).toList())))
        server.enqueue(htmlResponse(cardsHtml((35..70).toList())))

        val popular = source.popular(limit = 10, offset = 30)
        val firstRequest = nextRequest()
        val secondRequest = nextRequest()

        assertEquals("/category/", firstRequest.requestUrl!!.encodedPath)
        assertEquals("/category/page/2", secondRequest.requestUrl!!.encodedPath)
        assertEquals((31..40).map { it.toString() }, popular.items.map { it.id })
        assertTrue(popular.hasMore)
        assertNull(popular.total)
        assertEquals(40, popular.nextOffset)
        assertEquals("$baseUrl/cover/31.jpg", popular.items.first().coverUrl)

        server.enqueue(htmlResponse(cardsHtml(listOf(42, 43))))
        val latest = source.latest(limit = 1, offset = 1)
        val latestRequest = nextRequest()
        assertEquals("/custom/new", latestRequest.requestUrl!!.encodedPath)
        assertEquals(listOf("43"), latest.items.map { it.id })
        assertFalse(latest.hasMore)
        assertEquals(2, latest.total)
        assertEquals(2, latest.nextOffset)
        assertEquals(3, server.requestCount)

        val cachedLatest = source.latest(limit = 2, offset = 0)
        assertEquals(listOf("42", "43"), cachedLatest.items.map { it.id })
        assertEquals(3, server.requestCount)
    }

    @Test
    fun `detail chapters and pages use validated ids cache detail and send headers`(): Unit = runBlocking {
        server.enqueue(htmlResponse(DETAIL_HTML))

        val chapters = source.chapters("42", offset = 0, limit = 1)
        val detailRequest = nextRequest()
        assertEquals("/comic_42.html", detailRequest.requestUrl!!.encodedPath)
        assertEquals("$baseUrl/", detailRequest.getHeader("Referer"))
        assertEquals("zh-CN,zh;q=0.9", detailRequest.getHeader("Accept-Language"))
        assertEquals(listOf("42_100"), chapters.items.map { it.id })
        assertTrue(chapters.hasMore)
        assertEquals(2, chapters.total)
        assertEquals(1, chapters.nextOffset)

        val chaptersTail = source.chapters("42", offset = 1, limit = 1)
        assertEquals(listOf("42_101"), chaptersTail.items.map { it.id })
        assertFalse(chaptersTail.hasMore)
        assertEquals(2, chaptersTail.nextOffset)
        assertEquals("星海", source.detail("42").title)
        assertEquals(1, server.requestCount)

        server.enqueue(htmlResponse(PAGES_HTML))
        val pages = source.pages("42_100")
        val readerRequest = nextRequest()
        assertEquals("/chapter_42_100.html", readerRequest.requestUrl!!.encodedPath)
        assertEquals("$baseUrl/", readerRequest.getHeader("Referer"))
        assertEquals("zh-CN,zh;q=0.9", readerRequest.getHeader("Accept-Language"))
        assertEquals(
            listOf("https://manhua.5um.net/a/1.webp", "https://manhua.5um.net/a/2.webp"),
            pages.map { it.imageUrl },
        )
        val cachedPages = source.pages("42_100")
        assertEquals(pages.map { it.imageUrl }, cachedPages.map { it.imageUrl })
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `invalid ids and source errors map to expected exceptions`(): Unit = runBlocking {
        expectSourceError(SourceException.NotFound::class.java) { source.detail("../42") }
        expectSourceError(SourceException.NotFound::class.java) { source.detail("abc") }
        expectSourceError(SourceException.NotFound::class.java) { source.chapters("abc", 0, 10) }
        expectSourceError(SourceException.NotFound::class.java) { source.pages("42_100/../x") }
        expectSourceError(SourceException.NotFound::class.java) { source.pages("42") }
        assertEquals(0, server.requestCount)

        server.enqueue(htmlResponse("not found", code = 404))
        val notFound = expectSourceError(SourceException.NotFound::class.java) { source.detail("42") }
        assertFalse(notFound.isRetryable)

        server.enqueue(
            MockResponse()
                .setResponseCode(429)
                .addHeader("Retry-After", "12")
                .setBody("slow down"),
        )
        val limited = expectSourceError(SourceException.RateLimited::class.java) {
            source.search(SearchFilters(query = "a"), 10, 0)
        } as SourceException.RateLimited
        assertEquals(12L, limited.retryAfterSeconds)
        assertTrue(limited.isRetryable)

        server.enqueue(MockResponse().setResponseCode(503).setBody("unavailable"))
        val http = expectSourceError(SourceException.Http::class.java) { source.latest(10, 0) } as SourceException.Http
        assertEquals(503, http.code)
        assertTrue(http.isRetryable)

        server.enqueue(htmlResponse("   "))
        expectSourceError(SourceException.Parse::class.java) {
            source.search(SearchFilters(query = "b"), 10, 0)
        }
    }

    @Test
    fun `popular fails over to backup and resolves relative assets against winning host`(): Unit = runBlocking {
        val primary = MockWebServer()
        val backup = MockWebServer()
        primary.start()
        backup.start()
        try {
            val primaryHealthy = AtomicBoolean(false)
            primary.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    if (primaryHealthy.get()) {
                        htmlResponse(CARDS_HTML)
                    } else {
                        MockResponse().setResponseCode(500)
                    }
            }
            backup.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    when (request.requestUrl?.encodedPath) {
                        "/comic_42.html" -> htmlResponse(DETAIL_WITH_RELATIVE_COVER_HTML)
                        "/chapter_42_100.html" -> htmlResponse(RELATIVE_PAGES_HTML)
                        else -> htmlResponse(CARDS_HTML)
                    }
            }
            val primaryBase = primary.url("/").toString().trimEnd('/')
            val backupBase = backup.url("/").toString().trimEnd('/')
            val resilient = ManhuasheSource(
                client = OkHttpClient.Builder()
                    .callTimeout(5, TimeUnit.SECONDS)
                    .readTimeout(5, TimeUnit.SECONDS)
                    .build(),
                baseUrls = listOf(primaryBase, backupBase),
                rateLimiter = SourceRateLimiter(maxRequests = 1000, windowMillis = 1_000L),
            )

            val popular = resilient.popular(limit = 20, offset = 0)
            assertEquals(listOf("42"), popular.items.map { it.id })
            assertEquals("$backupBase/cover.jpg", popular.items.single().coverUrl)
            assertEquals(1, primary.requestCount)
            assertEquals(1, backup.requestCount)
            val primaryPopular = primary.takeRequest(2, TimeUnit.SECONDS) ?: error("primary request")
            val backupPopular = backup.takeRequest(2, TimeUnit.SECONDS) ?: error("backup request")
            assertEquals("/category/", primaryPopular.requestUrl!!.encodedPath)
            assertEquals("$primaryBase/", primaryPopular.getHeader("Referer"))
            assertEquals("/category/", backupPopular.requestUrl!!.encodedPath)
            assertEquals("$backupBase/", backupPopular.getHeader("Referer"))

            val cdnProbes = resilient.diagnosticEndpoints().filter { it.kind == SourceEndpointKind.IMAGE }
            assertEquals(2, cdnProbes.size)
            cdnProbes.forEach { probe ->
                assertEquals("$backupBase/", probe.headers["Referer"])
            }

            val detail = resilient.detail("42")
            assertEquals("星海", detail.title)
            assertEquals("$backupBase/cover/42.webp", detail.coverUrl)
            assertEquals(1, primary.requestCount)
            assertEquals(2, backup.requestCount)
            val backupDetail = backup.takeRequest(2, TimeUnit.SECONDS) ?: error("backup detail")
            assertEquals("/comic_42.html", backupDetail.requestUrl!!.encodedPath)
            assertEquals("$backupBase/", backupDetail.getHeader("Referer"))

            val pages = resilient.pages("42_100")
            assertEquals(
                listOf("$backupBase/chapter/1.webp", "$backupBase/chapter/2.webp"),
                pages.map { it.imageUrl },
            )
            assertEquals(3, backup.requestCount)
            val backupPages = backup.takeRequest(2, TimeUnit.SECONDS) ?: error("backup pages")
            assertEquals("/chapter_42_100.html", backupPages.requestUrl!!.encodedPath)
            assertEquals("$backupBase/", backupPages.getHeader("Referer"))

            val cachedPages = resilient.pages("42_100")
            assertEquals(pages.map { it.imageUrl }, cachedPages.map { it.imageUrl })
            assertEquals(3, backup.requestCount)

            primaryHealthy.set(true)
            assertTrue(resilient.resetNetworkState())
            val latest = resilient.latest(limit = 20, offset = 0)
            assertEquals(listOf("42"), latest.items.map { it.id })
            assertEquals("$primaryBase/cover.jpg", latest.items.single().coverUrl)
            assertEquals(2, primary.requestCount)
            assertEquals(3, backup.requestCount)
            val primaryLatest = primary.takeRequest(2, TimeUnit.SECONDS) ?: error("primary latest")
            assertEquals("/custom/new", primaryLatest.requestUrl!!.encodedPath)
            assertEquals("$primaryBase/", primaryLatest.getHeader("Referer"))
            resilient.diagnosticEndpoints().filter { it.kind == SourceEndpointKind.IMAGE }.forEach { probe ->
                assertEquals("$primaryBase/", probe.headers["Referer"])
            }
        } finally {
            primary.shutdown()
            backup.shutdown()
        }
    }

    @Test
    fun `non-content html fails over and resolves relative detail and page urls against backup`(): Unit = runBlocking {
        val primary = MockWebServer()
        val backup = MockWebServer()
        primary.start()
        backup.start()
        try {
            primary.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    htmlResponse("<html><body>maintenance</body></html>")
            }
            backup.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    when (request.requestUrl?.encodedPath) {
                        "/comic_42.html" -> htmlResponse(DETAIL_WITH_RELATIVE_COVER_HTML)
                        "/chapter_42_100.html" -> htmlResponse(RELATIVE_PAGES_HTML)
                        else -> htmlResponse(CARDS_HTML)
                    }
            }
            val backupBase = backup.url("/").toString().trimEnd('/')
            val resilient = ManhuasheSource(
                client = OkHttpClient.Builder()
                    .callTimeout(5, TimeUnit.SECONDS)
                    .readTimeout(5, TimeUnit.SECONDS)
                    .build(),
                baseUrls = listOf(
                    primary.url("/").toString().trimEnd('/'),
                    backupBase,
                ),
                rateLimiter = SourceRateLimiter(maxRequests = 1000, windowMillis = 1_000L),
            )

            val detail = resilient.detail("42")
            assertEquals("星海", detail.title)
            assertEquals("$backupBase/cover/42.webp", detail.coverUrl)

            assertTrue(resilient.resetNetworkState())
            val pages = resilient.pages("42_100")
            assertEquals(
                listOf("$backupBase/chapter/1.webp", "$backupBase/chapter/2.webp"),
                pages.map { it.imageUrl },
            )

            assertTrue(resilient.resetNetworkState())
            val latest = resilient.latest(limit = 20, offset = 0)
            assertEquals(listOf("42"), latest.items.map { it.id })
            assertEquals("$backupBase/cover.jpg", latest.items.single().coverUrl)

            assertEquals(3, primary.requestCount)
            assertEquals(3, backup.requestCount)
            val primaryPaths = (1..3).map {
                primary.takeRequest(2, TimeUnit.SECONDS)?.requestUrl?.encodedPath ?: error("primary request")
            }
            val backupPaths = (1..3).map {
                backup.takeRequest(2, TimeUnit.SECONDS)?.let { recorded ->
                    assertEquals("$backupBase/", recorded.getHeader("Referer"))
                    recorded.requestUrl!!.encodedPath
                } ?: error("backup request")
            }
            assertEquals(
                listOf("/comic_42.html", "/chapter_42_100.html", "/custom/new"),
                primaryPaths,
            )
            assertEquals(
                listOf("/comic_42.html", "/chapter_42_100.html", "/custom/new"),
                backupPaths,
            )
        } finally {
            primary.shutdown()
            backup.shutdown()
        }
    }

    @Test
    fun `invalid content maps to parse or not found and is never cached as valid`(): Unit = runBlocking {
        server.enqueue(htmlResponse("<html><body>maintenance</body></html>"))
        expectSourceError(SourceException.Parse::class.java) { source.popular(20, 0) }

        server.enqueue(htmlResponse("<html><body>maintenance</body></html>"))
        expectSourceError(SourceException.Parse::class.java) { source.detail("42") }

        server.enqueue(htmlResponse("<h1>未命名作品</h1>"))
        expectSourceError(SourceException.Parse::class.java) { source.detail("42") }

        server.enqueue(htmlResponse("<html><body>maintenance</body></html>"))
        expectSourceError(SourceException.Parse::class.java) { source.pages("42_100") }

        server.enqueue(
            htmlResponse(
                """<div class="comic-content"><img class="comic-image" src="data:image/gif;base64,AAAA"></div>""",
            ),
        )
        expectSourceError(SourceException.NotFound::class.java) { source.pages("42_100") }

        server.enqueue(htmlResponse("<html><body>maintenance</body></html>"))
        expectSourceError(SourceException.Parse::class.java) { source.tags() }

        server.enqueue(htmlResponse(PAGES_HTML))
        val pages = source.pages("42_100")
        assertEquals(
            listOf("https://manhua.5um.net/a/1.webp", "https://manhua.5um.net/a/2.webp"),
            pages.map { it.imageUrl },
        )
        val cachedPages = source.pages("42_100")
        assertEquals(pages.map { it.imageUrl }, cachedPages.map { it.imageUrl })

        server.enqueue(htmlResponse(DETAIL_HTML))
        assertEquals("星海", source.detail("42").title)
        assertEquals("星海", source.detail("42").title)

        assertEquals(8, server.requestCount)
        val paths = (1..8).map { nextRequest().requestUrl!!.encodedPath }
        assertEquals(
            listOf(
                "/category/",
                "/comic_42.html",
                "/comic_42.html",
                "/chapter_42_100.html",
                "/chapter_42_100.html",
                "/category/",
                "/chapter_42_100.html",
                "/comic_42.html",
            ),
            paths,
        )
    }

    @Test
    fun `clearTransientCache drops detail page and tag caches`(): Unit = runBlocking {
        server.enqueue(htmlResponse(DETAIL_HTML))
        assertEquals("星海", source.detail("42").title)
        assertEquals("星海", source.detail("42").title)
        assertEquals(1, server.requestCount)

        source.clearTransientCache()
        server.enqueue(htmlResponse(DETAIL_HTML))
        assertEquals("星海", source.detail("42").title)
        assertEquals(2, server.requestCount)

        server.enqueue(htmlResponse(TAGS_HTML))
        val firstTags = source.tags()
        assertEquals(firstTags, source.tags())
        assertEquals(3, server.requestCount)

        source.clearTransientCache()
        server.enqueue(htmlResponse(TAGS_HTML))
        assertEquals(firstTags, source.tags())
        assertEquals(4, server.requestCount)

        server.enqueue(htmlResponse(PAGES_HTML))
        source.pages("42_100")
        assertEquals(5, server.requestCount)
        source.clearTransientCache()
        server.enqueue(htmlResponse(PAGES_HTML))
        source.pages("42_100")
        assertEquals(6, server.requestCount)
    }

    @Test
    fun `clearTransientCache prevents stale in-flight detail and tags from caching`(): Unit = runBlocking {
        val detailStarted = CompletableDeferred<Unit>()
        val tagsStarted = CompletableDeferred<Unit>()
        val detailFirst = AtomicBoolean(true)
        val tagsFirst = AtomicBoolean(true)
        val detailRequests = AtomicInteger(0)
        val categoryRequests = AtomicInteger(0)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.requestUrl?.encodedPath.orEmpty()
                if (path == "/comic_42.html") {
                    detailRequests.incrementAndGet()
                    return if (detailFirst.compareAndSet(true, false)) {
                        detailStarted.complete(Unit)
                        htmlResponse(DETAIL_HTML).setBodyDelay(300, TimeUnit.MILLISECONDS)
                    } else {
                        htmlResponse(DETAIL_HTML)
                    }
                }
                if (path.startsWith("/category")) {
                    categoryRequests.incrementAndGet()
                    return if (tagsFirst.compareAndSet(true, false)) {
                        tagsStarted.complete(Unit)
                        htmlResponse(TAGS_HTML).setBodyDelay(300, TimeUnit.MILLISECONDS)
                    } else {
                        htmlResponse(TAGS_HTML)
                    }
                }
                return htmlResponse(TAGS_HTML)
            }
        }
        val staleSource = newSource()

        val pendingDetail = async(Dispatchers.Default) { staleSource.detail("42") }
        withTimeout(5_000L) { detailStarted.await() }
        staleSource.clearTransientCache()
        assertEquals("星海", pendingDetail.await().title)
        assertEquals("星海", staleSource.detail("42").title)
        assertEquals(2, detailRequests.get())

        val pendingTags = async(Dispatchers.Default) { staleSource.tags() }
        withTimeout(5_000L) { tagsStarted.await() }
        staleSource.clearTransientCache()
        assertEquals(2, pendingTags.await().size)
        val freshTags = staleSource.tags()
        assertEquals(2, freshTags.size)
        assertEquals(2, categoryRequests.get())
    }

    @Test
    fun `concurrent detail requests share a single fetch`(): Unit = runBlocking {
        server.enqueue(htmlResponse(DETAIL_HTML))
        coroutineScope {
            val detail = async { source.detail("42") }
            val chapters = async { source.chapters("42", 0, 10) }
            assertEquals("星海", detail.await().title)
            assertEquals(2, chapters.await().items.size)
        }
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `cancelling in-flight request is prompt`(): Unit = runBlocking {
        val started = CompletableDeferred<Unit>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                started.complete(Unit)
                return htmlResponse(CARDS_HTML).setBodyDelay(2, TimeUnit.SECONDS)
            }
        }
        val job = async(Dispatchers.Default) {
            source.search(SearchFilters(query = "半夜"), 20, 0)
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
        server.enqueue(htmlResponse(CARDS_HTML))
        server.enqueue(htmlResponse(CARDS_HTML))

        limitedSource.search(SearchFilters(query = "a"), 20, 0)
        val startedAt = System.nanoTime()
        limitedSource.search(SearchFilters(query = "b"), 20, 0)
        val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000L

        assertTrue("expected rate limiter wait, took ${elapsedMs}ms", elapsedMs >= 100L)
        assertEquals(2, server.requestCount)
    }

    private fun cardsHtml(ids: List<Int>): String = ids.joinToString("\n") { id ->
        """
        <div class="comic-item">
          <a href="/comic_$id.html" class="comic-cover"><img src="/cover/$id.jpg"></a>
          <h3><a href="/comic_$id.html" title="作品$id">作品$id</a></h3>
        </div>
        """.trimIndent()
    }

    private companion object {
        val CARDS_HTML = """
            <div class="comic-item">
              <a href="/comic_42.html" class="comic-cover"><img src="/cover.jpg"></a>
              <h3><a href="/comic_42.html" title="星海">星海</a></h3>
            </div>
        """.trimIndent()

        val DETAIL_HTML = """
            <div class="comic-main-info">
              <h1>星海</h1>
              <div class="comic-tags"><span class="tag">奇幻</span><span class="tag">连载中</span></div>
              <div class="chapter-list">
                <div class="chapter-item"><a href="/chapter_42_100.html" title="1 启程">1 启程</a></div>
                <div class="chapter-item"><a href="/chapter_42_101.html" title="第2话 夜航">第2话 夜航</a></div>
              </div>
            </div>
        """.trimIndent()

        val DETAIL_WITH_RELATIVE_COVER_HTML = """
            <div class="comic-cover-large"><img src="data:image/gif;base64,AAAA" data-src="/cover/42.webp"></div>
            <div class="comic-main-info">
              <h1>星海</h1>
              <div class="comic-tags"><span class="tag">奇幻</span><span class="tag">连载中</span></div>
              <div class="chapter-list">
                <div class="chapter-item"><a href="/chapter_42_100.html" title="1 启程">1 启程</a></div>
              </div>
            </div>
        """.trimIndent()

        val PAGES_HTML = """
            <div class="comic-content">
              <img src="https://manhua.5um.net/a/1.webp" class="comic-image">
              <img data-src="https://manhua.5um.net/a/2.webp" class="comic-image">
            </div>
        """.trimIndent()

        val RELATIVE_PAGES_HTML = """
            <div class="comic-content">
              <img src="/static/loading.gif" data-src="/chapter/1.webp" class="comic-image">
              <img src="data:image/gif;base64,AAAA" data-original="/chapter/2.webp" class="comic-image">
            </div>
        """.trimIndent()

        val TAGS_HTML = """
            <div>
              <a href="/category/tags/1">奇幻</a>
              <a href="/category/tags/2">冒险</a>
            </div>
        """.trimIndent()
    }
}
