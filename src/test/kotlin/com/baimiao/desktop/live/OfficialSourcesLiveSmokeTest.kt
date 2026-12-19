package com.baimiao.desktop.live

import com.baimiao.desktop.core.AppInfo
import com.baimiao.desktop.data.source.DongmanSource
import com.baimiao.desktop.data.source.MangaDexSource
import com.baimiao.desktop.data.source.SourceRateLimiter
import com.baimiao.desktop.data.source.defaultSourceHttpClient
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/**
 * Optional live smoke test against the real official sources. It is skipped in normal CI and only
 * runs when BAIMIAO_LIVE_SMOKE=1 (see .github/workflows/live-smoke.yml). No credentials/cookies.
 */
class OfficialSourcesLiveSmokeTest {
    @Before
    fun requireOptIn() {
        assumeTrue("Set BAIMIAO_LIVE_SMOKE=1 to run live source smoke tests", System.getenv("BAIMIAO_LIVE_SMOKE") == "1")
    }

    @Test(timeout = 120_000)
    fun dongmanPublicFlow() {
        runBlocking {
            withTimeout(90_000) {
                val http = defaultSourceHttpClient("Baimiao-LiveSmoke/${AppInfo.version}")
                val source = DongmanSource(http = http)
                val popular = source.popular(limit = 5, offset = 0)
                assertTrue("Dongman popular returned no items", popular.items.isNotEmpty())
                val latest = source.latest(limit = 3, offset = 0)
                assertTrue("Dongman latest returned no items", latest.items.isNotEmpty())

                var foundPages: List<String>? = null
                for (comic in popular.items.take(3)) {
                    val chapter = runCatching { source.chapters(comic.id, 0, 5).items.firstOrNull { it.isReadable } }.getOrNull()
                        ?: continue
                    val pages = runCatching { source.pages(chapter.id, false) }.getOrNull().orEmpty().map { it.imageUrl }
                    if (pages.isNotEmpty()) {
                        foundPages = pages
                        break
                    }
                }
                assertNotNull("Dongman: no readable chapter/page found in first 3 popular comics", foundPages)
                assertImageReachable(http, foundPages!!.first())
            }
        }
    }

    @Test(timeout = 120_000)
    fun mangadexPublicFlow() {
        runBlocking {
            withTimeout(90_000) {
                val http = defaultSourceHttpClient("Baimiao-LiveSmoke/${AppInfo.version}")
                val source = MangaDexSource(
                    http = http,
                    rateLimiter = SourceRateLimiter(maxRequests = 3, windowMillis = 1_000L),
                )
                val popular = source.popular(limit = 5, offset = 0)
                assertTrue("MangaDex popular returned no items", popular.items.isNotEmpty())
                val tags = source.tags()
                assertTrue("MangaDex tags returned no items", tags.isNotEmpty())

                var foundPages: List<String>? = null
                for (comic in popular.items.take(4)) {
                    val chapter = runCatching {
                        source.chapters(comic.id, 0, 20).items.firstOrNull { it.isReadable && it.pageCount > 0 }
                    }.getOrNull() ?: continue
                    val pages = runCatching { source.pages(chapter.id, false) }.getOrNull().orEmpty().map { it.imageUrl }
                    if (pages.isNotEmpty()) {
                        foundPages = pages
                        break
                    }
                }
                assertNotNull("MangaDex: no readable chapter/page found in first 4 popular comics", foundPages)
                assertImageReachable(http, foundPages!!.first())
            }
        }
    }

    private fun assertImageReachable(client: OkHttpClient, url: String) {
        val request = Request.Builder().url(url).header("User-Agent", "Baimiao-LiveSmoke/${AppInfo.version}").build()
        client.newCall(request).execute().use { response ->
            assertTrue("image request failed HTTP ${response.code} for $url", response.isSuccessful)
            val bytes = response.body?.byteStream()?.use { it.readNBytes(4096) } ?: ByteArray(0)
            assertTrue("image body was empty for $url", bytes.isNotEmpty())
        }
    }
}
