package com.philippgitpush.kawa.ui

import androidx.compose.ui.graphics.Color

private val WHITESPACE_PATTERN = Regex("\\s+")

/** Deterministic tag palette shared by categories, genres and provider tags. */
internal val TagColors = listOf(
    Color(0xFF2563EB), // blue
    Color(0xFF7C3AED), // violet
    Color(0xFFDB2777), // pink
    Color(0xFFDC2626), // red
    Color(0xFFEA580C), // orange
    Color(0xFFB45309), // amber
    Color(0xFF15803D), // green
    Color(0xFF0F766E), // teal
    Color(0xFF0369A1), // sky
    Color(0xFF4338CA), // indigo
    Color(0xFF9333EA), // purple
    Color(0xFFBE123C), // rose
    Color(0xFF0E7490), // cyan
    Color(0xFF4D7C0F), // lime
)

private val TagColorCache = java.util.concurrent.ConcurrentHashMap<String, Color>()

/** Deterministic colour from the tag name, identical across every screen. */
internal fun tagColor(name: String): Color = TagColorCache.getOrPut(name) {
    val key = name.trim().lowercase().replace(WHITESPACE_PATTERN, " ")
    var hash = 0
    for (ch in key) hash = hash * 31 + ch.code
    TagColors[(hash and 0x7fffffff) % TagColors.size]
}
