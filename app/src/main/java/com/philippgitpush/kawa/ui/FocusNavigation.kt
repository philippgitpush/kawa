package com.philippgitpush.kawa.ui

import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import kotlin.math.abs
import kotlin.math.exp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/** Focuses the active navigation-rail tab when moving left out of the leftmost content item. */
val LocalFocusActiveNavTab = staticCompositionLocalOf<() -> Unit> { {} }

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

/**
 * Drives a scrollable container toward a continuously recomputed remaining delta. Unlike a fresh
 * [animateScrollBy] per key press, retargeting keeps the motion going without restarting the
 * easing curve, so rapid D-pad input never pauses between steps.
 */
class RetargetableScroller(private val state: ScrollableState) {
    private var job: Job? = null
    private var target: () -> Float = { 0f }

    fun drive(scope: CoroutineScope, targetDelta: () -> Float) {
        target = targetDelta
        if (job?.isActive == true) return
        job = scope.launch {
            try {
                state.scroll {
                    var lastTime = 0L
                    while (true) {
                        val now = withFrameNanos { it }
                        val remaining = target()
                        if (abs(remaining) < 0.5f) break
                        val dt = if (lastTime == 0L) {
                            0.016f
                        } else {
                            ((now - lastTime) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                        }
                        lastTime = now
                        val factor = 1f - exp(-dt / 0.055f)
                        val step = (remaining * factor).coerceIn(-400f, 400f)
                        val consumed = scrollBy(step)
                        if (abs(consumed) < 0.05f) break
                    }
                }
            } catch (c: CancellationException) {
                throw c
            } catch (_: Throwable) {
            }
        }
    }

    fun cancel() {
        job?.cancel()
        job = null
    }
}

/**
 * Deterministic focus navigation for a horizontal LazyRow: remembers the last focused column and
 * scrolls it into view continuously while focus moves as soon as the target cell is composed.
 */
class RowFocusController(
    val listState: LazyListState,
    initialIndex: Int = 0,
    private val focusMarginPx: Int = 0,
) {
    private val requesters = HashMap<Int, FocusRequester>()
    private val scroller = RetargetableScroller(listState)
    private var focusJob: Job? = null
    private var desiredIndex = initialIndex
    var currentIndex by mutableIntStateOf(initialIndex)
        private set
    var focusedIndex by mutableIntStateOf(-1)
        private set
    var itemCount: Int = 0

    fun requester(index: Int): FocusRequester = requesters.getOrPut(index) { FocusRequester() }

    fun onItemFocused(index: Int) {
        focusedIndex = index
    }

    private fun desiredDelta(): Float {
        val info = listState.layoutInfo
        if (itemCount <= 0 || info.visibleItemsInfo.isEmpty()) return 0f
        val target = desiredIndex.coerceIn(0, itemCount - 1)
        val contentStart = info.viewportStartOffset + info.beforeContentPadding
        val contentEnd = info.viewportEndOffset - info.afterContentPadding
        val minOffset = contentStart + focusMarginPx
        val maxOffset = contentEnd - focusMarginPx
        val visible = info.visibleItemsInfo.firstOrNull { it.index == target }
        if (visible != null) {
            val end = visible.offset + visible.size
            return when {
                end > maxOffset -> (end - maxOffset).toFloat()
                visible.offset < minOffset -> (visible.offset - minOffset).toFloat()
                else -> 0f
            }
        }
        val last = info.visibleItemsInfo.lastOrNull()
        val first = info.visibleItemsInfo.firstOrNull()
        val spacing = info.mainAxisItemSpacing
        return when {
            last != null && target > last.index -> {
                val k = target - last.index
                val targetStart = last.offset + k * (last.size + spacing)
                ((targetStart + last.size) - maxOffset).toFloat()
            }

            first != null && target < first.index -> {
                val k = first.index - target
                val targetStart = first.offset - k * (first.size + spacing)
                (targetStart - minOffset).toFloat()
            }

            else -> 0f
        }
    }

    private fun applyTarget(index: Int) {
        val target = index.coerceIn(0, itemCount - 1)
        currentIndex = target
        desiredIndex = target
    }

    private suspend fun awaitFocus(target: Int, attempts: Int): Boolean {
        repeat(attempts) {
            if (desiredIndex != target) return false
            val requester = requester(target)
            val focused = try {
                requester.requestFocus()
            } catch (_: Throwable) {
                false
            }
            if (focused) {
                currentIndex = target
                return true
            }
            withFrameNanos { }
        }
        return false
    }

    fun focus(index: Int, scope: CoroutineScope) {
        if (itemCount <= 0) return
        val target = index.coerceIn(0, itemCount - 1)
        applyTarget(target)
        scroller.drive(scope) { desiredDelta() }
        focusJob?.cancel()
        focusJob = scope.launch { awaitFocus(target, attempts = 90) }
    }

    fun cancelNavigation() {
        focusJob?.cancel()
        focusJob = null
    }

    suspend fun focusIndex(index: Int, attempts: Int = 60): Boolean {
        if (itemCount <= 0) return false
        val target = index.coerceIn(0, itemCount - 1)
        applyTarget(target)
        scroller.cancel()
        return coroutineScope {
            scroller.drive(this) { desiredDelta() }
            var focused = false
            repeat(attempts) {
                if (desiredIndex != target) return@coroutineScope focused
                if (!focused) {
                    val requester = requester(target)
                    val ok = try {
                        requester.requestFocus()
                    } catch (_: Throwable) {
                        false
                    }
                    if (ok) {
                        currentIndex = target
                        focused = true
                    }
                }
                if (focused && abs(desiredDelta()) < 0.5f) return@coroutineScope true
                withFrameNanos { }
            }
            focused
        }
    }
}

/**
 * Deterministic focus navigation for a LazyVerticalGrid: moves focus as soon as the target cell
 * is composed while a continuous scroll keeps it inside the viewport with a margin.
 */
class GridFocusController(
    val state: LazyGridState,
    val columns: Int,
) {
    private val requesters = HashMap<Int, FocusRequester>()
    private val scroller = RetargetableScroller(state)
    private var focusJob: Job? = null
    private var desiredIndex = 0
    var currentIndex by mutableIntStateOf(0)
        private set
    var focusedIndex by mutableIntStateOf(-1)
        private set
    var itemCount: Int = 0
    var focusMarginPx: Int = 0
    var fullSpanIndex: Int = -1
    var fullSpanHeightPx: Int = 0

    fun requester(index: Int): FocusRequester = requesters.getOrPut(index) { FocusRequester() }

    fun onItemFocused(index: Int) {
        focusedIndex = index
    }

    private fun desiredDelta(): Float {
        val info = state.layoutInfo
        val visible = info.visibleItemsInfo
        if (itemCount <= 0 || visible.isEmpty()) return 0f
        val target = desiredIndex.coerceIn(0, itemCount - 1)
        val contentStart = info.viewportStartOffset + info.beforeContentPadding
        val contentEnd = info.viewportEndOffset - info.afterContentPadding
        val minOffset = contentStart + focusMarginPx
        val maxOffset = contentEnd - focusMarginPx

        val targetVisible = visible.firstOrNull { it.index == target }
        if (targetVisible != null) {
            val top = targetVisible.offset.y
            val bottom = top + targetVisible.size.height
            return when {
                bottom > maxOffset -> (bottom - maxOffset).toFloat()
                top < minOffset -> (top - minOffset).toFloat()
                else -> 0f
            }
        }

        if (target == fullSpanIndex) {
            val last = visible.lastOrNull() ?: return 0f
            val spacing = info.mainAxisItemSpacing
            val top = last.offset.y + last.size.height + spacing
            val bottom = top + (fullSpanHeightPx.takeIf { it > 0 } ?: last.size.height)
            return (bottom - maxOffset).toFloat()
        }

        val anchor = visible.lastOrNull { it.index % columns == target % columns }
            ?: visible.lastOrNull()
            ?: return 0f
        val rowDiff = if (anchor.index % columns == target % columns) {
            (target - anchor.index) / columns
        } else {
            (target / columns) - (anchor.index / columns)
        }
        if (rowDiff == 0) return 0f
        val rowStep = anchor.size.height + info.mainAxisItemSpacing
        val top = anchor.offset.y + rowDiff * rowStep
        val bottom = top + anchor.size.height
        return if (rowDiff > 0) (bottom - maxOffset).toFloat() else (top - minOffset).toFloat()
    }

    private fun applyTarget(index: Int) {
        val target = index.coerceIn(0, itemCount - 1)
        currentIndex = target
        desiredIndex = target
    }

    private suspend fun awaitFocus(target: Int, attempts: Int): Boolean {
        repeat(attempts) {
            if (desiredIndex != target) return false
            val requester = requester(target)
            val focused = try {
                requester.requestFocus()
            } catch (_: Throwable) {
                false
            }
            if (focused) {
                currentIndex = target
                return true
            }
            withFrameNanos { }
        }
        return false
    }

    fun focus(index: Int, scope: CoroutineScope) {
        if (itemCount <= 0) return
        val target = index.coerceIn(0, itemCount - 1)
        applyTarget(target)
        scroller.drive(scope) { desiredDelta() }
        focusJob?.cancel()
        focusJob = scope.launch { awaitFocus(target, attempts = 90) }
    }

    fun cancelNavigation() {
        focusJob?.cancel()
        focusJob = null
    }

    suspend fun focusIndex(index: Int, attempts: Int = 60): Boolean {
        if (itemCount <= 0) return false
        val target = index.coerceIn(0, itemCount - 1)
        applyTarget(target)
        scroller.cancel()
        return coroutineScope {
            scroller.drive(this) { desiredDelta() }
            var focused = false
            repeat(attempts) {
                if (desiredIndex != target) return@coroutineScope focused
                if (!focused) {
                    val requester = requester(target)
                    val ok = try {
                        requester.requestFocus()
                    } catch (_: Throwable) {
                        false
                    }
                    if (ok) {
                        currentIndex = target
                        focused = true
                    }
                }
                if (focused && abs(desiredDelta()) < 0.5f) return@coroutineScope true
                withFrameNanos { }
            }
            focused
        }
    }
}

/** Remembers the last focused item of a non-lazy horizontal row. */
class FocusRowMemory(initialIndex: Int = 0) {
    private val requesters = HashMap<Int, FocusRequester>()
    var lastIndex by mutableIntStateOf(initialIndex)
        private set
    var itemCount: Int = 0

    fun requester(index: Int): FocusRequester = requesters.getOrPut(index) { FocusRequester() }

    fun onItemFocused(index: Int) {
        lastIndex = index
    }

    fun focus(index: Int): Boolean {
        val target = index.coerceIn(0, (itemCount - 1).coerceAtLeast(0))
        val requester = requesters[target] ?: return false
        val ok = try {
            requester.requestFocus()
        } catch (_: Throwable) {
            false
        }
        if (ok) lastIndex = target
        return ok
    }
}
