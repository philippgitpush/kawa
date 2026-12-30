package com.philippgitpush.kawa.ui

import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos

@Composable
internal fun rememberTouchScrollFocus(
    state: LazyListState,
    onScrolled: suspend (Int) -> Unit,
) {
    rememberTouchScrollFocus(
        interactionSource = state.interactionSource,
        isScrolling = { state.isScrollInProgress },
        firstVisibleIndex = { state.firstVisibleItemIndex },
        onScrolled = onScrolled,
    )
}

@Composable
internal fun rememberTouchScrollFocus(
    state: LazyGridState,
    onScrolled: suspend (Int) -> Unit,
) {
    rememberTouchScrollFocus(
        interactionSource = state.interactionSource,
        isScrolling = { state.isScrollInProgress },
        firstVisibleIndex = { state.firstVisibleItemIndex },
        onScrolled = onScrolled,
    )
}

@Composable
private fun rememberTouchScrollFocus(
    interactionSource: InteractionSource,
    isScrolling: () -> Boolean,
    firstVisibleIndex: () -> Int,
    onScrolled: suspend (Int) -> Unit,
) {
    val currentIsScrolling = rememberUpdatedState(isScrolling)
    val currentFirstVisibleIndex = rememberUpdatedState(firstVisibleIndex)
    val currentOnScrolled = rememberUpdatedState(onScrolled)
    LaunchedEffect(interactionSource) {
        var dragging = false
        interactionSource.interactions.collect { interaction ->
            when (interaction) {
                is DragInteraction.Start -> dragging = true
                is DragInteraction.Stop, is DragInteraction.Cancel -> {
                    if (!dragging) return@collect
                    dragging = false
                    while (currentIsScrolling.value()) withFrameNanos { }
                    currentOnScrolled.value(currentFirstVisibleIndex.value())
                }
            }
        }
    }
}
