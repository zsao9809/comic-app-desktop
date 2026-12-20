package com.baimiao.desktop.core.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WindowGeometryTest {
    @Test
    fun `min visible constant is 80dp`() {
        assertEquals(80, WINDOW_MIN_VISIBLE_DP)
    }

    @Test
    fun `window already inside the screen is unchanged`() {
        val bounds = WindowBounds(x = 100, y = 80, width = 1200, height = 800)
        val clamped = clampWindowToScreen(bounds, screenX = 0, screenY = 0, screenWidth = 1920, screenHeight = 1080)
        assertEquals(bounds, clamped)
        assertInside(clamped, 0, 0, 1920, 1080)
    }

    @Test
    fun `window smaller than minimum grows and is pushed back inside`() {
        val clamped = clampWindowToScreen(
            bounds = WindowBounds(x = 1500, y = 700, width = 500, height = 300),
            screenX = 0,
            screenY = 0,
            screenWidth = 1920,
            screenHeight = 1080,
        )
        assertEquals(WindowBounds(x = 1060, y = 520, width = 860, height = 560), clamped)
        assertInside(clamped, 0, 0, 1920, 1080)
    }

    @Test
    fun `off screen positions are clamped to the screen edges`() {
        val topLeft = clampWindowToScreen(
            bounds = WindowBounds(x = -200, y = -100, width = 1200, height = 800),
            screenX = 0,
            screenY = 0,
            screenWidth = 1920,
            screenHeight = 1080,
        )
        assertEquals(WindowBounds(x = 0, y = 0, width = 1200, height = 800), topLeft)

        val bottomRight = clampWindowToScreen(
            bounds = WindowBounds(x = 5000, y = 5000, width = 1200, height = 800),
            screenX = 0,
            screenY = 0,
            screenWidth = 1920,
            screenHeight = 1080,
        )
        assertEquals(WindowBounds(x = 720, y = 280, width = 1200, height = 800), bottomRight)
        assertInside(bottomRight, 0, 0, 1920, 1080)
    }

    @Test
    fun `window larger than the screen shrinks to fill the screen`() {
        val clamped = clampWindowToScreen(
            bounds = WindowBounds(x = 100, y = 100, width = 3000, height = 2000),
            screenX = 0,
            screenY = 0,
            screenWidth = 1920,
            screenHeight = 1080,
        )
        assertEquals(WindowBounds(x = 0, y = 0, width = 1920, height = 1080), clamped)
    }

    @Test
    fun `screen smaller than the minimum size wins over minWidth and minHeight`() {
        val clamped = clampWindowToScreen(
            bounds = WindowBounds(x = 100, y = 100, width = 1200, height = 800),
            screenX = 0,
            screenY = 0,
            screenWidth = 800,
            screenHeight = 600,
        )
        assertEquals(WindowBounds(x = 0, y = 0, width = 800, height = 600), clamped)
        assertInside(clamped, 0, 0, 800, 600)

        val offsetScreen = clampWindowToScreen(
            bounds = WindowBounds(x = 100, y = 100, width = 1200, height = 800),
            screenX = 1920,
            screenY = 100,
            screenWidth = 800,
            screenHeight = 600,
        )
        assertEquals(WindowBounds(x = 1920, y = 100, width = 800, height = 600), offsetScreen)
    }

    @Test
    fun `negative coordinate monitor to the left clamps windows fully inside`() {
        val screenX = -1920
        val screenY = 0
        val screenWidth = 1920
        val screenHeight = 1080

        val fromFarLeft = clampWindowToScreen(
            WindowBounds(-2500, 100, 1240, 840),
            screenX,
            screenY,
            screenWidth,
            screenHeight,
        )
        assertEquals(WindowBounds(-1920, 100, 1240, 840), fromFarLeft)
        assertInside(fromFarLeft, screenX, screenY, screenWidth, screenHeight)

        val fromPrimary = clampWindowToScreen(
            WindowBounds(-100, 100, 1240, 840),
            screenX,
            screenY,
            screenWidth,
            screenHeight,
        )
        assertEquals(WindowBounds(-1240, 100, 1240, 840), fromPrimary)
        assertInside(fromPrimary, screenX, screenY, screenWidth, screenHeight)

        val alreadyOnLeft = clampWindowToScreen(
            WindowBounds(-1500, 100, 1240, 840),
            screenX,
            screenY,
            screenWidth,
            screenHeight,
        )
        assertEquals(WindowBounds(-1500, 100, 1240, 840), alreadyOnLeft)

        val tooLow = clampWindowToScreen(
            WindowBounds(-1000, 900, 1240, 840),
            screenX,
            screenY,
            screenWidth,
            screenHeight,
        )
        assertEquals(WindowBounds(-1240, 240, 1240, 840), tooLow)
        assertInside(tooLow, screenX, screenY, screenWidth, screenHeight)

        val oversized = clampWindowToScreen(
            WindowBounds(0, 0, 3000, 2000),
            screenX,
            screenY,
            screenWidth,
            screenHeight,
        )
        assertEquals(WindowBounds(-1920, 0, 1920, 1080), oversized)
    }

    @Test
    fun `negative coordinate monitor above clamps y fully inside`() {
        val screenX = 0
        val screenY = -1080
        val screenWidth = 1920
        val screenHeight = 1080

        val fromAbove = clampWindowToScreen(
            WindowBounds(100, -1200, 1200, 800),
            screenX,
            screenY,
            screenWidth,
            screenHeight,
        )
        assertEquals(WindowBounds(100, -1080, 1200, 800), fromAbove)

        val fromPrimary = clampWindowToScreen(
            WindowBounds(100, -500, 1200, 800),
            screenX,
            screenY,
            screenWidth,
            screenHeight,
        )
        assertEquals(WindowBounds(100, -800, 1200, 800), fromPrimary)

        val alreadyAbove = clampWindowToScreen(
            WindowBounds(100, -1000, 1200, 800),
            screenX,
            screenY,
            screenWidth,
            screenHeight,
        )
        assertEquals(WindowBounds(100, -1000, 1200, 800), alreadyAbove)
        assertInside(alreadyAbove, screenX, screenY, screenWidth, screenHeight)
    }

    @Test
    fun `monitor to the right with positive origin keeps windows inside its bounds`() {
        val screenX = 1920
        val screenY = 0
        val screenWidth = 2560
        val screenHeight = 1440

        val fromPrimary = clampWindowToScreen(
            WindowBounds(1500, 200, 1240, 840),
            screenX,
            screenY,
            screenWidth,
            screenHeight,
        )
        assertEquals(WindowBounds(1920, 200, 1240, 840), fromPrimary)
        assertInside(fromPrimary, screenX, screenY, screenWidth, screenHeight)

        val oversized = clampWindowToScreen(
            WindowBounds(1500, 200, 3000, 2000),
            screenX,
            screenY,
            screenWidth,
            screenHeight,
        )
        assertEquals(WindowBounds(1920, 0, 2560, 1440), oversized)

        val bottomRight = clampWindowToScreen(
            WindowBounds(9000, 9000, 1240, 840),
            screenX,
            screenY,
            screenWidth,
            screenHeight,
        )
        assertEquals(WindowBounds(3240, 600, 1240, 840), bottomRight)
    }

    @Test
    fun `screen near minimum size clamps size and position`() {
        val clamped = clampWindowToScreen(
            WindowBounds(50, 50, 1240, 840),
            screenX = 0,
            screenY = 0,
            screenWidth = 960,
            screenHeight = 640,
        )
        assertEquals(WindowBounds(0, 0, 960, 640), clamped)

        val negative = clampWindowToScreen(
            WindowBounds(-10, -10, 500, 300),
            screenX = 0,
            screenY = 0,
            screenWidth = 960,
            screenHeight = 640,
        )
        assertEquals(WindowBounds(0, 0, 860, 560), negative)
    }

    @Test
    fun `custom minimum sizes are honored`() {
        val smallerMin = clampWindowToScreen(
            bounds = WindowBounds(10, 10, 600, 400),
            screenX = 0,
            screenY = 0,
            screenWidth = 1920,
            screenHeight = 1080,
            minWidth = 800,
            minHeight = 500,
        )
        assertEquals(WindowBounds(10, 10, 800, 500), smallerMin)
        assertInside(smallerMin, 0, 0, 1920, 1080, minWidth = 800, minHeight = 500)

        val largerMin = clampWindowToScreen(
            bounds = WindowBounds(10, 10, 1600, 900),
            screenX = 0,
            screenY = 0,
            screenWidth = 1366,
            screenHeight = 768,
            minWidth = 1920,
            minHeight = 1080,
        )
        assertEquals(WindowBounds(0, 0, 1366, 768), largerMin)
    }

    @Test
    fun `non-positive saved sizes fall back to the minimum size`() {
        val clamped = clampWindowToScreen(
            WindowBounds(10, 10, -500, -300),
            screenX = 0,
            screenY = 0,
            screenWidth = 1920,
            screenHeight = 1080,
        )
        assertEquals(WindowBounds(10, 10, 860, 560), clamped)
    }

    @Test
    fun `degenerate zero sized screen yields an empty window at the screen origin`() {
        val clamped = clampWindowToScreen(
            WindowBounds(10, 20, 1200, 800),
            screenX = 100,
            screenY = 200,
            screenWidth = 0,
            screenHeight = 0,
        )
        assertEquals(WindowBounds(100, 200, 0, 0), clamped)
    }

    @Test
    fun `clamped windows satisfy size and containment invariants across layouts`() {
        data class Screen(val x: Int, val y: Int, val w: Int, val h: Int)

        val screens = listOf(
            Screen(0, 0, 1920, 1080),
            Screen(0, 0, 2560, 1440),
            Screen(0, 0, 1366, 768),
            Screen(0, 0, 960, 640),
            Screen(0, 0, 800, 600),
            Screen(-1920, 0, 1920, 1080),
            Screen(1920, 0, 2560, 1440),
            Screen(0, -1080, 1920, 1080),
            Screen(-2560, -360, 2560, 1440),
        )
        val boundsToTry = listOf(
            WindowBounds(-5000, -5000, 1240, 840),
            WindowBounds(5000, 5000, 1240, 840),
            WindowBounds(0, 0, 1240, 840),
            WindowBounds(-2500, 900, 400, 200),
            WindowBounds(1500, 700, 4000, 3000),
            WindowBounds(100, 100, 500, 300),
        )

        for (screen in screens) {
            for (bounds in boundsToTry) {
                val clamped = clampWindowToScreen(bounds, screen.x, screen.y, screen.w, screen.h)
                assertInside(clamped, screen.x, screen.y, screen.w, screen.h)
            }
        }
    }

    @Test
    fun `default minimum window constants are lowered for smaller displays`() {
        assertEquals(860, WINDOW_MIN_WIDTH_DP)
        assertEquals(560, WINDOW_MIN_HEIGHT_DP)
        val clamped = clampWindowToScreen(WindowBounds(10, 10, 100, 100), 0, 0, 1920, 1080)
        assertEquals(WindowBounds(10, 10, 860, 560), clamped)
    }

    @Test
    fun `select screen prefers largest overlap then nearest center`() {
        val primary = WindowBounds(0, 0, 1920, 1080)
        val left = WindowBounds(-1920, 0, 1920, 1080)
        val right = WindowBounds(1920, 0, 2560, 1440)
        val screens = listOf(primary, left, right)

        assertEquals(left, selectScreenForBounds(WindowBounds(-1500, 100, 1240, 840), screens))
        assertEquals(right, selectScreenForBounds(WindowBounds(2500, 200, 1240, 840), screens))
        // Straddles primary and right: more overlap on the right monitor wins.
        assertEquals(right, selectScreenForBounds(WindowBounds(1800, 100, 600, 400), screens))
        // Far off to the left: no overlap, nearest center is the left monitor.
        assertEquals(left, selectScreenForBounds(WindowBounds(-6000, 0, 400, 300), screens))
        // Far above everything: nearest center is the primary monitor.
        assertEquals(primary, selectScreenForBounds(WindowBounds(500, -4000, 400, 300), screens))

        assertNull(selectScreenForBounds(WindowBounds(0, 0, 100, 100), emptyList()))
        assertNull(selectScreenForBounds(WindowBounds(0, 0, 100, 100), listOf(WindowBounds(0, 0, 0, 0))))
    }

    @Test
    fun `clamp to screens recovers when a saved monitor is disconnected`() {
        val remaining = listOf(WindowBounds(0, 0, 1920, 1080), WindowBounds(-1920, 0, 1920, 1080))
        val fromRemovedRight = clampWindowToScreens(WindowBounds(2500, 100, 1240, 840), remaining)
        assertEquals(WindowBounds(680, 100, 1240, 840), fromRemovedRight)

        val onLeft = clampWindowToScreens(WindowBounds(-1500, 100, 1240, 840), remaining)
        assertEquals(WindowBounds(-1500, 100, 1240, 840), onLeft)

        val oversized = clampWindowToScreens(WindowBounds(-2500, 100, 3000, 2000), remaining)
        assertEquals(WindowBounds(-1920, 0, 1920, 1080), oversized)

        assertNull(clampWindowToScreens(WindowBounds(0, 0, 800, 600), emptyList()))
    }

    @Test
    fun `restored geometry centers missing position and clamps explicit position`() {
        val screens = listOf(WindowBounds(0, 0, 1920, 1080), WindowBounds(1920, 0, 2560, 1440))

        val centered = resolveRestoredWindowGeometry(width = 1240, height = 840, x = null, y = null, screens = screens)
        assertEquals(WindowBounds(340, 120, 1240, 840), centered.bounds)
        assertFalse(centered.hasExplicitPosition)

        val onSecondary = resolveRestoredWindowGeometry(width = 1240, height = 840, x = 2400, y = 200, screens = screens)
        assertEquals(WindowBounds(2400, 200, 1240, 840), onSecondary.bounds)
        assertTrue(onSecondary.hasExplicitPosition)

        val offScreen = resolveRestoredWindowGeometry(width = 1240, height = 840, x = 9000, y = 9000, screens = screens)
        assertEquals(WindowBounds(3240, 600, 1240, 840), offScreen.bounds)
        assertTrue(offScreen.hasExplicitPosition)

        val negativeMonitor = resolveRestoredWindowGeometry(
            width = 1240,
            height = 840,
            x = -2500,
            y = 100,
            screens = listOf(WindowBounds(0, 0, 1920, 1080), WindowBounds(-1920, 0, 1920, 1080)),
        )
        assertEquals(WindowBounds(-1920, 100, 1240, 840), negativeMonitor.bounds)
        assertTrue(negativeMonitor.hasExplicitPosition)

        val smallScreen = resolveRestoredWindowGeometry(
            width = 1240,
            height = 840,
            x = null,
            y = null,
            screens = listOf(WindowBounds(0, 0, 800, 500)),
        )
        assertEquals(WindowBounds(0, 0, 800, 500), smallScreen.bounds)
        assertFalse(smallScreen.hasExplicitPosition)

        // Only one coordinate present is treated as no saved position.
        val partialPosition = resolveRestoredWindowGeometry(
            width = 1240,
            height = 840,
            x = 300,
            y = null,
            screens = listOf(WindowBounds(0, 0, 1920, 1080)),
        )
        assertEquals(WindowBounds(340, 120, 1240, 840), partialPosition.bounds)
        assertFalse(partialPosition.hasExplicitPosition)
    }

    @Test
    fun `restored geometry falls back safely when no screens are reported`() {
        val headlessExplicit = resolveRestoredWindowGeometry(width = 100, height = 100, x = 40, y = 50, screens = emptyList())
        assertEquals(WindowBounds(40, 50, 860, 560), headlessExplicit.bounds)
        assertTrue(headlessExplicit.hasExplicitPosition)

        val headlessDefault = resolveRestoredWindowGeometry(width = 1240, height = 840, x = null, y = null, screens = emptyList())
        assertEquals(WindowBounds(0, 0, 1240, 840), headlessDefault.bounds)
        assertFalse(headlessDefault.hasExplicitPosition)

        val zeroScreens = resolveRestoredWindowGeometry(
            width = 1240,
            height = 840,
            x = 40,
            y = 50,
            screens = listOf(WindowBounds(0, 0, 0, 0)),
        )
        assertEquals(WindowBounds(40, 50, 1240, 840), zeroScreens.bounds)
    }

    @Test
    fun `effective minimum size shrinks to the smallest available screen`() {
        assertEquals(WindowSize(860, 560), effectiveMinimumWindowSize(screens = emptyList()))
        assertEquals(WindowSize(860, 560), effectiveMinimumWindowSize(screens = listOf(WindowBounds(0, 0, 1920, 1080))))
        // 1366x768 at 150% scaling reports roughly 911x512 logical units.
        assertEquals(
            WindowSize(860, 512),
            effectiveMinimumWindowSize(
                minWidth = 860,
                minHeight = 560,
                screens = listOf(WindowBounds(0, 0, 1920, 1080), WindowBounds(1920, 0, 911, 512)),
            ),
        )
        assertEquals(
            WindowSize(800, 480),
            effectiveMinimumWindowSize(
                minWidth = 860,
                minHeight = 560,
                screens = listOf(WindowBounds(0, 0, 800, 480)),
            ),
        )
        assertEquals(
            WindowSize(860, 560),
            effectiveMinimumWindowSize(screens = listOf(WindowBounds(0, 0, 0, 0))),
        )
    }

    @Test
    fun `floating bounds helper rejects invalid observations`() {
        assertEquals(WindowBounds(10, 20, 1200, 800), floatingBoundsOrNull(1200, 800, 10, 20))
        assertNull(floatingBoundsOrNull(0, 800, 10, 20))
        assertNull(floatingBoundsOrNull(1200, -1, 10, 20))
        assertNull(floatingBoundsOrNull(1200, 800, null, 20))
        assertNull(floatingBoundsOrNull(1200, 800, 10, null))
    }

    @Test
    fun `placement tracker keeps floating bounds while maximized or fullscreen`() {
        val floating = WindowBounds(100, 80, 1240, 840)
        val start = WindowPlacementTracker(floatingBounds = floating)
        assertFalse(start.shouldPersistMaximized())

        val maximized = start.onPhysicalPlacementObserved(WindowDisplayMode.MAXIMIZED)
        assertEquals(WindowDisplayMode.MAXIMIZED, maximized.placement)
        assertTrue(maximized.shouldPersistMaximized())
        // Observations while maximized are ignored so maximized bounds never replace floating bounds.
        assertEquals(maximized, maximized.observeFloatingBounds(WindowBounds(0, 0, 1920, 1040)))
        assertEquals(floating, maximized.floatingBounds)

        val entered = maximized.enterFullscreen()
        val fullscreen = entered.tracker
        assertEquals(WindowDisplayMode.FULLSCREEN, entered.targetPlacement)
        assertEquals(WindowDisplayMode.FULLSCREEN, fullscreen.placement)
        assertEquals(WindowDisplayMode.MAXIMIZED, fullscreen.fullscreenReturnPlacement)
        assertTrue(fullscreen.shouldPersistMaximized())
        assertEquals(fullscreen, fullscreen.observeFloatingBounds(WindowBounds(0, 0, 1920, 1080)))
        assertEquals(floating, fullscreen.floatingBounds)

        // Leaving fullscreen from a maximized window goes through Floating first.
        val exit = fullscreen.exitFullscreen()
        assertEquals(WindowDisplayMode.FLOATING, exit.targetPlacement)
        assertEquals(WindowDisplayMode.FLOATING, exit.tracker.placement)
        assertTrue(exit.tracker.pendingMaximizeRestore)
        assertTrue(exit.tracker.shouldPersistMaximized())
        assertEquals(floating, exit.tracker.floatingBounds)

        // Transient floating observations during the restore must not overwrite floating bounds.
        assertEquals(exit.tracker, exit.tracker.observeFloatingBounds(WindowBounds(0, 0, 1920, 1080)))
        // Transient fullscreen/floating physical reports while pending are ignored.
        assertEquals(exit.tracker, exit.tracker.onPhysicalPlacementObserved(WindowDisplayMode.FLOATING))
        assertEquals(exit.tracker, exit.tracker.onPhysicalPlacementObserved(WindowDisplayMode.FULLSCREEN))

        val restoring = exit.tracker.beginMaximizeRestore()
        assertEquals(WindowDisplayMode.MAXIMIZED, restoring.placement)
        assertTrue(restoring.pendingMaximizeRestore)
        assertEquals(floating, restoring.floatingBounds)

        // Physical Maximized observation completes the pending restore.
        val synced = restoring.onPhysicalPlacementObserved(WindowDisplayMode.MAXIMIZED)
        assertEquals(WindowDisplayMode.MAXIMIZED, synced.placement)
        assertFalse(synced.pendingMaximizeRestore)
        assertTrue(synced.shouldPersistMaximized())

        val settled = restoring.finishMaximizeRestore(WindowDisplayMode.MAXIMIZED)
        assertEquals(WindowDisplayMode.MAXIMIZED, settled.placement)
        assertFalse(settled.pendingMaximizeRestore)
        assertTrue(settled.shouldPersistMaximized())
        assertEquals(floating, settled.floatingBounds)
    }

    @Test
    fun `placement tracker fullscreen round trips and repeated toggles`() {
        val floating = WindowBounds(120, 90, 1240, 840)
        val start = WindowPlacementTracker(floatingBounds = floating)
        val fullscreen = start.enterFullscreen().tracker
        assertEquals(WindowDisplayMode.FLOATING, fullscreen.fullscreenReturnPlacement)
        assertFalse(fullscreen.shouldPersistMaximized())

        val exit = fullscreen.exitFullscreen()
        assertEquals(WindowDisplayMode.FLOATING, exit.targetPlacement)
        assertFalse(exit.tracker.pendingMaximizeRestore)
        assertFalse(exit.tracker.shouldPersistMaximized())
        assertEquals(floating, exit.tracker.floatingBounds)

        // Already floating: exiting fullscreen is a no-op; entering when fullscreen is a no-op.
        assertNull(exit.tracker.exitFullscreen().targetPlacement)
        assertNull(fullscreen.enterFullscreen().targetPlacement)

        // Toggling back into fullscreen during the transient maximize restore keeps Maximized.
        val maxStart = start.onPhysicalPlacementObserved(WindowDisplayMode.MAXIMIZED)
        val pending = maxStart.enterFullscreen().tracker.exitFullscreen().tracker
        assertTrue(pending.pendingMaximizeRestore)
        val reenter = pending.enterFullscreen()
        assertEquals(WindowDisplayMode.FULLSCREEN, reenter.targetPlacement)
        assertEquals(WindowDisplayMode.FULLSCREEN, reenter.tracker.placement)
        assertFalse(reenter.tracker.pendingMaximizeRestore)
        assertEquals(WindowDisplayMode.MAXIMIZED, reenter.tracker.fullscreenReturnPlacement)
        assertTrue(reenter.tracker.shouldPersistMaximized())
        val secondExit = reenter.tracker.exitFullscreen()
        assertTrue(secondExit.tracker.pendingMaximizeRestore)
        assertEquals(floating, secondExit.tracker.floatingBounds)

        // If Maximized cannot be restored, the settled fallback is Floating and not persisted as maximized.
        val failed = pending.beginMaximizeRestore().finishMaximizeRestore(WindowDisplayMode.FLOATING)
        assertEquals(WindowDisplayMode.FLOATING, failed.placement)
        assertFalse(failed.pendingMaximizeRestore)
        assertFalse(failed.shouldPersistMaximized())
        val resized = WindowBounds(140, 100, 1100, 760)
        assertEquals(resized, failed.observeFloatingBounds(resized).floatingBounds)
    }

    @Test
    fun `placement tracker follows external placement changes and fullscreen observation`() {
        val floating = WindowBounds(100, 80, 1240, 840)
        val start = WindowPlacementTracker(floatingBounds = floating)
        val maximized = start.onPhysicalPlacementObserved(WindowDisplayMode.MAXIMIZED)
        val restored = maximized.onPhysicalPlacementObserved(WindowDisplayMode.FLOATING)
        assertEquals(WindowDisplayMode.FLOATING, restored.placement)
        assertFalse(restored.shouldPersistMaximized())
        val newBounds = WindowBounds(200, 120, 1000, 700)
        assertEquals(newBounds, restored.observeFloatingBounds(newBounds).floatingBounds)

        // Entering fullscreen outside our toggle still remembers the maximized state.
        val externalFullscreen = maximized.onPhysicalPlacementObserved(WindowDisplayMode.FULLSCREEN)
        assertEquals(WindowDisplayMode.FULLSCREEN, externalFullscreen.placement)
        assertEquals(WindowDisplayMode.MAXIMIZED, externalFullscreen.fullscreenReturnPlacement)
        assertTrue(externalFullscreen.shouldPersistMaximized())
        assertEquals(floating, externalFullscreen.floatingBounds)

        // Leaving external fullscreen restores maximized through floating; other external changes
        // while not pending are followed normally.
        val exit = externalFullscreen.exitFullscreen().tracker
        assertTrue(exit.pendingMaximizeRestore)
        assertEquals(WindowDisplayMode.MAXIMIZED, exit.fullscreenReturnPlacement)

        val fullscreenFromFloating = start.onPhysicalPlacementObserved(WindowDisplayMode.FULLSCREEN)
        assertEquals(WindowDisplayMode.FLOATING, fullscreenFromFloating.fullscreenReturnPlacement)
        assertFalse(fullscreenFromFloating.shouldPersistMaximized())

        // Leaving fullscreen in that case stays floating with no pending restore.
        val floatingExit = fullscreenFromFloating.exitFullscreen().tracker
        assertEquals(WindowDisplayMode.FLOATING, floatingExit.placement)
        assertFalse(floatingExit.pendingMaximizeRestore)
        assertEquals(floating, floatingExit.floatingBounds)
    }

    private fun assertInside(
        bounds: WindowBounds,
        screenX: Int,
        screenY: Int,
        screenWidth: Int,
        screenHeight: Int,
        minWidth: Int = WINDOW_MIN_WIDTH_DP,
        minHeight: Int = WINDOW_MIN_HEIGHT_DP,
    ) {
        val expectedMinWidth = minOf(minWidth, screenWidth)
        val expectedMinHeight = minOf(minHeight, screenHeight)
        assertTrue(
            "width=${bounds.width} not in $expectedMinWidth..$screenWidth",
            bounds.width >= expectedMinWidth && bounds.width <= screenWidth,
        )
        assertTrue(
            "height=${bounds.height} not in $expectedMinHeight..$screenHeight",
            bounds.height >= expectedMinHeight && bounds.height <= screenHeight,
        )
        assertTrue(
            "x=${bounds.x} is left of screen $screenX",
            bounds.x >= screenX,
        )
        assertTrue(
            "right edge ${bounds.x + bounds.width} exceeds ${screenX + screenWidth}",
            bounds.x + bounds.width <= screenX + screenWidth,
        )
        assertTrue(
            "y=${bounds.y} is above screen $screenY",
            bounds.y >= screenY,
        )
        assertTrue(
            "bottom edge ${bounds.y + bounds.height} exceeds ${screenY + screenHeight}",
            bounds.y + bounds.height <= screenY + screenHeight,
        )
    }
}
