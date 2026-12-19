package com.philippgitpush.kawa.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.philippgitpush.kawa.KawaApp
import org.json.JSONObject
import java.util.Locale

enum class AppLanguage(val code: String) {
    SYSTEM("system"),
    GERMAN("de"),
    ENGLISH("en");

    companion object {
        fun fromCode(code: String?): AppLanguage =
            entries.firstOrNull { it.code == code } ?: SYSTEM
    }
}

object I18n {
    private const val PREFS = "kawa_language"
    private const val KEY_LANGUAGE = "language"

    private val prefs by lazy {
        KawaApp.instance.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    var selected by mutableStateOf(AppLanguage.SYSTEM)
        private set

    private var english: Map<String, String> = emptyMap()
    private var german: Map<String, String> = emptyMap()

    private var loaded = false
    private var systemLanguage: String = "en"

    fun init(context: Context) {
        if (loaded) return
        loaded = true
        systemLanguage = Locale.getDefault().language.lowercase()
        runCatching { english = loadBundle(context, "en") }
        runCatching { german = loadBundle(context, "de") }
        val saved = runCatching {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_LANGUAGE, null)
        }.getOrNull()
        selected = AppLanguage.fromCode(saved)
    }

    fun selectLanguage(value: AppLanguage) {
        selected = value
        runCatching { prefs.edit().putString(KEY_LANGUAGE, value.code).apply() }
    }


    /** The app language resolved from the device language (English fallback for unsupported languages). */
    val systemEffectiveLanguage: String
        get() = if (systemLanguage == "de") "de" else "en"

    /** Resolves the requested language to "de" or "en"; unsupported system languages fall back to English. */
    val effectiveLanguage: String
        get() = when (selected) {
            AppLanguage.GERMAN -> "de"
            AppLanguage.ENGLISH -> "en"
            AppLanguage.SYSTEM -> systemEffectiveLanguage
        }

    val isEnglish: Boolean get() = effectiveLanguage == "en"

    fun get(key: String, vararg args: Any?): String {
        val table = if (effectiveLanguage == "de") german else english
        val template = table[key] ?: english[key] ?: key
        if (args.isEmpty()) return template
        return runCatching { String.format(Locale.US, template, *args) }.getOrDefault(template)
    }


    private fun loadBundle(context: Context, language: String): Map<String, String> {
        val text = context.assets.open("i18n/$language.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
        val root = JSONObject(text)
        val out = HashMap<String, String>()
        val keys = root.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            out[key] = root.optString(key)
        }
        return out
    }
}

fun t(key: String, vararg args: Any?): String = I18n.get(key, *args)
