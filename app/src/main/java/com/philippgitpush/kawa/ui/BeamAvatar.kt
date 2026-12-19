package com.philippgitpush.kawa.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import kotlin.math.abs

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

/**
 * Wrapper colours fed into the Boring Avatars "beam" variant. Chosen to sit nicely next to the
 * app's deep-navy / teal / sky-blue palette.
 */
private val BeamColors: List<Color> = listOf(
    Color(0xFF57B8F2), // sky
    Color(0xFF2E9FE0), // accent blue
    Color(0xFF6FE0D0), // aqua
    Color(0xFF8FE3B0), // mint
    Color(0xFFF2C66D), // warm gold
    Color(0xFFF29A6B), // coral
    Color(0xFFE88BB5), // rose
    Color(0xFFB2A4F5), // lavender
    Color(0xFFA6BECA), // pale slate
    Color(0xFFF2F8FC), // ice white
)

private const val BEAM_SIZE = 36f

private val BeamMouthStroke = Stroke(width = 1f, cap = StrokeCap.Round, join = StrokeJoin.Round)

private data class BeamData(
    val wrapperColor: Color,
    val faceColor: Color,
    val wrapperTranslateX: Float,
    val wrapperTranslateY: Float,
    val wrapperRotate: Float,
    val wrapperScale: Float,
    val isMouthOpen: Boolean,
    val isCircle: Boolean,
    val eyeSpread: Float,
    val mouthSpread: Float,
    val faceRotate: Float,
    val faceTranslateX: Float,
    val faceTranslateY: Float,
)

private fun jsHashCode(name: String): Long {
    var hash = 0
    for (ch in name) {
        hash = ((hash shl 5) - hash) + ch.code
    }
    return abs(hash.toLong())
}

private fun getDigit(number: Long, ntn: Int): Int {
    var power = 1L
    repeat(ntn) { power *= 10L }
    return ((number / power) % 10L).toInt()
}

private fun getBoolean(number: Long, ntn: Int): Boolean = getDigit(number, ntn) % 2 == 0

private fun getUnit(number: Long, range: Int, index: Int? = null): Float {
    val value = (number % range).toFloat()
    return if (index != null && getDigit(number, index) % 2 == 0) -value else value
}

private fun contrastColor(color: Color): Color {
    val r = (color.red * 255f).toInt()
    val g = (color.green * 255f).toInt()
    val b = (color.blue * 255f).toInt()
    val yiq = (r * 299 + g * 587 + b * 114) / 1000f
    return if (yiq >= 128f) Color(0xFF04101A) else Color(0xFFF8FCFF)
}

private fun beamData(name: String, colors: List<Color>): BeamData {
    val num = jsHashCode(name)
    val range = colors.size
    val wrapperColor = colors[(num % range).toInt()]
    val preTranslateX = getUnit(num, 10, 1)
    val wrapperTranslateX = if (preTranslateX < 5f) preTranslateX + BEAM_SIZE / 9f else preTranslateX
    val preTranslateY = getUnit(num, 10, 2)
    val wrapperTranslateY = if (preTranslateY < 5f) preTranslateY + BEAM_SIZE / 9f else preTranslateY
    val wrapperScale = 1f + getUnit(num, (BEAM_SIZE / 12f).toInt()) / 10f
    return BeamData(
        wrapperColor = wrapperColor,
        faceColor = contrastColor(wrapperColor),
        wrapperTranslateX = wrapperTranslateX,
        wrapperTranslateY = wrapperTranslateY,
        wrapperRotate = getUnit(num, 360),
        wrapperScale = wrapperScale,
        isMouthOpen = getBoolean(num, 2),
        isCircle = getBoolean(num, 1),
        eyeSpread = getUnit(num, 5),
        mouthSpread = getUnit(num, 3),
        faceRotate = getUnit(num, 10, 3),
        faceTranslateX = if (wrapperTranslateX > BEAM_SIZE / 6f) wrapperTranslateX / 2f else getUnit(num, 8, 1),
        faceTranslateY = if (wrapperTranslateY > BEAM_SIZE / 6f) wrapperTranslateY / 2f else getUnit(num, 7, 2),
    )
}

/**
 * Local Compose port of the Boring Avatars "beam" variant (MIT). Draws only the face/wrapper;
 * the caller provides the profile backdrop.
 */
@Composable
fun BeamAvatar(seed: String, modifier: Modifier = Modifier) {
    val data = remember(seed) { beamData(seed.ifBlank { "kawa" }, BeamColors) }
    val mouthPath = remember(data) {
        val mouthY = 19f + data.mouthSpread
        Path().apply {
            if (data.isMouthOpen) {
                moveTo(15f, mouthY)
                cubicTo(17f, mouthY + 1f, 19f, mouthY + 1f, 21f, mouthY)
            } else {
                moveTo(13f, mouthY)
                arcTo(
                    rect = Rect(13f, mouthY - 3.75f, 23f, mouthY + 3.75f),
                    startAngleDegrees = 180f,
                    sweepAngleDegrees = -180f,
                    forceMoveTo = false,
                )
                close()
            }
        }
    }
    val draw: DrawScope.() -> Unit = remember(data) {
        {
            val side = minOf(size.width, size.height)
            if (side > 0f) {
                val unit = side / BEAM_SIZE
                val offset = Offset((size.width - side) / 2f, (size.height - side) / 2f)

                withTransform({
                    translate(offset.x, offset.y)
                    translate(data.wrapperTranslateX * unit, data.wrapperTranslateY * unit)
                    rotate(data.wrapperRotate, pivot = Offset(18f * unit, 18f * unit))
                    scale(data.wrapperScale, data.wrapperScale, pivot = Offset.Zero)
                    scale(unit, unit, pivot = Offset.Zero)
                }) {
                    drawRoundRect(
                        color = data.wrapperColor,
                        topLeft = Offset.Zero,
                        size = Size(BEAM_SIZE, BEAM_SIZE),
                        cornerRadius = CornerRadius(if (data.isCircle) BEAM_SIZE else BEAM_SIZE / 6f),
                    )
                }

                withTransform({
                    translate(offset.x, offset.y)
                    translate(data.faceTranslateX * unit, data.faceTranslateY * unit)
                    rotate(data.faceRotate, pivot = Offset(18f * unit, 18f * unit))
                    scale(unit, unit, pivot = Offset.Zero)
                }) {
                    if (data.isMouthOpen) {
                        drawPath(
                            path = mouthPath,
                            color = data.faceColor,
                            style = BeamMouthStroke,
                        )
                    } else {
                        drawPath(path = mouthPath, color = data.faceColor)
                    }
                    val eyeSize = Size(1.5f, 2f)
                    val eyeRadius = CornerRadius(1f)
                    drawRoundRect(
                        color = data.faceColor,
                        topLeft = Offset(14f - data.eyeSpread, 14f),
                        size = eyeSize,
                        cornerRadius = eyeRadius,
                    )
                    drawRoundRect(
                        color = data.faceColor,
                        topLeft = Offset(20f + data.eyeSpread, 14f),
                        size = eyeSize,
                        cornerRadius = eyeRadius,
                    )
                }
            }
        }
    }
    Canvas(modifier = modifier, onDraw = draw)
}
