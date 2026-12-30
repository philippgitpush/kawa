package com.philippgitpush.kawa.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Episode preview stills for series.
 *
 * Series sources do not expose per-episode artwork themselves. Several free metadata
 * sources are tried in order, stopping as soon as every episode has a still:
 *   1. TVMaze   — broad coverage (anime + live action), one request per show, generous limits
 *   2. AniList  — Crunchyroll preview frames (anime)
 *   3. Kitsu    — per-episode thumbnails (anime)
 *   4. Shikimori — anime screenshots as a last resort (cycled across episodes)
 *
 * Every candidate still is validated against the scraped episode titles, because providers
 * sometimes list the wrong season or a live-action adaptation.
 */
object EpisodeArt {
    private const val TVMAZE_ENDPOINT = "https://api.tvmaze.com"
    private const val ANILIST_ENDPOINT = "https://graphql.anilist.co"
    private const val KITSU_ENDPOINT = "https://kitsu.io/api/edge"
    private const val SHIKIMORI_ENDPOINT = "https://shikimori.one"
    private const val SHIKIMORI_UA = "Kawa/1.0 (Android TV)"

    private const val CACHE_TTL_MS = 30 * 60 * 1000L
    private const val CACHE_MAX_ENTRIES = 64
    private const val QUERY_CACHE_MAX_ENTRIES = 32
    private const val TVMAZE_CACHE_MAX_ENTRIES = 24

    /**
     * Metadata APIs are optional extras; keep timeouts short so a down/slow service only shows
     * the placeholder briefly instead of stalling the episode previews.
     */
    private val client: OkHttpClient by lazy {
        Net.client.newBuilder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .callTimeout(5, TimeUnit.SECONDS)
            .build()
    }

    /** Bounds concurrent metadata requests when several seasons/lookups overlap. */
    private val httpPermits = Semaphore(4)

    private const val ANILIST_QUERY = """
        query (${'$'}search: String) {
          Page(perPage: 12) {
            media(search: ${'$'}search, type: ANIME, isAdult: false) {
              id
              title { romaji english }
              synonyms
              episodes
              format
              streamingEpisodes { title thumbnail }
            }
          }
        }
    """

    private val KITSU_HEADERS = mapOf("Accept" to "application/vnd.api+json")
    private val SHIKIMORI_NAME_FIELDS = listOf("english", "japanese", "synonyms")

    /**
     * Downscales external episode stills to what the episode row actually displays:
     * TVMaze "original" uploads are 1920x1080 (~150 KB) while "large_landscape" is 400x224
     * (~17 KB). Shikimori's last-resort screenshots stay untouched because not every older
     * screenshot has a preview variant.
     */
    fun optimizeStillUrl(url: String): String {
        val marker = "static.tvmaze.com/uploads/images/"
        val start = url.indexOf(marker)
        if (start < 0) return url
        val variantStart = start + marker.length
        val slash = url.indexOf('/', variantStart)
        if (slash < 0) return url
        val variant = url.substring(variantStart, slash)
        if (variant == "large_landscape") return url
        return buildString(url.length) {
            append(url, 0, variantStart)
            append("large_landscape")
            append(url, slash, url.length)
        }
    }

    private val EPISODE_NUMBER = Regex("(?i)\\bepisode\\s*(\\d+)")
    private val EPISODE_PREFIX = Regex("(?i)^\\s*episode\\s*\\d+\\s*[-–—:]\\s*")
    private val SEASON_PREFIX = Regex("\\b(?:season|staffel|cour)\\s*(\\d+)\\b")
    private val SEASON_ORDINAL = Regex("\\b(\\d+)\\s*(?:st|nd|rd|th)\\s+season\\b")
    private val STOP_WORDS = setOf(
        "the", "a", "an", "of", "and", "is", "to", "in", "on", "for", "no", "wa", "ga", "wo", "de", "ni", "o",
    )

    private data class Still(val url: String, val title: String?)
    private data class TitleTokens(val title: Set<String>, val original: Set<String>?)
    private data class Candidate(
        val id: String,
        val names: List<String>,
        val episodes: Int?,
        val format: String,
        val stills: Map<Int, Still> = emptyMap(),
    )

