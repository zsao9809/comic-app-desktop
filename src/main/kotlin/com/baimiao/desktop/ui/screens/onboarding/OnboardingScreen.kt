package com.baimiao.desktop.ui.screens.onboarding

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.baimiao.desktop.AppContainer
import com.baimiao.desktop.core.AppInfo
import com.baimiao.desktop.data.settings.AppSettings
import com.baimiao.desktop.data.settings.ReaderMode
import com.baimiao.desktop.data.settings.ReadingDirection
import com.baimiao.desktop.data.settings.ThemeMode
import com.baimiao.desktop.ui.components.BaimiaoButton
import com.baimiao.desktop.ui.components.BaimiaoChoiceChip
import com.baimiao.desktop.ui.components.BaimiaoIconButton
import com.baimiao.desktop.ui.components.BaimiaoTextButton
import com.baimiao.desktop.ui.components.BrandMark
import com.baimiao.desktop.ui.components.Hairline
import com.baimiao.desktop.ui.components.InlineNotice
import com.baimiao.desktop.ui.components.NoticeTone
import com.baimiao.desktop.ui.theme.BaimiaoColors
import com.baimiao.desktop.ui.theme.BaimiaoDarkColors
import com.baimiao.desktop.ui.theme.BaimiaoLightColors
import com.baimiao.desktop.ui.theme.BaimiaoSerif
import com.baimiao.desktop.ui.theme.BaimiaoTheme
import com.baimiao.desktop.ui.theme.BaimiaoType

// 插画面板使用固定靛蓝/米白/朱砂，不随明暗主题翻转（与首页 Hero 面板一致）。
private val ArtIndigo = Color(0xFF263A57)
private val ArtIndigoFar = Color(0xFF1D2E47)
private val ArtIndigoDeep = Color(0xFF16263B)
private val ArtCream = Color(0xFFF0EBDD)
private val ArtSeal = Color(0xFFA8342A)

private object OnboardingStrings {
    const val BRAND = "白描"
    const val SKIP = "先逛逛 →"
    const val WELCOME_TITLE = "故事，从一条线开始。"
    const val WELCOME_BODY = "白描把发现、追更和离线阅读收进一本安静的书里。没有广告，没有账号，只有你正在读的故事。"
    const val NEXT = "翻到下一页"
    const val MOTTO = "无账号 · 无广告 · 本地优先"
    const val ART_CAPTION = "读书，也读画。"
    const val BACK = "返回上一步"
    const val SETUP_TITLE = "把阅读调成你的样子。"
    const val SETUP_SUBTITLE = "之后可以在「我的 → 设置」里随时修改。"
    const val READER_SECTION = "翻页方式"
    const val MODE_VERTICAL = "纵向滚动"
    const val MODE_VERTICAL_HINT = "一口气读下去"
    const val MODE_PAGED = "左右翻页"
    const val MODE_PAGED_HINT = "一页一页翻"
    const val DIRECTION_LABEL = "翻页方向"
    const val DIRECTION_LTR = "从左到右"
    const val DIRECTION_RTL = "从右到左（日漫常见）"
    const val THEME_SECTION = "界面主题"
    const val THEME_NOTE = "跟随系统会随设备的浅色 / 深色设置自动切换。"
    const val NOTICE_TITLE = "内容声明"
    const val OFFICIAL_NOTICE =
        "默认内容源为咚漫官网公开的免费章节，可选 MangaDex 公共 API。白描不托管漫画，也不内置非官方聚合站点。\n" +
            "阅读记录与下载默认只保存在本机，可随时清除；只有你主动配置 WebDAV 并执行同步/上传时，书架、历史与阅读进度才会发送到你指定的服务器。"
    const val PREVIEW_BADGE = "含非官方预览源"
    const val PREVIEW_NOTICE_TITLE = "预览版附加说明"
    const val PREVIEW_NOTICE =
        "当前为预览版，额外包含漫画社、再漫画、拷贝漫画、JMComic（成人内容，需年龄确认）与演示书库等非官方预览源；" +
            "仅供个人调试，正式版不包含这些来源与密钥。"
    const val FINISH = "进入白描"
    const val SAVE_ERROR = "设置没能保存，请检查磁盘空间与权限后重试。"

