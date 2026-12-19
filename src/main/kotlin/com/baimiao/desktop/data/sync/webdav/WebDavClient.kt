package com.baimiao.desktop.data.sync.webdav

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

interface WebDavClient {
    suspend fun testConnection(config: WebDavConfig)

    /** Returns the UTF-8 file text, or null when the remote file does not exist (HTTP 404). */
    suspend fun download(config: WebDavConfig): String?

    /** Recursively ensures `remoteDir` exists (MKCOL) and then overwrites the remote file (PUT). */
    suspend fun upload(config: WebDavConfig, text: String)

    companion object {
        const val MAX_PACKAGE_BYTES: Long = 32L * 1024L * 1024L
    }
}

/** Default WebDAV HTTP client: no redirects, 15s connect / 30s read / 60s write / 120s call. */
fun defaultWebDavHttpClient(): OkHttpClient =
    OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .callTimeout(120, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

class OkHttpWebDavClient(
    httpClient: OkHttpClient = defaultWebDavHttpClient(),
    private val maxPackageBytes: Long = WebDavClient.MAX_PACKAGE_BYTES,
) : WebDavClient {
    private val client: OkHttpClient = httpClient.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    override suspend fun testConnection(config: WebDavConfig) {
        val normalized = WebDavPaths.normalize(config)
        val url = serverUrl(normalized)
        val optionsCode = executeStatus(
            newRequest(normalized, url).method("OPTIONS", null).build(),
        )
        if (optionsCode in 200..299) return
        if (optionsCode == 405 || optionsCode == 501) {
            val propfindCode = executeStatus(
                newRequest(normalized, url)
                    .method("PROPFIND", null)
                    .header("Depth", "0")
                    .build(),
            )
            if (propfindCode in 200..299) return
            throw httpFailure(propfindCode, "测试连接")
        }
        throw httpFailure(optionsCode, "测试连接")
    }

    override suspend fun download(config: WebDavConfig): String? {
        val normalized = WebDavPaths.normalize(config)
        val url = WebDavPaths.fileUrl(normalized)
        return awaitCall(newRequest(normalized, url).get().build()) { response ->
            when (response.code) {
                404 -> null
                200 -> readPackageText(response)
                else -> throw httpFailure(response.code, "下载同步文件")
            }
        }
    }

    override suspend fun upload(config: WebDavConfig, text: String) {
        val normalized = WebDavPaths.normalize(config)
        val bytes = text.toByteArray(Charsets.UTF_8)
        if (bytes.size.toLong() > maxPackageBytes) {
            throw WebDavException(TOO_LARGE_MESSAGE)
        }
        val directories = WebDavPaths.directoryUrls(normalized)
        for (index in directories.indices) {
            ensureDirectory(normalized, directories, index, retries = 0)
        }
        val fileUrl = WebDavPaths.fileUrl(normalized)
        val request = newRequest(normalized, fileUrl)
            .put(bytes.toRequestBody(JSON_MEDIA_TYPE))
            .build()
        val code = executeStatus(request)
        if (code == 200 || code == 201 || code == 204) return
        throw httpFailure(code, "上传同步文件")
    }

    private suspend fun ensureDirectory(
        config: WebDavConfig,
        directories: List<HttpUrl>,
        index: Int,
        retries: Int,
    ) {
        val request = newRequest(config, directories[index]).method("MKCOL", null).build()
        when (val code = executeStatus(request)) {
            201, 405 -> return
            409 -> {
                if (index == 0 || retries >= MAX_MKCOL_RETRIES) {
                    throw WebDavException(
                        "创建远程目录失败（HTTP 409）：父目录不存在，请检查 WebDAV 地址或权限。",
                    )
                }
                ensureDirectory(config, directories, index - 1, retries = 0)
                ensureDirectory(config, directories, index, retries = retries + 1)
            }
            else -> throw httpFailure(code, "创建远程目录")
        }
    }

    private fun readPackageText(response: Response): String {
        val body = response.body ?: return ""
        val declaredLength = body.contentLength()
        if (declaredLength > maxPackageBytes) {
            throw WebDavException(TOO_LARGE_MESSAGE)
        }
        val input = body.byteStream()
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        var total = 0L
        while (true) {
            val remaining = maxPackageBytes - total
            val maxRead = if (remaining >= buffer.size.toLong()) buffer.size else (remaining + 1).toInt()
            val read = input.read(buffer, 0, maxRead)
            if (read == -1) break
            total += read
            if (total > maxPackageBytes) {
                throw WebDavException(TOO_LARGE_MESSAGE)
            }
            output.write(buffer, 0, read)
        }
        return decodeUtf8Strict(output.toByteArray())
    }

    private fun decodeUtf8Strict(bytes: ByteArray): String {
        val decoder = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        return try {
            decoder.decode(ByteBuffer.wrap(bytes)).toString()
        } catch (e: CharacterCodingException) {
            throw WebDavException("同步文件不是有效的 UTF-8 文本。", e)
        }
    }

    private fun newRequest(config: WebDavConfig, url: HttpUrl): Request.Builder =
        Request.Builder()
            .url(url)
            .header("Authorization", Credentials.basic(config.username, config.password, Charsets.UTF_8))
            .header("Accept", "application/json")

    private fun serverUrl(config: WebDavConfig): HttpUrl =
        config.serverUrl.toHttpUrlOrNull()
            ?: throw WebDavException("WebDAV 地址格式不正确，请检查地址。")

    private suspend fun executeStatus(request: Request): Int =
        awaitCall(request) { response -> response.code }

    private suspend fun <T> awaitCall(request: Request, handler: (Response) -> T): T =
        suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation {
                runCatching { call.cancel() }
            }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (!continuation.isActive) return
                    continuation.resumeWithException(mapNetworkFailure(e))
                }

                override fun onResponse(call: Call, response: Response) {
                    val result = try {
                        response.use { resp -> handler(resp) }
                    } catch (e: WebDavException) {
                        if (continuation.isActive) continuation.resumeWithException(e)
                        return
                    } catch (e: IOException) {
                        if (continuation.isActive) continuation.resumeWithException(mapNetworkFailure(e))
                        return
                    } catch (e: Exception) {
                        if (continuation.isActive) {
                            continuation.resumeWithException(
                                WebDavException("处理 WebDAV 响应失败。", e),
                            )
                        }
                        return
                    }
                    if (continuation.isActive) continuation.resume(result)
                }
            })
        }

    private companion object {
        const val MAX_MKCOL_RETRIES = 1
        const val TOO_LARGE_MESSAGE = "同步文件过大（超过 32 MiB）。"
        val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}

