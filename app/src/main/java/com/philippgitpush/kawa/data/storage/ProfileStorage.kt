package com.philippgitpush.kawa.data

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase

internal object ProfileStorage {
    fun resolve(profiles: List<Profile>, stored: Long?): Profile? =
        profiles.firstOrNull { it.id == stored } ?: profiles.firstOrNull()

    fun edited(existing: Profile, name: String, avatarSeed: String?, color: Int?): Profile =
        existing.copy(
            name = name.trim().ifBlank { existing.name }.take(24),
            avatarSeed = avatarSeed?.trim()?.ifBlank { null }
                ?: existing.avatarSeed.ifBlank { MascotKeys.randomSeed() },
            color = color ?: existing.color,
        )

    fun load(db: SQLiteDatabase): List<Profile> {
        val rows = ArrayList<Profile>()
        db.query(
            TABLE_PROFILES, arrayOf("id", "name", "color", "avatar_seed"),
            null, null, null, null, "id ASC",
        ).use { c ->
            while (c.moveToNext()) {
                rows.add(Profile(c.getLong(0), c.getString(1), c.getInt(2), c.getString(3).orEmpty()))
            }
        }
        if (rows.isEmpty()) rows.add(insert(db, t("store.profile_1"), 0, MascotKeys.randomSeed()))
        return rows
    }

    fun create(db: SQLiteDatabase, name: String, color: Int, avatarSeed: String, number: Int): Profile =
        insert(
            db, name.trim().ifBlank { t("profile.default_named", number) }.take(24),
            color, avatarSeed.trim().ifBlank { MascotKeys.randomSeed() },
        )

    private fun insert(db: SQLiteDatabase, name: String, color: Int, seed: String): Profile {
        val now = System.currentTimeMillis()
        val values = ContentValues().apply {
            put("name", name)
            put("color", color)
            put("avatar_seed", seed)
            put("created_at", now)
            put("updated_at", now)
        }
        // Never attach progress to a guessed ID after a failed insert.
        val id = db.insertOrThrow(TABLE_PROFILES, null, values)
        check(id > 0)
        return Profile(id, name, color, seed)
    }

    fun update(db: SQLiteDatabase, profile: Profile, avatarOnly: Boolean = false) {
        val values = ContentValues().apply {
            put("avatar_seed", profile.avatarSeed)
            if (!avatarOnly) {
                put("name", profile.name)
                put("color", profile.color)
                put("updated_at", System.currentTimeMillis())
            }
        }
        db.update(TABLE_PROFILES, values, "id = ?", arrayOf(profile.id.toString()))
    }

    fun delete(db: SQLiteDatabase, id: Long) {
        val args = arrayOf(id.toString())
        db.beginTransaction()
        try {
            db.delete(TABLE_PROGRESS, "profile_id = ?", args)
            db.delete(TABLE_FAVORITES, "profile_id = ?", args)
            db.delete(TABLE_PROFILES, "id = ?", args)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }
}
