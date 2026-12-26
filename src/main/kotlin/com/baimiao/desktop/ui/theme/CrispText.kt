package com.baimiao.desktop.ui.theme

import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.FontHinting
import androidx.compose.ui.text.FontRasterizationSettings
import androidx.compose.ui.text.FontSmoothing
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.PlatformParagraphStyle
import androidx.compose.ui.text.TextStyle

/**
 * Desktop text rasterization: grayscale anti-aliasing with integer glyph positioning.
 *
 * Compose 1.8.2's Windows default keeps `subpixelPositioning = true`, which makes small CJK/Latin
 * UI text look soft at 100%/125% scaling. Keeping grayscale AA (instead of SubpixelAntiAlias)
 * avoids color fringing on translucent text. Skiko may normalize hinting on Windows, so the
 * effective win there is disabling fractional glyph positioning.
 */
@OptIn(ExperimentalTextApi::class)
private val BaimiaoParagraphStyle: ParagraphStyle = ParagraphStyle(
    platformStyle = PlatformParagraphStyle(
        fontRasterizationSettings = FontRasterizationSettings(
            smoothing = FontSmoothing.AntiAlias,
            hinting = FontHinting.Full,
            subpixelPositioning = false,
            autoHintingForced = false, // Ignored by Skiko in Compose 1.8.2; kept explicit.
        ),
    ),
)

internal fun TextStyle.crisp(): TextStyle = merge(BaimiaoParagraphStyle)
