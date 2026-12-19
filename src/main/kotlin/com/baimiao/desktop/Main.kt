package com.baimiao.desktop

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import com.baimiao.desktop.core.shouldHideToTrayOnClose
import com.baimiao.desktop.data.download.DownloadState
import com.baimiao.desktop.data.settings.WindowSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.awt.Dimension
import java.awt.GraphicsEnvironment
import java.awt.Image
import java.awt.MenuItem
import java.awt.PopupMenu
import java.awt.SystemTray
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
        val initialPosition = if (savedWindow.x != null && savedWindow.y != null) {
            WindowPosition(savedWindow.x.dp, savedWindow.y.dp)
        } else {
            WindowPosition(Alignment.Center)
        }
        val initialPlacement = if (savedWindow.maximized) WindowPlacement.Maximized else WindowPlacement.Floating
        val windowState = rememberWindowState(
            size = DpSize(savedWindow.widthDp.dp, savedWindow.heightDp.dp),
            position = initialPosition,
            placement = initialPlacement,
        )
        var previousPlacement by remember { mutableStateOf(initialPlacement) }
        var closing by remember { mutableStateOf(false) }
        var windowVisible by remember { mutableStateOf(true) }
        var trayAvailable by remember { mutableStateOf(false) }
        val trayIconRef = remember { mutableStateOf<TrayIcon?>(null) }
        val isFullscreen = windowState.placement == WindowPlacement.Fullscreen
        val windowTitle = if (AppInfo.isPreview) "白描 · 预览版" else "白描"

        fun saveWindowSettings() {
            val placement = windowState.placement
            val size = windowState.size
            val position = windowState.position
            val saved = WindowSettings(
                widthDp = size.width.value.roundToInt().coerceAtLeast(960),
                heightDp = size.height.value.roundToInt().coerceAtLeast(640),
                x = if (position.isSpecified) position.x.value.roundToInt() else savedWindow.x,
                y = if (position.isSpecified) position.y.value.roundToInt() else savedWindow.y,
                maximized = placement == WindowPlacement.Maximized ||
                    (placement == WindowPlacement.Fullscreen && previousPlacement == WindowPlacement.Maximized),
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
        ) {
            LaunchedEffect(Unit) {
                runCatching { window.minimumSize = Dimension(960, 640) }
            }
            LaunchedEffect(windowVisible) {
                if (windowVisible) {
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
                    if (fullscreen) {
                        if (windowState.placement != WindowPlacement.Fullscreen) {
                            previousPlacement = windowState.placement
                            windowState.placement = WindowPlacement.Fullscreen
                        }
                    } else if (windowState.placement == WindowPlacement.Fullscreen) {
                        windowState.placement = if (previousPlacement == WindowPlacement.Maximized) {
                            WindowPlacement.Maximized
                        } else {
                            WindowPlacement.Floating
                        }
                    }
                },
                isWindowVisible = windowVisible,
            )
        }
    }
}
