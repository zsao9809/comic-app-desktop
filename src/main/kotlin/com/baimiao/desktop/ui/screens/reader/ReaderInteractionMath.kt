package com.baimiao.desktop.ui.screens.reader

import com.baimiao.desktop.core.model.Chapter
import com.baimiao.desktop.core.reader.READER_ZOOM_MAX
import com.baimiao.desktop.core.reader.READER_ZOOM_MIN
import com.baimiao.desktop.core.reader.ReaderZoomTransform
import com.baimiao.desktop.core.reader.clampReaderZoomOffset
import com.baimiao.desktop.core.reader.readerWheelZoomTarget
import com.baimiao.desktop.data.settings.ReaderMode
import com.baimiao.desktop.data.settings.ReadingDirection
import kotlin.math.abs
import kotlin.math.roundToInt

enum class ReaderTapZone { LEFT, CENTER, RIGHT }

enum class ReaderTapAction { PREVIOUS_PAGE, NEXT_PAGE, TOGGLE_CHROME }

enum class ArrowKey { LEFT, RIGHT, UP, DOWN }

enum class PageTurn { NONE, NEXT, PREVIOUS }

/** Maximum black overlay opacity used to emulate screen brightness in the page area. */
const val READER_BRIGHTNESS_DIM_MAX_ALPHA = 0.80f

/** Minimum scroll delta magnitude treated as intentional horizontal/vertical wheel motion. */
const val READER_SCROLL_TURN_EPSILON = 0.01f

/** Minimum spacing between mouse-move resets of the reader chrome auto-hide timer. */
const val READER_CHROME_MOUSE_MOVE_THROTTLE_MS = 250L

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

/**
 * Result of a reader tap after applying the "hidden chrome reveals first" rule.
 *
 * [chromeVisible] is the chrome state to apply after the tap and [pageTurn] is the optional page
 * turn requested by the same tap (side-zone taps in paged mode can both reveal and turn).
 */
data class ReaderTapResolution(
    val chromeVisible: Boolean,
    val pageTurn: PageTurn,
)

/**
 * Resolves a completed tap against the chrome state captured when the gesture started.
 *
 * If chrome was hidden before the gesture, the tap always reveals it and never flips it straight
 * back off; side-zone taps in paged mode still turn the page. If chrome was visible, a chrome
 * toggle action hides it while page-turn actions leave it visible and reset its timer.
 */
fun resolveReaderTap(
    chromeVisibleBefore: Boolean,
    zone: ReaderTapZone,
    mode: ReaderMode,
    direction: ReadingDirection,
    zoomed: Boolean,
): ReaderTapResolution {
    val action = tapAction(zone, mode, direction, zoomed)
    val pageTurn = when (action) {
        ReaderTapAction.NEXT_PAGE -> PageTurn.NEXT
        ReaderTapAction.PREVIOUS_PAGE -> PageTurn.PREVIOUS
        ReaderTapAction.TOGGLE_CHROME -> PageTurn.NONE
    }
    val chromeVisible = when {
        !chromeVisibleBefore -> true
        action == ReaderTapAction.TOGGLE_CHROME -> false
        else -> true
    }
    return ReaderTapResolution(chromeVisible = chromeVisible, pageTurn = pageTurn)
}

/**
 * Decides whether a pointer move should call the reader chrome interaction hook.
 *
 * Only genuine mouse movements ([isRealMouseMove]) can reveal or keep chrome alive; stationary or
 * synthetic pointer events are ignored. Hidden chrome is revealed immediately, while an already
 * visible chrome only resets its auto-hide timer once per
 * [READER_CHROME_MOUSE_MOVE_THROTTLE_MS] so continuous mouse movement does not recompose on every
 * event.
 */
