package com.baimiao.desktop

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.baimiao.desktop.core.AppInfo
import com.baimiao.desktop.core.AppPaths
import com.baimiao.desktop.core.reader.WindowBounds
import com.baimiao.desktop.core.reader.WindowDisplayMode
import com.baimiao.desktop.core.reader.WindowPlacementTracker
import com.baimiao.desktop.core.reader.effectiveMinimumWindowSize
import com.baimiao.desktop.core.reader.floatingBoundsOrNull
import com.baimiao.desktop.core.reader.resolveRestoredWindowGeometry
import com.baimiao.desktop.core.shouldHideToTrayOnClose
import com.baimiao.desktop.data.download.DownloadState
import com.baimiao.desktop.data.settings.AppSettings
import com.baimiao.desktop.data.settings.WindowSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.awt.Dimension
import java.awt.GraphicsEnvironment
import java.awt.Image
import java.awt.MenuItem
import java.awt.PopupMenu
import java.awt.SystemTray
import java.awt.Toolkit
import java.awt.TrayIcon
import javax.imageio.ImageIO
import javax.swing.JOptionPane
import kotlin.math.roundToInt

fun main() {
    val paths = AppPaths.resolve()
    val container = try {
        AppContainer.create(paths)
    } catch (t: Throwable) {
        runCatching {
            JOptionPane.showMessageDialog(
                null,
                "白描无法启动：${t.message ?: "本地数据初始化失败"}\n\n数据目录：${paths.root}",
                "白描启动失败",
                JOptionPane.ERROR_MESSAGE,
            )
        }
        return
    }

    application {
        val startupSettings = remember { container.settingsStore.current }
        val savedWindow = startupSettings.window
        val restoredGeometry = remember {
            resolveRestoredWindowGeometry(
                width = savedWindow.widthDp,
                height = savedWindow.heightDp,
                x = savedWindow.x,
                y = savedWindow.y,
                screens = detectScreenBounds(),
                minWidth = AppSettings.MIN_WINDOW_WIDTH,
                minHeight = AppSettings.MIN_WINDOW_HEIGHT,
            )
        }
        val restoredBounds = restoredGeometry.bounds
        val initialPlacement = if (savedWindow.maximized) WindowPlacement.Maximized else WindowPlacement.Floating
        val initialPosition = if (restoredGeometry.hasExplicitPosition) {
            WindowPosition(restoredBounds.x.dp, restoredBounds.y.dp)
        } else {
            WindowPosition(Alignment.Center)
        }
        val windowState = rememberWindowState(
            size = DpSize(restoredBounds.width.dp, restoredBounds.height.dp),
            position = initialPosition,
            placement = initialPlacement,
        )
        var tracker by remember {
            mutableStateOf(
                WindowPlacementTracker(
                    placement = initialPlacement.toDisplayMode(),
                    floatingBounds = restoredBounds,
                ),
            )
        }
        // Updated from snapshotFlow rather than Compose state so dragging/resizing the window
        // does not recompose the whole app on every frame.
        val floatingBoundsHolder = remember { FloatingBoundsHolder(restoredBounds) }
        var closing by remember { mutableStateOf(false) }
        var windowVisible by remember { mutableStateOf(true) }
        var trayAvailable by remember { mutableStateOf(false) }
        val trayIconRef = remember { mutableStateOf<TrayIcon?>(null) }
        val isFullscreen = windowState.placement == WindowPlacement.Fullscreen
        val windowTitle = if (AppInfo.isPreview) "白描 · 预览版" else "白描"

        fun applyWindowPlacement(mode: WindowDisplayMode) {
            windowState.placement = when (mode) {
                WindowDisplayMode.FLOATING -> WindowPlacement.Floating
                WindowDisplayMode.MAXIMIZED -> WindowPlacement.Maximized
                WindowDisplayMode.FULLSCREEN -> WindowPlacement.Fullscreen
            }
        }

        fun currentFloatingBounds(): WindowBounds? {
            if (windowState.isMinimized || windowState.placement != WindowPlacement.Floating) return null
            val width = windowState.size.width.value
            val height = windowState.size.height.value
            if (!width.isFinite() || !height.isFinite()) return null
            val position = windowState.position
            val x = if (position.isSpecified) position.x.value.takeIf { it.isFinite() }?.roundToInt() else null
            val y = if (position.isSpecified) position.y.value.takeIf { it.isFinite() }?.roundToInt() else null
            return floatingBoundsOrNull(width.roundToInt(), height.roundToInt(), x, y)
        }

        fun saveWindowSettings() {
            val state = tracker
            val liveFloating = if (!state.pendingMaximizeRestore && state.placement == WindowDisplayMode.FLOATING) {
                currentFloatingBounds()
            } else {
                null
            }
            // Only floating bounds are persisted; maximized/fullscreen sizes would poison restore.
            val bounds = liveFloating ?: floatingBoundsHolder.bounds ?: state.floatingBounds ?: restoredBounds
            val saved = WindowSettings(
                widthDp = bounds.width.coerceIn(AppSettings.MIN_WINDOW_WIDTH, 6000),
                heightDp = bounds.height.coerceIn(AppSettings.MIN_WINDOW_HEIGHT, 4000),
                x = bounds.x,
                y = bounds.y,
                maximized = state.shouldPersistMaximized(),
            )
            runCatching { container.settingsStore.update { it.copy(window = saved) } }
        }

        fun removeTray() {
            val icon = trayIconRef.value ?: return
            trayIconRef.value = null
            runCatching { SystemTray.getSystemTray().remove(icon) }
        }

        fun showWindow() {
            windowState.isMinimized = false
            windowVisible = true
        }

        fun quitApp() {
            if (closing) return
            closing = true
            saveWindowSettings()
            runCatching { container.keepAwake.release() }
            runBlocking(Dispatchers.IO) {
                withTimeoutOrNull(8_000L) { container.shutdown() }
            }
            removeTray()
            exitApplication()
        }

        fun hideToTray() {
            saveWindowSettings()
            runCatching { container.keepAwake.release() }
            windowVisible = false
            runCatching {
                trayIconRef.value?.displayMessage(
                    "白描",
                    "已最小化到托盘，下载会在后台继续。右键托盘图标可退出。",
                    TrayIcon.MessageType.INFO,
                )
            }
        }

        fun installTray(): Boolean {
            if (GraphicsEnvironment.isHeadless() || !SystemTray.isSupported()) return false
            return runCatching {
                val stream = Thread.currentThread().contextClassLoader?.getResourceAsStream("icon.png") ?: return false
                val source = stream.use { ImageIO.read(it) } ?: return false
                val trayImage = source.getScaledInstance(32, 32, Image.SCALE_SMOOTH)
                val popup = PopupMenu()
                val showItem = MenuItem("显示白描")
                showItem.addActionListener { showWindow() }
                val exitItem = MenuItem("退出白描")
                exitItem.addActionListener { quitApp() }
                popup.add(showItem)
                popup.addSeparator()
                popup.add(exitItem)
                val icon = TrayIcon(trayImage, "白描", popup)
                icon.isImageAutoSize = true
                icon.addActionListener { showWindow() }
                SystemTray.getSystemTray().add(icon)
                trayIconRef.value = icon
                true
            }.getOrElse { false }
        }

        // Keep the logical tracker aligned with physical placement changes we did not initiate
        // (title-bar maximize/restore, Windows snap, OS shortcuts).
        LaunchedEffect(windowState.placement) {
            val updated = tracker.onPhysicalPlacementObserved(windowState.placement.toDisplayMode())
            if (updated != tracker) tracker = updated
        }

        // Track the last floating bounds separately from maximized/fullscreen states. Reading
        // size/position inside snapshotFlow keeps resize/move events out of root recomposition.
        LaunchedEffect(windowState.placement, tracker.placement, tracker.pendingMaximizeRestore) {
            snapshotFlow { currentFloatingBounds() }.collect { bounds ->
                if (
                    bounds != null &&
                    windowState.placement == WindowPlacement.Floating &&
                    tracker.placement == WindowDisplayMode.FLOATING &&
                    !tracker.pendingMaximizeRestore
                ) {
                    floatingBoundsHolder.bounds = bounds
                }
            }
        }

        // Compose 1.8.2 cannot switch Fullscreen -> Maximized directly; settle on Floating first,
        // then restore Maximized. Cancelled automatically if the user toggles fullscreen again.
        LaunchedEffect(tracker.pendingMaximizeRestore) {
            if (!tracker.pendingMaximizeRestore) return@LaunchedEffect
            delay(90)
            if (!tracker.pendingMaximizeRestore) return@LaunchedEffect
            tracker = tracker.beginMaximizeRestore()
            applyWindowPlacement(WindowDisplayMode.MAXIMIZED)
            delay(160)
            if (tracker.pendingMaximizeRestore) {
                tracker = tracker.finishMaximizeRestore(windowState.placement.toDisplayMode())
            }
        }

        DisposableEffect(Unit) {
            trayAvailable = installTray()
            onDispose { removeTray() }
        }

        // Notify about background download transitions only while the window is hidden in the tray.
        LaunchedEffect(windowVisible) {
            if (!windowVisible) {
                var previous = container.downloadManager.tasks.value.associate { it.id to it.state }
                container.downloadManager.tasks.collect { tasks ->
                    val completed = tasks.filter { task ->
                        task.state == DownloadState.COMPLETED &&
                            previous[task.id] != null && previous[task.id] != DownloadState.COMPLETED
                    }
                    val failed = tasks.filter { task ->
                        task.state == DownloadState.FAILED && previous[task.id] == DownloadState.DOWNLOADING
                    }
                    if (completed.isNotEmpty() || failed.isNotEmpty()) {
                        val message = buildString {
                            if (completed.isNotEmpty()) {
                                append(
                                    if (completed.size == 1) {
                                        "下载完成：${completed.first().comicTitle} · ${completed.first().chapterTitle}"
                                    } else {
                                        "下载完成：${completed.size} 话"
                                    },
                                )
                            }
                            if (failed.isNotEmpty()) {
                                if (isNotEmpty()) append("；")
                                append(if (failed.size == 1) "下载失败：${failed.first().comicTitle} · ${failed.first().chapterTitle}" else "下载失败：${failed.size} 话")
                            }
                        }
                        runCatching {
                            trayIconRef.value?.displayMessage(
                                "白描",
                                message,
                                if (failed.isNotEmpty()) TrayIcon.MessageType.WARNING else TrayIcon.MessageType.INFO,
                            )
                        }
                    }
                    previous = tasks.associate { it.id to it.state }
                }
            }
        }

        Window(
            onCloseRequest = {
                if (!closing) {
                    val hasActive = container.downloadManager.tasks.value.any {
                        it.state == DownloadState.QUEUED || it.state == DownloadState.DOWNLOADING
                    }
                    if (shouldHideToTrayOnClose(trayAvailable, hasActive, closing)) {
                        hideToTray()
                    } else {
                        quitApp()
                    }
                }
            },
            state = windowState,
            visible = windowVisible,
            title = windowTitle,
            icon = painterResource("icon.png"),
            resizable = true,
        ) {
            fun applyWindowMinimumSize() {
                runCatching {
                    // Clamp the AWT minimum to the smallest available screen so high-DPI or small
                    // displays can still shrink the window below the preferred 860x560 minimum.
                    val minimum = effectiveMinimumWindowSize(
                        minWidth = AppSettings.MIN_WINDOW_WIDTH,
                        minHeight = AppSettings.MIN_WINDOW_HEIGHT,
                        screens = detectScreenBounds(),
                    )
                    window.minimumSize = Dimension(minimum.width, minimum.height)
                }
            }
            LaunchedEffect(Unit) {
                applyWindowMinimumSize()
            }
            LaunchedEffect(windowVisible) {
                if (windowVisible) {
                    applyWindowMinimumSize()
                    runCatching {
                        window.toFront()
                        window.requestFocus()
                    }
                }
            }
            BaimiaoApp(
                container = container,
                isFullscreen = isFullscreen,
                onSetFullscreen = { fullscreen ->
                    val transition = if (fullscreen) tracker.enterFullscreen() else tracker.exitFullscreen()
                    tracker = transition.tracker
                    transition.targetPlacement?.let { target -> applyWindowPlacement(target) }
                },
                isWindowVisible = windowVisible,
            )
        }
    }
}

