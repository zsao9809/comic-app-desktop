package com.baimiao.desktop.data.source

import com.baimiao.desktop.core.AppInfo
import com.baimiao.desktop.core.model.SourceException
import com.baimiao.desktop.core.model.asSourceException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerializationException
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.time.DateTimeException
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

val sourceJson: Json = Json {
    ignoreUnknownKeys = true
    coerceInputValues = true
    explicitNulls = false
    isLenient = true
    encodeDefaults = true
}

val DEFAULT_USER_AGENT = "Baimiao/${AppInfo.version} (Windows; +https://github.com/zsao9809/comic-app-desktop)"

fun defaultSourceHttpClient(userAgent: String = DEFAULT_USER_AGENT): OkHttpClient =
    OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .callTimeout(35, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .addInterceptor { chain ->
            val original = chain.request()
            val request = if (original.header("User-Agent") == null) {
                original.newBuilder().header("User-Agent", userAgent).build()
            } else {
                original
            }
            chain.proceed(request)
        }
        .build()

private const val MAX_SOURCE_BODY_BYTES = 16L * 1024L * 1024L
private const val ERROR_BODY_SNIPPET_BYTES = 4L * 1024L
private const val MAX_ERROR_SNIPPET_CHARS = 512
private const val MAX_RETRY_AFTER_SECONDS = 300L

/**
 * Executes an OkHttp call without blocking a coroutine thread; cancellation cancels the HTTP call.
 * HTTP failures are mapped to [SourceException] so business errors never look like empty pages.
 */
suspend fun OkHttpClient.awaitSourceText(request: Request): String =
    suspendCancellableCoroutine { continuation ->
        val call = newCall(request)
        continuation.invokeOnCancellation { runCatching { call.cancel() } }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (!continuation.isActive) return
                continuation.resumeWithException(e.asSourceException())
            }

            override fun onResponse(call: Call, response: Response) {
                try {
                    response.use { resp ->
                        val code = resp.code
                        val successful = resp.isSuccessful
                        val retryAfter = resp.header("Retry-After")
                        if (!successful) {
                            val snippet = try {
                                val bounded = readBoundedBody(
                                    body = resp.body,
                                    maxBytes = ERROR_BODY_SNIPPET_BYTES,
                                    keepPartial = true,
                                )
                                bounded.text.take(MAX_ERROR_SNIPPET_CHARS).takeIf { it.isNotBlank() }
                            } catch (_: CancellationException) {
                                if (!continuation.isActive) return
                                null
                            } catch (_: Throwable) {
                                null
                            }
                            val error: SourceException = when (code) {
                                404, 410 -> SourceException.NotFound()
                                429 -> SourceException.RateLimited(parseRetryAfterSeconds(retryAfter))
                                else -> SourceException.Http(code, snippet)
                            }
                            if (continuation.isActive) continuation.resumeWithException(error)
                            return
                        }

                        val bounded = try {
                            readBoundedBody(
                                body = resp.body,
                                maxBytes = MAX_SOURCE_BODY_BYTES,
                                keepPartial = false,
                            )
                        } catch (cancelled: CancellationException) {
                            if (continuation.isActive) continuation.resumeWithException(SourceException.Cancelled())
                            return
                        } catch (io: IOException) {
                            if (!continuation.isActive) return
                            val error = if (io is InterruptedIOException) {
                                SourceException.Timeout(io)
                            } else {
                                SourceException.Parse(io)
                            }
                            continuation.resumeWithException(error)
                            return
                        } catch (t: Throwable) {
                            if (!continuation.isActive) return
                            continuation.resumeWithException(SourceException.Parse(t))
                            return
                        }
                        if (!continuation.isActive) return
                        if (bounded.oversized) {
                            continuation.resumeWithException(
                                SourceException.Parse(
                                    IOException("Response body exceeds $MAX_SOURCE_BODY_BYTES bytes"),
                                ),
                            )
                            return
                        }
                        if (bounded.text.isBlank()) {
                            continuation.resumeWithException(SourceException.Parse())
                            return
                        }
                        continuation.resume(bounded.text)
                    }
                } catch (cancelled: CancellationException) {
                    if (continuation.isActive) continuation.resumeWithException(SourceException.Cancelled())
                } catch (source: SourceException) {
                    if (continuation.isActive) continuation.resumeWithException(source)
                } catch (io: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(io.asSourceException())
                } catch (t: Throwable) {
                    if (continuation.isActive) continuation.resumeWithException(t.asSourceException())
                }
            }
        })
    }

