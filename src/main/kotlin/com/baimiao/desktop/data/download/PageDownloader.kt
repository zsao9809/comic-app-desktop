package com.baimiao.desktop.data.download

import com.baimiao.desktop.core.AppPaths
import com.baimiao.desktop.core.model.SourceException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class DownloadedPage(
    val file: Path,
    val bytes: Long,
)

/** Non-retryable download failure whose [userMessage] is safe to show to the user as-is. */
class FatalDownloadException(
    val userMessage: String,
    cause: Throwable? = null,
) : Exception(userMessage, cause)

/**
 * Strategy used to fetch a single page image into [directory].
 *
 * Implementations write the final file (normally using [baseName] as file stem) and return its path
 * and byte size. Cancellation must throw [CancellationException] and leave no `*.part` file behind.
 */
interface PageDownloader {
    suspend fun download(imageUrl: String, directory: Path, baseName: String): DownloadedPage
}

fun defaultOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(15, TimeUnit.SECONDS)
    .readTimeout(30, TimeUnit.SECONDS)
    .writeTimeout(15, TimeUnit.SECONDS)
    .followRedirects(true)
    .followSslRedirects(true)
    .retryOnConnectionFailure(true)
    .build()

private const val USER_AGENT = "Baimiao/1.0 (Desktop; Offline Downloader)"
private const val ACCEPT_HEADER = "image/avif,image/webp,image/apng,image/*,*/*;q=0.8"

class OkHttpPageDownloader(
    private val httpClient: OkHttpClient,
    @Suppress("UNUSED_PARAMETER") paths: AppPaths,
    @Suppress("UNUSED_PARAMETER") clock: () -> Long = System::currentTimeMillis,
    private val maxBytes: Long = MAX_PAGE_BYTES,
    private val extraHeaders: (String) -> Map<String, String> = { emptyMap() },
) : PageDownloader {

    override suspend fun download(imageUrl: String, directory: Path, baseName: String): DownloadedPage {
        val url: HttpUrl = imageUrl.toHttpUrlOrNull()
            ?: throw SourceException.Unknown(IllegalArgumentException("Unsupported or invalid page URL: $imageUrl"))
        Files.createDirectories(directory)
        val partFile = directory.resolve("$baseName.part")
        deleteFileQuietly(partFile)
        val requestBuilder = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", ACCEPT_HEADER)
        for ((name, value) in extraHeaders(imageUrl)) {
            requestBuilder.header(name, value)
        }
        val request = requestBuilder.build()
        val call = httpClient.newCall(request)
        return coroutineScope {
            // Cancels the in-flight OkHttp call immediately when this coroutine is cancelled,
            // even while a blocking body read is in progress on the IO dispatcher.
            val cancelWatcher = launch(start = CoroutineStart.UNDISPATCHED) {
                try {
                    awaitCancellation()
                } finally {
                    try {
                        call.cancel()
                    } catch (_: Throwable) {
                    }
                }
            }
            try {
                val response = awaitResponse(call)
                response.use { resp ->
                    if (!resp.isSuccessful) {
                        throw SourceException.Http(resp.code)
                    }
                    val body = resp.body ?: throw SourceException.Network(IOException("Empty response body"))
                    val declaredLength = body.contentLength()
                    if (declaredLength > maxBytes) {
                        throw IOException("Page exceeds maximum size of $maxBytes bytes")
                    }
                    val written = writeBodyToPart(body, partFile)
                    val format = sniffFile(partFile)
                        ?: throw FatalDownloadException("这一页不是有效的图片数据")
                    val finalFile = directory.resolve("$baseName.${extension(format)}")
                    moveFileAtomically(partFile, finalFile)
                    DownloadedPage(finalFile, written)
                }
            } finally {
                cancelWatcher.cancel()
                deleteFileQuietly(partFile)
            }
        }
    }

    private suspend fun awaitResponse(call: Call): Response = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation {
            try {
                call.cancel()
            } catch (_: Throwable) {
            }
        }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) {
                    cont.resumeWithException(e)
                }
            }

            override fun onResponse(call: Call, response: Response) {
                cont.resume(response) { _, value, _ ->
                    try {
                        value.close()
                    } catch (_: Throwable) {
                    }
                }
            }
        })
    }

    private suspend fun writeBodyToPart(body: ResponseBody, partFile: Path): Long = withContext(Dispatchers.IO) {
        var written = 0L
        Files.newOutputStream(
            partFile,
            StandardOpenOption.CREATE,
            StandardOpenOption.TRUNCATE_EXISTING,
            StandardOpenOption.WRITE,
        ).use { output ->
            body.byteStream().use { input ->
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    ensureContextActive(coroutineContext)
                    val read = input.read(buffer)
                    if (read < 0) break
                    written += read.toLong()
                    if (written > maxBytes) {
                        throw IOException("Page exceeds maximum size of $maxBytes bytes")
                    }
                    output.write(buffer, 0, read)
                }
            }
            output.flush()
        }
        written
    }
}

private fun ensureContextActive(context: CoroutineContext) {
    val job = context[Job]
    if (job != null && !job.isActive) {
        throw CancellationException("Download cancelled")
    }
}

internal fun resolvePageExtension(url: HttpUrl, contentType: String?): String {
    val lastSegment = url.pathSegments.lastOrNull().orEmpty()
    val dot = lastSegment.lastIndexOf('.')
    if (dot >= 0 && dot < lastSegment.length - 1) {
        val fromPath = normalizePageExtension(lastSegment.substring(dot + 1))
        if (fromPath != null) return fromPath
    }
    val mime = contentType?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT)
    return when (mime) {
        "image/jpeg", "image/jpg", "image/pjpeg" -> "jpg"
        "image/png" -> "png"
        "image/gif" -> "gif"
        "image/webp" -> "webp"
        "image/avif" -> "avif"
        else -> "bin"
    }
}

private fun normalizePageExtension(raw: String): String? = when (raw.trim().lowercase(Locale.ROOT)) {
    "jpg", "jpeg" -> "jpg"
    "png" -> "png"
    "gif" -> "gif"
    "webp" -> "webp"
    "avif" -> "avif"
    "bin" -> "bin"
    else -> null
}
