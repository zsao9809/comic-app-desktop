package com.baimiao.desktop.ui.screens.reader

import com.baimiao.desktop.core.model.Chapter
import com.baimiao.desktop.core.reader.zoomContentPoint
import com.baimiao.desktop.data.settings.ReaderMode
import com.baimiao.desktop.data.settings.ReadingDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderInteractionMathTest {
    private fun chapter(
        id: String,
        title: String = "Chapter $id",
        number: String? = null,
    ): Chapter = Chapter(
        sourceId = "dongman",
        id = id,
        mangaId = "manga-1",
        title = title,
        number = number,
    )

    @Test
    fun `tap zones split at 32 and 68 percent`() {
        assertEquals(ReaderTapZone.LEFT, tapZoneFor(0f, 1000f))
        assertEquals(ReaderTapZone.LEFT, tapZoneFor(319f, 1000f))
        assertEquals(ReaderTapZone.CENTER, tapZoneFor(320f, 1000f))
        assertEquals(ReaderTapZone.CENTER, tapZoneFor(500f, 1000f))
        assertEquals(ReaderTapZone.CENTER, tapZoneFor(680f, 1000f))
        assertEquals(ReaderTapZone.RIGHT, tapZoneFor(681f, 1000f))
        assertEquals(ReaderTapZone.RIGHT, tapZoneFor(1000f, 1000f))
        assertEquals(ReaderTapZone.CENTER, tapZoneFor(50f, 0f))
    }

    @Test
    fun `paged tap actions follow direction and mirror in RTL`() {
        assertEquals(ReaderTapAction.PREVIOUS_PAGE, tapAction(ReaderTapZone.LEFT, ReaderMode.PAGED, ReadingDirection.LTR, zoomed = false))
        assertEquals(ReaderTapAction.NEXT_PAGE, tapAction(ReaderTapZone.RIGHT, ReaderMode.PAGED, ReadingDirection.LTR, zoomed = false))
        assertEquals(ReaderTapAction.NEXT_PAGE, tapAction(ReaderTapZone.LEFT, ReaderMode.PAGED, ReadingDirection.RTL, zoomed = false))
        assertEquals(ReaderTapAction.PREVIOUS_PAGE, tapAction(ReaderTapZone.RIGHT, ReaderMode.PAGED, ReadingDirection.RTL, zoomed = false))
        assertEquals(ReaderTapAction.TOGGLE_CHROME, tapAction(ReaderTapZone.CENTER, ReaderMode.PAGED, ReadingDirection.RTL, zoomed = false))
    }

    @Test
    fun `zoomed taps and vertical taps only toggle chrome`() {
        assertEquals(ReaderTapAction.TOGGLE_CHROME, tapAction(ReaderTapZone.LEFT, ReaderMode.PAGED, ReadingDirection.LTR, zoomed = true))
        assertEquals(ReaderTapAction.TOGGLE_CHROME, tapAction(ReaderTapZone.RIGHT, ReaderMode.PAGED, ReadingDirection.RTL, zoomed = true))
        for (zone in ReaderTapZone.entries) {
            assertEquals(ReaderTapAction.TOGGLE_CHROME, tapAction(zone, ReaderMode.VERTICAL, ReadingDirection.RTL, zoomed = false))
        }
    }

    @Test
    fun `hidden chrome tap reveals without flipping off across modes and directions`() {
        for (direction in ReadingDirection.entries) {
            for (zone in ReaderTapZone.entries) {
                val vertical = resolveReaderTap(
                    chromeVisibleBefore = false,
                    zone = zone,
                    mode = ReaderMode.VERTICAL,
                    direction = direction,
                    zoomed = false,
                )
                assertTrue(vertical.chromeVisible)
                assertEquals(PageTurn.NONE, vertical.pageTurn)
            }
            val center = resolveReaderTap(
                chromeVisibleBefore = false,
                zone = ReaderTapZone.CENTER,
                mode = ReaderMode.PAGED,
                direction = direction,
                zoomed = false,
            )
            assertTrue(center.chromeVisible)
            assertEquals(PageTurn.NONE, center.pageTurn)

            val left = resolveReaderTap(
                chromeVisibleBefore = false,
                zone = ReaderTapZone.LEFT,
                mode = ReaderMode.PAGED,
                direction = direction,
                zoomed = false,
            )
            assertTrue(left.chromeVisible)
            assertEquals(
                if (direction == ReadingDirection.RTL) PageTurn.NEXT else PageTurn.PREVIOUS,
                left.pageTurn,
            )

            val right = resolveReaderTap(
                chromeVisibleBefore = false,
                zone = ReaderTapZone.RIGHT,
                mode = ReaderMode.PAGED,
                direction = direction,
                zoomed = false,
            )
            assertTrue(right.chromeVisible)
            assertEquals(
                if (direction == ReadingDirection.RTL) PageTurn.PREVIOUS else PageTurn.NEXT,
                right.pageTurn,
            )
        }
    }

    @Test
    fun `hidden chrome tap when zoomed reveals and never turns a page`() {
        for (zone in ReaderTapZone.entries) {
            val resolution = resolveReaderTap(
                chromeVisibleBefore = false,
                zone = zone,
                mode = ReaderMode.PAGED,
                direction = ReadingDirection.LTR,
                zoomed = true,
            )
            assertTrue(resolution.chromeVisible)
            assertEquals(PageTurn.NONE, resolution.pageTurn)
        }
    }

    @Test
    fun `visible chrome tap hides only on toggle actions and page turns keep chrome visible`() {
        for (zone in ReaderTapZone.entries) {
            val vertical = resolveReaderTap(
                chromeVisibleBefore = true,
                zone = zone,
                mode = ReaderMode.VERTICAL,
                direction = ReadingDirection.LTR,
                zoomed = false,
            )
            assertFalse(vertical.chromeVisible)
            assertEquals(PageTurn.NONE, vertical.pageTurn)

            val pagedCenter = resolveReaderTap(
                chromeVisibleBefore = true,
                zone = ReaderTapZone.CENTER,
                mode = ReaderMode.PAGED,
                direction = ReadingDirection.RTL,
                zoomed = false,
            )
            assertFalse(pagedCenter.chromeVisible)
            assertEquals(PageTurn.NONE, pagedCenter.pageTurn)
        }

        val pagedLeftLtr = resolveReaderTap(
            chromeVisibleBefore = true,
            zone = ReaderTapZone.LEFT,
            mode = ReaderMode.PAGED,
            direction = ReadingDirection.LTR,
            zoomed = false,
        )
        assertTrue(pagedLeftLtr.chromeVisible)
        assertEquals(PageTurn.PREVIOUS, pagedLeftLtr.pageTurn)

        val pagedRightRtl = resolveReaderTap(
            chromeVisibleBefore = true,
            zone = ReaderTapZone.RIGHT,
            mode = ReaderMode.PAGED,
            direction = ReadingDirection.RTL,
            zoomed = false,
        )
        assertTrue(pagedRightRtl.chromeVisible)
        assertEquals(PageTurn.PREVIOUS, pagedRightRtl.pageTurn)

        for (zone in ReaderTapZone.entries) {
            val zoomed = resolveReaderTap(
                chromeVisibleBefore = true,
                zone = zone,
                mode = ReaderMode.PAGED,
                direction = ReadingDirection.LTR,
                zoomed = true,
            )
            assertFalse(zoomed.chromeVisible)
            assertEquals(PageTurn.NONE, zoomed.pageTurn)
        }
    }

    @Test
    fun `consecutive taps reveal chrome first and hide it on the next tap`() {
        var visible = false
        val first = resolveReaderTap(visible, ReaderTapZone.CENTER, ReaderMode.VERTICAL, ReadingDirection.LTR, zoomed = false)
        visible = first.chromeVisible
        assertTrue(visible)
        assertEquals(PageTurn.NONE, first.pageTurn)

        val second = resolveReaderTap(visible, ReaderTapZone.CENTER, ReaderMode.VERTICAL, ReadingDirection.LTR, zoomed = false)
        visible = second.chromeVisible
        assertFalse(visible)
        assertEquals(PageTurn.NONE, second.pageTurn)

        val third = resolveReaderTap(visible, ReaderTapZone.CENTER, ReaderMode.VERTICAL, ReadingDirection.LTR, zoomed = false)
        assertTrue(third.chromeVisible)
        assertEquals(PageTurn.NONE, third.pageTurn)
    }

    @Test
    fun `paged side tap while hidden reveals and turns then visible side tap keeps chrome`() {
        val hiddenSide = resolveReaderTap(false, ReaderTapZone.RIGHT, ReaderMode.PAGED, ReadingDirection.LTR, zoomed = false)
        assertTrue(hiddenSide.chromeVisible)
        assertEquals(PageTurn.NEXT, hiddenSide.pageTurn)

        val visibleSide = resolveReaderTap(
            chromeVisibleBefore = hiddenSide.chromeVisible,
            zone = ReaderTapZone.LEFT,
            mode = ReaderMode.PAGED,
            direction = ReadingDirection.LTR,
            zoomed = false,
        )
        assertTrue(visibleSide.chromeVisible)
        assertEquals(PageTurn.PREVIOUS, visibleSide.pageTurn)

        val visibleCenter = resolveReaderTap(
            chromeVisibleBefore = visibleSide.chromeVisible,
            zone = ReaderTapZone.CENTER,
            mode = ReaderMode.PAGED,
            direction = ReadingDirection.LTR,
            zoomed = false,
        )
        assertFalse(visibleCenter.chromeVisible)
        assertEquals(PageTurn.NONE, visibleCenter.pageTurn)
    }

    @Test
    fun `mouse move chrome reveal ignores stationary events and throttles visible resets`() {
        assertFalse(
            shouldTouchChromeForMouseMove(
                chromeVisible = false,
                lastMouseTouchAtMs = null,
                nowMs = 1_000L,
                isRealMouseMove = false,
            ),
        )
        assertFalse(
            shouldTouchChromeForMouseMove(
                chromeVisible = true,
                lastMouseTouchAtMs = 1_000L,
                nowMs = 1_500L,
                isRealMouseMove = false,
            ),
        )

        // Hidden chrome reveals on the first real mouse movement regardless of throttle history.
        assertTrue(
            shouldTouchChromeForMouseMove(
                chromeVisible = false,
                lastMouseTouchAtMs = 1_000L,
                nowMs = 1_001L,
                isRealMouseMove = true,
            ),
        )

        // Visible chrome resets once, then ignores moves until the throttle window elapses.
        assertTrue(
            shouldTouchChromeForMouseMove(
                chromeVisible = true,
                lastMouseTouchAtMs = null,
                nowMs = 2_000L,
                isRealMouseMove = true,
            ),
        )
        assertFalse(
            shouldTouchChromeForMouseMove(
                chromeVisible = true,
                lastMouseTouchAtMs = 2_000L,
                nowMs = 2_249L,
                isRealMouseMove = true,
            ),
        )
        assertTrue(
            shouldTouchChromeForMouseMove(
                chromeVisible = true,
                lastMouseTouchAtMs = 2_000L,
                nowMs = 2_250L,
                isRealMouseMove = true,
            ),
        )
        assertTrue(
            shouldTouchChromeForMouseMove(
                chromeVisible = true,
                lastMouseTouchAtMs = 2_000L,
                nowMs = 1_999L,
                isRealMouseMove = true,
            ),
        )
    }

    @Test
    fun `arrow keys map to next and previous pages per mode and direction`() {
        assertEquals(PageTurn.NEXT, arrowPageTurn(ReaderMode.PAGED, ReadingDirection.LTR, ArrowKey.RIGHT))
        assertEquals(PageTurn.PREVIOUS, arrowPageTurn(ReaderMode.PAGED, ReadingDirection.LTR, ArrowKey.LEFT))
        assertEquals(PageTurn.NEXT, arrowPageTurn(ReaderMode.PAGED, ReadingDirection.RTL, ArrowKey.LEFT))
        assertEquals(PageTurn.PREVIOUS, arrowPageTurn(ReaderMode.PAGED, ReadingDirection.RTL, ArrowKey.RIGHT))
        assertEquals(PageTurn.NEXT, arrowPageTurn(ReaderMode.PAGED, ReadingDirection.RTL, ArrowKey.DOWN))
        assertEquals(PageTurn.PREVIOUS, arrowPageTurn(ReaderMode.PAGED, ReadingDirection.RTL, ArrowKey.UP))
        assertEquals(PageTurn.NEXT, arrowPageTurn(ReaderMode.VERTICAL, ReadingDirection.LTR, ArrowKey.DOWN))
        assertEquals(PageTurn.PREVIOUS, arrowPageTurn(ReaderMode.VERTICAL, ReadingDirection.LTR, ArrowKey.UP))
        assertEquals(PageTurn.NONE, arrowPageTurn(ReaderMode.VERTICAL, ReadingDirection.LTR, ArrowKey.LEFT))
        assertEquals(PageTurn.NONE, arrowPageTurn(ReaderMode.VERTICAL, ReadingDirection.LTR, ArrowKey.RIGHT))
    }

    @Test
    fun `wheel factor zooms in on negative delta and out on positive delta`() {
        assertTrue(wheelZoomFactor(-1f) > 1f)
        assertTrue(wheelZoomFactor(1f) < 1f)
        assertEquals(1f, wheelZoomFactor(-1f) * wheelZoomFactor(1f), 0.0001f)
    }

    @Test
    fun `horizontal prefetch triggers near the end only with positive preload in paged mode`() {
        assertTrue(shouldPreloadHorizontalNext(currentPage = 8, lastPageIndex = 9, preloadPages = 2, mode = ReaderMode.PAGED))
        assertTrue(shouldPreloadHorizontalNext(currentPage = 7, lastPageIndex = 9, preloadPages = 2, mode = ReaderMode.PAGED))
        assertFalse(shouldPreloadHorizontalNext(currentPage = 6, lastPageIndex = 9, preloadPages = 2, mode = ReaderMode.PAGED))
        // preload=4 triggers one page earlier, preload=0 disables it entirely.
        assertTrue(shouldPreloadHorizontalNext(currentPage = 5, lastPageIndex = 9, preloadPages = 4, mode = ReaderMode.PAGED))
        assertFalse(shouldPreloadHorizontalNext(currentPage = 9, lastPageIndex = 9, preloadPages = 0, mode = ReaderMode.PAGED))
        assertFalse(shouldPreloadHorizontalNext(currentPage = 9, lastPageIndex = 9, preloadPages = 2, mode = ReaderMode.VERTICAL))
        assertFalse(shouldPreloadHorizontalNext(currentPage = 0, lastPageIndex = -1, preloadPages = 2, mode = ReaderMode.PAGED))
    }

    // ---------------------------------------------------------------------
    // Brightness
    // ---------------------------------------------------------------------

    @Test
    fun `brightness dim alpha follows the mobile 80 percent linear curve`() {
        assertEquals(0f, readerBrightnessDimAlpha(-1f), 0.0001f)
        assertEquals(0f, readerBrightnessDimAlpha(-0.01f), 0.0001f)
        assertEquals(0f, readerBrightnessDimAlpha(Float.NaN), 0.0001f)
        assertEquals(0.80f, readerBrightnessDimAlpha(0f), 0.0001f)
        assertEquals(0.60f, readerBrightnessDimAlpha(0.25f), 0.0001f)
        assertEquals(0.40f, readerBrightnessDimAlpha(0.5f), 0.0001f)
        assertEquals(0f, readerBrightnessDimAlpha(1f), 0.0001f)
        assertEquals(0f, readerBrightnessDimAlpha(2f), 0.0001f)
    }

    @Test
    fun `brightness slider value percent and label match follow-system and custom states`() {
        assertEquals(0.5f, readerBrightnessSliderValue(-1f), 0.0001f)
        assertEquals(0.5f, readerBrightnessSliderValue(Float.NaN), 0.0001f)
        assertEquals(0f, readerBrightnessSliderValue(0f), 0.0001f)
        assertEquals(0.375f, readerBrightnessSliderValue(0.375f), 0.0001f)
        assertEquals(1f, readerBrightnessSliderValue(1f), 0.0001f)
        assertEquals(1f, readerBrightnessSliderValue(5f), 0.0001f)

        assertEquals(50, readerBrightnessPercent(-1f))
        assertEquals(50, readerBrightnessPercent(Float.NaN))
        assertEquals(0, readerBrightnessPercent(0f))
        assertEquals(50, readerBrightnessPercent(0.5f))
        assertEquals(33, readerBrightnessPercent(0.333f))
        assertEquals(100, readerBrightnessPercent(1f))
        assertEquals(100, readerBrightnessPercent(2f))

        assertEquals("跟随系统", readerBrightnessLabel(-1f))
        assertEquals("跟随系统", readerBrightnessLabel(-0.5f))
        assertEquals("跟随系统", readerBrightnessLabel(Float.NaN))
        assertEquals("自定义 0%", readerBrightnessLabel(0f))
        assertEquals("自定义 50%", readerBrightnessLabel(0.5f))
        assertEquals("自定义 33%", readerBrightnessLabel(0.333f))
        assertEquals("自定义 100%", readerBrightnessLabel(1f))
        assertEquals("自定义 100%", readerBrightnessLabel(2f))
    }

    // ---------------------------------------------------------------------
    // Paged previous preload
    // ---------------------------------------------------------------------

    @Test
    fun `horizontal previous preload triggers on the first pages including page zero with zero preload`() {
        assertTrue(shouldPreloadHorizontalPrevious(currentPage = 0, preloadPages = 0, mode = ReaderMode.PAGED))
        assertFalse(shouldPreloadHorizontalPrevious(currentPage = 1, preloadPages = 0, mode = ReaderMode.PAGED))
        assertFalse(shouldPreloadHorizontalPrevious(currentPage = -1, preloadPages = 0, mode = ReaderMode.PAGED))

        assertTrue(shouldPreloadHorizontalPrevious(currentPage = 0, preloadPages = 2, mode = ReaderMode.PAGED))
        assertTrue(shouldPreloadHorizontalPrevious(currentPage = 1, preloadPages = 2, mode = ReaderMode.PAGED))
        assertTrue(shouldPreloadHorizontalPrevious(currentPage = 2, preloadPages = 2, mode = ReaderMode.PAGED))
        assertFalse(shouldPreloadHorizontalPrevious(currentPage = 3, preloadPages = 2, mode = ReaderMode.PAGED))

        // preloadPages is clamped to 0..4 before comparing.
        assertTrue(shouldPreloadHorizontalPrevious(currentPage = 0, preloadPages = -3, mode = ReaderMode.PAGED))
        assertFalse(shouldPreloadHorizontalPrevious(currentPage = 1, preloadPages = -3, mode = ReaderMode.PAGED))
        assertTrue(shouldPreloadHorizontalPrevious(currentPage = 4, preloadPages = 99, mode = ReaderMode.PAGED))
        assertFalse(shouldPreloadHorizontalPrevious(currentPage = 5, preloadPages = 99, mode = ReaderMode.PAGED))

        assertFalse(shouldPreloadHorizontalPrevious(currentPage = 0, preloadPages = 4, mode = ReaderMode.VERTICAL))
        assertFalse(shouldPreloadHorizontalPrevious(currentPage = -5, preloadPages = 4, mode = ReaderMode.PAGED))
    }

    // ---------------------------------------------------------------------
    // Scroll / swipe page turns
    // ---------------------------------------------------------------------

    @Test
    fun `horizontal scroll turns pages with LTR and RTL mirroring`() {
        assertEquals(PageTurn.PREVIOUS, horizontalScrollPageTurn(deltaX = 1f, deltaY = 0f, direction = ReadingDirection.LTR))
        assertEquals(PageTurn.NEXT, horizontalScrollPageTurn(deltaX = -1f, deltaY = 0f, direction = ReadingDirection.LTR))
        assertEquals(PageTurn.NEXT, horizontalScrollPageTurn(deltaX = 1f, deltaY = 0f, direction = ReadingDirection.RTL))
        assertEquals(PageTurn.PREVIOUS, horizontalScrollPageTurn(deltaX = -1f, deltaY = 0f, direction = ReadingDirection.RTL))
        // Boundary magnitudes at the epsilon threshold still count.
        assertEquals(PageTurn.NEXT, horizontalScrollPageTurn(deltaX = -0.01f, deltaY = 0f, direction = ReadingDirection.LTR))
        assertEquals(PageTurn.NEXT, horizontalScrollPageTurn(deltaX = 0.01f, deltaY = 0f, direction = ReadingDirection.RTL))
    }

    @Test
    fun `vertical wheel scroll turns pages down next up previous regardless of direction`() {
        for (direction in ReadingDirection.entries) {
            assertEquals(PageTurn.NEXT, horizontalScrollPageTurn(deltaX = 0f, deltaY = 1f, direction = direction))
            assertEquals(PageTurn.NEXT, horizontalScrollPageTurn(deltaX = 0f, deltaY = 0.5f, direction = direction))
            assertEquals(PageTurn.PREVIOUS, horizontalScrollPageTurn(deltaX = 0f, deltaY = -1f, direction = direction))
            assertEquals(PageTurn.PREVIOUS, horizontalScrollPageTurn(deltaX = 0f, deltaY = -0.02f, direction = direction))
        }
    }

    @Test
    fun `horizontal scroll wins over vertical and tiny or non-finite deltas return none`() {
        // x wins when it is significant, even if y points the opposite way.
        assertEquals(PageTurn.PREVIOUS, horizontalScrollPageTurn(deltaX = 1f, deltaY = -1f, direction = ReadingDirection.LTR))
        assertEquals(PageTurn.NEXT, horizontalScrollPageTurn(deltaX = 1f, deltaY = -1f, direction = ReadingDirection.RTL))
        assertEquals(PageTurn.NEXT, horizontalScrollPageTurn(deltaX = -1f, deltaY = 1f, direction = ReadingDirection.LTR))
        assertEquals(PageTurn.PREVIOUS, horizontalScrollPageTurn(deltaX = -1f, deltaY = 1f, direction = ReadingDirection.RTL))

        // Noise below epsilon on x falls back to y.
        assertEquals(PageTurn.NEXT, horizontalScrollPageTurn(deltaX = 0.001f, deltaY = 1f, direction = ReadingDirection.LTR))
        assertEquals(PageTurn.PREVIOUS, horizontalScrollPageTurn(deltaX = -0.001f, deltaY = -1f, direction = ReadingDirection.RTL))
        assertEquals(PageTurn.NONE, horizontalScrollPageTurn(deltaX = 0f, deltaY = 0f, direction = ReadingDirection.LTR))
        assertEquals(PageTurn.NONE, horizontalScrollPageTurn(deltaX = 0.001f, deltaY = -0.001f, direction = ReadingDirection.LTR))
        assertEquals(PageTurn.NONE, horizontalScrollPageTurn(deltaX = Float.NaN, deltaY = Float.NaN, direction = ReadingDirection.LTR))
        assertEquals(PageTurn.NEXT, horizontalScrollPageTurn(deltaX = Float.NaN, deltaY = 1f, direction = ReadingDirection.LTR))
        assertEquals(PageTurn.NONE, horizontalScrollPageTurn(deltaX = 0f, deltaY = Float.NaN, direction = ReadingDirection.LTR))
        assertEquals(PageTurn.NONE, horizontalScrollPageTurn(deltaX = Float.NEGATIVE_INFINITY, deltaY = 0f, direction = ReadingDirection.LTR))
    }

    @Test
    fun `swipe page turn maps drag direction for both reading directions`() {
        assertEquals(PageTurn.PREVIOUS, swipePageTurn(10f, ReadingDirection.LTR))
        assertEquals(PageTurn.NEXT, swipePageTurn(-10f, ReadingDirection.LTR))
        assertEquals(PageTurn.NEXT, swipePageTurn(10f, ReadingDirection.RTL))
        assertEquals(PageTurn.PREVIOUS, swipePageTurn(-10f, ReadingDirection.RTL))
        assertEquals(PageTurn.NONE, swipePageTurn(0f, ReadingDirection.LTR))
        assertEquals(PageTurn.NONE, swipePageTurn(0f, ReadingDirection.RTL))
        assertEquals(PageTurn.NONE, swipePageTurn(Float.NaN, ReadingDirection.LTR))
        assertEquals(PageTurn.NONE, swipePageTurn(Float.POSITIVE_INFINITY, ReadingDirection.RTL))

        // horizontalSwipePageTurn is the same mapping exposed under its gesture-oriented name.
        assertEquals(PageTurn.PREVIOUS, horizontalSwipePageTurn(10f, ReadingDirection.LTR))
        assertEquals(PageTurn.NEXT, horizontalSwipePageTurn(-10f, ReadingDirection.LTR))
        assertEquals(PageTurn.NEXT, horizontalSwipePageTurn(10f, ReadingDirection.RTL))
        assertEquals(PageTurn.PREVIOUS, horizontalSwipePageTurn(-10f, ReadingDirection.RTL))
        assertEquals(PageTurn.NONE, horizontalSwipePageTurn(0f, ReadingDirection.RTL))
    }

    // ---------------------------------------------------------------------
    // Pinch zoom
    // ---------------------------------------------------------------------

    @Test
    fun `pinch zoom keeps the content under the centroid fixed`() {
        val centered = pinchZoomTarget(
            currentScale = 1f,
            currentOffsetX = 0f,
            currentOffsetY = 0f,
            zoomChange = 2f,
            panX = 0f,
            panY = 0f,
            centroidX = 250f,
            centroidY = 200f,
            width = 1000f,
            height = 800f,
        )
        assertEquals(2f, centered.scale, 0.0001f)
        assertEquals(250f, centered.offsetX, 0.0001f)
        assertEquals(200f, centered.offsetY, 0.0001f)
        val (screenX, screenY) = zoomContentPoint(centered, 1000f, 800f, 250f, 200f)
        assertEquals(250f, screenX, 0.001f)
        assertEquals(200f, screenY, 0.001f)

        // Zooming further from an already zoomed, offset state keeps the anchor content fixed.
        val zoomed = pinchZoomTarget(
            currentScale = 2f,
            currentOffsetX = 100f,
            currentOffsetY = 50f,
            zoomChange = 1.5f,
            panX = 0f,
            panY = 0f,
            centroidX = 600f,
            centroidY = 500f,
            width = 1000f,
            height = 800f,
        )
        assertEquals(3f, zoomed.scale, 0.0001f)
        assertEquals(100f, zoomed.offsetX, 0.0001f)
        assertEquals(25f, zoomed.offsetY, 0.0001f)
        // Before the pinch, content point (500, 425) was under screen point (600, 500).
        val before = zoomContentPoint(
            com.baimiao.desktop.core.reader.ReaderZoomTransform(2f, 100f, 50f),
            1000f,
            800f,
            500f,
            425f,
        )
        assertEquals(600f, before.first, 0.001f)
        assertEquals(500f, before.second, 0.001f)
        val after = zoomContentPoint(zoomed, 1000f, 800f, 500f, 425f)
        assertEquals(600f, after.first, 0.001f)
        assertEquals(500f, after.second, 0.001f)
    }

    @Test
    fun `pinch zoom adds pan and clamps scale and offsets`() {
        // Pan is added to the anchor-preserving zoomed offset.
        val panned = pinchZoomTarget(2f, 100f, 50f, 1f, 12f, -10f, 600f, 500f, 1000f, 800f)
        assertEquals(2f, panned.scale, 0.0001f)
        assertEquals(112f, panned.offsetX, 0.0001f)
        assertEquals(40f, panned.offsetY, 0.0001f)

        // Pan is clamped to the scaled content bounds at scale 2 (max 500 x 400).
        val clampedPan = pinchZoomTarget(2f, 0f, 0f, 1f, 10_000f, -10_000f, 500f, 400f, 1000f, 800f)
        assertEquals(2f, clampedPan.scale, 0.0001f)
        assertEquals(500f, clampedPan.offsetX, 0.0001f)
        assertEquals(-400f, clampedPan.offsetY, 0.0001f)

        // Zoom-derived offset is also clamped at scale 3 (max 1000 x 800).
        val clampedZoom = pinchZoomTarget(1f, 0f, 0f, 3f, 5000f, 5000f, 0f, 0f, 1000f, 800f)
        assertEquals(3f, clampedZoom.scale, 0.0001f)
        assertEquals(1000f, clampedZoom.offsetX, 0.0001f)
        assertEquals(800f, clampedZoom.offsetY, 0.0001f)

        // Scale is clamped to 1..5; collapsing back to 1 zeroes the offsets.
        val maxed = pinchZoomTarget(4f, 0f, 0f, 2f, 0f, 0f, 500f, 400f, 1000f, 800f)
        assertEquals(5f, maxed.scale, 0.0001f)
        assertEquals(0f, maxed.offsetX, 0.0001f)
        assertEquals(0f, maxed.offsetY, 0.0001f)
        val minimized = pinchZoomTarget(2f, 300f, 200f, 0.1f, 0f, 0f, 600f, 500f, 1000f, 800f)
        assertEquals(1f, minimized.scale, 0.0001f)
        assertEquals(0f, minimized.offsetX, 0.0001f)
        assertEquals(0f, minimized.offsetY, 0.0001f)
    }

    @Test
    fun `pinch zoom ignores NaN zoom change and clamps zero or negative zoom to scale one`() {
        // NaN zoom change is neutral; pan still applies while zoomed.
        val neutral = pinchZoomTarget(2f, 10f, 20f, Float.NaN, 5f, 5f, 500f, 400f, 1000f, 800f)
        assertEquals(2f, neutral.scale, 0.0001f)
        assertEquals(15f, neutral.offsetX, 0.0001f)
        assertEquals(25f, neutral.offsetY, 0.0001f)

        // Zero or negative zoom factors clamp the multiplied scale to 1 and reset offsets.
        listOf(0f, -2f).forEach { shrinkingZoom ->
            val result = pinchZoomTarget(2f, 10f, 20f, shrinkingZoom, 5f, 5f, 500f, 400f, 1000f, 800f)
            assertEquals("zoomChange=$shrinkingZoom", 1f, result.scale, 0.0001f)
            assertEquals("zoomChange=$shrinkingZoom", 0f, result.offsetX, 0.0001f)
            assertEquals("zoomChange=$shrinkingZoom", 0f, result.offsetY, 0.0001f)
        }

        val sanitized = pinchZoomTarget(
            currentScale = 1f,
            currentOffsetX = Float.NaN,
            currentOffsetY = Float.NaN,
            zoomChange = 2f,
            panX = Float.NaN,
            panY = Float.NaN,
            centroidX = 250f,
            centroidY = 200f,
            width = 1000f,
            height = 800f,
        )
        assertEquals(2f, sanitized.scale, 0.0001f)
        assertEquals(250f, sanitized.offsetX, 0.0001f)
        assertEquals(200f, sanitized.offsetY, 0.0001f)

        val idle = pinchZoomTarget(1f, 0f, 0f, 1f, 35f, -20f, 300f, 200f, 1000f, 800f)
        assertEquals(1f, idle.scale, 0.0001f)
        assertEquals(0f, idle.offsetX, 0.0001f)
        assertEquals(0f, idle.offsetY, 0.0001f)
    }

    // ---------------------------------------------------------------------
    // Catalog search filter
    // ---------------------------------------------------------------------

    @Test
    fun `catalog filter matches display title and number case-insensitively`() {
        val chapters = listOf(
            chapter("a", title = "Prologue", number = "1"),
            chapter("b", title = "第2话 相遇", number = "2"),
            chapter("c", title = "Side Story", number = "0.5"),
            chapter("d", title = "Episode EX", number = "10"),
            chapter("e", title = "", number = null),
        )

        assertEquals(listOf("a", "b", "c", "d", "e"), filterReaderChapters(chapters, "").map { it.id })
        assertEquals(listOf("a", "b", "c", "d", "e"), filterReaderChapters(chapters, "   ").map { it.id })

        // displayTitle matching is case-insensitive (Latin) and works for CJK titles.
        assertEquals(listOf("a"), filterReaderChapters(chapters, "prologue").map { it.id })
        assertEquals(listOf("a"), filterReaderChapters(chapters, "PROLOGUE").map { it.id })
        assertEquals(listOf("c"), filterReaderChapters(chapters, "side story").map { it.id })
        assertEquals(listOf("d"), filterReaderChapters(chapters, "episode ex").map { it.id })
        assertEquals(listOf("b"), filterReaderChapters(chapters, "相遇").map { it.id })
        assertEquals(listOf("e"), filterReaderChapters(chapters, "无标题").map { it.id })

        // Chapter number matches regardless of query type; surrounding whitespace is trimmed.
        assertEquals(listOf("b"), filterReaderChapters(chapters, "2").map { it.id })
        assertEquals(listOf("c"), filterReaderChapters(chapters, "0.5").map { it.id })
        assertEquals(listOf("d"), filterReaderChapters(chapters, "  10  ").map { it.id })
        // "1" matches chapter a's number/title and chapter d's "10".
        assertEquals(listOf("a", "d"), filterReaderChapters(chapters, "1").map { it.id })

        assertTrue(filterReaderChapters(chapters, "does-not-exist").isEmpty())
        assertTrue(filterReaderChapters(emptyList(), "1").isEmpty())
    }
}
