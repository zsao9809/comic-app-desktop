package com.baimiao.desktop.data.source

import com.baimiao.desktop.core.model.SearchFilters
import com.baimiao.desktop.core.model.SourceException
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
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
import java.util.concurrent.atomic.AtomicInteger

class DongmanSourceTest {
    private lateinit var server: MockWebServer
    private lateinit var source: DongmanSource
    private var now = 1_000_000L

    private val rankingHtml = """
        <ul>
          <li data-title-no="42"><a><div class="subj"><span class="ellipsis">星海</span></div><img src="/cover-a.jpg"><span class="genre">奇幻</span></a></li>
          <li data-title-no="43"><a><div class="subj"><span class="ellipsis">纸城</span></div><img src="/b.jpg"></a></li>
        </ul>
    """.trimIndent()

    private val detailHtml = """
        <html><head>
          <meta property="og:image" content="https://cdn.example/cover.jpg">
          <meta property="og:description" content="简介">
          <meta property="com-dongman:webtoon:author" content="作者">
        </head><body>
          <h1 class="subj">星海</h1>
          <h2 class="genre">奇幻</h2>
          <a class="workEpisodeListItem" data-episodeNo="1"><span class="sub_title"><span class="ellipsis">第一话</span></span></a>
          <a class="workEpisodeListItem" data-episodeNo="2"><span class="sub_title"><span class="ellipsis">第二话</span></span></a>
        </body></html>
    """.trimIndent()

    private val viewerHtml = """
        <script>var imageList = [{"url":"https://cdn.dongmanmanhua.cn/1.jpg"},{"url":"https://cdn.dongmanmanhua.cn/2.jpg"}];</script>
    """.trimIndent()

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        val baseUrl = server.url("/").toString().trimEnd('/')
        source = DongmanSource(
            http = defaultSourceHttpClient("Baimiao-Test/1.0"),
            baseUrl = baseUrl,
            clock = { now },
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
    fun `popular reads ranking once and caches it`() = runBlocking {
        server.enqueue(MockResponse().setBody(rankingHtml).addHeader("Content-Type", "text/html"))
        val first = source.popular(limit = 1, offset = 0)
        val second = source.popular(limit = 1, offset = 1)
        assertEquals("42", first.items.single().id)
        assertTrue(first.hasMore)
        assertEquals(1, first.nextOffset)
        assertEquals(2, first.total)
        assertEquals("43", second.items.single().id)
        assertFalse(second.hasMore)
        assertEquals(1, server.requestCount)
        val request = server.takeRequest()
        assertEquals("/ranking", request.path)
        assertEquals("Baimiao-Test/1.0", request.getHeader("User-Agent"))
        assertTrue(request.getHeader("Accept-Language")!!.startsWith("zh-CN"))
    }

    @Test
    fun `latest uses daily schedule and clear cache refetches`() = runBlocking {
        server.enqueue(MockResponse().setBody(rankingHtml))
        val first = source.latest(limit = 10, offset = 0)
        assertEquals(listOf("42", "43"), first.items.map { it.id })
        assertEquals("/dailySchedule", server.takeRequest().path)
        source.clearTransientCache()
        server.enqueue(MockResponse().setBody("""<ul><li data-title-no="99"><div class="subj">新作</div></li></ul>"""))
        val second = source.latest(limit = 10, offset = 0)
        assertEquals(listOf("99"), second.items.map { it.id })
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `search posts keyword and maps paging`() = runBlocking {
        val body = """{"total":2,"titleList":[
            {"titleNo":42,"title":"星海","thumbnailMobile":"/a.jpg"},
            {"titleNo":43,"title":"纸城","thumbnailMobile":"/b.jpg"}
        ]}"""
        server.enqueue(json(body))
        val page = source.search(SearchFilters(query = "星海"), limit = 2, offset = 0)
        assertEquals(listOf("42", "43"), page.items.map { it.id })
        assertEquals(2, page.total)
        assertFalse(page.hasMore)
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/searchResult", request.path)
        val form = request.body.readUtf8()
        assertTrue(form.contains("keyword=%E6%98%9F%E6%B5%B7"))
        assertTrue(form.contains("searchType=WEBTOON"))
        assertTrue(form.contains("start=1"))
    }

    @Test
    fun `search loops pages until requested limit and keeps offset`() = runBlocking {
        server.enqueue(json("""{"total":3,"titleList":[{"titleNo":1,"title":"一"}]}"""))
        server.enqueue(json("""{"total":3,"titleList":[{"titleNo":2,"title":"二"},{"titleNo":3,"title":"三"}]}"""))
        val page = source.search(SearchFilters(query = "星"), limit = 2, offset = 0)
        assertEquals(listOf("1", "2"), page.items.map { it.id })
        assertEquals(3, page.total)
        assertTrue(page.hasMore)
        assertEquals(2, page.nextOffset)
        val first = server.takeRequest().body.readUtf8()
        val second = server.takeRequest().body.readUtf8()
        assertTrue(first.contains("start=1"))
        assertTrue(second.contains("start=2"))
    }

    @Test
    fun `blank keyword search filters statuses with consistent paging`() = runBlocking {
        // Ranking HTML decides statuses; a blank keyword search filters the ranking list in memory.
        server.enqueue(MockResponse().setBody("""<ul><li data-title-no="42"><div class="subj">星海</div><span class="ico_complete_cn"></span></li><li data-title-no="43"><div class="subj">纸城</div></li></ul>"""))
        source.clearTransientCache()
        val page = source.search(SearchFilters(query = "", statuses = setOf(com.baimiao.desktop.core.model.PublicationStatus.COMPLETED)), limit = 5, offset = 0)
        assertEquals(listOf("42"), page.items.map { it.id })
        assertFalse(page.hasMore)
        assertEquals(1, page.total)
    }

    @Test
    fun `clearTransientCache prevents stale in-flight ranking from being cached`() = runBlocking {
        val calls = AtomicInteger(0)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val n = calls.incrementAndGet()
                return if (n == 1) {
                    Thread.sleep(300)
                    MockResponse().setBody("""<ul><li data-title-no="42"><div class="subj">旧榜单</div></li></ul>""")
                } else {
                    MockResponse().setBody("""<ul><li data-title-no="99"><div class="subj">新榜单</div></li></ul>""")
                }
            }
        }
        val deferred = async { source.popular(limit = 10, offset = 0) }
        delay(80)
        source.clearTransientCache()
        val old = deferred.await()
        assertEquals(listOf("42"), old.items.map { it.id })
        val fresh = source.popular(limit = 10, offset = 0)
        assertEquals(listOf("99"), fresh.items.map { it.id })
        assertEquals(2, calls.get())
    }

