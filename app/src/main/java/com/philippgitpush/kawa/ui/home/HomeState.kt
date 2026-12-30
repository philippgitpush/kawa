package com.philippgitpush.kawa.ui

import androidx.compose.foundation.layout.Row

internal data class ContinueFocusTarget(val key: String?, val fallbackIndex: Int)

/** Non-observable holder so remembering the focused item never triggers recomposition. */
internal class FocusedKey(var key: String? = null)

/** Row the D-pad is moving toward, so rapid key presses accumulate before focus catches up. */
internal class PendingRowKey(var key: String? = null)

/** Last focused continue-watching entry key per "sourceId|continue" row memory key. */
internal val continueFocusKeys = HashMap<String, String>()

internal fun resetHomeFocusMemory() {
    continueFocusKeys.clear()
    NavigationMemory.homeFocus.clear()
    NavigationMemory.homeRowFocus.clear()
    NavigationMemory.homeListStates.clear()
    NavigationMemory.homeRowStates.clear()
}
