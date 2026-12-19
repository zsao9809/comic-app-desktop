package com.baimiao.desktop

import coil3.ImageLoader
import coil3.PlatformContext
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import com.baimiao.desktop.core.AppPaths
import com.baimiao.desktop.core.power.KeepAwakeController
import com.baimiao.desktop.core.reader.ProgressCoordinator
import com.baimiao.desktop.core.reader.ProgressStore
import com.baimiao.desktop.data.CatalogService
import com.baimiao.desktop.data.backup.BackupService
import com.baimiao.desktop.data.db.AppDatabase
import com.baimiao.desktop.data.db.LibraryRepository
import com.baimiao.desktop.data.download.DownloadManager
import com.baimiao.desktop.data.download.DownloadStore
import com.baimiao.desktop.data.settings.SettingsStore
import com.baimiao.desktop.data.source.SourceRegistry
import com.baimiao.desktop.data.source.defaultSourceHttpClient
import com.baimiao.desktop.data.sync.SyncRecoveryStore
import com.baimiao.desktop.data.sync.SyncService
import com.baimiao.desktop.data.sync.webdav.OkHttpWebDavClient
import com.baimiao.desktop.data.sync.webdav.WebDavConfigStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okio.Path.Companion.toPath
import java.io.Closeable
import java.nio.file.Files

/**
 * Application-level wiring. Everything is local by default; optional WebDAV sync only runs when
 * the user explicitly triggers it on the sync page. No account or analytics lives here.
 */
class AppContainer private constructor(
    val paths: AppPaths,
    val scope: CoroutineScope,
) : Closeable {
    val settingsStore = SettingsStore(paths.settingsFile)
    val database = AppDatabase(paths.databaseFile)
    val library = LibraryRepository(database)
    val httpClient = defaultSourceHttpClient()
    private val downloadHttpClient = httpClient.newBuilder()
        .callTimeout(0, java.util.concurrent.TimeUnit.MILLISECONDS)
        .readTimeout(60, java.util.concurrent.TimeUnit.SECONDS)
        .build()
    val previewProvider: com.baimiao.desktop.data.source.PreviewSourceProvider? =
        com.baimiao.desktop.data.source.PreviewSourceProviderLoader.load()
    private val previewDependencies = com.baimiao.desktop.data.source.PreviewSourceDependencies(
        httpClient = httpClient,
        downloadHttpClient = downloadHttpClient,
        paths = paths,
        scope = scope,
    )
    val sources = SourceRegistry(httpClient, previewProvider, previewDependencies)
    val imageLoader: ImageLoader = buildImageLoader(paths, previewProvider, previewDependencies)
    val downloadStore = DownloadStore(paths.downloadsDatabaseFile)
    val downloadManager = DownloadManager(
        scope = scope,
        store = downloadStore,
        sources = sources.all.associateBy { it.id },
        settingsStore = settingsStore,
        paths = paths,
        httpClient = downloadHttpClient,
        extraImageHeaders = { url -> previewProvider?.imageRequestHeaders(url).orEmpty() },
    )
    val progressCoordinator = ProgressCoordinator(
        scope = scope,
        store = ProgressStore { update -> library.saveProgress(update) },
        onError = { update, error ->
            System.err.println("保存阅读进度失败（${update.chapterId}）：${error.message}")
        },
    )
    val catalog = CatalogService(
        sources = sources,
        library = library,
        downloads = downloadStore,
        progress = progressCoordinator,
    )
    val backupService = BackupService(library, settingsStore)
    val syncRecoveryStore = SyncRecoveryStore(paths.root.resolve("recovery"))
    val webDavConfigStore = WebDavConfigStore(paths.root.resolve("webdav.json"))
    val webDavClient = OkHttpWebDavClient()
    val syncService = SyncService(
        repository = library,
        webDavClient = webDavClient,
        configStore = webDavConfigStore,
        recoveryStore = syncRecoveryStore,
    )
    val keepAwake = KeepAwakeController()

    private var closed = false

    val currentVersion: String get() = com.baimiao.desktop.core.AppInfo.version

    suspend fun clearImageCache() {
        withContext(Dispatchers.IO) {
            imageLoader.memoryCache?.clear()
            imageLoader.diskCache?.clear()
        }
    }

    suspend fun imageCacheSizeBytes(): Long = withContext(Dispatchers.IO) {
        val dir = paths.imageCacheDir
        if (!Files.exists(dir)) return@withContext 0L
        runCatching {
            Files.walk(dir).use { stream ->
                stream.filter { Files.isRegularFile(it) }.mapToLong { runCatching { Files.size(it) }.getOrDefault(0L) }.sum()
            }
        }.getOrDefault(0L)
    }

    suspend fun shutdown() {
        if (closed) return
        closed = true
        runCatching { keepAwake.release() }
        runCatching { progressCoordinator.flushWithTimeout(4_000L) }
        runCatching { downloadManager.shutdown() }
        runCatching { imageLoader.shutdown() }
        runCatching { database.close() }
    }

    override fun close() {
        if (!closed) {
            closed = true
            runCatching { runBlocking { progressCoordinator.flushWithTimeout(4_000L) } }
            runCatching { runBlocking { downloadManager.shutdown() } }
            runCatching { imageLoader.shutdown() }
            runCatching { runBlocking { database.close() } }
        }
    }

    companion object {
        fun create(paths: AppPaths = AppPaths.resolve()): AppContainer {
            paths.ensureDirectories()
            val container = AppContainer(
                paths = paths,
                scope = CoroutineScope(SupervisorJob() + Dispatchers.Default),
            )
            runBlocking { container.downloadManager.start() }
            return container
        }

        private fun buildImageLoader(
            paths: AppPaths,
            previewProvider: com.baimiao.desktop.data.source.PreviewSourceProvider?,
            previewDependencies: com.baimiao.desktop.data.source.PreviewSourceDependencies,
        ): ImageLoader {
            val context = PlatformContext.INSTANCE
            val builder = ImageLoader.Builder(context)
                .memoryCache {
                    MemoryCache.Builder()
                        .maxSizePercent(context, 0.20)
                        .build()
                }
                .diskCache {
                    DiskCache.Builder()
                        .directory(paths.imageCacheDir.toString().toPath())
                        .maxSizeBytes(256L * 1024L * 1024L)
                        .build()
                }
            if (previewProvider != null) {
                previewProvider.configureImageLoader(builder, previewDependencies)
            }
            return builder.build()
        }
    }
}
