package com.baimiao.desktop.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.baimiao.desktop.core.normalizeSelectedSearchQuery
import com.baimiao.desktop.ui.theme.BaimiaoTheme
import com.baimiao.desktop.ui.theme.BaimiaoType
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection

/**
 * 协调同一窗口内多个 [SelectableCopyText] 的选区：同一时刻只有一个活动选区。
 * 组件在选区非空时登记自己的外框；详情页根 Box 在指针按下时调用 [handlePress]，
 * 按在选区与工具条之外即清除选区。
 */
@Stable
class TextSelectionCoordinator {
    private var activeOwner: Any? = null
    private var activeBounds: Rect = Rect.Zero
    private var activeClear: (() -> Unit)? = null

    fun activate(owner: Any, bounds: Rect, clear: () -> Unit) {
        if (activeOwner !== owner) {
            val previous = activeClear
            activeOwner = null
            activeBounds = Rect.Zero
            activeClear = null
            previous?.invoke()
        }
        activeOwner = owner
        activeBounds = bounds
        activeClear = clear
    }

    fun updateBounds(owner: Any, bounds: Rect) {
        if (activeOwner === owner) activeBounds = bounds
    }

    fun deactivate(owner: Any) {
        if (activeOwner === owner) {
            activeOwner = null
            activeBounds = Rect.Zero
            activeClear = null
        }
    }

    fun clearActive() {
        val clear = activeClear
        activeOwner = null
        activeBounds = Rect.Zero
        activeClear = null
        clear?.invoke()
    }

    /** 根容器收到按下事件时调用：按在活动选区/工具条之外则清除选区。 */
    fun handlePress(positionInRoot: Offset) {
        if (activeClear == null) return
        val bounds = activeBounds
        if (bounds.width > 0f && bounds.height > 0f && bounds.contains(positionInRoot)) return
        clearActive()
    }
}

val LocalTextSelectionCoordinator = staticCompositionLocalOf { TextSelectionCoordinator() }

/**
 * 可选择复制的正文文本：支持鼠标按下拖动选择一段文字并高亮；选区非空时在文本下方右侧显示
 * “复制”（与可选的“搜索”）工具条。复制写入系统剪贴板（原文，不归一化）；搜索使用
 * [normalizeSelectedSearchQuery] 归一化后回调，空白不触发。点击文本其他位置、其他可选文本
 * 或页面其他区域会清除选区（后者由详情页根容器配合 [LocalTextSelectionCoordinator] 完成）。
 */
