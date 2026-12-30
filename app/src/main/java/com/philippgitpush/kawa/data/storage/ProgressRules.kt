package com.philippgitpush.kawa.data

internal fun isProgressComplete(positionMs: Long, durationMs: Long): Boolean =
    positionMs > 0L && durationMs > 0L && durationMs - positionMs <= Store.WATCHED_REMAINING_MS
