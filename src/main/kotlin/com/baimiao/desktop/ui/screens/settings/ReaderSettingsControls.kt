package com.baimiao.desktop.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.baimiao.desktop.data.settings.AppSettings
import com.baimiao.desktop.data.settings.ImageFit
import com.baimiao.desktop.data.settings.ReaderBackground
import com.baimiao.desktop.data.settings.ReaderMode
import com.baimiao.desktop.data.settings.ReaderSettings
import com.baimiao.desktop.data.settings.ReadingDirection
import com.baimiao.desktop.data.settings.normalizeReaderBrightness
import com.baimiao.desktop.ui.components.BaimiaoChoiceChip
import com.baimiao.desktop.ui.theme.BaimiaoTheme
import com.baimiao.desktop.ui.theme.BaimiaoType
import com.baimiao.desktop.ui.theme.ReaderPalette
import kotlin.math.roundToInt

internal object ReaderSettingsStrings {
    const val pageGapTitle = "页面间距"
    const val preloadTitle = "预加载页数"
    const val preloadDesc = "纵向模式预取下一话前 2 张；左右模式按此处页数预加载下一话图片。"
    const val brightnessTitle = "屏幕亮度"
    const val brightnessDesc = "跟随系统时使用系统亮度；拖动滑块设置 0–100% 自定义亮度，修改后立即应用到阅读器并保存。"
    const val followSystem = "跟随系统"
    const val brightnessDragHint = "拖动滑块将切换为自定义亮度"
    const val keepAwakeTitle = "保持屏幕常亮"
    const val keepAwakeDesc = "阅读时阻止屏幕休眠；Windows 使用防休眠 API，失败会静默降级。"
    const val dataSaverTitle = "省流图片"
    const val dataSaverDesc = "在支持的来源上优先加载较小尺寸的图片；仅 MangaDex 生效。"
    const val showPageNumberTitle = "显示页码"
    const val showPageNumberDesc = "在阅读器底部显示当前页码与所在章节。"
    const val chapterPageSizeTitle = "章节每页条数"
    const val pageGapA11y = "页面间距，单位 dp"
    const val brightnessA11y = "屏幕亮度"
    const val chapterPageSizeA11y = "章节每页条数"

    val pageGapOptions = listOf(0 to "无缝", 6 to "窄", 12 to "适中", 20 to "宽")
    val preloadOptions = listOf(0, 1, 2, 3, 4)
    val chapterPageSizeOptions = listOf(5, 7, 10, 15, 20)

    fun pageGapDesc(current: Int) = "各页之间的空隙（0–24 dp）；当前为 $current dp。"
    fun pageGapState(current: Int) = "$current dp"
    fun brightnessCustom(percent: Int) = "自定义 $percent%"
    fun brightnessState(brightness: Float) = readerBrightnessLabel(brightness)
    fun preloadLabel(pages: Int) = if (pages <= 0) "不预加载" else "$pages 页"
    fun chapterPageSizeDesc(current: Int) = "详情页章节列表每页显示的数量（5–20 条）；当前为 $current 条。"
    fun chapterPageSizeLabel(count: Int) = "$count 条"
    fun chapterPageSizeState(count: Int) = "每页 $count 条"
}

internal fun readerBrightnessPercent(brightness: Float): Int =
    (normalizeReaderBrightness(brightness).let { if (it < 0f) 0.5f else it } * 100f).roundToInt().coerceIn(0, 100)

internal fun readerBrightnessLabel(brightness: Float): String {
    val normalized = normalizeReaderBrightness(brightness)
    return if (normalized < 0f) {
        ReaderSettingsStrings.followSystem
    } else {
        ReaderSettingsStrings.brightnessCustom((normalized * 100f).roundToInt().coerceIn(0, 100))
    }
}

/**
 * All reading controls shared by the Settings preview section and the dedicated reader-settings page.
 * Persistence is delegated to [onUpdateReader] / [onChapterPageSizeChange] so both callers stay in sync.
 */
