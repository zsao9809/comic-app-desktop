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
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.CoroutineContext

const val MIN_ENQUEUE_FREE_BYTES: Long = 32L * 1024L * 1024L
const val MIN_WORKER_FREE_BYTES: Long = 8L * 1024L * 1024L
const val ESTIMATED_BYTES_PER_PAGE: Long = 512L * 1024L

private const val BYTES_PER_MB: Long = 1024L * 1024L
private const val INVALID_PAGE_MESSAGE = "这一页不是有效的图片数据"
private val DISK_FAILURE_MARKERS = listOf(
    "enospc",
    "no space left",
    "disk full",
    "空间不足",
    "erofs",
    "read-only file system",
)

/**
 * Offline chapter downloader.
 *
 * - Persists tasks/pages in [DownloadStore].
 * - Runs at most `settings.downloadConcurrency` (1..4) chapter jobs concurrently, reacting to settings changes live.
 * - Honors the Wi-Fi-only / unmetered policy for newly claimed work while never interrupting an active download.
 * - Pre-checks free disk space before enqueue/resume/retry and before pages are downloaded.
 * - Retries transient failures with exponential backoff and never retries fatal/user-fixable failures.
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
    httpClient: OkHttpClient = defaultOkHttpClient(),
    clock: () -> Long = System::currentTimeMillis,
    downloader: PageDownloader? = null,
    private val networkPolicy: DownloadNetworkPolicy = SystemDownloadNetworkPolicy(),
    private val freeSpaceProvider: () -> Long = defaultFreeSpaceProvider(paths),
    private val retryPolicy: DownloadRetryPolicy = DownloadRetryPolicy(),
    private val extraImageHeaders: (String) -> Map<String, String> = { emptyMap() },
    private val networkPollIntervalMs: Long = 3_000L,
) {
    private val effectiveDownloader: PageDownloader = downloader ?: OkHttpPageDownloader(
        httpClient = httpClient,
        paths = paths,
        clock = clock,
        extraHeaders = extraImageHeaders,
    )

    private val mutex = Mutex()
    private val refreshMutex = Mutex()
    private val activeJobs = mutableMapOf<Long, Job>()
    private var started = false
    private var shuttingDown = false
    private var settingsJob: Job? = null
    private var networkJob: Job? = null

    private val _tasks = MutableStateFlow<List<DownloadTask>>(emptyList())
    val tasks: StateFlow<List<DownloadTask>> = _tasks.asStateFlow()

    private val _lastMessage = MutableStateFlow<String?>(null)
    val lastMessage: StateFlow<String?> = _lastMessage.asStateFlow()

    /** True while Wi-Fi-only is enabled and the current network policy reports a metered network. */
    private val _networkBlocked = MutableStateFlow(false)
    val networkBlocked: StateFlow<Boolean> = _networkBlocked.asStateFlow()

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
        updateNetworkBlocked()
        refresh()
        ensureSettingsCollector()
        ensureNetworkMonitor()
        schedule()
    }

    /**
     * Enqueues a chapter for offline download. Returns the persisted task id, or null when the source/chapter
     * does not support offline download (external chapter, unreadable, unknown source, or source capability off).
     * Re-enqueueing an existing chapter returns the existing task id and never resets verified pages or state.
     */
    suspend fun enqueue(comic: Comic, chapter: Chapter): Long? {
        val source = sources[comic.sourceId]
        if (source == null || !source.capabilities.supportsDownload || !chapter.isReadable) {
            _lastMessage.value = "该章节暂不支持离线下载。"
            return null
        }
        // Serialize the insert and disk preflight with the scheduler so a background schedule()
        // (settings/network monitor) cannot claim and start the task before the preflight fails it.
        val taskId = mutex.withLock {
            val id = store.enqueueTask(comic, chapter)
            failQueuedTaskIfLowDisk(id)
            id
        }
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
        val resumed = mutex.withLock {
            val ok = store.transition(
                id = taskId,
                allowedFrom = setOf(DownloadState.PAUSED),
                to = DownloadState.QUEUED,
            )
            if (ok) failQueuedTaskIfLowDisk(taskId)
            ok
        }
        if (resumed) {
            refresh()
            schedule()
        }
    }

    suspend fun retry(taskId: Long) {
        val retried = mutex.withLock {
            val ok = store.transition(
                id = taskId,
                allowedFrom = setOf(DownloadState.FAILED),
                to = DownloadState.QUEUED,
            )
            if (ok) failQueuedTaskIfLowDisk(taskId)
            ok
        }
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
     * Stops scheduling, requeues active downloads for the next start, cancels workers and listeners,
     * removes `*.part` files, waits for workers to finish and refreshes [tasks].
     */
    suspend fun shutdown() {
        val (jobs, collector, monitor) = mutex.withLock {
            started = false
            shuttingDown = true
            val activeCollector = settingsJob
            settingsJob = null
            val activeMonitor = networkJob
            networkJob = null
            Triple(activeJobs.values.toList(), activeCollector, activeMonitor)
        }
        collector?.cancel()
        monitor?.cancel()
        withContext(NonCancellable) {
            collector?.join()
            monitor?.join()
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
    // Network policy / disk preflight
    // ---------------------------------------------------------------------

    private fun isNetworkBlockedNow(): Boolean {
        if (!settingsStore.current.wifiOnlyDownloads) return false
        val unmetered = try {
            networkPolicy.isUnmetered()
        } catch (_: Throwable) {
            true
        }
        return !unmetered
    }

    private fun updateNetworkBlocked(): Boolean {
        val blocked = isNetworkBlockedNow()
        _networkBlocked.value = blocked
        return blocked
    }

    private fun safeFreeSpace(): Long = try {
        freeSpaceProvider()
    } catch (_: Throwable) {
        Long.MAX_VALUE
    }

    private fun requiredWorkerFreeBytes(pageCount: Int): Long =
        maxOf(MIN_WORKER_FREE_BYTES, pageCount.toLong().coerceAtLeast(0L) * ESTIMATED_BYTES_PER_PAGE)

    private fun enqueueDiskMessage(freeBytes: Long): String {
        val missing = (MIN_ENQUEUE_FREE_BYTES - freeBytes.coerceAtLeast(0L)).coerceAtLeast(1L)
        val megabytes = ((missing + BYTES_PER_MB - 1L) / BYTES_PER_MB).coerceAtLeast(1L)
        return "磁盘空间不足，请清理约 $megabytes MB 后重试。"
    }

    private fun workerDiskMessage(requiredBytes: Long, freeBytes: Long): String {
        val missing = (requiredBytes - freeBytes.coerceAtLeast(0L)).coerceAtLeast(1L)
        val megabytes = ((missing + BYTES_PER_MB - 1L) / BYTES_PER_MB).coerceAtLeast(1L)
        return "磁盘空间不足，请清理约 $megabytes MB 后重试。"
    }

    private suspend fun failQueuedTaskIfLowDisk(taskId: Long): Boolean {
        val task = store.getTask(taskId) ?: return false
        if (task.state != DownloadState.QUEUED) return false
        val free = safeFreeSpace()
        if (free >= MIN_ENQUEUE_FREE_BYTES) return false
        val message = enqueueDiskMessage(free)
        val marked = store.transition(
            id = taskId,
            allowedFrom = setOf(DownloadState.QUEUED),
            to = DownloadState.FAILED,
            error = message,
        )
        if (marked) {
            _lastMessage.value = message
        }
        return marked
    }

    private suspend fun ensureWorkerDiskSpace(taskId: Long, requiredBytes: Long) {
        ensureStillDownloading(taskId)
        val free = safeFreeSpace()
        if (free < requiredBytes) {
            throw FatalDownloadException(workerDiskMessage(requiredBytes, free))
        }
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
                    .map { it.downloadConcurrency.coerceIn(1, 4) to it.wifiOnlyDownloads }
                    .distinctUntilChanged()
                    .collect { (limit, _) ->
                        try {
                            applyConcurrencyLimit(limit)
                            updateNetworkBlocked()
                            schedule()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Throwable) {
                            // Keep observing settings even if one reschedule attempt failed transiently.
                        }
                    }
            }
        }
    }

    private suspend fun ensureNetworkMonitor() {
        mutex.withLock {
            if (!started || shuttingDown) return@withLock
            if (networkJob?.isActive == true) return@withLock
            val interval = networkPollIntervalMs.coerceAtLeast(10L)
            networkJob = scope.launch {
                var lastBlocked: Boolean? = null
                while (true) {
                    try {
                        val blocked = updateNetworkBlocked()
                        if (!blocked && lastBlocked != false) {
                            schedule()
                        }
                        lastBlocked = blocked
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Throwable) {
                        // Polling must survive transient provider/database errors.
                    }
                    delay(interval)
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
        val blocked = updateNetworkBlocked()
        if (blocked) {
            refresh()
            return
        }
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
                val fetched = runWithRetry(taskId) {
                    val source = sources[task.sourceId]
                    if (source == null || !source.capabilities.supportsDownload) {
                        throw SourceException.NotFound()
                    }
                    val dataSaver = settingsStore.current.reader.dataSaver
                    val result = source.pages(task.chapterId, dataSaver = dataSaver)
                    ensureActive(currentCoroutineContext())
                    if (store.getTask(taskId)?.state != DownloadState.DOWNLOADING) {
                        throw CancellationException("Download task is no longer downloading")
                    }
                    if (result.isEmpty()) throw SourceException.NotFound()
                    result
                }
                ensureStillDownloading(taskId)
                store.setPageList(taskId, fetched)
                pages = store.getTaskPages(taskId)
                if (pages.isEmpty()) throw SourceException.NotFound()
                refresh()
            }

            val requiredBytes = requiredWorkerFreeBytes(pages.size)
            ensureWorkerDiskSpace(taskId, requiredBytes)

            for (page in pages) {
                ensureStillDownloading(taskId)
                if (isAlreadyDownloaded(page)) continue
                ensureWorkerDiskSpace(taskId, requiredBytes)

                val baseName = pageBaseName(page.pageIndex)
                val partFile = directory.resolve("$baseName.part")
                deleteFileQuietly(partFile)
                val downloaded = runWithRetry(taskId) {
                    ensureStillDownloading(taskId)
                    deleteFileQuietly(partFile)
                    val result = try {
                        effectiveDownloader.download(page.imageUrl, directory, baseName)
                    } catch (e: CancellationException) {
                        deleteFileQuietly(partFile)
                        throw e
                    } catch (e: Throwable) {
                        deleteFileQuietly(partFile)
                        throw e
                    }
                    ensureActive(currentCoroutineContext())
                    if (store.getTask(taskId)?.state != DownloadState.DOWNLOADING) {
                        deleteFileQuietly(result.file)
                        throw CancellationException("Download task is no longer downloading")
                    }
                    val stillOwner = mutex.withLock { activeJobs[taskId] === selfJob }
                    if (!stillOwner) {
                        deleteFileQuietly(result.file)
                        throw CancellationException("Download worker is no longer active")
                    }
                    if (result.bytes <= 0L ||
                        result.bytes > MAX_PAGE_BYTES ||
                        !Files.isRegularFile(result.file) ||
                        sniffFile(result.file) == null
                    ) {
                        deleteFileQuietly(result.file)
                        deleteFileQuietly(partFile)
                        throw FatalDownloadException(INVALID_PAGE_MESSAGE)
                    }
                    result
                }

                try {
                    ensureStillDownloading(taskId)
                } catch (e: CancellationException) {
                    deleteFileQuietly(downloaded.file)
                    throw e
                }
                val stillOwner = mutex.withLock { activeJobs[taskId] === selfJob }
                if (!stillOwner) {
                    deleteFileQuietly(downloaded.file)
                    return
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
            val failure = classifyFailure(e)
            val marked = try {
                store.transition(
                    id = taskId,
                    allowedFrom = setOf(DownloadState.DOWNLOADING),
                    to = DownloadState.FAILED,
                    error = failure.message,
                )
            } catch (_: Throwable) {
                false
            }
            if (marked) {
                _lastMessage.value = failure.message
                refresh()
            }
        } finally {
            withContext(NonCancellable) {
                finishWorker(taskId, selfJob, directory)
            }
        }
    }

    private suspend fun <T> runWithRetry(taskId: Long, block: suspend () -> T): T {
        val maxAttempts = retryPolicy.normalizedMaxAttempts
        var attempt = 1
        while (true) {
            ensureStillDownloading(taskId)
            try {
                return block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                val failure = classifyFailure(e)
                if (!failure.retryable || attempt >= maxAttempts) throw e
                ensureActive(currentCoroutineContext())
                ensureStillDownloading(taskId)
                retryPolicy.delay(retryPolicy.delayBeforeRetry(attempt - 1))
                ensureActive(currentCoroutineContext())
                ensureStillDownloading(taskId)
                attempt++
            }
        }
    }

    private suspend fun ensureStillDownloading(taskId: Long) {
        ensureActive(currentCoroutineContext())
        if (store.getTask(taskId)?.state != DownloadState.DOWNLOADING) {
            throw CancellationException("Download task is no longer downloading")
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

    // ---------------------------------------------------------------------
    // Failure classification
    // ---------------------------------------------------------------------

    private fun classifyFailure(error: Throwable): FailureInfo {
        findFatalMessage(error)?.let { message ->
            return FailureInfo(message, retryable = false)
        }
        if (isDiskFailure(error)) {
            return FailureInfo(SourceErrorMessages.diskMessage(error), retryable = false)
        }
        if (error is SourceException) {
            val retryable = error.isRetryable || (error is SourceException.Http && error.code == 429)
            return FailureInfo(SourceErrorMessages.message(error), retryable = retryable)
        }
        if (error is IOException) {
            return FailureInfo(SourceErrorMessages.message(error), retryable = true)
        }
        return FailureInfo(SourceErrorMessages.message(error), retryable = false)
    }

    private fun findFatalMessage(error: Throwable): String? {
        var current: Throwable? = error
        var depth = 0
        while (current != null && depth < 8) {
            if (current is FatalDownloadException) {
                val message = current.userMessage.trim()
                return message.ifEmpty { INVALID_PAGE_MESSAGE }
            }
            current = current.cause
            depth++
        }
        return null
    }

    private fun isDiskFailure(error: Throwable): Boolean {
        var current: Throwable? = error
        var depth = 0
        while (current != null && depth < 8) {
            if (current is FatalDownloadException) return false
            if (current is java.nio.file.FileSystemException ||
                current is InvalidPathException ||
                current is SQLException ||
                current is SecurityException
            ) {
                return true
            }
            val message = current.message?.lowercase(Locale.ROOT)
            if (message != null && DISK_FAILURE_MARKERS.any { marker -> message.contains(marker) }) {
                return true
            }
            current = current.cause
            depth++
        }
        return false
    }

    private data class FailureInfo(val message: String, val retryable: Boolean)
}

private fun defaultFreeSpaceProvider(paths: AppPaths): () -> Long = {
    val directory = paths.downloadsDir.toAbsolutePath()
    runCatching {
        if (!Files.exists(directory)) Files.createDirectories(directory)
        Files.getFileStore(directory).usableSpace
    }.getOrElse {
        val existingParent = generateSequence(directory.parent) { it.parent }.firstOrNull { Files.exists(it) }
        if (existingParent != null) {
            runCatching { Files.getFileStore(existingParent).usableSpace }.getOrDefault(Long.MAX_VALUE)
        } else {
            Long.MAX_VALUE
        }
    }
}

private fun ensureActive(context: CoroutineContext) {
    val job = context[Job]
    if (job != null && !job.isActive) {
        throw CancellationException("Download cancelled")
    }
}
