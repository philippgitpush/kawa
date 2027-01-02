package com.philippgitpush.kawa.data

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import java.net.URI
import java.net.URLDecoder
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec


private val REDIRECT_LOCATION_REGEX = Regex("window\\.location\\.href\\s*=\\s*['\"]([^'\"]+)['\"]")
private val REDIRECT_REPLACE_REGEX = Regex("location\\.replace\\(\\s*['\"]([^'\"]+)['\"]")
private val JSON_SCRIPT_REGEX =
    Regex("<script\\s+type=[\"']application/json[\"']\\s*>(.*?)</script>", RegexOption.DOT_MATCHES_ALL)
private val VO_BASE_REGEX = Regex("var\\s+base\\s*=\\s*['\"]([^'\"]+)['\"]")
private val VIDMOLY_SOURCES_REGEX = Regex("sources:\\s*\\[\\{\\s*file:\\s*['\"]([^'\"]+)['\"]")
private val TRACKS_BLOCK_REGEX = Regex("tracks:\\s*\\[(.*?)\\]", RegexOption.DOT_MATCHES_ALL)
private val TRACK_OBJECT_REGEX = Regex("\\{[^}]*\\}")
private val TRACK_FILE_REGEX = Regex("file:\\s*['\"]([^'\"]+)['\"]")
private val TRACK_LABEL_REGEX = Regex("label:\\s*['\"]([^'\"]+)['\"]")
private val DOOD_MD5_REGEX = Regex("/pass_md5/[^'\"\\s<]+")
private val DOOD_TOKEN_REGEX = Regex("[?&]token=([A-Za-z0-9_-]+)")
private val DOOD_ID_REGEX = Regex("/(e|d)/([A-Za-z0-9]+)")
private val HLS_URL_REGEX = Regex("https?://[^'\"\\s<>]+?\\.m3u8[^'\"\\s<>]*")
private val MP4_URL_REGEX = Regex("https?://[^'\"\\s<>]+?\\.mp4[^'\"\\s<>]*")
private val HTML_TITLE_REGEX =
    Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
private val FRAME_BRIDGE_TOKEN_REGEX = Regex("(?:var|let|const)\\s+t\\s*=\\s*[\"']([^\"']+)[\"']")

fun isDdosGuardChallenge(html: String): Boolean {
    if (html.isBlank()) return false
    return html.contains("ddos-guard", ignoreCase = true) ||
            html.contains("Checking your browser before accessing", ignoreCase = true)
}

fun isCloudflareChallenge(html: String): Boolean {
    if (html.isBlank()) return false
    return html.contains("Just a moment", ignoreCase = true) ||
            html.contains("challenge-platform", ignoreCase = true) ||
            html.contains("cf-chl-", ignoreCase = true) ||
            html.contains("cf-turnstile", ignoreCase = true) ||
            html.contains("challenges.cloudflare.com", ignoreCase = true) ||
            html.contains("cf-browser-verification", ignoreCase = true) ||
            html.contains("challenge-running", ignoreCase = true) ||
            isDdosGuardChallenge(html)
}

/** Handles a configurable verification gate (Altcha proof-of-work, Turnstile/browser fallback). */
object GateHandler {
    suspend fun handle(
        html: String,
        finalUrl: String,
        baseUrl: String,
        episodeReferer: String,
        provider: String,
        cfg: GateConfig,
    ): String {
        extractRedirect(html, finalUrl, cfg.redirectPatterns)?.let { return it }
        handleFrameBridge(html, finalUrl, baseUrl, episodeReferer, cfg)?.let { return it }
        val doc by lazy { Jsoup.parse(html, finalUrl) }

        val form = cfg.formSelectors.firstNotNullOfOrNull { sel -> doc.selectFirst(sel) }
        val csrf = cleanText(form?.selectFirst(cfg.csrfInputSelector)?.attr("value"))
            ?: cleanText(doc.selectFirst(cfg.csrfMetaSelector)?.attr("content")).orEmpty()
        val tInput = form?.selectFirst(cfg.tokenInputSelector)?.attr("value").orEmpty()
        val urlToken = queryParam(finalUrl, cfg.tokenQueryParam).orEmpty()
        val tToken = tInput.ifBlank { urlToken }

        val tier = cleanText(doc.selectFirst(cfg.tierSelector)?.attr(cfg.tierAttr))
            .orEmpty().lowercase()
        val hasTurnstile = tier == cfg.turnstileTier.lowercase() ||
                cfg.turnstileMarkers.any { html.contains(it, ignoreCase = true) } ||
                (!tier.contains("altcha", ignoreCase = true) &&
                        cfg.turnstileNoAltchaMarker.isNotBlank() &&
                        html.contains(cfg.turnstileNoAltchaMarker, ignoreCase = true))
        val hasAltcha = tier == cfg.altchaTier.lowercase() ||
                (cfg.altchaMarker.isNotBlank() && html.contains(cfg.altchaMarker, ignoreCase = true))
        runCatching {
            android.util.Log.i(
                "KawaPlay",
                "gate tier=$tier turnstile=$hasTurnstile altcha=$hasAltcha form=${form != null} url=$finalUrl",
            )
        }

        if (hasTurnstile) {
            throw CaptchaRequiredException(finalUrl, episodeReferer, provider)
        }
        if (hasAltcha || form != null) {
            val altchaUrl = cleanText(doc.selectFirst(cfg.altchaUrlSelector)?.attr(cfg.altchaUrlAttr))
                ?: cfg.altchaDefaultUrl.replace("\${baseUrl}", baseUrl)
            val submitUrl = cfg.altchaSubmitUrl.replace("\${baseUrl}", baseUrl)
            val result = solveAltcha(
                altchaUrl,
                submitUrl,
                finalUrl,
                baseUrl,
                episodeReferer,
                csrf,
                tToken,
                cfg,
            )
            if (result != null) return result
            if (hasAltcha) throw CaptchaRequiredException(finalUrl, episodeReferer, provider)
        }
        throw SourceException(cfg.failureMessage.replace("\${provider}", provider))
    }

    private suspend fun handleFrameBridge(
        html: String,
        finalUrl: String,
        baseUrl: String,
        episodeReferer: String,
        cfg: GateConfig,
    ): String? {
        var pageHtml = html
        var pageUrl = finalUrl
        repeat(3) {
            if (!pageHtml.contains("frameBridge", ignoreCase = true)) return null
            val token = FRAME_BRIDGE_TOKEN_REGEX.find(pageHtml)?.groupValues?.getOrNull(1)?.trim()
            if (token.isNullOrBlank()) return null
            val episodeHtml = Net.getText(episodeReferer, referer = pageUrl)
            val doc = Jsoup.parse(episodeHtml, episodeReferer)
            val form = cfg.formSelectors.firstNotNullOfOrNull { doc.selectFirst(it) }
            val action = form?.attr("action")?.takeIf { it.isNotBlank() }
                ?.let { absoluteUrl(episodeReferer, it) }
                ?: cfg.altchaSubmitUrl.replace("\${baseUrl}", baseUrl)
            val csrf = cleanText(doc.selectFirst(cfg.csrfMetaSelector)?.attr("content"))
                ?: cleanText(form?.selectFirst(cfg.csrfInputSelector)?.attr("value")).orEmpty()
            if (csrf.isBlank()) return null
            val resp = Net.postForm(
                url = action,
                fields = mapOf("_token" to csrf, "t" to token),
                referer = episodeReferer,
                headers = mapOf("Origin" to originOf(baseUrl)),
                httpClient = Net.noRedirectClient,
            )
            val respUrl = resp.request.url.toString()
            val (location, body) = resp.use {
                it.header("Location") to it.body?.string().orEmpty()
            }
            if (!isSameHost(respUrl, baseUrl)) return respUrl
            val loc = location?.takeIf { it.isNotBlank() }?.let { absoluteUrl(action, it) }
            if (loc != null) {
                if (!isSameHost(loc, baseUrl)) return loc
                val next = Net.fetchRaw(loc, referer = episodeReferer)
                if (!isSameHost(next.finalUrl, baseUrl)) return next.finalUrl
                pageHtml = next.html
                pageUrl = next.finalUrl
                extractRedirect(pageHtml, pageUrl, cfg.redirectPatterns)?.let { return it }
                return@repeat
            }
            extractRedirect(body, action, cfg.redirectPatterns)?.let { return it }
            val nextToken = FRAME_BRIDGE_TOKEN_REGEX.find(body)?.groupValues?.getOrNull(1)?.trim()
            if (nextToken.isNullOrBlank() || nextToken == token) return null
            pageHtml = body
            pageUrl = action
        }
        return null
    }

