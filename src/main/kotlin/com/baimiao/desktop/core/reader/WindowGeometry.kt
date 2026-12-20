package com.baimiao.desktop.core.reader

/** Minimum overlap (in dp) a window should keep with a screen when full containment is impossible. */
const val WINDOW_MIN_VISIBLE_DP = 80

/** Default minimum window size in dp. Keep in sync with AppSettings.MIN_WINDOW_WIDTH/HEIGHT. */
const val WINDOW_MIN_WIDTH_DP = 860
const val WINDOW_MIN_HEIGHT_DP = 560

/** Restored window rectangle in dp. Screen coordinates may be negative on multi-monitor setups. */
data class WindowBounds(
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int,
)

/** Integer window size (dp), used for the AWT minimum size and pure geometry tests. */
data class WindowSize(
    val width: Int,
    val height: Int,
)

/** Logical window placement, independent from Compose UI types so it can be unit tested. */
enum class WindowDisplayMode { FLOATING, MAXIMIZED, FULLSCREEN }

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
    minWidth: Int = WINDOW_MIN_WIDTH_DP,
    minHeight: Int = WINDOW_MIN_HEIGHT_DP,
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

/**
 * Selects the screen that best matches [bounds]: the screen with the largest overlap, or the
 * nearest screen by center distance when the rectangle does not overlap any screen.
 */
fun selectScreenForBounds(bounds: WindowBounds, screens: List<WindowBounds>): WindowBounds? {
    val valid = screens.filter { it.width > 0 && it.height > 0 }
    if (valid.isEmpty()) return null
    var best: WindowBounds? = null
    var bestOverlap = 0L
    var bestDistance = Double.MAX_VALUE
    for (screen in valid) {
        val overlap = overlapArea(bounds, screen)
        val distance = centerDistanceSquared(bounds, screen)
        val better = when {
            best == null -> true
            overlap > bestOverlap -> true
            overlap == bestOverlap && distance < bestDistance -> true
            else -> false
        }
        if (better) {
            best = screen
            bestOverlap = overlap
            bestDistance = distance
        }
    }
    return best
}

private fun overlapArea(a: WindowBounds, b: WindowBounds): Long {
    val left = maxOf(a.x.toLong(), b.x.toLong())
    val top = maxOf(a.y.toLong(), b.y.toLong())
    val right = minOf(a.x.toLong() + a.width, b.x.toLong() + b.width)
    val bottom = minOf(a.y.toLong() + a.height, b.y.toLong() + b.height)
    if (right <= left || bottom <= top) return 0L
    return (right - left) * (bottom - top)
}

private fun centerDistanceSquared(a: WindowBounds, b: WindowBounds): Double {
    val dx = (a.x.toDouble() + a.width / 2.0) - (b.x.toDouble() + b.width / 2.0)
    val dy = (a.y.toDouble() + a.height / 2.0) - (b.y.toDouble() + b.height / 2.0)
    return dx * dx + dy * dy
}

/** Clamps [bounds] onto the best matching screen from [screens]; null when no valid screen exists. */
fun clampWindowToScreens(
    bounds: WindowBounds,
    screens: List<WindowBounds>,
    minWidth: Int = WINDOW_MIN_WIDTH_DP,
    minHeight: Int = WINDOW_MIN_HEIGHT_DP,
): WindowBounds? {
    val screen = selectScreenForBounds(bounds, screens) ?: return null
    return clampWindowToScreen(
        bounds = bounds,
        screenX = screen.x,
        screenY = screen.y,
        screenWidth = screen.width,
        screenHeight = screen.height,
        minWidth = minWidth,
        minHeight = minHeight,
    )
}

/**
 * Effective minimum window size for the current display setup. When any available screen is
 * smaller than the preferred minimum, the smallest screen dimension wins so the window can still
 * shrink to fit (e.g. 1366x768 at 150% scaling).
 */
fun effectiveMinimumWindowSize(
    minWidth: Int = WINDOW_MIN_WIDTH_DP,
    minHeight: Int = WINDOW_MIN_HEIGHT_DP,
    screens: List<WindowBounds>,
): WindowSize {
    val preferredWidth = minWidth.coerceAtLeast(1)
    val preferredHeight = minHeight.coerceAtLeast(1)
    val valid = screens.filter { it.width > 0 && it.height > 0 }
    if (valid.isEmpty()) return WindowSize(preferredWidth, preferredHeight)
    val narrowestWidth = valid.minOf { it.width }
    val shortestHeight = valid.minOf { it.height }
    return WindowSize(
        width = preferredWidth.coerceAtMost(narrowestWidth),
        height = preferredHeight.coerceAtMost(shortestHeight),
    )
}