    fun editionLabel() = "白描 ${AppInfo.edition.label}"
    fun versionLabel() = "版本 ${AppInfo.version}"
    fun stepCounter(step: Int, total: Int) = "第 $step 步，共 $total 步"
    fun selectedDescription(title: String, selected: Boolean) = if (selected) "$title，已选中" else title
    fun modeDescription(title: String, hint: String, selected: Boolean) =
        if (selected) "$title，$hint，已选中" else "$title，$hint"
}

/**
 * 两步首次引导：欢迎页 + 阅读/主题偏好设置。
 *
 * - 所有选择立即写入 [AppContainer.settingsStore]，主题随之即时切换；
 * - “先逛逛”或“进入白描”都会先持久化 onboardingComplete = true，再调用 [onFinished]；
 * - 不处理 Esc，引导不可被意外关闭；内容可滚动，最小 960x640 窗口不裁切。
 */
@Composable
fun OnboardingScreen(
    container: AppContainer,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BaimiaoTheme.colors
    val settings by container.settingsStore.state.collectAsState()
    var step by remember { mutableStateOf(0) }
    var saveError by remember { mutableStateOf<String?>(null) }
    var finishing by remember { mutableStateOf(false) }

    fun persist(transform: (AppSettings) -> AppSettings): Boolean = try {
        container.settingsStore.update(transform)
        saveError = null
        true
    } catch (t: Throwable) {
        saveError = OnboardingStrings.SAVE_ERROR
        false
    }

    fun finish() {
        if (finishing) return
        finishing = true
        if (persist { it.copy(onboardingComplete = true) }) {
            onFinished()
        } else {
            finishing = false
        }
    }

    Box(modifier.fillMaxSize().background(colors.paper)) {
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .widthIn(max = 1040.dp)
                .fillMaxSize()
                .padding(horizontal = 28.dp, vertical = 22.dp),
        ) {
            if (step == 0) {
                WelcomeStep(
                    saveError = saveError,
                    onNext = {
                        saveError = null
                        step = 1
                    },
                    onSkip = { finish() },
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                SetupStep(
                    themeMode = settings.theme,
                    readerMode = settings.reader.mode,
                    direction = settings.reader.direction,
                    saveError = saveError,
                    finishing = finishing,
                    onBack = {
                        saveError = null
                        step = 0
                    },
                    onSkip = { finish() },
                    onThemeSelected = { mode -> persist { it.copy(theme = mode) } },
                    onReaderModeSelected = { mode -> persist { it.copy(reader = it.reader.copy(mode = mode)) } },
                    onDirectionSelected = { direction ->
                        persist { it.copy(reader = it.reader.copy(direction = direction)) }
                    },
                    onFinish = { finish() },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Step 0 · 欢迎
// ---------------------------------------------------------------------------

@Composable
private fun WelcomeStep(
    saveError: String?,
    onNext: () -> Unit,
    onSkip: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier) {
        val wide = maxWidth >= 760.dp
        if (wide) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(30.dp)) {
                WelcomeArtwork(Modifier.weight(1f).fillMaxHeight())
                WelcomePane(
                    saveError = saveError,
                    onNext = onNext,
                    onSkip = onSkip,
                    modifier = Modifier.weight(1.04f).fillMaxHeight(),
                )
            }
        } else {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    BaimiaoTextButton(text = OnboardingStrings.SKIP, onClick = onSkip)
                }
                Spacer(Modifier.height(4.dp))
                WelcomeArtwork(Modifier.fillMaxWidth().height(280.dp))
                Spacer(Modifier.height(20.dp))
                if (saveError != null) {
                    InlineNotice(
                        message = saveError,
                        tone = NoticeTone.ERROR,
                        modifier = Modifier.padding(bottom = 12.dp),
                    )
                }
                WelcomeCopy(onNext = onNext)
                Spacer(Modifier.height(22.dp))
                WelcomeFooter()
                Spacer(Modifier.height(6.dp))
            }
        }
    }
}

