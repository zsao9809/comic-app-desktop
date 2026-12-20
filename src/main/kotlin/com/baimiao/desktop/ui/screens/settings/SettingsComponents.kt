package com.baimiao.desktop.ui.screens.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.baimiao.desktop.ui.components.Hairline
import com.baimiao.desktop.ui.components.SubpageHeader
import com.baimiao.desktop.ui.components.rememberBaimiaoScrollbarStyle
import com.baimiao.desktop.ui.theme.BaimiaoTheme
import com.baimiao.desktop.ui.theme.BaimiaoType
import kotlin.math.roundToInt

/** Full-page subpage scaffold: paper background, centered SubpageHeader, centered scrollable column. */
@Composable
internal fun SettingsSubpage(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    maxWidth: Dp = 860.dp,
    horizontalAlignment: Alignment.Horizontal = Alignment.Start,
    overlay: @Composable BoxScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = BaimiaoTheme.colors
    val scrollState = rememberScrollState()
    Box(modifier.fillMaxSize().background(colors.paper)) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxWidth()) {
                SubpageHeader(
                    title = title,
                    onBack = onBack,
                    modifier = Modifier.align(Alignment.Center).widthIn(max = maxWidth).fillMaxWidth(),
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .align(Alignment.CenterHorizontally)
                    .widthIn(max = maxWidth)
                    .fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(scrollState)
                        .padding(horizontal = 28.dp, vertical = 8.dp),
                    horizontalAlignment = horizontalAlignment,
                ) {
                    content()
                    Spacer(Modifier.height(32.dp))
                }
                VerticalScrollbar(
                    adapter = rememberScrollbarAdapter(scrollState),
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .fillMaxHeight()
                        .padding(vertical = 4.dp, horizontal = 2.dp),
                    style = rememberBaimiaoScrollbarStyle(colors),
                )
            }
        }
        overlay()
    }
}

@Composable
internal fun SettingsSection(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = BaimiaoTheme.colors
    Column(modifier.fillMaxWidth().padding(top = 22.dp)) {
        Text(
            text = title,
            style = BaimiaoType.labelMedium,
            color = colors.inkMuted,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(6.dp))
        Hairline()
        Spacer(Modifier.height(8.dp))
        content()
    }
}

@Composable
internal fun SettingChoiceBlock(
    title: String,
    description: String? = null,
    options: @Composable () -> Unit,
) {
    val colors = BaimiaoTheme.colors
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Text(text = title, style = BaimiaoType.bodyLarge, color = colors.ink)
        if (!description.isNullOrBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(text = description, style = BaimiaoType.bodySmall, color = colors.inkMuted)
        }
        Spacer(Modifier.height(8.dp))
        WrapRow(spacing = 8.dp) { options() }
    }
}

@Composable
internal fun SettingActionBlock(
    title: String,
    description: String,
    action: @Composable () -> Unit,
) {
    val colors = BaimiaoTheme.colors
    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
        Text(text = title, style = BaimiaoType.bodyLarge, color = colors.ink)
        Spacer(Modifier.height(2.dp))
        Text(text = description, style = BaimiaoType.bodySmall, color = colors.inkMuted)
        Spacer(Modifier.height(10.dp))
        action()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WrapRow(
    modifier: Modifier = Modifier,
    spacing: Dp = 8.dp,
    content: @Composable () -> Unit,
) {
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(spacing),
        verticalArrangement = Arrangement.spacedBy(spacing),
    ) {
        content()
    }
}

