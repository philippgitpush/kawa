package com.philippgitpush.kawa.data

import org.jsoup.nodes.Element
import java.net.URI
import kotlin.math.abs

private const val BASE_URI_CACHE_MAX = 32
private val baseUriCache = object : LinkedHashMap<String, URI>(BASE_URI_CACHE_MAX + 1, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, URI>?): Boolean = size > BASE_URI_CACHE_MAX
}

private fun baseUri(base: String): URI = synchronized(baseUriCache) {
    baseUriCache[base] ?: URI(base).also { baseUriCache[base] = it }
}

private val BACKGROUND_IMAGE_REGEX =
    Regex("background-image\\s*:\\s*url\\(\\s*['\"]?([^'\")]+)['\"]?\\s*\\)", RegexOption.IGNORE_CASE)

/** Display target width for posters in cards (wide enough for a ~150-170 dp card at TV density). */
const val COVER_TARGET_WIDTH = 400

/** Display target width for full-screen backdrops on a 1080p TV. */
const val BACKDROP_TARGET_WIDTH = 1080

private fun isRegexWhitespace(c: Char): Boolean =
    c == ' ' || c == '\t' || c == '\n' || c == '\r' || c == '\u000B' || c == '\u000C'

fun cleanText(value: String?): String? {
    if (value == null) return null
    val n = value.length
    var start = 0
    while (start < n && value[start].isWhitespace()) start++
    var end = n
    while (end > start && value[end - 1].isWhitespace()) end--
    if (start >= end) return null
    var normalized = true
    var prevSpace = false
    for (i in start until end) {
        val c = value[i]
        if (c == ' ') {
            if (prevSpace) {
                normalized = false
                break
            }
            prevSpace = true
        } else if (isRegexWhitespace(c)) {
            normalized = false
            break
        } else {
            prevSpace = false
        }
    }
    if (normalized) return if (start == 0 && end == n) value else value.substring(start, end)
    val sb = StringBuilder(end - start)
    var pendingSpace = false
    for (i in start until end) {
        val c = value[i]
        if (isRegexWhitespace(c)) {
            pendingSpace = true
        } else {
            if (pendingSpace && sb.isNotEmpty()) sb.append(' ')
            pendingSpace = false
            sb.append(c)
        }
    }
    return sb.toString().takeIf { it.isNotEmpty() }
}

/**
 * Extracts a trimmed path from a root-relative, relative or absolute href without allocating a
 * URI for the common cases (used heavily while parsing link lists).
 */
internal fun hrefPath(href: String): String? {
    val s = href.trim()
    if (s.isEmpty()) return null
    val cut = s.indexOfFirst { it == '?' || it == '#' }
    val noQuery = if (cut >= 0) s.substring(0, cut) else s
    val path = when {
        noQuery.startsWith("http://") || noQuery.startsWith("https://") -> {
            val slash = noQuery.indexOf('/', noQuery.indexOf("://") + 3)
            if (slash < 0) "" else noQuery.substring(slash)
        }

        noQuery.startsWith("//") -> {
            val slash = noQuery.indexOf('/', 2)
            if (slash < 0) "" else noQuery.substring(slash)
        }

        noQuery.startsWith("/") -> noQuery
        else -> {
            val colon = noQuery.indexOf(':')
            val slash = noQuery.indexOf('/')
            if (colon >= 0 && (slash < 0 || colon < slash)) return null
            noQuery
        }
    }
    return path.trim('/').takeIf { it.isNotEmpty() }
}

fun absoluteUrl(base: String, value: String?): String? {
    val v = value?.trim().orEmpty()
    if (v.isEmpty() || v.startsWith("data:") || v.startsWith("javascript:")) return null
    // Fast path for already-absolute URLs, which dominate image/link attributes.
    if ((v.startsWith("http://") || v.startsWith("https://")) && v.none { it <= ' ' || it == '\\' || it == '<' || it == '>' || it == '"' }) {
        return v
    }
    return runCatching {
        val resolved = baseUri(base).resolve(v)
        val scheme = resolved.scheme ?: return null
        if (scheme != "http" && scheme != "https") return null
        resolved.toString()
    }.getOrNull()
}

/**
 * Normalizes cover artwork URLs using the source's declared image policy. Applied both while
 * parsing and when decoding cached entries so old persisted data shrinks as well.
 */
fun upgradeCoverUrl(url: String?, sourceId: String? = null): String? {
    val original = url?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val upgraded = (Sources.upgradeCoverUrl(sourceId, original) ?: original).trim()
    return upgraded.takeIf { isHttpUrl(it) }
}

/** Width (in px) of a known image variant, inferred from the source's image policy. */
private fun inferImageWidth(url: String, policy: ImagePolicyConfig): Int? = policy.inferWidth(url)

private fun penaltyForFormat(url: String): Int = when {
    url.contains(".avif") || url.contains("format=avif", ignoreCase = true) -> -10000
    url.contains(".svg") || url.contains("format=svg", ignoreCase = true) -> -5000
    else -> 0
}

/** 0 = WebP (smallest), 1 = JPEG/PNG, 2 = anything else. */
private fun formatRank(url: String): Int = when {
    url.contains("format=webp", ignoreCase = true) || url.contains(".webp", ignoreCase = true) -> 0
    url.contains("format=jpg", ignoreCase = true) || url.contains(".jpg", ignoreCase = true) ||
            url.contains(".jpeg", ignoreCase = true) || url.contains("format=png", ignoreCase = true) ||
            url.contains(".png", ignoreCase = true) -> 1

    else -> 2
}

