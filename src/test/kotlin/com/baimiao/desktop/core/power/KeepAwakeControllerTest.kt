package com.baimiao.desktop.core.power

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeepAwakeControllerTest {

    @Test
    fun acquireSetsFlagsAndIsIdempotent_releaseClearsAndIsIdempotent() {
        val calls = mutableListOf<Int>()
        val controller = KeepAwakeController(
            enabled = { true },
            setThreadExecutionState = { flags ->
                calls += flags
                1
            },
        )
        assertFalse(controller.isHeld)

        controller.acquire()
        assertTrue(controller.isHeld)
        assertEquals(listOf(KeepAwakeController.KEEP_AWAKE_FLAGS), calls)
        assertEquals(
            KeepAwakeController.ES_CONTINUOUS or KeepAwakeController.ES_SYSTEM_REQUIRED or KeepAwakeController.ES_DISPLAY_REQUIRED,
            calls[0],
        )

        controller.acquire()
        assertTrue(controller.isHeld)
        assertEquals(1, calls.size)

        controller.release()
        assertFalse(controller.isHeld)
        assertEquals(listOf(KeepAwakeController.KEEP_AWAKE_FLAGS, KeepAwakeController.ES_CONTINUOUS), calls)

        controller.release()
        assertFalse(controller.isHeld)
        assertEquals(2, calls.size)

        // Can acquire again after a clean release.
        controller.acquire()
        assertTrue(controller.isHeld)
        assertEquals(3, calls.size)
        assertEquals(KeepAwakeController.KEEP_AWAKE_FLAGS, calls[2])
        controller.release()
        assertEquals(4, calls.size)
        assertEquals(KeepAwakeController.ES_CONTINUOUS, calls[3])
    }

    @Test
    fun disabledProviderIsNoOp() {
        val calls = mutableListOf<Int>()
        val controller = KeepAwakeController(
            enabled = { false },
            setThreadExecutionState = { flags ->
                calls += flags
                1
            },
        )
        controller.acquire()
        assertFalse(controller.isHeld)
        controller.release()
        assertFalse(controller.isHeld)
        assertTrue(calls.isEmpty())
    }

    @Test
    fun linkErrorsAndRuntimeExceptionsAreSwallowedWithoutRepeatedRetries() {
        var linkCalls = 0
        val linkFailure = KeepAwakeController(
            enabled = { true },
            setThreadExecutionState = {
                linkCalls++
                throw UnsatisfiedLinkError("kernel32 unavailable")
            },
        )
        linkFailure.acquire()
        assertFalse(linkFailure.isHeld)
        linkFailure.acquire()
        assertEquals(1, linkCalls)
        linkFailure.release()
        assertFalse(linkFailure.isHeld)
        assertEquals(1, linkCalls)

        var runtimeCalls = 0
        val runtimeFailure = KeepAwakeController(
            enabled = { true },
            setThreadExecutionState = {
                runtimeCalls++
                throw IllegalStateException("boom")
            },
        )
        runtimeFailure.acquire()
        assertFalse(runtimeFailure.isHeld)
        runtimeFailure.acquire()
        assertEquals(1, runtimeCalls)
        runtimeFailure.release()
        assertEquals(1, runtimeCalls)

        // acquire succeeds but release throws: must be swallowed and state cleared.
        var releaseCalls = 0
        val releaseFailure = KeepAwakeController(
            enabled = { true },
            setThreadExecutionState = { flags ->
                releaseCalls++
                if (flags == KeepAwakeController.KEEP_AWAKE_FLAGS) 1 else throw RuntimeException("release failed")
            },
        )
        releaseFailure.acquire()
        assertTrue(releaseFailure.isHeld)
        releaseFailure.release()
        assertFalse(releaseFailure.isHeld)
        assertEquals(2, releaseCalls)
    }

    @Test
    fun zeroReturnValueIsTreatedAsFailureAndDegrades() {
        var calls = 0
        val controller = KeepAwakeController(
            enabled = { true },
            setThreadExecutionState = {
                calls++
                0
            },
        )
        controller.acquire()
        assertFalse(controller.isHeld)
        controller.acquire()
        assertEquals(1, calls)
        controller.release()
        assertFalse(controller.isHeld)
        assertEquals(1, calls)
    }

    @Test
    fun throwingEnabledProviderFallsBackToNoOp() {
        var apiCalls = 0
        val controller = KeepAwakeController(
            enabled = { throw IllegalStateException("bad provider") },
            setThreadExecutionState = {
                apiCalls++
                1
            },
        )
        controller.acquire()
        assertFalse(controller.isHeld)
        controller.release()
        assertFalse(controller.isHeld)
        assertEquals(0, apiCalls)
    }

    @Test
    fun defaultControllerIsSafeNoOpOnNonWindows() {
        val os = System.getProperty("os.name").orEmpty().lowercase()
        val controller = KeepAwakeController()
        try {
            controller.acquire()
            if (!os.contains("win")) {
                assertFalse(controller.isHeld)
            }
        } finally {
            controller.release()
        }
        assertFalse(controller.isHeld)
    }

    @Test
    fun flagConstantsMatchWindowsExecutionStateValues() {
        assertEquals(0x80000000.toInt(), KeepAwakeController.ES_CONTINUOUS)
        assertEquals(0x00000001, KeepAwakeController.ES_SYSTEM_REQUIRED)
        assertEquals(0x00000002, KeepAwakeController.ES_DISPLAY_REQUIRED)
        assertEquals(0x80000003.toInt(), KeepAwakeController.KEEP_AWAKE_FLAGS)
    }
}