private fun WindowPlacement.toDisplayMode(): WindowDisplayMode = when (this) {
    WindowPlacement.Floating -> WindowDisplayMode.FLOATING
    WindowPlacement.Maximized -> WindowDisplayMode.MAXIMIZED
    WindowPlacement.Fullscreen -> WindowDisplayMode.FULLSCREEN
}

/**
 * Reads current monitor rectangles in AWT coordinates. Returns an empty list when headless or when
 * display detection fails so callers can fall back to unclamped bounds/minimums.
 */
private class FloatingBoundsHolder(var bounds: WindowBounds?)

private fun detectScreenBounds(): List<WindowBounds> {
    if (GraphicsEnvironment.isHeadless()) return emptyList()
    return runCatching {
        val environment = GraphicsEnvironment.getLocalGraphicsEnvironment()
        val toolkit = Toolkit.getDefaultToolkit()
        environment.screenDevices.mapNotNull { device ->
            runCatching {
                val configuration = device.defaultConfiguration ?: return@runCatching null
                val bounds = configuration.bounds
                if (bounds.width <= 0 || bounds.height <= 0) return@runCatching null
                // Use the usable work area (exclude Windows taskbar/dock insets) so restored
                // positions and minimum sizes never extend under the taskbar.
                val insets = runCatching { toolkit.getScreenInsets(configuration) }.getOrNull()
                val left = insets?.left ?: 0
                val top = insets?.top ?: 0
                val right = insets?.right ?: 0
                val bottom = insets?.bottom ?: 0
                val width = bounds.width - left - right
                val height = bounds.height - top - bottom
                if (width > 0 && height > 0) {
                    WindowBounds(bounds.x + left, bounds.y + top, width, height)
                } else {
                    WindowBounds(bounds.x, bounds.y, bounds.width, bounds.height)
                }
            }.getOrNull()
        }
    }.getOrDefault(emptyList())
}
