package com.philippgitpush.kawa.data

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.text.Normalizer
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal data class OnlineSubtitle(val language: String, val variant: Int, val release: String, val url: String)
internal data class SubtitleLine(val startMs: Long, val endMs: Long, val text: String)

internal object OnlineSubtitles {
    private const val MAX_BYTES = 2L * 1024 * 1024
    private const val PER_LANGUAGE = 4
    private val client by lazy {
        OkHttpClient.Builder()
            .cookieJar(CookieJar.NO_COOKIES)
            .followRedirects(false)
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .callTimeout(12, TimeUnit.SECONDS)
            .build()
    }

    private val codes = mapOf(
        "deu" to "de", "ger" to "de", "eng" to "en", "fra" to "fr", "fre" to "fr",
        "spa" to "es", "ita" to "it", "por" to "pt", "pob" to "pt", "nld" to "nl",
        "dut" to "nl", "pol" to "pl", "tur" to "tr", "ara" to "ar", "hin" to "hi",
        "jpn" to "ja", "kor" to "ko", "zho" to "zh", "chi" to "zh", "zhc" to "zh",
        "zht" to "zh", "rus" to "ru", "ukr" to "uk", "swe" to "sv", "dan" to "da",
        "nor" to "no", "nob" to "no", "nno" to "no", "fin" to "fi",
    )

    private fun language(raw: String): String {
        val code = raw.trim().lowercase().substringBefore('-').substringBefore('_')
        return codes[code] ?: code
    }

    private val yearSuffix = Regex("""\s*[\[(]((?:19|20)\d{2})[\])]$""")
    private val imdbId = Regex("tt[0-9]{7,12}")
    private val punctuation = Regex("""[^\p{L}\p{N}]""")
    private fun normalized(title: String) = Normalizer.normalize(title.lowercase(), Normalizer.Form.NFD)
        .replace(punctuation, "")

    private suspend fun resolve(title: String, type: String): String? {
        val year = yearSuffix.find(title)?.groupValues?.get(1)
        val query = title.replace(yearSuffix, "").trim()
        val key = normalized(query)
        if (key.isEmpty()) return null
        val url = "https://v3-cinemeta.strem.io/catalog/$type/top/".toHttpUrl().newBuilder()
            .addPathSegment("search=$query.json").build()
        val matches = rows(url, "metas") ?: return null
        // Cinemeta indexes localized aliases but often returns only the English name.
        var ranked: String? = null
        for (i in 0 until minOf(matches.length(), 30)) {
            val item = matches.optJSONObject(i) ?: continue
            val id = item.optString("id")
            if (item.optString("type") != type || !imdbId.matches(id)) continue
            if (year != null && item.optString("releaseInfo").take(4) != year) continue
            if (normalized(item.optString("name")) == key) return id
            if (ranked == null) ranked = id
        }
        return ranked
    }

    suspend fun search(
        media: MediaSummary,
        season: Int?,
        episode: Int?,
        languages: Set<String>,
    ): List<OnlineSubtitle> = withContext(Dispatchers.IO) {
        val wanted = languages.map(::language).filter { it in codes.values }.distinct().sorted()
        val title = media.title.trim()
        if (wanted.isEmpty() || title.length !in 1..256) return@withContext emptyList()
        val movie = media.kind == MediaKind.MOVIE
        val type = if (movie) "movie" else "series"
        val number = season ?: 1
        if (!movie && (number < 0 || episode == null || episode < 1)) return@withContext emptyList()
        val id = resolve(title, type) ?: return@withContext emptyList()
        val target = if (movie) id else "$id:$number:$episode"
        val url = "https://opensubtitles-v3.strem.io/subtitles/$type/$target.json".toHttpUrl()
        val tracks = rows(url, "subtitles") ?: return@withContext emptyList()
        val results = wanted.associateWith { mutableListOf<OnlineSubtitle>() }
        val seen = mutableSetOf<String>()
        for (i in 0 until tracks.length()) {
            ensureActive()
            val item = tracks.optJSONObject(i) ?: continue
            val code = language(item.optString("lang"))
            val group = results[code] ?: continue
            if (group.size >= PER_LANGUAGE) continue
            if (!movie && (item.optInt("season", number) != number || item.optInt(
                    "episode",
                    episode!!
                ) != episode)
            ) continue
            val link = downloadUrl(item.optString("url"))?.toString() ?: continue
            if (!seen.add(link)) continue
            val release = item.optString("movieReleaseName").ifBlank { item.optString("subtitleFileName") }
                .trim().take(90)
            group.add(OnlineSubtitle(code, group.size + 1, release, link))
        }
        results.values.flatten()
    }

