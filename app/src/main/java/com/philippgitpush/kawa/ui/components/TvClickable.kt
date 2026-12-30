package com.philippgitpush.kawa.ui

import android.content.Context
import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.focus.FocusTargetModifierNode
import androidx.compose.ui.focus.Focusability
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.relocation.bringIntoView
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Focuses immediately after composition, retrying frame by frame while the node is laid out. */
suspend fun requestFocusNow(requester: FocusRequester, attempts: Int = 8): Boolean {
    repeat(attempts) {
        val ok = try {
            requester.requestFocus()
        } catch (_: Throwable) {
            false
        }
        if (ok) return true
        withFrameNanos { }
    }
    return false
}

suspend fun requestFocusRetry(requester: FocusRequester, attempts: Int = 8, delayMs: Long = 70): Boolean {
    repeat(attempts) {
        delay(delayMs)
        try {
            requester.requestFocus()
            return true
        } catch (_: Throwable) {
        }
    }
    return false
}

fun isActivationKey(key: Key): Boolean =
    key == Key.DirectionCenter || key == Key.Enter || key == Key.NumPadEnter || key == Key.Spacebar

private class LongPressTracker {
    var job: Job? = null
    var down: Boolean = false
    var longFired: Boolean = false

    fun cancel() {
        job?.cancel()
        job = null
        down = false
        longFired = false
    }
}

/** Non-observable holder for the latest callbacks; avoids per-clickable state allocations. */
private class TvClickableHandlers {
    var onClick: () -> Unit = {}
    var touchClick: (() -> Unit)? = null
    var onLongClick: (() -> Unit)? = null
    var onFocusChanged: (Boolean) -> Unit = {}
    var enabled: Boolean = true
}

/**
 * Lightweight focus target that keeps bring-into-view behavior but skips Compose's per-focus
 * semantics invalidation. On devices with a background accessibility service (key interceptors
 * that do not drive focus), that invalidation rebuilds the whole semantics tree on every D-pad move.
 */
private object TvFocusTargetElement : ModifierNodeElement<TvFocusTargetNode>() {
    override fun create(): TvFocusTargetNode = TvFocusTargetNode()
    override fun update(node: TvFocusTargetNode) {}
    override fun equals(other: Any?): Boolean = other === this
    override fun hashCode(): Int = System.identityHashCode(this)
}

private class TvFocusTargetElementManaged(private val managed: Boolean) :
    ModifierNodeElement<TvFocusTargetNode>() {
    override fun create(): TvFocusTargetNode = TvFocusTargetNode(managed)
    override fun update(node: TvFocusTargetNode) {
        node.managed = managed
    }

    override fun equals(other: Any?): Boolean =
        other is TvFocusTargetElementManaged && other.managed == managed

    override fun hashCode(): Int = managed.hashCode()
}

private class TvFocusTargetNode(var managed: Boolean = false) : DelegatingNode() {
    init {
        delegate(
            FocusTargetModifierNode(focusability = Focusability.Always) { previous, current ->
                if (!managed && current.isFocused && !previous.isFocused) {
                    coroutineScope.launch { bringIntoView() }
                }
            }
        )
    }
}

private fun Modifier.tvFocusTarget(managed: Boolean = false): Modifier =
    if (managed) this then TvFocusTargetElementManaged(true) else this then TvFocusTargetElement