@Composable
internal fun ReaderSettingsControls(
    reader: ReaderSettings,
    chapterPageSize: Int,
    onUpdateReader: ((ReaderSettings) -> ReaderSettings) -> Unit,
    onChapterPageSizeChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = BaimiaoTheme.colors
    val safeChapterPageSize = chapterPageSize.coerceIn(
        AppSettings.MIN_CHAPTER_PAGE_SIZE,
        AppSettings.MAX_CHAPTER_PAGE_SIZE,
    )
    val brightness = normalizeReaderBrightness(reader.brightness)

    Column(modifier.fillMaxWidth()) {
        SettingChoiceBlock(
            title = "阅读方式",
            description = "纵向连续适合条漫与长页；左右翻页适合传统页漫。",
        ) {
            ReaderMode.entries.forEach { mode ->
                BaimiaoChoiceChip(
                    text = mode.label,
                    selected = reader.mode == mode,
                    onClick = { onUpdateReader { it.copy(mode = mode) } },
                )
            }
        }
        SettingChoiceBlock(
            title = "翻页方向",
            description = "仅左右翻页模式生效；纵向连续始终向下滚动。",
        ) {
            ReadingDirection.entries.forEach { direction ->
                BaimiaoChoiceChip(
                    text = direction.label,
                    selected = reader.direction == direction,
                    onClick = { onUpdateReader { it.copy(direction = direction) } },
                )
            }
        }
        SettingChoiceBlock(
            title = "阅读背景",
            description = "仅影响阅读器画布；纸色适合白天，夜色与纯黑适合夜间。",
        ) {
            ReaderBackground.entries.forEach { background ->
                BackgroundChoiceChip(
                    label = background.label,
                    swatch = ReaderPalette.of(background).canvas,
                    selected = reader.background == background,
                    onClick = { onUpdateReader { it.copy(background = background) } },
                )
            }
        }
        SettingChoiceBlock(
            title = "图片适配",
            description = "适配宽度适合条漫，适配高度适合整页阅读；原始尺寸保持图片原样。",
        ) {
            ImageFit.entries.forEach { fit ->
                BaimiaoChoiceChip(
                    text = fit.label,
                    selected = reader.imageFit == fit,
                    onClick = { onUpdateReader { it.copy(imageFit = fit) } },
                )
            }
        }

        // Page gap: continuous 0..24 dp slider plus common quick choices.
        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = ReaderSettingsStrings.pageGapTitle,
                    style = BaimiaoType.bodyLarge,
                    color = colors.ink,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = ReaderSettingsStrings.pageGapState(reader.pageGapDp),
                    style = BaimiaoType.labelMedium,
                    color = colors.inkMuted,
                )
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = ReaderSettingsStrings.pageGapDesc(reader.pageGapDp),
                style = BaimiaoType.bodySmall,
                color = colors.inkMuted,
            )
            Spacer(Modifier.height(6.dp))
            BaimiaoSlider(
                value = reader.pageGapDp.toFloat(),
                onValueChange = { raw ->
                    val next = raw.roundToInt().coerceIn(0, 24)
                    onUpdateReader { it.copy(pageGapDp = next) }
                },
                valueRange = 0f..24f,
                steps = 23,
                contentDescription = ReaderSettingsStrings.pageGapA11y,
                stateDescription = ReaderSettingsStrings.pageGapState(reader.pageGapDp),
            )
            Spacer(Modifier.height(4.dp))
            WrapRow(spacing = 8.dp) {
                ReaderSettingsStrings.pageGapOptions.forEach { (value, label) ->
                    BaimiaoChoiceChip(
                        text = "$label $value",
                        selected = reader.pageGapDp == value,
                        onClick = { onUpdateReader { it.copy(pageGapDp = value) } },
                    )
                }
            }
        }

        SettingChoiceBlock(
            title = ReaderSettingsStrings.preloadTitle,
            description = ReaderSettingsStrings.preloadDesc,
        ) {
            ReaderSettingsStrings.preloadOptions.forEach { count ->
                BaimiaoChoiceChip(
                    text = ReaderSettingsStrings.preloadLabel(count),
                    selected = reader.preloadPages == count,
                    onClick = { onUpdateReader { it.copy(preloadPages = count) } },
                )
            }
        }

        // Brightness: follow system (-1f) or custom 0..1.
        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = ReaderSettingsStrings.brightnessTitle,
                    style = BaimiaoType.bodyLarge,
                    color = colors.ink,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = readerBrightnessLabel(brightness),
                    style = BaimiaoType.labelMedium,
                    color = if (brightness < 0f) colors.inkMuted else colors.indigo,
                )
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = ReaderSettingsStrings.brightnessDesc,
                style = BaimiaoType.bodySmall,
                color = colors.inkMuted,
            )
            Spacer(Modifier.height(8.dp))
            WrapRow(spacing = 8.dp) {
                BaimiaoChoiceChip(
                    text = ReaderSettingsStrings.followSystem,
                    selected = brightness < 0f,
                    onClick = { onUpdateReader { it.copy(brightness = -1f) } },
                )
            }
            Spacer(Modifier.height(6.dp))
            BaimiaoSlider(
                value = if (brightness < 0f) 0.5f else brightness.coerceIn(0f, 1f),
                onValueChange = { raw ->
                    val percent = (raw.coerceIn(0f, 1f) * 100f).roundToInt().coerceIn(0, 100)
                    onUpdateReader { it.copy(brightness = normalizeReaderBrightness(percent / 100f)) }
                },
                valueRange = 0f..1f,
                steps = 99,
                contentDescription = ReaderSettingsStrings.brightnessA11y,
                stateDescription = ReaderSettingsStrings.brightnessState(brightness),
            )
            Spacer(Modifier.height(2.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("0%", style = BaimiaoType.labelSmall, color = colors.inkFaint)
                Text(
                    text = if (brightness < 0f) {
                        ReaderSettingsStrings.brightnessDragHint
                    } else {
                        ReaderSettingsStrings.brightnessCustom(readerBrightnessPercent(brightness))
                    },
                    style = BaimiaoType.labelSmall,
                    color = colors.inkFaint,
                )
                Text("100%", style = BaimiaoType.labelSmall, color = colors.inkFaint)
            }
        }

        SettingSwitchRow(
            title = ReaderSettingsStrings.keepAwakeTitle,
            description = ReaderSettingsStrings.keepAwakeDesc,
            checked = reader.keepAwake,
            onCheckedChange = { value -> onUpdateReader { it.copy(keepAwake = value) } },
        )
        SettingSwitchRow(
            title = ReaderSettingsStrings.dataSaverTitle,
            description = ReaderSettingsStrings.dataSaverDesc,
            checked = reader.dataSaver,
            onCheckedChange = { value -> onUpdateReader { it.copy(dataSaver = value) } },
        )
        SettingSwitchRow(
            title = ReaderSettingsStrings.showPageNumberTitle,
            description = ReaderSettingsStrings.showPageNumberDesc,
            checked = reader.showPageNumber,
            onCheckedChange = { value -> onUpdateReader { it.copy(showPageNumber = value) } },
        )

        // Chapter list page size (detail screen): 5..20 per page, default 7.
        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = ReaderSettingsStrings.chapterPageSizeTitle,
                    style = BaimiaoType.bodyLarge,
                    color = colors.ink,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = ReaderSettingsStrings.chapterPageSizeLabel(safeChapterPageSize),
                    style = BaimiaoType.labelMedium,
                    color = colors.inkMuted,
                )
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = ReaderSettingsStrings.chapterPageSizeDesc(safeChapterPageSize),
                style = BaimiaoType.bodySmall,
                color = colors.inkMuted,
            )
            Spacer(Modifier.height(6.dp))
            BaimiaoSlider(
                value = safeChapterPageSize.toFloat(),
                onValueChange = { raw ->
                    val next = raw.roundToInt().coerceIn(
                        AppSettings.MIN_CHAPTER_PAGE_SIZE,
                        AppSettings.MAX_CHAPTER_PAGE_SIZE,
                    )
                    if (next != safeChapterPageSize) onChapterPageSizeChange(next)
                },
                valueRange = AppSettings.MIN_CHAPTER_PAGE_SIZE.toFloat()..AppSettings.MAX_CHAPTER_PAGE_SIZE.toFloat(),
                steps = AppSettings.MAX_CHAPTER_PAGE_SIZE - AppSettings.MIN_CHAPTER_PAGE_SIZE - 1,
                contentDescription = ReaderSettingsStrings.chapterPageSizeA11y,
                stateDescription = ReaderSettingsStrings.chapterPageSizeState(safeChapterPageSize),
            )
            Spacer(Modifier.height(4.dp))
            WrapRow(spacing = 8.dp) {
                ReaderSettingsStrings.chapterPageSizeOptions.forEach { count ->
                    BaimiaoChoiceChip(
                        text = ReaderSettingsStrings.chapterPageSizeLabel(count),
                        selected = safeChapterPageSize == count,
                        onClick = { onChapterPageSizeChange(count) },
                    )
                }
            }
        }
    }
}
