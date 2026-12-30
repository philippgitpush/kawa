package com.philippgitpush.kawa.ui

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key

/** Returns -1 at an edge. A full-width load-more row is not included in itemCount. */
internal fun gridMoveTarget(
    base: Int,
    itemCount: Int,
    columns: Int,
    key: Key,
    loadMoreIndex: Int = -1,
): Int {
    if (columns <= 0 || itemCount <= 0 || base < 0) return -1
    if (base >= itemCount) return if (key == Key.DirectionUp) itemCount - 1 else -1
    return when (key) {
        Key.DirectionLeft -> if (base % columns == 0) -1 else base - 1
        Key.DirectionRight -> if (base % columns == columns - 1 || base + 1 >= itemCount) -1 else base + 1
        Key.DirectionUp -> if (base < columns) -1 else base - columns
        Key.DirectionDown -> if (base < itemCount - columns) base + columns else loadMoreIndex
        else -> -1
    }
}
