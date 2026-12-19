package com.baimiao.desktop.preview.jm

import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request

/** Persisted health snapshot for one API or image host. */
@Serializable
internal data class HostHealth(
    /** Consecutive failures; reset to 0 by the next success. */
    val failures: Int = 0,
    /** Wall-clock time (ms) until which the host should be avoided; 0 when not cooling. */
    val cooldownUntil: Long = 0L,
    /** Exponential moving average of successful request latencies; kept across failures. */
    val latencyEwmaMs: Double = 0.0,
    val latencySamples: Int = 0,
    val lastSuccessAt: Long = 0L,
    val lastFailureAt: Long = 0L,
)

/** Whole persisted state of [JmDomainManager], stored as one JSON file. */
@Serializable
internal data class JmPersistedState(
    val apiDomains: List<String> = emptyList(),
    val imageDomains: List<String> = emptyList(),
    val discoveredAt: Long = 0L,
    val apiProbedAt: Long = 0L,
    val apiHealth: Map<String, HostHealth> = emptyMap(),
    val imageHealth: Map<String, HostHealth> = emptyMap(),
)

/**
 * Keeps API and image domains healthy.
 *
 * Candidate lists have three layers: built-in seeds from [JmConstants], hosts from the official
 * domain-server files (refreshed at most once per [JmConstants.DISCOVERY_TTL_MS], persisted), and
 * hosts registered from `/setting` (`base_url` / `img_host`).
 *
 * API and image hosts have separate persisted health maps and are ranked in three tiers:
 * 1. healthy hosts (not cooling, no failures, succeeded at least once) by EWMA latency ascending;
 * 2. trial/unknown hosts (not cooling, never succeeded or still carrying failures), with
 *    never-attempted hosts in stored order first and previously attempted hosts after them;
 * 3. cooling hosts by earliest cooldown end as a last-resort fallback.
 *
 * Every mutation is persisted as JSON to [storageFile] with an atomic rename so a warm start keeps
 * the measured health. Persistence failures are silent and never break browsing.
 */
