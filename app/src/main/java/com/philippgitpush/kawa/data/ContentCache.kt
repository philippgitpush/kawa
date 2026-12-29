package com.philippgitpush.kawa.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * Persistent JSON cache for scraped details, episode lists and genres. Keeps navigation instant
 * on slow devices and across cold starts instead of re-fetching/parsing pages every time.
 * All load/save calls hit SQLite and must be called from a background dispatcher.
 */
object ContentCache {
    private const val TTL_DETAILS_MS = 12L * 60 * 60 * 1000
    private const val TTL_EPISODES_MS = 6L * 60 * 60 * 1000
    private const val TTL_GENRES_MS = 24L * 60 * 60 * 1000
    private const val TTL_MEDIA_LIST_MS = 6L * 60 * 60 * 1000

    private fun detailsKey(sourceId: String, mediaId: String) = "details|$sourceId|$mediaId"
    private fun episodesKey(sourceId: String, seasonId: String) = "episodes-v3|$sourceId|$seasonId"
    private fun genresKey(sourceId: String) = "genres|$sourceId"
    private fun mediaListKey(sourceId: String, requestKey: String) = "list|$sourceId|$requestKey"

    fun loadDetails(sourceId: String, mediaId: String): MediaDetails? {
        val raw = Store.loadMeta(detailsKey(sourceId, mediaId), TTL_DETAILS_MS) ?: return null
        return runCatching { decodeDetails(raw) }.getOrNull()
    }

    fun saveDetails(sourceId: String, mediaId: String, details: MediaDetails) {
        Store.saveMetaAsync(detailsKey(sourceId, mediaId)) { encodeDetails(details) }
    }

    fun loadEpisodes(sourceId: String, seasonId: String): List<EpisodeItem>? {
        val raw = Store.loadMeta(episodesKey(sourceId, seasonId), TTL_EPISODES_MS) ?: return null
        return runCatching { decodeEpisodes(raw) }.getOrNull()?.takeIf { it.isNotEmpty() }
    }

    fun saveEpisodes(sourceId: String, seasonId: String, episodes: List<EpisodeItem>) {
        if (episodes.isEmpty()) return
        Store.saveMetaAsync(episodesKey(sourceId, seasonId)) { encodeEpisodes(episodes) }
    }

    fun loadGenres(sourceId: String): List<GenreRef>? {
        val raw = Store.loadMeta(genresKey(sourceId), TTL_GENRES_MS) ?: return null
        return runCatching { decodeGenres(raw) }.getOrNull()?.takeIf { it.isNotEmpty() }
    }

    fun saveGenres(sourceId: String, genres: List<GenreRef>) {
        if (genres.isEmpty()) return
        Store.saveMetaAsync(genresKey(sourceId)) { encodeGenres(genres) }
    }

    fun loadMediaPage(sourceId: String, requestKey: String): MediaPage? {
        val raw = Store.loadMeta(mediaListKey(sourceId, requestKey), TTL_MEDIA_LIST_MS) ?: return null
        return runCatching { decodeMediaPage(raw) }.getOrNull()
    }

    fun saveMediaPage(sourceId: String, requestKey: String, page: MediaPage) {
        if (page.items.isEmpty() && !page.hasMore) return
        Store.saveMetaAsync(mediaListKey(sourceId, requestKey)) { encodeMediaPage(page) }
    }

    private fun encodeMediaPage(page: MediaPage): String = JSONObject().apply {
        put("items", JSONArray().apply { page.items.forEach { put(encodeSummary(it)) } })
        put("page", page.page)
        put("hasMore", page.hasMore)
    }.toString()

