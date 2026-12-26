package com.baimiao.desktop.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollbarStyle
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.v2.ScrollbarAdapter
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil3.ImageLoader
import coil3.compose.AsyncImage
import com.baimiao.desktop.ui.theme.BaimiaoColors
import com.baimiao.desktop.ui.theme.BaimiaoSerif
import com.baimiao.desktop.ui.theme.BaimiaoTheme
import com.baimiao.desktop.ui.theme.BaimiaoType
import java.io.File
import kotlin.math.absoluteValue

val LocalImageLoader = staticCompositionLocalOf<ImageLoader> {
    error("LocalImageLoader was not provided")
}

@Composable
fun Hairline(modifier: Modifier = Modifier, color: Color = BaimiaoTheme.colors.rule) {
    Box(modifier.fillMaxWidth().height(0.6.dp).background(color))
}

@Composable
fun BrandMark(modifier: Modifier = Modifier, compact: Boolean = false) {
    val colors = BaimiaoTheme.colors
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = "白描",
            style = if (compact) BaimiaoType.headlineSmall else BaimiaoType.headlineMedium,
            color = colors.ink,
        )
        Spacer(Modifier.width(7.dp))
        Box(
            modifier = Modifier
                .size(if (compact) 16.dp else 18.dp)
                .clip(RoundedCornerShape(1.5.dp))
                .background(colors.seal),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "白",
                color = colors.onIndigo,
                fontFamily = BaimiaoSerif,
                fontSize = if (compact) 10.sp else 11.sp,
                lineHeight = 12.sp,
            )
        }
    }
}

@Composable
fun BaimiaoButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    primary: Boolean = true,
    danger: Boolean = false,
    leadingIcon: ImageVector? = null,
    minHeight: Dp = 38.dp,
    contentDescription: String? = null,
) {
    val colors = BaimiaoTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val pressed by interaction.collectIsPressedAsState()
    val shape = RoundedCornerShape(4.dp)
    val strong = primary || danger
    val baseBg = when {
        !enabled -> colors.rule
        danger -> colors.seal
        primary -> colors.indigo
        else -> colors.paperRaised
    }
    val fg = when {
        !enabled -> colors.inkFaint
        strong -> colors.onIndigo
        else -> colors.ink
    }
    val bg = when {
        !enabled -> baseBg
        pressed -> if (strong) lerp(baseBg, fg, 0.18f) else colors.pressedSurface
        hovered -> if (strong) lerp(baseBg, fg, 0.10f) else colors.hoverSurface
        else -> baseBg
    }
    val focusColor = if (strong) colors.seal else colors.indigo
    val borderColor = when {
        focused -> focusColor
        !enabled || strong -> Color.Transparent
        hovered || pressed -> colors.hoverBorder
        else -> colors.rule
    }
    val borderWidth = when {
        focused -> 2.dp
        !enabled || strong -> 0.dp
        else -> 0.8.dp
    }
    Row(
        modifier = modifier
            .heightIn(min = minHeight)
            .clip(shape)
            .background(bg)
            .border(width = borderWidth, color = borderColor, shape = shape)
            .then(if (enabled) Modifier.pointerHoverIcon(PointerIcon.Hand) else Modifier)
            .semantics { if (contentDescription != null) this.contentDescription = contentDescription }
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 16.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (leadingIcon != null) {
            Icon(leadingIcon, contentDescription = null, tint = fg, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text = text, style = BaimiaoType.labelLarge, color = fg, maxLines = 2, textAlign = TextAlign.Center)
    }
}

@Composable
fun BaimiaoIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color? = null,
    enabled: Boolean = true,
    size: Dp = 36.dp,
    iconSize: Dp = 20.dp,
) {
    val colors = BaimiaoTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val pressed by interaction.collectIsPressedAsState()
    val shape = RoundedCornerShape(4.dp)
    val bg = when {
        !enabled -> Color.Transparent
        pressed -> colors.pressedSurface
        hovered -> colors.hoverSurface
        else -> Color.Transparent
    }
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(bg)
            .border(if (focused) 2.dp else 0.dp, if (focused) colors.indigo else Color.Transparent, shape)
            .then(if (enabled) Modifier.pointerHoverIcon(PointerIcon.Hand) else Modifier)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClickLabel = contentDescription,
                onClick = onClick,
            )
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = (tint ?: colors.ink).copy(alpha = if (enabled) 1f else 0.35f),
            modifier = Modifier.size(iconSize),
        )
    }
}

