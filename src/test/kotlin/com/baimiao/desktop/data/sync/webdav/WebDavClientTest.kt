package com.baimiao.desktop.data.sync.webdav

import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.Credentials
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.tls.HeldCertificate
import okhttp3.tls.HandshakeCertificates
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.Proxy
import java.util.concurrent.TimeUnit

class WebDavClientTest {
    private lateinit var server: MockWebServer
    private lateinit var heldCertificate: HeldCertificate
    private lateinit var serverCertificates: HandshakeCertificates
    private lateinit var clientCertificates: HandshakeCertificates

    @Before
    fun setUp() {
        heldCertificate = HeldCertificate.Builder()
            .addSubjectAlternativeName("localhost")
            .addSubjectAlternativeName("127.0.0.1")
            .build()
        serverCertificates = HandshakeCertificates.Builder()
            .heldCertificate(heldCertificate)
            .build()
        clientCertificates = HandshakeCertificates.Builder()
            .addTrustedCertificate(heldCertificate.certificate)
            .build()
        server = MockWebServer()
        server.useHttps(serverCertificates.sslSocketFactory(), false)
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun tlsHttpClient(): OkHttpClient =
        OkHttpClient.Builder()
            .proxy(Proxy.NO_PROXY)
            .protocols(listOf(Protocol.HTTP_1_1))
            .sslSocketFactory(clientCertificates.sslSocketFactory(), clientCertificates.trustManager)
            // Intentionally enabled on the injected client: OkHttpWebDavClient must force it off.
            .followRedirects(true)
            .followSslRedirects(true)
            .build()

    private fun client(maxPackageBytes: Long = WebDavClient.MAX_PACKAGE_BYTES): OkHttpWebDavClient =
        OkHttpWebDavClient(
            httpClient = tlsHttpClient(),
            maxPackageBytes = maxPackageBytes,
        )

    private fun config(
        serverPath: String = "/dav/",
        username: String = "alice",
        password: String = "s3cret-密码",
        remoteDir: String = "Baimiao",
        fileName: String = "baimiao-sync.json",
    ): WebDavConfig = WebDavConfig(
        serverUrl = server.url(serverPath).toString(),
        username = username,
        password = password,
        remoteDir = remoteDir,
        fileName = fileName,
    )

    private fun takeRequest(): RecordedRequest =
        server.takeRequest(2, TimeUnit.SECONDS) ?: throw AssertionError("未收到 WebDAV 请求")

    private suspend fun webDavError(block: suspend () -> Any?): WebDavException {
        val error = runCatching { block() }.exceptionOrNull()
        assertTrue("应当抛出 WebDavException，实际：$error", error is WebDavException)
        return error as WebDavException
    }

    private fun assertBasicAuth(
        request: RecordedRequest,
        username: String = "alice",
        password: String = "s3cret-密码",
    ) {
        assertEquals(
            Credentials.basic(username, password, Charsets.UTF_8),
            request.getHeader("Authorization"),
        )
    }

    private fun assertNoSecretInMessage(message: String?, password: String = "s3cret-密码") {
        val text = message.orEmpty()
        assertFalse(text.contains(password))
        assertFalse(text.contains("Authorization"))
        assertFalse(text.contains("Basic "))
    }

    @Test(timeout = 30_000L)
    fun testConnectionSendsOptionsToNormalizedServerUrlAndSucceeds() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200).setHeader("DAV", "1, 2"))

        client().testConnection(config(serverPath = "/dav"))

        val request = takeRequest()
        assertEquals("OPTIONS", request.method)
        assertEquals("/dav/", request.path)
        assertEquals("application/json", request.getHeader("Accept"))
        assertBasicAuth(request)
        assertEquals(1, server.requestCount)
    }

    @Test(timeout = 30_000L)
    fun testConnectionFallsBackToPropfindOn405() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(405))
        server.enqueue(MockResponse().setResponseCode(207).setBody("<multistatus/>"))

        client().testConnection(config())

        val options = takeRequest()
        val propfind = takeRequest()
        assertEquals("OPTIONS", options.method)
        assertEquals("/dav/", options.path)
        assertEquals("PROPFIND", propfind.method)
        assertEquals("/dav/", propfind.path)
        assertEquals("0", propfind.getHeader("Depth"))
        assertEquals("application/json", propfind.getHeader("Accept"))
        assertBasicAuth(propfind)
        assertEquals(2, server.requestCount)
    }

    @Test(timeout = 30_000L)
    fun testConnectionFallsBackToPropfindOn501() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(501))
        server.enqueue(MockResponse().setResponseCode(200).setBody(""))

        client().testConnection(config())

        assertEquals("OPTIONS", takeRequest().method)
        assertEquals("PROPFIND", takeRequest().method)
        assertEquals(2, server.requestCount)
    }

    @Test(timeout = 30_000L)
    fun testConnectionMaps401And403WithoutFallback() = runBlocking {
        for ((code, keyword) in listOf(401 to "认证失败", 403 to "权限不足")) {
            server.enqueue(MockResponse().setResponseCode(code))
            val error = webDavError { client().testConnection(config()) }
            assertTrue("HTTP $code 应包含 $keyword：${error.message}", error.message.orEmpty().contains(keyword))
            assertNoSecretInMessage(error.message)
        }
        assertEquals("OPTIONS", takeRequest().method)
        assertEquals("OPTIONS", takeRequest().method)
        assertEquals(2, server.requestCount)
    }

    @Test(timeout = 30_000L)
    fun testConnectionMapsRedirectAndServerErrorWithoutFollowing() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(302)
                .setHeader("Location", server.url("/moved/").toString()),
        )
        val redirectError = webDavError { client().testConnection(config()) }
        assertTrue(redirectError.message.orEmpty().contains("重定向"))
        assertNoSecretInMessage(redirectError.message)

        server.enqueue(MockResponse().setResponseCode(500))
        val serverError = webDavError { client().testConnection(config()) }
        assertTrue(serverError.message.orEmpty().contains("服务端错误"))
        assertNoSecretInMessage(serverError.message)

        assertEquals("OPTIONS", takeRequest().method)
        assertEquals("OPTIONS", takeRequest().method)
        assertEquals(2, server.requestCount)
    }

    @Test(timeout = 30_000L)
    fun downloadReturnsUtf8Text() = runBlocking {
        val body = """{"format":"baimiao-sync","title":"示例 世界"}"""
        server.enqueue(MockResponse().setResponseCode(200).setBody(body))

        assertEquals(body, client().download(config()))

        val request = takeRequest()
        assertEquals("GET", request.method)
        assertEquals("/dav/Baimiao/baimiao-sync.json", request.path)
        assertEquals("application/json", request.getHeader("Accept"))
        assertBasicAuth(request)
        assertNull(request.getHeader("If-Match"))
        assertEquals(1, server.requestCount)
    }

    @Test(timeout = 30_000L)
    fun downloadReturnsNullOn404() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(404))

        assertNull(client().download(config()))

        assertEquals("GET", takeRequest().method)
        assertEquals(1, server.requestCount)
    }

    @Test(timeout = 30_000L)
    fun downloadRejectsContentLengthOverLimitBeforeReadingBody() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setHeader("Content-Length", (WebDavClient.MAX_PACKAGE_BYTES + 1L).toString()),
        )

        val error = webDavError { client().download(config()) }
        assertTrue(error.message.orEmpty().contains("过大"))
        assertEquals("GET", takeRequest().method)
        assertEquals(1, server.requestCount)
    }

    @Test(timeout = 30_000L)
    fun downloadStreamingLimitAllowsExactLimitAndRejectsOverflow() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(200).setChunkedBody("a".repeat(64), 8))
        assertEquals("a".repeat(64), client(maxPackageBytes = 64).download(config()))

        server.enqueue(MockResponse().setResponseCode(200).setChunkedBody("a".repeat(65), 8))
        val error = webDavError { client(maxPackageBytes = 64).download(config()) }
        assertTrue(error.message.orEmpty().contains("过大"))

        assertEquals("GET", takeRequest().method)
        assertEquals("GET", takeRequest().method)
        assertEquals(2, server.requestCount)
    }

    @Test(timeout = 30_000L)
    fun downloadMapsHttpErrorsAndDoesNotFollowRedirect() = runBlocking {
        val cases = listOf(
            401 to "认证失败",
            403 to "权限不足",
            500 to "服务端错误",
            302 to "重定向",
        )
        for ((code, keyword) in cases) {
            server.enqueue(
                MockResponse().setResponseCode(code)
                    .setHeader("Location", server.url("/redirected").toString()),
            )
            val error = webDavError { client().download(config()) }
            assertTrue("HTTP $code 应包含 $keyword：${error.message}", error.message.orEmpty().contains(keyword))
            assertNoSecretInMessage(error.message)
        }
        assertEquals(cases.size, server.requestCount)
        repeat(cases.size) {
            val request = takeRequest()
            assertEquals("GET", request.method)
            assertEquals("/dav/Baimiao/baimiao-sync.json", request.path)
        }
    }

    @Test(timeout = 30_000L)
    fun redirectIsNotFollowedToAnotherHostAndAuthorizationIsNotLeaked() = runBlocking {
        val other = MockWebServer()
        other.useHttps(serverCertificates.sslSocketFactory(), false)
        other.start()
        try {
            server.enqueue(
                MockResponse().setResponseCode(302)
                    .setHeader("Location", other.url("/steal").toString()),
            )
            val error = webDavError { client().download(config()) }
            assertTrue(error.message.orEmpty().contains("重定向"))
            assertNoSecretInMessage(error.message)
            assertEquals(1, server.requestCount)
            assertEquals(0, other.requestCount)
        } finally {
            other.shutdown()
        }
    }

    @Test(timeout = 30_000L)
    fun uploadCreatesDirectoriesRecursivelyThenPutsUtf8Json() = runBlocking {
        val text = """{"format":"baimiao-sync","title":"中文标题"}"""
        server.enqueue(MockResponse().setResponseCode(201))
        server.enqueue(MockResponse().setResponseCode(201))
        server.enqueue(MockResponse().setResponseCode(201))

        client().upload(
            config(remoteDir = "Sync/子 目录", fileName = "baimiao-sync.json"),
            text,
        )

        val first = takeRequest()
        val second = takeRequest()
        val third = takeRequest()
        assertEquals("MKCOL", first.method)
        assertEquals("/dav/Sync", first.path)
        assertEquals("MKCOL", second.method)
        assertEquals("/dav/Sync/%E5%AD%90%20%E7%9B%AE%E5%BD%95", second.path)
        assertEquals("PUT", third.method)
        assertEquals("/dav/Sync/%E5%AD%90%20%E7%9B%AE%E5%BD%95/baimiao-sync.json", third.path)

        for (request in listOf(first, second, third)) {
            assertEquals("application/json", request.getHeader("Accept"))
            assertBasicAuth(request)
        }
        assertEquals(0L, first.bodySize)
        assertEquals(0L, second.bodySize)
        assertEquals("application/json; charset=utf-8", third.getHeader("Content-Type"))
        assertNull(third.getHeader("If-Match"))
        assertNull(third.getHeader("If-None-Match"))
        assertNull(third.getHeader("ETag"))
        assertEquals(text, third.body.readUtf8())
        assertEquals(3, server.requestCount)
    }

    @Test(timeout = 30_000L)
    fun uploadTreats405AsDirectoryExists() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(405))
        server.enqueue(MockResponse().setResponseCode(201))
        server.enqueue(MockResponse().setResponseCode(204))

        client().upload(config(remoteDir = "Baimiao/Sub"), "{}")

        val first = takeRequest()
        val second = takeRequest()
        val third = takeRequest()
        assertEquals("MKCOL", first.method)
        assertEquals("/dav/Baimiao", first.path)
        assertEquals("MKCOL", second.method)
        assertEquals("/dav/Baimiao/Sub", second.path)
        assertEquals("PUT", third.method)
        assertEquals("/dav/Baimiao/Sub/baimiao-sync.json", third.path)
        assertEquals(3, server.requestCount)
    }

    @Test(timeout = 30_000L)
    fun uploadAcceptsPut200_201_204AndSkipsMkcolForRootDirectory() = runBlocking {
        for (code in listOf(200, 201, 204)) {
            server.enqueue(MockResponse().setResponseCode(code))
            client().upload(config(remoteDir = "", fileName = "root-sync.json"), """{"ok":true}""")

            val request = takeRequest()
            assertEquals("PUT", request.method)
            assertEquals("/dav/root-sync.json", request.path)
            assertBasicAuth(request)
        }
        assertEquals(3, server.requestCount)
    }

    @Test(timeout = 30_000L)
    fun uploadOn409CreatesParentAndRetriesCurrentDirectory() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(201)) // MKCOL /dav/A
        server.enqueue(MockResponse().setResponseCode(409)) // MKCOL /dav/A/B missing parent
        server.enqueue(MockResponse().setResponseCode(405)) // MKCOL /dav/A already exists
        server.enqueue(MockResponse().setResponseCode(201)) // MKCOL /dav/A/B retry
        server.enqueue(MockResponse().setResponseCode(201)) // PUT

        client().upload(config(remoteDir = "A/B"), "{}")

        val requests = List(5) { takeRequest() }
        assertEquals(
            listOf("MKCOL", "MKCOL", "MKCOL", "MKCOL", "PUT"),
            requests.map { it.method },
        )
        assertEquals(
            listOf(
                "/dav/A",
                "/dav/A/B",
                "/dav/A",
                "/dav/A/B",
                "/dav/A/B/baimiao-sync.json",
            ),
            requests.map { it.path },
        )
        assertEquals(5, server.requestCount)
    }

    @Test(timeout = 30_000L)
    fun uploadFailsOn409AtRootWithoutInfiniteRetry() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(409))

        val error = webDavError { client().upload(config(remoteDir = "A"), "{}") }
        assertTrue(error.message.orEmpty().contains("409"))

        val request = takeRequest()
        assertEquals("MKCOL", request.method)
        assertEquals("/dav/A", request.path)
        assertEquals(1, server.requestCount)
    }

    @Test(timeout = 30_000L)
    fun uploadMapsMkcolAndPutFailures() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(401))
        val mkcolError = webDavError { client().upload(config(remoteDir = "A"), "{}") }
        assertTrue(mkcolError.message.orEmpty().contains("认证失败"))
        assertNoSecretInMessage(mkcolError.message)
        assertEquals("MKCOL", takeRequest().method)

        val cases = listOf(
            401 to "认证失败",
            403 to "权限不足",
            404 to "找不到",
            500 to "服务端错误",
            302 to "重定向",
        )
        for ((code, keyword) in cases) {
            server.enqueue(
                MockResponse().setResponseCode(code)
                    .setHeader("Location", server.url("/moved").toString()),
            )
            val error = webDavError {
                client().upload(config(remoteDir = "", fileName = "sync.json"), "{}")
            }
            assertTrue("HTTP $code 应包含 $keyword：${error.message}", error.message.orEmpty().contains(keyword))
            assertNoSecretInMessage(error.message)
            val request = takeRequest()
            assertEquals("PUT", request.method)
            assertEquals("/dav/sync.json", request.path)
        }
        assertEquals(1 + cases.size, server.requestCount)
    }

    @Test(timeout = 30_000L)
    fun uploadRejectsOversizedTextBeforeAnyRequest() = runBlocking {
        val text = "中".repeat(22) // 66 UTF-8 bytes
        val error = webDavError { client(maxPackageBytes = 64).upload(config(), text) }
        assertTrue(error.message.orEmpty().contains("过大"))
        assertEquals(0, server.requestCount)

        val exact = "x".repeat(64)
        server.enqueue(MockResponse().setResponseCode(201))
        client(maxPackageBytes = 64).upload(config(remoteDir = ""), exact)
        val request = takeRequest()
        assertEquals("PUT", request.method)
        assertEquals(exact, request.body.readUtf8())
        assertEquals(1, server.requestCount)
    }

    @Test(timeout = 30_000L)
    fun downloadRejectsInvalidUtf8InsteadOfReplacingCharacters() = runBlocking {
        val invalid = byteArrayOf('{'.code.toByte(), 0xFF.toByte(), 0xFE.toByte(), '}'.code.toByte())
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(okio.Buffer().write(invalid)),
        )
        val error = webDavError { client().download(config()) }
        assertTrue(error.message.orEmpty().contains("UTF-8"))
        assertNoSecretInMessage(error.message)
    }

    @Test(timeout = 30_000L)
    fun networkFailureMapsToReadableErrorWithoutSecrets() = runBlocking {
        val deadServer = MockWebServer()
        deadServer.useHttps(serverCertificates.sslSocketFactory(), false)
        deadServer.start()
        val deadUrl = deadServer.url("/dav/").toString()
        deadServer.shutdown()
        val deadConfig = WebDavConfig(
            serverUrl = deadUrl,
            username = "alice",
            password = "s3cret-密码",
        )

        val error = webDavError { client().download(deadConfig) }
        val message = error.message.orEmpty()
        assertTrue("应提示连接/网络错误：$message", message.contains("连接") || message.contains("网络"))
        assertNoSecretInMessage(error.message)
    }

    @Test(timeout = 30_000L)
    fun timeoutMapsToReadableErrorWithoutSecrets() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setHeadersDelay(1, TimeUnit.SECONDS)
                .setBody("{}"),
        )
        val timeoutHttpClient = tlsHttpClient().newBuilder()
            .readTimeout(200, TimeUnit.MILLISECONDS)
            .callTimeout(3, TimeUnit.SECONDS)
            .build()
        val timeoutClient = OkHttpWebDavClient(httpClient = timeoutHttpClient)

        val error = webDavError { timeoutClient.download(config()) }
        assertTrue("应提示超时：${error.message}", error.message.orEmpty().contains("超时"))
        assertNoSecretInMessage(error.message)
    }

    @Test(timeout = 30_000L)
    fun cancellationIsPromptAndCancelsCall() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(200)
                .setHeadersDelay(2, TimeUnit.SECONDS)
                .setBody("{}"),
        )

        val job = launch {
            client().download(config())
        }
        delay(150)
        val startedAt = System.nanoTime()
        job.cancelAndJoin()
        val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000L

        assertTrue("取消耗时 ${elapsedMs}ms", elapsedMs < 1_000L)
        assertTrue(job.isCancelled)
    }
}