private class BoundedBody(val text: String, val oversized: Boolean)

private fun readBoundedBody(body: ResponseBody?, maxBytes: Long, keepPartial: Boolean): BoundedBody {
    if (body == null) return BoundedBody("", false)
    val limit = maxBytes + 1L
    val out = ByteArrayOutputStream()
    val chunk = ByteArray(8 * 1024)
    val input = body.byteStream()
    var total = 0L
    while (total < limit) {
        val want = minOf(chunk.size.toLong(), limit - total).toInt()
        val read = input.read(chunk, 0, want)
        if (read == -1) break
        if (read == 0) continue
        out.write(chunk, 0, read)
        total += read
    }
    val oversized = total > maxBytes
    if (oversized && !keepPartial) return BoundedBody("", true)
    val bytes = out.toByteArray()
    val usable = if (oversized) bytes.copyOf(maxBytes.toInt()) else bytes
    val charset = body.contentType()?.charset(Charsets.UTF_8) ?: Charsets.UTF_8
    return BoundedBody(String(usable, charset), oversized)
}

/**
 * Parses `Retry-After` as delta-seconds or an HTTP-date (IMF-fixdate/RFC 1123), clamped to 0..300s.
 * Returns null when the header is missing or unparseable.
 */
internal fun parseRetryAfterSeconds(header: String?, nowMillis: Long = System.currentTimeMillis()): Long? {
    val raw = header?.trim().orEmpty()
    if (raw.isEmpty()) return null
    raw.toLongOrNull()?.let { return it.coerceIn(0L, MAX_RETRY_AFTER_SECONDS) }
    if (raw.all { it.isDigit() }) return MAX_RETRY_AFTER_SECONDS
    if (raw.length > 1 && raw[0] == '-' && raw.substring(1).all { it.isDigit() }) return 0L
    if (raw.length > 1 && raw[0] == '+' && raw.substring(1).all { it.isDigit() }) return MAX_RETRY_AFTER_SECONDS
    val targetMillis = try {
        ZonedDateTime.parse(raw, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
    } catch (_: DateTimeException) {
        return null
    }
    val delta = targetMillis - nowMillis
    if (delta <= 0L) return 0L
    return ((delta + 999L) / 1000L).coerceAtMost(MAX_RETRY_AFTER_SECONDS)
}

/** Maps JSON decoder failures and guards a source call with the shared exception taxonomy. */
suspend fun <T> guardedSource(block: suspend () -> T): T {
    try {
        return block()
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (source: SourceException) {
        throw source
    } catch (parse: SerializationException) {
        throw SourceException.Parse(parse)
    } catch (illegal: IllegalArgumentException) {
        throw SourceException.Parse(illegal)
    } catch (throwable: Throwable) {
        throw throwable.asSourceException()
    }
}

inline fun <reified T> decodeSourceJson(text: String): T =
    try {
        sourceJson.decodeFromString<T>(text)
    } catch (e: SerializationException) {
        throw SourceException.Parse(e)
    } catch (e: IllegalArgumentException) {
        throw SourceException.Parse(e)
    }

fun Request.Builder.baimiaoLanguage(): Request.Builder = header("Accept-Language", "zh-CN,zh;q=0.9")

/**
 * Non-blocking MangaDex rate limiter using a monotonic clock. Cancellation while waiting is safe.
 */
class SourceRateLimiter(
    private val maxRequests: Int = 4,
    private val windowMillis: Long = 1_000L,
    private val nanoClock: () -> Long = System::nanoTime,
) {
    private val windowNanos = windowMillis * 1_000_000L
    private val mutex = Mutex()
    private val timestamps = ArrayDeque<Long>()

    suspend fun acquire() {
        if (maxRequests <= 0) return
        mutex.withLock {
            while (true) {
                val now = nanoClock()
                while (timestamps.isNotEmpty() && now - timestamps.first() >= windowNanos) {
                    timestamps.removeFirst()
                }
                if (timestamps.size < maxRequests) {
                    timestamps.addLast(now)
                    return
                }
                val oldest = timestamps.first()
                val waitNanos = (windowNanos - (now - oldest)).coerceAtLeast(1_000_000L)
                // delay is cancellable; holding the mutex is fine because it is released on cancellation.
                delay((waitNanos + 999_999L) / 1_000_000L)
            }
        }
    }
}
