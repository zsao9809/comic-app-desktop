package com.baimiao.desktop.ui.screens.reader

import com.baimiao.desktop.data.settings.ReaderMode
import com.baimiao.desktop.data.settings.ReadingDirection

enum class ReaderTapZone { LEFT, CENTER, RIGHT }

enum class ReaderTapAction { PREVIOUS_PAGE, NEXT_PAGE, TOGGLE_CHROME }

enum class ArrowKey { LEFT, RIGHT, UP, DOWN }

enum class PageTurn { NONE, NEXT, PREVIOUS }

/** x/W < 0.32 is the left zone, x/W > 0.68 is the right zone, everything else is the middle. */
fun tapZoneFor(x: Float, width: Float): ReaderTapZone {
    if (width <= 0f || !x.isFinite()) return ReaderTapZone.CENTER
    val ratio = x / width
    return when {
        ratio < 0.32f -> ReaderTapZone.LEFT
        ratio > 0.68f -> ReaderTapZone.RIGHT
        else -> ReaderTapZone.CENTER
    }
}

/**
 * Pure click-zone decision with fresh inputs. When zoomed, every tap only toggles chrome; the
 * vertical reader always toggles chrome; paged mode mirrors left/right in RTL.
 */
fun tapAction(
    zone: ReaderTapZone,
    mode: ReaderMode,
    direction: ReadingDirection,
    zoomed: Boolean,
): ReaderTapAction {
    if (zoomed) return ReaderTapAction.TOGGLE_CHROME
    if (mode == ReaderMode.VERTICAL) return ReaderTapAction.TOGGLE_CHROME
    return when (zone) {
        ReaderTapZone.CENTER -> ReaderTapAction.TOGGLE_CHROME
        ReaderTapZone.LEFT -> if (direction == ReadingDirection.RTL) ReaderTapAction.NEXT_PAGE else ReaderTapAction.PREVIOUS_PAGE
        ReaderTapZone.RIGHT -> if (direction == ReadingDirection.RTL) ReaderTapAction.PREVIOUS_PAGE else ReaderTapAction.NEXT_PAGE
    }
}

/** Arrow key -> logical page turn, mirrored for RTL paged reading. */
fun arrowPageTurn(mode: ReaderMode, direction: ReadingDirection, key: ArrowKey): PageTurn = when (mode) {
    ReaderMode.VERTICAL -> when (key) {
        ArrowKey.UP -> PageTurn.PREVIOUS
        ArrowKey.DOWN -> PageTurn.NEXT
        ArrowKey.LEFT, ArrowKey.RIGHT -> PageTurn.NONE
    }
    ReaderMode.PAGED -> when (key) {
        ArrowKey.LEFT -> if (direction == ReadingDirection.RTL) PageTurn.NEXT else PageTurn.PREVIOUS
        ArrowKey.RIGHT -> if (direction == ReadingDirection.RTL) PageTurn.PREVIOUS else PageTurn.NEXT
        ArrowKey.UP -> PageTurn.PREVIOUS
        ArrowKey.DOWN -> PageTurn.NEXT
    }
}

/** One wheel notch zooms in (negative scroll delta) or out by the same fixed factor. */
fun wheelZoomFactor(scrollDeltaY: Float): Float =
    if (scrollDeltaY < 0f) 1.15f else 1f / 1.15f

/**
 * Paged mode prefetches the next chapter once the reader is within `preloadPages` pages of the
 * current chapter's end. `preloadPages <= 0` disables prefetching entirely.
 */
fun shouldPreloadHorizontalNext(
    currentPage: Int,
    lastPageIndex: Int,
    preloadPages: Int,
    mode: ReaderMode,
): Boolean {
    if (mode != ReaderMode.PAGED) return false
    if (preloadPages <= 0 || lastPageIndex < 0 || currentPage < 0) return false
    val threshold = maxOf(preloadPages, 1)
    return currentPage >= lastPageIndex - threshold
}