    private class TtlCache<K, V>(private val maxEntries: Int, private val ttlMs: Long) {
        private data class Entry<T>(val value: T, val expiresAt: Long)

        private val map = object : LinkedHashMap<K, Entry<V>>(maxEntries + 1, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, Entry<V>>?): Boolean =
                size > maxEntries
        }

        fun get(key: K): V? = synchronized(this) {
            val entry = map[key]
            when {
                entry == null -> null
                entry.expiresAt <= System.currentTimeMillis() -> {
                    map.remove(key)
                    null
                }

                else -> entry.value
            }
        }

        fun put(key: K, value: V) {
            synchronized(this) {
                map[key] = Entry(value, System.currentTimeMillis() + ttlMs)
            }
        }
    }

    private val seasonCache = TtlCache<String, Map<Int, String>>(CACHE_MAX_ENTRIES, CACHE_TTL_MS)
    private val tvmazeShowCache =
        TtlCache<String, Map<Int, Map<Int, Still>>>(TVMAZE_CACHE_MAX_ENTRIES, CACHE_TTL_MS)
    private val anilistQueryCache = TtlCache<String, List<Candidate>>(QUERY_CACHE_MAX_ENTRIES, CACHE_TTL_MS)
    private val kitsuSearchCache = TtlCache<String, List<Candidate>>(QUERY_CACHE_MAX_ENTRIES, CACHE_TTL_MS)
    private val shikimoriSearchCache = TtlCache<String, List<Candidate>>(QUERY_CACHE_MAX_ENTRIES, CACHE_TTL_MS)
    private val shikimoriDetailCache = TtlCache<String, Candidate>(QUERY_CACHE_MAX_ENTRIES, CACHE_TTL_MS)
    private val shikimoriShotsCache = TtlCache<String, List<String>>(QUERY_CACHE_MAX_ENTRIES, CACHE_TTL_MS)
    private val seasonLocks = KeyLocks(64)
    private val queryLocks = KeyLocks(128)

    /**
     * Returns a map of episode number -> preview image URL for the given season, or an empty
     * map if no confident match (or no previews) exists.
     */
    suspend fun forSeason(
        sourceId: String,
        title: String,
        seasonNumber: Int,
        episodes: List<EpisodeItem>,
    ): Map<Int, String> = withContext(Work.parseDispatcher) {
        val caps = Sources.capabilities(sourceId)
        if (!caps.episodeArt) return@withContext emptyMap()
        if (title.isBlank() || episodes.isEmpty()) return@withContext emptyMap()
        val cleanTitle = title.trim()
        val byNumber = episodes.associateBy { it.number }
        val wanted = byNumber.keys
        val episodeSignature = episodes.joinToString("|") {
            it.number.toString() + ":" + it.titleOriginal.orEmpty() + ":" + it.title
        }
        val cacheKey = sourceId + "\u0000" + cleanTitle.lowercase() + "\u0000" +
                seasonNumber + "\u0000" + episodeSignature
        seasonCache.get(cacheKey)?.let { return@withContext it }
        seasonLocks.lock(cacheKey).withLock {
            seasonCache.get(cacheKey)?.let { return@withLock it }
            val result = LinkedHashMap<Int, String>()
            val episodeTokens = HashMap<Int, TitleTokens>(byNumber.size)
            fun tokensFor(number: Int): TitleTokens = episodeTokens.getOrPut(number) {
                val ep = byNumber.getValue(number)
                val originalTokens = ep.titleOriginal?.takeIf { it.isNotBlank() }?.let { titleTokens(it) }
                TitleTokens(titleTokens(ep.title), originalTokens)
            }

            fun merge(stills: Map<Int, Still>) {
                for ((number, still) in stills) {
                    if (number in result || number !in wanted) continue
                    val accepted = if (still.title.isNullOrBlank()) {
                        true
                    } else {
                        acceptsTitle(still.title, tokensFor(number))
                    }
                    if (accepted) {
                        result[number] = still.url
                        if (result.size >= wanted.size) return
                    }
                }
            }

            // 1) TVMaze — works for anime and live-action series and usually fills a whole season
            //    with a single request.
            merge(tvmazeStills(cleanTitle, seasonNumber))
            if (result.size < wanted.size) {
                // 2) AniList
                merge(anilistStills(cleanTitle, seasonNumber, episodes.size))
                if (result.size < wanted.size) {
                    // 3) Kitsu
                    merge(kitsuStills(cleanTitle, seasonNumber, episodes.size, wanted))
                    if (result.size < wanted.size && caps.shikimoriFallback) {
                        // 4) Shikimori screenshots as last resort (anime only)
                        merge(shikimoriStills(cleanTitle, seasonNumber, episodes.size, wanted))
                    }
                }
            }
            seasonCache.put(cacheKey, result)
            result
        }
    }

    /** Reject a still when its title clearly belongs to a different episode (or season). */
    private fun acceptsTitle(candidateTitle: String?, tokens: TitleTokens): Boolean {
        val raw = candidateTitle?.trim().orEmpty()
        if (raw.isBlank()) return true
        val cleaned = raw.replace(EPISODE_PREFIX, "").trim()
        if (cleaned.isBlank()) return true
        val originalTokens = tokens.original ?: return true
        val candidateTokens = titleTokens(cleaned)
        return tokensMatch(candidateTokens, originalTokens) || tokensMatch(candidateTokens, tokens.title)
    }

    private fun tokensMatch(candidateTokens: Set<String>, targetTokens: Set<String>): Boolean {
        if (candidateTokens.isEmpty() || targetTokens.isEmpty()) return false
        val common = candidateTokens.count { it in targetTokens }
        return common.toDouble() / minOf(candidateTokens.size, targetTokens.size) >= 0.5
    }

    private fun titleTokens(value: String): Set<String> = tokensOf(value, 2)

    private fun tokens(value: String): Set<String> = tokensOf(value, 1)

    private fun tokensOf(value: String, minLength: Int): Set<String> {
        val lower = value.lowercase()
        val out = HashSet<String>()
        var start = -1
        for (i in lower.indices) {
            val c = lower[i]
            if (c in 'a'..'z' || c in '0'..'9') {
                if (start < 0) start = i
            } else if (start >= 0) {
                if (i - start > minLength) {
                    val token = lower.substring(start, i)
                    if (token !in STOP_WORDS) out.add(token)
                }
                start = -1
            }
        }
        if (start >= 0 && lower.length - start > minLength) {
            val token = lower.substring(start)
            if (token !in STOP_WORDS) out.add(token)
        }
        return out
    }

    private fun normalize(value: String): String {
        val lower = value.lowercase()
        val sb = StringBuilder(lower.length)
        var pendingSpace = false
        for (c in lower) {
            if (c in 'a'..'z' || c in '0'..'9') {
                if (pendingSpace && sb.isNotEmpty()) sb.append(' ')
                pendingSpace = false
                sb.append(c)
            } else {
                pendingSpace = true
            }
        }
        return sb.toString()
    }

    private fun seasonMarker(name: String): Int? {
        val normalized = normalize(name)
        SEASON_PREFIX.find(normalized)?.let { return it.groupValues[1].toIntOrNull() }
        SEASON_ORDINAL.find(normalized)?.let { return it.groupValues[1].toIntOrNull() }
        return null
    }

    private fun score(candidate: Candidate, baseTokens: Set<String>, seasonNumber: Int, episodeCount: Int): Int {
        if (baseTokens.isEmpty()) return -1000
        val overlap = candidate.names.maxOfOrNull { name ->
            val candidateTokens = tokens(name)
            baseTokens.count { it in candidateTokens }
        } ?: 0
        if (overlap == 0) return -1000

        var score = overlap * 8
        val markers = candidate.names.mapNotNull { seasonMarker(it) }.toSet()
        score += if (seasonNumber > 1) {
            when {
                seasonNumber in markers -> 150
                markers.isNotEmpty() -> -200
                else -> -40
            }
        } else {
            when {
                1 in markers -> 100
                markers.isNotEmpty() -> -200
                else -> 30
            }
        }
        candidate.episodes?.let { count ->
            score += if (count == episodeCount) 120 else -60
        }
        score += when (candidate.format) {
            "TV", "TV_SHORT", "ONA" -> 25
            "OVA", "SPECIAL" -> -60
            "MOVIE", "MUSIC" -> -200
            else -> 0
        }
        return score
    }

    private fun pickBest(
        candidates: Collection<Candidate>,
        baseTokens: Set<String>,
        seasonNumber: Int,
        episodeCount: Int,
        requireStills: Boolean,
    ): Candidate? {
        if (baseTokens.isEmpty()) return null
        var best: Candidate? = null
        var bestScore = Int.MIN_VALUE
        for (candidate in candidates) {
            if (requireStills && candidate.stills.isEmpty()) continue
            val candidateScore = score(candidate, baseTokens, seasonNumber, episodeCount)
            if (candidateScore >= 30 && (best == null || candidateScore > bestScore)) {
                best = candidate
                bestScore = candidateScore
            }
        }
        return best
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")

    private suspend fun httpGet(
        url: String,
        headers: Map<String, String> = emptyMap(),
        userAgent: String = Net.UA,
    ): String? = withContext(Dispatchers.IO) {
        httpPermits.withPermit {
            runCatchingSafe {
                val builder = Request.Builder()
                    .url(url)
                    .header("User-Agent", userAgent)
                    .header("Accept", "application/json")
                for ((key, value) in headers) builder.header(key, value)
                client.newCall(builder.build()).awaitResponse().use { response ->
                    if (response.isSuccessful) response.body?.string() else null
                }
            }.getOrNull()
        }
    }

    // ------------------------------------------------------------------ TVMaze

    private suspend fun tvmazeStills(title: String, seasonNumber: Int): Map<Int, Still> {
        val cacheKey = title.trim().lowercase()
        val seasons = tvmazeShowCache.get(cacheKey) ?: queryLocks.lock("tvmaze:$cacheKey").withLock {
            tvmazeShowCache.get(cacheKey) ?: run {
                val body = httpGet("$TVMAZE_ENDPOINT/singlesearch/shows?q=${encode(title)}&embed=episodes")
                if (body == null) {
                    emptyMap<Int, Map<Int, Still>>()
                } else {
                    val parsed: Map<Int, Map<Int, Still>> = runCatching<Map<Int, Map<Int, Still>>> {
                        val root = JSONObject(body)
                        val episodes = root.optJSONObject("_embedded")?.optJSONArray("episodes")
                            ?: return@runCatching emptyMap<Int, Map<Int, Still>>()
                        val bySeason = LinkedHashMap<Int, LinkedHashMap<Int, Still>>()
                        for (i in 0 until episodes.length()) {
                            val ep = episodes.optJSONObject(i) ?: continue
                            val season = ep.optInt("season", -1)
                            val number = ep.optInt("number", -1)
                            if (number <= 0) continue
                            val image = ep.optJSONObject("image") ?: continue
                            val url = optimizeStillUrl(
                                image.optString("original").takeIf { it.startsWith("http") }
                                    ?: image.optString("medium").takeIf { it.startsWith("http") }
                                    ?: continue
                            )
                            var seasonStills = bySeason[season]
                            if (seasonStills == null) {
                                seasonStills = LinkedHashMap()
                                bySeason[season] = seasonStills
                            }
                            seasonStills.putIfAbsent(number, Still(url, ep.optString("name")))
                        }
                        bySeason
                    }.getOrDefault(emptyMap())
                    tvmazeShowCache.put(cacheKey, parsed)
                    parsed
                }
            }
        }
        return seasons[seasonNumber].orEmpty()
    }

    // ----------------------------------------------------------------- AniList

    private fun parseAniList(body: String): List<Candidate> {
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return emptyList()
        val media = root.optJSONObject("data")?.optJSONObject("Page")?.optJSONArray("media")
            ?: return emptyList()
        val result = ArrayList<Candidate>()
        for (i in 0 until media.length()) {
            val m = media.optJSONObject(i) ?: continue
            val names = ArrayList<String>()
            m.optJSONObject("title")?.let { t ->
                t.optString("romaji").takeIf { it.isNotBlank() }?.let(names::add)
                t.optString("english").takeIf { it.isNotBlank() }?.let(names::add)
            }
            val synonyms = m.optJSONArray("synonyms")
            if (synonyms != null) {
                for (j in 0 until synonyms.length()) {
                    synonyms.optString(j).takeIf { it.isNotBlank() }?.let(names::add)
                }
            }
            val episodeEntries = m.optJSONArray("streamingEpisodes") ?: continue
            val stills = LinkedHashMap<Int, Still>()
            for (j in 0 until episodeEntries.length()) {
                val ep = episodeEntries.optJSONObject(j) ?: continue
                val thumb = ep.optString("thumbnail").trim()
                if (!thumb.startsWith("http")) continue
                val epTitle = ep.optString("title")
                val number = EPISODE_NUMBER.find(epTitle)?.groupValues?.get(1)?.toIntOrNull() ?: (j + 1)
                stills.putIfAbsent(number, Still(thumb, epTitle))
            }
            if (stills.isEmpty()) continue
            val episodeCount = if (m.isNull("episodes")) null else m.optInt("episodes").takeIf { it > 0 }
            result.add(
                Candidate(
                    id = m.optInt("id").toString(),
                    names = names,
                    episodes = episodeCount,
                    format = m.optString("format").uppercase(),
                    stills = stills,
                )
            )
        }
        return result
    }

    private suspend fun queryAniList(term: String): List<Candidate> {
        anilistQueryCache.get(term)?.let { return it }
        return queryLocks.lock("anilist:$term").withLock {
            anilistQueryCache.get(term)?.let { return@withLock it }
            val payload = JSONObject().apply {
                put("query", ANILIST_QUERY)
                put("variables", JSONObject().put("search", term))
            }.toString()
            val body = withContext(Dispatchers.IO) {
                httpPermits.withPermit {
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
                }
            }
            if (body == null) return@withLock emptyList()
            val parsed = parseAniList(body)
            anilistQueryCache.put(term, parsed)
            parsed
        }
    }

    private suspend fun anilistStills(title: String, seasonNumber: Int, episodeCount: Int): Map<Int, Still> {
        val baseTokens = tokens(title)
        val candidates = LinkedHashMap<String, Candidate>()
        for (candidate in queryAniList(title)) candidates.putIfAbsent(candidate.id, candidate)
        var best = pickBest(candidates.values, baseTokens, seasonNumber, episodeCount, requireStills = true)
        if (best == null && seasonNumber > 1) {
            for (candidate in queryAniList("$title Season $seasonNumber")) {
                candidates.putIfAbsent(candidate.id, candidate)
            }
            best = pickBest(candidates.values, baseTokens, seasonNumber, episodeCount, requireStills = true)
        }
        return best?.stills ?: emptyMap()
    }

    // ------------------------------------------------------------------- Kitsu

    private fun parseKitsuSearch(body: String): List<Candidate> {
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return emptyList()
        val data = root.optJSONArray("data") ?: return emptyList()
        val result = ArrayList<Candidate>()
        for (i in 0 until data.length()) {
            val item = data.optJSONObject(i) ?: continue
            val attrs = item.optJSONObject("attributes") ?: continue
            val names = ArrayList<String>()
            attrs.optString("canonicalTitle").takeIf { it.isNotBlank() }?.let(names::add)
            attrs.optJSONObject("titles")?.let { titles ->
                for (key in titles.keys()) {
                    titles.optString(key).takeIf { it.isNotBlank() }?.let(names::add)
                }
            }
            attrs.optJSONArray("abbreviatedTitles")?.let { abbr ->
                for (j in 0 until abbr.length()) {
                    abbr.optString(j).takeIf { it.isNotBlank() }?.let(names::add)
                }
            }
            val subtype = attrs.optString("subtype")
            if (subtype.equals("music", ignoreCase = true)) continue
            val episodeCount = attrs.optInt("episodeCount", 0).takeIf { it > 0 }
            result.add(
                Candidate(
                    id = item.optString("id"),
                    names = names.distinct(),
                    episodes = episodeCount,
                    format = subtype.uppercase(),
                )
            )
        }
        return result
    }

    private suspend fun queryKitsuSearch(title: String): List<Candidate> {
        kitsuSearchCache.get(title)?.let { return it }
        return queryLocks.lock("kitsu:$title").withLock {
            kitsuSearchCache.get(title)?.let { return@withLock it }
            val body = httpGet(
                "$KITSU_ENDPOINT/anime?filter%5Btext%5D=${encode(title)}&page%5Blimit%5D=10",
                headers = KITSU_HEADERS,
            )
            if (body == null) return@withLock emptyList()
            val parsed = parseKitsuSearch(body)
            kitsuSearchCache.put(title, parsed)
            parsed
        }
    }

    private suspend fun queryKitsuEpisodes(animeId: String, wanted: Collection<Int>): Map<Int, Still> {
        val stills = LinkedHashMap<Int, Still>()
        for (page in 0 until 4) {
            val offset = page * 20
            val url = "$KITSU_ENDPOINT/anime/$animeId/episodes?page%5Blimit%5D=20&page%5Boffset%5D=$offset&sort=number"
            val body = httpGet(url, headers = KITSU_HEADERS) ?: break
            val parsed = runCatching<Map<Int, Still>> {
                val data = JSONObject(body).optJSONArray("data") ?: return@runCatching emptyMap()
                val entries = LinkedHashMap<Int, Still>()
                for (i in 0 until data.length()) {
                    val item = data.optJSONObject(i) ?: continue
                    val attrs = item.optJSONObject("attributes") ?: continue
                    val number = attrs.optInt("number", -1)
                    if (number <= 0) continue
                    val thumb = attrs.optJSONObject("thumbnail")?.optString("original")?.trim().orEmpty()
                    if (!thumb.startsWith("http")) continue
                    val epTitle = attrs.optString("canonicalTitle").ifBlank {
                        attrs.optJSONObject("titles")?.optString("en").orEmpty()
                    }
                    entries.putIfAbsent(number, Still(thumb, epTitle))
                }
                entries
            }.getOrElse { emptyMap() }
            for ((number, still) in parsed) stills.putIfAbsent(number, still)
            if (parsed.size < 20) break
            if (wanted.isNotEmpty() && wanted.all { it in stills }) break
        }
        return stills
    }

    private suspend fun kitsuStills(
        title: String,
        seasonNumber: Int,
        episodeCount: Int,
        episodeNumbers: Collection<Int>,
    ): Map<Int, Still> {
        val baseTokens = tokens(title)
        val candidates = LinkedHashMap<String, Candidate>()
        for (candidate in queryKitsuSearch(title)) candidates.putIfAbsent(candidate.id, candidate)
        var best = pickBest(candidates.values, baseTokens, seasonNumber, episodeCount, requireStills = false)
        if (best == null && seasonNumber > 1) {
            for (candidate in queryKitsuSearch("$title Season $seasonNumber")) {
                candidates.putIfAbsent(candidate.id, candidate)
            }
            best = pickBest(candidates.values, baseTokens, seasonNumber, episodeCount, requireStills = false)
        }
        val id = best?.id ?: return emptyMap()
        return queryKitsuEpisodes(id, episodeNumbers)
    }

    // --------------------------------------------------------------- Shikimori

    private suspend fun queryShikimoriSearch(query: String): List<Candidate> {
        shikimoriSearchCache.get(query)?.let { return it }
        return queryLocks.lock("shikisearch:$query").withLock {
            shikimoriSearchCache.get(query)?.let { return@withLock it }
            val body = httpGet(
                "$SHIKIMORI_ENDPOINT/api/animes?search=${encode(query)}&limit=10",
                userAgent = SHIKIMORI_UA,
            )
            if (body == null) return@withLock emptyList()
            val parsed = runCatching<List<Candidate>> {
                val arr = org.json.JSONArray(body)
                val out = ArrayList<Candidate>()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val names = ArrayList<String>()
                    o.optString("name").takeIf { it.isNotBlank() }?.let(names::add)
                    o.optString("russian").takeIf { it.isNotBlank() }?.let(names::add)
                    val kind = o.optString("kind")
                    if (kind.equals("music", ignoreCase = true)) continue
                    val episodes = o.optInt("episodes", 0).takeIf { it > 0 }
                    out.add(
                        Candidate(
                            id = o.optString("id"),
                            names = names,
                            episodes = episodes,
                            format = kind.uppercase(),
                        )
                    )
                }
                out
            }.getOrDefault(emptyList())
            shikimoriSearchCache.put(query, parsed)
            parsed
        }
    }

    private suspend fun shikimoriDetail(candidate: Candidate): Candidate {
        shikimoriDetailCache.get(candidate.id)?.let { return it }
        return queryLocks.lock("shikidetail:${candidate.id}").withLock {
            shikimoriDetailCache.get(candidate.id)?.let { return@withLock it }
            val body = httpGet(
                "$SHIKIMORI_ENDPOINT/api/animes/${candidate.id}",
                userAgent = SHIKIMORI_UA,
            )
            if (body == null) {
                candidate
            } else {
                val detailed = runCatching {
                    val o = JSONObject(body)
                    val names = ArrayList(candidate.names)
                    o.optString("name").takeIf { it.isNotBlank() }?.let(names::add)
                    o.optString("russian").takeIf { it.isNotBlank() }?.let(names::add)
                    for (field in SHIKIMORI_NAME_FIELDS) {
                        o.optJSONArray(field)?.let { arr ->
                            for (i in 0 until arr.length()) {
                                arr.optString(i).takeIf { it.isNotBlank() }?.let(names::add)
                            }
                        }
                    }
                    val episodes = o.optInt("episodes", 0).takeIf { it > 0 } ?: candidate.episodes
                    val kind = o.optString("kind").uppercase().ifBlank { candidate.format }
                    candidate.copy(names = names.distinct(), episodes = episodes, format = kind)
                }.getOrElse { candidate }
                shikimoriDetailCache.put(candidate.id, detailed)
                detailed
            }
        }
    }

    private suspend fun shikimoriScreenshots(id: String): List<String> {
        shikimoriShotsCache.get(id)?.let { return it }
        return queryLocks.lock("shikishots:$id").withLock {
            shikimoriShotsCache.get(id)?.let { return@withLock it }
            val body = httpGet(
                "$SHIKIMORI_ENDPOINT/api/animes/$id/screenshots",
                userAgent = SHIKIMORI_UA,
            )
            if (body == null) return@withLock emptyList()
            val parsed = runCatching<List<String>> {
                val arr = org.json.JSONArray(body)
                val out = ArrayList<String>()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val raw = o.optString("original")
                    if (raw.isBlank()) continue
                    out.add(if (raw.startsWith("http")) raw else "$SHIKIMORI_ENDPOINT$raw")
                }
                out
            }.getOrDefault(emptyList())
            shikimoriShotsCache.put(id, parsed)
            parsed
        }
    }

    private suspend fun shikimoriStills(
        title: String,
        seasonNumber: Int,
        episodeCount: Int,
        episodeNumbers: Collection<Int>,
    ): Map<Int, Still> {
        val candidates = LinkedHashMap<String, Candidate>()
        for (candidate in queryShikimoriSearch(title)) candidates.putIfAbsent(candidate.id, candidate)
        if (seasonNumber > 1) {
            for (candidate in queryShikimoriSearch("$title Season $seasonNumber")) {
                candidates.putIfAbsent(candidate.id, candidate)
            }
        }
        val baseTokens = tokens(title)
        val top = candidates.values
            .map { it to score(it, baseTokens, seasonNumber, episodeCount) }
            .sortedByDescending { it.second }
            .take(3)
            .map { it.first }
        val detailed: List<Candidate> = if (top.isEmpty()) {
            emptyList()
        } else {
            coroutineScope {
                top.map { async { shikimoriDetail(it) } }.awaitAll()
            }
        }
        val best = pickBest(detailed, baseTokens, seasonNumber, episodeCount, requireStills = false)
            ?: return emptyMap()
        val shots = shikimoriScreenshots(best.id)
        if (shots.isEmpty()) return emptyMap()
        val out = LinkedHashMap<Int, Still>()
        val numbers = episodeNumbers.distinct().sorted()
        for ((index, number) in numbers.withIndex()) {
            out[number] = Still(shots[index % shots.size], null)
        }
        return out
    }
}
