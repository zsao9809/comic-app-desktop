package com.baimiao.desktop.core.reader

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ZoomMathTest {
    private val width = 1000f
    private val height = 2000f
    private val centerX = width / 2f
    private val centerY = height / 2f

    @Test
    fun `constants match the reader gesture contract`() {
        assertEquals(1.01f, READER_ZOOM_THRESHOLD, 0f)
        assertEquals(1f, READER_ZOOM_MIN, 0f)
        assertEquals(5f, READER_ZOOM_MAX, 0f)
        assertEquals(2.5f, READER_ZOOM_DOUBLE_TAP_SCALE, 0f)
        assertEquals(200, READER_ZOOM_DURATION_MS)
        assertEquals(200, ReaderZoomTarget(2f, 0f, 0f).durationMillis)
    }

    @Test
    fun `offset clamp zeroes at or below threshold and clamps to half overflow`() {
        assertEquals(0f to 0f, clampReaderZoomOffset(10f, -20f, 1f, width, height))
        assertEquals(0f to 0f, clampReaderZoomOffset(10f, -20f, READER_ZOOM_THRESHOLD, width, height))
        assertEquals(0f to 0f, clampReaderZoomOffset(10f, -20f, Float.NaN, width, height))

        assertEquals(50f to -100f, clampReaderZoomOffset(50f, -100f, 2f, width, height))
        assertEquals(500f to -1000f, clampReaderZoomOffset(9999f, -9999f, 2f, width, height))
        assertEquals(-500f to 1000f, clampReaderZoomOffset(-9999f, 9999f, 2f, width, height))

        // Degenerate containers never produce a non-zero range.
        assertEquals(0f to 0f, clampReaderZoomOffset(9999f, 9999f, 2f, 0f, 0f))
        assertEquals(0f to 0f, clampReaderZoomOffset(9999f, -9999f, 2f, -100f, -200f))
    }

    @Test
    fun `double tap from unzoomed zooms to 2_5x around the tapped point`() {
        val tapX = 250f
        val tapY = 500f
        val target = readerDoubleTapTarget(currentScale = 1f, tapX = tapX, tapY = tapY, width = width, height = height)

        assertEquals(2.5f, target.scale, 0.0001f)
        // (center - tap) * (2.5 - 1); center is (500, 1000).
        assertEquals(375f, target.offsetX, 0.0001f)
        assertEquals(750f, target.offsetY, 0.0001f)
        assertEquals(200, target.durationMillis)

        val (screenX, screenY) = zoomContentPoint(target.asTransform(), width, height, tapX, tapY)
        assertEquals(tapX, screenX, 0.001f)
        assertEquals(tapY, screenY, 0.001f)
    }

    @Test
    fun `double tap focus sign keeps content under the tapped point`() {
        val tapX = 300f
        val tapY = 1100f
        val target = readerDoubleTapTarget(currentScale = 1f, tapX = tapX, tapY = tapY, width = width, height = height)

        assertEquals(2.5f, target.scale, 0.0001f)
        assertEquals(300f, target.offsetX, 0.001f)
        assertEquals(-150f, target.offsetY, 0.001f)
        val (screenX, screenY) = zoomContentPoint(target.asTransform(), width, height, tapX, tapY)
        assertEquals(tapX, screenX, 0.001f)
        assertEquals(tapY, screenY, 0.001f)

        val centerTap = readerDoubleTapTarget(1f, centerX, centerY, width, height)
        assertEquals(0f, centerTap.offsetX, 0f)
        assertEquals(0f, centerTap.offsetY, 0f)
    }

    @Test
    fun `double tap clamps offsets for taps outside the container`() {
        val target = readerDoubleTapTarget(1f, -100f, 2500f, width, height)
        assertEquals(2.5f, target.scale, 0.0001f)
        // Raw would be (750 * ... ) 900 and -2250, clamped to the max pan range at 2.5x.
        assertEquals(750f, target.offsetX, 0.0001f)
        assertEquals(-1500f, target.offsetY, 0.0001f)
        assertZoomInBounds(target.asTransform())
    }

    @Test
    fun `double tap above threshold resets to identity while at or below threshold zooms in`() {
        val reset = readerDoubleTapTarget(currentScale = 2.5f, tapX = 100f, tapY = 200f, width = width, height = height)
        assertEquals(1f, reset.scale, 0f)
        assertEquals(0f, reset.offsetX, 0f)
        assertEquals(0f, reset.offsetY, 0f)
        assertEquals(200, reset.durationMillis)

        val slightlyZoomed = readerDoubleTapTarget(1.0101f, 100f, 200f, width, height)
        assertEquals(1f, slightlyZoomed.scale, 0f)
        assertEquals(0f, slightlyZoomed.offsetX, 0f)
        assertEquals(0f, slightlyZoomed.offsetY, 0f)

        val atThreshold = readerDoubleTapTarget(READER_ZOOM_THRESHOLD, 500f, 1000f, width, height)
        assertEquals(2.5f, atThreshold.scale, 0.0001f)
        assertEquals(200, atThreshold.durationMillis)

        val defensiveBelowMin = readerDoubleTapTarget(0.5f, 500f, 1000f, width, height)
        assertEquals(2.5f, defensiveBelowMin.scale, 0.0001f)
    }

    @Test
    fun `wheel zoom keeps the anchored content point fixed while unclamped`() {
        val start = ReaderZoomTransform(scale = 2f, offsetX = 100f, offsetY = -200f)
        val anchorX = 300f
        val anchorY = 700f
        val contentX = (anchorX - centerX - start.offsetX) / start.scale + centerX
        val contentY = (anchorY - centerY - start.offsetY) / start.scale + centerY

        val target = readerWheelZoomTarget(
            currentScale = start.scale,
            currentOffsetX = start.offsetX,
            currentOffsetY = start.offsetY,
            targetScale = 3f,
            anchorX = anchorX,
            anchorY = anchorY,
            width = width,
            height = height,
        )

        assertEquals(3f, target.scale, 0f)
        assertEquals(250f, target.offsetX, 0.001f)
        assertEquals(-150f, target.offsetY, 0.001f)
        assertEquals(200, target.durationMillis)

        val (screenX, screenY) = zoomContentPoint(target.asTransform(), width, height, contentX, contentY)
        assertEquals(anchorX, screenX, 0.001f)
        assertEquals(anchorY, screenY, 0.001f)
    }

    @Test
    fun `wheel zoom out keeps the anchored content point fixed`() {
        val start = ReaderZoomTransform(scale = 4f, offsetX = 300f, offsetY = -600f)
        val anchorX = 250f
        val anchorY = 650f
        val contentX = (anchorX - centerX - start.offsetX) / start.scale + centerX
        val contentY = (anchorY - centerY - start.offsetY) / start.scale + centerY

        val target = readerWheelZoomTarget(4f, 300f, -600f, 2f, anchorX, anchorY, width, height)
        assertEquals(2f, target.scale, 0f)
        assertEquals(25f, target.offsetX, 0.001f)
        assertEquals(-475f, target.offsetY, 0.001f)

        val (screenX, screenY) = zoomContentPoint(target.asTransform(), width, height, contentX, contentY)
        assertEquals(anchorX, screenX, 0.001f)
        assertEquals(anchorY, screenY, 0.001f)
    }

    @Test
    fun `wheel zoom clamps target scale to 1 through 5 and zeroes offsets near identity`() {
        val toIdentity = readerWheelZoomTarget(2.5f, 300f, -400f, 1f, 100f, 200f, width, height)
        assertEquals(1f, toIdentity.scale, 0f)
        assertEquals(0f, toIdentity.offsetX, 0f)
        assertEquals(0f, toIdentity.offsetY, 0f)

        val belowMin = readerWheelZoomTarget(2.5f, 300f, -400f, 0.4f, 100f, 200f, width, height)
        assertEquals(1f, belowMin.scale, 0f)
        assertEquals(0f, belowMin.offsetX, 0f)
        assertEquals(0f, belowMin.offsetY, 0f)

        val nearIdentity = readerWheelZoomTarget(2.5f, 300f, -400f, 1.005f, 100f, 200f, width, height)
        assertEquals(1.005f, nearIdentity.scale, 0.0001f)
        assertEquals(0f, nearIdentity.offsetX, 0f)
        assertEquals(0f, nearIdentity.offsetY, 0f)
        assertZoomInBounds(nearIdentity.asTransform())

        val aboveMax = readerWheelZoomTarget(1f, 0f, 0f, 99f, centerX, centerY, width, height)
        assertEquals(5f, aboveMax.scale, 0f)
        assertEquals(0f, aboveMax.offsetX, 0.001f)
        assertEquals(0f, aboveMax.offsetY, 0.001f)

        val negativeTarget = readerWheelZoomTarget(1f, 0f, 0f, -3f, 10f, 10f, width, height)
        assertEquals(1f, negativeTarget.scale, 0f)
        assertEquals(0f, negativeTarget.offsetX, 0f)
        assertEquals(0f, negativeTarget.offsetY, 0f)
    }

    @Test
    fun `wheel zoom clamps offsets when the anchor pulls past the edge`() {
        val target = readerWheelZoomTarget(1f, 0f, 0f, 2f, -1000f, 3000f, width, height)
        assertEquals(2f, target.scale, 0f)
        assertEquals(500f, target.offsetX, 0.001f)
        assertEquals(-1000f, target.offsetY, 0.001f)
        assertZoomInBounds(target.asTransform())
    }

    @Test
    fun `wheel zoom defends against non-positive and sub-one current scales`() {
        val fromZero = readerWheelZoomTarget(0f, 777f, -777f, 2f, 600f, 900f, width, height)
        assertEquals(2f, fromZero.scale, 0f)
        assertEquals(-100f, fromZero.offsetX, 0.001f)
        assertEquals(100f, fromZero.offsetY, 0.001f)
        assertZoomInBounds(fromZero.asTransform())

        val fromNegative = readerWheelZoomTarget(-5f, 100f, 100f, 1.5f, centerX, centerY, width, height)
        assertEquals(1.5f, fromNegative.scale, 0.0001f)
        assertEquals(0f, fromNegative.offsetX, 0.001f)
        assertEquals(0f, fromNegative.offsetY, 0.001f)

        // A sub-1 scale is coerced to 1x with zero offsets before applying the anchor formula.
        val fromHalf = readerWheelZoomTarget(0.5f, 250f, -250f, 2f, 600f, 900f, width, height)
        assertEquals(2f, fromHalf.scale, 0f)
        assertEquals(-100f, fromHalf.offsetX, 0.001f)
        assertEquals(100f, fromHalf.offsetY, 0.001f)

        // A scale at 1.005x is treated as the effective (1.005, 0, 0) transform: any supplied
        // offsets are ignored because offsets are forced to zero below the threshold.
        val fromNearIdentity = readerWheelZoomTarget(1.005f, 400f, -400f, 2f, 600f, 900f, width, height)
        val effectiveStart = ReaderZoomTransform(1.005f, 0f, 0f)
        val contentX = (600f - centerX - effectiveStart.offsetX) / effectiveStart.scale + centerX
        val contentY = (900f - centerY - effectiveStart.offsetY) / effectiveStart.scale + centerY
        val (screenX, screenY) = zoomContentPoint(fromNearIdentity.asTransform(), width, height, contentX, contentY)
        assertEquals(600f, screenX, 0.001f)
        assertEquals(900f, screenY, 0.001f)
    }

    @Test
    fun `interpolation shares one clamped progress for scale and offsets`() {
        val atStart = interpolateReaderZoom(1f, 0f, 0f, 2.5f, 375f, 750f, 0f)
        assertEquals(ReaderZoomTransform(1f, 0f, 0f), atStart)

        val middle = interpolateReaderZoom(1f, 0f, 0f, 2.5f, 375f, 750f, 0.5f)
        assertEquals(1.75f, middle.scale, 0.0001f)
        assertEquals(187.5f, middle.offsetX, 0.0001f)
        assertEquals(375f, middle.offsetY, 0.0001f)

        val atEnd = interpolateReaderZoom(1f, 0f, 0f, 2.5f, 375f, 750f, 1f)
        assertEquals(ReaderZoomTransform(2.5f, 375f, 750f), atEnd)

        assertEquals(atStart, interpolateReaderZoom(1f, 0f, 0f, 2.5f, 375f, 750f, -0.5f))
        assertEquals(atEnd, interpolateReaderZoom(1f, 0f, 0f, 2.5f, 375f, 750f, 1.5f))
        assertEquals(atStart, interpolateReaderZoom(1f, 0f, 0f, 2.5f, 375f, 750f, Float.NaN))

        val arbitraryStart = ReaderZoomTransform(3f, -120f, 240f)
        val arbitraryEnd = ReaderZoomTransform(1.5f, 60f, -80f)
        val frame = interpolateReaderZoom(
            arbitraryStart.scale,
            arbitraryStart.offsetX,
            arbitraryStart.offsetY,
            arbitraryEnd.scale,
            arbitraryEnd.offsetX,
            arbitraryEnd.offsetY,
            0.25f,
        )
        assertEquals(2.625f, frame.scale, 0.0001f)
        assertEquals(-75f, frame.offsetX, 0.0001f)
        assertEquals(160f, frame.offsetY, 0.0001f)
    }

    @Test
    fun `double tap zoom animation keeps tap focus and stays within bounds at every frame`() {
        val tapX = 250f
        val tapY = 500f
        val target = readerDoubleTapTarget(1f, tapX, tapY, width, height)

        for (progress in listOf(0f, 0.1f, 0.25f, 0.5f, 0.75f, 0.9f, 1f)) {
            val frame = interpolateReaderZoom(
                startScale = 1f,
                startOffsetX = 0f,
                startOffsetY = 0f,
                targetScale = target.scale,
                targetOffsetX = target.offsetX,
                targetOffsetY = target.offsetY,
                progress = progress,
            )
            assertEquals(1f + (target.scale - 1f) * progress, frame.scale, 0.0001f)
            assertZoomInBounds(frame)

            val (screenX, screenY) = zoomContentPoint(frame, width, height, tapX, tapY)
            assertEquals(tapX, screenX, 0.001f)
            assertEquals(tapY, screenY, 0.001f)
        }
    }

    @Test
    fun `reset interpolation from panned zoom stays within bounds and ends at identity`() {
        val startScale = 3.5f
        val startOffsetX = 400f
        val startOffsetY = -750f
        assertZoomInBounds(ReaderZoomTransform(startScale, startOffsetX, startOffsetY))

        for (progress in listOf(0f, 0.2f, 0.5f, 0.8f, 1f)) {
            val frame = interpolateReaderZoom(
                startScale = startScale,
                startOffsetX = startOffsetX,
                startOffsetY = startOffsetY,
                targetScale = 1f,
                targetOffsetX = 0f,
                targetOffsetY = 0f,
                progress = progress,
            )
            assertEquals(1f + (startScale - 1f) * (1f - progress), frame.scale, 0.0001f)
            assertZoomInBounds(frame)
        }

        val done = interpolateReaderZoom(startScale, startOffsetX, startOffsetY, 1f, 0f, 0f, 1f)
        assertEquals(ReaderZoomTransform(1f, 0f, 0f), done)
    }

    @Test
    fun `zoomContentPoint maps identity directly and scales around the container center`() {
        val identity = ReaderZoomTransform(1f, 0f, 0f)
        assertEquals(120f to 340f, zoomContentPoint(identity, width, height, 120f, 340f))

        val zoomed = ReaderZoomTransform(scale = 2f, offsetX = 100f, offsetY = -200f)
        val (centerScreenX, centerScreenY) = zoomContentPoint(zoomed, width, height, centerX, centerY)
        assertEquals(600f, centerScreenX, 0.001f)
        assertEquals(800f, centerScreenY, 0.001f)

        val (cornerScreenX, cornerScreenY) = zoomContentPoint(zoomed, width, height, 0f, 0f)
        assertEquals(-400f, cornerScreenX, 0.001f)
        assertEquals(-1200f, cornerScreenY, 0.001f)
    }

    private fun assertZoomInBounds(transform: ReaderZoomTransform) {
        if (transform.scale <= READER_ZOOM_THRESHOLD) {
            assertEquals(0f, transform.offsetX, 0f)
            assertEquals(0f, transform.offsetY, 0f)
            return
        }
        val maxX = (width * (transform.scale - 1f) / 2f).coerceAtLeast(0f)
        val maxY = (height * (transform.scale - 1f) / 2f).coerceAtLeast(0f)
        assertTrue(
            "offsetX=${transform.offsetX} exceeds $maxX",
            abs(transform.offsetX) <= maxX + 0.001f,
        )
        assertTrue(
            "offsetY=${transform.offsetY} exceeds $maxY",
            abs(transform.offsetY) <= maxY + 0.001f,
        )
    }
}
