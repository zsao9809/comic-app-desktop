package com.baimiao.desktop.data.download

import com.baimiao.desktop.core.AppPaths
import com.baimiao.desktop.core.model.Chapter
import com.baimiao.desktop.core.model.ChapterListPage
import com.baimiao.desktop.core.model.Comic
import com.baimiao.desktop.core.model.ComicListPage
import com.baimiao.desktop.core.model.ComicPage
import com.baimiao.desktop.core.model.ComicSource
import com.baimiao.desktop.core.model.SearchFilters
import com.baimiao.desktop.core.model.SourceCapabilities
import com.baimiao.desktop.data.settings.SettingsStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertTrue
import org.junit.rules.TemporaryFolder
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.stream.Collectors

const val TEST_FREE_SPACE_BYTES: Long = 512L * 1024L * 1024L
const val TEST_MIB: Long = 1024L * 1024L

private fun withImageHeader(header: ByteArray, payload: String): ByteArray {
    val paddedHeader = if (header.size >= 12) header else header + ByteArray(12 - header.size)
    return paddedHeader + payload.toByteArray(Charsets.UTF_8)
}

fun validJpegBytes(payload: String = "jpeg"): ByteArray =
    withImageHeader(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()), payload)

fun validPngBytes(payload: String = "png"): ByteArray =
    withImageHeader(
        byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A),
        payload,
    )

fun validGifBytes(payload: String = "gif"): ByteArray =
    withImageHeader("GIF89a".toByteArray(Charsets.US_ASCII), payload)

fun validWebpBytes(payload: String = "webp"): ByteArray {
    val header = ByteArray(12)
    "RIFF".toByteArray(Charsets.US_ASCII).copyInto(header, 0)
    "WEBP".toByteArray(Charsets.US_ASCII).copyInto(header, 8)
    return withImageHeader(header, payload)
}

fun validAvifBytes(payload: String = "avif"): ByteArray {
    val header = byteArrayOf(0, 0, 0, 0x1C) +
        "ftyp".toByteArray(Charsets.US_ASCII) +
        "avif".toByteArray(Charsets.US_ASCII)
    return withImageHeader(header, payload)
}

class FakeComicSource(
    override val id: String = "test",
    override val name: String = "Test Source",
    override val description: String = "Test source for download tests",
    override val websiteUrl: String = "https://example.test",
    override val capabilities: SourceCapabilities = SourceCapabilities(),
    var pagesHandler: suspend (String, Boolean) -> List<ComicPage> = { _, _ -> emptyList() },
) : ComicSource {
    val pageRequests = CopyOnWriteArrayList<Pair<String, Boolean>>()

    override suspend fun popular(limit: Int, offset: Int): ComicListPage =
        throw UnsupportedOperationException("Not used in download tests")

    override suspend fun latest(limit: Int, offset: Int): ComicListPage =
        throw UnsupportedOperationException("Not used in download tests")

    override suspend fun search(filters: SearchFilters, limit: Int, offset: Int): ComicListPage =
        throw UnsupportedOperationException("Not used in download tests")

    override suspend fun detail(mangaId: String): Comic =
        throw UnsupportedOperationException("Not used in download tests")

    override suspend fun chapters(mangaId: String, offset: Int, limit: Int): ChapterListPage =
        throw UnsupportedOperationException("Not used in download tests")

    override suspend fun pages(chapterId: String, dataSaver: Boolean): List<ComicPage> {
        pageRequests.add(chapterId to dataSaver)
        return pagesHandler(chapterId, dataSaver)
    }
}

class FakeNetworkPolicy(initialUnmetered: Boolean = true) : DownloadNetworkPolicy {
    @Volatile
    var unmetered: Boolean = initialUnmetered

    override fun isUnmetered(): Boolean = unmetered
}

fun testComic(
    sourceId: String = "test",
    id: String = "comic-1",
    title: String = "测试漫画",
    coverUrl: String? = "https://example.test/cover.jpg",
): Comic = Comic(
    sourceId = sourceId,
    id = id,
    title = title,
    coverUrl = coverUrl,
)

fun testChapter(
    sourceId: String = "test",
    mangaId: String = "comic-1",
    id: String = "ch-1",
    title: String = "第 1 话",
    number: String? = "1",
    pageCount: Int = 1,
    externalUrl: String? = null,
): Chapter = Chapter(
    sourceId = sourceId,
    id = id,
    mangaId = mangaId,
    title = title,
    number = number,
    pageCount = pageCount,
    externalUrl = externalUrl,
)

suspend fun awaitUntil(
    timeoutMs: Long = 5_000,
    description: String = "condition",
    condition: suspend () -> Boolean,
) {
    val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
    while (System.nanoTime() < deadline) {
        if (condition()) return
        delay(15)
    }
    assertTrue("Timed out waiting for $description", condition())
}

fun listPartFiles(root: Path): List<Path> {
    if (!Files.isDirectory(root)) return emptyList()
    val stream = Files.walk(root)
    try {
        return stream
            .filter { Files.isRegularFile(it) && it.fileName.toString().endsWith(".part") }
            .collect(Collectors.toList<Path>())
    } finally {
        stream.close()
    }
}

fun listAllFiles(root: Path): List<Path> {
    if (!Files.isDirectory(root)) return emptyList()
    val stream = Files.walk(root)
    try {
        return stream
            .filter { Files.isRegularFile(it) }
            .collect(Collectors.toList<Path>())
    } finally {
        stream.close()
    }
}

