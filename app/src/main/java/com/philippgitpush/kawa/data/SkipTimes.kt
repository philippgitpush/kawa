package com.philippgitpush.kawa.data

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.mutableStateOf
import com.philippgitpush.kawa.KawaApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

@Immutable
data class SkipSegment(
    val type: String,
    val startMs: Long,
    val endMs: Long?,
) {
    val id: String get() = "$type@$startMs"
}

@Immutable
data class SkipTimesData(val segments: List<SkipSegment>)

/** Settings toggle for skip-intro/recap/credits markers (enabled by default). */
object SkipIntroPrefs {
    private const val PREFS = "kawa_skip_intro"
    private const val KEY_ENABLED = "enabled"
    private val prefs by lazy {
        KawaApp.instance.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }
    private var loaded = false
    val enabled = mutableStateOf(true)

    fun load() {
        if (loaded) return
        loaded = true
        enabled.value = runCatching { prefs.getBoolean(KEY_ENABLED, true) }.getOrDefault(true)
    }

    fun setEnabled(value: Boolean) {
        load()
        enabled.value = value
        runCatching { prefs.edit().putBoolean(KEY_ENABLED, value).apply() }
    }
}

/**
 * Community skip timestamps, matching Streamflix's sources:
 * AniSkip for anime (via AniList's MyAnimeList id) and TheIntroDB for series/movies
 * (resolved through TVMaze or Cinemeta's IMDb id since sources don't expose TMDB ids).
 */
object SkipTimes {
    private const val CACHE_TTL_MS = 6L * 60 * 60 * 1000
    private const val CACHE_MAX = 64
    private const val THE_INTRO_DB = "https://api.theintrodb.org/v3/media"
    private const val ANILIST_ENDPOINT = "https://graphql.anilist.co"
    private const val ANISKIP_ENDPOINT = "https://api.aniskip.com/v2/skip-times"
    private const val TVMAZE_ENDPOINT = "https://api.tvmaze.com"
    private const val CINEMETA_ENDPOINT = "https://v3-cinemeta.strem.io"
    private val ANISKIP_TYPES = listOf("op", "ed", "recap", "mixed-op", "mixed-ed")
        .joinToString("&") { "types[]=$it" }
    private val INTRO_DB_TYPES = arrayOf("intro", "recap", "credits", "preview")
    private val lookupLocks = KeyLocks(64)

