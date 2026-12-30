package com.philippgitpush.kawa.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

internal const val DB_NAME = "kawa.db"
private const val DB_VERSION = 7
internal const val TABLE_PROFILES = "profiles"
internal const val TABLE_PROGRESS = "progress"
internal const val TABLE_FAVORITES = "favorites"
internal const val TABLE_FEEDS = "feed_cache"
internal const val TABLE_EPISODE_ART = "episode_art"
internal const val TABLE_META = "meta_cache"

internal class KawaDb(
    context: Context,
    private val reportMigration: (DbMigrationProgress) -> Unit,
) : SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {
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
