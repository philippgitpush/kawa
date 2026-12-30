package com.philippgitpush.kawa.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density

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
