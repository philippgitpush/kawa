package com.philippgitpush.kawa.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.philippgitpush.kawa.data.Store
import com.philippgitpush.kawa.data.isProgressComplete
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal class PreviewSchedule {
    private var retryMs = 1_000L

    fun initialDelay(positionMs: Long) = (3_000L - positionMs).coerceIn(350L, 3_000L)

    fun afterAttempt(saved: Boolean): Long {
        if (saved) {
            retryMs = 1_000L
            return 12_000L
        }
        val delayMs = retryMs
        retryMs = (retryMs * 2).coerceAtMost(8_000L)
        return delayMs
    }
}

internal data class PlaybackOwner(val profile: Long, val mediaId: String) {
    fun matches(activeProfile: Long, expected: String, loaded: String?) =
        profile == activeProfile && mediaId == expected && mediaId == loaded
}

internal data class ProgressSample(
    val owner: PlaybackOwner,
    val position: Long,
    val duration: Long,
    val thumbnail: String?,
    val nextId: String?,
) {
    val complete get() = isProgressComplete(position, duration)

    fun needsWrite(previous: ProgressSample?, finalSave: Boolean): Boolean {
        if (finalSave || previous == null || owner != previous.owner) return true
        // The store collapses the entire watched range to a single record.
        if (complete && previous.complete) return nextId != previous.nextId
        return this != previous
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun PlayerPersistence(
    player: ExoPlayer,
    owner: PlaybackOwner,
    key: String,
    playing: Boolean,
    revision: Int,
    view: () -> PlayerView?,
    currentId: () -> String,
    save: (String?) -> Unit,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val persist by rememberUpdatedState(save)
    val expectedId by rememberUpdatedState(currentId)
    fun matches() = owner.matches(Store.activeProfileId, expectedId(), player.currentMediaItem?.mediaId)

    LaunchedEffect(lifecycle, player, owner, playing, if (playing) 0 else revision) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            fun canCapture() = matches() && player.playbackState == Player.STATE_READY &&
                    (player.isPlaying || !player.playWhenReady) && player.currentPosition >= 3_000L &&
                    player.videoSize.width > 0 && player.videoSize.height > 0 &&
                    !isProgressComplete(player.currentPosition, player.duration)

            suspend fun capture(): Boolean {
                if (!canCapture()) return false
                val file = Store.frameFile(owner.profile, key)
                val path = captureVideoFrame(view(), file, ::canCapture) ?: return false
                persist(path)
                return true
            }

            if (!playing) {
                if (matches()) persist(null)
                // A paused surface can still hold a frame. Avoid copying mid-seek or while buffering.
                if (!player.playWhenReady) {
                    delay(250L)
                    capture()
                }
                return@repeatOnLifecycle
            }
            launch {
                while (true) {
                    delay(3_000L)
                    if (matches()) persist(null)
                }
            }
            val schedule = PreviewSchedule()
            delay(schedule.initialDelay(player.currentPosition))
            while (true) {
                delay(schedule.afterAttempt(capture()))
            }
        }
    }
}
