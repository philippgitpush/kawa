package com.philippgitpush.kawa.data

import androidx.compose.runtime.Immutable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

@Immutable
data class MediaInfoData(
    val overview: String? = null,
    val genres: List<String> = emptyList(),
    val year: String? = null,
    val cast: List<String> = emptyList(),
    val rating: Double? = null,
    val status: String? = null,
    val episodeCount: Int? = null,
    val runtimeMinutes: Int? = null,
    val studio: String? = null,
    val originalTitle: String? = null,
    val trailerUrl: String? = null,
    val poster: String? = null,
)

/**
 * Best-effort metadata enrichment for detail screens.
 *
 * Anime titles use AniList with Jikan (MyAnimeList) as a fallback. Series and movies use
 * Cinemeta, with TVMaze as a fallback for series. All calls are cached and short-timeout so a
 * slow or unavailable API never blocks the detail screen.
 */
object MediaInfo {
    private const val CACHE_TTL_MS = 6L * 60 * 60 * 1000
    private const val CACHE_MAX = 128
    private const val ANILIST_ENDPOINT = "https://graphql.anilist.co"
    private const val JIKAN_ENDPOINT = "https://api.jikan.moe/v4"
    private const val CINEMETA_ENDPOINT = "https://v3-cinemeta.strem.io"
    private const val TVMAZE_ENDPOINT = "https://api.tvmaze.com"

    private const val ANILIST_QUERY = """
        query (${'$'}search: String) {
          Page(perPage: 6) {
            media(search: ${'$'}search, type: ANIME, isAdult: false) {
              id
              title { romaji english native }
              synonyms
              description(asHtml: false)
              genres
              startDate { year }
              seasonYear
              format
              popularity
              averageScore
              episodes
              duration
              status
              studios { nodes { name } }
              characters(sort: [ROLE, RELEVANCE], perPage: 6) { nodes { name { full } } }
              coverImage { extraLarge large }
              trailer { id site }
            }
          }
        }
    """

    private val client: OkHttpClient by lazy {
        Net.client.newBuilder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .callTimeout(5, TimeUnit.SECONDS)
            .build()
    }

