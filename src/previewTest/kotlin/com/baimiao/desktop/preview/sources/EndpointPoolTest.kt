package com.baimiao.desktop.preview.sources

import com.baimiao.desktop.core.model.SourceException
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class EndpointPoolTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `first candidate failure falls back to second and becomes preferred`() = runTest {
        val clock = FakeClock()
        val store = FakeEndpointPreferenceStore()
        val pool = SourceEndpointPool(
            sourceId = "fallback",
            candidates = listOf(A, B, C),
            store = store,
            clock = { clock.now },
        )
        val attempts = mutableListOf<String>()
        val result = pool.execute { url ->
            attempts += url
            if (url == A) throw IOException("A unreachable")
            "from-$url"
        }

        assertEquals("from-$B", result)
        assertEquals(listOf(A, B), attempts)
        assertEquals(B, pool.preferred())
        assertEquals(listOf("endpoint_pool_fallback" to B), store.puts)
        assertEquals(B, store.values["endpoint_pool_fallback"])

        // Once A's cooldown has expired it is eligible again, but preferred B still runs first.
        clock.advance(60_000L)
        attempts.clear()
        pool.execute { url ->
            attempts += url
            "again-$url"
        }
        assertEquals(listOf(B), attempts)
    }

    @Test
    fun `persisted preference is restored for a new pool`() = runTest {
        val store = FakeEndpointPreferenceStore()
        val first = SourceEndpointPool(
            sourceId = "persist",
            candidates = listOf(A, B, C),
            store = store,
            clock = { 0L },
        )
        first.execute { url -> if (url == A) throw IOException("down") else "ok" }
        assertEquals(B, store.values["endpoint_pool_persist"])

        val restored = SourceEndpointPool(
            sourceId = "persist",
            candidates = listOf(A, B, C),
            store = store,
            clock = { 0L },
        )
        assertEquals(B, restored.preferred())
        val attempts = mutableListOf<String>()
        restored.execute { url ->
            attempts += url
            "ok"
        }
        assertEquals(listOf(B), attempts)

        // A persisted endpoint that is no longer configured is ignored.
        val missing = SourceEndpointPool(
            sourceId = "persist",
            candidates = listOf(A, C),
            store = store,
            clock = { 0L },
        )
        assertNull(missing.preferred())
    }

    @Test
    fun `failed host is skipped while healthy and retried after cooldown`() = runTest {
        val clock = FakeClock()
        val pool = SourceEndpointPool(
            sourceId = "cooldown",
            candidates = listOf(A, B, C),
            clock = { clock.now },
            baseCooldownMs = 1_000L,
        )
        val attempts = mutableListOf<String>()

        pool.execute { url ->
            attempts += url
            if (url == A) throw IOException("A down") else "first-$url"
        }
        assertEquals(listOf(A, B), attempts)
        assertEquals(B, pool.preferred())

        // A is cooling: B is healthy and succeeds, so A is skipped.
        attempts.clear()
        pool.execute { url ->
            attempts += url
            "second-$url"
        }
        assertEquals(listOf(B), attempts)

        // Just before A's cooldown expires it is still last: B fails, C is tried before A.
        clock.advance(999L)
        attempts.clear()
        val beforeExpiry = pool.execute { url ->
            attempts += url
            if (url == B) throw IOException("B down") else "before-$url"
        }
        assertEquals("before-$C", beforeExpiry)
        assertEquals(listOf(B, C), attempts)

        // Once the cooldown has passed, A is eligible again and tried before the cooling B.
        clock.advance(1L)
        attempts.clear()
        val afterExpiry = pool.execute { url ->
            attempts += url
            if (url == C) throw IOException("C down") else "after-$url"
        }
        assertEquals("after-$A", afterExpiry)
        assertEquals(listOf(C, A), attempts)
    }

    @Test
    fun `all candidates failing throws last error and still allows recovery`() = runTest {
        val clock = FakeClock()
        val store = FakeEndpointPreferenceStore()
        val pool = SourceEndpointPool(
            sourceId = "all-fail",
            candidates = listOf(A, B),
            store = store,
            clock = { clock.now },
        )
        val attempts = mutableListOf<String>()
        val error = runCatching {
            pool.execute { url ->
                attempts += url
                if (url == A) throw IOException("A down") else throw SourceException.Http(503)
            }
        }.exceptionOrNull()

        assertEquals(listOf(A, B), attempts)
        assertTrue("expected Http, was $error", error is SourceException.Http)
        assertEquals(503, (error as SourceException.Http).code)
        assertNull(pool.preferred())
        assertTrue(store.values.isEmpty())

        // Every candidate is cooling, but they are still tried as a last resort (recovery).
        attempts.clear()
        val retryError = runCatching {
            pool.execute { url ->
                attempts += url
                throw IOException("still down: $url")
            }
        }.exceptionOrNull()
        assertEquals(listOf(A, B), attempts)
        assertTrue("expected IOException, was $retryError", retryError is IOException)
        assertEquals("still down: $B", retryError?.message)
    }

    @Test
    fun `not found does not cool host and still tries next candidate`() = runTest {
        val clock = FakeClock()
        val pool = SourceEndpointPool(
            sourceId = "not-found",
            candidates = listOf(A, B, C),
            clock = { clock.now },
        )
        val attempts = mutableListOf<String>()
        val result = pool.execute { url ->
            attempts += url
            if (url == A) throw SourceException.NotFound()
            "from-$url"
        }
        assertEquals("from-$B", result)
        assertEquals(listOf(A, B), attempts)
        assertEquals(B, pool.preferred())

        // A was not cooled: once preferred B fails, A is tried before C in config order.
        attempts.clear()
        val second = pool.execute { url ->
            attempts += url
            if (url == B) throw IOException("B down")
            "next-$url"
        }
        assertEquals("next-$A", second)
        assertEquals(listOf(B, A), attempts)
    }

    @Test
    fun `all candidates not found surfaces NotFound and leaves hosts healthy`() = runTest {
        val clock = FakeClock()
        val pool = SourceEndpointPool(
            sourceId = "all-not-found",
            candidates = listOf(A, B, C),
            clock = { clock.now },
        )
        val attempts = mutableListOf<String>()
        val notFound = runCatching {
            pool.execute { url ->
                attempts += url
                throw SourceException.NotFound()
            }
        }.exceptionOrNull()
        assertTrue("expected NotFound, was $notFound", notFound is SourceException.NotFound)
        assertEquals(listOf(A, B, C), attempts)
        assertNull(pool.preferred())

        // NotFound never cooled A, so it is still first when no endpoint is preferred.
        val retryAttempts = mutableListOf<String>()
        pool.execute { url ->
            retryAttempts += url
            if (url == A) throw IOException("transient")
            "recovered"
        }
        assertEquals(listOf(A, B), retryAttempts)
    }

    @Test
    fun `mixed not found and real failures prefer the real error`() = runTest {
        val clock = FakeClock()
        val first = SourceEndpointPool(
            sourceId = "mixed-network",
            candidates = listOf(A, B),
            clock = { clock.now },
        )
        val network = runCatching {
            first.execute { url ->
                if (url == A) throw IOException("A down")
                throw SourceException.NotFound()
            }
        }.exceptionOrNull()
        assertTrue("expected IOException, was $network", network is IOException)

        val second = SourceEndpointPool(
            sourceId = "mixed-http",
            candidates = listOf(A, B),
            clock = { clock.now },
        )
        val http = runCatching {
            second.execute { url ->
                if (url == A) throw SourceException.NotFound()
                throw SourceException.Http(503)
            }
        }.exceptionOrNull()
        assertTrue("expected Http, was $http", http is SourceException.Http)
        assertEquals(503, (http as SourceException.Http).code)
    }

    @Test
    fun `reset clears preferred cooldown and persisted key`() = runTest {
        val clock = FakeClock()
        val store = FakeEndpointPreferenceStore()
        val pool = SourceEndpointPool(
            sourceId = "reset",
            candidates = listOf(A, B, C),
            store = store,
            clock = { clock.now },
        )
        pool.execute { url -> if (url == A) throw IOException("A down") else "ok" }
        assertEquals(B, pool.preferred())
        assertEquals(B, store.values["endpoint_pool_reset"])

        pool.reset()

        assertNull(pool.preferred())
        assertTrue(store.values.isEmpty())
        assertEquals(listOf("endpoint_pool_reset"), store.removes)

        // A's cooldown is gone as well, so a fresh call starts from the first configured candidate.
        val attempts = mutableListOf<String>()
        pool.execute { url ->
            attempts += url
            "fresh-$url"
        }
        assertEquals(listOf(A), attempts)
    }

    @Test
    fun `reset during in-flight request ignores late success and failure`() = runTest {
        val clock = FakeClock()
        val store = FakeEndpointPreferenceStore()
        val pool = SourceEndpointPool(
            sourceId = "reset-race",
            candidates = listOf(A, B),
            store = store,
            clock = { clock.now },
        )
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val request = async {
            pool.execute { url ->
                started.complete(Unit)
                release.await()
                "from-$url"
            }
        }
        started.await()
        pool.reset()
        release.complete(Unit)
        assertEquals("from-$A", request.await())
        assertNull(pool.preferred())
        assertTrue(store.values.isEmpty())

        val failureStarted = CompletableDeferred<Unit>()
        val failureRelease = CompletableDeferred<Unit>()
        val failed = async {
            runCatching {
                pool.execute { url ->
                    failureStarted.complete(Unit)
                    failureRelease.await()
                    throw IOException("late-$url")
                }
            }
        }
        failureStarted.await()
        pool.reset()
        failureRelease.complete(Unit)
        assertTrue(failed.await().isFailure)
        assertNull(pool.preferred())

        val attempts = mutableListOf<String>()
        pool.execute { url ->
            attempts += url
            "fresh-$url"
        }
        assertEquals(listOf(A), attempts)
    }

    @Test
    fun `slow first candidate times out and second succeeds promptly`() = runTest {
        val pool = SourceEndpointPool(
            sourceId = "attempt-timeout",
            candidates = listOf(A, B),
            clock = { testScheduler.currentTime },
            attemptTimeoutMs = 100L,
            totalTimeoutMs = 2_000L,
        )
        val attempts = mutableListOf<String>()
        var slowCancelled = false
        val startedAt = testScheduler.currentTime
        val result = pool.execute { url ->
            attempts += url
            if (url == A) {
                try {
                    delay(5_000L)
                } finally {
                    slowCancelled = true
                }
            }
            "fast-$url"
        }
        val elapsedMs = testScheduler.currentTime - startedAt

        assertEquals("fast-$B", result)
        assertEquals(listOf(A, B), attempts)
        assertTrue("timed-out attempt should be cancelled", slowCancelled)
        assertEquals("attempt timeout should be virtual and deterministic", 100L, elapsedMs)
        assertEquals(B, pool.preferred())

        // The timed-out endpoint entered cooldown.
        val retryAttempts = mutableListOf<String>()
        pool.execute { url ->
            retryAttempts += url
            "retry-$url"
        }
        assertEquals(listOf(B), retryAttempts)
    }

    @Test
    fun `outer cancellation propagates promptly without failover`() = runTest {
        val pool = SourceEndpointPool(
            sourceId = "cancel",
            candidates = listOf(A, B),
            clock = { testScheduler.currentTime },
            attemptTimeoutMs = 5_000L,
            totalTimeoutMs = 10_000L,
        )
        val attempts = mutableListOf<String>()
        val firstStarted = CompletableDeferred<Unit>()
        var caught: Throwable? = null
        val job = launch {
            try {
                pool.execute { url ->
                    attempts += url
                    firstStarted.complete(Unit)
                    delay(10_000L)
                    "never"
                }
            } catch (cancelled: CancellationException) {
                caught = cancelled
                throw cancelled
            }
        }

        firstStarted.await()
        val startedAt = testScheduler.currentTime
        job.cancelAndJoin()
        val elapsedMs = testScheduler.currentTime - startedAt

        assertTrue(job.isCancelled)
        assertTrue("expected CancellationException, was $caught", caught is CancellationException)
        assertFalse(
            "outer cancellation must not be wrapped as timeout",
            caught is TimeoutCancellationException,
        )
        assertEquals("cancellation should not consume virtual time", 0L, elapsedMs)
        assertEquals(listOf(A), attempts)
        assertNull(pool.preferred())

        // A was not marked failed: the next call still starts with it.
        val retryAttempts = mutableListOf<String>()
        pool.execute { url ->
            retryAttempts += url
            "ok"
        }
        assertEquals(listOf(A), retryAttempts)
        assertEquals(A, pool.preferred())
    }

    @Test
    fun `enclosing timeout cancellation propagates without failover`() = runTest {
        val pool = SourceEndpointPool(
            sourceId = "outer-timeout",
            candidates = listOf(A, B),
            clock = { testScheduler.currentTime },
            attemptTimeoutMs = 5_000L,
            totalTimeoutMs = 10_000L,
        )
        val attempts = mutableListOf<String>()
        val startedAt = testScheduler.currentTime
        var timedOut = false
        try {
            withTimeout(100L) {
                pool.execute { url ->
                    attempts += url
                    delay(5_000L)
                    "never"
                }
            }
        } catch (_: TimeoutCancellationException) {
            timedOut = true
        }
        val elapsedMs = testScheduler.currentTime - startedAt

        assertTrue("enclosing withTimeout should throw TimeoutCancellationException", timedOut)
        assertEquals(listOf(A), attempts)
        assertEquals(100L, elapsedMs)
        assertNull(pool.preferred())

        val retryAttempts = mutableListOf<String>()
        pool.execute { url ->
            retryAttempts += url
            "ok"
        }
        assertEquals(listOf(A), retryAttempts)
    }

    @Test
    fun `single candidate success is returned and persisted`() = runTest {
        val clock = FakeClock()
        val store = FakeEndpointPreferenceStore()
        val pool = SourceEndpointPool(
            sourceId = "single",
            candidates = listOf(A),
            store = store,
            clock = { clock.now },
        )
        assertEquals(listOf(A), pool.candidates())
        val attempts = mutableListOf<String>()
        val result = pool.execute { url ->
            attempts += url
            42
        }
        assertEquals(42, result)
        assertEquals(listOf(A), attempts)
        assertEquals(A, pool.preferred())
        assertEquals(A, store.values["endpoint_pool_single"])
    }

    @Test
    fun `duplicate candidates are deduplicated preserving order`() = runTest {
        val clock = FakeClock()
        val pool = SourceEndpointPool(
            sourceId = "dedupe",
            candidates = listOf(A, B, A, C, B, A),
            clock = { clock.now },
        )
        assertEquals(listOf(A, B, C), pool.candidates())
        val attempts = mutableListOf<String>()
        val error = runCatching {
            pool.execute { url ->
                attempts += url
                throw IOException("fail-$url")
            }
        }.exceptionOrNull()
        assertEquals(listOf(A, B, C), attempts)
        assertTrue("expected IOException, was $error", error is IOException)
        assertEquals("fail-$C", error?.message)
    }

    @Test
    fun `total budget bounds attempts and throws timeout`() = runTest {
        val pool = SourceEndpointPool(
            sourceId = "total-budget",
            candidates = listOf(A, B, C),
            clock = { testScheduler.currentTime },
            attemptTimeoutMs = 200L,
            totalTimeoutMs = 400L,
        )
        val attempts = mutableListOf<String>()
        val startedAt = testScheduler.currentTime
        val error = runCatching {
            pool.execute { url ->
                attempts += url
                delay(10_000L)
                "never"
            }
        }.exceptionOrNull()
        val elapsedMs = testScheduler.currentTime - startedAt

        assertTrue("expected Timeout, was $error", error is SourceException.Timeout)
        assertEquals(listOf(A, B), attempts)
        assertEquals("total budget should cap virtual runtime", 400L, elapsedMs)
    }

    @Test
    fun `consecutive failures back off exponentially up to max cooldown`() = runTest {
        val clock = FakeClock(now = 0L)
        val pool = SourceEndpointPool(
            sourceId = "backoff",
            candidates = listOf(A, B, C),
            clock = { clock.now },
            baseCooldownMs = 100L,
            maxCooldownMs = 250L,
        )
        val attempts = mutableListOf<String>()

        // t=0: A fails once -> cooldown 100ms. B becomes preferred.
        pool.execute { url ->
            attempts += url
            if (url == A) throw IOException("$url down") else "ok-$url"
        }
        assertEquals(listOf(A, B), attempts)

        // t=99: A is still cooling. B fails (cooldown 100ms) and C succeeds.
        clock.advance(99L)
        attempts.clear()
        val at99 = pool.execute { url ->
            attempts += url
            if (url == B) throw IOException("$url down") else "ok-$url"
        }
        assertEquals("ok-$C", at99)
        assertEquals(listOf(B, C), attempts)

        // t=100: A is eligible again and fails a second time -> cooldown doubles to 200ms (until
        // t=300). B, still cooling, is tried last and succeeds, clearing its own failures.
        clock.advance(1L)
        attempts.clear()
        val at100 = pool.execute { url ->
            attempts += url
            if (url == C || url == A) throw IOException("$url down") else "ok-$url"
        }
        assertEquals("ok-$B", at100)
        assertEquals(listOf(C, A, B), attempts)

        // t=299: B and C are active, A is still cooling (until 300). A fails a third time:
        // nominal 400ms is capped at maxCooldownMs=250ms, so A cools until t=549.
        clock.advance(199L)
        attempts.clear()
        val at299 = runCatching {
            pool.execute { url ->
                attempts += url
                throw IOException("$url down")
            }
        }.exceptionOrNull()
        assertTrue("expected IOException, was $at299", at299 is IOException)
        assertEquals("$A down", at299?.message)
        assertEquals(listOf(B, C, A), attempts)

        // t=548: A is still cooling; B fails and C succeeds before A is reached.
        clock.advance(249L)
        attempts.clear()
        val at548 = pool.execute { url ->
            attempts += url
            if (url == B) throw IOException("$url down") else "ok-$url"
        }
        assertEquals("ok-$C", at548)
        assertEquals(listOf(B, C), attempts)

        // t=549: A's capped cooldown (250ms) has expired, so it is tried before cooling B.
        clock.advance(1L)
        attempts.clear()
        val at549 = pool.execute { url ->
            attempts += url
            if (url == C) throw IOException("$url down") else "ok-$url"
        }
        assertEquals("ok-$A", at549)
        assertEquals(listOf(C, A), attempts)
    }

    @Test
    fun `cooling candidates are tried last ordered by earliest cooldown expiry`() = runTest {
        val clock = FakeClock(now = 0L)
        val pool = SourceEndpointPool(
            sourceId = "cooling-order",
            candidates = listOf(A, B, C),
            clock = { clock.now },
            baseCooldownMs = 100L,
            maxCooldownMs = 1_000L,
        )
        val attempts = mutableListOf<String>()

        // t=0: A fails (cooling until 100ms), B succeeds and becomes preferred.
        pool.execute { url ->
            attempts += url
            if (url == A) throw IOException("$url down") else "ok-$url"
        }
        assertEquals(listOf(A, B), attempts)

        // t=20: active B and C fail first, cooling A goes last and fails a second time.
        // B and C cool until 120ms; A cools until 20 + 200 = 220ms.
        clock.advance(20L)
        attempts.clear()
        val at20 = runCatching {
            pool.execute { url ->
                attempts += url
                throw IOException("$url down")
            }
        }.exceptionOrNull()
        assertTrue("expected IOException, was $at20", at20 is IOException)
        assertEquals("$A down", at20?.message)
        assertEquals(listOf(B, C, A), attempts)

        // t=30: all three are cooling and are still attempted (recovery), ordered by earliest
        // expiry: B (120), C (120), A (220) rather than configured order A, B, C.
        clock.advance(10L)
        attempts.clear()
        val at30 = runCatching {
            pool.execute { url ->
                attempts += url
                throw IOException("$url down")
            }
        }.exceptionOrNull()
        assertTrue("expected IOException, was $at30", at30 is IOException)
        assertEquals("$A down", at30?.message)
        assertEquals(listOf(B, C, A), attempts)
    }

    @Test
    fun `empty candidate list is rejected`() {
        val error = runCatching {
            SourceEndpointPool(sourceId = "empty", candidates = emptyList())
        }.exceptionOrNull()
        assertTrue("expected IllegalArgumentException, was $error", error is IllegalArgumentException)
        assertEquals("SourceEndpointPool requires at least one candidate", error?.message)
    }

    @Test
    fun `file store roundtrips multiple keys across instances and creates parent directories`() {
        val file = tempFolder.root.toPath()
            .resolve("nested")
            .resolve("deeper")
            .resolve("preview-source-endpoints.json")
        assertFalse(Files.exists(file))

        val store = FileEndpointPreferenceStore(file)
        store.put("endpoint_pool_manhuashe", A)
        store.put("endpoint_pool_zaimanhua", B)

        assertTrue(Files.exists(file))
        assertEquals(A, store.get("endpoint_pool_manhuashe"))
        assertEquals(B, store.get("endpoint_pool_zaimanhua"))
        assertNull(store.get("endpoint_pool_missing"))

        // All keys share one JSON object map in the same file.
        val root = Json.parseToJsonElement(Files.readString(file, StandardCharsets.UTF_8)).jsonObject
        assertEquals(A, root.getValue("endpoint_pool_manhuashe").jsonPrimitive.content)
        assertEquals(B, root.getValue("endpoint_pool_zaimanhua").jsonPrimitive.content)
        assertEquals(2, root.size)

        // A fresh store instance reads the same persisted map.
        val reopened = FileEndpointPreferenceStore(file)
        assertEquals(A, reopened.get("endpoint_pool_manhuashe"))
        assertEquals(B, reopened.get("endpoint_pool_zaimanhua"))

        reopened.remove("endpoint_pool_manhuashe")
        assertNull(reopened.get("endpoint_pool_manhuashe"))
        assertEquals(B, store.get("endpoint_pool_zaimanhua"))
        reopened.remove("endpoint_pool_zaimanhua")
        assertNull(reopened.get("endpoint_pool_zaimanhua"))
    }

    @Test
    fun `file store treats corrupt or non-object JSON as empty and rewrites cleanly`() {
        val file = tempFolder.root.toPath().resolve("preview-source-endpoints.json")
        Files.writeString(file, "{not valid json", StandardCharsets.UTF_8)

        val store = FileEndpointPreferenceStore(file)
        assertNull(store.get("endpoint_pool_any"))

        // A later write replaces the corrupt content with a clean map.
        store.put("endpoint_pool_copymanga", C)
        assertEquals(C, store.get("endpoint_pool_copymanga"))
        val rewritten = Json.parseToJsonElement(Files.readString(file, StandardCharsets.UTF_8)).jsonObject
        assertEquals(C, rewritten.getValue("endpoint_pool_copymanga").jsonPrimitive.content)

        // A non-object root and blank/missing files are equally harmless.
        Files.writeString(file, "[1, 2, 3]", StandardCharsets.UTF_8)
        assertNull(store.get("endpoint_pool_copymanga"))
        Files.writeString(file, "   ", StandardCharsets.UTF_8)
        assertNull(store.get("endpoint_pool_copymanga"))

        val missing = FileEndpointPreferenceStore(tempFolder.root.toPath().resolve("absent.json"))
        assertNull(missing.get("endpoint_pool_absent"))
        missing.remove("endpoint_pool_absent")
        assertFalse("removing a missing key should not create a file", Files.exists(tempFolder.root.toPath().resolve("absent.json")))
    }

    @Test
    fun `file store tolerates non-string values and unwritable locations without throwing`() {
        val nonStringFile = tempFolder.root.toPath().resolve("mixed.json")
        Files.writeString(
            nonStringFile,
            """{"endpoint_pool_bad":123,"endpoint_pool_ok":"$B","endpoint_pool_obj":{"x":1}}""",
            StandardCharsets.UTF_8,
        )
        val mixed = FileEndpointPreferenceStore(nonStringFile)
        assertNull(mixed.get("endpoint_pool_bad"))
        assertNull(mixed.get("endpoint_pool_obj"))
        assertEquals(B, mixed.get("endpoint_pool_ok"))

        // Parent is an existing regular file, so directory creation fails silently.
        val blocker = tempFolder.root.toPath().resolve("blocker")
        Files.writeString(blocker, "not a directory", StandardCharsets.UTF_8)
        val blocked = FileEndpointPreferenceStore(blocker.resolve("prefs.json"))
        blocked.put("endpoint_pool_blocked", A)
        blocked.remove("endpoint_pool_blocked")
        assertNull(blocked.get("endpoint_pool_blocked"))

        // A directory passed as the target file is also tolerated.
        val directoryTarget = tempFolder.root.toPath().resolve("target-dir")
        Files.createDirectories(directoryTarget)
        val directoryStore = FileEndpointPreferenceStore(directoryTarget)
        assertNull(directoryStore.get("endpoint_pool_dir"))
        directoryStore.put("endpoint_pool_dir", A)
        directoryStore.remove("endpoint_pool_dir")
        assertNull(directoryStore.get("endpoint_pool_dir"))
    }

    @Test
    fun `noop store never persists or throws`() {
        assertNull(NoOpEndpointPreferenceStore.get("endpoint_pool_none"))
        NoOpEndpointPreferenceStore.put("endpoint_pool_none", A)
        assertNull(NoOpEndpointPreferenceStore.get("endpoint_pool_none"))
        NoOpEndpointPreferenceStore.remove("endpoint_pool_none")
        assertNull(NoOpEndpointPreferenceStore.get("endpoint_pool_none"))
    }

    @Test
    fun `pool tolerates a throwing preference store defensively`() = runTest {
        val store = object : EndpointPreferenceStore {
            override fun get(key: String): String? = throw IllegalStateException("read failed")
            override fun put(key: String, value: String) = throw IllegalStateException("write failed")
            override fun remove(key: String) = throw IllegalStateException("remove failed")
        }
        val pool = SourceEndpointPool(
            sourceId = "throwing-store",
            candidates = listOf(A, B),
            store = store,
            clock = { 0L },
        )
        assertNull(pool.preferred())
        val attempts = mutableListOf<String>()
        val result = pool.execute { url ->
            attempts += url
            if (url == A) throw IOException("A down")
            "from-$url"
        }
        assertEquals("from-$B", result)
        assertEquals(listOf(A, B), attempts)
        assertEquals(B, pool.preferred())
        pool.reset()
        assertNull(pool.preferred())
    }

    private class FakeClock(var now: Long = 1_000_000L) {
        fun advance(ms: Long) {
            now += ms
        }
    }

    private class FakeEndpointPreferenceStore : EndpointPreferenceStore {
        val values = mutableMapOf<String, String>()
        val puts = mutableListOf<Pair<String, String>>()
        val removes = mutableListOf<String>()

        override fun get(key: String): String? = values[key]

        override fun put(key: String, value: String) {
            values[key] = value
            puts += key to value
        }

        override fun remove(key: String) {
            values.remove(key)
            removes += key
        }
    }

    private companion object {
        const val A = "https://a.example"
        const val B = "https://b.example"
        const val C = "https://c.example"
    }
}
