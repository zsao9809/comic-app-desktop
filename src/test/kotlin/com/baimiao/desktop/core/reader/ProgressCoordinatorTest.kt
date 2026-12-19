package com.baimiao.desktop.core.reader

import com.baimiao.desktop.core.model.PublicationStatus
import com.baimiao.desktop.data.db.ProgressUpdate
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ProgressCoordinatorTest {
    private class RecordingStore : ProgressStore {
        val saved = mutableListOf<ProgressUpdate>()
        val started = mutableListOf<ProgressUpdate>()
        val activeCounter = AtomicInteger(0)
        val maxConcurrent = AtomicInteger(0)
        var delayEachMs: Long = 0L
        var gate: CompletableDeferred<Unit>? = null
        var failOn: ((ProgressUpdate) -> Boolean)? = null
        var failure: Throwable = IllegalStateException("save failed")

        override suspend fun saveProgress(update: ProgressUpdate) {
            val active = activeCounter.incrementAndGet()
            maxConcurrent.updateAndGet { previous -> maxOf(previous, active) }
            started.add(update)
            try {
                if (delayEachMs > 0L) delay(delayEachMs)
                gate?.await()
                if (failOn?.invoke(update) == true) throw failure
                saved.add(update)
            } finally {
                activeCounter.decrementAndGet()
            }
        }
    }

    private fun update(
        chapterId: String,
        pageIndex: Int = 0,
        sourceId: String = "dongman",
        mangaId: String = "manga-1",
        updatedAt: Long = pageIndex.toLong(),
        verticalOffset: Int = 0,
    ): ProgressUpdate = ProgressUpdate(
        sourceId = sourceId,
        mangaId = mangaId,
        comicTitle = "Comic $mangaId",
        comicAuthor = "Author",
        comicCoverUrl = "https://cover.test/$mangaId.jpg",
        comicDescription = "Description",
        comicStatus = PublicationStatus.ONGOING,
        comicTags = listOf("tag-a", "tag-b"),
        chapterId = chapterId,
        chapterTitle = "Chapter $chapterId",
        chapterNumber = chapterId.removePrefix("ch"),
        chapterIndex = chapterId.removePrefix("ch").toIntOrNull() ?: 0,
        pageIndex = pageIndex,
        pageCount = 20,
        verticalOffset = verticalOffset,
        updatedAt = updatedAt,
    )

    private fun TestScope.newCoordinator(
        store: ProgressStore,
        onError: (ProgressUpdate, Throwable) -> Unit = { _, _ -> },
    ): ProgressCoordinator = ProgressCoordinator(
        scope = this,
        store = store,
        onError = onError,
        dispatcher = StandardTestDispatcher(testScheduler),
    )

    @Test
    fun `conflates pending updates for the same key and only writes the last value`() = runTest {
        val store = RecordingStore()
        val coordinator = newCoordinator(store)

        coordinator.record(update("ch1", pageIndex = 1, updatedAt = 100))
        coordinator.record(update("ch1", pageIndex = 2, updatedAt = 101))
        coordinator.record(update("ch1", pageIndex = 3, updatedAt = 102))
        coordinator.flush()

        assertEquals(1, store.started.size)
        assertEquals(1, store.saved.size)
        assertEquals(3, store.saved.single().pageIndex)
        assertEquals(102L, store.saved.single().updatedAt)

        // Call order is the latest intent: an older updatedAt still overwrites a newer pending one.
        coordinator.record(update("ch2", pageIndex = 5, updatedAt = 500))
        coordinator.record(update("ch2", pageIndex = 2, updatedAt = 100))
        coordinator.flush()

        val ch2 = store.saved.single { it.chapterId == "ch2" }
        assertEquals(2, ch2.pageIndex)
        assertEquals(100L, ch2.updatedAt)
        assertEquals(listOf("ch1", "ch2"), store.saved.map { it.chapterId })
    }

    @Test
    fun `writes different keys in insertion order and scopes keys by source and manga`() = runTest {
        val store = RecordingStore()
        val coordinator = newCoordinator(store)

        coordinator.record(update("ch1", pageIndex = 1, sourceId = "dongman", mangaId = "manga-1"))
        coordinator.record(update("ch2", pageIndex = 2, sourceId = "dongman", mangaId = "manga-1"))
        coordinator.record(update("ch3", pageIndex = 3, sourceId = "dongman", mangaId = "manga-1"))
        coordinator.record(update("ch1", pageIndex = 4, sourceId = "dongman", mangaId = "manga-2"))
        coordinator.record(update("ch1", pageIndex = 5, sourceId = "mangadex", mangaId = "manga-1"))
        coordinator.flush()

        assertEquals(listOf("ch1", "ch2", "ch3", "ch1", "ch1"), store.saved.map { it.chapterId })
        assertEquals(
            listOf("manga-1", "manga-1", "manga-1", "manga-2", "manga-1"),
            store.saved.map { it.mangaId },
        )
        assertEquals(
            listOf("dongman", "dongman", "dongman", "dongman", "mangadex"),
            store.saved.map { it.sourceId },
        )
        assertEquals(listOf(1, 2, 3, 4, 5), store.saved.map { it.pageIndex })
        assertEquals(1, store.maxConcurrent.get())
    }

    @Test
    fun `flush waits for queued and in-flight writes recorded before it`() = runTest {
        val store = RecordingStore()
        val gate = CompletableDeferred<Unit>()
        store.gate = gate
        val coordinator = newCoordinator(store)

        coordinator.record(update("ch1", pageIndex = 1))
        runCurrent()
        assertEquals(listOf("ch1"), store.started.map { it.chapterId })
        assertTrue(store.saved.isEmpty())

        coordinator.record(update("ch2", pageIndex = 2))
        coordinator.record(update("ch3", pageIndex = 3))
        var flushed = false
        val flusher = launch {
            coordinator.flush()
            flushed = true
        }
        runCurrent()
        assertFalse(flushed)
        assertEquals(1, store.started.size)

        gate.complete(Unit)
        advanceUntilIdle()
        flusher.join()

        assertTrue(flushed)
        assertEquals(listOf("ch1", "ch2", "ch3"), store.saved.map { it.chapterId })
        assertEquals(listOf(1, 2, 3), store.saved.map { it.pageIndex })
        assertEquals(1, store.maxConcurrent.get())
        assertEquals(0, store.activeCounter.get())
    }

    @Test
    fun `conflates updates recorded while another chapter is in flight`() = runTest {
        val store = RecordingStore()
        val gate = CompletableDeferred<Unit>()
        store.gate = gate
        val coordinator = newCoordinator(store)

        coordinator.record(update("ch1", pageIndex = 1))
        runCurrent() // ch1 is now in flight and blocked on the gate.

        coordinator.record(update("ch2", pageIndex = 1))
        coordinator.record(update("ch2", pageIndex = 2))
        coordinator.record(update("ch2", pageIndex = 3))
        coordinator.record(update("ch3", pageIndex = 1))
        val flusher = launch { coordinator.flush() }
        runCurrent()

        gate.complete(Unit)
        advanceUntilIdle()
        flusher.join()

        assertEquals(listOf("ch1", "ch2", "ch3"), store.saved.map { it.chapterId })
        assertEquals(listOf(1, 3, 1), store.saved.map { it.pageIndex })
        assertEquals(1, store.maxConcurrent.get())
    }

    @Test
    fun `single flight worker never runs two saves concurrently`() = runTest {
        val store = RecordingStore().apply { delayEachMs = 25L }
        val coordinator = newCoordinator(store)

        repeat(6) { index ->
            coordinator.record(update("ch${index + 1}", pageIndex = index))
        }
        coordinator.flush()

        assertEquals(6, store.saved.size)
        assertEquals(listOf("ch1", "ch2", "ch3", "ch4", "ch5", "ch6"), store.saved.map { it.chapterId })
        assertEquals(listOf(0, 1, 2, 3, 4, 5), store.saved.map { it.pageIndex })
        assertEquals(1, store.maxConcurrent.get())
        assertEquals(0, store.activeCounter.get())
    }

    @Test
    fun `empty flush returns immediately and the worker restarts after going idle`() = runTest {
        val store = RecordingStore()
        val coordinator = newCoordinator(store)
        val startTime = testScheduler.currentTime

        coordinator.flush()
        assertTrue(coordinator.flushWithTimeout(100))
        assertTrue(coordinator.flushWithTimeout(0))
        assertEquals(startTime, testScheduler.currentTime)
        assertEquals(0, store.started.size)

        coordinator.record(update("ch1", pageIndex = 1))
        coordinator.flush()
        assertEquals(listOf(1), store.saved.map { it.pageIndex })
        assertEquals(1, store.started.size)

        // The on-demand worker exited after draining; a later record launches a fresh one.
        coordinator.record(update("ch1", pageIndex = 2))
        coordinator.flush()
        assertEquals(listOf(1, 2), store.saved.map { it.pageIndex })
        assertEquals(2, store.started.size)
        assertEquals(1, store.maxConcurrent.get())

        val idleTime = testScheduler.currentTime
        assertTrue(coordinator.flushWithTimeout(50))
        assertEquals(idleTime, testScheduler.currentTime)
    }

    @Test
    fun `flush caller cancellation does not interrupt the queued writes`() = runTest {
        val store = RecordingStore()
        val gate = CompletableDeferred<Unit>()
        store.gate = gate
        val coordinator = newCoordinator(store)

        coordinator.record(update("ch1", pageIndex = 1))
        runCurrent() // ch1 in flight, blocked.
        coordinator.record(update("ch2", pageIndex = 2))

        val flusher = launch { coordinator.flush() }
        runCurrent()
        assertFalse(flusher.isCompleted)

        flusher.cancel()
        runCurrent()
        // Non-cancellable wait: the flush coroutine keeps waiting even though it was cancelled.
        assertFalse(flusher.isCompleted)

        gate.complete(Unit)
        advanceUntilIdle()
        assertTrue(flusher.isCompleted)
        assertEquals(listOf("ch1", "ch2"), store.saved.map { it.chapterId })
        assertEquals(listOf(1, 2), store.saved.map { it.pageIndex })
        assertEquals(1, store.maxConcurrent.get())
        assertTrue(coordinator.flushWithTimeout(50))
    }

    @Test
    fun `store failures are reported dropped and later writes continue`() = runTest {
        val store = RecordingStore().apply {
            failure = IllegalStateException("disk full")
            failOn = { it.chapterId.startsWith("bad") }
        }
        val errors = mutableListOf<Pair<ProgressUpdate, Throwable>>()
        val coordinator = newCoordinator(store, onError = { failed, error -> errors += failed to error })

        coordinator.record(update("good-1", pageIndex = 1))
        coordinator.record(update("bad", pageIndex = 2))
        coordinator.record(update("good-2", pageIndex = 3))
        coordinator.record(update("bad-2", pageIndex = 4))
        coordinator.flush()

        assertEquals(listOf("good-1", "good-2"), store.saved.map { it.chapterId })
        assertEquals(listOf("bad", "bad-2"), errors.map { it.first.chapterId })
        assertTrue(errors.all { it.second is IllegalStateException })
        assertTrue(errors.all { it.second.message == "disk full" })

        // Failed entries are dropped, not retried.
        assertEquals(
            listOf("good-1", "bad", "good-2", "bad-2"),
            store.started.map { it.chapterId },
        )

        // The worker stays alive for subsequent updates.
        coordinator.record(update("good-3", pageIndex = 5))
        coordinator.flush()
        assertEquals(listOf("good-1", "good-2", "good-3"), store.saved.map { it.chapterId })
        assertEquals(5, store.started.size)
        assertEquals(2, errors.size)
        assertEquals(1, store.maxConcurrent.get())
    }

    @Test
    fun `a throwing onError callback does not kill the worker`() = runTest {
        val store = RecordingStore().apply {
            failOn = { it.chapterId == "bad" }
        }
        var errorCalls = 0
        val coordinator = newCoordinator(
            store = store,
            onError = { _, _ ->
                errorCalls++
                throw IllegalStateException("callback exploded")
            },
        )

        coordinator.record(update("bad", pageIndex = 1))
        coordinator.record(update("good", pageIndex = 2))
        coordinator.flush()

        assertEquals(1, errorCalls)
        assertEquals(listOf("good"), store.saved.map { it.chapterId })
    }

    @Test
    fun `flushWithTimeout returns false on timeout without cancelling queued writes`() = runTest {
        val store = RecordingStore()
        val gate = CompletableDeferred<Unit>()
        store.gate = gate
        val coordinator = newCoordinator(store)

        coordinator.record(update("ch1", pageIndex = 1))
        runCurrent()
        assertEquals(1, store.started.size)

        // The scheduler advances virtual time to the timeout while the gate is still held.
        assertFalse(coordinator.flushWithTimeout(100))
        assertFalse(gate.isCompleted)
        assertTrue(store.saved.isEmpty())
        assertEquals(1, store.activeCounter.get()) // the gated save is still in flight

        gate.complete(Unit)
        assertTrue(coordinator.flushWithTimeout(1_000))
        assertEquals(listOf("ch1"), store.saved.map { it.chapterId })
        assertEquals(listOf(1), store.saved.map { it.pageIndex })
        assertEquals(0, store.activeCounter.get())
        assertTrue(coordinator.flushWithTimeout(0))
    }

    @Test
    fun `flush registered before a later record does not wait for that later record`() = runTest {
        val ch1Gate = CompletableDeferred<Unit>()
        val ch2Gate = CompletableDeferred<Unit>()
        val store = object : ProgressStore {
            val saved = mutableListOf<String>()
            override suspend fun saveProgress(update: ProgressUpdate) {
                if (update.chapterId == "ch1") ch1Gate.await()
                if (update.chapterId == "ch2") ch2Gate.await()
                saved.add(update.chapterId)
            }
        }
        val coordinator = newCoordinator(store)

        coordinator.record(update("ch1", pageIndex = 1))
        runCurrent() // worker is inside ch1's save, waiting on ch1Gate.

        var flushDone = false
        val flusher = launch {
            coordinator.flush()
            flushDone = true
        }
        runCurrent() // flush target covers ch1 only.
        assertFalse(flushDone)

        // Recorded after flush began: its sequence number is beyond the flush target.
        coordinator.record(update("ch2", pageIndex = 2))
        ch1Gate.complete(Unit)
        runCurrent()

        assertTrue(flushDone)
        assertEquals(listOf("ch1"), store.saved)
        // ch2 is still gated, so the coordinator is not idle yet.
        assertFalse(coordinator.flushWithTimeout(0))

        ch2Gate.complete(Unit)
        advanceUntilIdle()
        flusher.join()
        assertEquals(listOf("ch1", "ch2"), store.saved)
        assertTrue(coordinator.flushWithTimeout(0))
    }

    @Test
    fun `multiple overlapping flushes all complete`() = runTest {
        val store = RecordingStore().apply { delayEachMs = 10L }
        val coordinator = newCoordinator(store)

        coordinator.record(update("ch1", pageIndex = 1))
        val first = launch { coordinator.flush() }
        runCurrent()

        coordinator.record(update("ch2", pageIndex = 2))
        val second = async { coordinator.flushWithTimeout(1_000) }
        val third = launch { coordinator.flush() }
        advanceUntilIdle()

        first.join()
        third.join()
        assertTrue(second.await())
        assertEquals(listOf("ch1", "ch2"), store.saved.map { it.chapterId })

        coordinator.record(update("ch3", pageIndex = 3))
        coordinator.flush()
        assertEquals(listOf("ch1", "ch2", "ch3"), store.saved.map { it.chapterId })
        assertTrue(coordinator.flushWithTimeout(50))
    }

    @Test
    fun `consecutive overwrites end with the last value A after A B A`() = runTest {
        val store = RecordingStore()
        val coordinator = newCoordinator(store)

        // Same key written A -> B -> A before the worker can start: only the final A is saved.
        coordinator.record(update("ch1", pageIndex = 1, updatedAt = 10))
        coordinator.record(update("ch1", pageIndex = 2, updatedAt = 20))
        coordinator.record(update("ch1", pageIndex = 1, updatedAt = 30))
        coordinator.flush()

        assertEquals(1, store.started.size)
        assertEquals(1, store.saved.size)
        assertEquals("ch1", store.saved.single().chapterId)
        assertEquals(1, store.saved.single().pageIndex)
        assertEquals(30L, store.saved.single().updatedAt)

        // Across different chapters A -> B -> A: A's overwritten entry keeps its queue slot and
        // carries the latest value.
        coordinator.record(update("chA", pageIndex = 1))
        coordinator.record(update("chB", pageIndex = 1))
        coordinator.record(update("chA", pageIndex = 2))
        coordinator.flush()

        assertEquals(listOf("ch1", "chA", "chB"), store.saved.map { it.chapterId })
        assertEquals(listOf(1, 2, 1), store.saved.map { it.pageIndex })
        assertEquals(3, store.started.size)
    }

    @Test
    fun `store thrown cancellation while the worker is active is handled as a failure`() = runTest {
        val store = object : ProgressStore {
            val saved = mutableListOf<String>()
            override suspend fun saveProgress(update: ProgressUpdate) {
                if (update.chapterId == "cancel") throw CancellationException("store timeout")
                saved.add(update.chapterId)
            }
        }
        val errors = mutableListOf<String>()
        val coordinator = newCoordinator(store, onError = { failed, _ -> errors += failed.chapterId })

        coordinator.record(update("first", pageIndex = 1))
        coordinator.record(update("cancel", pageIndex = 2))
        coordinator.record(update("last", pageIndex = 3))
        coordinator.flush()

        assertEquals(listOf("first", "last"), store.saved)
        assertEquals(listOf("cancel"), errors)
        assertTrue(coordinator.flushWithTimeout(50))
    }

    @Test
    fun `cancelling the coordinator scope fails waiters instead of hanging and stops writes`() = runTest {
        val store = RecordingStore()
        val gate = CompletableDeferred<Unit>()
        store.gate = gate
        val coordinatorJob = SupervisorJob()
        val coordinatorScope = CoroutineScope(coordinatorJob + StandardTestDispatcher(testScheduler))
        val coordinator = ProgressCoordinator(
            scope = coordinatorScope,
            store = store,
            dispatcher = StandardTestDispatcher(testScheduler),
        )

        coordinator.record(update("ch1", pageIndex = 1))
        runCurrent()
        assertEquals(listOf("ch1"), store.started.map { it.chapterId })

        var caughtCancellation = false
        val flusher = launch {
            try {
                coordinator.flush()
            } catch (_: CancellationException) {
                caughtCancellation = true
            }
        }
        runCurrent()
        assertFalse(flusher.isCompleted)

        coordinatorJob.cancel()
        runCurrent()

        assertTrue(flusher.isCompleted)
        assertTrue(caughtCancellation)
        assertTrue(store.saved.isEmpty())

        gate.complete(Unit)
        advanceUntilIdle()
        assertTrue(store.saved.isEmpty())
        assertEquals(0, store.activeCounter.get())
    }

    @Test
    fun `full progress payload reaches the store unchanged`() = runTest {
        val store = RecordingStore()
        val coordinator = newCoordinator(store)
        val payload = update("ch9", pageIndex = 7, verticalOffset = 321, updatedAt = 123456789L).copy(
            comicTitle = "白描测试",
            comicAuthor = "作者",
            comicCoverUrl = "https://cover.test/9.jpg",
            comicDescription = "简介",
            comicStatus = PublicationStatus.HIATUS,
            comicTags = listOf("热血", "冒险"),
            chapterTitle = "第 9 话",
            chapterNumber = "9",
            chapterIndex = 8,
            pageCount = 42,
        )

        coordinator.record(payload)
        coordinator.flush()

        assertEquals(listOf(payload), store.saved)
        assertEquals(payload, store.saved.single())
    }
}
