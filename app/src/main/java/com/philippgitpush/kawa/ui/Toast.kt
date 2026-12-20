package com.philippgitpush.kawa.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.philippgitpush.kawa.data.MediaSummary
import com.philippgitpush.kawa.data.Store
import com.philippgitpush.kawa.data.t
import kotlinx.coroutines.delay

internal object AppToast {
    private var nextId = 0L
    internal var current by mutableStateOf<RepoToast?>(null)
        private set
    private var last by mutableStateOf<RepoToast?>(null)

    fun show(message: String, error: Boolean = false) {
        val toast = RepoToast(++nextId, message, error)
        current = toast
        last = toast
    }

    internal fun dismiss(toast: RepoToast) {
        if (current == toast) current = null
    }

    internal fun lastToast(): RepoToast? = last
}

internal fun toggleFavoriteWithToast(item: MediaSummary, currentlyFavorite: Boolean) {
    Store.setFavorite(item, !currentlyFavorite)
    AppToast.show(t(if (currentlyFavorite) "favorites.removed" else "favorites.added"))
}

@Composable
internal fun AppToastHost() {
    val current = AppToast.current
    LaunchedEffect(current) {
        val shown = current ?: return@LaunchedEffect
        delay(if (shown.error) 4200L else 2400L)
        AppToast.dismiss(shown)
    }
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.BottomEnd) {
        AnimatedVisibility(
            visible = current != null,
            enter = fadeIn() + slideInVertically { it / 3 },
            exit = fadeOut() + slideOutVertically { it / 3 },
            modifier = Modifier.padding(end = 44.dp, bottom = 30.dp),
        ) {
            val shown = current ?: AppToast.lastToast()
            if (shown != null) RepoToastPill(shown)
        }
    }
}
