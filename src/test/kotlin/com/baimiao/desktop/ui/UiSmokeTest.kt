package com.baimiao.desktop.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import com.baimiao.desktop.data.settings.ThemeMode
import com.baimiao.desktop.ui.components.BaimiaoButton
import com.baimiao.desktop.ui.components.BaimiaoChoiceChip
import com.baimiao.desktop.ui.components.BaimiaoConfirmDialog
import com.baimiao.desktop.ui.theme.BaimiaoTheme
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Offscreen Compose Desktop UI tests. They exercise real click/key semantics, focus and dialog
 * behavior on the 1.8.2 Skiko test surface (no native window / network required).
 */
@OptIn(ExperimentalTestApi::class)
class UiSmokeTest {

    @Test
    fun choiceChipClickUpdatesSelectionAndExposesSelectedSemantics() = runComposeUiTest {
        setContent {
            BaimiaoTheme(ThemeMode.LIGHT) {
                var selected by remember { mutableStateOf(false) }
                Column {
                    BaimiaoChoiceChip(
                        text = "纵向连续",
                        selected = selected,
                        onClick = { selected = !selected },
                        multiSelect = false,
                    )
                    Text(if (selected) "ON" else "OFF", modifier = Modifier.testTag("state"))
                }
            }
        }
        onNodeWithTag("state").assertTextEquals("OFF")
        onNodeWithText("纵向连续").performClick()
        waitForIdle()
        onNodeWithTag("state").assertTextEquals("ON")
        onNodeWithText("纵向连续").assertIsSelected()
    }

    @Test
    fun disabledPrimaryButtonDoesNotInvokeCallback() = runComposeUiTest {
        var clicks = 0
        setContent {
            BaimiaoTheme(ThemeMode.LIGHT) {
                BaimiaoButton(text = "开始阅读", onClick = { clicks++ }, enabled = false)
            }
        }
        onNodeWithText("开始阅读").assertIsNotEnabled()
        onNodeWithText("开始阅读").performClick()
        waitForIdle()
        assertTrue(clicks == 0)
    }

    @Test
    fun confirmDialogInvokesConfirmAndCancel() = runComposeUiTest {
        var confirmed = false
        var dismissed = false
        setContent {
            BaimiaoTheme(ThemeMode.LIGHT) {
                Box(Modifier.fillMaxSize()) {
                    BaimiaoConfirmDialog(
                        title = "清除历史与进度？",
                        message = "此操作无法撤销。",
                        confirmText = "清除",
                        dismissText = "取消",
                        dangerous = true,
                        onConfirm = { confirmed = true },
                        onDismissRequest = { dismissed = true },
                    )
                }
            }
        }
        waitForIdle()
        onNodeWithText("清除").performClick()
        waitForIdle()
        assertTrue(confirmed)
        assertFalse(dismissed)
        onNodeWithText("取消").performClick()
        waitForIdle()
        assertTrue(dismissed)
    }

    @Test
    fun escapeKeyDismissesFocusedConfirmDialog() = runComposeUiTest {
        var dismissed = 0
        var confirmed = 0
        setContent {
            BaimiaoTheme(ThemeMode.DARK) {
                Box(Modifier.fillMaxSize()) {
                    BaimiaoConfirmDialog(
                        title = "确认进入成人内容源？",
                        message = "请确认已年满 18 岁。",
                        confirmText = "我已成年，继续",
                        dismissText = "取消",
                        dangerous = true,
                        onConfirm = { confirmed++ },
                        onDismissRequest = { dismissed++ },
                    )
                }
            }
        }
        waitForIdle()
        onNodeWithTag("baimiao_confirm_dialog").performKeyInput { pressKey(Key.Escape) }
        waitForIdle()
        assertTrue(dismissed == 1)
        assertTrue(confirmed == 0)
    }

    @Test
    fun buttonIncrementsCounterOnEachClick() = runComposeUiTest {
        setContent {
            BaimiaoTheme(ThemeMode.LIGHT) {
                var count by remember { mutableIntStateOf(0) }
                Column {
                    BaimiaoButton(text = "重试", onClick = { count++ })
                    Text("$count", modifier = Modifier.testTag("count"))
                }
            }
        }
        onNodeWithText("重试").performClick()
        onNodeWithText("重试").performClick()
        waitForIdle()
        onNodeWithTag("count").assertTextEquals("2")
    }
}
