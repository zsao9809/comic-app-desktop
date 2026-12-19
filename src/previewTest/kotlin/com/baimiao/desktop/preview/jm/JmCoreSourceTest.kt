package com.baimiao.desktop.preview.jm

import com.baimiao.desktop.core.model.MangaSort
import com.baimiao.desktop.core.model.SearchFilters
import com.baimiao.desktop.core.model.SourceEndpointKind
import com.baimiao.desktop.core.model.SourceException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withTimeout
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class JmCoreSourceTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var source: JmcomicSource
    private lateinit var domains: JmDomainManager
    private val albumRequests = AtomicInteger(0)
    private val dispatchedPaths = CopyOnWriteArrayList<String>()
    private val albumIds = CopyOnWriteArrayList<String>()
    private val lastUrl = AtomicReference("")

    @Before
    fun setUp() {
        albumRequests.set(0)
        dispatchedPaths.clear()
        albumIds.clear()
        lastUrl.set("")
        server = MockWebServer()
        server.dispatcher = defaultDispatcher()
        server.start()
        val stateFile = tempFolder.root.toPath().resolve("jm-source-domains.json")
        domains = JmDomainManager(
            storageFile = stateFile,
            clock = { System.currentTimeMillis() },
            discoveryClient = OkHttpClient(),
        )
        val api = JmApi(
            client = OkHttpClient.Builder()
                .retryOnConnectionFailure(false)
                .callTimeout(5, TimeUnit.SECONDS)
                .build(),
            domains = domains,
            backgroundScope = null,
            apiLimiter = JmRateLimiter(100),
            apiConcurrency = Semaphore(10),
            clock = { System.currentTimeMillis() },
            urlFor = { _, path -> server.url(path).toString() },
        )
        source = JmcomicSource(api = api, domains = domains)
    }

    @After
    fun tearDown() {
        runCatching { server.shutdown() }
    }

    private fun defaultDispatcher(): Dispatcher = object : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse {
            val path = request.requestUrl?.encodedPath ?: return MockResponse().setResponseCode(404)
            dispatchedPaths.add(path)
            return when (path) {
                "/setting" -> jsonResponse("""{"code":200,"data":{}}""")
                "/album" -> {
                    albumRequests.incrementAndGet()
                    albumIds.add(request.requestUrl?.queryParameter("id").orEmpty())
                    jsonResponse(ALBUM_JSON)
                }
                "/categories/filter" -> jsonResponse(CATEGORY_JSON)
                "/search" -> jsonResponse(SEARCH_JSON)
                "/chapter" -> jsonResponse(CHAPTER_JSON)
                "/chapter_view_template" -> MockResponse()
                    .setResponseCode(200)
                    .setHeader("Content-Type", "text/javascript")
                    .setBody("var scramble_id = 220980;")
                else -> MockResponse().setResponseCode(404)
            }
        }
    }

    @Test
    fun `capabilities and identity describe preview adult source and tags`() {
        assertEquals("jmcomic", source.id)
        assertEquals("JMComic", source.name)
        assertTrue(source.description.contains("仅预览构建"))
        assertTrue(source.description.contains("非官方"))
        assertTrue(source.description.contains("成人内容"))
        assertTrue(source.description.contains("仅个人调试"))
        assertTrue(source.websiteUrl.isNotBlank())
        assertTrue(source.isPreviewOnly)
        assertTrue(source.isAdultContent)
        assertTrue(source.requiresAgeConfirmation)
        assertTrue(source.supportsNetworkReset)

        val caps = source.capabilities
        assertTrue(caps.supportsLatest)
        assertTrue(caps.supportsSort)
        assertEquals(listOf(MangaSort.POPULAR, MangaSort.LATEST), caps.supportedSorts)
        assertFalse(caps.supportsStatusFilter)
        assertTrue(caps.supportsStatusWithQuery)
        assertTrue(caps.supportsTagFilter)
        assertFalse(caps.supportsTagWithQuery)
        assertFalse(caps.supportsMultiTagFilter)
        assertFalse(caps.supportsDataSaver)
        assertFalse(caps.supportsAuthorSearch)
        assertTrue(caps.supportsTagSearch)
        assertFalse(caps.supportsDownload)
        assertEquals(MangaSort.POPULAR, caps.defaultSort)
        assertTrue(caps.searchHint.contains("预览") && caps.searchHint.contains("成人"))
        assertTrue(caps.sourceNote.contains("预览") && caps.sourceNote.contains("成人"))

        val tags = runBlocking { source.tags() }
        val expected = JmConstants.CATEGORIES.drop(1)
        assertEquals(expected.size, tags.size)
        assertEquals(expected.first().first, tags.first().id)
        assertEquals(expected.first().second, tags.first().name)
        assertTrue(tags.all { it.group == "题材" })
        assertEquals(0, dispatchedPaths.size)

        domains.registerApiDomain("https://api-extra.example.com/")
        domains.registerImageDomain("https://img-extra.example.com/")
        domains.markImageSuccess("img-extra.example.com", 25)
        domains.markImageFailure(JmConstants.IMAGE_DOMAINS[0])
        assertTrue(source.resetNetworkState())
        assertEquals(JmConstants.IMAGE_DOMAINS, domains.imageCandidates())
        assertEquals(JmConstants.IMAGE_DOMAINS, domains.orderedImageHosts())
        assertEquals(JmConstants.IMAGE_DOMAINS.first(), domains.nextImageHost())
        assertTrue("api-extra.example.com" in domains.apiCandidates())
    }

    @Test
    fun `diagnosticEndpoints expose api backup domain and image hosts without network`() {
        val client = OkHttpClient.Builder()
            .addInterceptor { throw AssertionError("diagnosticEndpoints must not touch the network") }
            .build()
        val endpointDomains = JmDomainManager(
            storageFile = tempFolder.root.toPath().resolve("jm-endpoints.json"),
            clock = { System.currentTimeMillis() },
            discoveryClient = client,
        )
        endpointDomains.registerApiDomain("api-primary.example")
        endpointDomains.registerImageDomain("img-primary.example")
        val endpointSource = JmcomicSource(
            api = JmApi(client = client, domains = endpointDomains, backgroundScope = null),
            domains = endpointDomains,
        )

        val endpoints = endpointSource.diagnosticEndpoints()

        assertEquals(endpoints.size, endpoints.map { it.id }.toSet().size)
        assertTrue(endpoints.all { it.id.isNotBlank() })

        val apiCandidates = endpointDomains.apiCandidates()
        val apiEndpoints = endpoints.filter {
            it.kind == SourceEndpointKind.API || it.kind == SourceEndpointKind.BACKUP
        }
        assertEquals(apiCandidates.size, apiEndpoints.size)
        assertEquals(SourceEndpointKind.API, apiEndpoints.first().kind)
        assertEquals("https://api-primary.example/setting", apiEndpoints.first().url)
        assertTrue(apiEndpoints.drop(1).all { it.kind == SourceEndpointKind.BACKUP })
        assertEquals(
            apiCandidates.drop(1).map { "https://$it/setting" },
            apiEndpoints.drop(1).map { it.url },
        )
        apiEndpoints.forEach { endpoint ->
            val headers = endpoint.headers
            assertEquals(JmConstants.USER_AGENT, headers["user-agent"])
            assertEquals("*/*", headers["accept"])
            val token = headers.getValue("token")
            val tokenParam = headers.getValue("tokenparam")
            val timestamp = tokenParam.substringBefore(',')
            assertTrue(timestamp.toLongOrNull() != null)
            assertEquals("$timestamp,${JmConstants.APP_VERSION}", tokenParam)
            assertEquals(JmCrypto.md5Hex(timestamp + JmConstants.TOKEN_SECRET), token)
        }

        val domainEndpoints = endpoints.filter { it.kind == SourceEndpointKind.DOMAIN }
        assertEquals(JmConstants.DOMAIN_SERVER_URLS, domainEndpoints.map { it.url })

        val imageEndpoints = endpoints.filter { it.kind == SourceEndpointKind.IMAGE }
        assertEquals(
            endpointDomains.imageCandidates().map { "https://$it/" },
            imageEndpoints.map { it.url },
        )
        assertEquals("https://img-primary.example/", imageEndpoints.first().url)
        imageEndpoints.forEach { endpoint ->
            val headers = endpoint.headers
            assertEquals(JmConstants.USER_AGENT, headers["user-agent"])
            assertEquals(JmConstants.X_REQUESTED_WITH, headers["x-requested-with"])
            assertEquals(JmConstants.DEFAULT_REFERER, headers["referer"])
            assertEquals("image/*,*/*;q=0.8", headers["accept"])
        }
    }

    @Test
    fun `concurrent detail and chapters share one album request`() = runBlocking {
        val (comic, chapters) = coroutineScope {
            val comicDeferred = async { source.detail("1493891") }
            val chaptersDeferred = async {
                source.chapters(mangaId = "1493891", offset = 0, limit = 100)
            }
            comicDeferred.await() to chaptersDeferred.await()
        }

        assertEquals("1493891", comic.id)
        assertEquals("作品名", comic.title)
        val cover = JmImageUrl.parse(comic.coverUrl ?: error("missing cover")) ?: error("bad cover url")
        assertEquals("/media/albums/1493891_3x4.jpg", cover.path)
        assertEquals(0, cover.stripCount)
        assertEquals(1_493_891L, cover.photoId)

        assertEquals(1, chapters.items.size)
        assertEquals("1493891", chapters.items.first().id)
        assertEquals("1", chapters.items.first().number)
        assertEquals(0, chapters.items.first().pageCount)
        assertTrue(chapters.items.first().isReadable)
        assertEquals(1, chapters.total)
        assertFalse(chapters.hasMore)

        assertEquals(1, albumRequests.get())
        assertEquals(1, dispatchedPaths.count { it == "/album" })
        assertEquals(1, dispatchedPaths.count { it == "/setting" })

        // A chapter id detail response points at its parent album through series_id.
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.requestUrl?.encodedPath ?: return MockResponse().setResponseCode(404)
                return when (path) {
                    "/setting" -> jsonResponse("""{"code":200,"data":{}}""")
                    "/album" -> {
                        val id = request.requestUrl?.queryParameter("id").orEmpty()
                        albumIds.add(id)
                        when (id) {
                            "chapter-77" -> jsonResponse(
                                """{"code":200,"data":{"id":"chapter-77","name":"章节请求","series_id":"1493891"}}""",
                            )
                            "1493891" -> jsonResponse(ALBUM_JSON)
                            else -> MockResponse().setResponseCode(404)
                        }
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        source.clearTransientCache()
        albumIds.clear()

        val redirected = source.detail("chapter-77")

        assertEquals("1493891", redirected.id)
        assertEquals("作品名", redirected.title)
        assertEquals(listOf("chapter-77", "1493891"), albumIds.toList())
        val missing = runCatching { source.detail("missing") }.exceptionOrNull()
        assertTrue(missing is SourceException.NotFound)
    }

    @Test
    fun `pages loads chapter and scramble concurrently and returns jmimg urls`() = runBlocking {
        val pages = source.pages(chapterId = "350234", dataSaver = false)

        assertEquals(1, pages.size)
        val page = pages.first()
        assertEquals(1, page.index)
        val image = JmImageUrl.parse(page.imageUrl) ?: error("bad page url: ${page.imageUrl}")
        assertEquals("/media/photos/350234/00001.webp", image.path)
        assertEquals(350_234L, image.photoId)
        assertEquals("00001.webp", image.fileName)
        assertEquals(2, image.stripCount)

        val paths = dispatchedPaths.toList()
        assertEquals(1, paths.count { it == "/setting" })
        assertEquals(1, paths.count { it == "/chapter" })
        assertEquals(1, paths.count { it == "/chapter_view_template" })
        assertEquals(0, paths.count { it == "/album" })
    }

    @Test
    fun `clearTransientCache clears list and album caches`() = runBlocking {
        source.popular(limit = 1, offset = 0)
        source.popular(limit = 1, offset = 0)
        assertEquals(1, dispatchedPaths.count { it == "/categories/filter" })

        source.detail("1493891")
        source.detail("1493891")
        assertEquals(1, albumRequests.get())

        source.clearTransientCache()

        source.popular(limit = 1, offset = 0)
        assertEquals(2, dispatchedPaths.count { it == "/categories/filter" })

        source.detail("1493891")
        assertEquals(2, albumRequests.get())
    }

    @Test
    fun `clearTransientCache prevents stale in-flight album from being cached`() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val albumCalls = AtomicInteger(0)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.requestUrl?.encodedPath ?: return MockResponse().setResponseCode(404)
                dispatchedPaths.add(path)
                return when (path) {
                    "/setting" -> jsonResponse("""{"code":200,"data":{}}""")
                    "/album" -> {
                        val call = albumCalls.incrementAndGet()
                        if (call == 1) {
                            started.complete(Unit)
                            jsonResponse(ALBUM_JSON).setBodyDelay(500, TimeUnit.MILLISECONDS)
                        } else {
                            jsonResponse(ALBUM_JSON)
                        }
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val first = async(Dispatchers.Default) { source.detail("1493891") }
        withTimeout(5_000L) { started.await() }
        source.clearTransientCache()
        assertEquals("1493891", first.await().id)

        source.detail("1493891")
        assertEquals(2, albumCalls.get())
    }

    @Test
    fun `category latest popular and search requests use expected orders and offsets`() = runBlocking {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.requestUrl?.encodedPath ?: return MockResponse().setResponseCode(404)
                dispatchedPaths.add(path)
                lastUrl.set(request.requestUrl.toString())
                return when (path) {
                    "/setting" -> jsonResponse("""{"code":200,"data":{}}""")
                    "/categories/filter" -> jsonResponse(CATEGORY_JSON)
                    "/search" -> jsonResponse(SEARCH_JSON)
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val popularFirst = source.popular(limit = 1, offset = 0)
        assertEquals(1, popularFirst.items.size)
        assertEquals("100", popularFirst.items.first().id)
        assertEquals("分类作品", popularFirst.items.first().title)
        assertTrue(popularFirst.hasMore)
        assertEquals(2, popularFirst.total)
        var url = lastUrl.get().toHttpUrl()
        assertEquals("/categories/filter", url.encodedPath)
        assertEquals("0", url.queryParameter("c"))
        assertEquals(JmConstants.ORDER_MONTH, url.queryParameter("o"))
        assertEquals("1", url.queryParameter("page"))

        if (JmConstants.API_PAGE_SIZE > 1) {
            val categoryRequests = dispatchedPaths.count { it == "/categories/filter" }
            val popularSecond = source.popular(limit = 1, offset = 1)
            assertEquals(listOf("101"), popularSecond.items.map { it.id })
            assertFalse(popularSecond.hasMore)
            assertEquals(2, popularSecond.total)
            assertEquals(categoryRequests, dispatchedPaths.count { it == "/categories/filter" })
        }

        val latest = source.latest(limit = 1, offset = 0)
        assertEquals("100", latest.items.first().id)
        url = lastUrl.get().toHttpUrl()
        assertEquals("/categories/filter", url.encodedPath)
        assertEquals("0", url.queryParameter("c"))
        assertEquals(JmConstants.ORDER_LATEST, url.queryParameter("o"))

        val searched = source.search(
            SearchFilters(query = "keyword", sort = MangaSort.RELEVANCE),
            limit = 1,
            offset = 0,
        )
        assertEquals("200", searched.items.first().id)
        url = lastUrl.get().toHttpUrl()
        assertEquals("/search", url.encodedPath)
        assertEquals("keyword", url.queryParameter("search_query"))
        assertEquals("1", url.queryParameter("page"))
        assertEquals("0", url.queryParameter("main_tag"))
        assertEquals(JmConstants.ORDER_LATEST, url.queryParameter("o"))

        val byTag = source.search(
            SearchFilters(query = "ignored", tagIds = setOf("doujin"), sort = MangaSort.POPULAR),
            limit = 1,
            offset = 0,
        )
        assertEquals("100", byTag.items.first().id)
        url = lastUrl.get().toHttpUrl()
        assertEquals("/categories/filter", url.encodedPath)
        assertEquals("doujin", url.queryParameter("c"))
        assertEquals(JmConstants.ORDER_POPULAR, url.queryParameter("o"))

        source.clearTransientCache()
        source.search(SearchFilters(), limit = 1, offset = 0)
        url = lastUrl.get().toHttpUrl()
        assertEquals("/categories/filter", url.encodedPath)
        assertEquals(JmConstants.ORDER_LATEST, url.queryParameter("o"))
    }

    @Test
    fun `search resolves redirect aid and pasted album links`() = runBlocking {
        val searchCalls = AtomicInteger(0)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.requestUrl?.encodedPath ?: return MockResponse().setResponseCode(404)
                dispatchedPaths.add(path)
                lastUrl.set(request.requestUrl.toString())
                return when (path) {
                    "/setting" -> jsonResponse("""{"code":200,"data":{}}""")
                    "/search" -> {
                        searchCalls.incrementAndGet()
                        jsonResponse("""{"code":200,"data":{"total":1,"redirect_aid":"350234","content":[]}}""")
                    }
                    "/album" -> {
                        val id = request.requestUrl?.queryParameter("id").orEmpty()
                        albumIds.add(id)
                        when (id) {
                            "350234" -> jsonResponse("""{"code":200,"data":{"id":"350234","name":"重定向作品","series_id":"0"}}""")
                            "1493891" -> jsonResponse(ALBUM_JSON)
                            else -> MockResponse().setResponseCode(404)
                        }
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val redirectPage = source.search(SearchFilters(query = "350234"), limit = 10, offset = 0)
        assertEquals(1, redirectPage.items.size)
        assertEquals("350234", redirectPage.items.first().id)
        assertFalse(redirectPage.hasMore)
        assertEquals(1, searchCalls.get())

        val linkPage = source.search(
            SearchFilters(query = "https://18comic.vip/album/1493891/"),
            limit = 10,
            offset = 0,
        )
        assertEquals(1, linkPage.items.size)
        assertEquals("1493891", linkPage.items.first().id)
        assertEquals(1, searchCalls.get())
        assertEquals(listOf("350234", "1493891"), albumIds.toList())
    }

    private fun jsonResponse(body: String): MockResponse = MockResponse()
        .setResponseCode(200)
        .setHeader("Content-Type", "application/json")
        .setBody(body)

    private companion object {
        val ALBUM_JSON = """
            {"code":200,"data":{"id":"1493891","name":"作品名","series_id":"1493891",
            "total_photos":"2","series":[{"id":"1493891","sort":"1","name":""}]}}
        """.trimIndent()

        val CHAPTER_JSON = """
            {"code":200,"data":{"images":["00001.webp"],"series_id":"1493891"}}
        """.trimIndent()

        val CATEGORY_JSON = """
            {"code":200,"data":{"content":[
            {"id":"100","name":"分类作品","author":"作者","category":{"id":"doujin","title":"同人"}},
            {"id":"101","name":"分类作品二","author":"作者二"}],"total":2}}
        """.trimIndent()

        val SEARCH_JSON = """
            {"code":200,"data":{"content":[{"id":"200","name":"搜索作品"}],"total":1}}
        """.trimIndent()
    }
}