@Composable
fun BaimiaoTextButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color? = null,
    enabled: Boolean = true,
) {
    val colors = BaimiaoTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val pressed by interaction.collectIsPressedAsState()
    val shape = RoundedCornerShape(4.dp)
    val bg = when {
        !enabled -> Color.Transparent
        pressed -> colors.pressedSurface
        hovered -> colors.hoverSurface
        else -> Color.Transparent
    }
    Box(
        modifier = modifier
            .heightIn(min = 32.dp)
            .clip(shape)
            .background(bg)
            .border(if (focused) 2.dp else 0.dp, if (focused) colors.indigo else Color.Transparent, shape)
            .then(if (enabled) Modifier.pointerHoverIcon(PointerIcon.Hand) else Modifier)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 8.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = BaimiaoType.labelLarge,
            color = (color ?: colors.indigo).copy(alpha = if (enabled) 1f else 0.38f),
            maxLines = 2,
        )
    }
}

@Composable
fun BaimiaoChoiceChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    multiSelect: Boolean = false,
    enabled: Boolean = true,
) {
    val colors = BaimiaoTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val pressed by interaction.collectIsPressedAsState()
    val shape = RoundedCornerShape(3.dp)
    val baseBg = if (selected) colors.indigo else colors.paperRaised
    val bg = when {
        !enabled -> baseBg
        selected && pressed -> lerp(baseBg, colors.onIndigo, 0.16f)
        selected && hovered -> lerp(baseBg, colors.onIndigo, 0.10f)
        pressed -> colors.pressedSurface
        hovered -> colors.hoverSurface
        else -> baseBg
    }
    val borderColor = when {
        focused -> colors.seal
        selected -> colors.indigo
        enabled && (hovered || pressed) -> colors.hoverBorder
        else -> colors.rule
    }
    val selectionModifier = if (multiSelect) {
        Modifier.toggleable(
            value = selected,
            interactionSource = interaction,
            indication = null,
            enabled = enabled,
            role = Role.Checkbox,
            onValueChange = { onClick() },
        )
    } else {
        Modifier.selectable(
            selected = selected,
            interactionSource = interaction,
            indication = null,
            enabled = enabled,
            role = Role.RadioButton,
            onClick = onClick,
        )
    }
    Box(
        modifier = modifier
            .heightIn(min = 32.dp)
            .clip(shape)
            .background(bg)
            .border(
                width = if (focused) 2.dp else 0.8.dp,
                color = borderColor,
                shape = shape,
            )
            .then(if (enabled) Modifier.pointerHoverIcon(PointerIcon.Hand) else Modifier)
            .then(selectionModifier)
            .padding(horizontal = 11.dp, vertical = 6.dp)
            .semantics { if (selected) contentDescription = "$text，已选中" },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = BaimiaoType.labelMedium,
            color = when {
                !enabled -> colors.inkFaint
                selected -> colors.onIndigo
                hovered || pressed -> colors.ink
                else -> colors.inkMuted
            },
            maxLines = 2,
        )
    }
}

@Composable
fun SectionTitle(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val colors = BaimiaoTheme.colors
    Row(
        modifier = modifier.fillMaxWidth().heightIn(min = 40.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = BaimiaoType.headlineSmall,
                color = colors.ink,
                modifier = Modifier.semantics { heading() },
            )
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, style = BaimiaoType.bodySmall, color = colors.inkMuted, maxLines = 2)
            }
        }
        if (actionText != null && onAction != null) {
            BaimiaoTextButton(text = actionText, onClick = onAction)
        }
    }
}

@Composable
fun SubpageHeader(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    actions: @Composable () -> Unit = {},
) {
    val colors = BaimiaoTheme.colors
    Column(modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                BaimiaoIconButton(
                    icon = Icons.Outlined.ArrowBack,
                    contentDescription = "返回",
                    onClick = onBack,
                )
            } else {
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text = title,
                style = BaimiaoType.titleLarge.copy(fontFamily = BaimiaoSerif, fontWeight = FontWeight.Normal),
                color = colors.ink,
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp).semantics { heading() },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            actions()
        }
        Hairline()
    }
}