/** Focusable, D-pad activatable primitive with focus state exposed to the content lambda. */
@Composable
fun TvClickable(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    onFocusChanged: (Boolean) -> Unit = {},
    enabled: Boolean = true,
    onLongClick: (() -> Unit)? = null,
    touchClick: (() -> Unit)? = null,
    content: @Composable (focused: Boolean) -> Unit,
) {
    val focusedState = remember { mutableStateOf(false) }
    val focused = focusedState.value && !FocusInputMode.isTouch
    val handlers = remember { TvClickableHandlers() }
    handlers.onClick = onClick
    handlers.touchClick = touchClick
    handlers.onLongClick = onLongClick
    handlers.onFocusChanged = onFocusChanged
    handlers.enabled = enabled
    val tracker = remember { LongPressTracker() }
    // Most clickables never use long-press, so only allocate a coroutine scope when needed.
    val scope = if (onLongClick != null) rememberCoroutineScope() else null
    val context = LocalContext.current
    val exposeSemantics = (context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager)
        ?.isTouchExplorationEnabled == true
    val managedScroll = LocalManagedFocusScroll.current
    val touchFocus = remember { FocusRequester() }
    val effectiveFocusRequester = focusRequester ?: touchFocus

    val onFocusHandler = remember {
        { state: FocusState ->
            val f = state.isFocused
            if (f != focusedState.value) {
                focusedState.value = f
                if (f && !FocusInputMode.isTouch) UiSounds.focus()
                if (!f) tracker.cancel()
                handlers.onFocusChanged(f)
            }
        }
    }
    val keyHandler = remember(scope) {
        { event: KeyEvent ->
            if (event.type == KeyEventType.KeyDown &&
                (isDirectionKey(event.key) || isActivationKey(event.key))
            ) {
                FocusInputMode.onTvKey()
            }
            if (!handlers.enabled) {
                false
            } else if (event.type == KeyEventType.KeyDown && isDirectionKey(event.key)) {
                UiSounds.noteDirectionKey()
                false
            } else {
                val longClick = handlers.onLongClick
                if (longClick == null) {
                    if (event.type == KeyEventType.KeyDown && isActivationKey(event.key)) {
                        // Ignore held-key repeats so a newly opened dialog/menu is not activated
                        // by the same long press still being held.
                        if (event.nativeKeyEvent.repeatCount > 0) {
                            true
                        } else {
                            UiSounds.confirm()
                            handlers.onClick()
                            true
                        }
                    } else {
                        false
                    }
                } else if (event.type == KeyEventType.KeyDown && isActivationKey(event.key)) {
                    if (event.nativeKeyEvent.repeatCount > 0) {
                        true
                    } else {
                        if (!tracker.down) {
                            tracker.down = true
                            tracker.longFired = false
                            tracker.job?.cancel()
                            tracker.job = scope?.launch {
                                delay(500)
                                if (tracker.down && !tracker.longFired) {
                                    tracker.longFired = true
                                    UiSounds.confirm()
                                    longClick()
                                }
                            }
                        }
                        true
                    }
                } else if (event.type == KeyEventType.KeyUp && isActivationKey(event.key)) {
                    if (!tracker.down) {
                        tracker.cancel()
                        true
                    } else {
                        val fired = tracker.longFired
                        tracker.cancel()
                        if (!fired) {
                            UiSounds.confirm()
                            handlers.onClick()
                        }
                        true
                    }
                } else {
                    false
                }
            }
        }
    }

    Box(
        modifier = modifier
            .focusRequester(effectiveFocusRequester)
            .onFocusChanged(onFocusHandler)
            .onKeyEvent(keyHandler)
            .pointerInput(enabled, effectiveFocusRequester, onLongClick != null) {
                if (!enabled) return@pointerInput
                detectTapGestures(
                    onTap = {
                        FocusInputMode.onTouch()
                        runCatching { effectiveFocusRequester.requestFocus() }
                        UiSounds.confirm()
                        val touch = handlers.touchClick
                        if (touch != null) touch() else handlers.onClick()
                    },
                    onLongPress = if (onLongClick != null) {
                        {
                            FocusInputMode.onTouch()
                            runCatching { effectiveFocusRequester.requestFocus() }
                            val longClick = handlers.onLongClick
                            if (longClick != null) {
                                UiSounds.confirm()
                                longClick()
                            }
                        }
                    } else null,
                )
            }
            .then(
                when {
                    !enabled -> Modifier
                    exposeSemantics -> Modifier.focusable(enabled = true)
                    else -> Modifier.tvFocusTarget(managedScroll)
                }
            ),
    ) {
        content(focused)
    }
}