@Composable
fun SelectableCopyText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = BaimiaoType.bodyMedium,
    color: Color = Color.Unspecified,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
    onSearchSelected: ((String) -> Unit)? = null,
    onCopied: (() -> Unit)? = null,
    onActionMessage: ((String) -> Unit)? = null,
) {
    val colors = BaimiaoTheme.colors
    val coordinator = LocalTextSelectionCoordinator.current
    val owner = remember(text) { Any() }
    val boundsRef = remember(text) { TextBoundsRef() }
    var layoutResult by remember(text) { mutableStateOf<TextLayoutResult?>(null) }
    var selectionStart by remember(text) { mutableStateOf(0) }
    var selectionEnd by remember(text) { mutableStateOf(0) }
    var selecting by remember(text) { mutableStateOf(false) }

    val currentOnTextLayout by rememberUpdatedState(onTextLayout)
    val currentOnSearchSelected by rememberUpdatedState(onSearchSelected)
    val currentOnCopied by rememberUpdatedState(onCopied)
    val currentOnActionMessage by rememberUpdatedState(onActionMessage)

    val hasSelection = selectionEnd > selectionStart

    fun clearSelection() {
        selectionStart = 0
        selectionEnd = 0
        selecting = false
        coordinator.deactivate(owner)
    }

    DisposableEffect(owner, coordinator) {
        onDispose {
            coordinator.deactivate(owner)
        }
    }

    val resolvedStyle = if (color.isSpecified) style.copy(color = color) else style
    val highlightColor = colors.indigo.copy(alpha = 0.22f)
    val toolbarShape = RoundedCornerShape(4.dp)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .onGloballyPositioned { coordinates ->
                if (!coordinates.isAttached) return@onGloballyPositioned
                val rect = coordinates.boundsInRoot()
                boundsRef.bounds = rect
                coordinator.updateBounds(owner, rect)
            },
    ) {
        BasicText(
            text = text,
            modifier = Modifier
                .fillMaxWidth()
                .pointerHoverIcon(PointerIcon.Text)
                .drawBehind {
                    if (selectionEnd <= selectionStart) return@drawBehind
                    val layout = layoutResult ?: return@drawBehind
                    if (layout.layoutInput.text.text != text) return@drawBehind
                    val start = selectionStart.coerceIn(0, text.length)
                    val end = selectionEnd.coerceIn(start, text.length)
                    if (end > start) {
                        drawPath(
                            path = layout.getPathForRange(start, end),
                            color = highlightColor,
                        )
                    }
                }
                .pointerInput(text, coordinator, owner) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val layout = layoutResult
                        if (layout == null || text.isEmpty()) {
                            clearSelection()
                            return@awaitEachGesture
                        }
                        val anchor = layout.getOffsetForPosition(down.position).coerceIn(0, text.length)
                        selectionStart = anchor
                        selectionEnd = anchor
                        selecting = false
                        coordinator.deactivate(owner)
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                if (selectionEnd > selectionStart) {
                                    selecting = false
                                    coordinator.activate(owner, boundsRef.bounds) { clearSelection() }
                                } else {
                                    clearSelection()
                                }
                                break
                            }
                            val currentLayout = layoutResult ?: continue
                            val offset = currentLayout.getOffsetForPosition(change.position)
                                .coerceIn(0, text.length)
                            if (offset != anchor) {
                                val nextStart = minOf(anchor, offset)
                                val nextEnd = maxOf(anchor, offset)
                                if (selectionStart != nextStart || selectionEnd != nextEnd || !selecting) {
                                    selectionStart = nextStart
                                    selectionEnd = nextEnd
                                    selecting = true
                                }
                                change.consume()
                            } else if (selectionEnd > selectionStart || selecting) {
                                selectionStart = anchor
                                selectionEnd = anchor
                                selecting = false
                                change.consume()
                            }
                        }
                    }
                },
            style = resolvedStyle,
            onTextLayout = { result ->
                val previous = layoutResult
                if (previous == null ||
                    previous.size != result.size ||
                    previous.lineCount != result.lineCount ||
                    previous.layoutInput != result.layoutInput
                ) {
                    layoutResult = result
                }
                currentOnTextLayout?.invoke(result)
            },
            overflow = overflow,
            maxLines = maxLines,
        )
        if (hasSelection && !selecting) {
            Row(
                modifier = Modifier
                    .align(Alignment.End)
                    .padding(top = 6.dp)
                    .shadow(2.dp, toolbarShape)
                    .clip(toolbarShape)
                    .background(colors.paperRaised)
                    .border(0.6.dp, colors.rule, toolbarShape)
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SelectionToolbarButton(
                    label = CopyTextStrings.COPY,
                    description = CopyTextStrings.COPY_DESCRIPTION,
                    onClick = {
                        val start = selectionStart
                        val end = selectionEnd
                        val raw = selectedRawText(text, start, end)
                        if (raw.isNotEmpty()) {
                            if (copyPlainTextToClipboard(raw)) {
                                currentOnCopied?.invoke()
                                clearSelection()
                            } else {
                                currentOnActionMessage?.invoke(CopyTextStrings.COPY_FAILED)
                            }
                        }
                    },
                )
                if (currentOnSearchSelected != null) {
                    Box(
                        modifier = Modifier
                            .padding(vertical = 6.dp)
                            .width(0.6.dp)
                            .height(18.dp)
                            .background(colors.rule),
                    )
                    SelectionToolbarButton(
                        label = CopyTextStrings.SEARCH,
                        description = CopyTextStrings.SEARCH_DESCRIPTION,
                        onClick = {
                            val start = selectionStart
                            val end = selectionEnd
                            val raw = selectedRawText(text, start, end)
                            val query = normalizeSelectedSearchQuery(raw)
                            if (query.isNotEmpty()) {
                                clearSelection()
                                currentOnSearchSelected?.invoke(query)
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun SelectionToolbarButton(
    label: String,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BaimiaoTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(3.dp)
    Box(
        modifier = modifier
            .heightIn(min = 30.dp)
            .clip(shape)
            .background(if (hovered) colors.hoverSurface else Color.Transparent)
            .border(
                width = if (focused) 2.dp else 0.dp,
                color = if (focused) colors.indigo else Color.Transparent,
                shape = shape,
            )
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClickLabel = description,
                onClick = onClick,
            )
            .semantics { contentDescription = description }
            .padding(horizontal = 10.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = BaimiaoType.labelLarge,
            color = colors.indigo,
            maxLines = 1,
        )
    }
}

private class TextBoundsRef {
    var bounds: Rect = Rect.Zero
}

private fun selectedRawText(text: String, start: Int, end: Int): String {
    val safeStart = start.coerceIn(0, text.length)
    val safeEnd = end.coerceIn(safeStart, text.length)
    return if (safeEnd > safeStart) text.substring(safeStart, safeEnd) else ""
}

/** 复制所选原文到系统剪贴板；任何异常都只返回失败，由界面提示，不崩溃。 */
private fun copyPlainTextToClipboard(text: String): Boolean = runCatching {
    val selection = StringSelection(text)
    Toolkit.getDefaultToolkit().systemClipboard.setContents(selection, selection)
}.isSuccess

private object CopyTextStrings {
    const val COPY = "复制"
    const val SEARCH = "搜索"
    const val COPY_DESCRIPTION = "复制所选文字"
    const val SEARCH_DESCRIPTION = "搜索所选文字"
    const val COPY_FAILED = "复制失败，请检查系统剪贴板后重试。"
}