    private val subtitleHost = Regex("""subs\d*\.strem\.io""")
    private fun downloadUrl(value: String) = value.toHttpUrlOrNull()?.takeIf {
        it.isHttps && it.port == 443 && it.username.isEmpty() && it.password.isEmpty() &&
                subtitleHost.matches(it.host) && it.encodedPath.startsWith("/en/download/")
    }

    private suspend fun rows(url: HttpUrl, key: String): JSONArray? {
        val text = fetch(url) ?: return null
        return try {
            JSONObject(text).optJSONArray(key)
        } catch (_: JSONException) {
            null
        }
    }

    private suspend fun fetch(url: HttpUrl): String? = suspendCancellableCoroutine { continuation ->
        val call = client.newCall(Request.Builder().url(url).build())
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = continuation.resume(null)

            override fun onResponse(call: Call, response: Response) {
                val text = try {
                    response.use {
                        if (!it.isSuccessful) return@use null
                        val body = it.body ?: return@use null
                        // Limit the decoded response size even for gzip and chunked transfers.
                        if (body.contentLength() > MAX_BYTES || body.source().request(MAX_BYTES + 1)) return@use null
                        decodeSubtitleText(body.bytes())
                    }
                } catch (_: IOException) {
                    null
                }
                continuation.resume(text)
            }
        })
    }

    private val windows1252: Charset? by lazy {
        runCatching { Charset.forName("windows-1252") }.getOrNull()
    }
    private fun decodeUtf8Strict(bytes: ByteArray): String? = runCatching {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes)).toString()
    }.getOrNull()

    private val mojibakeHint = Regex("[\u00C3\u00C2][\u0080-\u00BF]|\u00E2\u20AC")

    private fun decodeSubtitleText(bytes: ByteArray): String {
        val decoded = when {
            bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte() ->
                String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
            bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() ->
                String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
            bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() ->
                String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
            else -> decodeUtf8OrWestern(bytes)
        }
        return repairMojibake(decoded)
    }

    private fun decodeUtf8OrWestern(bytes: ByteArray): String =
        decodeUtf8Strict(bytes) ?: String(bytes, windows1252 ?: Charsets.ISO_8859_1)

    // Fixes UTF-8 bytes that were decoded as Windows-1252/Latin-1 upstream (e.g. "Ã¶" instead of "ö").
    private fun repairMojibake(text: String): String {
        val before = mojibakeHint.findAll(text).count()
        if (before == 0) return text
        val candidate = runCatching {
            val bytes = text.toByteArray(windows1252 ?: Charsets.ISO_8859_1)
            decodeUtf8Strict(bytes)
        }.getOrNull() ?: return text
        return if (candidate != text && mojibakeHint.findAll(candidate).count() < before) candidate else text
    }

    private const val TIME = """(?:\d{1,3}:)?[0-5]\d:[0-5]\d[.,]\d{3}"""
    private val timing = Regex("""($TIME)\s*-->\s*($TIME)(?:\s+.*)?""")
    private val tags = Regex("""<[^>\n]{1,256}>|\{\\[^}\n]{1,256}\}""")

    private fun millis(time: String): Long {
        val seconds = time.dropLast(4).split(':').fold(0L) { total, part -> total * 60 + part.toLong() }
        return seconds * 1000 + time.takeLast(3).toLong()
    }

    suspend fun download(track: OnlineSubtitle): List<SubtitleLine> = withContext(Dispatchers.IO) {
        val url = downloadUrl(track.url) ?: return@withContext emptyList()
        val source = fetch(url) ?: return@withContext emptyList()
        val cues = mutableListOf<SubtitleLine>()
        val lines = source.removePrefix("\uFEFF").lineSequence().iterator()
        while (lines.hasNext() && cues.size < 20000) {
            ensureActive()
            val line = lines.next().trim()
            if (line.length > 512) continue
            val match = timing.matchEntire(line) ?: continue
            val start = millis(match.groupValues[1])
            val end = millis(match.groupValues[2])
            val text = buildString {
                while (lines.hasNext()) {
                    val part = lines.next().trim()
                    if (part.isEmpty()) break
                    if (length + part.length > 8192) continue
                    if (isNotEmpty()) append('\n')
                    append(part)
                }
            }.replace(tags, "").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&nbsp;", " ").replace("&quot;", "\"").replace("&#39;", "'")
                .replace("&amp;", "&").trim()
            if (end > start && text.isNotEmpty()) cues.add(SubtitleLine(start, end, text))
        }
        cues.sortedBy { it.startMs }
    }
}
