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

    internal fun key(kind: String, source: Source?, item: String = ""): String? {
        if (source == null || source.requiredUpdate != null) return null
        val revision = source.contentRevision
        return "content-v2|$kind|" + source.id.length + ":" + source.id + "|" + revision.length + ":$revision|$item"
    }

    fun loadDetails(source: Source, mediaId: String): MediaDetails? {
        val raw = Store.loadMeta(key("details", source, mediaId) ?: return null, TTL_DETAILS_MS) ?: return null
        return runCatching { ContentCodec.decodeDetails(raw) }.getOrNull()
    }

    fun saveDetails(source: Source, mediaId: String, details: MediaDetails) {
        Store.saveMetaAsync(key("details", source, mediaId) ?: return) { ContentCodec.encodeDetails(details) }
    }

    fun loadEpisodes(source: Source, seasonId: String): List<EpisodeItem>? {
        val raw = Store.loadMeta(key("episodes-v4", source, seasonId) ?: return null, TTL_EPISODES_MS) ?: return null
        val episodes = runCatching { ContentCodec.decodeEpisodes(raw) }.getOrNull() ?: return null
        val now = System.currentTimeMillis()
        return episodes.takeIf { it.isNotEmpty() && it.none { ep -> (ep.releaseAtMs ?: Long.MAX_VALUE) <= now } }
    }

    fun saveEpisodes(source: Source, seasonId: String, episodes: List<EpisodeItem>) {
        if (episodes.isEmpty()) return
        Store.saveMetaAsync(key("episodes-v4", source, seasonId) ?: return) {
            ContentCodec.encodeEpisodes(episodes)
        }
    }

    fun loadGenres(source: Source): List<GenreRef>? {
        val raw = Store.loadMeta(key("genres", source) ?: return null, TTL_GENRES_MS) ?: return null
        return runCatching { ContentCodec.decodeGenres(raw) }.getOrNull()?.takeIf { it.isNotEmpty() }
    }

    fun saveGenres(source: Source, genres: List<GenreRef>) {
        if (genres.isEmpty()) return
        Store.saveMetaAsync(key("genres", source) ?: return) { ContentCodec.encodeGenres(genres) }
    }

    fun loadMediaPage(source: Source, requestKey: String): MediaPage? {
        val raw = Store.loadMeta(key("list", source, requestKey) ?: return null, TTL_MEDIA_LIST_MS) ?: return null
        return runCatching { ContentCodec.decodeMediaPage(raw) }.getOrNull()
    }

    fun saveMediaPage(source: Source, requestKey: String, page: MediaPage) {
        if (page.items.isEmpty() && !page.hasMore) return
        Store.saveMetaAsync(key("list", source, requestKey) ?: return) { ContentCodec.encodeMediaPage(page) }
    }
}
