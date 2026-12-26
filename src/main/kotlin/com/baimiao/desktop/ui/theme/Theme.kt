package com.baimiao.desktop.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.baimiao.desktop.data.settings.ReaderBackground

/** Baimiao Serif is a single normal-weight subset (SIL OFL 1.1); never synthesize bold on it. */
val BaimiaoSerif: FontFamily = FontFamily(
    Font(resource = "fonts/baimiao_serif.otf", weight = FontWeight.Normal, style = FontStyle.Normal),
)
val BaimiaoSans: FontFamily = FontFamily.SansSerif

@Immutable
data class BaimiaoColors(
    val paper: Color,
    val paperRaised: Color,
    val ink: Color,
    val inkMuted: Color,
    val inkFaint: Color,
    val rule: Color,
    val indigo: Color,
    val indigoSoft: Color,
    val onIndigo: Color,
    val seal: Color,
    val sealSoft: Color,
    val night: Color,
    val onNight: Color,
    val scrim: Color,
    val success: Color,
    val isDark: Boolean,
) {
    /** Soft warm-paper surface for hovered desktop controls. */
    val hoverSurface: Color
        get() = if (isDark) Color(0xFF222621) else Color(0xFFE9E7DE)

    /** Slightly deeper surface while a control is pressed. */
    val pressedSurface: Color
        get() = if (isDark) Color(0xFF2B302B) else Color(0xFFDFDDD2)

    /** Border tint that separates hovered neutral controls from the page. */
    val hoverBorder: Color
        get() = inkMuted.copy(alpha = if (isDark) 0.55f else 0.45f)
}

val BaimiaoLightColors = BaimiaoColors(
    paper = Color(0xFFF2F1EA),
    paperRaised = Color(0xFFFBFAF5),
    ink = Color(0xFF171816),
    inkMuted = Color(0xFF555750),
    inkFaint = Color(0xFF686A63),
    rule = Color(0xFFDAD9D0),
    indigo = Color(0xFF263A57),
    indigoSoft = Color(0xFFDCE3EA),
    onIndigo = Color(0xFFF6F2E8),
    seal = Color(0xFFA8342A),
    sealSoft = Color(0xFFF0DDD8),
    night = Color(0xFF0D0E0D),
    onNight = Color(0xFFEAE7DD),
    scrim = Color(0xFF11120F),
    success = Color(0xFF3C6B57),
    isDark = false,
)

val BaimiaoDarkColors = BaimiaoColors(
    paper = Color(0xFF0F1110),
    paperRaised = Color(0xFF181B18),
    ink = Color(0xFFEFEBE2),
    inkMuted = Color(0xFFB7B4AA),
    inkFaint = Color(0xFF9A9C93),
    rule = Color(0xFF2C2F2B),
    indigo = Color(0xFFAFC2D8),
    indigoSoft = Color(0xFF1E2B3A),
    onIndigo = Color(0xFF101822),
    seal = Color(0xFFE4765D),
    sealSoft = Color(0xFF3A201C),
    night = Color(0xFF090A09),
    onNight = Color(0xFFEDE9DF),
    scrim = Color(0xFF000000),
    success = Color(0xFF8BB8A1),
    isDark = true,
)

val LocalBaimiaoColors = staticCompositionLocalOf { BaimiaoLightColors }

object BaimiaoTheme {
    val colors: BaimiaoColors
        @Composable
        @ReadOnlyComposable
        get() = LocalBaimiaoColors.current

    val spacing = BaimiaoSpacing()
}

@Immutable
data class BaimiaoSpacing(
    val page: Int = 20,
    val pageLarge: Int = 28,
    val sectionGap: Int = 32,
    val rowGap: Int = 16,
    val tight: Int = 8,
    val bottomBar: Int = 64,
)

data class ReaderPalette(
    val canvas: Color,
    val ink: Color,
    val sheet: Color,
    val accent: Color,
    val isLight: Boolean,
    val scrim: Color = Color(0xCC000000),
) {
    companion object {
        fun of(background: ReaderBackground): ReaderPalette = when (background) {
            ReaderBackground.PAPER -> ReaderPalette(
                canvas = Color(0xFFF2F1EA),
                ink = Color(0xFF171816),
                sheet = Color(0xFFFBFAF5),
                accent = Color(0xFFA8342A),
                isLight = true,
            )
            ReaderBackground.NIGHT -> ReaderPalette(
                canvas = Color(0xFF0D0E0D),
                ink = Color(0xFFEDE9DF),
                sheet = Color(0xFF161816),
                accent = Color(0xFFEF775F),
                isLight = false,
            )
            ReaderBackground.BLACK -> ReaderPalette(
                canvas = Color(0xFF000000),
                ink = Color(0xFFEDE9DF),
                sheet = Color(0xFF121311),
                accent = Color(0xFFEF775F),
                isLight = false,
            )
        }
    }
}