fun shouldTouchChromeForMouseMove(
    chromeVisible: Boolean,
    lastMouseTouchAtMs: Long?,
    nowMs: Long,
    isRealMouseMove: Boolean,
): Boolean {
    if (!isRealMouseMove) return false
    if (!chromeVisible) return true
    if (lastMouseTouchAtMs == null) return true
    if (nowMs < lastMouseTouchAtMs) return true
    return nowMs - lastMouseTouchAtMs >= READER_CHROME_MOUSE_MOVE_THROTTLE_MS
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

/**
 * Paged mode prefetches the previous chapter's manifest (not its images) while the reader is
 * within the first `preloadPages` pages of the chapter. `preloadPages` is clamped to `0..4`.
 * Unlike [shouldPreloadHorizontalNext], `preloadPages == 0` still triggers on page 0 only.
 */
fun shouldPreloadHorizontalPrevious(
    currentPage: Int,
    preloadPages: Int,
    mode: ReaderMode,
): Boolean {
    if (mode != ReaderMode.PAGED) return false
    if (currentPage < 0) return false
    return currentPage <= preloadPages.coerceIn(0, 4)
}

/**
 * Black dim overlay opacity for the reader brightness setting.
 *
 * `brightness < 0` (or NaN) means "follow system" and draws nothing. `0..1` maps linearly to
 * `(1 - brightness) * 0.80`, so 0 is an 80% black veil and 1 is fully transparent.
 */
fun readerBrightnessDimAlpha(brightness: Float): Float {
    if (brightness.isNaN() || brightness < 0f) return 0f
    return (1f - brightness.coerceIn(0f, 1f)) * READER_BRIGHTNESS_DIM_MAX_ALPHA
}

/**
 * Slider/knob position for the brightness control. "Follow system" displays the knob at 50%
 * (like the mobile build) until the user drags or clicks the slider to set a custom value.
 */
fun readerBrightnessSliderValue(brightness: Float): Float =
    if (brightness.isNaN() || brightness < 0f) 0.5f else brightness.coerceIn(0f, 1f)

/** Display percentage (0..100) for the brightness slider; follow-system shows the 50% knob. */
fun readerBrightnessPercent(brightness: Float): Int =
    (readerBrightnessSliderValue(brightness) * 100f).roundToInt().coerceIn(0, 100)

/** Label matching mobile: "跟随系统" or "自定义 N%". */
fun readerBrightnessLabel(brightness: Float): String =
    if (brightness.isNaN() || brightness < 0f) "跟随系统" else "自定义 ${readerBrightnessPercent(brightness)}%"

/**
 * Finger/swipe delta -> page turn. Dragging the content to the left (`deltaX < 0`) advances to
 * the next page in LTR and to the previous page in RTL; dragging right mirrors that.
 */
fun horizontalSwipePageTurn(deltaX: Float, direction: ReadingDirection): PageTurn {
    if (!deltaX.isFinite() || deltaX == 0f) return PageTurn.NONE
    return when {
        deltaX > 0f -> if (direction == ReadingDirection.RTL) PageTurn.NEXT else PageTurn.PREVIOUS
        else -> if (direction == ReadingDirection.RTL) PageTurn.PREVIOUS else PageTurn.NEXT
    }
}

/** Alias with an explicit gesture-oriented name for the horizontal swipe threshold check. */
fun swipePageTurn(deltaX: Float, direction: ReadingDirection): PageTurn =
    horizontalSwipePageTurn(deltaX, direction)

/**
 * Trackpad/wheel scroll delta -> page turn in paged mode.
 *
 * Horizontal motion wins when its magnitude is at least [READER_SCROLL_TURN_EPSILON]; its
 * mapping mirrors touch swiping: scrolling right (`deltaX > 0`) goes to the previous page in
 * LTR and the next page in RTL. Otherwise vertical wheel motion is used: down (`deltaY > 0`)
 * goes to the next page and up (`deltaY < 0`) to the previous page, independent of direction.
 * Tiny or non-finite deltas yield [PageTurn.NONE].
 */
fun horizontalScrollPageTurn(
    deltaX: Float,
    deltaY: Float,
    direction: ReadingDirection,
): PageTurn {
    if (deltaX.isFinite() && abs(deltaX) >= READER_SCROLL_TURN_EPSILON) {
        return horizontalSwipePageTurn(deltaX, direction)
    }
    if (deltaY.isFinite() && abs(deltaY) >= READER_SCROLL_TURN_EPSILON) {
        return if (deltaY > 0f) PageTurn.NEXT else PageTurn.PREVIOUS
    }
    return PageTurn.NONE
}

/**
 * Anchor-preserving pinch zoom with simultaneous two-finger pan.
 *
 * Scale is `(currentScale * zoomChange).coerceIn(1, 5)` (a NaN zoom change is ignored and a
 * NaN current scale falls back to 1). The zoom is anchored at
 * `(centroidX, centroidY)` using [readerWheelZoomTarget] so the content under the pinch
 * centroid stays put, then `(panX, panY)` is added and the resulting offset is clamped with
 * [clampReaderZoomOffset]. Non-finite offsets, pan or centroid values fall back to neutral
 * values. At scale 1 the offset is always zero.
 */
fun pinchZoomTarget(
    currentScale: Float,
    currentOffsetX: Float,
    currentOffsetY: Float,
    zoomChange: Float,
    panX: Float,
    panY: Float,
    centroidX: Float,
    centroidY: Float,
    width: Float,
    height: Float,
): ReaderZoomTransform {
    val baseScale = if (currentScale.isFinite()) {
        currentScale.coerceIn(READER_ZOOM_MIN, READER_ZOOM_MAX)
    } else {
        READER_ZOOM_MIN
    }
    val targetScale = when {
        zoomChange.isNaN() -> baseScale
        else -> (baseScale * zoomChange).coerceIn(READER_ZOOM_MIN, READER_ZOOM_MAX)
    }
    val safeWidth = if (width.isFinite()) width.coerceAtLeast(0f) else 0f
    val safeHeight = if (height.isFinite()) height.coerceAtLeast(0f) else 0f
    val anchorX = if (centroidX.isFinite()) centroidX else safeWidth / 2f
    val anchorY = if (centroidY.isFinite()) centroidY else safeHeight / 2f
    val zoomed = readerWheelZoomTarget(
        currentScale = baseScale,
        currentOffsetX = if (currentOffsetX.isFinite()) currentOffsetX else 0f,
        currentOffsetY = if (currentOffsetY.isFinite()) currentOffsetY else 0f,
        targetScale = targetScale,
        anchorX = anchorX,
        anchorY = anchorY,
        width = safeWidth,
        height = safeHeight,
    )
    val dx = if (panX.isFinite()) panX else 0f
    val dy = if (panY.isFinite()) panY else 0f
    val (offsetX, offsetY) = clampReaderZoomOffset(
        zoomed.offsetX + dx,
        zoomed.offsetY + dy,
        zoomed.scale,
        safeWidth,
        safeHeight,
    )
    return ReaderZoomTransform(
        scale = zoomed.scale,
        offsetX = offsetX,
        offsetY = offsetY,
    )
}

/**
 * Case-insensitive catalog filter over chapter display title and chapter number. A blank query
 * returns the input list unchanged; otherwise original chapter order is preserved.
 */
fun filterReaderChapters(chapters: List<Chapter>, query: String): List<Chapter> {
    val needle = query.trim()
    if (needle.isEmpty()) return chapters
    return chapters.filter { chapter ->
        chapter.displayTitle.contains(needle, ignoreCase = true) ||
            (chapter.number?.contains(needle, ignoreCase = true) == true)
    }
}
