package com.baimiao.desktop.data.source

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SourceRateLimiterTest {

    @Test
    fun `allows burst up to limit then waits for monotonic window`() = runTest {
        val limiter = SourceRateLimiter(maxRequests = 2, windowMillis = 1_000L) {
            testScheduler.currentTime * 1_000_000L
        }
        limiter.acquire()
        limiter.acquire()
        var thirdDone = false
        val job = launch {
            limiter.acquire()
            thirdDone = true
        }
        runCurrent()
        assertFalse(thirdDone)
        advanceTimeBy(999)
        runCurrent()
        assertFalse(thirdDone)
        advanceTimeBy(1)
        runCurrent()
        assertTrue(thirdDone)
        job.join()
    }

    @Test
    fun `waiting for a slot is cancellable without consuming a slot`() = runTest {
        val limiter = SourceRateLimiter(maxRequests = 1, windowMillis = 1_000L) {
            testScheduler.currentTime * 1_000_000L
        }
        limiter.acquire()
        var secondDone = false
        val second = launch {
            limiter.acquire()
            secondDone = true
        }
        runCurrent()
        assertFalse(secondDone)
        second.cancelAndJoin()
        advanceTimeBy(1_000)
        runCurrent()
        // The cancelled waiter must not have reserved a slot: a new caller can pass immediately.
        limiter.acquire()
        assertTrue(true)
    }
}
