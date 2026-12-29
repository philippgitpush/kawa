package com.philippgitpush.kawa.data

import android.content.ContentValues
import android.content.Context
import android.content.SharedPreferences
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import coil3.SingletonImageLoader
import com.philippgitpush.kawa.KawaApp
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/**
 * Progress of a database schema upgrade, reported step-by-step from [Store.prepare] so the
 * startup UI can show a real progress bar while the migration runs.
 */
data class DbMigrationProgress(
    val fromVersion: Int,
    val toVersion: Int,
    val reachedVersion: Int,
    val label: String,
) {
    val fraction: Float
        get() = if (toVersion > fromVersion) {
            ((reachedVersion - fromVersion).toFloat() / (toVersion - fromVersion)).coerceIn(0f, 1f)
        } else {
            1f
        }
}

/**
 * Local store backed by SQLite (WAL). Profiles, per-profile watch progress and persisted
 * home feeds live here; settings stay in SharedPreferences.
 *
 * The schema is versioned (see [KawaDb.onUpgrade]) so later releases can add columns/tables
 * without losing existing data. Opening the database (and therefore any pending migration)
 * happens on a background thread in [prepare], never during Application.onCreate; the UI
 * gates startup on that call so upgrades can show progress and failures can be recovered.
 * Writes are queued on a single background thread; reads come from an in-memory cache that is
 * kept authoritative and reloaded when the active profile changes.
 */
object Store {
    private const val DB_NAME = "kawa.db"
    private const val DB_VERSION = 7
    private const val EPISODE_ART_TTL_MS = 7L * 24 * 60 * 60 * 1000
    const val WATCHED_REMAINING_MS = 60_000L
    private const val EPISODE_ART_LIMIT = 200
    private const val FRAMES_CLEANUP_INTERVAL_MS = 24L * 60 * 60 * 1000
    private const val META_CACHE_LIMIT = 400
    private const val META_PRUNE_EVERY = 16
    private const val EPISODE_ART_PRUNE_EVERY = 8
    private const val TABLE_PROFILES = "profiles"
    private const val TABLE_PROGRESS = "progress"
    private const val TABLE_FAVORITES = "favorites"
    private const val TABLE_FEEDS = "feed_cache"
    private const val TABLE_EPISODE_ART = "episode_art"
    private const val TABLE_META = "meta_cache"

