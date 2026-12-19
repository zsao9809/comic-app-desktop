package com.baimiao.desktop.ui.screens.reader

import com.baimiao.desktop.data.settings.ReaderMode
import com.baimiao.desktop.data.settings.ReadingDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderInteractionMathTest {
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
}
