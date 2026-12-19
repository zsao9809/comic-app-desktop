package com.baimiao.desktop.data.update

import com.baimiao.desktop.core.AppInfo
import com.baimiao.desktop.data.source.DEFAULT_USER_AGENT
import com.baimiao.desktop.data.source.defaultSourceHttpClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

sealed interface UpdateCheckResult {
    data class UpToDate(val currentVersion: String, val latestVersion: String) : UpdateCheckResult
    data class UpdateAvailable(
        val currentVersion: String,
        val latestVersion: String,
        val latestTag: String,
        val releaseUrl: String,
        val notes: String? = null,
    ) : UpdateCheckResult
    data class Failed(val message: String) : UpdateCheckResult
}

/**
 * Checks the latest GitHub release of the desktop app (metadata only; no silent installation).
 */
class UpdateChecker(
    private val httpClient: OkHttpClient = defaultSourceHttpClient(),
    private val repository: String = "zsao9809/comic-app-desktop",
    private val clock: () -> Long = System::currentTimeMillis,
    private val apiBaseUrl: String = "https://api.github.com",
) {
    suspend fun check(currentVersion: String): UpdateCheckResult {
        val request = try {
            Request.Builder()
                .url("${apiBaseUrl.trimEnd('/')}/repos/$repository/releases/latest")
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .get()
                .build()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: Throwable) {
            return UpdateCheckResult.Failed(NETWORK_FAILURE_MESSAGE)
        }

        val response = try {
            httpClient.awaitUpdateResponse(request)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (error: IOException) {
            return UpdateCheckResult.Failed(NETWORK_FAILURE_MESSAGE)
        } catch (error: Throwable) {
            return UpdateCheckResult.Failed(NETWORK_FAILURE_MESSAGE)
        }

        if (response.code == 404) {
            return UpdateCheckResult.Failed(
                "未找到公开的发布信息（HTTP 404）。仓库可能为私有或尚未发布 Release，请打开发布页查看。",
            )
        }
        if (response.code !in 200..299) {
            return UpdateCheckResult.Failed("检查更新失败（HTTP ${response.code}），请稍后重试。")
        }

        val root = try {
            Json.parseToJsonElement(response.body) as? JsonObject
        } catch (error: Exception) {
            null
        } ?: return UpdateCheckResult.Failed(PARSE_FAILURE_MESSAGE)

        val latestTag = root.stringField("tag_name")?.trim().orEmpty()
        if (latestTag.isEmpty()) return UpdateCheckResult.Failed(PARSE_FAILURE_MESSAGE)
        val latestVersion = latestTag.trim().removePrefix("v").removePrefix("V")

        val rawReleaseUrl = root.stringField("html_url")?.trim().orEmpty()
        val releaseUrl = rawReleaseUrl.ifBlank { "${AppInfo.repositoryUrl}/releases/tag/$latestTag" }
        val notes = root.stringField("body")
            ?.takeIf { it.isNotBlank() }
            ?.let { if (it.length > MAX_NOTES_LENGTH) it.take(MAX_NOTES_LENGTH) else it }

        val current = parseVersion(currentVersion)
        val latest = parseVersion(latestVersion)
        return if (compareVersions(latest, current) > 0) {
            UpdateCheckResult.UpdateAvailable(
                currentVersion = currentVersion,
                latestVersion = latestVersion,
                latestTag = latestTag,
                releaseUrl = releaseUrl,
                notes = notes,
            )
        } else {
            UpdateCheckResult.UpToDate(
                currentVersion = currentVersion,
                latestVersion = latestVersion,
            )
        }
    }

    private suspend fun OkHttpClient.awaitUpdateResponse(request: Request): UpdateHttpResponse {
        val requestClient = newBuilder()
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
            val call = requestClient.newCall(request)
            continuation.invokeOnCancellation { runCatching { call.cancel() } }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (!continuation.isActive) return
                    continuation.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    try {
                        val fetched = response.use { resp ->
                            val code = resp.code
                            // Non-2xx bodies are never read so huge error pages are not buffered/logged.
                            val body = if (resp.isSuccessful) resp.body?.string().orEmpty() else ""
                            UpdateHttpResponse(code, body)
                        }
                        if (continuation.isActive) continuation.resume(fetched)
                    } catch (error: IOException) {
                        if (continuation.isActive) continuation.resumeWithException(error)
                    } catch (error: Throwable) {
                        if (continuation.isActive) continuation.resumeWithException(error)
                    }
                }
            })
        }
    }

    private fun JsonObject.stringField(name: String): String? {
        val element = this[name] ?: return null
        val primitive = element as? JsonPrimitive ?: return null
        if (!primitive.isString) return null
        return primitive.content
    }

    private fun parseVersion(raw: String): SemanticVersion {
        val cleaned = raw.trim().removePrefix("v").removePrefix("V")
        val numeric = cleaned.substringBefore('-').trim()
        val parts = if (numeric.isEmpty()) emptyList() else numeric.split('.')
        fun segment(index: Int): Int {
            val text = parts.getOrNull(index)?.trim().orEmpty()
            if (text.isEmpty() || !text.all { it.isDigit() }) return 0
            return text.toIntOrNull() ?: 0
        }
        return SemanticVersion(segment(0), segment(1), segment(2))
    }

    private fun compareVersions(latest: SemanticVersion, current: SemanticVersion): Int = when {
        latest.major != current.major -> latest.major.compareTo(current.major)
        latest.minor != current.minor -> latest.minor.compareTo(current.minor)
        else -> latest.patch.compareTo(current.patch)
    }

    private data class SemanticVersion(val major: Int, val minor: Int, val patch: Int)

    private class UpdateHttpResponse(val code: Int, val body: String)

    companion object {
        private const val NETWORK_FAILURE_MESSAGE = "检查更新失败，请检查网络后再试。"
        private const val PARSE_FAILURE_MESSAGE = "检查更新失败：返回数据无法解析。"
        private const val MAX_NOTES_LENGTH = 4_000
    }
}