@Composable
fun InlineLoading(text: String = "正在加载", modifier: Modifier = Modifier) {
    val colors = BaimiaoTheme.colors
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(
            modifier = Modifier.size(18.dp),
            color = colors.indigo,
            strokeWidth = 1.5.dp,
        )
        Spacer(Modifier.width(10.dp))
        Text(text, style = BaimiaoType.bodySmall, color = colors.inkMuted)
    }
}

enum class NoticeTone { INFO, ERROR }

@Composable
fun InlineNotice(
    message: String,
    modifier: Modifier = Modifier,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
    tone: NoticeTone = NoticeTone.INFO,
) {
    val colors = BaimiaoTheme.colors
    val shape = RoundedCornerShape(3.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (tone == NoticeTone.ERROR) colors.sealSoft else colors.indigoSoft)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(6.dp).clip(RoundedCornerShape(3.dp)).background(if (tone == NoticeTone.ERROR) colors.seal else colors.inkMuted),
        )
        Spacer(Modifier.width(9.dp))
        Text(
            text = message,
            style = BaimiaoType.bodySmall,
            color = if (tone == NoticeTone.ERROR) colors.seal else colors.ink,
            modifier = Modifier.weight(1f),
        )
        if (actionText != null && onAction != null) {
            BaimiaoTextButton(text = actionText, onClick = onAction, color = if (tone == NoticeTone.ERROR) colors.seal else colors.indigo)
        }
    }
}

@Composable
fun FoldedLineMark(
    modifier: Modifier = Modifier,
    color: Color? = null,
    width: Dp = 76.dp,
    height: Dp = 52.dp,
) {
    val colors = BaimiaoTheme.colors
    val stroke = color ?: colors.inkFaint
    Canvas(modifier.size(width = width, height = height)) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w * 0.08f, h * 0.60f)
            lineTo(w * 0.32f, h * 0.28f)
            lineTo(w * 0.50f, h * 0.52f)
            lineTo(w * 0.70f, h * 0.22f)
            lineTo(w * 0.92f, h * 0.48f)
        }
        drawPath(
            path = path,
            color = stroke.copy(alpha = 0.7f),
            style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        drawLine(
            color = colors.seal,
            start = Offset(w * 0.08f, h * 0.82f),
            end = Offset(w * 0.42f, h * 0.82f),
            strokeWidth = 1.6.dp.toPx(),
            cap = StrokeCap.Round,
        )
    }
}

@Composable
fun EmptyState(
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val colors = BaimiaoTheme.colors
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        FoldedLineMark(width = 60.dp, height = 42.dp)
        Spacer(Modifier.height(12.dp))
        Text(title, style = BaimiaoType.headlineSmall, color = colors.ink, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(message, style = BaimiaoType.bodyMedium, color = colors.inkMuted, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 440.dp))
        if (actionText != null && onAction != null) {
            Spacer(Modifier.height(16.dp))
            BaimiaoButton(text = actionText, onClick = onAction)
        }
    }
}

@Composable
fun ErrorState(
    message: String,
    modifier: Modifier = Modifier,
    title: String = "没能翻开这一页",
    onRetry: (() -> Unit)? = null,
    retryText: String = "重试",
) {
    val colors = BaimiaoTheme.colors
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        FoldedLineMark(color = colors.seal, width = 60.dp, height = 42.dp)
        Spacer(Modifier.height(12.dp))
        Text(title, style = BaimiaoType.headlineSmall, color = colors.ink, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(message, style = BaimiaoType.bodyMedium, color = colors.inkMuted, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 440.dp))
        if (onRetry != null) {
            Spacer(Modifier.height(16.dp))
            BaimiaoButton(text = retryText, onClick = onRetry, leadingIcon = Icons.Outlined.Refresh)
        }
    }
}

@Composable
fun OfflineBanner(text: String = "当前离线，正在显示已保存的内容", modifier: Modifier = Modifier) {
    val colors = BaimiaoTheme.colors
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(3.dp))
            .background(colors.indigoSoft)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(6.dp).clip(RoundedCornerShape(3.dp)).background(colors.inkMuted))
        Spacer(Modifier.width(8.dp))
        Text(text, style = BaimiaoType.bodySmall, color = colors.ink)
    }
}