@Composable
private fun WelcomePane(
    saveError: String?,
    onNext: () -> Unit,
    onSkip: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            BaimiaoTextButton(text = OnboardingStrings.SKIP, onClick = onSkip)
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val viewportMin = maxHeight
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .heightIn(min = viewportMin)
                    .padding(vertical = 12.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                if (saveError != null) {
                    InlineNotice(
                        message = saveError,
                        tone = NoticeTone.ERROR,
                        modifier = Modifier.padding(bottom = 12.dp),
                    )
                }
                WelcomeCopy(onNext = onNext)
            }
        }
        WelcomeFooter()
    }
}

@Composable
private fun WelcomeCopy(onNext: () -> Unit) {
    val colors = BaimiaoTheme.colors
    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.width(30.dp).height(2.dp).clip(RoundedCornerShape(1.dp)).background(colors.seal))
        Spacer(Modifier.height(14.dp))
        Text(
            text = OnboardingStrings.WELCOME_TITLE,
            style = BaimiaoType.displayMedium,
            color = colors.ink,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(14.dp))
        Text(
            text = OnboardingStrings.WELCOME_BODY,
            style = BaimiaoType.bodyLarge,
            color = colors.inkMuted,
        )
        Spacer(Modifier.height(28.dp))
        BaimiaoButton(
            text = OnboardingStrings.NEXT,
            onClick = onNext,
            minHeight = 48.dp,
            modifier = Modifier.widthIn(max = 320.dp).fillMaxWidth(),
        )
    }
}

@Composable
private fun WelcomeFooter(modifier: Modifier = Modifier) {
    val colors = BaimiaoTheme.colors
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        StepRail(active = 0)
        Spacer(Modifier.weight(1f))
        Text(
            text = OnboardingStrings.MOTTO,
            style = BaimiaoType.labelSmall,
            color = colors.inkMuted,
            maxLines = 2,
        )
    }
}

