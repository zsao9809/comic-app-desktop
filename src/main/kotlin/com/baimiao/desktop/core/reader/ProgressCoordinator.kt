package com.baimiao.desktop.core.reader

import com.baimiao.desktop.data.db.ProgressUpdate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Persistence boundary for reading progress. [com.baimiao.desktop.data.db.LibraryRepository.saveProgress]
 * already has the matching signature, so callers can wire it with a lambda:
 * `ProgressStore { repository.saveProgress(it) }`.
 *
 * [ProgressUpdate] is intentionally the storage-layer type from `com.baimiao.desktop.data.db`
 * so no conversion/copy is needed between reader and storage.
 */
fun interface ProgressStore {
    suspend fun saveProgress(update: ProgressUpdate)
}

/**
 * Single-flight, conflating progress writer.
 *
 * - [record] is non-suspending and thread-safe. Updates are conflated per
 *   `(sourceId, mangaId, chapterId)`: a newer call for the same key replaces the pending value
 *   (last call wins, regardless of `updatedAt`) while keeping its queue position. Different keys
 *   are written in first-recorded order.
 * - At most one worker coroutine and at most one [ProgressStore.saveProgress] call run at any
 *   time. The worker is started on demand by [record] and exits once everything is drained, so it
 *   never leaves a lingering coroutine behind.
 * - A failed save is reported through [onError] and dropped (never retried in a loop); the worker
 *   continues with the remaining updates. Exceptions thrown by [onError] are swallowed.
 * - [flush] waits (uncancellably with respect to the caller) until every update recorded before
 *   the call, and any in-flight save, has finished. Updates recorded after the flush call may be
 *   written before the flush returns, but do not have to be.
 * - [flushWithTimeout] is the cancellable/timeout-bounded variant; timing out never cancels the
 *   queued writes.
 */