@Composable
fun BaimiaoSnackbarBar(message: String, modifier: Modifier = Modifier) {
    val colors = BaimiaoTheme.colors
    val shape = RoundedCornerShape(6.dp)
    Row(
        modifier = modifier
            .widthIn(max = 480.dp)
            .shadow(6.dp, shape)
            .clip(shape)
            .background(colors.paperRaised)
            .border(0.6.dp, colors.rule, shape)
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(6.dp).clip(RoundedCornerShape(3.dp)).background(colors.seal))
        Spacer(Modifier.width(10.dp))
        Text(message, style = BaimiaoType.bodyMedium, color = colors.ink, modifier = Modifier.weight(1f, fill = false), maxLines = 3)
    }
}

private val coverPalette = listOf(
    Color(0xFF263A57),
    Color(0xFF345448),
    Color(0xFF6D3A32),
    Color(0xFF3C4853),
    Color(0xFF5A5140),
    Color(0xFF414556),
)

fun coverPlaceholderColor(title: String): Color =
    coverPalette[title.hashCode().absoluteValue % coverPalette.size]

@Composable
fun CoverPlaceholder(title: String, modifier: Modifier = Modifier) {
    val bg = coverPlaceholderColor(title)
    val onColor = Color(0xFFF6F2E8)
    Box(modifier.background(bg), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            drawCircle(
                color = onColor.copy(alpha = 0.10f),
                radius = w * 0.34f,
                center = Offset(w * 0.78f, h * 0.20f),
            )
            drawLine(
                color = onColor.copy(alpha = 0.22f),
                start = Offset(w * 0.14f, h * 0.72f),
                end = Offset(w * 0.86f, h * 0.48f),
                strokeWidth = 1.dp.toPx(),
            )
        }
        Text(
            text = title.trim().take(1).ifEmpty { "白" },
            fontFamily = BaimiaoSerif,
            fontWeight = FontWeight.Normal,
            fontSize = 34.sp,
            color = onColor.copy(alpha = 0.88f),
        )
    }
}