    private suspend fun solveAltcha(
        altchaUrl: String,
        submitUrl: String,
        finalUrl: String,
        baseUrl: String,
        episodeReferer: String,
        csrf: String,
        tToken: String,
        cfg: GateConfig,
    ): String? {
        if (csrf.isBlank() || tToken.isBlank()) return null
        return runCatchingSafe {
            val body = Net.getText(
                altchaUrl,
                referer = finalUrl,
                headers = mapOf(
                    "Accept" to "application/json",
                    "X-Requested-With" to "XMLHttpRequest",
                ),
            )
            val o = JSONObject(body)
            val algorithm = o.optString("algorithm", "SHA-256")
            val challenge = o.optString("challenge")
            val salt = o.optString("salt")
            val signature = o.optString("signature")
            val maxNumber = o.optLong("maxnumber", 100_000L).coerceIn(1_000L, 2_000_000L)
            val number = withContext(Dispatchers.Default) { solveAltchaPow(salt, challenge, maxNumber) } ?: return null
            val payload = JSONObject().apply {
                put("algorithm", algorithm)
                put("challenge", challenge)
                put("number", number)
                put("salt", salt)
                put("signature", signature)
            }.toString()
            val encoded = Base64.encodeToString(payload.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
            val resp = Net.postForm(
                url = submitUrl,
                fields = mapOf("_token" to csrf, "t" to tToken, "altcha" to encoded),
                referer = episodeReferer,
                headers = mapOf("Origin" to originOf(baseUrl)),
            )
            val (respFinalUrl, respHtml) = resp.use {
                it.request.url.toString() to it.body?.string().orEmpty()
            }
            if (!isSameHost(respFinalUrl, baseUrl)) return respFinalUrl
            extractRedirect(respHtml, respFinalUrl, cfg.redirectPatterns)?.let { next ->
                if (!isSameHost(next, baseUrl)) return next
            }
            null
        }.getOrNull()
    }

    private fun solveAltchaPow(salt: String, target: String, maxNumber: Long): Long? {
        if (salt.isBlank() || target.isBlank()) return null
        val md = MessageDigest.getInstance("SHA-256")
        val saltBytes = salt.toByteArray(Charsets.UTF_8)
        val targetBytes = if (target.length == 64) decodeLowerHex(target) else null
        val hexDigits = "0123456789abcdef"
        val numberBytes = ByteArray(20)
        val digestBuf = ByteArray(32)
        for (i in 0L..maxNumber) {
            md.reset()
            md.update(saltBytes)
            val len = writeDecimalBytes(i, numberBytes)
            md.update(numberBytes, 0, len)
            val read = md.digest(digestBuf, 0, digestBuf.size)
            if (targetBytes != null) {
                if (read == targetBytes.size && digestBuf.contentEquals(targetBytes)) return i
            } else {
                if (target.length != read * 2) continue
                var match = true
                for (b in 0 until read) {
                    val v = digestBuf[b].toInt() and 0xFF
                    if (hexDigits[v ushr 4] != target[b * 2] || hexDigits[v and 0x0F] != target[b * 2 + 1]) {
                        match = false
                        break
                    }
                }
                if (match) return i
            }
        }
        return null
    }

    private fun decodeLowerHex(value: String): ByteArray? {
        val out = ByteArray(value.length / 2)
        for (i in out.indices) {
            val hi = lowerHexValue(value[i * 2])
            val lo = lowerHexValue(value[i * 2 + 1])
            if (hi < 0 || lo < 0) return null
            out[i] = ((hi shl 4) or lo).toByte()
        }
        return out
    }

    private fun lowerHexValue(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        in 'a'..'f' -> c - 'a' + 10
        else -> -1
    }

    private fun writeDecimalBytes(value: Long, out: ByteArray): Int {
        if (value == 0L) {
            out[0] = '0'.code.toByte()
            return 1
        }
        var v = value
        var idx = out.size
        while (v > 0) {
            idx--
            out[idx] = ('0'.code + (v % 10).toInt()).toByte()
            v /= 10
        }
        val len = out.size - idx
        if (idx > 0) System.arraycopy(out, idx, out, 0, len)
        return len
    }

    private fun extractRedirect(
        html: String,
        base: String,
        patterns: List<RedirectPatternConfig>,
    ): String? {
        fun accept(candidate: String?): String? {
            if (candidate == null) return null
            val abs = absoluteUrl(base, candidate.trim()) ?: return null
            return if (!isSameHost(abs, base)) abs else null
        }
        // Check all patterns in order: a same-host match must not hide a later external one.
        for (pattern in patterns) {
            val regex = runCatching { Regex(pattern.regex) }.getOrNull() ?: continue
            val match = regex.find(html) ?: continue
            val value = match.groupValues.getOrNull(pattern.group) ?: continue
            accept(value)?.let { return it }
        }
        return null
    }
}

fun originOf(url: String): String = runCatching {
    val u = URI(url)
    "${u.scheme}://${u.host}"
}.getOrDefault(url.trimEnd('/'))

fun isSameHost(url: String, other: String): Boolean {
    val a = runCatching { URI(url).host }.getOrNull()?.lowercase() ?: return false
    val b = runCatching { URI(other).host }.getOrNull()?.lowercase() ?: return false
    return a == b || a.endsWith(".$b") || b.endsWith(".$a")
}

fun queryParam(url: String, name: String): String? = runCatching {
    val qStart = url.indexOf('?')
    if (qStart < 0) return null
    var start = qStart + 1
    val len = url.length
    var end = url.indexOf('#', start)
    if (end < 0) end = len
    while (start < end) {
        var amp = url.indexOf('&', start)
        if (amp < 0 || amp > end) amp = end
        val eq = url.indexOf('=', start)
        if (eq in start until amp) {
            if (eq - start == name.length && url.regionMatches(start, name, 0, name.length)) {
                val raw = url.substring(eq + 1, amp)
                return URLDecoder.decode(raw, "UTF-8")
            }
        } else if (amp - start == name.length && url.regionMatches(start, name, 0, name.length)) {
            return ""
        }
        start = amp + 1
    }
    null
}.getOrNull()

/** Resolves player pages and embeds to media URLs and playback metadata. */
object Hosts {
    private const val MAX_IFRAME_DEPTH = 3
    private const val MAX_OBJECT_LITERAL_CHARS = 200_000

    private fun hostHeaders(referer: String?, extra: Map<String, String> = emptyMap()): Map<String, String> {
        val headers = LinkedHashMap<String, String>()
        if (!referer.isNullOrBlank()) headers["Referer"] = referer
        headers["User-Agent"] = Net.UA
        headers["Accept"] = "*/*"
        // Some media CDNs answer 403 when Accept-Language is missing.
        headers["Accept-Language"] = "de-DE,de;q=0.9,en;q=0.6"
        headers.putAll(extra)
        return headers
    }

    private fun isDirectMediaUrl(url: String): Boolean {
        val path = runCatching { URI(url).path }.getOrNull()?.lowercase().orEmpty()
        return path.contains(".m3u8") || path.contains(".mp4")
    }

    suspend fun resolve(
        url: String,
        referer: String?,
        provider: String,
        hostHandlers: List<HostHandlerConfig> = emptyList(),
    ): ResolvedStream = resolveInternal(url, referer, provider, hostHandlers, 0, HashSet())

