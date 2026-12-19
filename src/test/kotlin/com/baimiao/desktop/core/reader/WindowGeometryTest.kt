package com.baimiao.desktop.core.reader

import org.junit.Assert.assertEquals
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
        assertEquals(WindowBounds(x = 960, y = 440, width = 960, height = 640), clamped)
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
    fun `screen exactly at minimum size clamps size and position`() {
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
        assertEquals(WindowBounds(0, 0, 960, 640), negative)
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
        assertEquals(WindowBounds(10, 10, 960, 640), clamped)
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

    private fun assertInside(
        bounds: WindowBounds,
        screenX: Int,
        screenY: Int,
        screenWidth: Int,
        screenHeight: Int,
        minWidth: Int = 960,
        minHeight: Int = 640,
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