/** Restored startup geometry for the floating window, already clamped to a visible screen. */
data class RestoredWindowGeometry(
    val bounds: WindowBounds,
    /** True when the saved settings contained an explicit x/y position. */
    val hasExplicitPosition: Boolean,
)

/**
 * Resolves saved floating-window settings into on-screen bounds without touching Compose/AWT.
 *
 * - Missing position: centered on the primary screen ([screens].first) and clamped to its size.
 * - Explicit position: clamped onto the overlapping/nearest screen, including negative-coordinate
 *   monitors; if the saved monitor is gone the nearest remaining screen is used.
 * - Empty screens (headless or detection failure): size is normalized to the minimum and the raw
 *   position (or 0,0) is kept.
 */
fun resolveRestoredWindowGeometry(
    width: Int,
    height: Int,
    x: Int?,
    y: Int?,
    screens: List<WindowBounds>,
    minWidth: Int = WINDOW_MIN_WIDTH_DP,
    minHeight: Int = WINDOW_MIN_HEIGHT_DP,
): RestoredWindowGeometry {
    val normalizedWidth = width.coerceAtLeast(minWidth.coerceAtLeast(1))
    val normalizedHeight = height.coerceAtLeast(minHeight.coerceAtLeast(1))
    val hasPosition = x != null && y != null
    val validScreens = screens.filter { it.width > 0 && it.height > 0 }
    if (validScreens.isEmpty()) {
        return RestoredWindowGeometry(
            bounds = WindowBounds(
                x = x ?: 0,
                y = y ?: 0,
                width = normalizedWidth,
                height = normalizedHeight,
            ),
            hasExplicitPosition = hasPosition,
        )
    }
    if (!hasPosition) {
        val primary = validScreens.first()
        val clampedWidth = normalizedWidth.coerceAtMost(primary.width)
        val clampedHeight = normalizedHeight.coerceAtMost(primary.height)
        return RestoredWindowGeometry(
            bounds = WindowBounds(
                x = primary.x + (primary.width - clampedWidth) / 2,
                y = primary.y + (primary.height - clampedHeight) / 2,
                width = clampedWidth,
                height = clampedHeight,
            ),
            hasExplicitPosition = false,
        )
    }
    val requested = WindowBounds(x = x!!, y = y!!, width = normalizedWidth, height = normalizedHeight)
    val clamped = clampWindowToScreens(requested, validScreens, minWidth, minHeight) ?: requested
    return RestoredWindowGeometry(bounds = clamped, hasExplicitPosition = true)
}

/** Builds floating bounds from observed window values; invalid sizes or missing positions yield null. */
fun floatingBoundsOrNull(width: Int, height: Int, x: Int?, y: Int?): WindowBounds? {
    if (width <= 0 || height <= 0 || x == null || y == null) return null
    return WindowBounds(x = x, y = y, width = width, height = height)
}

/**
 * Result of a placement request: the updated [tracker] and the physical placement to apply.
 * A null [targetPlacement] means no window change is needed.
 */
data class WindowTransition(
    val tracker: WindowPlacementTracker,
    val targetPlacement: WindowDisplayMode?,
)

/**
 * Pure state machine for window placement and floating-bounds persistence.
 *
 * Compose Desktop 1.8.2 cannot reliably switch directly from Fullscreen to Maximized (the native
 * placement setter for Maximized does not clear the fullscreen state); leaving fullscreen for a
 * previously maximized window therefore goes Fullscreen -> Floating ([pendingMaximizeRestore]) ->
 * Maximized once the floating state has settled.
 *
 * [floatingBounds] only ever holds the last known non-maximized, non-fullscreen rectangle, so
 * saving while maximized/fullscreen never overwrites the restore size with screen-sized bounds.
 */