@Composable
internal fun SettingSwitchRow(
    title: String,
    description: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
) {
    val colors = BaimiaoTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(4.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .clip(shape)
            .background(if (enabled && hovered) colors.hoverSurface else Color.Transparent)
            .border(
                width = if (focused) 2.dp else 0.dp,
                color = if (focused) colors.indigo else Color.Transparent,
                shape = shape,
            )
            .then(if (enabled) Modifier.pointerHoverIcon(PointerIcon.Hand) else Modifier)
            .toggleable(
                value = checked,
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .padding(horizontal = 8.dp, vertical = 8.dp)
            .semantics { contentDescription = "$title，${if (checked) "已开启" else "已关闭"}" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(text = title, style = BaimiaoType.bodyLarge, color = if (enabled) colors.ink else colors.inkFaint)
            if (!description.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(text = description, style = BaimiaoType.bodySmall, color = colors.inkMuted)
            }
        }
        Spacer(Modifier.width(16.dp))
        val trackShape = RoundedCornerShape(3.dp)
        val thumbShape = RoundedCornerShape(2.dp)
        Box(
            modifier = Modifier
                .width(36.dp)
                .height(20.dp)
                .clip(trackShape)
                .background(if (checked) colors.indigo else colors.rule)
                .border(
                    width = 0.8.dp,
                    color = when {
                        checked -> colors.indigo
                        enabled && hovered -> colors.hoverBorder
                        else -> colors.inkFaint.copy(alpha = 0.55f)
                    },
                    shape = trackShape,
                )
                .padding(horizontal = 3.dp),
            contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart,
        ) {
            Box(
                Modifier
                    .size(14.dp)
                    .clip(thumbShape)
                    .background(if (checked) colors.onIndigo else colors.paperRaised)
                    .border(
                        width = if (checked) 0.dp else 0.8.dp,
                        color = if (checked) Color.Transparent else colors.inkFaint.copy(alpha = 0.7f),
                        shape = thumbShape,
                    ),
            )
        }
    }
}

@Composable
internal fun BackgroundChoiceChip(
    label: String,
    swatch: Color,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = BaimiaoTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(3.dp)
    val baseBg = if (selected) colors.indigo else colors.paperRaised
    val bg = when {
        selected && hovered -> lerp(baseBg, colors.onIndigo, 0.10f)
        hovered -> colors.hoverSurface
        else -> baseBg
    }
    Row(
        modifier = Modifier
            .heightIn(min = 34.dp)
            .clip(shape)
            .background(bg)
            .border(
                width = if (focused) 2.dp else 0.8.dp,
                color = when {
                    focused -> colors.seal
                    selected -> colors.indigo
                    hovered -> colors.hoverBorder
                    else -> colors.rule
                },
                shape = shape,
            )
            .pointerHoverIcon(PointerIcon.Hand)
            .selectable(
                selected = selected,
                interactionSource = interaction,
                indication = null,
                enabled = true,
                role = Role.RadioButton,
                onClick = onClick,
            )
            .padding(horizontal = 10.dp, vertical = 5.dp)
            .semantics { if (selected) contentDescription = "$label，已选中" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(14.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(swatch)
                .border(0.8.dp, colors.ink.copy(alpha = 0.35f), RoundedCornerShape(2.dp)),
        )
        Spacer(Modifier.width(7.dp))
        Text(
            text = label,
            style = BaimiaoType.labelMedium,
            color = when {
                selected -> colors.onIndigo
                hovered -> colors.ink
                else -> colors.inkMuted
            },
            maxLines = 1,
        )
    }
}

/** Full-width navigation row with chevron; used for subpage entry points and settings shortcuts. */
@Composable
internal fun SettingsNavRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    description: String? = null,
    trailingText: String? = null,
    enabled: Boolean = true,
) {
    val colors = BaimiaoTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(4.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(shape)
            .background(if (enabled && hovered) colors.hoverSurface else colors.paperRaised)
            .border(
                width = if (focused) 2.dp else 0.8.dp,
                color = when {
                    focused -> colors.seal
                    enabled && hovered -> colors.hoverBorder
                    else -> colors.rule
                },
                shape = shape,
            )
            .then(if (enabled) Modifier.pointerHoverIcon(PointerIcon.Hand) else Modifier)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                onClickLabel = title,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = BaimiaoType.bodyLarge,
                color = if (enabled) colors.ink else colors.inkFaint,
            )
            if (!description.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = description,
                    style = BaimiaoType.bodySmall,
                    color = if (enabled) colors.inkMuted else colors.inkFaint,
                )
            }
        }
        if (!trailingText.isNullOrBlank()) {
            Spacer(Modifier.width(10.dp))
            Text(
                text = trailingText,
                style = BaimiaoType.labelMedium,
                color = if (enabled) colors.inkMuted else colors.inkFaint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(6.dp))
        Icon(
            imageVector = Icons.Outlined.ChevronRight,
            contentDescription = null,
            tint = when {
                !enabled -> colors.inkFaint
                hovered -> colors.ink
                else -> colors.inkMuted
            },
            modifier = Modifier.size(18.dp),
        )
    }
}

