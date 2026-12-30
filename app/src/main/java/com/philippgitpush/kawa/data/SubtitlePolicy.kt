package com.philippgitpush.kawa.data

import java.util.Locale

private val SubtitleLanguageCodes = listOf(
    "de", "en", "fr", "es", "it", "pt", "nl", "pl", "tr", "ar",
    "hi", "ja", "ko", "zh", "ru", "uk", "sv", "da", "no", "fi",
)

private val subtitleNames by lazy {
    SubtitleLanguageCodes.flatMap { code ->
        val locale = Locale.forLanguageTag(code)
        listOf(Locale.ENGLISH, Locale.GERMAN).map { locale.getDisplayLanguage(it).lowercase() to code }
    }.filterNot { it.first.isBlank() }
}

fun subtitleLanguageCode(language: String?, label: String?): String? {
    val raw = language?.trim()?.lowercase()
        ?.substringBefore('-')
        ?.substringBefore('_')
        ?.takeIf { it.isNotBlank() && it != "und" }
    if (raw != null) {
        return when (raw) {
            "ger", "deu" -> "de"
            "eng" -> "en"
            "fre", "fra" -> "fr"
            "spa" -> "es"
            "ita" -> "it"
            "por" -> "pt"
            "dut", "nld" -> "nl"
            "pol" -> "pl"
            "tur" -> "tr"
            "ara" -> "ar"
            "hin" -> "hi"
            "jpn" -> "ja"
            "kor" -> "ko"
            "chi", "zho" -> "zh"
            "rus" -> "ru"
            "ukr" -> "uk"
            "swe" -> "sv"
            "dan" -> "da"
            "nor", "nb", "nn" -> "no"
            "fin" -> "fi"
            else -> raw
        }
    }
    val text = label?.trim()?.lowercase().orEmpty()
    if (text.isBlank()) return null
    if (text in SubtitleLanguageCodes) return text
    return subtitleNames.firstOrNull { (name, _) -> name in text }?.second
}

internal fun subtitleMimeType(url: String): String =
    when (url.substringBefore('?').substringBefore('#').substringAfterLast('/').substringAfterLast('.', "")
        .lowercase()) {
        "srt", "subrip" -> "application/x-subrip"
        "ssa", "ass" -> "text/x-ssa"
        "ttml", "dfxp", "xml" -> "application/ttml+xml"
        else -> "text/vtt"
    }

internal inline fun <T> List<T>.preferredSubtitle(appLanguage: String, language: (T) -> String?): T? =
    minByOrNull {
        when (language(it)) {
            appLanguage -> 0
            "en" -> 1
            else -> 2
        }
    }