data class WindowPlacementTracker(
    val placement: WindowDisplayMode = WindowDisplayMode.FLOATING,
    val fullscreenReturnPlacement: WindowDisplayMode = WindowDisplayMode.FLOATING,
    val pendingMaximizeRestore: Boolean = false,
    val floatingBounds: WindowBounds? = null,
) {
    /** Records observed floating bounds; ignored while maximized, fullscreen or mid-restore. */
    fun observeFloatingBounds(bounds: WindowBounds): WindowPlacementTracker {
        if (placement != WindowDisplayMode.FLOATING || pendingMaximizeRestore) return this
        if (bounds.width <= 0 || bounds.height <= 0) return this
        return if (floatingBounds == bounds) this else copy(floatingBounds = bounds)
    }

    /** Requests entering fullscreen, remembering whether to return to Floating or Maximized. */
    fun enterFullscreen(): WindowTransition {
        if (placement == WindowDisplayMode.FULLSCREEN) return WindowTransition(this, null)
        val returnMode = if (pendingMaximizeRestore || placement == WindowDisplayMode.MAXIMIZED) {
            WindowDisplayMode.MAXIMIZED
        } else {
            WindowDisplayMode.FLOATING
        }
        return WindowTransition(
            tracker = copy(
                placement = WindowDisplayMode.FULLSCREEN,
                fullscreenReturnPlacement = returnMode,
                pendingMaximizeRestore = false,
            ),
            targetPlacement = WindowDisplayMode.FULLSCREEN,
        )
    }

    /**
     * Requests leaving fullscreen. The physical target is always Floating first; when the return
     * placement is Maximized, [pendingMaximizeRestore] is set so the caller restores Maximized
     * after the floating state settles (see [beginMaximizeRestore] / [finishMaximizeRestore]).
     */
    fun exitFullscreen(): WindowTransition {
        if (placement != WindowDisplayMode.FULLSCREEN) return WindowTransition(this, null)
        val restoreMaximized = fullscreenReturnPlacement == WindowDisplayMode.MAXIMIZED
        return WindowTransition(
            tracker = copy(
                placement = WindowDisplayMode.FLOATING,
                pendingMaximizeRestore = restoreMaximized,
            ),
            targetPlacement = WindowDisplayMode.FLOATING,
        )
    }

    /** Moves the logical placement to Maximized while the floating state has settled. */
    fun beginMaximizeRestore(): WindowPlacementTracker {
        if (!pendingMaximizeRestore) return this
        return copy(placement = WindowDisplayMode.MAXIMIZED)
    }

    /** Completes the transient restore using the physical placement that actually settled. */
    fun finishMaximizeRestore(observed: WindowDisplayMode): WindowPlacementTracker {
        if (!pendingMaximizeRestore) return this
        return copy(
            placement = if (observed == WindowDisplayMode.MAXIMIZED) {
                WindowDisplayMode.MAXIMIZED
            } else {
                WindowDisplayMode.FLOATING
            },
            pendingMaximizeRestore = false,
        )
    }

    /** Syncs with placement changes that did not come from our own fullscreen toggle. */
    fun onPhysicalPlacementObserved(observed: WindowDisplayMode): WindowPlacementTracker {
        if (observed == placement) {
            return if (pendingMaximizeRestore && observed == WindowDisplayMode.MAXIMIZED) {
                copy(pendingMaximizeRestore = false)
            } else {
                this
            }
        }
        if (pendingMaximizeRestore) return this
        return when (observed) {
            WindowDisplayMode.FULLSCREEN -> copy(
                placement = WindowDisplayMode.FULLSCREEN,
                fullscreenReturnPlacement = if (placement == WindowDisplayMode.MAXIMIZED) {
                    WindowDisplayMode.MAXIMIZED
                } else {
                    WindowDisplayMode.FLOATING
                },
                pendingMaximizeRestore = false,
            )
            WindowDisplayMode.MAXIMIZED -> copy(placement = WindowDisplayMode.MAXIMIZED)
            WindowDisplayMode.FLOATING -> copy(placement = WindowDisplayMode.FLOATING)
        }
    }

    /** True when the window should be restored maximized on next launch. */
    fun shouldPersistMaximized(): Boolean =
        pendingMaximizeRestore ||
            placement == WindowDisplayMode.MAXIMIZED ||
            (placement == WindowDisplayMode.FULLSCREEN &&
                fullscreenReturnPlacement == WindowDisplayMode.MAXIMIZED)
}
