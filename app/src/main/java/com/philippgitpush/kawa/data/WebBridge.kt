package com.philippgitpush.kawa.data

import java.net.URI
import java.util.concurrent.ConcurrentHashMap

/**
 * Results extracted from the TV-hosted WebView (e.g. the real video src after Cloudflare passed).
 * Used as a fallback when the app's direct HTTP retry is still challenged.
 */
object WebBridge {
    private const val TTL_MS = 5 * 60 * 1000L
    private data class Entry(val at: Long, val stream: ResolvedStream)
    private val streams = ConcurrentHashMap<String, Entry>()

    private fun key(url: String): String {
        val trimmed = url.trim()
        return try {
            val u = URI(trimmed)
            val host = u.host?.lowercase().orEmpty()
            val path = (u.rawPath ?: "").trimEnd('/')
            if (host.isBlank()) trimmed.trimEnd('/') else host + path
        } catch (_: Exception) {
            trimmed.trimEnd('/')
        }
    }

    fun publish(targetUrl: String, stream: ResolvedStream) {
        streams[key(targetUrl)] = Entry(System.currentTimeMillis(), stream)
    }

    fun resolve(url: String): ResolvedStream? {
        val k = key(url)
        val entry = streams[k] ?: return null
        if (System.currentTimeMillis() - entry.at > TTL_MS) {
            streams.remove(k)
            return null
        }
        return entry.stream
    }

    fun remove(url: String) {
        streams.remove(key(url))
    }

    fun clear() {
        streams.clear()
    }
}