/**
 * Fake downloader whose downloads block on a gate until released, for deterministic concurrency tests.
 * It creates a `.part` file before blocking (to verify cleanup) and writes a valid final image after release.
 */
class GatedPageDownloader : PageDownloader {
    private val lock = Any()
    private val started = mutableListOf<String>()
    private val waiting = mutableListOf<CompletableDeferred<Unit>>()
    private var active = 0
    private var maxActive = 0

    @Volatile
    var autoRelease: Boolean = false

    val startedUrls: List<String> get() = synchronized(lock) { started.toList() }
    val activeCount: Int get() = synchronized(lock) { active }
    val maxActiveCount: Int get() = synchronized(lock) { maxActive }

    fun releaseAll() {
        val gates = synchronized(lock) { waiting.filter { !it.isCompleted } }
        gates.forEach { it.complete(Unit) }
    }

    override suspend fun download(imageUrl: String, directory: Path, baseName: String): DownloadedPage {
        Files.createDirectories(directory)
        val partFile = directory.resolve("$baseName.part")
        Files.write(partFile, byteArrayOf(1, 2, 3))
        val gate = CompletableDeferred<Unit>()
        synchronized(lock) {
            started += imageUrl
            active++
            if (active > maxActive) maxActive = active
            waiting += gate
        }
        try {
            if (!autoRelease) {
                gate.await()
            }
        } finally {
            synchronized(lock) {
                active--
                waiting.remove(gate)
            }
        }
        val bytes = validJpegBytes("image:$imageUrl")
        val finalFile = directory.resolve("$baseName.jpg")
        Files.write(finalFile, bytes)
        Files.deleteIfExists(partFile)
        return DownloadedPage(finalFile, bytes.size.toLong())
    }
}

/**
 * Scriptable fake downloader. [behavior] can throw or return a custom [DownloadedPage]; returning null
 * falls back to writing a valid JPEG for that URL/attempt. Attempt counts are tracked per URL.
 */
class RecordingPageDownloader(
    var behavior: (imageUrl: String, attempt: Int, directory: Path, baseName: String) -> DownloadedPage? =
        { _, _, _, _ -> null },
) : PageDownloader {
    private val lock = Any()
    private val attempts = mutableMapOf<String, Int>()
    val startedUrls = CopyOnWriteArrayList<String>()

    val attemptsByUrl: Map<String, Int> get() = synchronized(lock) { attempts.toMap() }
    val totalAttempts: Int get() = synchronized(lock) { attempts.values.sum() }

    override suspend fun download(imageUrl: String, directory: Path, baseName: String): DownloadedPage {
        val attempt = synchronized(lock) {
            val next = (attempts[imageUrl] ?: 0) + 1
            attempts[imageUrl] = next
            next
        }
        startedUrls += imageUrl
        val custom = behavior(imageUrl, attempt, directory, baseName)
        if (custom != null) return custom
        Files.createDirectories(directory)
        val bytes = validJpegBytes("download:$imageUrl#$attempt")
        val finalFile = directory.resolve("$baseName.jpg")
        Files.write(finalFile, bytes)
        return DownloadedPage(finalFile, bytes.size.toLong())
    }
}

class TestEnv(
    tempFolder: TemporaryFolder,
    val source: FakeComicSource = FakeComicSource(),
    concurrency: Int = 2,
    downloader: PageDownloader? = null,
    sourcesOverride: Map<String, ComicSource>? = null,
    networkPolicy: DownloadNetworkPolicy = AlwaysUnmeteredPolicy,
    freeSpaceProvider: () -> Long = { TEST_FREE_SPACE_BYTES },
    retryPolicy: DownloadRetryPolicy = DownloadRetryPolicy(delay = { _ -> }),
    extraImageHeaders: (String) -> Map<String, String> = { emptyMap() },
    networkPollIntervalMs: Long = 25L,
) : AutoCloseable {
    val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .writeTimeout(5, TimeUnit.SECONDS)
        .build()
    val paths: AppPaths
    val settings: SettingsStore
    val store: DownloadStore
    val manager: DownloadManager

    init {
        val root = tempFolder.newFolder().toPath()
        paths = AppPaths(root)
        paths.ensureDirectories()
        settings = SettingsStore(paths.settingsFile)
        if (concurrency != 2) {
            settings.update { it.copy(downloadConcurrency = concurrency) }
        }
        store = DownloadStore(paths.downloadsDatabaseFile)
        val sourceMap: Map<String, ComicSource> = sourcesOverride ?: mapOf(source.id to source)
        manager = DownloadManager(
            scope = scope,
            store = store,
            sources = sourceMap,
            settingsStore = settings,
            paths = paths,
            httpClient = httpClient,
            downloader = downloader,
            networkPolicy = networkPolicy,
            freeSpaceProvider = freeSpaceProvider,
            retryPolicy = retryPolicy,
            extraImageHeaders = extraImageHeaders,
            networkPollIntervalMs = networkPollIntervalMs,
        )
    }

    override fun close() {
        runBlocking { runCatching { manager.shutdown() } }
        scope.cancel()
        runCatching { httpClient.dispatcher.executorService.shutdown() }
        runCatching { httpClient.connectionPool.evictAll() }
    }
}
