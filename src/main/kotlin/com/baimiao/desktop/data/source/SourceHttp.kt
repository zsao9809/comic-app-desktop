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
import java.io.IOException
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

const val DEFAULT_USER_AGENT = "Baimiao/${AppInfo.version} (Windows; +https://github.com/zsao9809/comic-app-desktop)"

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
                        val body = resp.body?.string().orEmpty()
                        if (!resp.isSuccessful) {
                            val error: SourceException = when (resp.code) {
                                404 -> SourceException.NotFound()
                                429 -> SourceException.RateLimited(resp.header("Retry-After")?.trim()?.toLongOrNull())
                                else -> SourceException.Http(resp.code, body.take(512).takeIf { it.isNotBlank() })
                            }
                            if (continuation.isActive) continuation.resumeWithException(error)
                            return
                        }
                        if (body.isBlank()) {
                            if (continuation.isActive) continuation.resumeWithException(SourceException.Parse())
                            return
                        }
                        if (continuation.isActive) continuation.resume(body)
                    }
                } catch (cancelled: CancellationException) {
                    if (continuation.isActive) continuation.resumeWithException(SourceException.Cancelled())
                } catch (io: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(io.asSourceException())
                } catch (t: Throwable) {
                    if (continuation.isActive) continuation.resumeWithException(t.asSourceException())
                }
            }
        })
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