    private lateinit var appContext: Context
    private lateinit var framesDir: File
    private lateinit var prefs: SharedPreferences
    private lateinit var helper: KawaDb
    private val io = Executors.newSingleThreadExecutor { r ->
        Thread({
            runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND) }
            r.run()
        }, "kawa-db").apply { isDaemon = true }
    }
    private var initialized = false
    private var prepared = false
    private val prepareLock = Any()

    @Volatile
    private var migrationListener: ((DbMigrationProgress) -> Unit)? = null

    private val profiles = ArrayList<Profile>()

    @Volatile
    private var profilesSnapshot: List<Profile> = emptyList()

    // Active profile's progress. Always points at the map in entriesByProfile so switching
    // profiles is a pointer swap instead of a synchronous SQLite query on the UI thread.
    private var entries = LinkedHashMap<String, ProgressEntry>()
    private val entriesByProfile = HashMap<Long, LinkedHashMap<String, ProgressEntry>>()
    private var loadedProfileId = -1L

    private var favorites = LinkedHashMap<String, MediaSummary>()
    private val favoritesByProfile = HashMap<Long, LinkedHashMap<String, MediaSummary>>()
    private val favoritesState = mutableStateOf<List<MediaSummary>>(emptyList())

    // Cache maintenance counters: touched only on the single-threaded [io] executor.
    private var metaWritesSincePrune = 0
    private var episodeArtWritesSincePrune = 0

    /**
     * Lightweight, main-thread-safe setup: remembers paths/preferences but does not open the
     * SQLite database (which may trigger a schema migration). Call [prepare] from a background
     * thread before reading profiles/progress.
     */
    fun init(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            appContext = context.applicationContext
            framesDir = File(appContext.filesDir, "frames")
            prefs = appContext.getSharedPreferences("kawa", Context.MODE_PRIVATE)
            helper = KawaDb(appContext)
            runCatching { helper.setWriteAheadLoggingEnabled(true) }
            initialized = true
        }
    }

    /**
     * Opens the database on the calling (background) thread, running pending schema migrations.
     * [onMigration] is invoked for every migration step so the startup screen can show progress.
     * Safe to call again after a failure: a fresh helper is opened and the upgrade retried.
     */
    fun prepare(onMigration: (DbMigrationProgress) -> Unit = {}): Result<Unit> {
        if (!initialized) return Result.failure(
            IllegalStateException(
                t("store.store_is_not_initialized")
            )
        )
        synchronized(prepareLock) {
            if (prepared) return Result.success(Unit)
            migrationListener = onMigration
            return try {
                val h = synchronized(this) {
                    runCatching { helper.close() }
                    KawaDb(appContext).also {
                        runCatching { it.setWriteAheadLoggingEnabled(true) }
                        helper = it
                    }
                }
                runCatching {
                    // Opens the DB; SQLiteOpenHelper runs onCreate/onUpgrade inside a transaction.
                    h.writableDatabase
                    synchronized(this) {
                        ensureProfilesLocked()
                        migrateLegacyProgressLocked()
                        loadAllProgressLocked()
                        loadAllFavoritesLocked()
                        // Frame cleanup scans the frames directory and the progress table; on slow TV
                        // storage that is noticeable, so only run it once a day instead of every launch.
                        val now = System.currentTimeMillis()
                        if (now - (readPref { prefs.getLong("frames_cleanup_at", 0L) }
                                ?: 0L) >= FRAMES_CLEANUP_INTERVAL_MS) {
                            prefs.edit().putLong("frames_cleanup_at", now).apply()
                            cleanupUnusedFrames()
                        }
                        prepared = true
                    }
                }
            } finally {
                migrationListener = null
            }
        }
    }

    /**
     * Wipes all local app data (database, preferences, captured frames and caches) and resets
     * in-memory state. Used as the recovery path when a migration cannot be completed.
     */
    fun wipeAllData() {
        if (!initialized) return
        synchronized(prepareLock) {
            synchronized(this) {
                runCatching { helper.close() }
                profiles.clear()
                profilesSnapshot = emptyList()
                entries.clear()
                entries = LinkedHashMap()
                entriesByProfile.clear()
                favorites.clear()
                favoritesByProfile.clear()
                favoritesState.value = emptyList()
                loadedProfileId = -1L
                prepared = false
            }
            runCatching { appContext.deleteDatabase(DB_NAME) }
            runCatching { prefs.edit().clear().commit() }
            disabledSourcesState = null
            runCatching {
                appContext.getSharedPreferences("kawa_perf_overlay", Context.MODE_PRIVATE)
                    .edit().clear().commit()
            }
            runCatching { File(appContext.filesDir, "frames").deleteRecursively() }
            // Coil owns the live disk-cache journal even if clearing entries fails.
            runCatching { SingletonImageLoader.get(appContext).diskCache?.clear() }
            runCatching {
                appContext.cacheDir.listFiles()?.forEach {
                    if (it.name != KawaApp.IMAGE_CACHE_DIR) it.deleteRecursively()
                }
            }
            synchronized(this) {
                helper = KawaDb(appContext).also { runCatching { it.setWriteAheadLoggingEnabled(true) } }
            }
        }
    }

    private fun reportMigration(progress: DbMigrationProgress) {
        migrationListener?.invoke(progress)
    }

    // ------------------------------------------------------------ settings

    private inline fun <T> readPref(read: () -> T): T? = try {
        read()
    } catch (_: ClassCastException) {
        null
    }

    private fun storedProfileId() = readPref { prefs.getLong("active_profile", -1L) }

    var activeSourceId: String
        get() {
            val stored = readPref { prefs.getString("active_source", null) }
            if (!stored.isNullOrBlank() && Sources.byId(stored) != null && isSourceEnabled(stored)) return stored
            return Sources.defaultId()
        }
        set(value) = prefs.edit().putString("active_source", value).apply()

    private var disabledSourcesState: MutableState<Set<String>>? = null

    private fun disabledSources(): MutableState<Set<String>> {
        val existing = disabledSourcesState
        if (existing != null) return existing
        val initial = readPref { prefs.getStringSet("disabled_sources", null) }?.toSet().orEmpty()
        return mutableStateOf(initial).also { disabledSourcesState = it }
    }

    fun disabledSourceIds(): Set<String> = disabledSources().value

    fun isSourceEnabled(sourceId: String): Boolean = sourceId !in disabledSourceIds()

    fun setSourceEnabled(sourceId: String, enabled: Boolean): Boolean {
        val disabled = disabledSourceIds().toMutableSet()
        if (enabled) {
            if (!disabled.remove(sourceId)) return true
        } else {
            disabled.add(sourceId)
        }
        disabledSources().value = disabled
        prefs.edit().putStringSet("disabled_sources", disabled).apply()
        return true
    }

    var lastProvider: String?
        get() = readPref { prefs.getString("last_provider", null) }
        set(value) = prefs.edit().putString("last_provider", value).apply()

    /** ISO 639-1 codes; an empty set disables online subtitle lookup. */
    var subtitleLanguages: Set<String>
        get() = readPref { prefs.getStringSet("subtitle_languages", null) }?.toSet() ?: setOf("de", "en")
        set(value) = prefs.edit().putStringSet("subtitle_languages", value.toSet()).apply()

    var lastLanguageKind: LanguageKind?
        get() = readPref {
            prefs.getString(
                "last_language",
                null
            )
        }?.let { runCatching { LanguageKind.valueOf(it) }.getOrNull() }
        set(value) = prefs.edit().putString("last_language", value?.name).apply()

    var lastLanguageLabel: String?
        get() = readPref { prefs.getString("last_language_label", null) }
        set(value) = prefs.edit().putString("last_language_label", value).apply()

    /** Optional host/LAN address shown in captcha QR codes (e.g. emulator behind adb forward). */
    var captchaHostOverride: String?
        get() = readPref { prefs.getString("captcha_host_override", null) }?.takeIf { it.isNotBlank() }
        set(value) = prefs.edit().putString("captcha_host_override", value?.takeIf { it.isNotBlank() }).apply()

    // ------------------------------------------------------------ profiles

    val activeProfileId: Long
        get() {
            val stored = storedProfileId()
            val snapshot = profilesSnapshot
            return snapshot.firstOrNull { it.id == stored }?.id ?: snapshot.firstOrNull()?.id ?: 1L
        }

    fun profiles(): List<Profile> = profilesSnapshot

    fun activeProfile(): Profile {
        val id = activeProfileId
        val snapshot = profilesSnapshot
        return snapshot.firstOrNull { it.id == id } ?: snapshot.first()
    }

    fun randomSeed(): String = MascotKeys.randomSeed()

    private fun ensureProfilesLocked() {
        profiles.clear()
        runCatching {
            helper.readableDatabase.query(
                TABLE_PROFILES,
                arrayOf("id", "name", "color", "avatar_seed"),
                null, null, null, null, "id ASC",
            ).use { c ->
                while (c.moveToNext()) {
                    profiles.add(
                        Profile(
                            id = c.getLong(0),
                            name = c.getString(1),
                            color = c.getInt(2),
                            avatarSeed = if (c.isNull(3)) "" else c.getString(3).orEmpty(),
                        )
                    )
                }
            }
        }
        if (profiles.isEmpty()) {
            val now = System.currentTimeMillis()
            val seed = randomSeed()
            val cv = ContentValues().apply {
                put("name", t("store.profile_1"))
                put("color", 0)
                put("avatar_seed", seed)
                put("created_at", now)
                put("updated_at", now)
            }
            val id = runCatching { helper.writableDatabase.insert(TABLE_PROFILES, null, cv) }.getOrDefault(1L)
            profiles.add(Profile(if (id > 0) id else 1L, t("store.profile_1"), 0, seed))
        } else {
            // Backfill or migrate avatars to the bundled mascot characters.
            for (i in profiles.indices) {
                if (!MascotKeys.isMascot(profiles[i].avatarSeed)) {
                    val seed = randomSeed()
                    val updated = profiles[i].copy(avatarSeed = seed)
                    profiles[i] = updated
                    io.execute {
                        runCatching {
                            val cv = ContentValues().apply { put("avatar_seed", seed) }
                            helper.writableDatabase.update(TABLE_PROFILES, cv, "id = ?", arrayOf(updated.id.toString()))
                        }
                    }
                }
            }
        }
        profilesSnapshot = profiles.toList()
    }

    fun switchProfile(id: Long) {
        synchronized(this) {
            if (profiles.none { it.id == id }) return
            prefs.edit().putLong("active_profile", id).apply()
            selectProfileLocked(id)
        }
    }

    fun addProfile(name: String, color: Int, avatarSeed: String = randomSeed()): Profile = synchronized(this) {
        val clean = name.trim().ifBlank { t("profile.default_named", profiles.size + 1) }.take(24)
        val seed = avatarSeed.trim().ifBlank { randomSeed() }
        val now = System.currentTimeMillis()
        val cv = ContentValues().apply {
            put("name", clean)
            put("color", color)
            put("avatar_seed", seed)
            put("created_at", now)
            put("updated_at", now)
        }
        val id = helper.writableDatabase.insert(TABLE_PROFILES, null, cv)
        val profile = Profile(if (id > 0) id else (profiles.maxOfOrNull { it.id } ?: 0L) + 1, clean, color, seed)
        profiles.add(profile)
        profilesSnapshot = profiles.toList()
        if (!entriesByProfile.containsKey(profile.id)) {
            entriesByProfile[profile.id] = LinkedHashMap()
        }
        if (!favoritesByProfile.containsKey(profile.id)) {
            favoritesByProfile[profile.id] = LinkedHashMap()
        }
        profile
    }

    fun updateProfile(id: Long, name: String, avatarSeed: String? = null, color: Int? = null): Profile? =
        synchronized(this) {
            val index = profiles.indexOfFirst { it.id == id }
            if (index < 0) return null
            val existing = profiles[index]
            val clean = name.trim().ifBlank { existing.name }.take(24)
            val seed = avatarSeed?.trim()?.ifBlank { null } ?: existing.avatarSeed.ifBlank { randomSeed() }
            val newColor = color ?: existing.color
            val updated = existing.copy(name = clean, color = newColor, avatarSeed = seed)
            profiles[index] = updated
            profilesSnapshot = profiles.toList()
            io.execute {
                runCatching {
                    val cv = ContentValues().apply {
                        put("name", clean)
                        put("color", newColor)
                        put("avatar_seed", seed)
                        put("updated_at", System.currentTimeMillis())
                    }
                    helper.writableDatabase.update(TABLE_PROFILES, cv, "id = ?", arrayOf(id.toString()))
                }
            }
            updated
        }

    fun deleteProfile(id: Long): Boolean = synchronized(this) {
        if (profiles.size <= 1) return false
        val target = profiles.firstOrNull { it.id == id } ?: return false
        profiles.remove(target)
        profilesSnapshot = profiles.toList()
        entriesByProfile.remove(id)
        favoritesByProfile.remove(id)
        if (storedProfileId() == id) {
            prefs.edit().putLong("active_profile", profiles.first().id).apply()
        }
        io.execute {
            runCatching { helper.writableDatabase.delete(TABLE_PROFILES, "id = ?", arrayOf(id.toString())) }
            runCatching { helper.writableDatabase.delete(TABLE_PROGRESS, "profile_id = ?", arrayOf(id.toString())) }
            runCatching { helper.writableDatabase.delete(TABLE_FAVORITES, "profile_id = ?", arrayOf(id.toString())) }
            runCatching {
                framesDir.listFiles()?.forEach { f ->
                    if (f.name.startsWith("${id}_")) f.delete()
                }
            }
        }
        if (loadedProfileId == id) selectProfileLocked(currentProfileIdLocked())
        true
    }

    // ------------------------------------------------------------ progress

    private fun currentProfileIdLocked(): Long {
        val stored = storedProfileId()
        return profiles.firstOrNull { it.id == stored }?.id ?: profiles.first().id
    }

    private fun readProgressEntry(c: Cursor, o: Int): ProgressEntry {
        val sourceId = c.getString(o + 1)
        return ProgressEntry(
            key = c.getString(o),
            sourceId = sourceId,
            mediaId = c.getString(o + 2),
            kind = MediaKind.valueOf(c.getString(o + 3)),
            title = c.getString(o + 4),
            episodeTitle = c.getStringOrNull(o + 5),
            poster = upgradeCoverUrl(c.getStringOrNull(o + 6), sourceId),
            banner = upgradeCoverUrl(c.getStringOrNull(o + 7), sourceId),
            thumbnailPath = c.getStringOrNull(o + 8),
            season = c.getIntOrNull(o + 9),
            episode = c.getIntOrNull(o + 10),
            episodeId = c.getStringOrNull(o + 11),
            positionMs = c.getLong(o + 12),
            durationMs = c.getLong(o + 13),
            updatedAt = c.getLong(o + 14),
            watched = c.getInt(o + 15) != 0,
        )
    }

    private fun selectProfileLocked(profileId: Long) {
        val map = entriesByProfile[profileId] ?: loadProfileProgressLocked(profileId)
        entries = map
        val favoriteMap = favoritesByProfile[profileId] ?: loadProfileFavoritesLocked(profileId)
        favorites = favoriteMap
        favoritesState.value = favoriteMap.values.toList()
        loadedProfileId = profileId
    }

    private fun normalizeProgress(entry: ProgressEntry): ProgressEntry {
        if (!entry.watched && entry.positionMs > 0L && entry.durationMs > 0L &&
            entry.durationMs - entry.positionMs <= WATCHED_REMAINING_MS
        ) {
            return entry.copy(positionMs = 0L, durationMs = 0L, watched = true)
        }
        return entry
    }

    private fun persistMigratedProgress(migrated: List<Pair<Long, ProgressEntry>>) {
        if (migrated.isEmpty()) return
        io.execute {
            runCatching {
                val db = helper.writableDatabase
                for ((profileId, entry) in migrated) {
                    runCatching { frameFile(profileId, entry.key).delete() }
                    runCatching {
                        db.insertWithOnConflict(
                            TABLE_PROGRESS, null, progressValues(profileId, entry), SQLiteDatabase.CONFLICT_REPLACE,
                        )
                    }
                }
            }
        }
    }

    private fun loadProfileProgressLocked(profileId: Long): LinkedHashMap<String, ProgressEntry> {
        val map = LinkedHashMap<String, ProgressEntry>()
        val migrated = ArrayList<Pair<Long, ProgressEntry>>()
        runCatching {
            helper.readableDatabase.query(
                TABLE_PROGRESS,
                arrayOf(
                    "key", "source_id", "media_id", "kind", "title", "episode_title",
                    "poster", "banner", "thumbnail_path", "season", "episode", "episode_id",
                    "position_ms", "duration_ms", "updated_at", "watched",
                ),
                "profile_id = ?", arrayOf(profileId.toString()),
                null, null, "updated_at DESC",
            ).use { c ->
                while (c.moveToNext()) {
                    val entry = runCatching { readProgressEntry(c, 0) }.getOrNull() ?: continue
                    val normalized = normalizeProgress(entry)
                    map[normalized.key] = normalized
                    if (normalized !== entry) migrated.add(profileId to normalized)
                }
            }
        }
        entriesByProfile[profileId] = map
        persistMigratedProgress(migrated)
        return map
    }

    /** Loads every profile's progress in one query so profile switches stay off the main thread. */
    private fun loadAllProgressLocked() {
        entriesByProfile.clear()
        val migrated = ArrayList<Pair<Long, ProgressEntry>>()
        runCatching {
            helper.readableDatabase.query(
                TABLE_PROGRESS,
                arrayOf(
                    "profile_id", "key", "source_id", "media_id", "kind", "title", "episode_title",
                    "poster", "banner", "thumbnail_path", "season", "episode", "episode_id",
                    "position_ms", "duration_ms", "updated_at", "watched",
                ),
                null, null, null, null, "updated_at DESC",
            ).use { c ->
                while (c.moveToNext()) {
                    val entry = runCatching { readProgressEntry(c, 1) }.getOrNull() ?: continue
                    val profileId = c.getLong(0)
                    val normalized = normalizeProgress(entry)
                    val map = entriesByProfile[profileId]
                        ?: LinkedHashMap<String, ProgressEntry>().also { entriesByProfile[profileId] = it }
                    map[normalized.key] = normalized
                    if (normalized !== entry) migrated.add(profileId to normalized)
                }
            }
        }
        val knownIds = profiles.mapTo(HashSet<Long>()) { it.id }
        entriesByProfile.keys.retainAll(knownIds)
        for (p in profiles) {
            if (!entriesByProfile.containsKey(p.id)) entriesByProfile[p.id] = LinkedHashMap()
        }
        persistMigratedProgress(migrated)
        selectProfileLocked(currentProfileIdLocked())
    }

    // ------------------------------------------------------------ favorites

    private fun favoriteKey(sourceId: String, mediaId: String): String = "$sourceId|$mediaId"

    private fun readFavorite(c: Cursor, o: Int): MediaSummary {
        val sourceId = c.getString(o + 1)
        return MediaSummary(
            sourceId = sourceId,
            kind = MediaKind.valueOf(c.getString(o + 3)),
            id = c.getString(o + 2),
            title = c.getString(o + 4),
            poster = upgradeCoverUrl(c.getStringOrNull(o + 5), sourceId),
            banner = upgradeCoverUrl(c.getStringOrNull(o + 6), sourceId),
        )
    }

    private fun loadProfileFavoritesLocked(profileId: Long): LinkedHashMap<String, MediaSummary> {
        val map = LinkedHashMap<String, MediaSummary>()
        runCatching {
            helper.readableDatabase.query(
                TABLE_FAVORITES,
                arrayOf("key", "source_id", "media_id", "kind", "title", "poster", "banner"),
                "profile_id = ?", arrayOf(profileId.toString()),
                null, null, "updated_at DESC",
            ).use { c ->
                while (c.moveToNext()) {
                    val entry = runCatching { readFavorite(c, 0) }.getOrNull() ?: continue
                    map[c.getString(0)] = entry
                }
            }
        }
        favoritesByProfile[profileId] = map
        return map
    }

    private fun loadAllFavoritesLocked() {
        favoritesByProfile.clear()
        runCatching {
            helper.readableDatabase.query(
                TABLE_FAVORITES,
                arrayOf("profile_id", "key", "source_id", "media_id", "kind", "title", "poster", "banner"),
                null, null, null, null, "updated_at DESC",
            ).use { c ->
                while (c.moveToNext()) {
                    val entry = runCatching { readFavorite(c, 1) }.getOrNull() ?: continue
                    val profileId = c.getLong(0)
                    val key = c.getString(1)
                    val map = favoritesByProfile[profileId]
                        ?: LinkedHashMap<String, MediaSummary>().also { favoritesByProfile[profileId] = it }
                    map[key] = entry
                }
            }
        }
        val knownIds = profiles.mapTo(HashSet<Long>()) { it.id }
        favoritesByProfile.keys.retainAll(knownIds)
        for (p in profiles) {
            if (!favoritesByProfile.containsKey(p.id)) favoritesByProfile[p.id] = LinkedHashMap()
        }
        favorites = favoritesByProfile[currentProfileIdLocked()] ?: LinkedHashMap()
        favoritesState.value = favorites.values.toList()
    }

    fun favorites(): List<MediaSummary> = favoritesState.value

    fun isFavorite(sourceId: String, mediaId: String): Boolean =
        favoritesState.value.any { it.sourceId == sourceId && it.id == mediaId }

    fun setFavorite(item: MediaSummary, favorite: Boolean) = synchronized(this) {
        val profileId = currentProfileIdLocked()
        val current = favoritesByProfile[profileId] ?: favorites
        val key = favoriteKey(item.sourceId, item.id)
        val updated = LinkedHashMap<String, MediaSummary>()
        if (favorite) updated[key] = item
        current.forEach { (k, v) -> if (k != key) updated[k] = v }
        favoritesByProfile[profileId] = updated
        favorites = updated
        favoritesState.value = updated.values.toList()
        io.execute {
            runCatching {
                val db = helper.writableDatabase
                if (favorite) {
                    val cv = ContentValues().apply {
                        put("profile_id", profileId)
                        put("key", key)
                        put("source_id", item.sourceId)
                        put("media_id", item.id)
                        put("kind", item.kind.name)
                        put("title", item.title)
                        put("poster", item.poster)
                        put("banner", item.banner)
                        put("updated_at", System.currentTimeMillis())
                    }
                    db.insertWithOnConflict(TABLE_FAVORITES, null, cv, SQLiteDatabase.CONFLICT_REPLACE)
                } else {
                    db.delete(
                        TABLE_FAVORITES,
                        "profile_id = ? AND key = ?",
                        arrayOf(profileId.toString(), key),
                    )
                }
            }
        }
    }

    private fun android.database.Cursor.getStringOrNull(index: Int): String? =
        if (isNull(index)) null else getString(index).takeIf { it.isNotBlank() }

    private fun android.database.Cursor.getIntOrNull(index: Int): Int? =
        if (isNull(index)) null else getInt(index)

    private fun progressValues(profileId: Long, e: ProgressEntry): ContentValues = ContentValues().apply {
        put("profile_id", profileId)
        put("key", e.key)
        put("source_id", e.sourceId)
        put("media_id", e.mediaId)
        put("kind", e.kind.name)
        put("title", e.title)
        if (e.episodeTitle != null) put("episode_title", e.episodeTitle) else putNull("episode_title")
        if (e.poster != null) put("poster", e.poster) else putNull("poster")
        if (e.banner != null) put("banner", e.banner) else putNull("banner")
        if (e.thumbnailPath != null) put("thumbnail_path", e.thumbnailPath) else putNull("thumbnail_path")
        if (e.season != null) put("season", e.season) else putNull("season")
        if (e.episode != null) put("episode", e.episode) else putNull("episode")
        if (e.episodeId != null) put("episode_id", e.episodeId) else putNull("episode_id")
        put("position_ms", e.positionMs)
        put("duration_ms", e.durationMs)
        put("updated_at", e.updatedAt)
        put("watched", if (e.watched) 1 else 0)
    }

    @Synchronized
    fun saveProgress(entry: ProgressEntry) {
        val profileId = currentProfileIdLocked()
        val entry = if (entry.watched) entry.copy(watched = false) else entry
        if (entry.positionMs < 4_000L) {
            val existing = entries[entry.key]
            if (existing != null && !existing.watched &&
                existing.positionMs == 0L && existing.durationMs == 0L
            ) return
        }
        if (entry.durationMs > 0L && entry.positionMs > 0L &&
            entry.durationMs - entry.positionMs <= WATCHED_REMAINING_MS
        ) {
            val watched = entry.copy(positionMs = 0L, durationMs = 0L, watched = true)
            entries[watched.key] = watched
            io.execute {
                runCatching { frameFile(profileId, watched.key).delete() }
                runCatching {
                    helper.writableDatabase.insertWithOnConflict(
                        TABLE_PROGRESS, null, progressValues(profileId, watched), SQLiteDatabase.CONFLICT_REPLACE,
                    )
                }
            }
            return
        }
        if (entry.positionMs < 3_000 && entries[entry.key] == null) return
        entries[entry.key] = entry
        io.execute {
            runCatching {
                helper.writableDatabase.insertWithOnConflict(
                    TABLE_PROGRESS, null, progressValues(profileId, entry), SQLiteDatabase.CONFLICT_REPLACE,
                )
            }
        }
    }

    @Synchronized
    fun saveUpNext(entry: ProgressEntry) {
        val profileId = currentProfileIdLocked()
        val queued = entry.copy(positionMs = 0L, durationMs = 0L, watched = false)
        val existing = entries[queued.key]
        if (existing != null && (existing.watched || existing.positionMs > 0L || existing.durationMs > 0L)) {
            return
        }
        entries[queued.key] = queued
        io.execute {
            runCatching {
                helper.writableDatabase.insertWithOnConflict(
                    TABLE_PROGRESS, null, progressValues(profileId, queued), SQLiteDatabase.CONFLICT_REPLACE,
                )
            }
        }
    }

    /**
     * Marks episodes as watched (stored as progress rows with [ProgressEntry.watched] = true and
     * no playback position) or removes the watched/progress state again.
     */
    @Synchronized
    fun setWatched(items: List<ProgressEntry>, watched: Boolean) {
        if (items.isEmpty()) return
        val profileId = currentProfileIdLocked()
        val now = System.currentTimeMillis()
        val upserts = ArrayList<ProgressEntry>()
        val removals = ArrayList<String>()
        for (item in items) {
            if (watched) {
                val entry = item.copy(
                    positionMs = 0,
                    durationMs = 0,
                    watched = true,
                    updatedAt = now,
                )
                entries[entry.key] = entry
                upserts.add(entry)
            } else {
                entries.remove(item.key)
                removals.add(item.key)
            }
        }
        io.execute {
            runCatching { for (item in items) frameFile(profileId, item.key).delete() }
            runCatching {
                val db = helper.writableDatabase
                db.beginTransaction()
                try {
                    if (watched) {
                        for (e in upserts) {
                            db.insertWithOnConflict(
                                TABLE_PROGRESS, null, progressValues(profileId, e), SQLiteDatabase.CONFLICT_REPLACE,
                            )
                        }
                    } else {
                        for (key in removals) {
                            db.delete(TABLE_PROGRESS, "profile_id = ? AND key = ?", arrayOf(profileId.toString(), key))
                        }
                    }
                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                }
            }
        }
    }

    @Synchronized
    fun getProgress(key: String): ProgressEntry? = entries[key]

    private fun isContinueEntry(entry: ProgressEntry): Boolean {
        if (entry.watched) return false
        if (entry.positionMs == 0L && entry.durationMs == 0L) {
            if (entry.kind == MediaKind.MOVIE || entry.episode == null) return true
            val episodePath = entry.episodeId.orEmpty().substringBefore('?').substringBefore('#').trimEnd('/')
            val seasonPath = episodePath.substringBeforeLast('/', "")
            return entry.season != 0 && Sources.byId(entry.sourceId)?.isExtrasSeason(seasonPath) != true
        }
        if (entry.positionMs <= 4_000L) return false
        return entry.durationMs <= 0 || entry.durationMs - entry.positionMs > WATCHED_REMAINING_MS
    }

    @Synchronized
    fun continueWatching(): List<ProgressEntry> {
        val active = ArrayList<ProgressEntry>(entries.size)
        val disabled = disabledSourceIds()
        for (entry in entries.values) {
            if (entry.sourceId in disabled) continue
            if (isContinueEntry(entry)) {
                active.add(entry)
            }
        }
        active.sortWith(Comparator { a, b -> b.updatedAt.compareTo(a.updatedAt) })
        // Series/episodes are watched in order, so only keep the most recently watched season
        // per show. Movies are standalone entries and may appear more than once.
        val seenSeries = HashSet<String>()
        val out = ArrayList<ProgressEntry>(active.size)
        for (entry in active) {
            if (entry.kind == MediaKind.MOVIE || entry.episode == null ||
                seenSeries.add(entry.sourceId + "|" + entry.mediaId)
            ) {
                out.add(entry)
            }
        }
        return out
    }

    @Synchronized
    fun continueEntryFor(sourceId: String, mediaId: String): ProgressEntry? {
        if (sourceId in disabledSourceIds()) return null
        var best: ProgressEntry? = null
        for (entry in entries.values) {
            if (entry.sourceId != sourceId || entry.mediaId != mediaId) continue
            if (!isContinueEntry(entry)) continue
            val current = best
            if (current == null || entry.updatedAt > current.updatedAt) best = entry
        }
        return best
    }

    @Synchronized
    fun removeFromContinueWatching(entry: ProgressEntry) {
        val profileId = currentProfileIdLocked()
        val doomedKeys = if (entry.kind == MediaKind.MOVIE || entry.episode == null) {
            listOf(entry.key)
        } else {
            val out = ArrayList<String>()
            for (e in entries.values) {
                if (e.sourceId == entry.sourceId && e.mediaId == entry.mediaId && !e.watched) {
                    out.add(e.key)
                }
            }
            out
        }
        if (doomedKeys.isEmpty()) return
        for (key in doomedKeys) entries.remove(key)
        io.execute {
            runCatching { for (key in doomedKeys) frameFile(profileId, key).delete() }
            runCatching {
                val db = helper.writableDatabase
                db.beginTransaction()
                try {
                    for (key in doomedKeys) {
                        db.delete(
                            TABLE_PROGRESS,
                            "profile_id = ? AND key = ?",
                            arrayOf(profileId.toString(), key),
                        )
                    }
                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                }
            }
            runCatching { cleanupUnusedFramesSync() }
        }
    }

    @Synchronized
    fun lastEpisodeFor(sourceId: String, mediaId: String): ProgressEntry? {
        var best: ProgressEntry? = null
        for (e in entries.values) {
            if (e.sourceId == sourceId && e.mediaId == mediaId && e.episode != null) {
                val current = best
                if (current == null || e.updatedAt > current.updatedAt) best = e
            }
        }
        return best
    }

    @Synchronized
    fun clearProgress() {
        val profileId = currentProfileIdLocked()
        val doomed = entries.values.toList()
        entries.clear()
        io.execute {
            runCatching { for (e in doomed) frameFile(profileId, e.key).delete() }
            runCatching {
                helper.writableDatabase.delete(TABLE_PROGRESS, "profile_id = ?", arrayOf(profileId.toString()))
            }
            runCatching { cleanupUnusedFramesSync() }
        }
    }

    fun frameFile(profileId: Long, key: String): File =
        File(framesDir, "${profileId}_${key.hashCode()}.jpg")

    /** Reads cached episode preview stills (episode number -> URL) for a season. */
    fun loadEpisodeArt(key: String): Map<Int, String>? {
        val now = System.currentTimeMillis()
        return runCatching {
            helper.readableDatabase.query(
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
                val db = helper.writableDatabase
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

    /**
     * Removes captured continue-watching stills that are no longer referenced by any profile's
     * progress row, plus leftover `.tmp` files from interrupted captures.
     */
    fun cleanupUnusedFrames() {
        io.execute { runCatching { cleanupUnusedFramesSync() } }
    }

    private fun cleanupUnusedFramesSync() {
        if (!framesDir.isDirectory) return
        val referenced = HashSet<String>()
        runCatching {
            helper.readableDatabase.query(
                TABLE_PROGRESS,
                arrayOf("thumbnail_path"),
                "thumbnail_path IS NOT NULL AND thumbnail_path != ''",
                null, null, null, null,
            ).use { c ->
                while (c.moveToNext()) {
                    val path = c.getString(0)?.takeIf { it.isNotBlank() } ?: continue
                    referenced.add(File(path).absolutePath)
                }
            }
        }
        val files = framesDir.listFiles() ?: return
        for (file in files) {
            if (!file.isFile) continue
            val unused = file.name.endsWith(".tmp") || file.absolutePath !in referenced
            if (unused) runCatching { file.delete() }
        }
    }

    // Legacy SharedPreferences progress import (runs once, before any DB progress exists).
    private fun migrateLegacyProgressLocked() {
        try {
            if (prefs.getBoolean("progress_migrated_db_v1", false)) return
            val raw = prefs.getString("progress_v1", null) ?: return
            // Pin the owner before importing: retries can follow a profile switch.
            val ownerKey = "progress_v1_profile_id"
            // Never pin legacy progress to a fallback profile on a type mismatch.
            if (!prefs.contains(ownerKey) && storedProfileId() == null) return
            val profileId = prefs.getLong(ownerKey, currentProfileIdLocked())
            if (!prefs.contains(ownerKey)) check(prefs.edit().putLong(ownerKey, profileId).commit())
            check(profiles.any { it.id == profileId })
            val arr = JSONArray(raw)
            val db = helper.writableDatabase
            db.beginTransaction()
            try {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val legacySourceId = o.optString("sourceId")
                    val entry = ProgressEntry(
                        key = o.getString("key"),
                        sourceId = legacySourceId,
                        mediaId = o.getString("mediaId"),
                        kind = MediaKind.valueOf(o.getString("kind")),
                        title = o.optString("title"),
                        episodeTitle = o.optString("episodeTitle").ifBlank { null },
                        poster = upgradeCoverUrl(o.optString("poster"), legacySourceId),
                        banner = upgradeCoverUrl(o.optString("banner"), legacySourceId),
                        season = if (o.has("season") && !o.isNull("season")) o.getInt("season") else null,
                        episode = if (o.has("episode") && !o.isNull("episode")) o.getInt("episode") else null,
                        episodeId = o.optString("episodeId").ifBlank { null },
                        positionMs = o.getLong("positionMs"),
                        durationMs = o.getLong("durationMs"),
                        updatedAt = o.getLong("updatedAt"),
                    )
                    // A previous attempt may have committed before preferences were cleared.
                    val exists = db.rawQuery(
                        "SELECT 1 FROM $TABLE_PROGRESS WHERE profile_id = ? AND key = ?",
                        arrayOf(profileId.toString(), entry.key),
                    ).use { it.moveToFirst() }
                    if (!exists) check(db.insertOrThrow(TABLE_PROGRESS, null, progressValues(profileId, entry)) != -1L)
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
            prefs.edit().putBoolean("progress_migrated_db_v1", true)
                .remove("progress_v1").remove(ownerKey).apply()
        } catch (e: Exception) {
            // Legacy import errors must not send a healthy database into startup recovery.
            android.util.Log.w("Store", "Legacy progress import deferred until next startup", e)
        }
    }

    // ------------------------------------------------------------ persisted feed cache

    fun loadFeedCache(sourceId: String, ttlMs: Long): HomeFeed? {
        return runCatching {
            helper.readableDatabase.query(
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
                helper.writableDatabase.insertWithOnConflict(TABLE_FEEDS, null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            }
        }
    }

    fun clearFeedCache() {
        io.execute { runCatching { helper.writableDatabase.delete(TABLE_FEEDS, null, null) } }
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
            helper.readableDatabase.query(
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
            val db = helper.writableDatabase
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
        io.execute { runCatching { helper.writableDatabase.delete(TABLE_META, null, null) } }
    }

    // ------------------------------------------------------------ sqlite

    private class KawaDb(context: Context) : SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {
        override fun onConfigure(db: SQLiteDatabase) {
            super.onConfigure(db)
            db.setForeignKeyConstraintsEnabled(true)
        }

        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE $TABLE_PROFILES (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    name TEXT NOT NULL,
                    color INTEGER NOT NULL DEFAULT 0,
                    avatar_seed TEXT NOT NULL DEFAULT '',
                    created_at INTEGER NOT NULL,
                    updated_at INTEGER NOT NULL
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE TABLE $TABLE_PROGRESS (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    profile_id INTEGER NOT NULL REFERENCES $TABLE_PROFILES(id) ON DELETE CASCADE,
                    key TEXT NOT NULL,
                    source_id TEXT NOT NULL,
                    media_id TEXT NOT NULL,
                    kind TEXT NOT NULL,
                    title TEXT NOT NULL,
                    episode_title TEXT,
                    poster TEXT,
                    banner TEXT,
                    thumbnail_path TEXT,
                    season INTEGER,
                    episode INTEGER,
                    episode_id TEXT,
                    position_ms INTEGER NOT NULL DEFAULT 0,
                    duration_ms INTEGER NOT NULL DEFAULT 0,
                    updated_at INTEGER NOT NULL,
                    watched INTEGER NOT NULL DEFAULT 0,
                    UNIQUE(profile_id, key)
                )
                """.trimIndent()
            )
            db.execSQL("CREATE INDEX idx_progress_profile_updated ON $TABLE_PROGRESS(profile_id, updated_at DESC)")
            db.execSQL(
                """
                CREATE TABLE $TABLE_FAVORITES (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    profile_id INTEGER NOT NULL REFERENCES $TABLE_PROFILES(id) ON DELETE CASCADE,
                    key TEXT NOT NULL,
                    source_id TEXT NOT NULL,
                    media_id TEXT NOT NULL,
                    kind TEXT NOT NULL,
                    title TEXT NOT NULL,
                    poster TEXT,
                    banner TEXT,
                    updated_at INTEGER NOT NULL,
                    UNIQUE(profile_id, key)
                )
                """.trimIndent()
            )
            db.execSQL("CREATE INDEX idx_favorites_profile_updated ON $TABLE_FAVORITES(profile_id, updated_at DESC)")
            db.execSQL(
                """
                CREATE TABLE $TABLE_FEEDS (
                    source_id TEXT PRIMARY KEY,
                    payload TEXT NOT NULL,
                    updated_at INTEGER NOT NULL
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE TABLE $TABLE_EPISODE_ART (
                    key TEXT PRIMARY KEY,
                    payload TEXT NOT NULL,
                    updated_at INTEGER NOT NULL
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE TABLE $TABLE_META (
                    key TEXT PRIMARY KEY,
                    payload TEXT NOT NULL,
                    updated_at INTEGER NOT NULL
                )
                """.trimIndent()
            )
            db.execSQL("CREATE INDEX idx_meta_updated ON $TABLE_META(updated_at)")
            db.execSQL("CREATE INDEX idx_episode_art_updated ON $TABLE_EPISODE_ART(updated_at)")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            var v = oldVersion
            reportMigration(
                DbMigrationProgress(
                    oldVersion,
                    newVersion,
                    v,
                    t("store.updating_database")
                )
            )

            fun reportStep(label: String) {
                reportMigration(DbMigrationProgress(oldVersion, newVersion, v, label))
            }

            if (v < 2) {
                reportStep(t("store.adding_profile_avatars"))
                db.execSQL("ALTER TABLE $TABLE_PROFILES ADD COLUMN avatar_seed TEXT NOT NULL DEFAULT ''")
                v = 2
            }
            if (v < 3) {
                reportStep(t("store.adding_watched_status"))
                db.execSQL("ALTER TABLE $TABLE_PROGRESS ADD COLUMN watched INTEGER NOT NULL DEFAULT 0")
                v = 3
            }
            if (v < 4) {
                reportStep(t("store.preparing_episode_preview_images"))
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS $TABLE_EPISODE_ART (
                        key TEXT PRIMARY KEY,
                        payload TEXT NOT NULL,
                        updated_at INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                v = 4
            }
            if (v < 5) {
                reportStep(t("store.preparing_metadata_cache"))
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS $TABLE_META (
                        key TEXT PRIMARY KEY,
                        payload TEXT NOT NULL,
                        updated_at INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                v = 5
            }
            if (v < 6) {
                reportStep(t("store.optimizing_database"))
                db.execSQL("CREATE INDEX IF NOT EXISTS idx_meta_updated ON $TABLE_META(updated_at)")
                db.execSQL("CREATE INDEX IF NOT EXISTS idx_episode_art_updated ON $TABLE_EPISODE_ART(updated_at)")
                v = 6
            }
            if (v < 7) {
                reportStep(t("store.adding_favorites"))
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS $TABLE_FAVORITES (
                        id INTEGER PRIMARY KEY AUTOINCREMENT,
                        profile_id INTEGER NOT NULL REFERENCES $TABLE_PROFILES(id) ON DELETE CASCADE,
                        key TEXT NOT NULL,
                        source_id TEXT NOT NULL,
                        media_id TEXT NOT NULL,
                        kind TEXT NOT NULL,
                        title TEXT NOT NULL,
                        poster TEXT,
                        banner TEXT,
                        updated_at INTEGER NOT NULL,
                        UNIQUE(profile_id, key)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS idx_favorites_profile_updated " +
                            "ON $TABLE_FAVORITES(profile_id, updated_at DESC)"
                )
                v = 7
            }
            if (v < newVersion) {
                // Unknown newer schema: keep existing tables intact.
            }
            reportMigration(DbMigrationProgress(oldVersion, newVersion, newVersion, t("common.done")))
        }

        override fun onDowngrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            // Local-only data; accept a downgrade without crashing.
        }
    }
}
