package com.baimiao.desktop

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
import com.baimiao.desktop.core.AppPaths
import com.baimiao.desktop.data.settings.WindowSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import java.awt.Dimension
import javax.swing.JOptionPane
import javax.swing.UIManager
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
        val isFullscreen = windowState.placement == WindowPlacement.Fullscreen

        Window(
            onCloseRequest = {
                if (!closing) {
                    closing = true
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
                    runBlocking(Dispatchers.IO) {
                        withTimeoutOrNull(8_000L) { container.shutdown() }
                    }
                    exitApplication()
                }
            },
            state = windowState,
            visible = true,
            title = "白描",
            icon = painterResource("icon.png"),
        ) {
            LaunchedEffect(Unit) {
                runCatching { window.minimumSize = Dimension(960, 640) }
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
            )
        }
    }
}