private fun httpFailure(code: Int, action: String): WebDavException = when {
    code == 401 -> WebDavException("WebDAV 认证失败（HTTP 401），请检查用户名和密码或应用专用密码。")
    code == 403 -> WebDavException("WebDAV 权限不足（HTTP 403），请检查账号权限或应用专用密码。")
    code == 404 -> WebDavException("WebDAV 找不到资源（HTTP 404），请检查 WebDAV 地址或远程目录。")
    code in 300..399 -> WebDavException("WebDAV 服务器返回重定向（HTTP $code），已停止跟随，请检查 WebDAV 地址是否正确。")
    code in 500..599 -> WebDavException("WebDAV 服务端错误（HTTP $code），请稍后重试。")
    else -> WebDavException("WebDAV ${action}失败（HTTP $code）。")
}

private fun mapNetworkFailure(e: IOException): WebDavException = when (e) {
    is SocketTimeoutException -> WebDavException("连接 WebDAV 超时，请检查网络后重试。", e)
    is InterruptedIOException -> WebDavException("连接 WebDAV 超时，请检查网络后重试。", e)
    is UnknownHostException -> WebDavException("无法解析 WebDAV 服务器地址，请检查网络和地址。", e)
    is ConnectException -> WebDavException("无法连接到 WebDAV 服务器，请检查网络和地址。", e)
    is SSLException -> WebDavException("WebDAV 服务器 HTTPS 证书校验失败，请检查地址和系统时间。", e)
    else -> WebDavException("WebDAV 网络请求失败，请检查网络后重试。", e)
}