    @Test
    fun `chapters use cached episode page and pages build viewer request`() = runBlocking {
        server.enqueue(MockResponse().setBody(detailHtml))
        server.enqueue(MockResponse().setBody(viewerHtml))
        val chapters = source.chapters("42", 0, 10)
        assertEquals(listOf("42:1", "42:2"), chapters.items.map { it.id })
        assertEquals(2, chapters.total)
        assertFalse(chapters.hasMore)
        val second = source.chapters("42", 1, 1)
        assertEquals(listOf("42:2"), second.items.map { it.id })
        assertFalse(second.hasMore)
        assertEquals("第 2 话", source.detail("42").latestChapter)
        assertEquals(1, server.requestCount)
        val episodeRequest = server.takeRequest()
        assertEquals("/episodeList?titleNo=42", episodeRequest.path)

        val pages = source.pages("42:2", dataSaver = false)
        assertEquals(listOf("https://cdn.dongmanmanhua.cn/1.jpg", "https://cdn.dongmanmanhua.cn/2.jpg"), pages.map { it.imageUrl })
        val viewer = server.takeRequest()
        assertEquals("/viewer?titleNo=42&episodeNo=2", viewer.path)
    }

    @Test
    fun `invalid chapter id and empty viewer map to not found`() = runBlocking {
        assertSourceError(SourceException.NotFound::class.java) { source.pages("bad-id") }
        server.enqueue(MockResponse().setBody("<html>empty</html>"))
        assertSourceError(SourceException.NotFound::class.java) { source.pages("42:1") }
        Unit
    }