    private fun decodeMediaPage(raw: String): MediaPage {
        if (raw.trimStart().startsWith("[")) {
            return MediaPage(decodeMediaList(raw), page = 1, hasMore = false)
        }
        val root = JSONObject(raw)
        val arr = root.optJSONArray("items") ?: JSONArray()
        val items = ArrayList<MediaSummary>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("id").isBlank()) continue
            items.add(decodeSummary(o))
        }
        return MediaPage(
            items = items,
            page = root.optInt("page", 1).coerceAtLeast(1),
            hasMore = root.optBoolean("hasMore", false),
        )
    }

    // ------------------------------------------------------------------ codec

    private fun encodeSummary(s: MediaSummary): JSONObject = JSONObject().apply {
        put("sourceId", s.sourceId)
        put("kind", s.kind.name)
        put("id", s.id)
        put("title", s.title)
        put("poster", s.poster ?: "")
        put("banner", s.banner ?: "")
    }

    private fun decodeMediaList(raw: String): List<MediaSummary> {
        val arr = JSONArray(raw)
        val out = ArrayList<MediaSummary>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("id").isBlank()) continue
            out.add(decodeSummary(o))
        }
        return out
    }

    private fun parseKind(raw: String): MediaKind = when (raw) {
        "SERIES" -> MediaKind.SERIES
        "MOVIE" -> MediaKind.MOVIE
        else -> MediaKind.ANIME
    }

    private fun decodeSummary(o: JSONObject): MediaSummary {
        val sourceId = o.optString("sourceId")
        return MediaSummary(
            sourceId = sourceId,
            kind = parseKind(o.optString("kind")),
            id = o.optString("id"),
            title = o.optString("title"),
            poster = upgradeCoverUrl(o.optString("poster"), sourceId),
            banner = upgradeCoverUrl(o.optString("banner"), sourceId),
        )
    }

    private fun encodeDetails(d: MediaDetails): String = JSONObject().apply {
        put("summary", encodeSummary(d.summary))
        put("overview", d.overview ?: "")
        put("genres", JSONArray().apply { d.genres.forEach { put(it) } })
        put("cast", JSONArray().apply { d.cast.forEach { put(it) } })
        put("year", d.year ?: "")
        if (d.rating != null) put("rating", d.rating)
        put("seasons", JSONArray().apply {
            d.seasons.forEach { season ->
                put(JSONObject().apply {
                    put("number", season.number)
                    put("label", season.label)
                    put("id", season.id)
                })
            }
        })
        put("isMovie", d.isMovie)
        d.status?.let { put("status", it) }
        d.episodeCount?.let { put("episodeCount", it) }
        d.runtimeMinutes?.let { put("runtimeMinutes", it) }
        d.studio?.let { put("studio", it) }
        d.originalTitle?.let { put("originalTitle", it) }
        d.trailerUrl?.let { put("trailerUrl", it) }
    }.toString()

    private fun decodeDetails(raw: String): MediaDetails {
        val root = JSONObject(raw)
        val summary = root.optJSONObject("summary")?.let { decodeSummary(it) }
            ?: error("missing summary")
        val genres = root.optJSONArray("genres")?.let { arr ->
            val out = ArrayList<String>(arr.length())
            for (i in 0 until arr.length()) arr.optString(i).takeIf { it.isNotBlank() }?.let { out.add(it) }
            out
        }.orEmpty()
        val cast = root.optJSONArray("cast")?.let { arr ->
            val out = ArrayList<String>(arr.length())
            for (i in 0 until arr.length()) arr.optString(i).takeIf { it.isNotBlank() }?.let { out.add(it) }
            out
        }.orEmpty()
        val seasons = root.optJSONArray("seasons")?.let { arr ->
            val out = ArrayList<SeasonRef>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id")
                if (id.isBlank()) continue
                out.add(
                    SeasonRef(
                        number = o.optInt("number"),
                        label = o.optString("label"),
                        id = id,
                    )
                )
            }
            out
        }.orEmpty()
        return MediaDetails(
            summary = summary,
            overview = root.optString("overview").takeIf { it.isNotBlank() },
            genres = genres,
            cast = cast,
            year = root.optString("year").takeIf { it.isNotBlank() },
            rating = if (root.has("rating")) root.optDouble("rating").takeIf { !it.isNaN() } else null,
            seasons = seasons,
            isMovie = root.optBoolean("isMovie"),
            status = root.optString("status").takeIf { it.isNotBlank() },
            episodeCount = if (root.has("episodeCount")) root.optInt("episodeCount").takeIf { it > 0 } else null,
            runtimeMinutes = if (root.has("runtimeMinutes")) root.optInt("runtimeMinutes").takeIf { it > 0 } else null,
            studio = root.optString("studio").takeIf { it.isNotBlank() },
            originalTitle = root.optString("originalTitle").takeIf { it.isNotBlank() },
            trailerUrl = root.optString("trailerUrl").takeIf { it.isNotBlank() },
        )
    }

    private fun encodeEpisodes(episodes: List<EpisodeItem>): String = JSONArray().apply {
        episodes.forEach { ep ->
            put(JSONObject().apply {
                put("number", ep.number)
                put("title", ep.title)
                put("titleOriginal", ep.titleOriginal ?: "")
                put("id", ep.id)
                put("providers", JSONArray(ep.providers))
                put("labels", JSONArray(ep.labels))
                put("upcoming", ep.upcoming)
                put("languages", JSONArray().apply {
                    ep.languages.forEach { language ->
                        put(JSONObject().apply {
                            put("flag", language.flag)
                            put("label", language.label)
                            put("kind", language.kind?.name)
                        })
                    }
                })
            })
        }
    }.toString()

    private fun decodeEpisodes(raw: String): List<EpisodeItem> {
        val arr = JSONArray(raw)
        val out = ArrayList<EpisodeItem>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id")
            if (id.isBlank()) continue
            val providers = o.optJSONArray("providers")?.let { pa ->
                val p = ArrayList<String>(pa.length())
                for (j in 0 until pa.length()) pa.optString(j).takeIf { it.isNotBlank() }?.let { p.add(it) }
                p
            }.orEmpty()
            out.add(
                EpisodeItem(
                    number = o.optInt("number"),
                    title = o.optString("title"),
                    titleOriginal = o.optString("titleOriginal").takeIf { it.isNotBlank() },
                    id = id,
                    providers = providers,
                    labels = o.optJSONArray("labels")?.let { labels ->
                        (0 until labels.length()).mapNotNull { labels.optString(it).takeIf(String::isNotBlank) }
                    }.orEmpty(),
                    upcoming = o.optBoolean("upcoming"),
                    languages = o.optJSONArray("languages")?.let { languages ->
                        (0 until languages.length()).mapNotNull { index ->
                            val language = languages.optJSONObject(index) ?: return@mapNotNull null
                            val label = language.optString("label").takeIf(String::isNotBlank) ?: return@mapNotNull null
                            EpisodeLanguage(
                                flag = language.optString("flag").takeIf(String::isNotBlank),
                                label = label,
                                kind = EpisodeLanguageKind.entries.firstOrNull {
                                    it.name.equals(language.optString("kind"), ignoreCase = true)
                                },
                            )
                        }
                    }.orEmpty(),
                )
            )
        }
        return out
    }

    private fun encodeGenres(genres: List<GenreRef>): String = JSONArray().apply {
        genres.forEach { g ->
            put(JSONObject().apply {
                put("id", g.id)
                put("name", g.name)
            })
        }
    }.toString()

    private fun decodeGenres(raw: String): List<GenreRef> {
        val arr = JSONArray(raw)
        val out = ArrayList<GenreRef>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id")
            val name = o.optString("name")
            if (id.isBlank() || name.isBlank()) continue
            out.add(GenreRef(id, name))
        }
        return out
    }
}
