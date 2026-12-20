package com.baimiao.desktop.ui.screens.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.baimiao.desktop.ui.components.MangaCover
import com.baimiao.desktop.ui.theme.BaimiaoTheme
import com.baimiao.desktop.ui.theme.BaimiaoType

/**
 * 桌面端主内容页（首页 / 发现 / 书架 / 搜索结果）共用的布局尺寸：
 * 内容最大宽度 1480dp、卡片最小列宽 140dp、横纵间距 16/24dp、页边距 24–28dp。
 * 1240 默认窗口（侧栏展开后内容约 1030dp）约 6 列，860 窄窗（侧栏收起）4 列，1600+ 宽屏 8–9 列。
 */
val DesktopContentMaxWidth: Dp = 1480.dp
val DesktopGridMinCell: Dp = 140.dp
val DesktopGridGap: Dp = 16.dp
val DesktopGridRowGap: Dp = 24.dp
val DesktopPagePaddingWide: Dp = 28.dp
val DesktopPagePaddingNarrow: Dp = 24.dp
val DesktopNarrowBreakpoint: Dp = 1000.dp

/** 窄窗收窄页边距，保证 860 宽度下仍可容纳 4 列。 */
fun desktopPagePadding(availableWidth: Dp): Dp =
    if (availableWidth < DesktopNarrowBreakpoint) DesktopPagePaddingNarrow else DesktopPagePaddingWide

/** 自适应列数网格：由容器宽度决定列数，卡片宽度随窗口伸缩。 */
val DesktopGridColumns: GridCells = GridCells.Adaptive(minSize = DesktopGridMinCell)

/**
 * 首页 / 发现 / 搜索结果共用的桌面漫画卡片：2:3 封面、两行 14sp 半粗标题、一行 12sp 元信息。
 * 悬停时给出浅色底与描边反馈；键盘焦点保留 2dp 靛蓝描边；点击语义与无障碍描述由调用方提供。
 */
@Composable
fun DesktopComicCard(
    title: String,
    coverUrl: String?,
    meta: String,
    onClick: () -> Unit,
    onClickLabel: String,
    description: String,
    modifier: Modifier = Modifier,
    coverOverlay: @Composable BoxScope.() -> Unit = {},
) {
    val colors = BaimiaoTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(6.dp)
    val background = if (hovered) colors.paperRaised else Color.Transparent
    val borderColor = when {
        focused -> colors.indigo
        hovered -> colors.rule
        else -> Color.Transparent
    }
    val borderWidth = if (focused) 2.dp else 0.8.dp
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(background)
            .border(borderWidth, borderColor, shape)
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClickLabel = onClickLabel,
                onClick = onClick,
            )
            .semantics(mergeDescendants = true) { contentDescription = description }
            .padding(6.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(4.dp)),
        ) {
            MangaCover(
                title = title,
                coverUrl = coverUrl,
                modifier = Modifier.fillMaxSize(),
                cornerRadius = 4.dp,
                contentDescription = null,
            )
            coverOverlay()
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = title,
            style = BaimiaoType.titleSmall,
            color = colors.ink,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.heightIn(min = 40.dp),
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = meta,
            style = BaimiaoType.labelMedium,
            color = colors.inkFaint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 与 [DesktopComicCard] 同尺寸的骨架占位；[pulse] 取 0..1，用于呼吸透明度动画。 */
@Composable
fun DesktopSkeletonCard(
    modifier: Modifier = Modifier,
    pulse: Float = 1f,
) {
    val colors = BaimiaoTheme.colors
    val alpha = pulse.coerceIn(0f, 1f)
    Column(modifier = modifier.fillMaxWidth().padding(6.dp)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(4.dp))
                .background(colors.paperRaised.copy(alpha = 0.45f + 0.55f * alpha))
                .border(0.6.dp, colors.rule.copy(alpha = 0.8f), RoundedCornerShape(4.dp)),
        )
        Spacer(Modifier.height(10.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth(0.82f)
                .height(13.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(colors.rule.copy(alpha = 0.6f * alpha)),
        )
        Spacer(Modifier.height(7.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth(0.55f)
                .height(11.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(colors.rule.copy(alpha = 0.45f * alpha)),
        )
    }
}
