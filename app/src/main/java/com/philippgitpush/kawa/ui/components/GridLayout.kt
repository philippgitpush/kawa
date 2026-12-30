package com.philippgitpush.kawa.ui

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal const val MinGridColumns = 6
internal val GridMinCardWidth = 128.dp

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
