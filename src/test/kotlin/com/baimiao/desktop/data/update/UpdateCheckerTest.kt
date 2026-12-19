package com.baimiao.desktop.data.update

import com.baimiao.desktop.data.source.DEFAULT_USER_AGENT
import com.baimiao.desktop.data.source.defaultSourceHttpClient
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class UpdateCheckerTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun checker(repository: String = "zsao9809/comic-app-desktop") = UpdateChecker(
        httpClient = defaultSourceHttpClient(),
        repository = repository,
        apiBaseUrl = server.url("/").toString().trimEnd('/'),
    )

    private fun available(result: UpdateCheckResult): UpdateCheckResult.UpdateAvailable {
        assertTrue("Expected UpdateAvailable, got $result", result is UpdateCheckResult.UpdateAvailable)
        return result as UpdateCheckResult.UpdateAvailable
    }

    private fun failed(result: UpdateCheckResult): UpdateCheckResult.Failed {
        assertTrue("Expected Failed, got $result", result is UpdateCheckResult.Failed)
        return result as UpdateCheckResult.Failed
    }

    @Test
    fun newerReleaseReturnsUpdateAvailableAndSendsExpectedRequest() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200)
                .addHeader("Content-Type", "application/json")
                .setBody(
                    """
                    {
                      "tag_name": "v9.9.9",
                      "html_url": "https://github.com/zsao9809/comic-app-desktop/releases/tag/v9.9.9",
                      "body": "修复若干问题",
                      "unknown_field": "ignored"
                    }
                    """.trimIndent(),
                ),
        )
        val update = available(checker().check("0.2.0"))
        assertEquals(
            UpdateCheckResult.UpdateAvailable(
                currentVersion = "0.2.0",
                latestVersion = "9.9.9",
                latestTag = "v9.9.9",
                releaseUrl = "https://github.com/zsao9809/comic-app-desktop/releases/tag/v9.9.9",
                notes = "修复若干问题",
            ),
            update,
        )

        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/repos/zsao9809/comic-app-desktop/releases/latest", request.path)
        assertEquals("application/vnd.github+json", request.getHeader("Accept"))
        assertEquals("2022-11-28", request.getHeader("X-GitHub-Api-Version"))
        assertEquals(DEFAULT_USER_AGENT, request.getHeader("User-Agent"))
    }

    @Test
    fun sameOrOlderReleaseIsUpToDate() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""{"tag_name":"v0.2.0","html_url":"https://example.com/release","body":""}"""),
        )
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""{"tag_name":"v0.1.9","html_url":"https://example.com/release"}"""),
        )
        assertEquals(
            UpdateCheckResult.UpToDate("0.2.0", "0.2.0"),
            checker().check("0.2.0"),
        )
        assertEquals(
            UpdateCheckResult.UpToDate("0.2.0", "0.1.9"),
            checker().check("0.2.0"),
        )
        assertEquals(2, server.requestCount)
    }

    @Test
    fun previewCurrentVersionComparesByBaseVersion() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""{"tag_name":"v0.2.0","html_url":"https://example.com/release"}"""),
        )
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""{"tag_name":"v0.2.1","html_url":"https://example.com/release"}"""),
        )
        assertEquals(
            UpdateCheckResult.UpToDate("0.2.0-preview", "0.2.0"),
            checker().check("0.2.0-preview"),
        )
        val update = available(checker().check("0.2.0-preview"))
        assertEquals("0.2.0-preview", update.currentVersion)
        assertEquals("0.2.1", update.latestVersion)
        assertEquals("v0.2.1", update.latestTag)
    }

    @Test
    fun comparesVersionSegmentsNumericallyAndTreatsInvalidCurrentAsZero() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""{"tag_name":"v0.2.10","html_url":"https://example.com/release"}"""),
        )
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""{"tag_name":"v0.2.1","html_url":"https://example.com/release"}"""),
        )
        assertEquals("0.2.10", available(checker().check("0.2.9")).latestVersion)
        assertEquals("0.2.1", available(checker().check("0.2.0")).latestVersion)

        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""{"tag_name":"v0.0.1","html_url":"https://example.com/release"}"""),
        )
        assertEquals("0.0.1", available(checker().check("not-a-version")).latestVersion)

        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""{"tag_name":"v1.2","html_url":"https://example.com/release"}"""),
        )
        assertEquals(
            UpdateCheckResult.UpToDate("1.2.0", "1.2"),
            checker().check("1.2.0"),
        )
    }

    @Test
    fun blankHtmlUrlFallsBackToRepositoryReleaseUrlAndCustomRepositoryPath() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""{"tag_name":"v1.2.3","html_url":"","body":null}"""),
        )
        val update = available(checker(repository = "owner/repo").check("0.2.0"))
        assertEquals(
            "https://github.com/zsao9809/comic-app-desktop/releases/tag/v1.2.3",
            update.releaseUrl,
        )
        assertNull(update.notes)
        assertEquals("/repos/owner/repo/releases/latest", server.takeRequest().path)
    }

    @Test
    fun nonSuccessStatusCodesReturnFriendlyFailure() = runBlocking {
        for (code in listOf(404, 500, 429)) {
            server.enqueue(
                MockResponse().setResponseCode(code).setBody("big-secret-error-body"),
            )
            val result = checker().check("0.2.0")
            val expected = if (code == 404) {
                "未找到公开的发布信息（HTTP 404）。仓库可能为私有或尚未发布 Release，请打开发布页查看。"
            } else {
                "检查更新失败（HTTP $code），请稍后重试。"
            }
            assertEquals(UpdateCheckResult.Failed(expected), result)
            assertTrue(!result.toString().contains("big-secret-error-body"))
        }
        assertEquals(3, server.requestCount)
    }

    @Test
    fun malformedJsonReturnsParseFailure() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200).setBody("{not valid json"))
        assertEquals(
            UpdateCheckResult.Failed("检查更新失败：返回数据无法解析。"),
            checker().check("0.2.0"),
        )

        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"html_url":"https://example.com"}"""))
        assertEquals(
            UpdateCheckResult.Failed("检查更新失败：返回数据无法解析。"),
            checker().check("0.2.0"),
        )
    }

    @Test
    fun networkFailureReturnsRetryableFailure() = runBlocking {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))
        val result = withTimeout(5_000L) { checker().check("0.2.0") }
        assertEquals(
            UpdateCheckResult.Failed("检查更新失败，请检查网络后再试。"),
            failed(result),
        )
    }

    @Test
    fun cancellationIsPrompt() = runBlocking {
        server.enqueue(MockResponse().setHeadersDelay(2, TimeUnit.SECONDS).setBody("{}"))
        var result: UpdateCheckResult? = null
        val job = launch {
            result = checker().check("0.2.0")
        }
        delay(100L)
        val startedAt = System.nanoTime()
        job.cancelAndJoin()
        val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000L
        assertTrue("取消耗时 ${elapsedMs}ms", elapsedMs < 1_000L)
        assertTrue(job.isCancelled)
        assertNull(result)
    }
}