    private suspend fun resolveInternal(
        url: String,
        referer: String?,
        provider: String,
        hostHandlers: List<HostHandlerConfig>,
        depth: Int,
        visited: MutableSet<String>,
    ): ResolvedStream {
        if (!isRemoteHttpUrl(url)) throw SourceException(
            "$provider: ${
                t("stream.invalid_address")
            }"
        )
        if (!visited.add(url.trim().substringBefore('#'))) throw SourceException(
            "$provider: ${
                t("stream.invalid_address")
            }"
        )
        val host = runCatching { URI(url).host?.lowercase() }.getOrNull().orEmpty()
        WebBridge.resolve(url)?.let { bridged ->
            if (isHttpUrl(bridged.url)) {
                runCatching { android.util.Log.i("KawaPlay", "hosts using webview stream for $url") }
                return validateStream(bridged, provider)
            }
        }
        if (isDirectMediaUrl(url)) {
            return validateStream(
                ResolvedStream(
                    url = url,
                    headers = hostHeaders(referer),
                    isHls = url.substringBefore('?').contains(".m3u8", ignoreCase = true),
                ),
                provider,
            )
        }
        runCatching { android.util.Log.i("KawaPlay", "hosts resolve host=$host url=$url provider=$provider") }
        val hinted = hostHandlers.firstOrNull { host.contains(it.contains.lowercase(), ignoreCase = true) }
            ?.handler?.lowercase()
        val action = when (hinted) {
            "voe", "vidmoly", "dood", "filemoon", "packed", "streamtape", "gupload",
            "firestream", "flyfile", "vidara", "generic" -> hinted

            else -> when {
                host.contains("voe.") || host.contains("jilliandescribe") || host.contains("allisonargueworker") ||
                        host.contains("michelewrongrise") -> "voe"

                host.contains("vidmoly") -> "vidmoly"
                host.contains("dood") || host.contains("playmogo") || host.contains("dsvplay") ||
                        host.contains("myvidplay") || host.contains("do7go") || host.contains("d000d") ||
                        host.contains("vide0.net") || host.contains("doodstream") -> "dood"

                host.contains("filemoon") || host.contains("byse") || host.contains("bxpway") -> "filemoon"
                host.contains("streamtape") -> "streamtape"
                host.contains("gupload") -> "gupload"
                host.contains("firestream") || host.contains("firefreestream") -> "firestream"
                host.contains("flyf.") || host.contains("flyfile") -> "flyfile"
                host.contains("vidara.") -> "vidara"
                else -> "generic"
            }
        }
        val resolved = try {
            when (action) {
                "voe" -> resolveVoe(url, referer, provider)
                "vidmoly" -> resolveVidmoly(url, referer, provider)
                "dood" -> resolveDood(url, referer, provider)
                "filemoon" -> resolveFilemoon(url, referer, provider)
                "packed" -> resolvePacked(url, referer, provider)
                "streamtape" -> resolveStreamtape(url, referer, provider)
                "gupload" -> resolveGupload(url, referer, provider)
                "firestream" -> resolveFirestream(url, referer, provider)
                "flyfile" -> resolveFlyFile(url, referer, provider)
                "vidara" -> resolveVidara(url, referer, provider)
                else -> resolveGeneric(url, referer, provider, depth, visited)
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: CaptchaRequiredException) {
            throw e
        } catch (e: SourceException) {
            throw e
        } catch (e: Exception) {
            throw SourceException(
                "$provider: ${
                    e.message ?: t("common.stream_load_failed")
                }", e
            )
        }
        return validateStream(resolved, provider)
    }

    private fun validateStream(stream: ResolvedStream, provider: String): ResolvedStream {
        val url = stream.url.trim()
        if (!isRemoteHttpUrl(url)) throw SourceException("$provider: ${t("stream.invalid_url")}")
        return stream.copy(
            url = url,
            subtitles = stream.subtitles.filter { isRemoteHttpUrl(it.url) },
            thumbnail = stream.thumbnail?.takeIf { isRemoteHttpUrl(it) },
        )
    }

    // ------------------------------------------------------------------ embed data

    private suspend fun resolveVoe(url: String, referer: String?, provider: String): ResolvedStream {
        var current = url
        var page = Net.fetchRaw(current, referer = referer, httpClient = Net.hostClient)
        for (i in 0 until 5) {
            if (page.html.contains("type=\"application/json\"") || page.html.contains("type='application/json'")) break
            val js = REDIRECT_LOCATION_REGEX.find(page.html)?.groupValues?.get(1)
                ?: REDIRECT_REPLACE_REGEX.find(page.html)?.groupValues?.get(1)
                ?: break
            val next = absoluteUrl(page.finalUrl, js) ?: break
            if (next == current) break
            if (!isRemoteHttpUrl(next)) throw SourceException("$provider: ${t("stream.invalid_address")}")
            current = next
            page = Net.fetchRaw(current, referer = referer, httpClient = Net.hostClient)
        }
        if (isCloudflareChallenge(page.html)) throw CaptchaRequiredException(current, referer, provider)

        val json = JSON_SCRIPT_REGEX
            .findAll(page.html)
            .mapNotNull { VoeDecoder.decode(it.groupValues[1].trim()) }
            .firstOrNull { it.has("source") || it.has("captions") }
            ?: throw SourceException(t("resolution.playback_data_missing"))

        val source = json.optString("source")
            .ifBlank { throw SourceException(t("resolution.no_stream_url")) }
        val base = VO_BASE_REGEX.find(page.html)?.groupValues?.get(1).orEmpty()
        val subtitles = ArrayList<SubtitleTrack>()
        val captions = json.optJSONArray("captions")
        if (captions != null) {
            for (i in 0 until captions.length()) {
                val c = captions.optJSONObject(i) ?: continue
                val file = c.optString("file")
                val label = c.optString("label").ifBlank { t("common.subtitles") }
                val full = absoluteUrl(page.finalUrl, file)
                    ?: absoluteUrl(base.ifBlank { page.finalUrl }, file)
                    ?: continue
                subtitles.add(SubtitleTrack(full, label, languageFromLabel(label)))
            }
        }
        val thumb = json.optString("thumbnail").takeIf { it.startsWith("http") }
        return ResolvedStream(
            url = source,
            headers = mapOf("Referer" to page.finalUrl, "User-Agent" to Net.UA),
            isHls = source.contains(".m3u8") || source.contains("/hls"),
            subtitles = subtitles,
            thumbnail = thumb,
        )
    }

    // -------------------------------------------------------------- iframe page

    private suspend fun resolveVidmoly(url: String, referer: String?, provider: String): ResolvedStream {
        val page = Net.fetchRaw(url, referer = referer ?: "https://vidmoly.to/", httpClient = Net.hostClient)
        if (isCloudflareChallenge(page.html)) throw CaptchaRequiredException(url, referer, provider)
        val match = VIDMOLY_SOURCES_REGEX.find(page.html)
            ?: throw SourceException(t("resolution.no_stream_url"))
        val subtitles = ArrayList<SubtitleTrack>()
        val tracksBlock = TRACKS_BLOCK_REGEX.find(page.html)?.groupValues?.get(1).orEmpty()
        for (track in TRACK_OBJECT_REGEX.findAll(tracksBlock)) {
            val t = track.value
            val file = TRACK_FILE_REGEX.find(t)?.groupValues?.get(1) ?: continue
            val label = TRACK_LABEL_REGEX.find(t)?.groupValues?.get(1) ?: t("common.subtitles")
            val full = absoluteUrl(page.finalUrl, file) ?: continue
            subtitles.add(SubtitleTrack(full, label, languageFromLabel(label)))
        }
        return ResolvedStream(
            url = match.groupValues[1],
            headers = mapOf("Referer" to page.finalUrl, "User-Agent" to Net.UA),
            isHls = match.groupValues[1].contains(".m3u8"),
            subtitles = subtitles,
        )
    }

    // ----------------------------------------------------------- embed redirect

    private suspend fun resolveDood(url: String, referer: String?, provider: String): ResolvedStream {
        val embedUrl = url.replace("/d/", "/e/")
        WebBridge.resolve(embedUrl)?.let { bridged ->
            runCatching { android.util.Log.i("KawaPlay", "dood using webview stream for $embedUrl") }
            return bridged
        }
        val page = Net.fetchRaw(embedUrl, referer = referer, httpClient = Net.hostClient)
        val challenge = isCloudflareChallenge(page.html)
        runCatching {
            val title = HTML_TITLE_REGEX.find(page.html)?.groupValues?.get(1)?.let(::cleanText).orEmpty()
            android.util.Log.i(
                "KawaPlay",
                "dood code=${page.code} len=${page.html.length} challenge=$challenge final=${page.finalUrl} title=${
                    title.take(
                        80
                    )
                }",
            )
        }
        if (page.code == 403 || page.code == 503 || challenge) {
            val finalEmbed = page.finalUrl.ifBlank { embedUrl }
            if (finalEmbed != embedUrl) {
                WebBridge.resolve(finalEmbed)?.let { bridged ->
                    runCatching { android.util.Log.i("KawaPlay", "dood using webview stream for $finalEmbed") }
                    return bridged
                }
            }
            throw CaptchaRequiredException(finalEmbed, referer, provider)
        }
        val html = page.html
        val md5Path = DOOD_MD5_REGEX.find(html)?.value
            ?: throw SourceException("$provider: ${t("stream.not_found")}")
        val finalUrl = page.finalUrl
        val base = originOf(finalUrl)
        val md5Url = absoluteUrl(finalUrl, md5Path) ?: (base + md5Path)
        val prefix = Net.getText(
            md5Url,
            referer = finalUrl,
            headers = mapOf("Accept" to "*/*", "Range" to "bytes=0-"),
        ).trim()
        if (!isRemoteHttpUrl(prefix)) throw SourceException(
            "$provider: ${
                t("stream.url_invalid")
            }"
        )
        val token = DOOD_TOKEN_REGEX.find(html)?.groupValues?.get(1)
            ?: md5Path.substringAfterLast("/")
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"
        val hash = buildString { repeat(10) { append(alphabet.random()) } }
        val videoUrl = prefix + hash + "?token=$token&expiry=" + System.currentTimeMillis()
        return ResolvedStream(
            url = videoUrl,
            headers = mapOf("Referer" to finalUrl, "User-Agent" to Net.UA, "Accept" to "*/*"),
            isHls = false,
        )
    }

    // ------------------------------------------------- embed player API

    private suspend fun resolveFilemoon(url: String, referer: String?, provider: String): ResolvedStream {
        val idMatch = DOOD_ID_REGEX.find(url)
            ?: throw SourceException("$provider: ${t("resolution.invalid_link")}")
        val linkType = idMatch.groupValues[1]
        val videoId = idMatch.groupValues[2]
        val origin = originOf(url)
        val apiPrefix = if (linkType == "e") "embed/" else ""
        val embedParent = url

        val detailsBody = Net.getText(
            "$origin/api/videos/$videoId/${apiPrefix}details",
            referer = embedParent,
            headers = mapOf("Accept" to "*/*", "X-Embed-Parent" to embedParent),
            httpClient = Net.hostClient,
        )
        val details = runCatching { JSONObject(detailsBody) }.getOrNull()
            ?: throw CaptchaRequiredException(embedParent, referer, provider)
        val embedFrame = details.optString("embed_frame_url")
            .ifBlank { throw SourceException("$provider: ${t("resolution.embed_address_missing")}") }
        val embedOrigin = originOf(embedFrame)
        val directBase = details.optString("direct_base_url").trim().trimEnd('/')
            .takeIf { it.isNotBlank() } ?: embedOrigin

        var captchaRequired = false
        runCatching {
            val settingsBody = Net.getText(
                "$embedOrigin/api/videos/$videoId/embed/settings",
                referer = embedFrame,
                headers = mapOf("Accept" to "*/*", "X-Embed-Parent" to embedParent),
                httpClient = Net.hostClient,
            )
            captchaRequired = JSONObject(settingsBody).optBoolean("captcha_required", false)
        }
        runCatching {
            android.util.Log.i(
                "KawaPlay",
                "filemoon details embed=$embedFrame direct=$directBase captcha=$captchaRequired",
            )
        }

        // The direct playback API is served from a dedicated origin that requires browser-like
        // proof-of-humanity headers: a waiting period between challenge and attestation, a
        // consistent client fingerprint (the server rejects requests without a timezone), and
        // the direct API envelope (Content-Type text/plain with {headers, body}).
        val challengeStarted = System.currentTimeMillis()
        val challengeResp = Net.postEmpty(
            url = "$directBase/api/videos/access/challenge",
            referer = embedFrame,
            headers = mapOf("Origin" to embedOrigin, "Accept" to "*/*"),
            httpClient = Net.hostClient,
        )
        val challengeCode = challengeResp.code
        val challengeBody = challengeResp.use { it.body?.string().orEmpty() }
        val challengeJson = runCatching { JSONObject(challengeBody) }.getOrNull()
        val challengeId = challengeJson?.optString("challenge_id").orEmpty()
        val nonce = challengeJson?.optString("nonce").orEmpty()
        if (challengeId.isBlank() || nonce.isBlank()) {
            if (challengeCode == 403 || challengeCode == 429 || challengeCode == 428) {
                throw CaptchaRequiredException(embedFrame, referer, provider)
            }
            throw SourceException("$provider: ${t("resolution.challenge_failed")}")
        }
        delay(160)

        val attestation = generateAttestation(nonce)
        val client = JSONObject().apply {
            put("user_agent", Net.UA)
            put("architecture", "arm")
            put("bitness", "64")
            put("platform", "Android")
            put("platform_version", "14")
            put("model", "Pixel 8")
            put("pixel_ratio", 2.625)
            put("screen_width", 412)
            put("screen_height", 915)
            put("color_depth", 24)
            put("languages", JSONArray().put("de-DE").put("en-US"))
            put("timezone", java.util.TimeZone.getDefault().id)
            put("hardware_concurrency", Runtime.getRuntime().availableProcessors().coerceIn(1, 16))
            put("device_memory", 4)
            put("touch_points", 1)
            put("pointer_type", "coarse,touch")
        }
        val attestPayload = JSONObject().apply {
            put("purpose", "watch")
            put("viewer_id", "")
            put("device_id", "")
            put("challenge_id", challengeId)
            put("nonce", nonce)
            put("signature", attestation.first)
            put("public_key", attestation.second)
            put("client", client)
            put("storage", JSONObject())
            put("attributes", JSONObject().put("entropy", "high"))
        }
        val attestEnvelope = JSONObject().apply {
            put("headers", JSONObject())
            put("body", attestPayload)
        }
        val waited = (System.currentTimeMillis() - challengeStarted).coerceAtLeast(100L)
        val attestResp = Net.postText(
            url = "$directBase/api/videos/access/attest?waited=$waited",
            body = attestEnvelope.toString(),
            contentType = "text/plain",
            referer = embedFrame,
            headers = mapOf("Origin" to embedOrigin, "Accept" to "*/*"),
            httpClient = Net.hostClient,
        )
        val attestCode = attestResp.code
        val attestBody = attestResp.use { it.body?.string().orEmpty() }
        val attestJson = runCatching { JSONObject(attestBody) }.getOrNull()
        val attestToken = attestJson?.optString("token").orEmpty()
        if (attestToken.isBlank()) {
            runCatching {
                android.util.Log.i("KawaPlay", "filemoon attest failed code=$attestCode body=${attestBody.take(160)}")
            }
            if (attestCode == 403 || attestCode == 429 || attestCode == 428) {
                throw CaptchaRequiredException(embedFrame, referer, provider)
            }
            throw SourceException("$provider: ${t("resolution.attest_failed")}")
        }
        val viewerId = attestJson?.optString("viewer_id").orEmpty()
        val deviceId = attestJson?.optString("device_id").orEmpty()
        val confidence = attestJson?.opt("confidence") as? Number ?: 0.0
        val tokenPayload = runCatching {
            JSONObject(String(b64UrlDecode(attestToken.substringBefore('.')), Charsets.UTF_8))
        }.getOrNull()
        val browserVerified = tokenPayload?.optJSONObject("tls") != null
        if (!browserVerified) {
            // Request browser verification rather than treating a placeholder as playable media.
            throw CaptchaRequiredException(embedParent, referer, provider)
        }

        val fingerprint = JSONObject().apply {
            put("token", attestToken)
            put("viewer_id", viewerId)
            put("device_id", deviceId)
            put("confidence", confidence)
        }
        val playbackHeaders = mapOf(
            "Origin" to embedOrigin,
            "X-Embed-Parent" to embedParent,
            "Accept" to "*/*",
        )

        var captchaToken: String? = null
        if (captchaRequired) {
            val captchaResp = Net.postJson(
                url = "$embedOrigin/api/videos/$videoId/embed/captcha",
                json = JSONObject().put("fingerprint", fingerprint).toString(),
                referer = embedFrame,
                headers = playbackHeaders,
                httpClient = Net.hostClient,
            )
            val capCode = captchaResp.code
            val capBody = captchaResp.use { it.body?.string().orEmpty() }
            val capJson = runCatching { JSONObject(capBody) }.getOrNull()
                ?: run {
                    if (capCode == 403 || capCode == 429 || capCode == 428) {
                        throw CaptchaRequiredException(embedFrame, referer, provider)
                    }
                    throw SourceException("$provider: ${t("resolution.captcha_verification_failed")}")
                }
            if (capJson.optBoolean("picture", false)) {
                // An image-selection CAPTCHA cannot be solved automatically.
                throw CaptchaRequiredException(embedFrame, referer, provider)
            }
            val powNonce = capJson.optString("pow_nonce")
            val difficulty = capJson.optInt("pow_difficulty", 12)
            val powToken = capJson.optString("pow_token")
            if (powNonce.isBlank() || powToken.isBlank()) throw SourceException(
                "$provider: ${
                    t("resolution.proof_of_work_missing")
                }"
            )
            val solution = solvePowAsync(powNonce, difficulty)
            val verifyResp = Net.postJson(
                url = "$embedOrigin/api/videos/$videoId/embed/captcha/verify",
                json = JSONObject().apply {
                    put("pow_token", powToken)
                    put("solution", solution)
                    put("fingerprint", fingerprint)
                }.toString(),
                referer = embedFrame,
                headers = playbackHeaders,
                httpClient = Net.hostClient,
            )
            val verifyBody = verifyResp.use { it.body?.string().orEmpty() }
            val verifyJson = runCatching { JSONObject(verifyBody) }.getOrNull()
            val captchaTokenValue = verifyJson?.optString("token").orEmpty()
            val status = verifyJson?.optString("status").orEmpty()
            runCatching {
                android.util.Log.i(
                    "KawaPlay",
                    "filemoon captcha status=$status difficulty=$difficulty solution=$solution token=${captchaTokenValue.isNotBlank()}",
                )
            }
            if (status != "ok" || captchaTokenValue.isBlank()) throw SourceException(
                "$provider: ${
                    t("resolution.captcha_verification_failed")
                }"
            )
            captchaToken = captchaTokenValue
        }

        val innerHeaders = JSONObject().apply {
            put("X-Embed-Parent", embedParent)
            if (!captchaToken.isNullOrBlank()) put("X-Captcha-Token", captchaToken)
        }
        val playbackEnvelope = JSONObject().apply {
            put("headers", innerHeaders)
            put("body", JSONObject().put("fingerprint", fingerprint))
        }
        val playbackResp = Net.postText(
            url = "$directBase/api/videos/$videoId/embed/playback?pass=loader",
            body = playbackEnvelope.toString(),
            contentType = "text/plain",
            referer = embedFrame,
            headers = mapOf("Origin" to embedOrigin, "Accept" to "*/*"),
            httpClient = Net.hostClient,
        )
        val playbackCode = playbackResp.code
        val playbackBody = playbackResp.use { it.body?.string().orEmpty() }
        val playbackJson = runCatching { JSONObject(playbackBody) }.getOrNull()
        val playback = playbackJson?.optJSONObject("playback")
            ?: run {
                runCatching {
                    android.util.Log.i(
                        "KawaPlay",
                        "filemoon playback failed code=$playbackCode body=${playbackBody.take(160)}"
                    )
                }
                if (playbackCode == 403 || playbackCode == 428) {
                    throw CaptchaRequiredException(embedFrame, referer, provider)
                }
                throw SourceException("$provider: ${t("resolution.playback_data_missing")}")
            }

        val decrypted = decryptPlayback(playback)
        val json = JSONObject(decrypted)
        val sources =
            json.optJSONArray("sources") ?: throw SourceException("$provider: ${t("source.none")}")
        val first = sources.optJSONObject(0) ?: throw SourceException("$provider: ${t("source.none")}")
        val streamUrl = first.optString("url")
            .ifBlank { first.optString("backup_url") }
            .ifBlank { first.optString("spare_url") }
            .ifBlank { throw SourceException("$provider: ${t("stream.no_url")}") }

        // A successful response may still point to a short preview. Duration is a heuristic.
        if (streamUrl.contains(".m3u8", ignoreCase = true)) {
            val seconds = HlsProbe.durationSeconds(streamUrl, referer = embedFrame)
            if (seconds != null && seconds < HlsProbe.MIN_FEATURE_SECONDS) {
                runCatching {
                    android.util.Log.i("KawaPlay", "filemoon decoy stream ${seconds}s, retrying via webview")
                }
                throw CaptchaRequiredException(embedParent, referer, provider)
            }
        }

        val subtitles = ArrayList<SubtitleTrack>()
        val subs = json.optJSONArray("subtitles") ?: json.optJSONArray("captions") ?: json.optJSONArray("tracks")
        if (subs != null) {
            for (i in 0 until subs.length()) {
                val s = subs.optJSONObject(i) ?: continue
                val file = s.optString("url")
                    .ifBlank { s.optString("file") }
                    .ifBlank { s.optString("src") }
                val label = s.optString("label")
                    .ifBlank { s.optString("language") }
                    .ifBlank { s.optString("name") }
                    .ifBlank { t("common.subtitles") }
                val full = absoluteUrl(embedFrame, file) ?: continue
                subtitles.add(SubtitleTrack(full, label, languageFromLabel(label)))
            }
        }

        return ResolvedStream(
            url = streamUrl,
            headers = mapOf(
                "Referer" to embedFrame,
                "Origin" to embedOrigin,
                "User-Agent" to Net.UA,
            ),
            isHls = streamUrl.contains(".m3u8"),
            subtitles = subtitles,
        )
    }

    private fun generateAttestation(nonce: String): Pair<String, JSONObject> {
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec("secp256r1"))
        val kp = kpg.generateKeyPair()
        val pub = kp.public as ECPublicKey
        val x = b64Url(pub.w.affineX.toByteArray().stripLeadingZero())
        val y = b64Url(pub.w.affineY.toByteArray().stripLeadingZero())
        val signer = Signature.getInstance("SHA256withECDSA")
        signer.initSign(kp.private)
        signer.update(nonce.toByteArray(Charsets.UTF_8))
        val der = signer.sign()
        val raw = derToRaw(der)
        val jwk = JSONObject().apply {
            put("crv", "P-256")
            put("ext", true)
            put("key_ops", JSONArray().put("verify"))
            put("kty", "EC")
            put("x", x)
            put("y", y)
        }
        return b64Url(raw) to jwk
    }

    private fun derToRaw(der: ByteArray): ByteArray {
        var offset = 2
        val rLen = der[offset + 1].toInt()
        val r = der.copyOfRange(offset + 2, offset + 2 + rLen).stripLeadingZero()
        offset += 2 + rLen
        val sLen = der[offset + 1].toInt()
        val s = der.copyOfRange(offset + 2, offset + 2 + sLen).stripLeadingZero()
        val raw = ByteArray(64)
        System.arraycopy(r, 0, raw, 32 - r.size, r.size)
        System.arraycopy(s, 0, raw, 64 - s.size, s.size)
        return raw
    }

    private fun ByteArray.stripLeadingZero(): ByteArray =
        if (isNotEmpty() && this[0] == 0.toByte()) copyOfRange(1, size) else this

    private fun decryptPlayback(data: JSONObject): String {
        val iv = b64UrlDecode(data.getString("iv"))
        val payload = b64UrlDecode(data.getString("payload"))
        val keyParts = data.optJSONArray("key_parts") ?: throw SourceException(t("resolution.key_missing"))
        val version = data.optString("version").toIntOrNull()
        val (p1, p2) = if (version != null && version in 1..20 && keyParts.length() >= 30) {
            Pair(
                b64UrlDecode(keyParts.getString(version - 1)),
                b64UrlDecode(keyParts.getString((31 - version) - 1)),
            )
        } else if (keyParts.length() >= 2) {
            Pair(b64UrlDecode(keyParts.getString(0)), b64UrlDecode(keyParts.getString(1)))
        } else {
            throw SourceException(t("resolution.too_few_key_parts"))
        }
        val key = ByteArray(p1.size + p2.size)
        System.arraycopy(p1, 0, key, 0, p1.size)
        System.arraycopy(p2, 0, key, p1.size, p2.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(payload), Charsets.UTF_8)
    }

    private fun b64Url(bytes: ByteArray): String =
        Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

    private fun b64UrlDecode(value: String): ByteArray {
        var s = value.replace('-', '+').replace('_', '/')
        while (s.length % 4 != 0) s += "="
        return Base64.decode(s, Base64.NO_WRAP)
    }

    // ------------------------------------------------------------- Generic

    private fun unescapeJsUrl(text: String): String = text
        .replace("\\/", "/")
        .replace("\\u002F", "/", ignoreCase = true)
        .replace("\\u0026", "&", ignoreCase = true)
        .replace("&amp;", "&")

    private fun extractPackedStream(unpacked: String): String? {
        val patterns = listOf(
            Regex("""sources\s*:\s*\[\s*\{[^}]*?file\s*:\s*['"]([^'"]+)['"]"""),
            Regex("""wurl\s*=\s*['"]([^'"]+)['"]"""),
            Regex("""['"]hls\d*['"]\s*:\s*["']([^"']+)["']"""),
            Regex("""file\s*:\s*['"](https?://[^'"]+|//[^'"]+)['"]"""),
        )
        for (pattern in patterns) {
            val match = pattern.find(unpacked) ?: continue
            val value = match.groupValues[1].trim()
            if (value.isNotBlank()) return value
        }
        return null
    }

    private suspend fun resolvePacked(url: String, referer: String?, provider: String): ResolvedStream {
        val page = Net.fetchRaw(url, referer = referer, httpClient = Net.hostClient)
        if (isCloudflareChallenge(page.html)) throw CaptchaRequiredException(page.finalUrl, referer, provider)
        val html = page.html
        var source: String? = null
        for (match in Regex("eval\\(function\\(p,a,c,k,e,d\\)[\\s\\S]*?</script>").findAll(html)) {
            val block = match.value.substringBefore("</script>")
            val unpacked = JsUnpacker(block).unpack() ?: continue
            source = extractPackedStream(unpacked)
            if (source != null) break
        }
        if (source == null) {
            val start = html.indexOf("eval(function(p,a,c,k,e,d)")
            if (start >= 0) {
                val end = html.indexOf("</script>", start).let { if (it < 0) html.length else it }
                JsUnpacker(html.substring(start, end)).unpack()?.let { source = extractPackedStream(it) }
            }
        }
        if (source.isNullOrBlank()) {
            val decoded = unescapeJsUrl(html)
            source = HLS_URL_REGEX.find(decoded)?.value ?: MP4_URL_REGEX.find(decoded)?.value
        }
        if (source.isNullOrBlank()) throw SourceException(
            "$provider: ${
                t("resolution.provider_not_supported", provider)
            }"
        )
        val streamUrl = absoluteUrl(page.finalUrl, source)
            ?: if (source.startsWith("//")) "https:$source" else source
        if (!isHttpUrl(streamUrl)) throw SourceException("$provider: ${t("stream.invalid_url")}")
        return ResolvedStream(
            url = streamUrl,
            headers = hostHeaders(page.finalUrl),
            isHls = streamUrl.substringBefore('?').contains(".m3u8", ignoreCase = true),
        )
    }

    private suspend fun resolveStreamtape(url: String, referer: String?, provider: String): ResolvedStream {
        val page = Net.fetchRaw(url, referer = referer, httpClient = Net.hostClient)
        if (isCloudflareChallenge(page.html)) throw CaptchaRequiredException(page.finalUrl, referer, provider)
        val regex =
            Regex("""document\.getElementById\('botlink'\)\.innerHTML\s*=\s*['"]([^'"]+)['"]\s*\+\s*\(?['"]([^'"]+)['"]\)?\.substring\((\d+)\)""")
        val match = regex.find(page.html)
            ?: throw SourceException("$provider: ${t("stream.not_found")}")
        val head = match.groupValues[1]
        val tail = match.groupValues[2]
        val index = match.groupValues[3].toIntOrNull() ?: 0
        val suffix = if (index in 0..tail.length) tail.substring(index) else tail
        val raw = head + suffix
        val videoUrl = absoluteUrl(page.finalUrl, raw)
            ?: if (raw.startsWith("//")) "https:$raw" else raw
        if (!isRemoteHttpUrl(videoUrl)) throw SourceException("$provider: ${t("stream.invalid_address")}")
        val resp = Net.execute(Net.newRequest(videoUrl, referer = page.finalUrl), Net.hostClient)
        val finalUrl = resp.use { it.request.url.toString() }
        return ResolvedStream(
            url = finalUrl,
            headers = hostHeaders(page.finalUrl),
            isHls = finalUrl.substringBefore('?').contains(".m3u8", ignoreCase = true),
        )
    }

    private fun findObjectLiteralAfter(text: String, marker: String): String? {
        val markerIndex = text.indexOf(marker)
        if (markerIndex < 0) return null
        val start = text.indexOf('{', markerIndex)
        if (start < 0) return null
        var depth = 0
        var inString: Char? = null
        var escaped = false
        for (i in start until text.length) {
            if (i - start > MAX_OBJECT_LITERAL_CHARS) return null
            val c = text[i]
            if (inString != null) {
                when {
                    escaped -> escaped = false
                    c == '\\' -> escaped = true
                    c == inString -> inString = null
                }
            } else {
                when (c) {
                    '"', '\'' -> inString = c
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) return text.substring(start, i + 1)
                    }
                }
            }
        }
        return null
    }

    private fun decodeGuploadToken(token: String, key: String): String? = runCatching {
        if (key.isEmpty() || key.length > 256 || token.length > 65_536) return null
        val encoded = token.substringAfter('~')
        val bytes = Base64.decode(encoded, Base64.DEFAULT)
        if (bytes.size > 65_536) return null
        val sb = StringBuilder(bytes.size)
        for (i in bytes.indices) {
            sb.append(((bytes[i].toInt() and 0xFF) xor key[i % key.length].code).toChar())
        }
        sb.toString()
    }.getOrNull()

    private suspend fun resolveGupload(url: String, referer: String?, provider: String): ResolvedStream {
        val page = Net.fetchRaw(url, referer = referer, httpClient = Net.hostClient)
        if (isCloudflareChallenge(page.html)) throw CaptchaRequiredException(page.finalUrl, referer, provider)
        val html = page.html
        var videoUrl: String? = null
        for (marker in listOf("const config", "var config", "let config")) {
            val json = findObjectLiteralAfter(html, marker) ?: continue
            val value = runCatching { JSONObject(json).optString("videoUrl") }.getOrNull().orEmpty()
            if (value.isNotBlank()) {
                videoUrl = value
                break
            }
        }
        if (videoUrl == null) {
            val listMatch = Regex("""_p\s*=\s*\[([^\]]+)]""").find(html)
            val key = listMatch?.let { m ->
                Regex("""['"]([^'"]+)['"]""").findAll(m.groupValues[1])
                    .joinToString("") { it.groupValues[1] }
                    .takeIf { it.isNotEmpty() }
            }
            if (key != null) {
                for (tokenMatch in Regex("""[A-Za-z0-9+/=_-]+~[A-Za-z0-9+/=_-]+""").findAll(html)) {
                    val decoded = decodeGuploadToken(tokenMatch.value, key) ?: continue
                    val obj = runCatching { JSONObject(decoded) }.getOrNull() ?: continue
                    val value = obj.optString("videoUrl").takeIf { it.isNotBlank() } ?: continue
                    videoUrl = value
                    break
                }
            }
        }
        if (videoUrl.isNullOrBlank()) throw SourceException("$provider: ${t("stream.not_found")}")
        val finalUrl = absoluteUrl(page.finalUrl, videoUrl) ?: videoUrl
        return ResolvedStream(
            url = finalUrl,
            headers = hostHeaders(page.finalUrl),
            isHls = finalUrl.substringBefore('?').contains(".m3u8", ignoreCase = true),
        )
    }

    private suspend fun resolveFirestream(url: String, referer: String?, provider: String): ResolvedStream {
        val page = Net.fetchRaw(url, referer = referer, httpClient = Net.hostClient)
        if (isCloudflareChallenge(page.html)) throw CaptchaRequiredException(page.finalUrl, referer, provider)
        val doc = Jsoup.parse(page.html, page.finalUrl)
        val dataRaw = doc.selectFirst("script#video-data")?.data()?.trim().orEmpty()
        val root = runCatching { JSONObject(dataRaw) }.getOrNull()
            ?: throw SourceException("$provider: ${t("stream.not_found")}")
        val video = root.optJSONObject("video")
            ?: throw SourceException("$provider: ${t("stream.not_found")}")
        var source = video.optString("signedVideoUrl").takeIf { it.isNotBlank() }
            ?: video.optString("signedVideoSdUrl").takeIf { it.isNotBlank() }
        if (source == null) {
            val blob = doc.selectFirst("script#token-blob")?.data()?.trim().orEmpty()
            if (blob.isNotBlank()) {
                val slug = runCatching { URI(url).path }.getOrNull().orEmpty().trim('/').substringAfterLast('/')
                val origin = originOf(page.finalUrl)
                val resp = Net.postJson(
                    url = "$origin/api/videos/${encodePathSegment(slug)}/resolve",
                    json = JSONObject().put("blob", blob).toString(),
                    referer = page.finalUrl,
                    headers = mapOf("Origin" to origin, "Content-Type" to "application/json"),
                )
                val body = resp.use { it.body?.string().orEmpty() }
                val resolved = runCatching { JSONObject(body) }.getOrNull()
                source = resolved?.optString("signedVideoUrl")?.takeIf { it.isNotBlank() }
                    ?: resolved?.optString("signedVideoSdUrl")?.takeIf { it.isNotBlank() }
            }
        }
        if (source.isNullOrBlank()) throw SourceException("$provider: ${t("stream.not_found")}")
        val finalUrl = absoluteUrl(page.finalUrl, source) ?: source
        val subtitles = ArrayList<SubtitleTrack>()
        val origin = originOf(page.finalUrl)
        video.optJSONArray("subtitles")?.let { arr ->
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val file = obj.optString("url").ifBlank { obj.optString("file") }
                val full = absoluteUrl(origin, file) ?: continue
                val label = obj.optString("label").ifBlank { obj.optString("language") }
                    .ifBlank { t("common.subtitles") }
                subtitles.add(SubtitleTrack(full, label, languageFromLabel(label)))
            }
        }
        return ResolvedStream(
            url = finalUrl,
            headers = hostHeaders(page.finalUrl),
            isHls = finalUrl.substringBefore('?').contains(".m3u8", ignoreCase = true),
            subtitles = subtitles,
        )
    }

    private suspend fun resolveFlyFile(url: String, referer: String?, provider: String): ResolvedStream {
        val code = runCatching { URI(url).path }.getOrNull().orEmpty().trim('/').substringAfterLast('/')
        if (code.isBlank()) throw SourceException(
            "$provider: ${
                t("resolution.invalid_link")
            }"
        )
        val api = "https://api.flyfile.app/api"
        val safeCode = encodePathSegment(code)
        val headers = mapOf(
            "X-FlyFile-View" to "embed",
            "X-Embed-Referrer" to (referer ?: originOf(url)),
            "Accept" to "application/json, text/plain, */*",
        )
        val meta = Net.getText("$api/public/file/$safeCode", referer = url, headers = headers)
        runCatching { JSONObject(meta) }.getOrNull()
            ?: throw SourceException("$provider: ${t("stream.not_found")}")
        val assign = Net.getText(
            "$api/streaming/assign/$safeCode",
            referer = url,
            headers = headers + mapOf("X-Adblock-Detected" to "0"),
        )
        val json = JSONObject(assign)
        val data = json.optJSONObject("data") ?: json
        val host = data.optString("url").trimEnd('/')
        val token = data.optString("token")
        if (!isRemoteHttpUrl(host) || token.isBlank()) throw SourceException("$provider: ${t("stream.not_found")}")
        val finalUrl = "$host/hls/${encodePathSegment(token)}/master.m3u8"
        return ResolvedStream(
            url = finalUrl,
            headers = hostHeaders(url),
            isHls = true,
        )
    }

    private suspend fun resolveVidara(url: String, referer: String?, provider: String): ResolvedStream {
        val code = runCatching { URI(url).path }.getOrNull().orEmpty().trim('/').substringAfterLast('/')
        if (code.isBlank()) throw SourceException(
            "$provider: ${
                t("resolution.invalid_link")
            }"
        )
        val origin = originOf(url)
        val resp = Net.postJson(
            url = "$origin/api/stream",
            json = JSONObject().put("filecode", code).put("device", "web").toString(),
            referer = url,
            headers = mapOf("Origin" to origin, "Accept" to "application/json, text/plain, */*"),
        )
        val body = resp.use { it.body?.string().orEmpty() }
        val json = runCatching { JSONObject(body) }.getOrNull()
            ?: throw SourceException("$provider: ${t("stream.not_found")}")
        val stream = json.optString("streaming_url").takeIf { it.isNotBlank() }
            ?: throw SourceException("$provider: ${t("stream.not_found")}")
        val subtitles = ArrayList<SubtitleTrack>()
        json.optJSONArray("subtitles")?.let { arr ->
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val file = obj.optString("file_path")
                val full = absoluteUrl(url, file) ?: continue
                val label = obj.optString("language").ifBlank { t("common.subtitles") }
                subtitles.add(SubtitleTrack(full, label, languageFromLabel(label)))
            }
        }
        val finalUrl = absoluteUrl(url, stream) ?: stream
        return ResolvedStream(
            url = finalUrl,
            headers = hostHeaders(url),
            isHls = finalUrl.substringBefore('?').contains(".m3u8", ignoreCase = true),
            subtitles = subtitles,
        )
    }

    private suspend fun resolveGeneric(
        url: String,
        referer: String?,
        provider: String,
        depth: Int,
        visited: MutableSet<String>,
    ): ResolvedStream {
        val page = Net.fetchRaw(url, referer = referer, httpClient = Net.hostClient)
        if (isCloudflareChallenge(page.html)) throw CaptchaRequiredException(page.finalUrl, referer, provider)
        // Prefer the obfuscated JSON payload when the page includes one.
        JSON_SCRIPT_REGEX
            .findAll(page.html)
            .mapNotNull { VoeDecoder.decode(it.groupValues[1].trim()) }
            .firstOrNull { it.has("source") }
            ?.let { json ->
                val source = json.optString("source")
                if (source.isNotBlank()) {
                    return ResolvedStream(
                        url = source,
                        headers = hostHeaders(page.finalUrl),
                        isHls = source.contains(".m3u8"),
                    )
                }
            }
        val decoded = unescapeJsUrl(page.html)
        val hls = HLS_URL_REGEX.find(decoded)?.value
        if (hls != null) {
            return ResolvedStream(hls, hostHeaders(page.finalUrl), isHls = true)
        }
        val mp4 = MP4_URL_REGEX.find(decoded)?.value
        if (mp4 != null) {
            return ResolvedStream(mp4, hostHeaders(page.finalUrl), isHls = false)
        }
        val iframe = Jsoup.parse(page.html, page.finalUrl).selectFirst("iframe[src]")?.attr("src")
        if (!iframe.isNullOrBlank() && depth < MAX_IFRAME_DEPTH) {
            val next = absoluteUrl(page.finalUrl, iframe)
            if (next != null && !isSameHost(next, page.finalUrl)) {
                return resolveInternal(next, page.finalUrl, provider, emptyList(), depth + 1, visited)
            }
        }
        throw SourceException(t("resolution.provider_not_supported", provider))
    }

    private fun encodePathSegment(value: String): String =
        java.net.URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private fun languageFromLabel(label: String): String? = subtitleLanguageCode(null, label)

    // ----------------------------------------------------- proof-of-work solver

    private const val BE = 512
    private const val LT = BE - 1
    private const val DR = 2
    private const val LR = -1640531535
    private const val HR = -2048144777

    private fun rotl(t: Int, e: Int): Int = (t shl e) or (t ushr (32 - e))

    private fun writeDecimalBytes(value: Long, out: ByteArray): Int {
        if (value == 0L) {
            out[0] = '0'.code.toByte()
            return 1
        }
        var v = value
        var idx = out.size
        while (v > 0) {
            idx--
            out[idx] = ('0'.code + (v % 10).toInt()).toByte()
            v /= 10
        }
        val len = out.size - idx
        if (idx > 0) System.arraycopy(out, idx, out, 0, len)
        return len
    }

    private fun ye(t: IntArray) {
        t[0] = t[0] + t[1]
        t[3] = rotl(t[3] xor t[0], 16)
        t[2] = t[2] + t[3]
        t[1] = rotl(t[1] xor t[2], 12)
        t[0] = t[0] + t[1]
        t[3] = rotl(t[3] xor t[0], 8)
        t[2] = t[2] + t[3]
        t[1] = rotl(t[1] xor t[2], 7)
    }

    private fun gr(t: ByteArray, len: Int, e: IntArray, r: IntArray, n: IntArray): IntArray {
        e[0] = 1779033703
        e[1] = -1150833019
        e[2] = 1013904242
        e[3] = -1521486534
        for (i in 0 until len) {
            val b = t[i].toInt() and 0xFF
            e[0] = e[0] + b
            e[0] = rotl(e[0], 7)
            ye(e)
        }
        for (i in 0 until 8) ye(e)
        for (i in 0 until BE) {
            ye(e)
            r[i] = e[0] xor e[2]
        }
        for (i in 0 until DR) {
            for (s in 0 until BE) {
                val a = r[s] and LT
                var c = r[s] + r[a]
                c = rotl(c, 13)
                c = c xor (r[(s + 1) and LT] * LR)
                r[s] = c
                e[0] = e[0] xor c
                ye(e)
            }
        }
        val o = BE / 8
        for (i in 0 until 8) {
            ye(e)
            var s = e[0]
            val a = i * o
            for (c in 0 until o) {
                val d = r[a + c]
                s = s + d
                s = rotl(s, 5)
                s = s xor (d * HR)
            }
            n[i] = s xor e[2]
        }
        return n
    }

    private fun leadingZeros(t: IntArray): Int {
        var e = 0
        for (n in t) {
            if (n == 0) {
                e += 32
                continue
            }
            return e + Integer.numberOfLeadingZeros(n)
        }
        return e
    }

    private suspend fun solvePowAsync(nonce: String, difficulty: Int): String =
        withContext(Dispatchers.Default) {
            if (difficulty <= 0) return@withContext "0"
            val cores = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)
            val found = java.util.concurrent.atomic.AtomicReference<String?>(null)
            val prefixBytes = "$nonce:".toByteArray(Charsets.ISO_8859_1)
            val threads = (0 until cores).map { worker ->
                Thread {
                    var s = worker.toLong()
                    val buf = ByteArray(prefixBytes.size + 20)
                    System.arraycopy(prefixBytes, 0, buf, 0, prefixBytes.size)
                    val digits = ByteArray(20)
                    val e = IntArray(4)
                    val r = IntArray(BE)
                    val n = IntArray(8)
                    try {
                        while (found.get() == null && !Thread.currentThread().isInterrupted) {
                            val dLen = writeDecimalBytes(s, digits)
                            System.arraycopy(digits, 0, buf, prefixBytes.size, dLen)
                            val d = gr(buf, prefixBytes.size + dLen, e, r, n)
                            if (leadingZeros(d) >= difficulty) {
                                found.compareAndSet(null, s.toString())
                                break
                            }
                            s += cores
                        }
                    } catch (_: Throwable) {
                    }
                }.apply {
                    isDaemon = true
                    name = "kawa-pow-$worker"
                    start()
                }
            }
            try {
                val deadline = System.currentTimeMillis() + 45_000
                while (found.get() == null && System.currentTimeMillis() < deadline) {
                    kotlinx.coroutines.delay(20)
                }
                found.get() ?: throw SourceException(t("resolution.proof_of_work_timeout"))
            } finally {
                threads.forEach { runCatching { it.interrupt() } }
            }
        }
}

