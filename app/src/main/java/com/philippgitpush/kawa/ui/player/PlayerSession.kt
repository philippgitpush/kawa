package com.philippgitpush.kawa.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.Tracks
import com.philippgitpush.kawa.data.t

/** Playback time holder so 400 ms clock ticks only invalidate the scrubber, not the player screen. */
@Stable
internal class PlaybackClock {
    var positionMs by mutableLongStateOf(0L)
    var durationMs by mutableLongStateOf(0L)
    var previewPositionMs by mutableLongStateOf(-1L)
}

/** Play/pause state kept out of PlayerScreen's composition scope so toggles only redraw controls. */
@Stable
internal class PlaybackUiState {
    var isPlaying by mutableStateOf(false)
}

internal data class TrackChoice(
    val type: Int,
    val group: Tracks.Group,
    val index: Int,
    val label: String,
    val selected: Boolean,
    val language: String? = null,
)

internal fun collectTracks(tracks: Tracks?, type: Int): List<TrackChoice> {
    if (tracks == null) return emptyList()
    val out = ArrayList<TrackChoice>()
    for (group in tracks.groups) {
        if (group.type != type) continue
        val count = runCatching { group.length }.getOrDefault(0)
        for (i in 0 until count) {
            val fmt = runCatching { group.getTrackFormat(i) }.getOrNull() ?: continue
            val label = listOfNotNull(fmt.label, fmt.language, fmt.id)
                .firstOrNull { !it.isNullOrBlank() } ?: t("player.track_number", out.size + 1)
            val selected = runCatching { group.isTrackSelected(i) }.getOrDefault(false)
            out.add(TrackChoice(type, group, i, label, selected, fmt.language))
        }
    }
    return out
}
