package com.baimiao.desktop.data.download

import com.baimiao.desktop.core.AppPaths
import com.baimiao.desktop.core.model.Chapter
import com.baimiao.desktop.core.model.Comic
import com.baimiao.desktop.core.model.ComicSource
import com.baimiao.desktop.core.model.SourceErrorMessages
import com.baimiao.desktop.core.model.SourceException
import com.baimiao.desktop.data.settings.SettingsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.IOException
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path
import java.nio.file.Paths
import java.sql.SQLException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.CoroutineContext

/**
 * Offline chapter downloader.
 *
 * - Persists tasks/pages in [DownloadStore].
 * - Runs at most `settings.downloadConcurrency` (1..4) chapter jobs concurrently, reacting to settings changes live.
 * - Never loses verified pages: pausing, shutdown, concurrency reduction and retries all resume from persisted DONE pages.
 *
 * Construction does not start any work; call [start] once (AppContainer does this).
 */
class DownloadManager(
    private val scope: CoroutineScope,
    private val store: DownloadStore,
    private val sources: Map<String, ComicSource>,
    private val settingsStore: SettingsStore,
    private val paths: AppPaths,
    @Suppress("UNUSED_PARAMETER") httpClient: OkHttpClient = defaultOkHttpClient(),
    clock: () -> Long = System::currentTimeMillis,
    private val downloader: PageDownloader = OkHttpPageDownloader(httpClient, paths, clock),
) {
    private val mutex = Mutex()
    private val refreshMutex = Mutex()
    private val activeJobs = mutableMapOf<Long, Job>()
    private var started = false
    private var shuttingDown = false
    private var settingsJob: Job? = null

    private val _tasks = MutableStateFlow<List<DownloadTask>>(emptyList())
    val tasks: StateFlow<List<DownloadTask>> = _tasks.asStateFlow()

    private val _lastMessage = MutableStateFlow<String?>(null)
    val lastMessage: StateFlow<String?> = _lastMessage.asStateFlow()

    // ---------------------------------------------------------------------
    // Public API
    // ---------------------------------------------------------------------

    suspend fun start() {
        var proceed = false
        mutex.withLock {
            if (!started) {
                store.recoverInterrupted()
                cleanupPartFiles(paths.downloadsDir)
                shuttingDown = false
                started = true
                proceed = true
            }
        }
        if (!proceed) return
        refresh()
        ensureSettingsCollector()
        schedule()
    }

    /**
     * Enqueues a chapter for offline download. Returns the persisted task id, or null when the source/chapter
     * does not support offline download (external chapter, unreadable, unknown source, or source capability off).
     * Re-enqueueing an existing chapter returns the existing task id and never resets verified pages.
     */
    suspend fun enqueue(comic: Comic, chapter: Chapter): Long? {
        val source = sources[comic.sourceId]
        if (source == null || !source.capabilities.supportsDownload || !chapter.isReadable) {
            _lastMessage.value = "该章节暂不支持离线下载。"
            return null
        }
        val taskId = store.enqueueTask(comic, chapter)
        refresh()
        schedule()
        return taskId
    }

    suspend fun pause(taskId: Long) {
        val paused = store.pause(taskId)
        val job = mutex.withLock { activeJobs[taskId] }
        if (paused) {
            job?.cancel()
        }
        refresh()
        schedule()
    }

    suspend fun resume(taskId: Long) {
        val resumed = store.transition(
            id = taskId,
            allowedFrom = setOf(DownloadState.PAUSED),
            to = DownloadState.QUEUED,
        )
        if (resumed) {
            refresh()
            schedule()
        }
    }

    suspend fun retry(taskId: Long) {
        val retried = store.transition(
            id = taskId,
            allowedFrom = setOf(DownloadState.FAILED),
            to = DownloadState.QUEUED,
        )
        if (retried) {
            refresh()
            schedule()
        }
    }

    suspend fun delete(taskId: Long) {
        val task = store.getTask(taskId)
        val job = mutex.withLock {
            // Move a claimable task out of the queue first, so no scheduler pass can pick it up while we tear it down.
            store.pause(taskId)
            activeJobs.remove(taskId)
        }
        job?.cancel()
        withContext(NonCancellable) {
            job?.join()
            store.deleteTask(taskId)
            if (task != null) {
                deleteDirectoryQuietly(chapterDirectory(paths, task.sourceId, task.comicId, task.chapterId))
            }
            refresh()
        }
        schedule()
    }

    /**
     * Returns the persisted page list with local file info for offline-first reading.
     * Returns null when no page list has been saved for this chapter yet.
     */
    suspend fun localPages(sourceId: String, comicId: String, chapterId: String): List<LocalPage>? {
        val pages = store.findTaskPages(sourceId, comicId, chapterId)
        if (pages.isEmpty()) return null
        return pages.map { page ->
            val path = page.localPath
                ?.takeIf { it.isNotBlank() }
                ?.let { raw -> try { Paths.get(raw) } catch (_: Throwable) { null } }
            var valid = false
            if (page.state == PageState.DONE && path != null) {
                valid = try {
                    Files.isRegularFile(path) && Files.size(path) > 0L
                } catch (_: Throwable) {
                    false
                }
            }
            LocalPage(
                index = page.pageIndex,
                imageUrl = page.imageUrl,
                localFile = if (valid) path else null,
                downloaded = valid,
            )
        }
    }

    /**
     * Stops scheduling, requeues active downloads for the next start, cancels workers, removes `*.part` files,
     * waits for workers to finish and refreshes [tasks].
     */
    suspend fun shutdown() {
        val (jobs, collector) = mutex.withLock {
            started = false
            shuttingDown = true
            val activeCollector = settingsJob
            settingsJob = null
            activeJobs.values.toList() to activeCollector
        }
        collector?.cancel()
        withContext(NonCancellable) {
            collector?.join()
            store.pauseAllActiveForShutdown()
            for (job in jobs) {
                job.cancel()
            }
            for (job in jobs) {
                job.join()
            }
            mutex.withLock { activeJobs.clear() }
            cleanupPartFiles(paths.downloadsDir)
            refresh()
        }
    }

    /** Polls until no QUEUED/DOWNLOADING tasks remain and no worker job is active, or until [timeoutMs] elapses. */
    suspend fun awaitIdle(timeoutMs: Long = 15_000) {
        val safeTimeout = if (timeoutMs < 0) 0 else timeoutMs
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(safeTimeout)
        while (true) {
            val hasActive = mutex.withLock { activeJobs.isNotEmpty() }
            val pending = store.listTasks().any {
                it.state == DownloadState.QUEUED || it.state == DownloadState.DOWNLOADING
            }
            if (!hasActive && !pending) return
            if (System.nanoTime() >= deadline) return
            delay(20)
        }
    }

    suspend fun refresh() {
        refreshMutex.withLock {
            _tasks.value = store.listTasks()
        }
    }

    fun clearMessage() {
        _lastMessage.value = null
    }

    // ---------------------------------------------------------------------
    // Scheduling / concurrency
    // ---------------------------------------------------------------------

    private suspend fun ensureSettingsCollector() {
        mutex.withLock {
            if (!started || shuttingDown) return@withLock
            if (settingsJob?.isActive == true) return@withLock
            settingsJob = scope.launch {
                settingsStore.state
                    .map { it.downloadConcurrency.coerceIn(1, 4) }
                    .distinctUntilChanged()
                    .collect { limit ->
                        try {
                            applyConcurrencyLimit(limit)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Throwable) {
                            // Keep observing settings even if one reschedule attempt failed transiently.
                        }
                    }
            }
        }
    }

    private suspend fun applyConcurrencyLimit(rawLimit: Int) {
        val limit = rawLimit.coerceIn(1, 4)
        val excess = mutableListOf<Pair<Long, Job>>()
        mutex.withLock {
            if (!started || shuttingDown) return@withLock
            val overflow = activeJobs.size - limit
            if (overflow > 0) {
                activeJobs.entries
                    .sortedByDescending { it.key }
                    .take(overflow)
                    .forEach { excess += it.key to it.value }
            }
        }
        var changed = false
        for ((taskId, job) in excess) {
            val requeued = store.transition(
                id = taskId,
                allowedFrom = setOf(DownloadState.DOWNLOADING),
                to = DownloadState.QUEUED,
            )
            if (requeued) {
                job.cancel()
                changed = true
            }
        }
        if (changed) refresh()
        schedule()
    }

    private suspend fun schedule() {
        mutex.withLock {
            if (!started || shuttingDown) return@withLock
            val limit = settingsStore.current.downloadConcurrency.coerceIn(1, 4)
            while (activeJobs.size < limit) {
                val claimed = store.claimNextQueued() ?: break
                if (activeJobs.containsKey(claimed.id)) {
                    // The previous job for this task is still winding down after a requeue; release the claim.
                    store.transition(
                        id = claimed.id,
                        allowedFrom = setOf(DownloadState.DOWNLOADING),
                        to = DownloadState.QUEUED,
                    )
                    break
                }
                val job = scope.launch {
                    val selfJob = requireNotNull(currentCoroutineContext()[Job]) { "Download worker requires a Job" }
                    runTask(claimed, selfJob)
                }
                activeJobs[claimed.id] = job
                if (job.isCompleted) {
                    // Scope was already cancelled/inactive; do not leak the slot or leave the task DOWNLOADING.
                    if (activeJobs[claimed.id] === job) {
                        activeJobs.remove(claimed.id)
                    }
                    store.transition(
                        id = claimed.id,
                        allowedFrom = setOf(DownloadState.DOWNLOADING),
                        to = DownloadState.QUEUED,
                    )
                    break
                }
            }
        }
        refresh()
    }

    // ---------------------------------------------------------------------
    // Worker
    // ---------------------------------------------------------------------

    private suspend fun runTask(task: DownloadTask, selfJob: Job) {
        val taskId = task.id
        val directory = chapterDirectory(paths, task.sourceId, task.comicId, task.chapterId)
        try {
            ensureActive(currentCoroutineContext())
            val initial = store.getTask(taskId)
            if (initial == null || initial.state != DownloadState.DOWNLOADING) return

            var pages = store.getTaskPages(taskId)
            if (pages.isEmpty()) {
                ensureActive(currentCoroutineContext())
                if (store.getTask(taskId)?.state != DownloadState.DOWNLOADING) return
                val source = sources[task.sourceId]
                if (source == null || !source.capabilities.supportsDownload) {
                    throw SourceException.NotFound()
                }
                val dataSaver = settingsStore.current.reader.dataSaver
                val fetched = source.pages(task.chapterId, dataSaver = dataSaver)
                ensureActive(currentCoroutineContext())
                if (fetched.isEmpty()) throw SourceException.NotFound()
                if (store.getTask(taskId)?.state != DownloadState.DOWNLOADING) return
                store.setPageList(taskId, fetched)
                pages = store.getTaskPages(taskId)
                if (pages.isEmpty()) throw SourceException.NotFound()
                refresh()
            }

            for (page in pages) {
                ensureActive(currentCoroutineContext())
                if (store.getTask(taskId)?.state != DownloadState.DOWNLOADING) return
                if (isAlreadyDownloaded(page)) continue

                val baseName = pageBaseName(page.pageIndex)
                val partFile = directory.resolve("$baseName.part")
                deleteFileQuietly(partFile)
                val downloaded = try {
                    downloader.download(page.imageUrl, directory, baseName)
                } catch (e: CancellationException) {
                    deleteFileQuietly(partFile)
                    throw e
                } catch (e: Throwable) {
                    deleteFileQuietly(partFile)
                    throw e
                }

                ensureActive(currentCoroutineContext())
                if (store.getTask(taskId)?.state != DownloadState.DOWNLOADING) {
                    deleteFileQuietly(partFile)
                    return
                }
                val stillOwner = mutex.withLock { activeJobs[taskId] === selfJob }
                if (!stillOwner) {
                    deleteFileQuietly(partFile)
                    return
                }
                if (downloaded.bytes <= 0L || downloaded.bytes > MAX_PAGE_BYTES || !Files.isRegularFile(downloaded.file)) {
                    deleteFileQuietly(partFile)
                    throw IOException("Downloaded page is empty or invalid.")
                }
                store.markPageDone(
                    taskId = taskId,
                    pageIndex = page.pageIndex,
                    localPath = downloaded.file.toAbsolutePath().toString(),
                    bytes = downloaded.bytes,
                )
                refresh()
            }

            if (store.transition(taskId, setOf(DownloadState.DOWNLOADING), DownloadState.COMPLETED)) {
                refresh()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            // A cancelled worker must never write a terminal state.
            ensureActive(currentCoroutineContext())
            val message = if (isDiskFailure(e)) {
                SourceErrorMessages.diskMessage(e)
            } else {
                SourceErrorMessages.message(e)
            }
            val marked = try {
                store.transition(taskId, setOf(DownloadState.DOWNLOADING), DownloadState.FAILED, message)
            } catch (_: Throwable) {
                false
            }
            if (marked) {
                _lastMessage.value = message
                refresh()
            }
        } finally {
            withContext(NonCancellable) {
                finishWorker(taskId, selfJob, directory)
            }
        }
    }

    private suspend fun finishWorker(taskId: Long, selfJob: Job, directory: Path) {
        var wasOwner = false
        var shouldSchedule = false
        mutex.withLock {
            if (activeJobs[taskId] === selfJob) {
                activeJobs.remove(taskId)
                wasOwner = true
            }
            shouldSchedule = started && !shuttingDown
        }
        if (wasOwner) {
            cleanupTaskPartFiles(directory)
        }
        if (shouldSchedule) {
            try {
                schedule()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
            }
        }
    }

    private fun isAlreadyDownloaded(page: DownloadPage): Boolean {
        if (page.state != PageState.DONE) return false
        if (page.bytes <= 0L) return false
        val localPath = page.localPath
        if (localPath.isNullOrBlank()) return false
        return try {
            val path = Paths.get(localPath)
            Files.isRegularFile(path) && Files.size(path) == page.bytes
        } catch (_: Throwable) {
            false
        }
    }

    private fun isDiskFailure(error: Throwable): Boolean {
        var current: Throwable? = error
        var depth = 0
        while (current != null && depth < 8) {
            if (current is java.nio.file.FileSystemException ||
                current is InvalidPathException ||
                current is SQLException ||
                current is SecurityException
            ) {
                return true
            }
            if (current is SourceException) return false
            current = current.cause
            depth++
        }
        return false
    }
}

private fun ensureActive(context: CoroutineContext) {
    val job = context[Job]
    if (job != null && !job.isActive) {
        throw CancellationException("Download cancelled")
    }
}
