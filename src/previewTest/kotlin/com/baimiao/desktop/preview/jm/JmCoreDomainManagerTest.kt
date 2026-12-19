package com.baimiao.desktop.preview.jm

import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class JmCoreDomainManagerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val api = JmConstants.API_DOMAINS
    private val img = JmConstants.IMAGE_DOMAINS
    private var now = BASE_TIME
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private lateinit var storageFile: Path

    private fun file(name: String = "jm-domains.json"): Path =
        tempFolder.root.toPath().resolve(name)

    private fun manager(
        path: Path = storageFile,
        client: OkHttpClient = OkHttpClient(),
        clock: () -> Long = { now },
    ): JmDomainManager = JmDomainManager(
        storageFile = path,
        clock = clock,
        discoveryClient = client,
    )

    private fun readState(path: Path = storageFile): JmPersistedState {
        if (!Files.exists(path)) return JmPersistedState()
        val raw = Files.readString(path, StandardCharsets.UTF_8)
        return json.decodeFromString(JmPersistedState.serializer(), raw)
    }

    private fun response(request: Request, code: Int, body: String): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("OK")
            .body(body.toResponseBody())
            .build()

    private fun runFresh(manager: JmDomainManager) {
        runBlocking { withTimeout(5_000L) { manager.ensureFresh() } }
    }

    private fun freshManager(): JmDomainManager {
        storageFile = file()
        return manager()
    }

    @Test
    fun `fresh manager uses built-in seeds and registration normalizes and prepends hosts`() {
        val manager = freshManager()
        assertEquals(api, manager.apiCandidates())
        assertEquals(img, manager.imageCandidates())
        assertEquals(api, manager.orderedApiHosts())
        assertEquals(img, manager.orderedImageHosts())
        assertEquals(api.first(), manager.nextApiDomain())
        assertEquals(img.first(), manager.nextImageHost())

        manager.registerApiDomain("https://new.example.com/album/1")
        manager.registerApiDomain("https://new.example.com/album/2")
        manager.registerApiDomain(null)
        manager.registerApiDomain("   ")
        manager.registerApiDomain("not a host")
        manager.registerImageDomain("https://img.example.com/")

        assertEquals("new.example.com", manager.apiCandidates().first())
        assertEquals(1, manager.apiCandidates().count { it == "new.example.com" })
        assertEquals(api, manager.apiCandidates().drop(1))
        assertEquals("img.example.com", manager.imageCandidates().first())
        assertEquals(img, manager.imageCandidates().drop(1))
    }

    @Test
    fun `healthy host stays sticky and newly registered host does not displace it`() {
        val manager = freshManager()
        val preferred = api[2]
        manager.markApiSuccess(preferred, 120)
        assertEquals(preferred, manager.nextApiDomain())
        assertEquals(preferred, manager.nextApiDomain())

        manager.markApiFailure(api[0])
        assertEquals(preferred, manager.nextApiDomain())

        manager.markApiSuccess(preferred, 150)
        assertEquals(preferred, manager.nextApiDomain())

        manager.registerApiDomain("https://new.example.com/album/1")
        assertEquals("new.example.com", manager.apiCandidates().first())
        assertEquals(preferred, manager.nextApiDomain())
        val ordered = manager.orderedApiHosts()
        assertEquals(preferred, ordered.first())
        assertEquals("new.example.com", ordered[1])
        assertEquals("new.example.com", manager.nextApiDomain(exclude = setOf(preferred)))

        val imgPreferred = img[5]
        manager.markImageSuccess(imgPreferred, 80)
        assertEquals(imgPreferred, manager.nextImageHost())
        manager.registerImageDomain("https://img.new.example.com/")
        assertEquals("img.new.example.com", manager.imageCandidates().first())
        assertEquals(imgPreferred, manager.nextImageHost())
    }

    @Test
    fun `healthy hosts are ordered by EWMA latency`() {
        val manager = freshManager()
        val a = api[0]
        val b = api[1]

        manager.markApiSuccess(a, 200)
        manager.markApiSuccess(b, 100)
        assertEquals(listOf(b, a), manager.orderedApiHosts().take(2))

        // Repeated fast samples gradually pull the EWMA below b; values follow the EWMA alpha.
        manager.markApiSuccess(a, 10)
        assertEquals(listOf(b, a), manager.orderedApiHosts().take(2))

        manager.markApiSuccess(a, 10)
        assertEquals(listOf(b, a), manager.orderedApiHosts().take(2))

        manager.markApiSuccess(a, 10)
        assertEquals(listOf(a, b), manager.orderedApiHosts().take(2))

        val health = readState().apiHealth
        assertEquals(75.17, health.getValue(a).latencyEwmaMs, 1e-6)
        assertEquals(4, health.getValue(a).latencySamples)
        assertEquals(100.0, health.getValue(b).latencyEwmaMs, 0.0)
        assertEquals(1, health.getValue(b).latencySamples)

        // Non-positive latencies still mark the host healthy but do not change EWMA/samples.
        manager.markApiSuccess(b, 0)
        manager.markApiSuccess(b, -5)
        val untouched = readState().apiHealth.getValue(b)
        assertEquals(100.0, untouched.latencyEwmaMs, 0.0)
        assertEquals(1, untouched.latencySamples)
        assertEquals(0, untouched.failures)
        assertEquals(now, untouched.lastSuccessAt)

        // The next real sample blends with the preserved sample.
        manager.markApiSuccess(b, 10)
        val blended = readState().apiHealth.getValue(b)
        val alpha = JmConstants.LATENCY_EWMA_ALPHA
        assertEquals(alpha * 10 + (1 - alpha) * 100, blended.latencyEwmaMs, 1e-6)
        assertEquals(2, blended.latencySamples)
        assertEquals(b, manager.nextApiDomain())
    }

    @Test
    fun `unknown hosts keep stored order and expired failures stay behind never-attempted hosts`() {
        val manager = freshManager()
        manager.markApiFailure(api[3])
        now += JmConstants.FAILURE_COOLDOWN_BASE_MS

        assertEquals(
            listOf(api[0], api[1], api[2], api[4], api[3]),
            manager.orderedApiHosts(),
        )

        storageFile = file("second.json")
        now = BASE_TIME
        val second = manager()
        second.markApiFailure(api[3])
        now += 1_000
        second.markApiFailure(api[4])
        now += 1_000
        second.markApiFailure(api[1])
        now += 1_000
        second.markApiFailure(api[1])
        now += 200_000

        // Unknowns in stored order, then trials by failures asc, lastFailureAt asc, stored index.
        assertEquals(
            listOf(api[0], api[2], api[3], api[4], api[1]),
            second.orderedApiHosts(),
        )
    }

    @Test
    fun `failure cooldown doubles up to the cap`() {
        val manager = freshManager()
        val host = api[0]
        val expectedCooldowns = (0..5).map { exponent ->
            (JmConstants.FAILURE_COOLDOWN_BASE_MS shl exponent)
                .coerceAtMost(JmConstants.FAILURE_COOLDOWN_MAX_MS)
        }

        for (cooldown in expectedCooldowns) {
            manager.markApiFailure(host)
            assertTrue(manager.isCoolingApi(host))
            assertEquals(api[1], manager.nextApiDomain())

            now += cooldown - 1
            assertTrue("still cooling after ${cooldown - 1}ms", manager.isCoolingApi(host))
            now += 1
            assertFalse("cooldown of ${cooldown}ms should have expired", manager.isCoolingApi(host))
        }
    }

    @Test
    fun `retry-after extends cooldown with caps and does not shorten backoff`() {
        val manager = freshManager()
        val host = api[1]

        manager.markApiFailure(host, retryAfterMs = 180_000L)
        assertEquals(
            BASE_TIME + 180_000L,
            readState().apiHealth.getValue(host).cooldownUntil,
        )
        now += 60_000L
        assertTrue(manager.isCoolingApi(host))
        now += 120_000L - 1
        assertTrue(manager.isCoolingApi(host))
        now += 1
        assertFalse(manager.isCoolingApi(host))

        // Retry-After shorter than the exponential backoff must not shorten it.
        manager.markApiFailure(host, retryAfterMs = 10_000L)
        assertEquals(
            now + 120_000L,
            readState().apiHealth.getValue(host).cooldownUntil,
        )
        now += 119_999L
        assertTrue(manager.isCoolingApi(host))
        now += 1
        assertFalse(manager.isCoolingApi(host))

        // Retry-After is capped at RETRY_AFTER_MAX_MS.
        val imageHost = img[0]
        manager.markImageFailure(imageHost, retryAfterMs = 600_000L)
        assertEquals(
            now + JmConstants.RETRY_AFTER_MAX_MS,
            readState().imageHealth.getValue(imageHost).cooldownUntil,
        )
        assertEquals(img[1], manager.nextImageHost())

        // A non-positive Retry-After is ignored.
        val otherImageHost = img[1]
        manager.markImageFailure(otherImageHost, retryAfterMs = -5_000L)
        assertEquals(
            now + JmConstants.FAILURE_COOLDOWN_BASE_MS,
            readState().imageHealth.getValue(otherImageHost).cooldownUntil,
        )
    }

    @Test
    fun `failure preserves latency samples and EWMA across cooldown`() {
        val manager = freshManager()
        val target = api[0]
        val baseline = api[1]
        manager.markApiSuccess(target, 100)
        manager.markApiSuccess(baseline, 200)
        assertEquals(target, manager.nextApiDomain())

        now += 5_000
        manager.markApiFailure(target)
        val afterFailure = readState().apiHealth.getValue(target)
        assertEquals(1, afterFailure.failures)
        assertEquals(now + JmConstants.FAILURE_COOLDOWN_BASE_MS, afterFailure.cooldownUntil)
        assertEquals(100.0, afterFailure.latencyEwmaMs, 0.0)
        assertEquals(1, afterFailure.latencySamples)
        assertEquals(BASE_TIME, afterFailure.lastSuccessAt)
        assertEquals(now, afterFailure.lastFailureAt)
        assertEquals(baseline, manager.nextApiDomain())

        now += JmConstants.FAILURE_COOLDOWN_BASE_MS
        assertFalse(manager.isCoolingApi(target))
        assertEquals(baseline, manager.nextApiDomain())

        // The target retakes the lead only if the pre-failure latency sample was preserved.
        manager.markApiSuccess(target, 400)
        val afterRecovery = readState().apiHealth.getValue(target)
        assertEquals(0, afterRecovery.failures)
        assertEquals(0L, afterRecovery.cooldownUntil)
        assertEquals(190.0, afterRecovery.latencyEwmaMs, 1e-6)
        assertEquals(2, afterRecovery.latencySamples)
        assertEquals(now, afterRecovery.lastSuccessAt)
        assertEquals(target, manager.nextApiDomain())

        val imageHost = img[0]
        manager.markImageSuccess(imageHost, 80)
        now += 1_000
        manager.markImageFailure(imageHost)
        val imageHealth = readState().imageHealth.getValue(imageHost)
        assertEquals(1, imageHealth.failures)
        assertEquals(80.0, imageHealth.latencyEwmaMs, 0.0)
        assertEquals(1, imageHealth.latencySamples)
        assertEquals(now, imageHealth.lastFailureAt)
    }

    @Test
    fun `persisted health, domains and probe state survive a new manager`() {
        val first = freshManager()
        val healthyApi = api[2]
        val failedApi = api[0]
        val healthyImg = img[1]
        val failedImg = img[4]

        assertTrue(first.apiProbeDue())
        first.markApiSuccess(healthyApi, 77)
        first.markApiFailure(failedApi)
        first.markImageSuccess(healthyImg, 120)
        first.markImageFailure(failedImg)
        first.markApiProbed(BASE_TIME)
        first.registerApiDomain("https://extra-api.example.com/")
        first.registerImageDomain("https://extra-img.example.com/")

        assertEquals("extra-api.example.com", first.apiCandidates().first())
        assertEquals("extra-img.example.com", first.imageCandidates().first())

        now += 5_000
        val second = manager()
        assertEquals(first.apiCandidates(), second.apiCandidates())
        assertEquals(first.imageCandidates(), second.imageCandidates())
        assertEquals(healthyApi, second.nextApiDomain())
        assertEquals(healthyImg, second.nextImageHost())
        assertTrue(second.isCoolingApi(failedApi))
        assertFalse(second.apiProbeDue(BASE_TIME + JmConstants.API_PROBE_INTERVAL_MS - 1))
        assertTrue(second.apiProbeDue(BASE_TIME + JmConstants.API_PROBE_INTERVAL_MS))

        val state = readState()
        assertEquals(77.0, state.apiHealth.getValue(healthyApi).latencyEwmaMs, 0.0)
        assertEquals(1, state.apiHealth.getValue(healthyApi).latencySamples)
        assertEquals(1, state.apiHealth.getValue(failedApi).failures)
        assertEquals(BASE_TIME + JmConstants.FAILURE_COOLDOWN_BASE_MS, state.apiHealth.getValue(failedApi).cooldownUntil)
        assertEquals(BASE_TIME, state.apiHealth.getValue(failedApi).lastFailureAt)
        assertEquals(120.0, state.imageHealth.getValue(healthyImg).latencyEwmaMs, 0.0)
        assertEquals(1, state.imageHealth.getValue(healthyImg).latencySamples)
        assertEquals(1, state.imageHealth.getValue(failedImg).failures)
        assertEquals(BASE_TIME, state.apiProbedAt)

        val later = BASE_TIME + 12_345
        second.markApiProbed(later)
        assertEquals(later, readState().apiProbedAt)
        assertFalse(second.apiProbeDue(later + JmConstants.API_PROBE_INTERVAL_MS - 1))
        assertTrue(second.apiProbeDue(later + JmConstants.API_PROBE_INTERVAL_MS))
    }

    @Test
    fun `loading prunes stale and non-candidate health entries and ignores corrupt json`() {
        val path = file("pruned.json")
        val freshAt = BASE_TIME - JmConstants.HEALTH_RETENTION_MS
        val staleAt = freshAt - 1
        val seeded = JmPersistedState(
            apiDomains = api,
            imageDomains = img,
            apiHealth = mapOf(
                api[1] to HostHealth(
                    latencyEwmaMs = 50.0,
                    latencySamples = 1,
                    lastSuccessAt = freshAt,
                ),
                api[2] to HostHealth(
                    latencyEwmaMs = 10.0,
                    latencySamples = 1,
                    lastSuccessAt = staleAt,
                ),
                "ghost.example.com" to HostHealth(
                    latencyEwmaMs = 1.0,
                    latencySamples = 1,
                    lastSuccessAt = freshAt,
                ),
            ),
            imageHealth = mapOf(
                img[0] to HostHealth(latencyEwmaMs = 5.0, latencySamples = 1, lastSuccessAt = freshAt),
            ),
        )
        Files.writeString(path, json.encodeToString(JmPersistedState.serializer(), seeded))

        val manager = manager(path = path)
        val loaded = readState(path)
        // Only the fresh candidate survives; the ghost and stale entries are cleaned from disk.
        assertEquals(setOf(api[1]), loaded.apiHealth.keys)
        assertEquals(50.0, loaded.apiHealth.getValue(api[1]).latencyEwmaMs, 0.0)
        assertEquals(setOf(img[0]), loaded.imageHealth.keys)
        assertEquals(api[1], manager.nextApiDomain())

        val corruptPath = file("corrupt.json")
        Files.writeString(corruptPath, "{not valid json")
        val corrupt = manager(path = corruptPath)
        assertEquals(api, corrupt.orderedApiHosts())
        assertEquals(img, corrupt.orderedImageHosts())
        assertEquals(img.first(), corrupt.nextImageHost())
        assertEquals(api.first(), corrupt.nextApiDomain())
    }

    @Test
    fun `exclude never returns excluded hosts and returns null when all are excluded`() {
        val manager = freshManager()
        assertEquals(api.drop(1), manager.orderedApiHosts(setOf(api[0])))
        assertEquals(api[1], manager.nextApiDomain(setOf(api[0])))
        assertFalse(api[0] in manager.orderedApiHosts(setOf(api[0])))

        assertEquals(img.drop(2), manager.orderedImageHosts(setOf(img[0], img[1])))
        assertEquals(img[2], manager.nextImageHost(setOf(img[0], img[1])))

        val allApi = api.toSet()
        assertTrue(manager.orderedApiHosts(allApi).isEmpty())
        assertNull(manager.nextApiDomain(allApi))

        val allImages = img.toSet()
        assertTrue(manager.orderedImageHosts(allImages).isEmpty())
        assertNull(manager.nextImageHost(allImages))

        // Cooling hosts stay excluded and are only used as fallback when not excluded.
        manager.markApiFailure(api[0])
        manager.markApiFailure(api[1])
        val withoutSecond = manager.orderedApiHosts(setOf(api[1]))
        assertFalse(api[1] in withoutSecond)
        assertEquals(api[2], manager.nextApiDomain(setOf(api[1])))

        val nonCooling = api.drop(2).toSet()
        val fallbackOnly = setOf(api[1]) + nonCooling
        assertEquals(listOf(api[0]), manager.orderedApiHosts(fallbackOnly))
        assertEquals(api[0], manager.nextApiDomain(fallbackOnly))

        manager.markImageSuccess(img[2], 30)
        manager.markImageSuccess(img[5], 60)
        assertEquals(listOf(img[2], img[5]), manager.orderedImageHosts().take(2))
        assertEquals(img[5], manager.nextImageHost(setOf(img[2])))
        assertEquals(img[2], manager.nextImageHost(setOf(img[5])))
    }

    @Test
    fun `resetImageHealth resets only image domains and image health`() {
        val manager = freshManager()
        val apiHealthy = api[1]
        val apiFailed = api[0]
        val imageHealthy = img[2]

        manager.registerApiDomain("https://api-extra.example.com/")
        manager.registerImageDomain("https://img-extra.example.com/")
        manager.markApiSuccess(apiHealthy, 90)
        manager.markApiFailure(apiFailed)
        manager.markImageSuccess(imageHealthy, 45)
        manager.markImageFailure(img[4])
        manager.markApiProbed(BASE_TIME)

        now += 2_000
        manager.resetImageHealth()

        assertEquals(img, manager.imageCandidates())
        assertEquals(img, manager.orderedImageHosts())
        assertEquals(img.first(), manager.nextImageHost())
        val state = readState()
        assertTrue(state.imageHealth.isEmpty())
        assertEquals(img, state.imageDomains)

        // API domains, health and probe timestamp are untouched.
        assertTrue("api-extra.example.com" in manager.apiCandidates())
        assertEquals(apiHealthy, manager.nextApiDomain())
        assertTrue(manager.isCoolingApi(apiFailed))
        assertFalse(manager.apiProbeDue(now))
        assertEquals(BASE_TIME, state.apiProbedAt)
        assertTrue(state.apiHealth.containsKey(apiHealthy))
        assertTrue(state.apiHealth.containsKey(apiFailed))

        // A cold start observes the same reset state.
        val reopened = manager()
        assertEquals(img, reopened.imageCandidates())
        assertEquals(img, reopened.orderedImageHosts())
        assertEquals(apiHealthy, reopened.nextApiDomain())
        assertTrue(reopened.isCoolingApi(apiFailed))
    }

    @Test
    fun `ensureFresh prepends discovered hosts, keeps health and respects ttl`() {
        storageFile = file()
        val requests = AtomicInteger(0)
        val payload = jmDomainListPayload("a.example.com", "b.example.com")
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            requests.incrementAndGet()
            response(chain.request(), 200, payload)
        }.build()
        val manager = manager(client = client)
        val healthy = api[2]
        manager.markApiSuccess(healthy, 60)
        manager.registerApiDomain("https://old-extra.example.com/")

        runFresh(manager)
        assertEquals(1, requests.get())
        val candidates = manager.apiCandidates()
        assertEquals(listOf("a.example.com", "b.example.com", "old-extra.example.com"), candidates.take(3))
        assertEquals(api, candidates.drop(3))
        assertEquals(healthy, manager.nextApiDomain())
        val state = readState()
        assertEquals(BASE_TIME, state.discoveredAt)
        assertEquals(candidates, state.apiDomains)

        runFresh(manager)
        assertEquals(1, requests.get())

        now += JmConstants.DISCOVERY_TTL_MS - 1
        runFresh(manager)
        assertEquals(1, requests.get())

        now += 1
        runFresh(manager)
        assertEquals(2, requests.get())
        assertEquals(BASE_TIME + JmConstants.DISCOVERY_TTL_MS, readState().discoveredAt)
    }

    @Test
    fun `ensureFresh falls through failed servers and records discoveredAt even when all fail`() {
        storageFile = file()
        val requests = AtomicInteger(0)
        val failAll = AtomicBoolean(false)
        val payload = jmDomainListPayload("a.example.com", "b.example.com")
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val attempt = requests.incrementAndGet()
            if (failAll.get()) throw IOException("offline")
            if (attempt == 1) {
                // Undecodable payload from the first server must not stop discovery.
                return@addInterceptor response(chain.request(), 200, "<html>blocked</html>")
            }
            response(chain.request(), 200, payload)
        }.build()
        val manager = manager(client = client)

        runFresh(manager)
        assertEquals(2, requests.get())
        assertEquals(listOf("a.example.com", "b.example.com", api[0]), manager.apiCandidates().take(3))
        assertEquals(BASE_TIME, readState().discoveredAt)

        failAll.set(true)
        now += JmConstants.DISCOVERY_TTL_MS
        runFresh(manager)
        // Every domain-server URL was attempted and failed.
        assertEquals(2 + JmConstants.DOMAIN_SERVER_URLS.size, requests.get())
        assertEquals(now, readState().discoveredAt)
        assertEquals(listOf("a.example.com", "b.example.com", api[0]), manager.apiCandidates().take(3))

        runFresh(manager)
        assertEquals(2 + JmConstants.DOMAIN_SERVER_URLS.size, requests.get())
    }

    @Test
    fun `ensureFreshAsync runs at most one active job and does not suspend the caller`() {
        storageFile = file()
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val requests = AtomicInteger(0)
        val payload = jmDomainListPayload("a.example.com", "b.example.com")
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val attempt = requests.incrementAndGet()
            if (attempt == 1) {
                started.countDown()
                release.await(5, TimeUnit.SECONDS)
            }
            response(chain.request(), 200, payload)
        }.build()
        val manager = manager(client = client)
        val dispatcher = ManualDispatcher()
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        try {
            manager.ensureFreshAsync(scope)
            // The coroutine is only queued: the caller returned without running/suspending on work.
            assertEquals(0, requests.get())

            dispatcher.runAll()
            assertTrue(started.await(5, TimeUnit.SECONDS))

            // A second call while the first refresh is active must not start another job.
            manager.ensureFreshAsync(scope)
            release.countDown()
            waitUntil {
                dispatcher.runAll()
                (readStateOrNull()?.discoveredAt ?: 0L) != 0L
            }
            assertEquals(1, requests.get())
            assertEquals("a.example.com", manager.apiCandidates().first())

            // Within the TTL, async refresh is a no-op.
            manager.ensureFreshAsync(scope)
            dispatcher.runAll()
            Thread.sleep(50)
            assertEquals(1, requests.get())

            // After the TTL a new refresh is launched.
            now += JmConstants.DISCOVERY_TTL_MS
            val expectedDiscoveredAt = now
            manager.ensureFreshAsync(scope)
            waitUntil {
                dispatcher.runAll()
                requests.get() >= 2 && (readStateOrNull()?.discoveredAt ?: 0L) == expectedDiscoveredAt
            }
            assertEquals(2, requests.get())
        } finally {
            release.countDown()
            scope.cancel()
        }
    }

    private fun readStateOrNull(): JmPersistedState? = runCatching { readState() }.getOrNull()

    private fun waitUntil(timeoutMs: Long = 5_000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition()) {
            check(System.currentTimeMillis() < deadline) { "condition not met within ${timeoutMs}ms" }
            Thread.sleep(5)
        }
    }

    private class ManualDispatcher : CoroutineDispatcher() {
        private val queue = ConcurrentLinkedQueue<Runnable>()

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            queue.add(block)
        }

        fun runAll() {
            while (true) {
                val task = queue.poll() ?: return
                task.run()
            }
        }
    }

    private companion object {
        const val BASE_TIME = 1_700_000_000_000L
    }
}
