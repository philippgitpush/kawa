package com.philippgitpush.kawa.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

internal class PlayerControlState(private val now: () -> Long = System::currentTimeMillis) {
    var visible by mutableStateOf(true)
        private set
    var focused by mutableStateOf(false)
        private set
    var scrubbing by mutableStateOf(false)

    // Input extends the deadline without recomposing or restarting the sleeping effect.
    private var lastInteraction = now()

    fun interact() {
        lastInteraction = now()
    }

    fun show() {
        visible = true
    }

    fun hide(clearFocusNow: Boolean = true) {
        visible = false
        if (clearFocusNow) clearFocus()
    }

    fun clearFocus() {
        focused = false
    }

    fun onFocusChanged(hasFocus: Boolean) {
        if (focused == hasFocus) return
        focused = hasFocus
        // TV focus stays on a control even when the remote is idle.
        if (!hasFocus) interact()
    }

    fun autoHideDelayMs(ready: Boolean, menuOpen: Boolean, playing: Boolean): Long? {
        if (!visible || menuOpen || !ready || scrubbing || !playing) return null
        return (4_500L - (now() - lastInteraction)).coerceAtLeast(0L)
    }
}
