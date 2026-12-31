package com.philippgitpush.kawa.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class PlayerControlStateTest {
    private var time = 0L
    private val controls = PlayerControlState { time }

    private fun remaining() = controls.autoHideDelayMs(ready = true, menuOpen = false, playing = true)

    @Test
    fun inputExtendsDeadlineEvenWhileTimerIsSleeping() {
        time = 4_000L
        controls.interact()
        time = 4_500L
        assertEquals(4_000L, remaining())
        time = 8_500L
        assertEquals(0L, remaining())
    }

    @Test
    fun onlyActualFocusLossCountsAsInput() {
        time = 1_000L
        controls.onFocusChanged(true)
        assertEquals(3_500L, remaining())
        controls.onFocusChanged(false)
        time = 2_000L
        controls.onFocusChanged(false)
        assertEquals(3_500L, remaining())
    }

    @Test
    fun blockersSuspendHidingWithoutResettingDeadline() {
        time = 5_000L
        assertNull(controls.autoHideDelayMs(false, false, true))
        assertNull(controls.autoHideDelayMs(true, true, true))
        assertNull(controls.autoHideDelayMs(true, false, false))
        controls.scrubbing = true
        assertNull(remaining())
        controls.scrubbing = false
        assertEquals(0L, remaining())
    }

    @Test
    fun hidingClearsFocusWithoutRecordingInput() {
        controls.onFocusChanged(true)
        time = 3_000L
        controls.hide()
        assertFalse(controls.focused)
        assertNull(remaining())
        controls.show()
        assertEquals(1_500L, remaining())
    }
}
