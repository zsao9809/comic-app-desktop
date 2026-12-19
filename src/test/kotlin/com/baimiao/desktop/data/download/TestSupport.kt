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

/**
 * Fake downloader whose downloads block on a gate until released, for deterministic concurrency tests.
 * It creates a `.part` file before blocking (to verify cleanup) and writes the final file after release.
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
        val bytes = "image:$imageUrl".toByteArray(Charsets.UTF_8)
        val finalFile = directory.resolve("$baseName.bin")
        Files.write(finalFile, bytes)
        Files.deleteIfExists(partFile)
        return DownloadedPage(finalFile, bytes.size.toLong())
    }
}

class TestEnv(
    tempFolder: TemporaryFolder,
    val source: FakeComicSource = FakeComicSource(),
    concurrency: Int = 2,
    downloader: PageDownloader? = null,
    sourcesOverride: Map<String, ComicSource>? = null,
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
        manager = if (downloader != null) {
            DownloadManager(
                scope = scope,
                store = store,
                sources = sourceMap,
                settingsStore = settings,
                paths = paths,
                httpClient = httpClient,
                downloader = downloader,
            )
        } else {
            DownloadManager(
                scope = scope,
                store = store,
                sources = sourceMap,
                settingsStore = settings,
                paths = paths,
                httpClient = httpClient,
            )
        }
    }

    override fun close() {
        runBlocking { runCatching { manager.shutdown() } }
        scope.cancel()
        runCatching { httpClient.dispatcher.executorService.shutdown() }
        runCatching { httpClient.connectionPool.evictAll() }
    }
}