object BaimiaoType {
    val displayLarge = TextStyle(fontFamily = BaimiaoSerif, fontWeight = FontWeight.Normal, fontSize = 42.sp, lineHeight = 52.sp, letterSpacing = (-0.6).sp).crisp()
    val displayMedium = TextStyle(fontFamily = BaimiaoSerif, fontWeight = FontWeight.Normal, fontSize = 34.sp, lineHeight = 43.sp, letterSpacing = (-0.4).sp).crisp()
    val displaySmall = TextStyle(fontFamily = BaimiaoSerif, fontWeight = FontWeight.Normal, fontSize = 28.sp, lineHeight = 37.sp, letterSpacing = (-0.2).sp).crisp()
    val headlineLarge = TextStyle(fontFamily = BaimiaoSerif, fontWeight = FontWeight.Normal, fontSize = 25.sp, lineHeight = 34.sp).crisp()
    val headlineMedium = TextStyle(fontFamily = BaimiaoSerif, fontWeight = FontWeight.Normal, fontSize = 22.sp, lineHeight = 30.sp).crisp()
    val headlineSmall = TextStyle(fontFamily = BaimiaoSerif, fontWeight = FontWeight.Normal, fontSize = 20.sp, lineHeight = 28.sp).crisp()
    val titleLarge = TextStyle(fontFamily = BaimiaoSans, fontWeight = FontWeight.SemiBold, fontSize = 18.sp, lineHeight = 25.sp).crisp()
    val titleMedium = TextStyle(fontFamily = BaimiaoSans, fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 23.sp).crisp()
    val titleSmall = TextStyle(fontFamily = BaimiaoSans, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp).crisp()
    val bodyLarge = TextStyle(fontFamily = BaimiaoSans, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 24.sp).crisp()
    val bodyMedium = TextStyle(fontFamily = BaimiaoSans, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 22.sp).crisp()
    val bodySmall = TextStyle(fontFamily = BaimiaoSans, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 20.sp).crisp()
    val labelLarge = TextStyle(fontFamily = BaimiaoSans, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp).crisp()
    val labelMedium = TextStyle(fontFamily = BaimiaoSans, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp).crisp()
    val labelSmall = TextStyle(fontFamily = BaimiaoSans, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 17.sp, letterSpacing = 0.2.sp).crisp()
}

private val BaimiaoShapes = Shapes(
    extraSmall = RoundedCornerShape(2.dp),
    small = RoundedCornerShape(4.dp),
    medium = RoundedCornerShape(8.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

private val BaimiaoTypography = Typography(
    displayLarge = BaimiaoType.displayLarge,
    displayMedium = BaimiaoType.displayMedium,
    displaySmall = BaimiaoType.displaySmall,
    headlineLarge = BaimiaoType.headlineLarge,
    headlineMedium = BaimiaoType.headlineMedium,
    headlineSmall = BaimiaoType.headlineSmall,
    titleLarge = BaimiaoType.titleLarge,
    titleMedium = BaimiaoType.titleMedium,
    titleSmall = BaimiaoType.titleSmall,
    bodyLarge = BaimiaoType.bodyLarge,
    bodyMedium = BaimiaoType.bodyMedium,
    bodySmall = BaimiaoType.bodySmall,
    labelLarge = BaimiaoType.labelLarge,
    labelMedium = BaimiaoType.labelMedium,
    labelSmall = BaimiaoType.labelSmall,
)

@Composable
fun BaimiaoTheme(
    themeMode: com.baimiao.desktop.data.settings.ThemeMode,
    content: @Composable () -> Unit,
) {
    val dark = when (themeMode) {
        com.baimiao.desktop.data.settings.ThemeMode.SYSTEM -> isSystemInDarkTheme()
        com.baimiao.desktop.data.settings.ThemeMode.LIGHT -> false
        com.baimiao.desktop.data.settings.ThemeMode.DARK -> true
    }
    val colors = if (dark) BaimiaoDarkColors else BaimiaoLightColors
    val scheme = if (dark) {
        darkColorScheme(
            primary = colors.indigo,
            onPrimary = colors.onIndigo,
            secondary = colors.seal,
            onSecondary = colors.onIndigo,
            tertiary = colors.success,
            onTertiary = colors.onIndigo,
            background = colors.paper,
            onBackground = colors.ink,
            surface = colors.paper,
            onSurface = colors.ink,
            surfaceVariant = colors.paperRaised,
            onSurfaceVariant = colors.inkMuted,
            outline = colors.rule,
            outlineVariant = colors.rule,
            error = colors.seal,
            onError = colors.onIndigo,
            inverseSurface = colors.paperRaised,
            inverseOnSurface = colors.ink,
            inversePrimary = colors.indigo,
            scrim = colors.scrim,
        )
    } else {
        lightColorScheme(
            primary = colors.indigo,
            onPrimary = colors.onIndigo,
            secondary = colors.seal,
            onSecondary = colors.onIndigo,
            tertiary = colors.success,
            onTertiary = colors.onIndigo,
            background = colors.paper,
            onBackground = colors.ink,
            surface = colors.paper,
            onSurface = colors.ink,
            surfaceVariant = colors.paperRaised,
            onSurfaceVariant = colors.inkMuted,
            outline = colors.rule,
            outlineVariant = colors.rule,
            error = colors.seal,
            onError = colors.onIndigo,
            inverseSurface = colors.paperRaised,
            inverseOnSurface = colors.ink,
            inversePrimary = colors.indigo,
            scrim = colors.scrim,
        )
    }
    CompositionLocalProvider(LocalBaimiaoColors provides colors) {
        MaterialTheme(
            colorScheme = scheme,
            typography = BaimiaoTypography,
            shapes = BaimiaoShapes,
            content = content,
        )
    }
}
