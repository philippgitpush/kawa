package com.philippgitpush.kawa.data

import android.os.SystemClock
import java.util.concurrent.ConcurrentHashMap

/** Short-lived in-memory cache for hoster lists so replays/episode switches avoid re-scraping. */
object ServerCache {
    private const val TTL_MS = 5 * 60 * 1000L
    private const val PRUNE_INTERVAL_MS = 30_000L
    private const val MAX_ENTRIES = 120
    private val entries = ConcurrentHashMap<String, Pair<Long, List<StreamServer>>>()

    // Sweeps are throttled so a successful fetch never walks the whole map on the UI thread.
    @Volatile
    private var lastPruneAt = 0L

    suspend fun servers(
        source: Source,
        media: MediaSummary,
        episodeId: String?,
        force: Boolean = false,
    ): List<StreamServer> {
        val key = source.id + "|" + (episodeId ?: media.id)
        if (!force) {
            entries[key]?.let { (at, list) ->
                // Monotonic clock: a wrong TV box clock (common before NTP sync) must not expire
                // or pin in-memory entries.
                if (SystemClock.elapsedRealtime() - at <= TTL_MS) return rankServers(list)
            }
        }
        val list = source.servers(media, episodeId)
        if (list.isNotEmpty()) {
            val now = SystemClock.elapsedRealtime()
            entries[key] = now to list
            val prunedAt = lastPruneAt
            if (now - prunedAt >= PRUNE_INTERVAL_MS) {
                lastPruneAt = now
                val cutoff = now - TTL_MS
                val it = entries.entries.iterator()
                while (it.hasNext()) {
                    if (it.next().value.first < cutoff) it.remove()
                }
            }
            if (entries.size > MAX_ENTRIES) entries.clear()
        }
        return rankServers(list)
    }

    fun clear() {
        entries.clear()
    }
}
