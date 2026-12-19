package com.baimiao.desktop.data.source

import com.baimiao.desktop.core.model.MangaSort
import com.baimiao.desktop.core.model.PublicationStatus
import com.baimiao.desktop.core.model.SearchFilters
import com.baimiao.desktop.core.model.SourceException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.decodeFromString
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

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
}