@Composable
private fun WelcomeArtwork(modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(5.dp)
    Box(modifier.clip(shape).background(ArtIndigo)) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@Canvas
            val minDim = minOf(w, h)

            // 顶部半调小圆点
            val dotGap = 13.dp.toPx()
            val dotRadius = 1.4.dp.toPx()
            var dx = w * 0.06f
            while (dx <= w * 0.36f) {
                var dy = h * 0.07f
                while (dy <= h * 0.20f) {
                    drawCircle(
                        color = ArtCream.copy(alpha = 0.10f),
                        radius = dotRadius,
                        center = Offset(dx, dy),
                    )
                    dy += dotGap
                }
                dx += dotGap
            }

            // 圆月与光晕
            val moonCenter = Offset(w * 0.74f, h * 0.25f)
            val moonRadius = minDim * 0.15f
            drawCircle(color = ArtCream.copy(alpha = 0.06f), radius = moonRadius * 1.85f, center = moonCenter)
            drawCircle(color = ArtCream.copy(alpha = 0.10f), radius = moonRadius * 1.38f, center = moonCenter)
            drawCircle(color = ArtCream, radius = moonRadius, center = moonCenter)

            // 远山
            val farMountain = Path().apply {
                moveTo(0f, h * 0.66f)
                cubicTo(w * 0.16f, h * 0.54f, w * 0.28f, h * 0.50f, w * 0.40f, h * 0.56f)
                cubicTo(w * 0.50f, h * 0.61f, w * 0.56f, h * 0.66f, w * 0.66f, h * 0.70f)
                lineTo(w * 0.56f, h)
                lineTo(0f, h)
                close()
            }
            drawPath(path = farMountain, color = ArtIndigoFar)

            // 近山
            val nearMountain = Path().apply {
                moveTo(w * 0.16f, h)
                lineTo(w * 0.42f, h * 0.60f)
                cubicTo(w * 0.46f, h * 0.55f, w * 0.50f, h * 0.58f, w * 0.54f, h * 0.62f)
                lineTo(w * 0.66f, h * 0.72f)
                cubicTo(w * 0.74f, h * 0.66f, w * 0.82f, h * 0.64f, w * 0.88f, h * 0.68f)
                lineTo(w, h * 0.76f)
                lineTo(w, h)
                close()
            }
            drawPath(path = nearMountain, color = ArtIndigoDeep)

            // 纸页般的水线
            drawLine(
                color = ArtCream.copy(alpha = 0.18f),
                start = Offset(w * 0.54f, h * 0.84f),
                end = Offset(w * 0.92f, h * 0.84f),
                strokeWidth = 1.dp.toPx(),
                cap = StrokeCap.Round,
            )
            drawLine(
                color = ArtCream.copy(alpha = 0.13f),
                start = Offset(w * 0.62f, h * 0.885f),
                end = Offset(w * 0.86f, h * 0.885f),
                strokeWidth = 1.dp.toPx(),
                cap = StrokeCap.Round,
            )

            // 折线（故事线）
            val points = listOf(
                Offset(w * 0.12f, h * 0.72f),
                Offset(w * 0.27f, h * 0.62f),
                Offset(w * 0.42f, h * 0.68f),
                Offset(w * 0.58f, h * 0.55f),
            )
            val storyPath = Path().apply {
                moveTo(points.first().x, points.first().y)
                points.drop(1).forEach { lineTo(it.x, it.y) }
            }
            drawPath(
                path = storyPath,
                color = ArtCream.copy(alpha = 0.78f),
                style = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
            points.forEachIndexed { index, point ->
                val last = index == points.lastIndex
                drawCircle(
                    color = if (last) ArtCream else ArtIndigo,
                    radius = if (last) 4.6.dp.toPx() else 3.2.dp.toPx(),
                    center = point,
                )
                drawCircle(
                    color = if (last) ArtSeal else ArtCream.copy(alpha = 0.86f),
                    radius = if (last) 3.2.dp.toPx() else 2.2.dp.toPx(),
                    center = point,
                )
            }
        }

        // 品牌（米白）
        Row(
            modifier = Modifier.align(Alignment.TopStart).padding(start = 24.dp, top = 22.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = OnboardingStrings.BRAND,
                style = BaimiaoType.headlineMedium,
                color = ArtCream,
            )
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier.size(20.dp).clip(RoundedCornerShape(2.dp)).background(ArtSeal),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "白",
                    fontFamily = BaimiaoSerif,
                    fontSize = 12.sp,
                    lineHeight = 14.sp,
                    color = ArtCream,
                    maxLines = 1,
                )
            }
        }
        // 朱砂印
        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 24.dp, bottom = 26.dp)
                .size(38.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(ArtSeal)
                .padding(4.dp)
                .border(1.dp, ArtCream.copy(alpha = 0.78f), RoundedCornerShape(2.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "白",
                fontFamily = BaimiaoSerif,
                fontSize = 17.sp,
                lineHeight = 20.sp,
                color = ArtCream,
                maxLines = 1,
            )
        }
        Text(
            text = OnboardingStrings.ART_CAPTION,
            style = BaimiaoType.labelMedium,
            color = ArtCream.copy(alpha = 0.78f),
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 24.dp, bottom = 26.dp),
        )
    }
}

// ---------------------------------------------------------------------------
// Step 1 · 设置
// ---------------------------------------------------------------------------