    private val locks = KeyLocks(64)
    private val cache = object : LinkedHashMap<String, Pair<Long, MediaInfoData?>>(CACHE_MAX + 1, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, MediaInfoData?>>?): Boolean =
            size > CACHE_MAX
    }

    suspend fun lookup(
        title: String,
        kind: MediaKind,
        isMovie: Boolean,
        sourceId: String,
    ): MediaInfoData? {
        val cleanTitle = title.trim()
        if (cleanTitle.isBlank()) return null
        val anime = kind == MediaKind.ANIME
        val cacheKey = buildString {
            append(if (anime) "anime" else if (isMovie) "movie" else "series")
            append('|')
            append(cleanTitle.lowercase())
        }
        synchronized(cache) {
            val hit = cache[cacheKey]
            if (hit != null) {
                if (System.currentTimeMillis() - hit.first < CACHE_TTL_MS) return hit.second
                cache.remove(cacheKey)
            }
        }
        return locks.lock(cacheKey).withLock {
            synchronized(cache) {
                val hit = cache[cacheKey]
                if (hit != null && System.currentTimeMillis() - hit.first < CACHE_TTL_MS) {
                    return@withLock hit.second
                }
            }
            val result = try {
                val queryTitle = cleanSearchTitle(cleanTitle)
                if (anime) animeInfo(queryTitle)
                else screenInfo(queryTitle, isMovie, sourceId)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            synchronized(cache) { cache[cacheKey] = System.currentTimeMillis() to result }
            result
        }
    }

    fun merge(details: MediaDetails, info: MediaInfoData, preferPoster: Boolean = false): MediaDetails {
        val currentOverview = details.overview?.trim().orEmpty()
        val infoOverview = info.overview?.trim().orEmpty()
        val overview = when {
            currentOverview.isBlank() -> infoOverview.takeIf { it.isNotBlank() }
            infoOverview.isBlank() -> currentOverview
            currentOverview.length < 200 && infoOverview.length > currentOverview.length + 30 -> infoOverview
            else -> currentOverview
        }
        val genres = (details.genres + info.genres)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase() }
        val cast = (details.cast + info.cast)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase() }
        val year = details.year?.trim()?.takeIf { it.isNotEmpty() } ?: info.year?.trim()?.takeIf { it.isNotEmpty() }
        val sourcePoster = details.summary.poster?.takeIf { it.isNotBlank() }
        val poster = if (preferPoster) {
            info.poster?.takeIf { it.isNotBlank() } ?: sourcePoster
        } else {
            sourcePoster ?: info.poster?.takeIf { it.isNotBlank() }
        }
        return details.copy(
            summary = details.summary.copy(poster = poster),
            overview = overview,
            genres = genres,
            cast = cast,
            year = year,
            rating = details.rating ?: info.rating,
            status = details.status ?: info.status,
            episodeCount = details.episodeCount ?: info.episodeCount,
            runtimeMinutes = details.runtimeMinutes ?: info.runtimeMinutes,
            studio = details.studio ?: info.studio,
            originalTitle = details.originalTitle ?: info.originalTitle,
            trailerUrl = details.trailerUrl ?: info.trailerUrl,
        )
    }

    // ------------------------------------------------------------------ anime

    private suspend fun animeInfo(title: String): MediaInfoData? {
        val primary = runCatching { anilistInfo(title) }.getOrNull()
        val needsFallback = primary == null ||
                primary.overview.isNullOrBlank() ||
                primary.genres.isEmpty() ||
                primary.year.isNullOrBlank() ||
                primary.trailerUrl.isNullOrBlank()
        val fallback = if (needsFallback) runCatching { jikanInfo(title) }.getOrNull() else null
        return mergeInfo(primary, fallback)
    }

    private fun mergeInfo(a: MediaInfoData?, b: MediaInfoData?): MediaInfoData? {
        if (a == null) return b
        if (b == null) return a
        val overview = when {
            a.overview.isNullOrBlank() -> b.overview
            b.overview.isNullOrBlank() -> a.overview
            b.overview.length > a.overview.length -> b.overview
            else -> a.overview
        }
        return MediaInfoData(
            overview = overview,
            genres = (a.genres + b.genres).distinctBy { it.lowercase() },
            year = a.year?.takeIf { it.isNotBlank() } ?: b.year,
            cast = (a.cast + b.cast).distinctBy { it.lowercase() },
            rating = a.rating ?: b.rating,
            status = a.status ?: b.status,
            episodeCount = a.episodeCount ?: b.episodeCount,
            runtimeMinutes = a.runtimeMinutes ?: b.runtimeMinutes,
            studio = a.studio?.takeIf { it.isNotBlank() } ?: b.studio,
            originalTitle = a.originalTitle?.takeIf { it.isNotBlank() } ?: b.originalTitle,
            trailerUrl = a.trailerUrl?.takeIf { it.isNotBlank() } ?: b.trailerUrl,
            poster = a.poster?.takeIf { it.isNotBlank() } ?: b.poster,
        )
    }

    private suspend fun anilistInfo(title: String): MediaInfoData? {
        val payload = JSONObject().apply {
            put("query", ANILIST_QUERY)
            put("variables", JSONObject().put("search", title))
        }.toString()
        val body = withContext(Dispatchers.IO) {
            runCatchingSafe {
                val request = Request.Builder()
                    .url(ANILIST_ENDPOINT)
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .header("User-Agent", Net.UA)
                    .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                    .build()
                client.newCall(request).awaitResponse().use { response ->
                    if (response.isSuccessful) response.body?.string() else null
                }
            }.getOrNull()
        } ?: return null
        val media = runCatching {
            JSONObject(body).optJSONObject("data")?.optJSONObject("Page")?.optJSONArray("media")
        }.getOrNull() ?: return null
        val target = titleTokens(title)
        var best: JSONObject? = null
        var bestScore = 0.0
        var bestPopularity = -1
        for (i in 0 until media.length()) {
            val m = media.optJSONObject(i) ?: continue
            val names = ArrayList<String>()
            m.optJSONObject("title")?.let { t ->
                t.optString("romaji").takeIf { it.isNotBlank() }?.let(names::add)
                t.optString("english").takeIf { it.isNotBlank() }?.let(names::add)
                t.optString("native").takeIf { it.isNotBlank() }?.let(names::add)
            }
            m.optJSONArray("synonyms")?.let { arr ->
                for (j in 0 until arr.length()) arr.optString(j).takeIf { it.isNotBlank() }?.let(names::add)
            }
            val score = names.maxOfOrNull { titleScore(target, it) } ?: 0.0
            val popularity = m.optInt("popularity", 0)
            val betterScore = score > bestScore + 1e-6
            val sameScore = kotlin.math.abs(score - bestScore) <= 1e-6
            if (betterScore || (sameScore && score > 0.0 && popularity > bestPopularity)) {
                bestScore = score
                bestPopularity = popularity
                best = m
            }
        }
        val chosen = best ?: return null
        if (bestScore < 0.35) return null
        val overview = cleanOverview(chosen.optString("description"))
        val genres = jsonStrings(chosen.optJSONArray("genres"))
        val year = chosen.optJSONObject("startDate")?.optInt("year", 0)?.takeIf { it > 0 }
            ?: chosen.optInt("seasonYear", 0).takeIf { it > 0 }
        val rating = if (chosen.isNull("averageScore")) null else {
            chosen.optDouble("averageScore", Double.NaN).takeIf { !it.isNaN() && it > 0.0 }?.div(10.0)
        }
        val studio = chosen.optJSONObject("studios")?.optJSONArray("nodes")?.let { nodes ->
            (0 until nodes.length()).mapNotNull { i ->
                nodes.optJSONObject(i)?.optString("name")?.takeIf { it.isNotBlank() }
            }.take(2).joinToString(", ").takeIf { it.isNotBlank() }
        }
        val cast = chosen.optJSONObject("characters")?.optJSONArray("nodes")?.let { nodes ->
            (0 until nodes.length()).mapNotNull { i ->
                nodes.optJSONObject(i)?.optJSONObject("name")?.optString("full")?.takeIf { it.isNotBlank() }
            }.distinct().take(6)
        }.orEmpty()
        val originalTitle = chosen.optJSONObject("title")?.let { t ->
            t.optString("native").takeIf { it.isNotBlank() } ?: t.optString("romaji").takeIf { it.isNotBlank() }
        }
        val trailerUrl = chosen.optJSONObject("trailer")?.let { trailer ->
            if (trailer.optString("site").equals("youtube", ignoreCase = true)) {
                Trailers.youtubeUrl(trailer.optString("id"))
            } else null
        }
        val poster = chosen.optJSONObject("coverImage")?.let { image ->
            image.optString("extraLarge").ifBlank { image.optString("large") }.takeIf { it.isNotBlank() }
        }
        return MediaInfoData(
            overview = overview,
            genres = genres,
            year = year?.toString(),
            cast = cast,
            rating = rating,
            status = localizeStatus(chosen.optString("status")),
            episodeCount = chosen.optInt("episodes", 0).takeIf { it > 0 },
            runtimeMinutes = chosen.optInt("duration", 0).takeIf { it > 0 },
            studio = studio,
            originalTitle = originalTitle,
            trailerUrl = trailerUrl,
            poster = poster,
        )
    }

    private suspend fun jikanInfo(title: String): MediaInfoData? {
        val body = httpGet("$JIKAN_ENDPOINT/anime?q=${encode(title)}&limit=6&sfw=true") ?: return null
        val data = runCatching { JSONObject(body).optJSONArray("data") }.getOrNull() ?: return null
        val target = titleTokens(title)
        var best: JSONObject? = null
        var bestScore = 0.0
        for (i in 0 until data.length()) {
            val item = data.optJSONObject(i) ?: continue
            val names = ArrayList<String>()
            item.optString("title").takeIf { it.isNotBlank() }?.let(names::add)
            item.optString("title_english").takeIf { it.isNotBlank() }?.let(names::add)
            item.optString("title_japanese").takeIf { it.isNotBlank() }?.let(names::add)
            item.optJSONArray("titles")?.let { arr ->
                for (j in 0 until arr.length()) {
                    arr.optJSONObject(j)?.optString("title")?.takeIf { it.isNotBlank() }?.let(names::add)
                }
            }
            val score = names.maxOfOrNull { titleScore(target, it) } ?: 0.0
            if (score > bestScore) {
                bestScore = score
                best = item
            }
        }
        val chosen = best ?: return null
        if (bestScore < 0.35) return null
        val overview = cleanOverview(chosen.optString("synopsis"))
        val genres = ArrayList<String>()
        chosen.optJSONArray("genres")?.let { arr ->
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.optString("name")?.takeIf { it.isNotBlank() }?.let(genres::add)
            }
        }
        val year = chosen.optInt("year", 0).takeIf { it > 0 }
            ?: chosen.optJSONObject("aired")?.optJSONObject("prop")?.optJSONObject("from")?.optInt("year", 0)
                ?.takeIf { it > 0 }
        val rating = chosen.optDouble("score", Double.NaN).takeIf { !it.isNaN() && it > 0.0 }
        val episodeCount = chosen.optInt("episodes", 0).takeIf { it > 0 }
        val runtime = Regex("\\d+").find(chosen.optString("duration"))?.value?.toIntOrNull()
        val studio = chosen.optJSONArray("studios")?.let { arr ->
            (0 until arr.length()).mapNotNull { i ->
                arr.optJSONObject(i)?.optString("name")?.takeIf { it.isNotBlank() }
            }.take(2).joinToString(", ").takeIf { it.isNotBlank() }
        }
        val trailerUrl = chosen.optJSONObject("trailer")?.let { trailer ->
            Trailers.youtubeUrl(trailer.optString("youtube_id"))
                ?: Trailers.youtubeUrl(trailer.optString("url"))
        }
        val poster = chosen.optJSONObject("images")?.optJSONObject("jpg")?.let { image ->
            image.optString("large_image_url").ifBlank { image.optString("image_url") }.takeIf { it.isNotBlank() }
        }
        return MediaInfoData(
            overview = overview,
            genres = genres.distinct(),
            year = year?.toString(),
            rating = rating,
            status = localizeStatus(chosen.optString("status")),
            episodeCount = episodeCount,
            runtimeMinutes = runtime,
            studio = studio,
            originalTitle = chosen.optString("title_japanese").takeIf { it.isNotBlank() },
            trailerUrl = trailerUrl,
            poster = poster,
        )
    }

    // ------------------------------------------------------------ series/movies

    private suspend fun screenInfo(title: String, isMovie: Boolean, sourceId: String): MediaInfoData? {
        if (isMovie) return runCatching { cinemetaInfo(title, "movie") }.getOrNull()
        val primary = runCatching { tvmazeInfo(title) }.getOrNull()
        val needsFallback = primary == null ||
                primary.overview.isNullOrBlank() ||
                primary.genres.isEmpty() ||
                primary.year.isNullOrBlank() ||
                primary.poster.isNullOrBlank()
        val fallback = if (needsFallback) runCatching { cinemetaInfo(title, "series") }.getOrNull() else null
        return mergeInfo(primary, fallback)
    }

    private suspend fun cinemetaInfo(title: String, type: String): MediaInfoData? {
        val searchBody = httpGet("$CINEMETA_ENDPOINT/catalog/$type/top/search=${encode(title)}.json") ?: return null
        val metas = runCatching { JSONObject(searchBody).optJSONArray("metas") }.getOrNull() ?: return null
        val target = titleTokens(title)
        var bestId: String? = null
        var bestScore = 0.0
        for (i in 0 until metas.length()) {
            val meta = metas.optJSONObject(i) ?: continue
            val id = meta.optString("id").takeIf { it.isNotBlank() } ?: continue
            val score = titleScore(target, meta.optString("name"))
            if (score > bestScore) {
                bestScore = score
                bestId = id
            }
        }
        val id = bestId ?: return null
        if (bestScore < 0.35) return null
        val body = httpGet("$CINEMETA_ENDPOINT/meta/$type/$id.json") ?: return null
        val meta = runCatching { JSONObject(body).optJSONObject("meta") }.getOrNull() ?: return null
        val overview = cleanOverview(meta.optString("description"))
        val genres = jsonStrings(meta.optJSONArray("genres") ?: meta.optJSONArray("genre"))
        val year = Regex("\\b(19|20)\\d{2}\\b")
            .find(meta.optString("releaseInfo"))
            ?.value
            ?: Regex("\\b(19|20)\\d{2}\\b")
                .find(meta.optString("year"))
                ?.value
        val cast = jsonStrings(meta.optJSONArray("cast")).take(6)
        val rating = meta.optString("imdbRating").toDoubleOrNull()
        val runtime = Regex("\\d+").find(meta.optString("runtime"))?.value?.toIntOrNull()
        val trailerUrl = cinemetaTrailer(meta)
        val poster = meta.optString("poster")
            .replace("/poster/small/", "/poster/medium/")
            .takeIf { it.isNotBlank() }
        return MediaInfoData(
            overview = overview,
            genres = genres,
            year = year,
            cast = cast,
            rating = rating,
            status = localizeStatus(meta.optString("status")),
            runtimeMinutes = runtime,
            trailerUrl = trailerUrl,
            poster = poster,
        )
    }

    private fun cinemetaTrailer(meta: JSONObject): String? {
        val trailers = meta.optJSONArray("trailers") ?: meta.optJSONArray("trailerStreams") ?: return null
        var fallback: String? = null
        for (i in 0 until trailers.length()) {
            val item = trailers.optJSONObject(i) ?: continue
            val raw = item.optString("source").ifBlank { item.optString("ytId") }
            val url = Trailers.youtubeUrl(raw) ?: continue
            if (item.optString("type").contains("trailer", ignoreCase = true)) return url
            if (fallback == null) fallback = url
        }
        return fallback
    }

    private suspend fun tvmazeInfo(title: String): MediaInfoData? {
        val body = httpGet("$TVMAZE_ENDPOINT/search/shows?q=${encode(title)}") ?: return null
        val arr = runCatching { JSONArray(body) }.getOrNull() ?: return null
        val target = titleTokens(title)
        var best: JSONObject? = null
        var bestScore = 0.0
        for (i in 0 until arr.length()) {
            val show = arr.optJSONObject(i)?.optJSONObject("show") ?: continue
            val score = titleScore(target, show.optString("name"))
            if (score > bestScore) {
                bestScore = score
                best = show
            }
        }
        val chosen = best ?: return null
        if (bestScore < 0.35) return null
        val showId = chosen.optInt("id", 0).takeIf { it > 0 }
        val detail = if (showId != null) {
            httpGet("$TVMAZE_ENDPOINT/shows/$showId?embed=cast")?.let { raw ->
                runCatching { JSONObject(raw) }.getOrNull()
            }
        } else null
        val show = detail ?: chosen
        val overview = cleanOverview(show.optString("summary"))
        val genres = jsonStrings(show.optJSONArray("genres"))
        val year = Regex("\\b(19|20)\\d{2}\\b")
            .find(show.optString("premiered"))
            ?.value
        val cast = show.optJSONObject("_embedded")?.optJSONArray("cast")?.let { castArr ->
            (0 until castArr.length()).mapNotNull { i ->
                castArr.optJSONObject(i)?.optJSONObject("person")?.optString("name")?.takeIf { it.isNotBlank() }
            }.distinct().take(6)
        }.orEmpty()
        val rating = show.optJSONObject("rating")?.let { r ->
            if (r.isNull("average")) null else r.optDouble("average", Double.NaN).takeIf { !it.isNaN() }
        }
        val studio = show.optJSONObject("network")?.optString("name")?.takeIf { it.isNotBlank() }
            ?: show.optJSONObject("webChannel")?.optString("name")?.takeIf { it.isNotBlank() }
        val runtime = show.optInt("runtime", 0).takeIf { it > 0 }
            ?: show.optInt("averageRuntime", 0).takeIf { it > 0 }
        val poster = show.optJSONObject("image")?.let { image ->
            image.optString("original").ifBlank { image.optString("medium") }.takeIf { it.isNotBlank() }
        }
        return MediaInfoData(
            overview = overview,
            genres = genres,
            year = year,
            cast = cast,
            rating = rating,
            status = localizeStatus(show.optString("status")),
            runtimeMinutes = runtime,
            studio = studio,
            poster = poster,
        )
    }

    // ------------------------------------------------------------------ helpers

    private fun localizeStatus(raw: String?): String? {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty()) return null
        return when (value.lowercase()) {
            "finished", "finished airing", "ended", "ended series", "abgeschlossen" -> "finished"
            "releasing", "currently airing", "running", "returning series", "laufend" -> "airing"
            "not_yet_released", "not yet aired", "in development", "to be determined", "upcoming", "angekündigt" -> "upcoming"
            "hiatus", "on hiatus", "pausiert" -> "hiatus"
            "cancelled", "canceled", "abgebrochen" -> "cancelled"
            else -> value
        }
    }

    private fun cleanOverview(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val parsed = runCatching { Jsoup.parse(raw).text() }.getOrNull() ?: raw
        return parsed
            .replace("~!~", "")
            .replace(Regex("\\s+"), " ")
            .trim()
            .takeIf { it.isNotEmpty() }
    }

    private fun jsonStrings(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        val out = ArrayList<String>()
        for (i in 0 until arr.length()) {
            arr.optString(i).trim().takeIf { it.isNotEmpty() }?.let(out::add)
        }
        return out.distinct()
    }

    private suspend fun httpGet(url: String): String? = withContext(Dispatchers.IO) {
        runCatchingSafe {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", Net.UA)
                .header("Accept", "application/json")
                .build()
            client.newCall(request).awaitResponse().use { response ->
                if (response.isSuccessful) response.body?.string() else null
            }
        }.getOrNull()
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private val TRAILING_YEAR = Regex("\\s*[(\\[]\\d{4}[)\\]]\\s*$")
    private val TRAILING_VARIANT = Regex("\\s+(?:Season\\s+\\d+|Special\\s+Edition)\\s*$", RegexOption.IGNORE_CASE)

    internal fun cleanSearchTitle(raw: String): String {
        val trimmed = raw.trim()
        return trimmed.replace(TRAILING_YEAR, "").trim()
            .replace(TRAILING_VARIANT, "").trim()
            .ifEmpty { trimmed }
    }

    private val NON_ALNUM = Regex("[^a-z0-9]+")
    private val STOP_WORDS = setOf(
        "the", "and", "der", "die", "das", "und", "ein", "eine", "mit", "von", "for", "its", "you", "your",
    )

    private fun titleTokens(value: String): Set<String> =
        value.lowercase().replace(NON_ALNUM, " ").trim()
            .split(' ')
            .filterTo(HashSet()) { it.length >= 3 && it !in STOP_WORDS }

    private fun titleScore(target: Set<String>, other: String): Double {
        if (target.isEmpty()) return 0.0
        val tokens = titleTokens(other)
        if (tokens.isEmpty()) return 0.0
        val common = target.count { it in tokens }
        return common.toDouble() / minOf(target.size, tokens.size)
    }
}
