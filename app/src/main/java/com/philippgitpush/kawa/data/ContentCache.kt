package com.philippgitpush.kawa.data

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
    private fun episodesKey(sourceId: String, seasonId: String) = "episodes-v4|$sourceId|$seasonId"
    private fun genresKey(sourceId: String) = "genres|$sourceId"
    private fun mediaListKey(sourceId: String, requestKey: String) = "list|$sourceId|$requestKey"

    fun loadDetails(sourceId: String, mediaId: String): MediaDetails? {
        val raw = Store.loadMeta(detailsKey(sourceId, mediaId), TTL_DETAILS_MS) ?: return null
        return runCatching { ContentCodec.decodeDetails(raw) }.getOrNull()
    }

    fun saveDetails(sourceId: String, mediaId: String, details: MediaDetails) {
        Store.saveMetaAsync(detailsKey(sourceId, mediaId)) { ContentCodec.encodeDetails(details) }
    }

    fun loadEpisodes(sourceId: String, seasonId: String): List<EpisodeItem>? {
        val raw = Store.loadMeta(episodesKey(sourceId, seasonId), TTL_EPISODES_MS) ?: return null
        val episodes = runCatching { ContentCodec.decodeEpisodes(raw) }.getOrNull() ?: return null
        val now = System.currentTimeMillis()
        return episodes.takeIf { it.isNotEmpty() && it.none { ep -> (ep.releaseAtMs ?: Long.MAX_VALUE) <= now } }
    }

    fun saveEpisodes(sourceId: String, seasonId: String, episodes: List<EpisodeItem>) {
        if (episodes.isEmpty()) return
        Store.saveMetaAsync(episodesKey(sourceId, seasonId)) {
            ContentCodec.encodeEpisodes(episodes)
        }
    }

    fun loadGenres(sourceId: String): List<GenreRef>? {
        val raw = Store.loadMeta(genresKey(sourceId), TTL_GENRES_MS) ?: return null
        return runCatching { ContentCodec.decodeGenres(raw) }.getOrNull()?.takeIf { it.isNotEmpty() }
    }

    fun saveGenres(sourceId: String, genres: List<GenreRef>) {
        if (genres.isEmpty()) return
        Store.saveMetaAsync(genresKey(sourceId)) { ContentCodec.encodeGenres(genres) }
    }

    fun loadMediaPage(sourceId: String, requestKey: String): MediaPage? {
        val raw = Store.loadMeta(mediaListKey(sourceId, requestKey), TTL_MEDIA_LIST_MS) ?: return null
        return runCatching { ContentCodec.decodeMediaPage(raw) }.getOrNull()
    }

    fun saveMediaPage(sourceId: String, requestKey: String, page: MediaPage) {
        if (page.items.isEmpty() && !page.hasMore) return
        Store.saveMetaAsync(mediaListKey(sourceId, requestKey)) { ContentCodec.encodeMediaPage(page) }
    }
}