private data class ImageCandidate(
    val url: String,
    val width: Int,
    val formatRank: Int,
    val knownWidth: Boolean,
)

/**
 * Picks the candidate whose width is closest to [targetWidth] so cards don't download and
 * decode 1000-1500px posters, while fullscreen backdrops still get ~1080px.
 */
private fun chooseCandidate(candidates: List<ImageCandidate>, targetWidth: Int): String? {
    if (candidates.isEmpty()) return null
    var hasKnownWidth = false
    for (i in 0 until candidates.size) {
        if (candidates[i].knownWidth) {
            hasKnownWidth = true
            break
        }
    }
    var best: ImageCandidate? = null
    var bestDistance = Int.MAX_VALUE
    for (c in candidates) {
        if (hasKnownWidth && !c.knownWidth) continue
        val distance = abs(c.width - targetWidth)
        val current = best
        if (current == null || distance < bestDistance ||
            (distance == bestDistance && (c.formatRank < current.formatRank ||
                    (c.formatRank == current.formatRank && c.width < current.width)))
        ) {
            best = c
            bestDistance = distance
        }
    }
    return best?.url
}

private fun srcsetCandidates(base: String, srcset: String?, policy: ImagePolicyConfig): List<ImageCandidate> {
    if (srcset.isNullOrBlank()) return emptyList()
    val out = ArrayList<ImageCandidate>()
    var pos = 0
    val len = srcset.length
    while (pos < len) {
        var comma = srcset.indexOf(',', pos)
        if (comma < 0) comma = len
        var start = pos
        var partEnd = comma
        while (start < partEnd && srcset[start].isWhitespace()) start++
        while (partEnd > start && srcset[partEnd - 1].isWhitespace()) partEnd--
        pos = comma + 1
        if (start >= partEnd) continue
        var urlEnd = start
        while (urlEnd < partEnd && !srcset[urlEnd].isWhitespace()) urlEnd++
        val raw = srcset.substring(start, urlEnd)
        val url = absoluteUrl(base, raw) ?: continue
        if (penaltyForFormat(url) < 0) continue
        var dStart = urlEnd
        while (dStart < partEnd && srcset[dStart].isWhitespace()) dStart++
        var dEnd = dStart
        while (dEnd < partEnd && !srcset[dEnd].isWhitespace()) dEnd++
        val descriptor = if (dStart < dEnd) srcset.substring(dStart, dEnd).lowercase() else ""
        val inferred = inferImageWidth(url, policy)
        val widthFromW = if (descriptor.endsWith("w")) descriptor.dropLast(1).toIntOrNull() else null
        val width: Int
        val known: Boolean
        when {
            widthFromW != null -> {
                width = widthFromW
                known = true
            }

            descriptor.endsWith("x") -> {
                val scale = descriptor.dropLast(1).toDoubleOrNull() ?: 1.0
                width = if (inferred != null) (inferred * scale).toInt() else 500
                known = inferred != null
            }

            else -> {
                width = inferred ?: 500
                known = inferred != null
            }
        }
        out.add(ImageCandidate(url, width, formatRank(url), known))
    }
    return out
}

/** Best image URL inside [element] (picture/sources/img) close to [targetWidth]. */
fun imageUrl(
    base: String,
    element: Element?,
    targetWidth: Int = COVER_TARGET_WIDTH,
    policy: ImagePolicyConfig = ImagePolicyConfig.EMPTY,
): String? {
    if (element == null) return null
    val candidates = ArrayList<ImageCandidate>()

    fun consider(raw: String?) {
        val url = absoluteUrl(base, raw) ?: return
        if (url.contains("placeholder", ignoreCase = true)) return
        if (penaltyForFormat(url) < 0) return
        val inferred = inferImageWidth(url, policy)
        candidates.add(
            ImageCandidate(
                url = url,
                width = inferred ?: targetWidth,
                formatRank = formatRank(url),
                knownWidth = inferred != null,
            )
        )
    }

    fun considerSrcset(srcset: String?) {
        candidates.addAll(srcsetCandidates(base, srcset, policy))
    }

    fun processImg(img: Element) {
        consider(img.attr("data-original"))
        consider(img.attr("src"))
        consider(img.attr("data-src"))
        considerSrcset(img.attr("srcset"))
        considerSrcset(img.attr("data-srcset"))
    }

    fun processSources(container: Element) {
        for (source in container.getElementsByTag("source")) {
            considerSrcset(source.attr("srcset"))
            considerSrcset(source.attr("data-srcset"))
        }
    }

    fun considerBackgroundImages(container: Element) {
        fun styleOf(el: Element) {
            if (!el.hasAttr("style")) return
            val url = BACKGROUND_IMAGE_REGEX.find(el.attr("style"))?.groupValues?.getOrNull(1)
            if (url != null) consider(url)
        }
        styleOf(container)
        for (el in container.select("[style*=background-image]")) styleOf(el)
    }

    fun processContainer(container: Element) {
        if (container.tagName() == "img") {
            processImg(container)
        } else {
            for (img in container.getElementsByTag("img")) processImg(img)
        }
        processSources(container)
        considerBackgroundImages(container)
    }

    processContainer(element)
    if (element.tagName() == "img") {
        val parent = element.parent()
        if (parent != null && parent.tagName() == "picture") {
            // The element itself was already processed above; only handle sibling imgs/sources.
            for (img in parent.getElementsByTag("img")) {
                if (img !== element) processImg(img)
            }
            processSources(parent)
        }
    }
    val best = chooseCandidate(candidates, targetWidth) ?: return null
    return policy.upgrade(best)
}
