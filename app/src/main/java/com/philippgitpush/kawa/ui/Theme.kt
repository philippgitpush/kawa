package com.philippgitpush.kawa.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp
import com.philippgitpush.kawa.R

/** Semantic colors for the deep-sea screening room theme. */
@Immutable
data class KawaColors(
    /** Window / navigation rail base: the darkest layer. */
    val window: Color,
    /** Content area background: solid, a touch lighter blue than the navigation rail. */
    val background: Color,
    /** Cards, inputs and settings rows at rest. */
    val surface: Color,
    /** Raised controls (secondary buttons, selected tabs, toggles off). */
    val surfaceRaised: Color,
    /** Focused cards/rows and highlighted controls. */
    val surfaceFocused: Color,
    /** Subtle dividers and card outlines. */
    val outline: Color,
    /** Stronger outlines for inputs and panels. */
    val outlineStrong: Color,
    val text: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val accent: Color,
    val accentBright: Color,
    val accentDim: Color,
    val onAccent: Color,
    val focusRing: Color,
    val positive: Color,
    val negative: Color,
    val onNegative: Color,
    val track: Color,
    val imageShade: Color,
)

internal val KawaDarkColors = KawaColors(
    window = Color(0xFF04101A),
    background = Color(0xFF081C2A),
    surface = Color(0xFF0E202C),
    surfaceRaised = Color(0xFF16303F),
    surfaceFocused = Color(0xFF1E3F53),
    outline = Color(0x14FFFFFF),
    outlineStrong = Color(0x2EFFFFFF),
    text = Color(0xFFF2F8FC),
    textSecondary = Color(0xFFA6BECA),
    textMuted = Color(0xFF7390A0),
    accent = Color(0xFF2E9FE0),
    accentBright = Color(0xFF57B8F2),
    accentDim = Color(0xFF1B4F70),
    onAccent = Color(0xFFFFFFFF),
    focusRing = Color(0xFFFFFFFF),
    positive = Color(0xFF4CC38A),
    negative = Color(0xFFEF5B5B),
    onNegative = Color(0xFFFFFFFF),
    track = Color(0x33FFFFFF),
    imageShade = Color(0x80000000),
)

val LocalKawaColors = staticCompositionLocalOf { KawaDarkColors }

/** Access point for the app's semantic theme colors. */
object KawaTheme {
    val colors: KawaColors
        @Composable
        @ReadOnlyComposable
        get() = LocalKawaColors.current
}

/** Compatibility aliases mapping the old palette names onto the theme tokens. */
object Palette {
    val Deep = KawaDarkColors.window
    val Bg = KawaDarkColors.background
    val Card = KawaDarkColors.surface
    val Raised = KawaDarkColors.surfaceRaised
    val RaisedHigh = KawaDarkColors.surfaceFocused
    val Hairline = KawaDarkColors.outline
    val HairlineStrong = KawaDarkColors.outlineStrong
    val Text = KawaDarkColors.text
    val Secondary = KawaDarkColors.textSecondary
    val Muted = KawaDarkColors.textMuted
    val Accent = KawaDarkColors.accent
    val AccentHigh = KawaDarkColors.accentBright
    val Negative = KawaDarkColors.negative
    val Positive = KawaDarkColors.positive
    val Track = KawaDarkColors.track
    val ImageShade = KawaDarkColors.imageShade
    val FocusRing = KawaDarkColors.focusRing
}

