package com.philippgitpush.kawa.data

import java.net.URI

/**
 * Estimates duration from the segments listed in an HLS playlist. For a live playlist,
 * this measures the current window, not the full program.
 */
internal object HlsProbe {
    /** Heuristic for placeholder clips; legitimate short videos can also fall below this threshold. */
    const val MIN_FEATURE_SECONDS = 60L

    private const val MAX_DEPTH = 2

    /** Truncates fractional seconds after summing segments; returns null without a positive total. */
    fun durationSeconds(playlist: String): Long? {
        var total = 0.0
        var entries = 0
        for (raw in playlist.lineSequence()) {
            val line = raw.trim()
            if (!line.startsWith("#EXTINF:")) continue
            val value = line.removePrefix("#EXTINF:").substringBefore(',').trim().toDoubleOrNull() ?: continue
            total += value
            entries++
        }
        return if (entries > 0 && total > 0.0) total.toLong() else null
    }

    /**
     * Fetches an HLS playlist (following a master playlist to its first variant) and returns the
     * total duration. Returns null when [url] is not HLS or the playlists cannot be read.
     */
    suspend fun durationSeconds(url: String, referer: String? = null): Long? {
        val playlist = fetch(url, referer, 0) ?: return null
        return durationSeconds(playlist)
    }

    private suspend fun fetch(url: String, referer: String?, depth: Int): String? {
        if (depth > MAX_DEPTH) return null
        val body = runCatching {
            Net.getText(url, referer = referer, httpClient = Net.hostClient)
        }.getOrNull() ?: return null
        if (!body.contains("#EXT-X-STREAM-INF", ignoreCase = true)) return body
        val variant = body.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() && !it.startsWith("#") }
            ?: return null
        val next = runCatching { URI(url).resolve(variant).toString() }.getOrNull() ?: return null
        return fetch(next, referer, depth + 1)
    }
}