@Composable
private fun SetupStep(
    themeMode: ThemeMode,
    readerMode: ReaderMode,
    direction: ReadingDirection,
    saveError: String?,
    finishing: Boolean,
    onBack: () -> Unit,
    onSkip: () -> Unit,
    onThemeSelected: (ThemeMode) -> Unit,
    onReaderModeSelected: (ReaderMode) -> Unit,
    onDirectionSelected: (ReadingDirection) -> Unit,
    onFinish: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BaimiaoTheme.colors
    Column(modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BaimiaoIconButton(
                icon = Icons.Outlined.ArrowBack,
                contentDescription = OnboardingStrings.BACK,
                onClick = onBack,
                tint = colors.ink,
            )
            Spacer(Modifier.width(4.dp))
            BrandMark(compact = true)
            Spacer(Modifier.weight(1f))
            BaimiaoTextButton(text = OnboardingStrings.SKIP, onClick = onSkip)
        }

        // 保存失败提示固定在滚动区上方，滚到底部点“进入白描”失败时也能立即看到。
        if (saveError != null) {
            InlineNotice(
                message = saveError,
                tone = NoticeTone.ERROR,
                modifier = Modifier.padding(bottom = 10.dp),
            )
        }

        Box(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 820.dp)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(top = 14.dp, bottom = 22.dp),
            ) {
                Text(
                    text = OnboardingStrings.SETUP_TITLE,
                    style = BaimiaoType.displayMedium,
                    color = colors.ink,
                    modifier = Modifier.semantics { heading() },
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = OnboardingStrings.SETUP_SUBTITLE,
                    style = BaimiaoType.bodyMedium,
                    color = colors.inkMuted,
                )

                FormSection(title = OnboardingStrings.READER_SECTION) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        ReaderModeCard(
                            title = OnboardingStrings.MODE_VERTICAL,
                            hint = OnboardingStrings.MODE_VERTICAL_HINT,
                            paged = false,
                            selected = readerMode == ReaderMode.VERTICAL,
                            onClick = { onReaderModeSelected(ReaderMode.VERTICAL) },
                            modifier = Modifier.weight(1f),
                        )
                        ReaderModeCard(
                            title = OnboardingStrings.MODE_PAGED,
                            hint = OnboardingStrings.MODE_PAGED_HINT,
                            paged = true,
                            selected = readerMode == ReaderMode.PAGED,
                            onClick = { onReaderModeSelected(ReaderMode.PAGED) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (readerMode == ReaderMode.PAGED) {
                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = OnboardingStrings.DIRECTION_LABEL,
                            style = BaimiaoType.titleSmall,
                            color = colors.ink,
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            BaimiaoChoiceChip(
                                text = OnboardingStrings.DIRECTION_LTR,
                                selected = direction == ReadingDirection.LTR,
                                onClick = { onDirectionSelected(ReadingDirection.LTR) },
                            )
                            BaimiaoChoiceChip(
                                text = OnboardingStrings.DIRECTION_RTL,
                                selected = direction == ReadingDirection.RTL,
                                onClick = { onDirectionSelected(ReadingDirection.RTL) },
                            )
                        }
                    }
                }

                FormSection(title = OnboardingStrings.THEME_SECTION) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        ThemeMode.entries.forEach { mode ->
                            ThemeOptionCard(
                                mode = mode,
                                selected = themeMode == mode,
                                onClick = { onThemeSelected(mode) },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    Spacer(Modifier.height(9.dp))
                    Text(
                        text = OnboardingStrings.THEME_NOTE,
                        style = BaimiaoType.bodySmall,
                        color = colors.inkMuted,
                    )
                }

                ContentDeclaration(modifier = Modifier.padding(top = 26.dp))

                Spacer(Modifier.height(26.dp))
                BaimiaoButton(
                    text = OnboardingStrings.FINISH,
                    onClick = onFinish,
                    enabled = !finishing,
                    minHeight = 48.dp,
                    modifier = Modifier.widthIn(max = 320.dp).fillMaxWidth(),
                )
            }
        }

        Hairline()
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StepRail(active = 1)
            Spacer(Modifier.weight(1f))
            Text(
                text = OnboardingStrings.stepCounter(step = 2, total = 2),
                style = BaimiaoType.labelSmall,
                color = colors.inkMuted,
            )
        }
    }
}

