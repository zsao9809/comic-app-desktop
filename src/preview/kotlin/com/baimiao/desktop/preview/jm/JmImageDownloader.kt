package com.baimiao.desktop.preview.jm

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Narrow view of image-host health used by [JmImageDownloader].
 * [JmDomainManager] is adapted to this interface; it also lets tests inject deterministic hosts.
 */
interface JmImageHostHealth {
    fun orderedImageHosts(exclude: Set<String> = emptySet()): List<String>
    fun nextImageHost(exclude: Set<String> = emptySet()): String?
    fun markImageSuccess(host: String, latencyMs: Long)
    fun markImageFailure(host: String, retryAfterMs: Long = 0L)
}

private class DomainManagerImageHosts(private val domains: JmDomainManager) : JmImageHostHealth {
    override fun orderedImageHosts(exclude: Set<String>): List<String> = domains.orderedImageHosts(exclude)
    override fun nextImageHost(exclude: Set<String>): String? = domains.nextImageHost(exclude)
    override fun markImageSuccess(host: String, latencyMs: Long) = domains.markImageSuccess(host, latencyMs)
    override fun markImageFailure(host: String, retryAfterMs: Long) = domains.markImageFailure(host, retryAfterMs)
}

/**
 * Downloads raw JM image bytes with dynamic image-host selection.
 *
 * Candidate hosts come from [JmImageHostHealth]'s current health ranking; each failed attempt
 * cools that host and tries the next best one, within a bounded attempt count and total time
 * budget. Successful downloads report their latency back so healthy hosts stay sticky.
 *
 * Ported from Android `JmImageDownloader.kt`; [JmDomainManager] is expected to expose
 * `orderedImageHosts` / `nextImageHost` / `markImageSuccess` / `markImageFailure`.
 */
class JmImageDownloader internal constructor(
    private val client: OkHttpClient,
    private val hosts: JmImageHostHealth,
    private val clock: () -> Long = System::currentTimeMillis,
    private val urlFor: (host: String, path: String) -> String = { host, path -> "https://$host$path" },
    private val maxAttempts: Int = MAX_ATTEMPTS,
    private val maxBytes: Int = MAX_IMAGE_BYTES,
    private val totalTimeoutMs: Long = TOTAL_TIMEOUT_MS,
) {
    constructor(
        client: OkHttpClient,
        domains: JmDomainManager,
        clock: () -> Long = System::currentTimeMillis,
    ) : this(
        client = client,
        hosts = DomainManagerImageHosts(domains),
        clock = clock,
        urlFor = { host, path -> "https://$host$path" },
        maxAttempts = MAX_ATTEMPTS,
        maxBytes = MAX_IMAGE_BYTES,
        totalTimeoutMs = TOTAL_TIMEOUT_MS,
    )

    /**
     * Downloads [target] and returns the raw image bytes, or null when no usable image could be
     * fetched. A 404 (or an unexpected 4xx) stops immediately without touching host health;
     * network errors, 403/408/429/5xx and non-image 200 bodies fail over within [maxAttempts].
     */
    suspend fun download(target: JmImageRequest): ByteArray? = withTimeoutOrNull(totalTimeoutMs) {
        val tried = HashSet<String>()
        var attempt = 0
        while (attempt < maxAttempts) {
            attempt++
            val host = hosts.nextImageHost(tried) ?: return@withTimeoutOrNull null
            tried += host

            val request = Request.Builder()
                .url(urlFor(host, target.path))
                .header("user-agent", JmImageHeaders.USER_AGENT)
                .header("x-requested-with", JmImageHeaders.X_REQUESTED_WITH)
                .header("referer", JmImageHeaders.REFERER)
                .header("accept", JmImageHeaders.IMAGE_ACCEPT)
                .build()

            val started = clock()
            val response = try {
                client.newCall(request).awaitImageBytes(maxBytes)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: IOException) {
                hosts.markImageFailure(host)
                continue
            }
            val elapsed = (clock() - started).coerceAtLeast(0L)

            when {
                response.code in 200..299 -> {
                    val bytes = response.bytes
                    if (bytes != null && bytes.isNotEmpty() && JmImageCodec.looksLikeImage(bytes)) {
                        hosts.markImageSuccess(host, elapsed)
                        return@withTimeoutOrNull bytes
                    }
                    // Empty/oversized body, or a blocking/error page served with HTTP 200.
                    hosts.markImageFailure(host)
                }
                response.code == 404 -> return@withTimeoutOrNull null
                response.code == 403 || response.code == 408 || response.code == 429 || response.code in 500..599 -> {
                    hosts.markImageFailure(host, response.retryAfterMs ?: 0L)
                }
                else -> return@withTimeoutOrNull null
            }
        }
        null
    }

    companion object {
        const val MAX_ATTEMPTS: Int = 3
        const val MAX_IMAGE_BYTES: Int = 20 * 1024 * 1024
        const val TOTAL_TIMEOUT_MS: Long = 30_000L
        const val RETRY_AFTER_MAX_MS: Long = 5L * 60L * 1_000L
    }
}

private data class JmImageHttpResponse(
    val code: Int,
    val bytes: ByteArray?,
    val retryAfterMs: Long?,
)

/** Runs this OkHttp call off the coroutine thread; cancelling the coroutine cancels the call. */
private suspend fun Call.awaitImageBytes(maxBytes: Int): JmImageHttpResponse =
    suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { runCatching { cancel() } }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (!continuation.isCancelled) {
                    continuation.resumeWithException(e)
                }
            }

            override fun onResponse(call: Call, response: Response) {
                val result = runCatching {
                    response.use { resp ->
                        val code = resp.code
                        val retryAfterMs = resp.imageRetryAfterMsOrNull()
                        val bytes = if (code in 200..299) {
                            readLimitedBody(resp.body, maxBytes)
                        } else {
                            ByteArray(0)
                        }
                        JmImageHttpResponse(code = code, bytes = bytes, retryAfterMs = retryAfterMs)
                    }
                }
                if (continuation.isCancelled) return
                result.fold(
                    onSuccess = { continuation.resume(it) },
                    onFailure = { continuation.resumeWithException(it) },
                )
            }
        })
    }

/** Reads the body in bounded chunks; returns null when it exceeds [maxBytes]. */
private fun readLimitedBody(body: ResponseBody?, maxBytes: Int): ByteArray? {
    if (body == null) return ByteArray(0)
    val contentLength = body.contentLength()
    if (contentLength > maxBytes) return null
    val initialCapacity = if (contentLength in 0..(1024 * 1024)) contentLength.toInt() else 16 * 1024
    val output = ByteArrayOutputStream(initialCapacity)
    val input = body.byteStream()
    val buffer = ByteArray(16 * 1024)
    var total = 0
    while (true) {
        val read = input.read(buffer)
        if (read == -1) break
        total += read
        if (total > maxBytes) return null
        output.write(buffer, 0, read)
    }
    return output.toByteArray()
}

/** Parses an integer-seconds `Retry-After` header; HTTP-date values are ignored. */
private fun Response.imageRetryAfterMsOrNull(): Long? {
    val raw = header("Retry-After")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val seconds = raw.toLongOrNull() ?: return null
    if (seconds <= 0L) return null
    return TimeUnit.SECONDS.toMillis(seconds).coerceAtMost(JmImageDownloader.RETRY_AFTER_MAX_MS)
}
