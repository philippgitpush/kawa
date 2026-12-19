package com.philippgitpush.kawa.data

import java.net.URI

/** True when [url] is an absolute http(s) URL with a host. */
internal fun isHttpUrl(url: String?): Boolean {
    val value = url?.trim().orEmpty()
    if (value.isEmpty() || value.any { it <= ' ' || it == '\\' }) return false
    val uri = runCatching { URI(value) }.getOrNull() ?: return false
    val scheme = uri.scheme?.lowercase() ?: return false
    return (scheme == "http" || scheme == "https") && !uri.host.isNullOrBlank()
}

/** WebView targets: http(s), plus about:blank for the debug preview. */
internal fun isSafeWebUrl(url: String?): Boolean {
    val value = url?.trim().orEmpty()
    return value.equals("about:blank", ignoreCase = true) || isHttpUrl(value)
}

/** Localhost names and IP literals that address loopback, private, link-local or multicast networks. */
internal fun isLocalHost(host: String?): Boolean {
    val h = host?.trim()?.trim('[', ']')?.trimEnd('.')?.lowercase().orEmpty()
    if (h.isEmpty()) return true
    if (h == "localhost" || h.endsWith(".localhost") || h.endsWith(".local") ||
        h.endsWith(".internal") || h == "localhost.localdomain"
    ) return true
    if (h.all { it in '0'..'9' } || h.startsWith("0x")) return true
    val v4 = parseIpv4(h)
    if (v4 != null) {
        val (a, b) = v4
        return a == 0 || a == 10 || a == 127 || a >= 224 ||
            (a == 100 && b in 64..127) ||
            (a == 169 && b == 254) ||
            (a == 172 && b in 16..31) ||
            (a == 192 && b == 168) ||
            (a == 198 && (b == 18 || b == 19))
    }
    if (h.contains(':')) {
        if (h == "::" || h == "::1") return true
        if (h.startsWith("fc") || h.startsWith("fd")) return true
        if (h.startsWith("fe8") || h.startsWith("fe9") || h.startsWith("fea") || h.startsWith("feb")) return true
        if (h.startsWith("ff")) return true
        val mapped = h.removePrefix("::ffff:")
        if (mapped != h) return isLocalHost(mapped)
    }
    return false
}

private fun parseIpv4(host: String): Pair<Int, Int>? {
    val parts = host.split('.')
    if (parts.size != 4) return null
    val octets = IntArray(4)
    for (i in 0..3) {
        val part = parts[i]
        if (part.isEmpty() || part.length > 3 || part.any { it !in '0'..'9' }) return null
        val value = part.toIntOrNull() ?: return null
        if (value !in 0..255) return null
        octets[i] = value
    }
    return octets[0] to octets[1]
}