    private val cache = object : LinkedHashMap<String, Pair<Long, SkipTimesData?>>(CACHE_MAX + 1, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, SkipTimesData?>>?): Boolean =
            size > CACHE_MAX
    }

    private val client by lazy {
        Net.client.newBuilder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .callTimeout(5, TimeUnit.SECONDS)
            .build()
    }

    private data class IntroIds(val tvdb: Int? = null, val imdb: String? = null)

    suspend fun forEpisode(
        sourceId: String,
        title: String,
        kind: MediaKind,
        season: Int?,
        episode: Int?,
        isMovie: Boolean,
    ): SkipTimesData? = withContext(Work.parseDispatcher) {
        val cleanTitle = title.trim()
        if (cleanTitle.isBlank()) return@withContext null
        val cacheKey = buildString {
            append(sourceId).append('|')
            append(cleanTitle.lowercase()).append('|')
            append(season ?: "-").append('|')
            append(episode ?: "-").append('|')
            append(if (isMovie) "movie" else "ep")
        }
        synchronized(cache) {
            val hit = cache[cacheKey]
            if (hit != null) {
                if (System.currentTimeMillis() - hit.first < CACHE_TTL_MS) return@withContext hit.second
                cache.remove(cacheKey)
            }
        }
        lookupLocks.lock(cacheKey).withLock {
            synchronized(cache) {
                val hit = cache[cacheKey]
                if (hit != null && System.currentTimeMillis() - hit.first < CACHE_TTL_MS) {
                    return@withLock hit.second
                }
            }
            val result = try {
                lookup(sourceId, cleanTitle, kind, season, episode, isMovie)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }?.takeIf { it.segments.isNotEmpty() }
            synchronized(cache) { cache[cacheKey] = System.currentTimeMillis() to result }
            result
        }
    }

    private suspend fun lookup(
        sourceId: String,
        title: String,
        kind: MediaKind,
        season: Int?,
        episode: Int?,
        isMovie: Boolean,
    ): SkipTimesData? {
        val found = ArrayList<SkipSegment>()
        if (isMovie) {
            val imdb = cinemetaId(title, "movie")
            if (imdb != null) found += introDb(IntroIds(imdb = imdb), null, null)
        } else {
            if (kind == MediaKind.ANIME || Sources.capabilities(sourceId).animeSkip) {
                val malId = anilistMalId(title)
                if (malId != null && episode != null) {
                    found += aniSkip(malId, episode)
                }
            }
            if (found.isEmpty()) {
                val ids = tvmazeIds(title)
                if (ids != null) found += introDb(ids, season, episode)
            }
            if (found.isEmpty()) {
                val imdb = cinemetaId(title, "series")
                if (imdb != null) found += introDb(IntroIds(imdb = imdb), season, episode)
            }
        }
        val segments = found
            .filter { it.endMs == null || it.endMs > it.startMs + 1000L }
            .distinctBy { it.type + "@" + it.startMs }
            .sortedBy { it.startMs }
        return if (segments.isEmpty()) null else SkipTimesData(segments)
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private suspend fun httpGet(url: String, headers: Map<String, String> = emptyMap()): String? =
        withContext(Dispatchers.IO) {
            runCatchingSafe {
                val builder = Request.Builder()
                    .url(url)
                    .header("User-Agent", Net.UA)
                    .header("Accept", "application/json")
                for ((k, v) in headers) builder.header(k, v)
                client.newCall(builder.build()).awaitResponse().use { response ->
                    if (response.isSuccessful) response.body?.string() else null
                }
            }.getOrNull()
        }

    private suspend fun httpPostJson(url: String, body: String): String? = withContext(Dispatchers.IO) {
        runCatchingSafe {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", Net.UA)
                .header("Accept", "application/json")
                .post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            client.newCall(request).awaitResponse().use { response ->
                if (response.isSuccessful) response.body?.string() else null
            }
        }.getOrNull()
    }

    // ---- AniSkip (anime) ----

    private suspend fun anilistMalId(title: String): Int? {
        val query = """
            query (${'$'}search: String) {
              Page(perPage: 5) {
                media(search: ${'$'}search, type: ANIME, isAdult: false) {
                  idMal
                  title { romaji english }
                  synonyms
                }
              }
            }
        """.trimIndent()
        val payload = JSONObject()
            .put("query", query)
            .put("variables", JSONObject().put("search", title))
            .toString()
        val body = httpPostJson(ANILIST_ENDPOINT, payload) ?: return null
        val media = runCatching {
            JSONObject(body).optJSONObject("data")?.optJSONObject("Page")?.optJSONArray("media")
        }.getOrNull() ?: return null
        val targetTokens = titleTokens(title)
        var bestId: Int? = null
        var bestScore = 0.0
        for (i in 0 until media.length()) {
            val m = media.optJSONObject(i) ?: continue
            val mal = m.optInt("idMal", 0).takeIf { it > 0 } ?: continue
            val names = ArrayList<String>()
            m.optJSONObject("title")?.let { t ->
                t.optString("romaji").takeIf { it.isNotBlank() }?.let(names::add)
                t.optString("english").takeIf { it.isNotBlank() }?.let(names::add)
            }
            m.optJSONArray("synonyms")?.let { arr ->
                for (j in 0 until arr.length()) arr.optString(j).takeIf { it.isNotBlank() }?.let(names::add)
            }
            val score = names.maxOfOrNull { titleScore(targetTokens, it) } ?: 0.0
            if (score > bestScore) {
                bestScore = score
                bestId = mal
            }
        }
        return if (bestScore >= 0.4) bestId else null
    }

    private suspend fun aniSkip(malId: Int, episode: Int): List<SkipSegment> {
        val body = httpGet("$ANISKIP_ENDPOINT/$malId/$episode?$ANISKIP_TYPES&episodeLength=0") ?: return emptyList()
        val results = runCatching { JSONObject(body).optJSONArray("results") }.getOrNull() ?: return emptyList()
        val out = ArrayList<SkipSegment>()
        for (i in 0 until results.length()) {
            val item = results.optJSONObject(i) ?: continue
            val type = when (item.optString("skipType")) {
                "op", "mixed-op" -> "intro"
                "ed", "mixed-ed" -> "credits"
                "recap" -> "recap"
                else -> continue
            }
            val interval = item.optJSONObject("interval") ?: continue
            val start = (interval.optDouble("startTime", 0.0) * 1000.0).toLong()
            val end = (interval.optDouble("endTime", 0.0) * 1000.0).toLong()
            if (end > start + 1000L) out.add(SkipSegment(type, start, end))
        }
        return out
    }

    // ---- TheIntroDB (series/movies) ----

    private suspend fun tvmazeIds(title: String): IntroIds? {
        val body = httpGet("$TVMAZE_ENDPOINT/search/shows?q=${encode(title)}") ?: return null
        val arr = runCatching { JSONArray(body) }.getOrNull() ?: return null
        val targetTokens = titleTokens(title)
        var best: JSONObject? = null
        var bestScore = 0.0
        for (i in 0 until arr.length()) {
            val show = arr.optJSONObject(i)?.optJSONObject("show") ?: continue
            val score = titleScore(targetTokens, show.optString("name"))
            if (score > bestScore) {
                bestScore = score
                best = show
            }
        }
        val show = best ?: return null
        if (bestScore < 0.4) return null
        val ext = show.optJSONObject("externals") ?: return null
        val tvdb = if (!ext.isNull("thetvdb")) ext.optInt("thetvdb", 0).takeIf { it > 0 } else null
        val imdb = ext.optString("imdb").takeIf { it.startsWith("tt") }
        if (tvdb == null && imdb == null) return null
        return IntroIds(tvdb = tvdb, imdb = imdb)
    }

    private suspend fun cinemetaId(title: String, type: String): String? {
        val body = httpGet("$CINEMETA_ENDPOINT/catalog/$type/top/search=${encode(title)}.json") ?: return null
        val metas = runCatching { JSONObject(body).optJSONArray("metas") }.getOrNull() ?: return null
        val targetTokens = titleTokens(title)
        var bestId: String? = null
        var bestScore = 0.0
        for (i in 0 until metas.length()) {
            val meta = metas.optJSONObject(i) ?: continue
            val id = meta.optString("id").takeIf { it.startsWith("tt") } ?: continue
            val score = titleScore(targetTokens, meta.optString("name"))
            if (score > bestScore) {
                bestScore = score
                bestId = id
            }
        }
        return if (bestScore >= 0.4) bestId else null
    }

    private suspend fun introDb(ids: IntroIds, season: Int?, episode: Int?): List<SkipSegment> {
        val params = ArrayList<String>()
        if (ids.tvdb != null) params += "tvdb_id=${ids.tvdb}"
        else if (ids.imdb != null) params += "imdb_id=${ids.imdb}"
        else return emptyList()
        if (season != null && episode != null) {
            params += "season=$season"
            params += "episode=$episode"
        }
        val body = httpGet("$THE_INTRO_DB?${params.joinToString("&")}") ?: return emptyList()
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return emptyList()
        val out = ArrayList<SkipSegment>()
        for (type in INTRO_DB_TYPES) {
            val arr = root.optJSONArray(type) ?: continue
            for (i in 0 until arr.length()) {
                val item = arr.optJSONObject(i) ?: continue
                val start = if (item.isNull("start_ms")) 0L else item.optLong("start_ms", 0L)
                val end = if (item.isNull("end_ms")) null else item.optLong("end_ms")
                if (end != null && end <= start + 1000L) continue
                if ((type == "credits" || type == "preview") && start <= 0L) continue
                out.add(SkipSegment(type, start, end))
            }
        }
        return out
    }

    private val NON_ALNUM = Regex("[^a-z0-9]+")

    private fun titleTokens(value: String): Set<String> =
        value.lowercase().replace(NON_ALNUM, " ").trim()
            .split(' ')
            .filterTo(HashSet()) { it.length >= 3 && it !in STOP_WORDS }

    private fun titleScore(targetTokens: Set<String>, other: String): Double {
        val tb = titleTokens(other)
        if (targetTokens.isEmpty() || tb.isEmpty()) return 0.0
        val common = targetTokens.count { it in tb }
        return common.toDouble() / minOf(targetTokens.size, tb.size)
    }

    private val STOP_WORDS = setOf(
        "the", "and", "der", "die", "das", "und", "ein", "eine", "mit", "von", "for", "its", "you", "your",
    )
}
