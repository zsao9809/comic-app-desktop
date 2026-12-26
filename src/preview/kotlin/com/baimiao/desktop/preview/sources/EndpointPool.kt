package com.baimiao.desktop.preview.sources

import com.baimiao.desktop.core.model.SourceException
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

/**
 * Tiny preference backend used by [SourceEndpointPool] to remember the last healthy endpoint.
 *
 * Implementations are expected to be cheap, synchronous and non-throwing; the pool still guards
 * calls defensively so a broken store can never break source requests. Only endpoint URL
 * preferences (keyed as `endpoint_pool_<sourceId>`) belong here, never credentials or cookies.
 */
internal interface EndpointPreferenceStore {
    fun get(key: String): String?
    fun put(key: String, value: String)
    fun remove(key: String)
}

internal object NoOpEndpointPreferenceStore : EndpointPreferenceStore {
    override fun get(key: String): String? = null

    override fun put(key: String, value: String) = Unit

    override fun remove(key: String) = Unit
}

/**
 * JSON-file-backed [EndpointPreferenceStore] storing every key in one JSON object map
 * (`{"endpoint_pool_<sourceId>": "<baseUrl>"}`).
 *
 * Each operation is synchronized on this instance, re-reads the file, and writes atomically via a
 * temp file plus replace so a crash or partial write cannot corrupt other sources' preferences.
 * Parent directories are created on demand. All I/O and parse failures are silent: reads return
 * `null` (or an empty map) and writes are best effort, so a broken disk never breaks requests.
 */