@Composable
private fun FormSection(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = BaimiaoTheme.colors
    Column(modifier.fillMaxWidth().padding(top = 24.dp)) {
        Text(
            text = title,
            style = BaimiaoType.titleMedium,
            color = colors.ink,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(10.dp))
        content()
    }
}

@Composable
private fun RadioMark(selected: Boolean, modifier: Modifier = Modifier) {
    val colors = BaimiaoTheme.colors
    Box(
        modifier = modifier
            .size(18.dp)
            .clip(CircleShape)
            .border(1.5.dp, if (selected) colors.seal else colors.inkFaint, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Box(Modifier.size(9.dp).clip(CircleShape).background(colors.seal))
        }
    }
}

@Composable
private fun ReaderModeCard(
    title: String,
    hint: String,
    paged: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BaimiaoTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(4.dp)
    Row(
        modifier = modifier
            .heightIn(min = 76.dp)
            .clip(shape)
            .background(if (selected) colors.indigoSoft else colors.paperRaised)
            .border(
                width = when {
                    focused -> 2.dp
                    selected -> 1.2.dp
                    else -> 0.8.dp
                },
                color = when {
                    focused -> colors.seal
                    selected -> colors.indigo
                    else -> colors.rule
                },
                shape = shape,
            )
            .selectable(
                selected = selected,
                interactionSource = interaction,
                indication = null,
                role = Role.RadioButton,
                onClick = onClick,
            )
            .semantics(mergeDescendants = true) {
                contentDescription = OnboardingStrings.modeDescription(title, hint, selected)
            }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioMark(selected = selected)
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = BaimiaoType.titleSmall,
                color = colors.ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = hint,
                style = BaimiaoType.bodySmall,
                color = colors.inkMuted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(10.dp))
        ReaderModeGlyph(paged = paged)
    }
}

@Composable
private fun ReaderModeGlyph(paged: Boolean, modifier: Modifier = Modifier) {
    val colors = BaimiaoTheme.colors
    Canvas(modifier.size(width = 44.dp, height = 46.dp)) {
        val w = size.width
        val h = size.height
        if (paged) {
            val pageW = w * 0.40f
            val pageH = h * 0.84f
            val top = (h - pageH) / 2f
            val leftX = w * 0.08f
            val rightX = w - w * 0.08f - pageW
            drawRoundRect(
                color = colors.indigo.copy(alpha = 0.42f),
                topLeft = Offset(leftX, top),
                size = Size(pageW, pageH),
                cornerRadius = CornerRadius(2.dp.toPx()),
            )
            drawRoundRect(
                color = colors.indigo.copy(alpha = 0.68f),
                topLeft = Offset(rightX, top),
                size = Size(pageW, pageH),
                cornerRadius = CornerRadius(2.dp.toPx()),
            )
            drawLine(
                color = colors.seal,
                start = Offset(w * 0.47f, h * 0.5f),
                end = Offset(w * 0.53f, h * 0.5f),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round,
            )
        } else {
            val lineH = h * 0.20f
            val gap = h * 0.10f
            val top = (h - (lineH * 3f + gap * 2f)) / 2f
            val alphas = listOf(0.62f, 0.42f, 0.26f)
            repeat(3) { index ->
                drawRoundRect(
                    color = colors.indigo.copy(alpha = alphas[index]),
                    topLeft = Offset(w * 0.08f, top + index * (lineH + gap)),
                    size = Size(w * 0.84f, lineH),
                    cornerRadius = CornerRadius(2.dp.toPx()),
                )
            }
        }
    }
}