@Composable
fun MangaCover(
    title: String,
    coverUrl: String?,
    modifier: Modifier = Modifier,
    localFile: File? = null,
    cornerRadius: Dp = 5.dp,
    contentDescription: String? = "《$title》封面",
) {
    val colors = BaimiaoTheme.colors
    val shape = RoundedCornerShape(cornerRadius)
    val imageLoader = LocalImageLoader.current
    val model: Any? = localFile ?: coverUrl?.takeIf { it.isNotBlank() }
    Box(
        modifier = modifier
            .clip(shape)
            .background(coverPlaceholderColor(title))
            .border(0.5.dp, colors.ink.copy(alpha = 0.16f), shape),
    ) {
        CoverPlaceholder(title = title, modifier = Modifier.fillMaxSize())
        if (model != null) {
            AsyncImage(
                model = model,
                contentDescription = contentDescription,
                imageLoader = imageLoader,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/**
 * In-window modal confirmation with a 4dp paper panel, explicit Snackbar-safe colors and Esc handling.
 * Render it from inside a root Box (ideally as the last child) so it overlays the whole screen.
 */
@Composable
fun BaimiaoConfirmDialog(
    title: String,
    message: String,
    onConfirm: () -> Unit,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    confirmText: String = "确定",
    dismissText: String = "取消",
    dangerous: Boolean = false,
) {
    val colors = BaimiaoTheme.colors
    val focus = remember { FocusRequester() }
    val scrimInteraction = remember { MutableInteractionSource() }
    val panelShape = RoundedCornerShape(6.dp)
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Box(
        modifier = modifier
            .fillMaxSize()
            .zIndex(50f)
            .testTag("baimiao_confirm_dialog")
            .background(colors.scrim.copy(alpha = 0.44f))
            .clickable(interactionSource = scrimInteraction, indication = null, onClick = onDismissRequest)
            .focusRequester(focus)
            .focusable()
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && event.key == Key.Escape) {
                    onDismissRequest()
                    true
                } else {
                    false
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .padding(24.dp)
                .widthIn(max = 460.dp)
                .shadow(12.dp, panelShape)
                .clip(panelShape)
                .background(colors.paperRaised)
                .border(0.6.dp, colors.rule, panelShape)
                // Consume pointer events on the panel so clicks never dismiss via the scrim.
                // Unlike .clickable(), pointerInput adds no phantom focus stop or click semantics.
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        while (true) {
                            awaitPointerEvent().changes.forEach { it.consume() }
                        }
                    }
                }
                .padding(horizontal = 22.dp, vertical = 20.dp),
        ) {
            Text(title, style = BaimiaoType.headlineSmall, color = colors.ink)
            Spacer(Modifier.height(8.dp))
            Text(message, style = BaimiaoType.bodyMedium, color = colors.inkMuted)
            Spacer(Modifier.height(20.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BaimiaoButton(
                    text = dismissText,
                    onClick = onDismissRequest,
                    modifier = Modifier.widthIn(min = 76.dp),
                    primary = false,
                )
                BaimiaoButton(
                    text = confirmText,
                    onClick = onConfirm,
                    modifier = Modifier.widthIn(min = 76.dp),
                    primary = !dangerous,
                    danger = dangerous,
                )
            }
        }
    }
}

/** Slim warm-paper desktop scrollbar shared by scroll containers. */
@Composable
fun rememberBaimiaoScrollbarStyle(
    colors: BaimiaoColors = BaimiaoTheme.colors,
): ScrollbarStyle = remember(colors) {
    ScrollbarStyle(
        minimalHeight = 28.dp,
        thickness = 8.dp,
        shape = RoundedCornerShape(4.dp),
        hoverDurationMillis = 160,
        unhoverColor = colors.ink.copy(alpha = 0.16f),
        hoverColor = colors.ink.copy(alpha = 0.42f),
    )
}

/** A vertical scroll container with a slim desktop scrollbar overlay. */
@Composable
fun ScrollableColumn(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val colors = BaimiaoTheme.colors
    val scrollState = rememberScrollState()
    Box(modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(scrollState),
        ) {
            content()
        }
        VerticalScrollbar(
            adapter = rememberScrollbarAdapter(scrollState),
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .padding(vertical = 2.dp, horizontal = 2.dp),
            style = rememberBaimiaoScrollbarStyle(colors),
        )
    }
}

@Composable
private fun BaimiaoVerticalScrollbar(
    adapter: ScrollbarAdapter,
    modifier: Modifier = Modifier,
) {
    val colors = BaimiaoTheme.colors
    VerticalScrollbar(
        adapter = adapter,
        modifier = modifier
            .fillMaxHeight()
            .padding(vertical = 2.dp, horizontal = 2.dp),
        style = rememberBaimiaoScrollbarStyle(colors),
    )
}

/**
 * LazyColumn with the shared slim desktop scrollbar. [modifier] applies to the outer wrapper
 * (e.g. weight/fill) while [contentModifier] applies to the inner list (e.g. testTag).
 */
@Composable
fun BaimiaoScrollableLazyColumn(
    state: LazyListState,
    modifier: Modifier = Modifier,
    contentModifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    content: LazyListScope.() -> Unit,
) {
    Box(modifier) {
        LazyColumn(
            state = state,
            modifier = Modifier.fillMaxSize().then(contentModifier),
            contentPadding = contentPadding,
            verticalArrangement = verticalArrangement,
            content = content,
        )
        BaimiaoVerticalScrollbar(
            adapter = rememberScrollbarAdapter(state),
            modifier = Modifier.align(Alignment.CenterEnd),
        )
    }
}

/**
 * LazyVerticalGrid with the shared slim desktop scrollbar. [modifier] applies to the outer
 * wrapper (e.g. weight/fill) while [contentModifier] applies to the inner grid (e.g. testTag).
 */
@Composable
fun BaimiaoScrollableLazyGrid(
    columns: GridCells,
    state: LazyGridState,
    modifier: Modifier = Modifier,
    contentModifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    horizontalArrangement: Arrangement.Horizontal = Arrangement.Start,
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    content: LazyGridScope.() -> Unit,
) {
    Box(modifier) {
        LazyVerticalGrid(
            columns = columns,
            state = state,
            modifier = Modifier.fillMaxSize().then(contentModifier),
            contentPadding = contentPadding,
            horizontalArrangement = horizontalArrangement,
            verticalArrangement = verticalArrangement,
            content = content,
        )
        BaimiaoVerticalScrollbar(
            adapter = rememberScrollbarAdapter(state),
            modifier = Modifier.align(Alignment.CenterEnd),
        )
    }
}
