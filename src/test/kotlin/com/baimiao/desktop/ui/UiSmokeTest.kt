package com.baimiao.desktop.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.baimiao.desktop.data.settings.ThemeMode
import com.baimiao.desktop.ui.components.BaimiaoButton
import com.baimiao.desktop.ui.components.BaimiaoChoiceChip
import com.baimiao.desktop.ui.components.BaimiaoConfirmDialog
import com.baimiao.desktop.ui.components.BaimiaoIconButton
import com.baimiao.desktop.ui.components.BaimiaoScrollableLazyColumn
import com.baimiao.desktop.ui.components.BaimiaoScrollableLazyGrid
import com.baimiao.desktop.ui.components.BaimiaoTextButton
import com.baimiao.desktop.ui.components.EmptyState
import com.baimiao.desktop.ui.components.ScrollableColumn
import com.baimiao.desktop.ui.theme.BaimiaoTheme
import com.baimiao.desktop.ui.theme.BaimiaoType
import org.junit.Assert.assertEquals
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
    fun confirmDialogPanelClickDoesNotDismissViaScrim() = runComposeUiTest {
        var dismissed = 0
        setContent {
            BaimiaoTheme(ThemeMode.LIGHT) {
                Box(Modifier.fillMaxSize()) {
                    BaimiaoConfirmDialog(
                        title = "清除历史与进度？",
                        message = "此操作无法撤销。",
                        confirmText = "清除",
                        dismissText = "取消",
                        dangerous = true,
                        onConfirm = {},
                        onDismissRequest = { dismissed++ },
                    )
                }
            }
        }
        waitForIdle()
        onNodeWithText("此操作无法撤销。", useUnmergedTree = true).performMouseInput { click() }
        waitForIdle()
        assertEquals(0, dismissed)
        onNodeWithText("取消").performMouseInput { click() }
        waitForIdle()
        assertEquals(1, dismissed)
    }

    @Test
    fun confirmDialogScrimClickDismisses() = runComposeUiTest {
        var dismissed = 0
        setContent {
            BaimiaoTheme(ThemeMode.LIGHT) {
                Box(Modifier.fillMaxSize()) {
                    BaimiaoConfirmDialog(
                        title = "清除历史与进度？",
                        message = "此操作无法撤销。",
                        confirmText = "清除",
                        dismissText = "取消",
                        onConfirm = {},
                        onDismissRequest = { dismissed++ },
                    )
                }
            }
        }
        waitForIdle()
        onNodeWithTag("baimiao_confirm_dialog").performMouseInput { click(Offset(2f, 2f)) }
        waitForIdle()
        assertEquals(1, dismissed)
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

    @Test
    fun smallTypeStylesStayReadable() {
        val labelSmall = BaimiaoType.labelSmall
        val labelMedium = BaimiaoType.labelMedium
        val bodySmall = BaimiaoType.bodySmall
        assertTrue(labelSmall.fontSize.value >= 12f)
        assertTrue(labelMedium.fontSize.value >= 12f)
        assertTrue(bodySmall.fontSize.value >= 13f)
        assertTrue(labelSmall.lineHeight.value >= labelSmall.fontSize.value * 1.3f)
        assertTrue(labelMedium.lineHeight.value >= labelMedium.fontSize.value * 1.3f)
        assertTrue(bodySmall.lineHeight.value >= bodySmall.fontSize.value * 1.4f)
    }

    @Test
    fun iconAndTextButtonsRespectEnabledAndClick() = runComposeUiTest {
        var iconClicks = 0
        var textClicks = 0
        setContent {
            BaimiaoTheme(ThemeMode.LIGHT) {
                Column {
                    BaimiaoIconButton(
                        icon = Icons.Outlined.Refresh,
                        contentDescription = "刷新列表",
                        onClick = { iconClicks++ },
                    )
                    BaimiaoIconButton(
                        icon = Icons.Outlined.Refresh,
                        contentDescription = "禁用刷新",
                        onClick = { iconClicks += 10 },
                        enabled = false,
                    )
                    BaimiaoTextButton(text = "查看全部", onClick = { textClicks++ })
                    BaimiaoTextButton(text = "禁用操作", onClick = { textClicks += 10 }, enabled = false)
                }
            }
        }
        onNodeWithContentDescription("刷新列表").performClick()
        onNodeWithContentDescription("禁用刷新").performClick()
        onNodeWithText("查看全部").performClick()
        onNodeWithText("禁用操作").performClick()
        waitForIdle()
        assertEquals(1, iconClicks)
        assertEquals(1, textClicks)
    }

    @Test
    fun scrollableColumnRendersContent() = runComposeUiTest {
        setContent {
            BaimiaoTheme(ThemeMode.LIGHT) {
                ScrollableColumn(modifier = Modifier.fillMaxSize()) {
                    repeat(24) { index ->
                        Text("滚动条目 $index", modifier = Modifier.testTag("scroll_item_$index"))
                    }
                }
            }
        }
        waitForIdle()
        onNodeWithTag("scroll_item_0").assertExists()
        onNodeWithTag("scroll_item_0").assertTextEquals("滚动条目 0")
    }

    @Test
    fun scrollbarWrappedLazyListAndGridRenderContent() = runComposeUiTest {
        setContent {
            BaimiaoTheme(ThemeMode.LIGHT) {
                Column(Modifier.fillMaxSize()) {
                    BaimiaoScrollableLazyColumn(
                        state = rememberLazyListState(),
                        modifier = Modifier.fillMaxWidth().height(180.dp),
                        contentModifier = Modifier.testTag("test_lazy_list"),
                    ) {
                        item(key = "list_item") {
                            Text("列表条目", modifier = Modifier.testTag("lazy_list_item"))
                        }
                    }
                    BaimiaoScrollableLazyGrid(
                        columns = GridCells.Fixed(2),
                        state = rememberLazyGridState(),
                        modifier = Modifier.fillMaxWidth().height(180.dp),
                        contentModifier = Modifier.testTag("test_lazy_grid"),
                    ) {
                        item(key = "grid_item") {
                            Text("网格条目", modifier = Modifier.testTag("lazy_grid_item"))
                        }
                    }
                }
            }
        }
        waitForIdle()
        onNodeWithTag("test_lazy_list").assertExists()
        onNodeWithTag("lazy_list_item").assertExists().assertTextEquals("列表条目")
        onNodeWithTag("test_lazy_grid").assertExists()
        onNodeWithTag("lazy_grid_item").assertExists().assertTextEquals("网格条目")
    }

    @Test
    fun emptyStateActionIsClickable() = runComposeUiTest {
        var clicks = 0
        setContent {
            BaimiaoTheme(ThemeMode.LIGHT) {
                EmptyState(
                    title = "书架还是空的",
                    message = "从发现页收藏作品后会出现在这里。",
                    actionText = "去发现",
                    onAction = { clicks++ },
                )
            }
        }
        onNodeWithText("去发现").performClick()
        waitForIdle()
        assertEquals(1, clicks)
    }
}