@Composable
private fun ThemeOptionCard(
    mode: ThemeMode,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BaimiaoTheme.colors
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val shape = RoundedCornerShape(4.dp)
    val title = mode.label
    Column(
        modifier = modifier
            .clip(shape)
            .background(colors.paperRaised)
            .border(
                width = when {
                    focused -> 2.dp
                    selected -> 1.2.dp
                    else -> 0.8.dp
                },
                color = when {
                    focused -> colors.seal
                    selected -> colors.indigo
                    else -> colors.rule
                },
                shape = shape,
            )
            .selectable(
                selected = selected,
                interactionSource = interaction,
                indication = null,
                role = Role.RadioButton,
                onClick = onClick,
            )
            .semantics(mergeDescendants = true) {
                contentDescription = OnboardingStrings.selectedDescription(title, selected)
            }
            .padding(8.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .clip(RoundedCornerShape(3.dp))
                .border(0.6.dp, colors.rule, RoundedCornerShape(3.dp)),
        ) {
            Canvas(Modifier.fillMaxSize()) { drawThemePreview(mode) }
            if (selected) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(18.dp)
                        .clip(CircleShape)
                        .background(colors.seal),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Check,
                        contentDescription = null,
                        tint = colors.onIndigo,
                        modifier = Modifier.size(12.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(9.dp))
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                style = BaimiaoType.labelLarge,
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            RadioMark(selected = selected, modifier = Modifier.size(16.dp))
        }
    }
}

@Composable
private fun ContentDeclaration(modifier: Modifier = Modifier) {
    val colors = BaimiaoTheme.colors
    val shape = RoundedCornerShape(4.dp)
    Column(modifier.fillMaxWidth()) {
        Text(
            text = OnboardingStrings.NOTICE_TITLE,
            style = BaimiaoType.titleMedium,
            color = colors.ink,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(8.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(colors.paperRaised)
                .border(0.6.dp, colors.rule, shape)
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                DeclarationBadge(
                    text = OnboardingStrings.editionLabel(),
                    background = colors.indigoSoft,
                    foreground = colors.indigo,
                )
                Spacer(Modifier.width(7.dp))
                DeclarationBadge(
                    text = OnboardingStrings.versionLabel(),
                    background = colors.paper,
                    foreground = colors.inkMuted,
                    borderColor = colors.rule,
                )
                if (AppInfo.isPreview) {
                    Spacer(Modifier.width(7.dp))
                    DeclarationBadge(
                        text = OnboardingStrings.PREVIEW_BADGE,
                        background = colors.sealSoft,
                        foreground = colors.seal,
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = OnboardingStrings.OFFICIAL_NOTICE,
                style = BaimiaoType.bodySmall,
                color = colors.inkMuted,
            )
            if (AppInfo.isPreview) {
                Spacer(Modifier.height(10.dp))
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(3.dp))
                        .background(colors.sealSoft)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Text(
                        text = OnboardingStrings.PREVIEW_NOTICE_TITLE,
                        style = BaimiaoType.labelMedium,
                        color = colors.seal,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = OnboardingStrings.PREVIEW_NOTICE,
                        style = BaimiaoType.bodySmall,
                        color = colors.ink,
                    )
                }
            }
        }
    }
}

@Composable
private fun DeclarationBadge(
    text: String,
    background: Color,
    foreground: Color,
    borderColor: Color? = null,
) {
    val shape = RoundedCornerShape(2.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(background)
            .then(if (borderColor != null) Modifier.border(0.6.dp, borderColor, shape) else Modifier)
            .padding(horizontal = 7.dp, vertical = 3.dp),
    ) {
        Text(
            text = text,
            style = BaimiaoType.labelSmall,
            color = foreground,
            maxLines = 1,
        )
    }
}

