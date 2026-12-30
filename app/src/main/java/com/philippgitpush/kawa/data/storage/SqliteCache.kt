package com.philippgitpush.kawa.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executor

internal class SqliteCache(
    private val io: Executor,
    // Recovery replaces the helper; resolve it when the operation runs.
    private val helper: () -> SQLiteOpenHelper,
) {
    // Cache maintenance counters: touched only on the single-threaded [io] executor.
    private var metaWritesSincePrune = 0
    private var episodeArtWritesSincePrune = 0

    /** Reads cached episode preview stills (episode number -> URL) for a season. */
    fun loadEpisodeArt(key: String): Map<Int, String>? {
        val now = System.currentTimeMillis()
        return runCatching {
            helper().readableDatabase.query(
                TABLE_EPISODE_ART,
                arrayOf("payload", "updated_at"),
                "key = ?", arrayOf(key),
                null, null, null,
            ).use { c ->
                if (!c.moveToFirst()) return@use null
                if (now - c.getLong(1) > EPISODE_ART_TTL_MS) return@use null
                val json = JSONObject(c.getString(0))
                val out = LinkedHashMap<Int, String>()
                for (k in json.keys()) {
                    val number = k.toIntOrNull() ?: continue
                    val url = json.optString(k)
                    if (url.startsWith("http")) out[number] = EpisodeArt.optimizeStillUrl(url)
                }
                out.takeIf { it.isNotEmpty() }
            }
        }.getOrNull()
    }

    /** Persists resolved episode preview stills so leaves/restarts don't re-hit the APIs. */
    fun saveEpisodeArt(key: String, thumbs: Map<Int, String>) {
        if (thumbs.isEmpty()) return
        io.execute {
            val payload = runCatching {
                JSONObject().apply {
                    for ((number, url) in thumbs) put(number.toString(), url)
                }.toString()
            }.getOrNull() ?: return@execute
            runCatching {
                val db = helper().writableDatabase
                val now = System.currentTimeMillis()
                val cv = ContentValues().apply {
                    put("key", key)
                    put("payload", payload)
                    put("updated_at", now)
                }
                // Expiry/bounding cleanup is periodic instead of running two DELETE scans on
                // every single save; the table stays bounded within a few writes.
                val prune = ++episodeArtWritesSincePrune >= EPISODE_ART_PRUNE_EVERY
                if (prune) episodeArtWritesSincePrune = 0
                if (prune) db.beginTransaction()
                try {
                    db.insertWithOnConflict(
                        TABLE_EPISODE_ART, null, cv, SQLiteDatabase.CONFLICT_REPLACE,
                    )
                    if (prune) {
                        db.execSQL(
                            "DELETE FROM $TABLE_EPISODE_ART WHERE updated_at < ?",
                            arrayOf<Any>(now - EPISODE_ART_TTL_MS),
                        )
                        db.execSQL(
                            "DELETE FROM $TABLE_EPISODE_ART WHERE key IN (" +
                                    "SELECT key FROM $TABLE_EPISODE_ART ORDER BY updated_at ASC LIMIT " +
                                    "MAX(0, (SELECT COUNT(*) FROM $TABLE_EPISODE_ART) - $EPISODE_ART_LIMIT))"
                        )
                        db.setTransactionSuccessful()
                    }
                } finally {
                    if (prune) db.endTransaction()
                }
            }
        }
    }

    // ------------------------------------------------------------ persisted feed cache

    fun loadFeedCache(sourceId: String, ttlMs: Long): HomeFeed? {
        return runCatching {
            helper().readableDatabase.query(
                TABLE_FEEDS, arrayOf("payload", "updated_at"),
                "source_id = ?", arrayOf(sourceId), null, null, null,
            ).use { c ->
                if (!c.moveToFirst()) return null
                if (ttlMs > 0 && System.currentTimeMillis() - c.getLong(1) > ttlMs) return null
                decodeFeed(c.getString(0))
            }
        }.getOrNull()
    }

    fun saveFeedCache(sourceId: String, feed: HomeFeed) {
        io.execute {
            val payload = runCatching { encodeFeed(feed) }.getOrNull() ?: return@execute
            runCatching {
                val cv = ContentValues().apply {
                    put("source_id", sourceId)
                    put("payload", payload)
                    put("updated_at", System.currentTimeMillis())
                }
                helper().writableDatabase.insertWithOnConflict(TABLE_FEEDS, null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            }
        }
    }

    fun clearFeedCache() {
        io.execute { runCatching { helper().writableDatabase.delete(TABLE_FEEDS, null, null) } }
    }

    private fun encodeFeed(feed: HomeFeed): String {
        fun summary(s: MediaSummary) = JSONObject().apply {
            put("sourceId", s.sourceId)
            put("kind", s.kind.name)
            put("id", s.id)
            put("title", s.title)
            put("poster", s.poster ?: "")
            put("banner", s.banner ?: "")
        }

        val root = JSONObject()
        root.put("hero", JSONArray().apply { feed.hero.forEach { put(summary(it)) } })
        root.put("rows", JSONArray().apply {
            feed.rows.forEach { row ->
                put(JSONObject().apply {
                    put("title", row.title)
                    put("items", JSONArray().apply { row.items.forEach { put(summary(it)) } })
                })
            }
        })
        return root.toString()
    }

    private fun decodeFeed(raw: String): HomeFeed {
        fun parseSummary(o: JSONObject): MediaSummary {
            val sourceId = o.optString("sourceId")
            return MediaSummary(
                sourceId = sourceId,
                kind = when (o.optString("kind")) {
                    "SERIES" -> MediaKind.SERIES
                    "MOVIE" -> MediaKind.MOVIE
                    else -> MediaKind.ANIME
                },
                id = o.optString("id"),
                title = o.optString("title"),
                poster = upgradeCoverUrl(o.optString("poster"), sourceId),
                banner = upgradeCoverUrl(o.optString("banner"), sourceId),
            )
        }

        val root = JSONObject(raw)
        val heroArr = root.optJSONArray("hero")
        val hero = ArrayList<MediaSummary>(heroArr?.length() ?: 0)
        heroArr?.let { arr ->
            for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { hero.add(parseSummary(it)) }
        }
        val rowsArr = root.optJSONArray("rows")
        val rows = ArrayList<HomeRow>(rowsArr?.length() ?: 0)
        rowsArr?.let { arr ->
            for (i in 0 until arr.length()) {
                val ro = arr.optJSONObject(i) ?: continue
                val itemsArr = ro.optJSONArray("items")
                val items = ArrayList<MediaSummary>(itemsArr?.length() ?: 0)
                itemsArr?.let { ia ->
                    for (j in 0 until ia.length()) ia.optJSONObject(j)?.let { items.add(parseSummary(it)) }
                }
                if (items.isNotEmpty()) rows.add(HomeRow(ro.optString("title"), items))
            }
        }
        return HomeFeed(hero, rows)
    }

    // ------------------------------------------------------------ generic metadata cache

    /** Reads a JSON payload persisted by [saveMeta]. Call from a background dispatcher. */
    fun loadMeta(key: String, ttlMs: Long): String? {
        return runCatching {
            helper().readableDatabase.query(
                TABLE_META, arrayOf("payload", "updated_at"),
                "key = ?", arrayOf(key), null, null, null,
            ).use { c ->
                if (!c.moveToFirst()) return null
                if (ttlMs > 0 && System.currentTimeMillis() - c.getLong(1) > ttlMs) return null
                c.getString(0)
            }
        }.getOrNull()
    }

    fun saveMeta(key: String, payload: String) {
        io.execute { writeMeta(key, payload) }
    }

    /** Runs [encode] on the DB worker so JSON building never runs on the UI thread. */
    internal fun saveMetaAsync(key: String, encode: () -> String) {
        io.execute {
            val payload = runCatching(encode).getOrNull() ?: return@execute
            writeMeta(key, payload)
        }
    }

    private fun writeMeta(key: String, payload: String) {
        runCatching {
            val db = helper().writableDatabase
            val cv = ContentValues().apply {
                put("key", key)
                put("payload", payload)
                put("updated_at", System.currentTimeMillis())
            }
            // Keep the cache bounded so it cannot grow forever on small TV storage, but run
            // the pruning scan periodically instead of on every single cache write.
            val prune = ++metaWritesSincePrune >= META_PRUNE_EVERY
            if (prune) metaWritesSincePrune = 0
            if (prune) db.beginTransaction()
            try {
                db.insertWithOnConflict(TABLE_META, null, cv, SQLiteDatabase.CONFLICT_REPLACE)
                if (prune) {
                    db.execSQL(
                        "DELETE FROM $TABLE_META WHERE key IN (" +
                                "SELECT key FROM $TABLE_META ORDER BY updated_at ASC LIMIT " +
                                "MAX(0, (SELECT COUNT(*) FROM $TABLE_META) - $META_CACHE_LIMIT))"
                    )
                    db.setTransactionSuccessful()
                }
            } finally {
                if (prune) db.endTransaction()
            }
        }
    }

    fun clearMetaCache() {
        io.execute { runCatching { helper().writableDatabase.delete(TABLE_META, null, null) } }
    }


    private companion object {
        private const val EPISODE_ART_TTL_MS = 7L * 24 * 60 * 60 * 1000
        private const val EPISODE_ART_LIMIT = 200
        private const val META_CACHE_LIMIT = 400
        private const val META_PRUNE_EVERY = 16
        private const val EPISODE_ART_PRUNE_EVERY = 8
    }
}
