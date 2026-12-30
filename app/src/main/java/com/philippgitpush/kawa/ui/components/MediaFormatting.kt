package com.philippgitpush.kawa.ui

import com.philippgitpush.kawa.data.MediaKind
import com.philippgitpush.kawa.data.t

fun kindName(kind: MediaKind): String = when (kind) {
    MediaKind.ANIME -> "Anime"
    MediaKind.SERIES -> t("media.kind.series")
    MediaKind.MOVIE -> t("media.kind.movie")
}

fun formatTime(ms: Long): String {
    val totalSeconds = (ms / 1000).coerceAtLeast(0)
    val h = totalSeconds / 3600
    val m = (totalSeconds % 3600) / 60
    val s = totalSeconds % 60
    val sec = if (s < 10) "0$s" else s.toString()
    val min = if (m < 10) "0$m" else m.toString()
    return if (h > 0) "$h:$min:$sec" else "$min:$sec"
}

fun formatDuration(durationMs: Long): String = when {
    durationMs <= 0 -> ""
    else -> {
        val totalMinutes = durationMs / 60000
        val h = totalMinutes / 60
        val m = totalMinutes % 60
        if (h > 0) "${h}h ${m}m" else "${m}m"
    }
}