private val KawaColorScheme = darkColorScheme(
    primary = KawaDarkColors.accent,
    onPrimary = KawaDarkColors.onAccent,
    primaryContainer = KawaDarkColors.accentDim,
    onPrimaryContainer = KawaDarkColors.text,
    inversePrimary = KawaDarkColors.accentBright,
    secondary = KawaDarkColors.textSecondary,
    onSecondary = KawaDarkColors.window,
    secondaryContainer = KawaDarkColors.surfaceRaised,
    onSecondaryContainer = KawaDarkColors.text,
    tertiary = KawaDarkColors.accentBright,
    onTertiary = KawaDarkColors.window,
    tertiaryContainer = KawaDarkColors.accentDim,
    onTertiaryContainer = KawaDarkColors.text,
    background = KawaDarkColors.background,
    onBackground = KawaDarkColors.text,
    surface = KawaDarkColors.surface,
    onSurface = KawaDarkColors.text,
    surfaceVariant = KawaDarkColors.surfaceRaised,
    onSurfaceVariant = KawaDarkColors.textSecondary,
    surfaceTint = KawaDarkColors.accentBright,
    inverseSurface = KawaDarkColors.text,
    inverseOnSurface = KawaDarkColors.window,
    error = KawaDarkColors.negative,
    onError = KawaDarkColors.onNegative,
    errorContainer = Color(0xFF5A1E23),
    onErrorContainer = Color(0xFFFFDAD6),
    outline = Color(0xFF395A6E),
    outlineVariant = KawaDarkColors.outlineStrong,
    scrim = KawaDarkColors.window,
    surfaceBright = KawaDarkColors.surfaceFocused,
    surfaceDim = KawaDarkColors.background,
    surfaceContainerLowest = KawaDarkColors.window,
    surfaceContainerLow = KawaDarkColors.background,
    surfaceContainer = KawaDarkColors.surface,
    surfaceContainerHigh = KawaDarkColors.surfaceRaised,
    surfaceContainerHighest = KawaDarkColors.surfaceFocused,
)

private val KawaTextSelectionColors = TextSelectionColors(
    handleColor = KawaDarkColors.accentBright,
    backgroundColor = KawaDarkColors.accent.copy(alpha = 0.38f),
)

/** Shared fullscreen background wrapper: flat content surface color, no gradient. */
@Composable
fun KawaBackground(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().background(KawaTheme.colors.background)) {
        content()
    }
}

val PlexSans = FontFamily(
    Font(R.font.ibm_plex_sans_regular, FontWeight.Normal),
    Font(R.font.ibm_plex_sans_medium, FontWeight.Medium),
    Font(R.font.ibm_plex_sans_semibold, FontWeight.SemiBold),
)

val KawaTypography = Typography(
    headlineLarge = TextStyle(
        fontFamily = PlexSans,
        fontWeight = FontWeight.SemiBold,
        fontSize = 38.sp,
        lineHeight = 44.sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = PlexSans,
        fontWeight = FontWeight.SemiBold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
    ),
    headlineSmall = TextStyle(
        fontFamily = PlexSans,
        fontWeight = FontWeight.SemiBold,
        fontSize = 23.sp,
        lineHeight = 29.sp,
    ),
    titleLarge = TextStyle(
        fontFamily = PlexSans,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = PlexSans,
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        lineHeight = 22.sp,
    ),
    titleSmall = TextStyle(
        fontFamily = PlexSans,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = PlexSans,
        fontWeight = FontWeight.Normal,
        fontSize = 16.sp,
        lineHeight = 24.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = PlexSans,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 21.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = PlexSans,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = PlexSans,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = PlexSans,
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = PlexSans,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
)

/** Global UI scale on top of the device density; slightly denser like a lower DPI. */
const val KawaUiScale = 0.85f

/** Applies [KawaUiScale] to the current density. Needed at dialog roots as they own their density. */
@Composable
fun ProvideKawaDensity(content: @Composable () -> Unit) {
    val base = LocalDensity.current
    val scaled = remember(base) {
        Density(density = base.density * KawaUiScale, fontScale = base.fontScale)
    }
    CompositionLocalProvider(LocalDensity provides scaled) {
        content()
    }
}

@Composable
fun KawaTheme(content: @Composable () -> Unit) {
    ProvideKawaDensity {
        CompositionLocalProvider(
            LocalKawaColors provides KawaDarkColors,
            LocalTextSelectionColors provides KawaTextSelectionColors,
        ) {
            MaterialTheme(
                colorScheme = KawaColorScheme,
                typography = KawaTypography,
                content = content,
            )
        }
    }
}
