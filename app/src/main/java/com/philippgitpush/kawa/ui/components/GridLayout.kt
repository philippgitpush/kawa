package com.philippgitpush.kawa.ui

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.philippgitpush.kawa.data.CoverFormat
import com.philippgitpush.kawa.data.Sources

internal const val MinGridColumns = 6
internal val GridMinCardWidth = 128.dp
internal val LandscapeGridMinCardWidth = 220.dp

internal fun isLandscapeCover(sourceId: String?): Boolean =
    Sources.capabilities(sourceId).coverFormat == CoverFormat.LANDSCAPE

internal fun coverCardHeight(width: Dp, landscape: Boolean): Dp =
    if (landscape) width * 9f / 16f else width * 1.5f

internal fun coverGridMinCardWidth(landscape: Boolean): Dp =
    if (landscape) LandscapeGridMinCardWidth else GridMinCardWidth

internal fun responsiveGridColumns(
    availableWidth: Dp,
    spacing: Dp,
    minCardWidth: Dp = GridMinCardWidth,
    minColumns: Int = MinGridColumns,
): Int {
    if (availableWidth <= 0.dp) return minColumns
    val slot = (minCardWidth + spacing).value
    if (slot <= 0f) return minColumns
    return ((availableWidth + spacing).value / slot).toInt().coerceAtLeast(minColumns)
}
