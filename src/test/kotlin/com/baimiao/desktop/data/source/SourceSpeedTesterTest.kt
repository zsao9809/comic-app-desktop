package com.baimiao.desktop.data.source

import com.baimiao.desktop.core.model.EndpointProbeState
import com.baimiao.desktop.core.model.SourceEndpointKind
import com.baimiao.desktop.core.model.SourceEndpointProbe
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

class SourceSpeedTesterTest {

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

    private fun tester(
        timeoutMs: Long = 2_000L,
        nanoClock: () -> Long = System::nanoTime,
    ) = SourceSpeedTester(
        client = defaultSourceHttpClient(),
        nanoClock = nanoClock,
        probeTimeoutMs = timeoutMs,
    )

    private fun endpoint(
        path: String = "/probe",
        url: String = server.url(path).toString(),
        headers: Map<String, String> = emptyMap(),
    ) = SourceEndpointProbe(
        id = "test-endpoint",
        name = "测试端点",
        url = url,
        kind = SourceEndpointKind.API,
        headers = headers,
    )

    private fun reachable(state: EndpointProbeState): EndpointProbeState.Reachable {
        assertTrue("Expected Reachable, got $state", state is EndpointProbeState.Reachable)
        return state as EndpointProbeState.Reachable
    }

    private fun failed(state: EndpointProbeState): EndpointProbeState.Failed {
        assertTrue("Expected Failed, got $state", state is EndpointProbeState.Failed)
        return state as EndpointProbeState.Failed
    }

    @Test
    fun `200 returns reachable with non negative latency`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))
        val state = reachable(tester().probe(endpoint()))
        assertEquals(200, state.statusCode)
        assertTrue(state.latencyMs >= 0L)
    }

    @Test
    fun `500 still returns reachable with status code`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(500).setBody("boom"))
        val state = reachable(tester().probe(endpoint()))
        assertEquals(500, state.statusCode)
        assertTrue(state.latencyMs >= 0L)
    }

    @Test
    fun `404 still returns reachable with status code`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(404).setBody("missing"))
        val state = reachable(tester().probe(endpoint()))
        assertEquals(404, state.statusCode)
    }

    @Test
    fun `sends endpoint headers and default user agent`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200))
        tester().probe(
            endpoint(
                headers = mapOf(
                    "X-Custom-Token" to "abc123",
                    "Accept-Language" to "zh-CN,zh;q=0.9",
                ),
            ),
        )
        val request = server.takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/probe", request.path)
        assertEquals("abc123", request.getHeader("X-Custom-Token"))
        assertEquals("zh-CN,zh;q=0.9", request.getHeader("Accept-Language"))
        assertEquals(DEFAULT_USER_AGENT, request.getHeader("User-Agent"))
        assertTrue(request.getHeader("Cache-Control")?.contains("no-cache") == true)
    }

    @Test
    fun `returns after headers without waiting for a slow body`() = runBlocking {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBodyDelay(2, TimeUnit.SECONDS)
                .setBody("slow body"),
        )
        val state = withTimeout(1_000L) { tester().probe(endpoint()) }
        assertEquals(200, reachable(state).statusCode)
    }

    @Test
    fun `no response times out and maps to timeout failure`() = runBlocking {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        val state = withTimeout(5_000L) {
            tester(timeoutMs = 200L).probe(endpoint())
        }
        assertEquals("超时", failed(state).reason)
    }

    @Test
    fun `invalid url maps to probe failure`() = runBlocking {
        val state = tester(timeoutMs = 500L).probe(endpoint(path = "/", url = "://not-a-valid-url"))
        assertEquals("探测失败", failed(state).reason)
    }

    @Test
    fun `cancellation is prompt`() = runBlocking {
        server.enqueue(MockResponse().setHeadersDelay(2, TimeUnit.SECONDS).setBody("late"))
        var result: EndpointProbeState? = null
        val job = launch {
            result = tester(timeoutMs = 8_000L).probe(endpoint())
        }
        delay(100L)
        val startedAt = System.nanoTime()
        job.cancelAndJoin()
        val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000L
        assertTrue("取消耗时 ${elapsedMs}ms", elapsedMs < 1_000L)
        assertTrue(job.isCancelled)
        assertNull(result)
    }

    @Test
    fun `latency is computed from injected nano clock`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200))
        var calls = 0
        val clock = {
            if (calls++ == 0) 1_000_000_000L else 1_250_000_000L
        }
        val state = reachable(tester(nanoClock = clock).probe(endpoint()))
        assertEquals(250L, state.latencyMs)
        assertEquals(200, state.statusCode)
    }

    @Test
    fun `negative elapsed nano clock clamps latency to zero`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200))
        var calls = 0
        val clock = {
            if (calls++ == 0) 5_000_000_000L else 4_000_000_000L
        }
        val state = reachable(tester(nanoClock = clock).probe(endpoint()))
        assertEquals(0L, state.latencyMs)
    }
}