class ProgressCoordinator(
    private val scope: CoroutineScope,
    private val store: ProgressStore,
    private val onError: (ProgressUpdate, Throwable) -> Unit = { _, _ -> },
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private data class ProgressKey(
        val sourceId: String,
        val mangaId: String,
        val chapterId: String,
    )

    /**
     * [firstSeq] is the oldest record sequence number folded into this pending value. Keeping the
     * oldest (not newest) sequence makes a flush wait for a value that was overwritten while
     * still pending, and lets a flush skip work recorded only after it began.
     */
    private class PendingEntry(
        val update: ProgressUpdate,
        val firstSeq: Long,
    )

    private class FlushWaiter(
        val targetSeq: Long,
    ) {
        val deferred = CompletableDeferred<Unit>()
    }

    private val lock = Any()
    private val pending = LinkedHashMap<ProgressKey, PendingEntry>()
    private val flushWaiters = ArrayList<FlushWaiter>()
    private var inFlightSeq: Long? = null
    private var nextSeq = 0L
    private var workerActive = false

    /** Queues [update] for writing, conflating with any not-yet-started update of the same key. */
    fun record(update: ProgressUpdate) {
        val shouldLaunch = synchronized(lock) {
            val key = ProgressKey(update.sourceId, update.mangaId, update.chapterId)
            val existing = pending[key]
            val entry = if (existing != null) {
                // Overwrite in place (LinkedHashMap keeps the original insertion position).
                PendingEntry(update = update, firstSeq = existing.firstSeq)
            } else {
                nextSeq += 1L
                PendingEntry(update = update, firstSeq = nextSeq)
            }
            pending[key] = entry
            val launchNeeded = !workerActive
            if (launchNeeded) {
                workerActive = true
            }
            launchNeeded
        }
        if (shouldLaunch) {
            try {
                val job = scope.launch(dispatcher) { drainPending() }
                job.invokeOnCompletion { cause ->
                    if (cause != null) {
                        abandonWorker(cause)
                    }
                }
            } catch (t: Throwable) {
                abandonWorker(t)
            }
        }
    }

    /**
     * Suspends until all updates recorded before this call (and any in-flight save) finish.
     * Returns immediately when idle. Caller cancellation does not interrupt the wait or the
     * queued writes: the wait runs in [NonCancellable], so the caller cannot continue (or
     * observe cancellation) before the recorded work has finished.
     */
    suspend fun flush() {
        val waiter = registerFlushWaiter() ?: return
        try {
            withContext(NonCancellable) {
                waiter.deferred.await()
            }
        } finally {
            removeWaiter(waiter)
        }
    }

    /**
     * Bounded variant of [flush]. Returns `true` if the recorded work finished within
     * [timeoutMs], `false` on timeout. A timeout only stops waiting; queued writes keep running.
     * Non-positive timeouts return whether the coordinator is currently idle.
     */
    suspend fun flushWithTimeout(timeoutMs: Long): Boolean {
        if (timeoutMs <= 0L) return isIdle()
        return withTimeoutOrNull(timeoutMs) {
            val waiter = registerFlushWaiter()
            if (waiter == null) {
                true
            } else {
                try {
                    waiter.deferred.await()
                    true
                } finally {
                    removeWaiter(waiter)
                }
            }
        } ?: false
    }

    private fun registerFlushWaiter(): FlushWaiter? = synchronized(lock) {
        val targetSeq = nextSeq
        if (isSatisfiedLocked(targetSeq)) {
            null
        } else {
            val waiter = FlushWaiter(targetSeq)
            flushWaiters.add(waiter)
            waiter
        }
    }

    private fun removeWaiter(waiter: FlushWaiter) {
        synchronized(lock) {
            flushWaiters.remove(waiter)
        }
    }

    private fun isIdle(): Boolean = synchronized(lock) {
        inFlightSeq == null && pending.isEmpty()
    }

    /**
     * A flush with target sequence T is satisfied once no in-flight or pending entry still
     * covers a record with sequence <= T.
     */
    private fun isSatisfiedLocked(targetSeq: Long): Boolean {
        val currentInFlight = inFlightSeq
        if (currentInFlight != null && currentInFlight <= targetSeq) return false
        for (entry in pending.values) {
            if (entry.firstSeq <= targetSeq) return false
        }
        return true
    }

    private fun collectReadyWaitersLocked(): List<FlushWaiter> {
        if (flushWaiters.isEmpty()) return emptyList()
        val ready = ArrayList<FlushWaiter>()
        val iterator = flushWaiters.iterator()
        while (iterator.hasNext()) {
            val waiter = iterator.next()
            if (isSatisfiedLocked(waiter.targetSeq)) {
                iterator.remove()
                ready.add(waiter)
            }
        }
        return ready
    }

    private fun completeWaiters(waiters: List<FlushWaiter>) {
        for (waiter in waiters) {
            waiter.deferred.complete(Unit)
        }
    }

    private fun failWaiters(waiters: List<FlushWaiter>, cause: Throwable) {
        for (waiter in waiters) {
            waiter.deferred.completeExceptionally(cause)
        }
    }

    /**
     * Called when the worker job ends abnormally (scope cancelled, launch rejected) so flush
     * callers never hang forever and a later record can start a fresh worker.
     */
    private fun abandonWorker(cause: Throwable) {
        val waiters = synchronized(lock) {
            pending.clear()
            inFlightSeq = null
            workerActive = false
            val all = flushWaiters.toList()
            flushWaiters.clear()
            all
        }
        failWaiters(waiters, cause)
    }

    private fun notifyError(update: ProgressUpdate, error: Throwable) {
        try {
            onError(update, error)
        } catch (_: Throwable) {
            // A misbehaving callback must never take down the single-flight worker.
        }
    }

    private suspend fun drainPending() {
        while (true) {
            var readyOnExit: List<FlushWaiter> = emptyList()
            val next: PendingEntry? = synchronized(lock) {
                val iterator = pending.entries.iterator()
                if (iterator.hasNext()) {
                    val entry = iterator.next().value
                    iterator.remove()
                    inFlightSeq = entry.firstSeq
                    entry
                } else {
                    workerActive = false
                    readyOnExit = collectReadyWaitersLocked()
                    null
                }
            }
            if (next == null) {
                completeWaiters(readyOnExit)
                return
            }
            try {
                store.saveProgress(next.update)
            } catch (e: CancellationException) {
                if (!currentCoroutineContext().isActive) {
                    abandonWorker(e)
                    throw e
                }
                // The store itself threw a cancellation unrelated to worker shutdown: treat it
                // like any other failure and keep draining.
                notifyError(next.update, e)
            } catch (t: Throwable) {
                notifyError(next.update, t)
            }
            val ready = synchronized(lock) {
                inFlightSeq = null
                collectReadyWaitersLocked()
            }
            completeWaiters(ready)
        }
    }
}
