package com.philippgitpush.kawa.ui

import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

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