@Composable
private fun StepRail(active: Int, modifier: Modifier = Modifier) {
    val colors = BaimiaoTheme.colors
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        repeat(2) { index ->
            val isActive = index == active
            val isDone = index < active
            Box(
                modifier = Modifier
                    .width(if (isActive) 24.dp else 8.dp)
                    .height(3.dp)
                    .clip(RoundedCornerShape(1.5.dp))
                    .background(
                        when {
                            isActive -> colors.seal
                            isDone -> colors.ink
                            else -> colors.rule
                        },
                    ),
            )
        }
    }
}

// ---------------------------------------------------------------------------
// 主题预览小样
// ---------------------------------------------------------------------------

private fun DrawScope.drawThemePreview(mode: ThemeMode) {
    when (mode) {
        ThemeMode.SYSTEM -> {
            drawRect(
                color = BaimiaoLightColors.paper,
                topLeft = Offset.Zero,
                size = Size(size.width / 2f, size.height),
            )
            drawRect(
                color = BaimiaoDarkColors.paper,
                topLeft = Offset(size.width / 2f, 0f),
                size = Size(size.width / 2f, size.height),
            )
            drawMiniPage(
                left = size.width * 0.10f,
                top = size.height * 0.16f,
                width = size.width * 0.33f,
                height = size.height * 0.68f,
                colors = BaimiaoLightColors,
            )
            drawMiniPage(
                left = size.width * 0.57f,
                top = size.height * 0.16f,
                width = size.width * 0.33f,
                height = size.height * 0.68f,
                colors = BaimiaoDarkColors,
            )
        }
        ThemeMode.LIGHT -> {
            drawRect(color = BaimiaoLightColors.paper, topLeft = Offset.Zero, size = size)
            drawMiniPage(
                left = size.width * 0.14f,
                top = size.height * 0.14f,
                width = size.width * 0.72f,
                height = size.height * 0.72f,
                colors = BaimiaoLightColors,
            )
        }
        ThemeMode.DARK -> {
            drawRect(color = BaimiaoDarkColors.paper, topLeft = Offset.Zero, size = size)
            drawMiniPage(
                left = size.width * 0.14f,
                top = size.height * 0.14f,
                width = size.width * 0.72f,
                height = size.height * 0.72f,
                colors = BaimiaoDarkColors,
            )
        }
    }
}

private fun DrawScope.drawMiniPage(
    left: Float,
    top: Float,
    width: Float,
    height: Float,
    colors: BaimiaoColors,
) {
    val corner = CornerRadius(2.dp.toPx())
    drawRoundRect(
        color = colors.paperRaised,
        topLeft = Offset(left, top),
        size = Size(width, height),
        cornerRadius = corner,
    )
    drawRoundRect(
        color = colors.rule,
        topLeft = Offset(left, top),
        size = Size(width, height),
        cornerRadius = corner,
        style = Stroke(width = 0.8.dp.toPx()),
    )
    val pad = width * 0.13f
    val lineHeight = (height * 0.075f).coerceAtLeast(1.4.dp.toPx())
    drawRoundRect(
        color = colors.indigo,
        topLeft = Offset(left + pad, top + height * 0.20f),
        size = Size(width * 0.46f, lineHeight * 1.5f),
        cornerRadius = CornerRadius(1.dp.toPx()),
    )
    drawRoundRect(
        color = colors.inkMuted,
        topLeft = Offset(left + pad, top + height * 0.45f),
        size = Size(width * 0.74f, lineHeight),
        cornerRadius = CornerRadius(1.dp.toPx()),
    )
    drawRoundRect(
        color = colors.inkFaint,
        topLeft = Offset(left + pad, top + height * 0.62f),
        size = Size(width * 0.56f, lineHeight),
        cornerRadius = CornerRadius(1.dp.toPx()),
    )
    drawCircle(
        color = colors.seal,
        radius = (height * 0.07f).coerceAtLeast(1.6.dp.toPx()),
        center = Offset(left + width - pad, top + height * 0.76f),
    )
}