/** Decodes the obfuscated JSON payload embedded in hoster pages. */
object VoeDecoder {
    private val patterns = listOf("@$", "^^", "~@", "%?", "*~", "!!", "#&")

    fun decode(encoded: String): JSONObject? = runCatching {
        var s = rot13(encoded)
        for (p in patterns) s = s.replace(p, "_")
        s = s.replace("_", "")
        val step1 = decodeBase64(s)
        val step2Bytes = ByteArray(step1.size)
        for (i in step1.indices) {
            step2Bytes[step1.size - 1 - i] = (step1[i].toInt() - 3).toByte()
        }
        val step3 = String(decodeBase64(String(step2Bytes, Charsets.ISO_8859_1)), Charsets.UTF_8)
        JSONObject(step3)
    }.getOrNull()

    private fun decodeBase64(s: String): ByteArray {
        val cleaned = s.trim()
        val noNewlines = if (cleaned.indexOf('\n') >= 0 || cleaned.indexOf('\r') >= 0) {
            buildString(cleaned.length) {
                for (c in cleaned) if (c != '\n' && c != '\r') append(c)
            }
        } else {
            cleaned
        }
        return runCatching { Base64.decode(noNewlines, Base64.DEFAULT) }
            .getOrElse { Base64.decode(noNewlines, Base64.URL_SAFE) }
    }

    private fun rot13(input: String): String = buildString(input.length) {
        for (c in input) {
            append(
                when (c) {
                    in 'A'..'Z' -> ((c - 'A' + 13) % 26 + 'A'.code).toChar()
                    in 'a'..'z' -> ((c - 'a' + 13) % 26 + 'a'.code).toChar()
                    else -> c
                }
            )
        }
    }
}
