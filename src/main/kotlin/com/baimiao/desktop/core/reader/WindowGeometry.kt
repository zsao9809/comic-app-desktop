package com.baimiao.desktop.core.reader

/** Minimum overlap (in dp) a window should keep with a screen when full containment is impossible. */
const val WINDOW_MIN_VISIBLE_DP = 80

/** Restored window rectangle in dp. Screen coordinates may be negative on multi-monitor setups. */
data class WindowBounds(
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int,
)

/**
 * Clamps a restored window rectangle to one screen.
 *
 * - Width/height are raised to at least [minWidth]/[minHeight] and capped at the screen size.
 *   When the screen is smaller than the minimum, the screen size wins.
 * - x/y are then clamped so the window lies fully inside the screen whenever it fits (which it
 *   always does after size clamping), including negative-coordinate monitors to the left/above
 *   the primary screen. If a window could somehow still be larger than the screen, at least
 *   [WINDOW_MIN_VISIBLE_DP] dp stay visible.
 * - Maximized state and "no saved position" fallbacks are outside this function.
 */
fun clampWindowToScreen(
    bounds: WindowBounds,
    screenX: Int,
    screenY: Int,
    screenWidth: Int,
    screenHeight: Int,
    minWidth: Int = 960,
    minHeight: Int = 640,
): WindowBounds {
    val safeScreenWidth = screenWidth.coerceAtLeast(0)
    val safeScreenHeight = screenHeight.coerceAtLeast(0)
    val lowerWidth = minWidth.coerceAtLeast(0).coerceAtMost(safeScreenWidth)
    val lowerHeight = minHeight.coerceAtLeast(0).coerceAtMost(safeScreenHeight)
    val width = bounds.width.coerceIn(lowerWidth, safeScreenWidth)
    val height = bounds.height.coerceIn(lowerHeight, safeScreenHeight)
    val x = clampWindowAxis(bounds.x, screenX, safeScreenWidth, width, WINDOW_MIN_VISIBLE_DP)
    val y = clampWindowAxis(bounds.y, screenY, safeScreenHeight, height, WINDOW_MIN_VISIBLE_DP)
    return WindowBounds(x = x, y = y, width = width, height = height)
}

private fun clampWindowAxis(
    position: Int,
    screenStart: Int,
    screenSize: Int,
    windowSize: Int,
    minVisible: Int,
): Int {
    if (screenSize <= 0) return screenStart
    val maxStart = screenStart + screenSize - windowSize
    if (maxStart >= screenStart) {
        // Fully fits: snap inside [screenStart, maxStart].
        return position.coerceIn(screenStart, maxStart)
    }
    // Window larger than the screen: keep at least minVisible dp on screen.
    val visible = minVisible.coerceAtLeast(0).coerceAtMost(screenSize)
    val minStart = screenStart + visible - windowSize
    val maxPosition = screenStart + screenSize - visible
    if (minStart > maxPosition) return screenStart
    return position.coerceIn(minStart, maxPosition)
}
