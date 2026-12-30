package com.philippgitpush.kawa.ui

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/** Selected backdrop styles for profile icons: two-tone blue/teal-family gradients. */
data class ProfileBackdrop(val colors: List<Color>)

private fun hsvColor(hue: Float, saturation: Float, value: Float): Color {
    val argb = android.graphics.Color.HSVToColor(
        floatArrayOf(hue.mod(360f), saturation.coerceIn(0f, 1f), value.coerceIn(0f, 1f))
    )
    return Color(argb)
}

private fun backdropOf(top: Color): ProfileBackdrop = ProfileBackdrop(
    listOf(
        top,
        Color(top.red * 0.80f, top.green * 0.80f, top.blue * 0.80f, top.alpha),
    )
)

/** Six light-to-dark shades per hue, laid out like a console-style colour picker. */
private val ColorShades: List<Pair<Float, Float>> = listOf(
    0.30f to 0.97f,
    0.50f to 0.94f,
    0.70f to 0.89f,
    0.85f to 0.80f,
    0.88f to 0.63f,
    0.80f to 0.45f,
)

private val ColorHues: List<Float> = listOf(
    172f, // teal
    198f, // sky
    220f, // blue
    248f, // indigo
    278f, // violet
    310f, // magenta
    338f, // rose
    5f,   // red
    35f,  // amber
    150f, // green
)

private val NeutralRows: List<List<Color>> = listOf(
    listOf(
        Color(0xFFF7F9FB), Color(0xFFD8DEE4), Color(0xFFADB6BE),
        Color(0xFF7D8791), Color(0xFF4E565E), Color(0xFF1B1F23),
    ),
    listOf(
        Color(0xFFE8EEF5), Color(0xFFC1CFDD), Color(0xFF92A6BA),
        Color(0xFF5E7590), Color(0xFF344A63), Color(0xFF14243A),
    ),
)

val ProfileBackdrops: List<ProfileBackdrop> = buildList {
    ColorHues.forEach { hue ->
        ColorShades.forEach { (saturation, value) ->
            add(backdropOf(hsvColor(hue, saturation, value)))
        }
    }
    NeutralRows.forEach { row -> row.forEach { add(backdropOf(it)) } }
}

private val ProfileBackdropBrushes: List<Brush> = ProfileBackdrops.map { Brush.linearGradient(it.colors) }

/** Shared per-backdrop gradient brush so avatar tiles do not allocate a new Brush per composition. */
internal fun profileBackdropBrush(index: Int): Brush =
    ProfileBackdropBrushes[index.mod(ProfileBackdropBrushes.size)]
