package com.philippgitpush.kawa.data

import java.net.URI
import java.util.concurrent.ConcurrentHashMap

/**
 * Orders hosters so ones with a direct in-app resolver are tried first and ones that tend to
 * require a browser challenge are tried last. The sort is stable, so a source's own ordering
 * is kept within each risk tier. Hoster entries that already triggered a captcha in this
 * session are demoted further.
 */
object ServerRanking {
    private val captchaMemory = ConcurrentHashMap.newKeySet<String>()

    fun markCaptcha(server: StreamServer) {
        val key = keyOf(server)
        if (key.isNotBlank()) captchaMemory.add(key)
    }

    fun markPlayable(server: StreamServer) {
        val key = keyOf(server)
        if (key.isNotBlank()) captchaMemory.remove(key)
    }

    fun rank(servers: List<StreamServer>): List<StreamServer> {
        if (servers.size < 2) return servers
        return servers.sortedBy { risk(it) }
    }

    fun risk(server: StreamServer): Int {
        if (keyOf(server) in captchaMemory) return 3
        val host = runCatching { URI(server.playUrl).host }.getOrNull()?.lowercase().orEmpty()
        val provider = server.provider.lowercase()
        fun matches(hostHints: List<String>, providerHints: List<String>): Boolean =
            hostHints.any { host.contains(it) } || providerHints.any { provider.contains(it) }

        return when {
            matches(CAPTCHA_HOST_HINTS, CAPTCHA_PROVIDER_HINTS) -> 2
            matches(DIRECT_HOST_HINTS, DIRECT_PROVIDER_HINTS) -> 0
            else -> 1
        }
    }

    private fun keyOf(server: StreamServer): String {
        val host = runCatching { URI(server.playUrl).host }.getOrNull()?.lowercase().orEmpty()
        val provider = server.provider.lowercase().trim()
        return "$provider|$host"
    }

    private val DIRECT_HOST_HINTS = listOf(
        "voe.", "jilliandescribe", "allisonargueworker", "mikaylaarealike", "goofy-banana",
        "vidmoly", "streamtape", "gupload", "firestream", "firefreestream", "flyfile", "flyf.",
        "vidara.", "ano.cx", "bufsao.com", "filemoon", "byse", "bxpway", "dr0pstream",
        "superplayer", "uqload",
    )

    private val DIRECT_PROVIDER_HINTS = listOf(
        "voe", "vidmoly", "streamtape", "gupload", "firestream", "firefreestream", "flyfile",
        "vidara", "ano.cx", "bufsao", "filemoon", "byse", "bxpway", "dr0pstream",
        "superplayer", "uqload",
    )

    private val CAPTCHA_HOST_HINTS = listOf(
        "dood", "playmogo", "dsvplay", "myvidplay", "do7go", "d000d", "vide0.net",
        "mixdrop", "mxdrop", "supervideo", "dropload",
    )

    private val CAPTCHA_PROVIDER_HINTS = listOf(
        "dood", "playmogo", "dsvplay", "myvidplay", "do7go", "d000d", "vide0",
        "mixdrop", "mxdrop", "supervideo", "dropload",
    )
}

fun rankServers(servers: List<StreamServer>): List<StreamServer> = ServerRanking.rank(servers)
