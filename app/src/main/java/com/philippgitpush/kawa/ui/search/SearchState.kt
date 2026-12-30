package com.philippgitpush.kawa.ui

/** Local restoration of the last focused search area across SearchScreen remounts. */
internal object SearchLocalState {
    val lastSearchArea = HashMap<String, Int>()
}

internal fun resetSearchNavigationMemory() {
    NavigationMemory.searchMemories.clear()
    SearchLocalState.lastSearchArea.clear()
}
