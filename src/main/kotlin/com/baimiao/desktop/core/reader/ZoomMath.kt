package com.baimiao.desktop.core.reader

/** Below/at this scale the reader is treated as unzoomed: offsets are forced to zero. */
const val READER_ZOOM_THRESHOLD = 1.01f
const val READER_ZOOM_MIN = 1f
const val READER_ZOOM_MAX = 5f
const val READER_ZOOM_DOUBLE_TAP_SCALE = 2.5f
const val READER_ZOOM_DURATION_MS = 200

/**
 * A resolved zoom state. Pure floats so the math has no Compose/Android dependency.
 *
 * Screen position of a content point `p` (content coordinates are the unzoomed viewport
 * coordinates, origin at the top-left):
 *
 *     screen = center + offset + (p - center) * scale
 *
 * See [zoomContentPoint].
 */
data class ReaderZoomTransform(
    val scale: Float,
    val offsetX: Float,
    val offsetY: Float,
)

/** Target of an animated zoom (`durationMillis` defaults to [READER_ZOOM_DURATION_MS]). */
data class ReaderZoomTarget(
    val scale: Float,
    val offsetX: Float,
    val offsetY: Float,
    val durationMillis: Int = READER_ZOOM_DURATION_MS,
) {
    fun asTransform(): ReaderZoomTransform = ReaderZoomTransform(scale, offsetX, offsetY)
}

/**
 * Clamps a pan offset so the zoomed content cannot be dragged past its edges.
 *
 * Returns `0f to 0f` when `scale <= READER_ZOOM_THRESHOLD` (including NaN) or when the
 * container has no extent. Otherwise the allowed range is `±(extent * (scale - 1) / 2)`.
 */
fun clampReaderZoomOffset(
    candidateX: Float,
    candidateY: Float,
    scale: Float,
    width: Float,
    height: Float,
): Pair<Float, Float> {
    if (!(scale > READER_ZOOM_THRESHOLD)) return 0f to 0f
    val safeWidth = if (width.isFinite()) width.coerceAtLeast(0f) else 0f
    val safeHeight = if (height.isFinite()) height.coerceAtLeast(0f) else 0f
    val maxX = (safeWidth * (scale - 1f) / 2f).coerceAtLeast(0f)
    val maxY = (safeHeight * (scale - 1f) / 2f).coerceAtLeast(0f)
    // Avoid IEEE -0.0 when the allowed range collapses to zero (coerceIn(-0f, 0f) can return -0f).
    val x = when {
        maxX <= 0f -> 0f
        candidateX.isFinite() -> candidateX.coerceIn(-maxX, maxX).let { if (it == 0f) 0f else it }
        else -> 0f
    }
    val y = when {
        maxY <= 0f -> 0f
        candidateY.isFinite() -> candidateY.coerceIn(-maxY, maxY).let { if (it == 0f) 0f else it }
        else -> 0f
    }
    return x to y
}

/**
 * Double-tap: from an unzoomed state zoom to [READER_ZOOM_DOUBLE_TAP_SCALE] around the tapped
 * point, otherwise reset to identity. Both animate over [READER_ZOOM_DURATION_MS].
 *
 * Keeping the content under the tap fixed requires `offset = (center - tap) * (scale - 1)`,
 * because `screen = center + offset + (content - center) * scale`.
 */
fun readerDoubleTapTarget(
    currentScale: Float,
    tapX: Float,
    tapY: Float,
    width: Float,
    height: Float,
): ReaderZoomTarget {
    if (currentScale > READER_ZOOM_THRESHOLD) {
        return ReaderZoomTarget(
            scale = READER_ZOOM_MIN,
            offsetX = 0f,
            offsetY = 0f,
            durationMillis = READER_ZOOM_DURATION_MS,
        )
    }
    val targetScale = READER_ZOOM_DOUBLE_TAP_SCALE
    val rawX = (width / 2f - tapX) * (targetScale - 1f)
    val rawY = (height / 2f - tapY) * (targetScale - 1f)
    val (offsetX, offsetY) = clampReaderZoomOffset(rawX, rawY, targetScale, width, height)
    return ReaderZoomTarget(
        scale = targetScale,
        offsetX = offsetX,
        offsetY = offsetY,
        durationMillis = READER_ZOOM_DURATION_MS,
    )
}