    @Test
    fun `http errors and malformed payloads map to source errors`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(404).setBody("not found"))
        val notFound = assertSourceError(SourceException.NotFound::class.java) { source.popular(10, 0) }
        assertFalse(notFound.isRetryable)

        server.enqueue(MockResponse().setResponseCode(429).addHeader("Retry-After", "12").setBody("slow down"))
        val limited = assertSourceError(SourceException.RateLimited::class.java) { source.popular(10, 0) } as SourceException.RateLimited
        assertEquals(12L, limited.retryAfterSeconds)
        assertTrue(limited.isRetryable)

        server.enqueue(MockResponse().setResponseCode(503).setBody("unavailable"))
        val http = assertSourceError(SourceException.Http::class.java) { source.popular(10, 0) } as SourceException.Http
        assertEquals(503, http.code)
        assertTrue(http.isRetryable)

        server.enqueue(MockResponse().setResponseCode(200).setBody("   "))
        assertSourceError(SourceException.Parse::class.java) { source.popular(10, 0) }

        server.enqueue(json("{not-json"))
        assertSourceError(SourceException.Parse::class.java) { source.search(SearchFilters(query = "x"), 10, 0) }
        Unit
    }

    @Test
    fun `cache expires after ttl`() = runBlocking {
        server.enqueue(MockResponse().setBody(rankingHtml))
        source.popular(10, 0)
        now += 61_000L
        server.enqueue(MockResponse().setBody("""<ul><li data-title-no="77"><div class="subj">新榜单</div></li></ul>"""))
        val page = source.popular(10, 0)
        assertEquals(listOf("77"), page.items.map { it.id })
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `blank and blocked ranking pages throw parse and are not cached`() = runBlocking {
        server.enqueue(MockResponse().setBody("<html><head><title>Just a moment...</title></head><body>Checking your browser</body></html>"))
        assertSourceError(SourceException.Parse::class.java) { source.popular(10, 0) }
        server.enqueue(MockResponse().setBody("""<ul class="card_list"></ul>"""))
        assertSourceError(SourceException.Parse::class.java) { source.popular(10, 0) }
        server.enqueue(MockResponse().setBody(rankingHtml))
        val page = source.popular(10, 0)
        assertEquals(listOf("42", "43"), page.items.map { it.id })
        assertEquals(3, server.requestCount)
        Unit
    }

    @Test
    fun `deleted and generic error detail pages throw and are not cached`() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                """<html><head><title>404 - 咚漫</title></head><body><div class="error">该作品已删除</div></body></html>""",
            ),
        )
        assertSourceError(SourceException.NotFound::class.java) { source.detail("42") }
        server.enqueue(MockResponse().setBody("""<html><head><title>咚漫</title></head><body>请登录</body></html>"""))
        assertSourceError(SourceException.Parse::class.java) { source.detail("42") }
        server.enqueue(MockResponse().setBody(detailHtml))
        val comic = source.detail("42")
        assertEquals("星海", comic.title)
        assertEquals(3, server.requestCount)
        Unit
    }

    @Test
    fun `invalid numeric ids fail before network`() = runBlocking {
        assertSourceError(SourceException.NotFound::class.java) { source.detail("abc") }
        assertSourceError(SourceException.NotFound::class.java) { source.chapters("0", 0, 10) }
        assertSourceError(SourceException.NotFound::class.java) { source.pages("abc:1") }
        assertSourceError(SourceException.NotFound::class.java) { source.pages("42:abc") }
        assertSourceError(SourceException.NotFound::class.java) { source.pages("42:0") }
        assertEquals(0, server.requestCount)
        Unit
    }

    @Test
    fun `search advances by raw rows and dedupes across pages`() = runBlocking {
        server.enqueue(
            json("""{"total":5,"titleList":[{"titleNo":0,"title":"无效"},{"titleNo":1,"title":"一"}]}"""),
        )
        server.enqueue(
            json("""{"total":5,"titleList":[{"titleNo":2,"title":"二"},{"titleNo":1,"title":"一"}]}"""),
        )
        val page = source.search(SearchFilters(query = "星"), limit = 2, offset = 0)
        assertEquals(listOf("1", "2"), page.items.map { it.id })
        assertEquals(5, page.total)
        assertEquals(2, page.nextOffset)
        assertTrue(page.hasMore)
        val first = server.takeRequest().body.readUtf8()
        val second = server.takeRequest().body.readUtf8()
        assertTrue(first.contains("start=1"))
        assertTrue(second.contains("start=3"))
    }

    @Test
    fun `search stops when upstream repeats rows or has no valid rows`() = runBlocking {
        server.enqueue(json("""{"total":10,"titleList":[{"titleNo":1,"title":"一"}]}"""))
        server.enqueue(json("""{"total":10,"titleList":[{"titleNo":1,"title":"一"}]}"""))
        val repeated = source.search(SearchFilters(query = "星"), limit = 5, offset = 0)
        assertEquals(listOf("1"), repeated.items.map { it.id })
        assertEquals(10, repeated.total)
        assertFalse(repeated.hasMore)
        assertEquals(2, server.requestCount)

        server.enqueue(json("""{"total":10,"titleList":[{"titleNo":0,"title":"无效"}]}"""))
        val invalidOnly = source.search(SearchFilters(query = "星"), limit = 5, offset = 0)
        assertTrue(invalidOnly.items.isEmpty())
        assertFalse(invalidOnly.hasMore)
        assertEquals(3, server.requestCount)
        Unit
    }

    @Test
    fun `pages extract normalized viewer urls from single quotes and relative paths`() = runBlocking {
        server.enqueue(
            MockResponse().setBody(
                """<script>var imageList = [{'url':'https:\/\/cdn.dongmanmanhua.cn\/1.jpg'},{'url':'\/2.jpg'}];</script>""",
            ),
        )
        val pages = source.pages("42:2", dataSaver = false)
        assertEquals(
            listOf("https://cdn.dongmanmanhua.cn/1.jpg", "https://cdn.dongmanmanhua.cn/2.jpg"),
            pages.map { it.imageUrl },
        )
        Unit
    }

    @Test
    fun `cancelling in-flight request is prompt`() = runBlocking {
        server.enqueue(MockResponse().setBody(rankingHtml).setBodyDelay(2, java.util.concurrent.TimeUnit.SECONDS))
        val sourceForCancel = DongmanSource(defaultSourceHttpClient(), server.url("/").toString().trimEnd('/'))
        val started = System.nanoTime()
        val job = async { sourceForCancel.popular(10, 0) }
        delay(150)
        job.cancel()
        runCatching { job.await() }
        val elapsedMs = (System.nanoTime() - started) / 1_000_000
        assertTrue("Cancellation took ${elapsedMs}ms", elapsedMs < 1_500)
    }
}