internal class FileEndpointPreferenceStore(
    private val file: Path,
) : EndpointPreferenceStore {
    private val lock = Any()

    override fun get(key: String): String? = synchronized(lock) {
        loadLocked()[key]
    }

    override fun put(key: String, value: String) {
        synchronized(lock) {
            try {
                val values = loadLocked()
                values[key] = value
                writeLocked(values)
            } catch (_: Exception) {
                // Preference persistence is best effort; never break source requests.
            }
        }
    }

    override fun remove(key: String) {
        synchronized(lock) {
            try {
                val values = loadLocked()
                if (values.remove(key) != null) {
                    writeLocked(values)
                }
            } catch (_: Exception) {
                // Preference persistence is best effort; never break source requests.
            }
        }
    }

    private fun loadLocked(): MutableMap<String, String> {
        return try {
            if (!Files.exists(file)) return mutableMapOf()
            val text = Files.readString(file, StandardCharsets.UTF_8)
            if (text.isBlank()) return mutableMapOf()
            val root = Json.parseToJsonElement(text) as? JsonObject ?: return mutableMapOf()
            val values = LinkedHashMap<String, String>()
            for ((key, element) in root) {
                val primitive = element as? JsonPrimitive ?: continue
                if (primitive.isString) {
                    values[key] = primitive.content
                }
            }
            values
        } catch (_: Exception) {
            mutableMapOf()
        }
    }

    private fun writeLocked(values: Map<String, String>) {
        val jsonText = buildJsonObject {
            for ((key, value) in values) {
                put(key, JsonPrimitive(value))
            }
        }.toString()
        val target = file.toAbsolutePath()
        val parent = target.parent
        if (parent != null) {
            Files.createDirectories(parent)
        }
        val tmp = if (parent != null) {
            Files.createTempFile(parent, ".preview-source-endpoints-", ".tmp")
        } else {
            Files.createTempFile("preview-source-endpoints-", ".tmp")
        }
        try {
            Files.writeString(tmp, jsonText, StandardCharsets.UTF_8)
            try {
                Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            runCatching { Files.deleteIfExists(tmp) }
        }
    }
}

/**
 * Multi-endpoint failover pool for preview sources.
 *
 * Tries the last healthy [preferred] endpoint first, falls back through the configured
 * [candidates] in order, and only uses endpoints that recently failed (still cooling down) after
 * every healthy candidate has failed. A successful endpoint becomes preferred and is persisted in
 * [store]. [SourceException.NotFound] means the host answered correctly and content is genuinely
 * absent, so it never cools the host down; it only moves on to the next mirror.
 *
 * Each candidate attempt is bounded by [attemptTimeoutMs] and the whole call by [totalTimeoutMs].
 * Caller cancellation (including an enclosing `withTimeout`) is always propagated untouched.
 * [reset] increments a generation so completions from requests that started before the reset never
 * write back a stale preferred endpoint or cooldown.
 */
internal class SourceEndpointPool(
    private val sourceId: String,
    candidates: List<String>,
    private val store: EndpointPreferenceStore = NoOpEndpointPreferenceStore,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000L },
    private val attemptTimeoutMs: Long = 8_000L,
    private val totalTimeoutMs: Long = 20_000L,
    private val baseCooldownMs: Long = 60_000L,
    private val maxCooldownMs: Long = 10 * 60_000L,
) {
    private val endpoints: List<String> = candidates.distinct()
    private val preferenceKey: String = "endpoint_pool_$sourceId"
    private val lock = Any()
    private val failures = mutableMapOf<String, FailureRecord>()
    private var preferredUrl: String? = null
    private var generation: Long = 0L

    init {
        require(endpoints.isNotEmpty()) { "SourceEndpointPool requires at least one candidate" }
        val persisted = runCatching { store.get(preferenceKey) }.getOrNull()
        preferredUrl = persisted?.takeIf { it in endpoints }
    }

    fun candidates(): List<String> = endpoints

    fun preferred(): String? = synchronized(lock) { preferredUrl }

    fun reset() {
        synchronized(lock) {
            generation++
            failures.clear()
            preferredUrl = null
            runCatching { store.remove(preferenceKey) }
        }
    }

    suspend fun <T> execute(block: suspend (baseUrl: String) -> T): T {
        val (ordered, attemptGeneration) = synchronized(lock) {
            orderedCandidatesLocked() to generation
        }
        val startedAtMs = clock()
        val startedAtNanos = System.nanoTime()
        var lastError: Throwable? = null
        var notFound: SourceException.NotFound? = null

        for (baseUrl in ordered) {
            val elapsedMs = maxOf(
                (clock() - startedAtMs).coerceAtLeast(0L),
                ((System.nanoTime() - startedAtNanos) / 1_000_000L).coerceAtLeast(0L),
            )
            val remainingMs = totalTimeoutMs - elapsedMs
            if (remainingMs <= 0L) break

            val attemptBudgetMs = minOf(attemptTimeoutMs, remainingMs)
            if (attemptBudgetMs <= 0L) break

            try {
                val result = withTimeout(attemptBudgetMs) {
                    block(baseUrl)
                }
                markSuccess(baseUrl, attemptGeneration)
                return result
            } catch (timeout: TimeoutCancellationException) {
                // A timeout from the attempt budget is a host failure; an outer cancellation
                // (caller cancel or enclosing withTimeout) must propagate untouched.
                currentCoroutineContext().ensureActive()
                lastError = SourceException.Timeout(timeout)
                markFailure(baseUrl, attemptGeneration)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (missing: SourceException.NotFound) {
                // The host answered: content is missing here, not the host's fault. Keep the
                // missing result only if no candidate hit a real failure, and never cool the host.
                notFound = missing
            } catch (error: Exception) {
                lastError = error
                markFailure(baseUrl, attemptGeneration)
            }
        }

        throw lastError ?: notFound ?: SourceException.Timeout()
    }

    private fun orderedCandidatesLocked(): List<String> {
        val now = clock()
        val preferred = preferredUrl?.takeIf { it in endpoints }
        val active = ArrayList<String>(endpoints.size)
        val cooling = ArrayList<Pair<String, Long>>()

        if (preferred != null) {
            val cooldownUntil = failures[preferred]?.cooldownUntilMs
            if (cooldownUntil == null || cooldownUntil <= now) {
                active += preferred
            } else {
                cooling += preferred to cooldownUntil
            }
        }
        for (url in endpoints) {
            if (url == preferred) continue
            val cooldownUntil = failures[url]?.cooldownUntilMs
            if (cooldownUntil == null || cooldownUntil <= now) {
                active += url
            } else {
                cooling += url to cooldownUntil
            }
        }
        cooling.sortBy { it.second }
        return active + cooling.map { it.first }
    }

    private fun markSuccess(url: String, attemptGeneration: Long) {
        synchronized(lock) {
            if (attemptGeneration != generation) return
            failures.remove(url)
            if (preferredUrl != url) {
                preferredUrl = url
                runCatching { store.put(preferenceKey, url) }
            }
        }
    }

    private fun markFailure(url: String, attemptGeneration: Long) {
        synchronized(lock) {
            if (attemptGeneration != generation) return
            val previousFailures = failures[url]?.failureCount ?: 0
            val failureCount = previousFailures + 1
            failures[url] = FailureRecord(
                failureCount = failureCount,
                cooldownUntilMs = clock() + cooldownFor(failureCount),
            )
        }
    }

    private fun cooldownFor(failureCount: Int): Long {
        val cap = maxCooldownMs.coerceAtLeast(0L)
        var cooldown = baseCooldownMs.coerceIn(0L, cap)
        var doublings = (failureCount - 1).coerceAtLeast(0)
        while (doublings > 0 && cooldown < cap) {
            cooldown = if (cooldown > cap / 2) cap else cooldown * 2
            doublings--
        }
        return cooldown
    }

    private data class FailureRecord(
        val failureCount: Int,
        val cooldownUntilMs: Long,
    )
}
