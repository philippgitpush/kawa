package com.philippgitpush.kawa.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput

/** Focuses the active navigation-rail tab when moving left out of the leftmost content item. */
val LocalFocusActiveNavTab = staticCompositionLocalOf<() -> Unit> { {} }

/**
 * Tracks whether the user is currently driving the UI with touch or with a D-pad/remote.
 * Touch mode hides focus visuals and avoids focus-driven scrolling; the first hardware
 * navigation key switches back to TV mode so the focused item becomes visible again.
 */
object FocusInputMode {
    var isTouch by mutableStateOf(false)
        private set

    fun onTouch() {
        if (!isTouch) isTouch = true
    }

    fun onTvKey() {
        if (isTouch) isTouch = false
    }
}

fun Modifier.trackFocusInputMode(): Modifier = this
    .pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.changes.any { it.pressed && !it.previousPressed }) {
                    FocusInputMode.onTouch()
                }
            }
        }
    }
    .onPreviewKeyEvent { event ->
        if (event.type == KeyEventType.KeyDown &&
            (isDirectionKey(event.key) || isActivationKey(event.key))
        ) {
            FocusInputMode.onTvKey()
        }
        false
    }

/**
 * Marks focus targets whose scrolling is driven by a controller; they skip the automatic
 * bring-into-view scroll so it cannot compete with the controller's continuous scroll animation.
 */
val LocalManagedFocusScroll = staticCompositionLocalOf { false }

/**
 * Requested by the navigation rail (D-pad right) to send focus back to the last focused item
 * of the active screen. Screens install their restore lambda while they are composed.
 */
class ContentFocusReturn {
    var onReturnFocus: (() -> Boolean)? = null
}

val LocalContentFocusReturn = staticCompositionLocalOf<ContentFocusReturn?> { null }

/** Handles D-pad direction key-down events only. Returning true consumes the event. */
fun Modifier.directionKeyHandler(handler: (Key) -> Boolean): Modifier =
    directionKeyHandlerWithRepeat { key, _ -> handler(key) }

/** Like [directionKeyHandler] but also passes the key repeat count for edge transitions. */
fun Modifier.directionKeyHandlerWithRepeat(handler: (Key, Int) -> Boolean): Modifier = onKeyEvent { event ->
    if (event.type == KeyEventType.KeyDown) {
        when (event.key) {
            Key.DirectionUp,
            Key.DirectionDown,
            Key.DirectionLeft,
            Key.DirectionRight -> {
                FocusInputMode.onTvKey()
                UiSounds.noteDirectionKey()
                handler(event.key, event.nativeKeyEvent.repeatCount)
            }

            else -> false
        }
    } else {
        false
    }
}

fun isDirectionKey(key: Key): Boolean =
    key == Key.DirectionUp ||
            key == Key.DirectionDown ||
            key == Key.DirectionLeft ||
            key == Key.DirectionRight
