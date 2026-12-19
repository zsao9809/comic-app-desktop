package com.baimiao.desktop.data.source

import com.baimiao.desktop.core.model.EndpointProbeState
import com.baimiao.desktop.core.model.SourceEndpointProbe
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.CacheControl
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import kotlin.coroutines.resume

/**
 * Probes a single diagnostic endpoint with a lightweight GET request.
 *
 * Any HTTP response (including 4xx/5xx) is reported as [EndpointProbeState.Reachable] so the UI can
 * decide how to color it; only transport/URL failures become [EndpointProbeState.Failed].
 */
class SourceSpeedTester(
    private val client: OkHttpClient = defaultSourceHttpClient(),
    private val nanoClock: () -> Long = System::nanoTime,
    private val probeTimeoutMs: Long = 8_000L,
) {
    suspend fun probe(endpoint: SourceEndpointProbe): EndpointProbeState {
        val request = try {
            Request.Builder()
                .url(endpoint.url)
                .apply {
                    endpoint.headers.forEach { (name, value) -> header(name, value) }
                }
                .cacheControl(CacheControl.FORCE_NETWORK)
                .get()
                .build()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Throwable) {
            return EndpointProbeState.Failed(failureReason(error))
        }

        val probeClient = client.newBuilder()
            .callTimeout(probeTimeoutMs, TimeUnit.MILLISECONDS)
            .addInterceptor { chain ->
                val current = chain.request()
                if (current.header("User-Agent") == null) {
                    chain.proceed(current.newBuilder().header("User-Agent", DEFAULT_USER_AGENT).build())
                } else {
                    chain.proceed(current)
                }
            }
            .build()

        return suspendCancellableCoroutine { continuation ->
            val call = probeClient.newCall(request)
            continuation.invokeOnCancellation { runCatching { call.cancel() } }
            if (!continuation.isActive) {
                runCatching { call.cancel() }
            } else {
                val startedAtNanos = nanoClock()
                try {
                    call.enqueue(object : Callback {
                        override fun onFailure(call: Call, e: IOException) {
                            if (!continuation.isActive) return
                            continuation.resume(EndpointProbeState.Failed(failureReason(e, call)))
                        }

                        override fun onResponse(call: Call, response: Response) {
                            val elapsedNanos = nanoClock() - startedAtNanos
                            val latencyMs = (elapsedNanos / 1_000_000L).coerceAtLeast(0L)
                            val statusCode = response.code
                            runCatching { response.close() }
                            if (continuation.isActive) {
                                continuation.resume(EndpointProbeState.Reachable(latencyMs, statusCode))
                            }
                        }
                    })
                } catch (error: Throwable) {
                    if (continuation.isActive) {
                        continuation.resume(EndpointProbeState.Failed(failureReason(error)))
                    }
                }
            }
        }
    }

    private fun failureReason(error: Throwable, call: Call? = null): String = when {
        // OkHttp's callTimeout cancels the call; surface that as a timeout rather than a generic cancel.
        call?.isCanceled() == true -> "超时"
        error is SocketTimeoutException || error is InterruptedIOException -> "超时"
        error is UnknownHostException -> "域名解析失败"
        error is ConnectException -> "连接失败"
        error is SSLException -> "HTTPS/证书错误"
        error is IOException -> "网络错误"
        else -> "探测失败"
    }
}