class JmDomainManager(
    private val storageFile: Path,
    private val clock: () -> Long = System::currentTimeMillis,
    discoveryClient: OkHttpClient? = null,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val lock = Any()
    private val apiHealth = HashMap<String, HostHealth>()
    private val imageHealth = HashMap<String, HostHealth>()
    private val discoveryMutex = Mutex()

    @Volatile
    private var discoveryClient: OkHttpClient? = discoveryClient
    private var refreshJob: Job? = null
    private var discoveredAt: Long
    private var apiProbedAt: Long
    private var apiDomains: List<String>
    private var imageDomains: List<String>

    init {
        val stored = loadPersisted()
        discoveredAt = stored.discoveredAt
        apiProbedAt = stored.apiProbedAt
        apiDomains = stored.apiDomains
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .ifEmpty { JmConstants.API_DOMAINS }
        imageDomains = stored.imageDomains
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .ifEmpty { JmConstants.IMAGE_DOMAINS }
        val now = clock()
        var dropped = loadHealth(apiHealth, stored.apiHealth, apiDomains, now)
        dropped = loadHealth(imageHealth, stored.imageHealth, imageDomains, now) || dropped
        if (dropped) {
            synchronized(lock) { persistStateLocked() }
        }
    }

    fun apiCandidates(): List<String> = synchronized(lock) { apiDomains }

    fun imageCandidates(): List<String> = synchronized(lock) { imageDomains }

    fun orderedApiHosts(exclude: Set<String> = emptySet()): List<String> = synchronized(lock) {
        orderHosts(apiDomains, apiHealth, exclude, clock())
    }

    fun orderedImageHosts(exclude: Set<String> = emptySet()): List<String> = synchronized(lock) {
        orderHosts(imageDomains, imageHealth, exclude, clock())
    }

    fun nextApiDomain(exclude: Set<String> = emptySet()): String? =
        orderedApiHosts(exclude).firstOrNull()

    fun nextImageHost(exclude: Set<String> = emptySet()): String? =
        orderedImageHosts(exclude).firstOrNull()

    fun markApiSuccess(host: String, latencyMs: Long) {
        synchronized(lock) {
            apiHealth[host] = nextSuccessHealth(apiHealth[host], latencyMs, clock())
            persistStateLocked()
        }
    }

    fun markApiFailure(host: String, retryAfterMs: Long = 0L) {
        synchronized(lock) {
            apiHealth[host] = nextFailureHealth(apiHealth[host], retryAfterMs, clock())
            persistStateLocked()
        }
    }

    fun markImageSuccess(host: String, latencyMs: Long) {
        synchronized(lock) {
            imageHealth[host] = nextSuccessHealth(imageHealth[host], latencyMs, clock())
            persistStateLocked()
        }
    }

    fun markImageFailure(host: String, retryAfterMs: Long = 0L) {
        synchronized(lock) {
            imageHealth[host] = nextFailureHealth(imageHealth[host], retryAfterMs, clock())
            persistStateLocked()
        }
    }

    fun isCoolingApi(host: String): Boolean {
        val now = clock()
        return synchronized(lock) { (apiHealth[host]?.cooldownUntil ?: 0L) > now }
    }

    fun apiProbeDue(now: Long = clock()): Boolean = synchronized(lock) {
        now - apiProbedAt >= JmConstants.API_PROBE_INTERVAL_MS
    }

    fun markApiProbed(now: Long = clock()) {
        synchronized(lock) {
            apiProbedAt = now
            persistStateLocked()
        }
    }

    fun registerApiDomain(raw: String?) {
        val host = hostOf(raw) ?: return
        synchronized(lock) {
            if (apiDomains.contains(host)) return
            apiDomains = (listOf(host) + apiDomains).distinct()
            persistStateLocked()
        }
    }

    fun registerImageDomain(raw: String?) {
        val host = hostOf(raw) ?: return
        synchronized(lock) {
            if (imageDomains.contains(host)) return
            imageDomains = (listOf(host) + imageDomains).distinct()
            persistStateLocked()
        }
    }

    /** Drops discovered image hosts and all image health counters, restoring the built-in seeds. */
    fun resetImageHealth() {
        synchronized(lock) {
            imageHealth.clear()
            imageDomains = JmConstants.IMAGE_DOMAINS
            persistStateLocked()
        }
    }

    /** Refreshes the official API host list at most once per [JmConstants.DISCOVERY_TTL_MS]. */
    suspend fun ensureFresh() {
        refreshDiscovery(force = false)
    }

    /**
     * Refreshes the official API host list using [httpClient], bypassing the TTL once. The client is
     * also remembered for later [ensureFresh]/[ensureFreshAsync] calls.
     */
    suspend fun refreshFromDomainServer(httpClient: OkHttpClient) {
        discoveryClient = httpClient
        refreshDiscovery(force = true)
    }

    /** Injects the OkHttp client used for background domain discovery. */
    fun attachHttpClient(httpClient: OkHttpClient) {
        discoveryClient = httpClient
    }

    /** Starts domain discovery in [scope] when the TTL expired; never suspends the caller. */
    fun ensureFreshAsync(scope: CoroutineScope) {
        if (!discoveryDue()) return
        synchronized(lock) {
            if (!discoveryDueLocked() || refreshJob?.isActive == true) return
            refreshJob = scope.launch { ensureFresh() }
        }
    }

    private suspend fun refreshDiscovery(force: Boolean) {
        if (!force && !discoveryDue()) return
        discoveryMutex.withLock {
            if (!force && !discoveryDue()) return
            val discovered = discover()
            val now = clock()
            synchronized(lock) {
                discoveredAt = now
                if (discovered.isNotEmpty()) {
                    apiDomains = (discovered + apiDomains).distinct()
                }
                persistStateLocked()
            }
        }
    }

    private fun discoveryDue(): Boolean = synchronized(lock) { discoveryDueLocked() }

    private fun discoveryDueLocked(): Boolean =
        clock() - discoveredAt >= JmConstants.DISCOVERY_TTL_MS

    private suspend fun discover(): List<String> {
        for (url in JmConstants.DOMAIN_SERVER_URLS) {
            val body = fetchDomainList(url) ?: continue
            val parsed = parseDomainList(body) ?: continue
            return parsed
        }
        return emptyList()
    }

    private suspend fun fetchDomainList(url: String): String? = try {
        withTimeoutOrNull(JmConstants.DISCOVERY_REQUEST_TIMEOUT_MS) {
            val request = Request.Builder()
                .url(url)
                .header("user-agent", JmConstants.USER_AGENT)
                .build()
            val response = discoveryHttpClient().newCall(request).awaitText()
            if (response.code in 200..299) response.body else null
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    private fun discoveryHttpClient(): OkHttpClient {
        discoveryClient?.let { return it }
        val created = OkHttpClient.Builder()
            .connectTimeout(JmConstants.API_CONNECT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .readTimeout(JmConstants.API_READ_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .writeTimeout(JmConstants.API_WRITE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .callTimeout(JmConstants.API_CALL_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .build()
        return synchronized(lock) {
            discoveryClient ?: created.also { discoveryClient = it }
        }
    }

    private fun parseDomainList(body: String): List<String>? {
        val encoded = body.trim().filter { it.code in 33..126 }
        if (encoded.isEmpty()) return null
        val plain = runCatching { JmCrypto.decryptDomainList(encoded) }.getOrNull() ?: return null
        val element = runCatching { json.parseToJsonElement(plain) }.getOrNull()
        val root = element as? JsonObject ?: return null
        val servers = root["Server"] as? JsonArray ?: return null
        val hosts = servers.mapNotNull { element ->
            (element as? JsonPrimitive)?.content?.trim()?.takeIf { it.isNotBlank() }
        }
        if (hosts.isEmpty()) return null
        return hosts.mapNotNull { hostOf(it) }
    }

    private fun orderHosts(
        candidates: List<String>,
        health: Map<String, HostHealth>,
        exclude: Set<String>,
        now: Long,
    ): List<String> {
        val pool = candidates.withIndex()
            .filter { (_, host) -> host !in exclude }
            .map { (index, host) -> RankedHost(host, health[host] ?: HostHealth(), index) }
        if (pool.isEmpty()) return emptyList()

        val healthy = ArrayList<RankedHost>()
        val unknown = ArrayList<RankedHost>()
        val trial = ArrayList<RankedHost>()
        val cooling = ArrayList<RankedHost>()

        for (entry in pool) {
            val entryHealth = entry.health
            when {
                entryHealth.cooldownUntil > now -> cooling += entry
                entryHealth.failures == 0 && entryHealth.lastSuccessAt > 0L -> healthy += entry
                entryHealth.lastSuccessAt == 0L && entryHealth.lastFailureAt == 0L -> unknown += entry
                else -> trial += entry
            }
        }

        healthy.sortWith(compareBy({ it.health.latencyEwmaMs }, { it.index }))
        unknown.sortBy { it.index }
        trial.sortWith(
            compareBy({ it.health.failures }, { it.health.lastFailureAt }, { it.index }),
        )
        cooling.sortWith(compareBy({ it.health.cooldownUntil }, { it.index }))

        return buildList(pool.size) {
            healthy.forEach { add(it.host) }
            unknown.forEach { add(it.host) }
            trial.forEach { add(it.host) }
            cooling.forEach { add(it.host) }
        }
    }

    private fun nextSuccessHealth(previous: HostHealth?, latencyMs: Long, now: Long): HostHealth {
        val prev = previous ?: HostHealth()
        var ewma = prev.latencyEwmaMs
        var samples = prev.latencySamples
        if (latencyMs > 0L) {
            val sample = latencyMs.toDouble()
            ewma = if (samples == 0) {
                sample
            } else {
                val alpha = JmConstants.LATENCY_EWMA_ALPHA
                alpha * sample + (1 - alpha) * ewma
            }
            samples += 1
        }
        return prev.copy(
            failures = 0,
            cooldownUntil = 0L,
            latencyEwmaMs = ewma,
            latencySamples = samples,
            lastSuccessAt = now,
        )
    }

    private fun nextFailureHealth(previous: HostHealth?, retryAfterMs: Long, now: Long): HostHealth {
        val prev = previous ?: HostHealth()
        val failures = prev.failures + 1
        val exponent = (failures - 1).coerceIn(0, 20)
        val backoff = (JmConstants.FAILURE_COOLDOWN_BASE_MS shl exponent)
            .coerceAtMost(JmConstants.FAILURE_COOLDOWN_MAX_MS)
        val retryAfter = if (retryAfterMs > 0L) {
            retryAfterMs.coerceAtMost(JmConstants.RETRY_AFTER_MAX_MS)
        } else {
            0L
        }
        val cooldown = maxOf(backoff, retryAfter)
        return prev.copy(
            failures = failures,
            cooldownUntil = now + cooldown,
            lastFailureAt = now,
        )
    }

    private fun loadHealth(
        target: HashMap<String, HostHealth>,
        decoded: Map<String, HostHealth>,
        candidates: List<String>,
        now: Long,
    ): Boolean {
        val allowed = candidates.toSet()
        var dropped = false
        for ((host, health) in decoded) {
            val lastActivity = maxOf(health.lastSuccessAt, health.lastFailureAt)
            val expired = lastActivity > 0L &&
                now - lastActivity > JmConstants.HEALTH_RETENTION_MS
            if (host !in allowed || expired) {
                dropped = true
            } else {
                target[host] = health
            }
        }
        return dropped
    }

    private fun loadPersisted(): JmPersistedState {
        if (!Files.exists(storageFile)) return JmPersistedState()
        return try {
            val text = Files.readString(storageFile, StandardCharsets.UTF_8)
            if (text.isBlank()) JmPersistedState()
            else json.decodeFromString(JmPersistedState.serializer(), text)
        } catch (_: Exception) {
            JmPersistedState()
        }
    }

    private fun persistStateLocked() {
        val state = JmPersistedState(
            apiDomains = apiDomains,
            imageDomains = imageDomains,
            discoveredAt = discoveredAt,
            apiProbedAt = apiProbedAt,
            apiHealth = apiHealth.toMap(),
            imageHealth = imageHealth.toMap(),
        )
        writeState(state)
    }

    private fun writeState(state: JmPersistedState) {
        try {
            val jsonText = json.encodeToString(JmPersistedState.serializer(), state)
            val target = storageFile.toAbsolutePath()
            val parent = target.parent
            if (parent != null) Files.createDirectories(parent)
            val tmp = if (parent != null) {
                Files.createTempFile(parent, ".jm-domains-", ".tmp")
            } else {
                Files.createTempFile("jm-domains-", ".tmp")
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
        } catch (_: Exception) {
            // Persistence is best effort; a read-only/full disk must never break browsing.
        }
    }

    private fun hostOf(raw: String?): String? {
        val value = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val withoutScheme = value.substringAfter("://", value)
        val host = withoutScheme.substringBefore('/').substringBefore('?').substringBefore('#')
        return host.takeIf { it.isNotBlank() && it.contains('.') }
    }

    private data class RankedHost(
        val host: String,
        val health: HostHealth,
        val index: Int,
    )
}