/** Small paper-style label chip; [highlighted] uses indigo, [danger] uses seal (cinnabar). */
@Composable
internal fun SettingsTag(
    text: String,
    modifier: Modifier = Modifier,
    highlighted: Boolean = false,
    danger: Boolean = false,
) {
    val colors = BaimiaoTheme.colors
    val shape = RoundedCornerShape(2.dp)
    val background = when {
        danger -> colors.sealSoft
        highlighted -> colors.indigoSoft
        else -> colors.paper
    }
    val foreground = when {
        danger -> colors.seal
        highlighted -> colors.indigo
        else -> colors.inkMuted
    }
    val border = when {
        danger -> colors.seal.copy(alpha = 0.75f)
        highlighted -> colors.indigo.copy(alpha = 0.75f)
        else -> colors.rule
    }
    Box(
        modifier = modifier
            .clip(shape)
            .background(background)
            .border(0.6.dp, border, shape)
            .padding(horizontal = 7.dp, vertical = 3.dp),
    ) {
        Text(
            text = text,
            style = BaimiaoType.labelSmall,
            color = foreground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Solid cinnabar (seal) stamp used for the preview edition mark. */
@Composable
internal fun SealStamp(text: String, modifier: Modifier = Modifier) {
    val colors = BaimiaoTheme.colors
    val shape = RoundedCornerShape(2.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(colors.seal)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(
            text = text,
            style = BaimiaoType.labelSmall,
            color = colors.onIndigo,
            maxLines = 1,
        )
    }
}

/**
 * Paper-and-ink custom slider. Supports pointer drag/tap and keyboard arrows (Home/End as well)
 * without relying on experimental Material3 slider APIs.
 */
@Composable
internal fun BaimiaoSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    contentDescription: String,
    stateDescription: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    steps: Int = 0,
    accent: Color = BaimiaoTheme.colors.indigo,
) {
    val colors = BaimiaoTheme.colors
    val rangeStart = valueRange.start
    val rangeEnd = valueRange.endInclusive
    val span = (rangeEnd - rangeStart).takeIf { it > 0f } ?: 1f
    val fraction = ((value - rangeStart) / span).coerceIn(0f, 1f)
    var focused by remember { mutableStateOf(false) }
    var trackWidthPx by remember { mutableStateOf(0f) }
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val focusRequester = remember { FocusRequester() }
    val currentOnChange by rememberUpdatedState(onValueChange)

    fun snap(raw: Float): Float {
        val clamped = raw.coerceIn(rangeStart, rangeEnd)
        if (steps <= 0) return clamped
        val stepSize = span / (steps + 1).toFloat()
        if (stepSize <= 0f) return clamped
        val index = ((clamped - rangeStart) / stepSize).roundToInt().coerceIn(0, steps + 1)
        return rangeStart + index * stepSize
    }

    val shape = RoundedCornerShape(4.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(36.dp)
            .clip(shape)
            .hoverable(interactionSource = interaction, enabled = enabled)
            .pointerHoverIcon(if (enabled) PointerIcon.Hand else PointerIcon.Default)
            .border(
                width = if (focused) 2.dp else 0.dp,
                color = if (focused) colors.seal else Color.Transparent,
                shape = shape,
            )
            .onSizeChanged { trackWidthPx = it.width.toFloat() }
            .semantics {
                this.contentDescription = contentDescription
                this.stateDescription = stateDescription
                progressBarRangeInfo = ProgressBarRangeInfo(
                    current = fraction,
                    range = 0f..1f,
                    steps = steps,
                )
                if (enabled) {
                    setProgress { target ->
                        currentOnChange(snap(rangeStart + target.coerceIn(0f, 1f) * span))
                        true
                    }
                }
            }
            .pointerInput(enabled, rangeStart, rangeEnd, steps) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    runCatching { focusRequester.requestFocus() }
                    val width = trackWidthPx
                    if (width <= 0f) return@awaitEachGesture
                    down.consume()
                    val inset = 8.dp.toPx()
                    val usable = (width - inset * 2f).coerceAtLeast(1f)
                    fun valueAt(x: Float): Float {
                        val ratio = ((x - inset) / usable).coerceIn(0f, 1f)
                        return snap(rangeStart + ratio * span)
                    }
                    currentOnChange(valueAt(down.position.x))
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) {
                            change.consume()
                            currentOnChange(valueAt(change.position.x))
                            break
                        }
                        change.consume()
                        currentOnChange(valueAt(change.position.x))
                    }
                }
            }
            .focusRequester(focusRequester)
            .onFocusChanged { focused = it.isFocused }
            .onKeyEvent { event ->
                if (!enabled) return@onKeyEvent false
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                val stepSize = if (steps > 0) span / (steps + 1).toFloat() else span * 0.05f
                val next = when (event.key) {
                    Key.DirectionLeft, Key.DirectionDown -> value - stepSize
                    Key.DirectionRight, Key.DirectionUp -> value + stepSize
                    Key.MoveHome -> rangeStart
                    Key.MoveEnd -> rangeEnd
                    else -> return@onKeyEvent false
                }
                currentOnChange(snap(next))
                true
            }
            .focusable(enabled = enabled),
        contentAlignment = Alignment.CenterStart,
    ) {
        Canvas(Modifier.fillMaxWidth().height(36.dp)) {
            val inset = 8.dp.toPx()
            val usable = (size.width - inset * 2f).coerceAtLeast(1f)
            val cy = size.height / 2f
            val trackHeight = 4.dp.toPx()
            val radius = CornerRadius(trackHeight / 2f, trackHeight / 2f)
            val activeColor = if (enabled) accent else colors.inkFaint
            drawRoundRect(
                color = if (enabled) colors.rule else colors.rule.copy(alpha = 0.5f),
                topLeft = Offset(inset, cy - trackHeight / 2f),
                size = Size(usable, trackHeight),
                cornerRadius = radius,
            )
            if (steps in 1..24) {
                for (index in 1..steps) {
                    val tx = inset + usable * (index.toFloat() / (steps + 1).toFloat())
                    drawCircle(
                        color = colors.inkFaint.copy(alpha = 0.5f),
                        radius = 1.2.dp.toPx(),
                        center = Offset(tx, cy),
                    )
                }
            }
            val thumbX = inset + usable * fraction
            val activeWidth = (thumbX - inset).coerceAtLeast(0f)
            if (activeWidth > 0f) {
                drawRoundRect(
                    color = activeColor,
                    topLeft = Offset(inset, cy - trackHeight / 2f),
                    size = Size(activeWidth, trackHeight),
                    cornerRadius = radius,
                )
            }
            drawCircle(color = colors.paper, radius = 8.dp.toPx(), center = Offset(thumbX, cy))
            drawCircle(color = activeColor, radius = 6.dp.toPx(), center = Offset(thumbX, cy))
            if (focused) {
                drawCircle(
                    color = colors.seal,
                    radius = 10.dp.toPx(),
                    center = Offset(thumbX, cy),
                    style = Stroke(width = 1.5.dp.toPx()),
                )
            } else if (hovered && enabled) {
                drawCircle(
                    color = activeColor.copy(alpha = 0.28f),
                    radius = 11.dp.toPx(),
                    center = Offset(thumbX, cy),
                    style = Stroke(width = 1.2.dp.toPx()),
                )
            }
        }
    }
}