/**
 * Anchor-preserving wheel/pinch zoom.
 *
 * `newScale = targetScale.coerceIn(READER_ZOOM_MIN, READER_ZOOM_MAX)`. The content point under
 * `(anchorX, anchorY)` stays under the anchor (until clamping kicks in):
 *
 *     newOffset = anchor - center - (anchor - center - currentOffset) * (newScale / currentScale)
 *
 * A non-positive, NaN, or sub-1 current scale is defensively treated as `1f` with zero offsets.
 * At `newScale <= READER_ZOOM_THRESHOLD` the offsets are zero.
 */
fun readerWheelZoomTarget(
    currentScale: Float,
    currentOffsetX: Float,
    currentOffsetY: Float,
    targetScale: Float,
    anchorX: Float,
    anchorY: Float,
    width: Float,
    height: Float,
): ReaderZoomTarget {
    val newScale = when {
        targetScale.isNaN() -> READER_ZOOM_MIN
        else -> targetScale.coerceIn(READER_ZOOM_MIN, READER_ZOOM_MAX)
    }
    val baseScale = when {
        currentScale.isFinite() -> currentScale.coerceIn(READER_ZOOM_MIN, READER_ZOOM_MAX)
        else -> READER_ZOOM_MIN
    }
    // Offsets are meaningless (and forced to zero) at or below the threshold, so never use them
    // as the anchor baseline there.
    val baseOffsetX = if (baseScale > READER_ZOOM_THRESHOLD && currentOffsetX.isFinite()) currentOffsetX else 0f
    val baseOffsetY = if (baseScale > READER_ZOOM_THRESHOLD && currentOffsetY.isFinite()) currentOffsetY else 0f

    val centerX = width / 2f
    val centerY = height / 2f
    val ratio = newScale / baseScale
    val rawX = anchorX - centerX - (anchorX - centerX - baseOffsetX) * ratio
    val rawY = anchorY - centerY - (anchorY - centerY - baseOffsetY) * ratio
    val (offsetX, offsetY) = clampReaderZoomOffset(rawX, rawY, newScale, width, height)
    return ReaderZoomTarget(
        scale = newScale,
        offsetX = offsetX,
        offsetY = offsetY,
        durationMillis = READER_ZOOM_DURATION_MS,
    )
}

/**
 * Linear interpolation between two zoom transforms sharing the same progress value for scale and
 * both offsets. `progress` is clamped to `0..1` (NaN maps to `0`).
 */
fun interpolateReaderZoom(
    startScale: Float,
    startOffsetX: Float,
    startOffsetY: Float,
    targetScale: Float,
    targetOffsetX: Float,
    targetOffsetY: Float,
    progress: Float,
): ReaderZoomTransform {
    val fraction = if (progress.isNaN()) 0f else progress.coerceIn(0f, 1f)
    return ReaderZoomTransform(
        scale = startScale + (targetScale - startScale) * fraction,
        offsetX = startOffsetX + (targetOffsetX - startOffsetX) * fraction,
        offsetY = startOffsetY + (targetOffsetY - startOffsetY) * fraction,
    )
}

/**
 * Maps a content coordinate (the same coordinate space as the unzoomed viewport) to its screen
 * position under [transform]. Useful for tests and gesture hit-testing.
 */
fun zoomContentPoint(
    transform: ReaderZoomTransform,
    containerWidth: Float,
    containerHeight: Float,
    contentX: Float,
    contentY: Float,
): Pair<Float, Float> {
    val centerX = containerWidth / 2f
    val centerY = containerHeight / 2f
    val screenX = centerX + transform.offsetX + (contentX - centerX) * transform.scale
    val screenY = centerY + transform.offsetY + (contentY - centerY) * transform.scale
    return screenX to screenY
}
