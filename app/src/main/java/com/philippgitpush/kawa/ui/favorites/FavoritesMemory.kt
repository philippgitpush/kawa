package com.philippgitpush.kawa.ui

import androidx.compose.foundation.lazy.grid.LazyGridState

class FavoritesMemory {
    val gridState = LazyGridState()
    val controller = GridFocusController(gridState, columns = MinGridColumns)
    var focusKey: String? = null
}
