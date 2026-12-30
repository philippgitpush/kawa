package com.philippgitpush.kawa.data

import androidx.compose.runtime.Immutable

enum class MediaKind { ANIME, SERIES, MOVIE }

@Immutable
data class Profile(
    val id: Long,
    val name: String,
    val color: Int,
    val avatarSeed: String,
)

/** A title as shown in rows, search results and history. [id] is a path relative to the source base URL. */
@Immutable
data class MediaSummary(
    val sourceId: String,
    val kind: MediaKind,
    val id: String,
    val title: String,
    val poster: String? = null,
    val banner: String? = null,
)

/** One page of search/category results. [hasMore] is false when the source has no more pages. */
@Immutable
data class MediaPage(
    val items: List<MediaSummary>,
    val page: Int = 1,
    val hasMore: Boolean = false,
)

@Immutable
data class HomeRow(val title: String, val items: List<MediaSummary>)

@Immutable
data class HomeFeed(val hero: List<MediaSummary>, val rows: List<HomeRow>)

@Immutable
data class GenreRef(val id: String, val name: String)

@Immutable
data class SeasonRef(val number: Int, val label: String, val id: String)

@Immutable
data class EpisodeItem(
    val number: Int,
    val title: String,
    val titleOriginal: String? = null,
    val id: String,
    val providers: List<String> = emptyList(),
    val labels: List<String> = emptyList(),
    val upcoming: Boolean = false,
    val languages: List<EpisodeLanguage> = emptyList(),
    val releaseAtMs: Long? = null,
)

@Immutable
data class EpisodeLanguage(val flag: String?, val label: String, val kind: EpisodeLanguageKind? = null)

enum class EpisodeLanguageKind { AUDIO, SUBTITLES }

enum class LanguageKind { DUB, SUB, ORIGINAL }

@Immutable
data class StreamServer(
    val provider: String,
    val language: String,
    val languageKind: LanguageKind,
    val languageLabel: String,
    val playUrl: String,
    val refererPath: String,
    val quality: String? = null,
) {
    val displayLabel: String
        get() = if (quality.isNullOrBlank()) provider else "$provider · $quality"
}

@Immutable
data class MediaDetails(
    val summary: MediaSummary,
    val overview: String? = null,
    val genres: List<String> = emptyList(),
    val cast: List<String> = emptyList(),
    val year: String? = null,
    val rating: Double? = null,
    val seasons: List<SeasonRef> = emptyList(),
    val isMovie: Boolean = false,
    val status: String? = null,
    val episodeCount: Int? = null,
    val runtimeMinutes: Int? = null,
    val studio: String? = null,
    val originalTitle: String? = null,
    val trailerUrl: String? = null,
)

@Immutable
data class SubtitleTrack(val url: String, val label: String, val language: String? = null)

@Immutable
data class ResolvedStream(
    val url: String,
    val headers: Map<String, String> = emptyMap(),
    val isHls: Boolean = true,
    val subtitles: List<SubtitleTrack> = emptyList(),
    val thumbnail: String? = null,
)

/** Progress entry for continue watching. [key] is sourceId|mediaId|season|episode (or movie). */
@Immutable
data class ProgressEntry(
    val key: String,
    val sourceId: String,
    val mediaId: String,
    val kind: MediaKind,
    val title: String,
    val episodeTitle: String?,
    val poster: String?,
    val banner: String?,
    val thumbnailPath: String? = null,
    val season: Int?,
    val episode: Int?,
    val episodeId: String?,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long,
    val watched: Boolean = false,
)

fun progressKey(sourceId: String, mediaId: String, season: Int?, episode: Int?): String =
    "$sourceId|$mediaId|${season ?: "-"}|${episode ?: "-"}"

fun normalizeLanguageLabel(raw: String): String {
    val s = raw.trim()
    val lower = s.lowercase()
    return when {
        lower.contains("synchron") -> s.substringBefore("·").trim().ifBlank { t("language.german") } + " (Dub)"
        lower.contains("untertitel") || lower.contains("sub") -> {
            val lang =
                s.substringBefore("·").trim().ifBlank { if (lower.contains("ger")) t("language.german") else s }
            val base = when {
                lang.startsWith("ger", ignoreCase = true) -> t("language.german")
                else -> lang
            }
            "$base (Sub)"
        }

        s.equals("deutsch", ignoreCase = true) || s.equals(
            "german",
            ignoreCase = true
        ) -> t("language.german") + " (Dub)"

        s.isBlank() -> t("language.default")
        else -> s
    }
}

fun classifyLanguage(raw: String): LanguageKind {
    val lower = raw.lowercase()
    return if (lower.contains("untertitel") || lower.contains("sub")) LanguageKind.SUB else LanguageKind.DUB
}


fun isGermanLanguageLabel(label: String): Boolean =
    label.contains("Deutsch", ignoreCase = true) || label.contains("German", ignoreCase = true)

fun localizeSeasonLabel(label: String): String {
    val trimmed = label.trim()
    val movies = trimmed.equals("Filme", ignoreCase = true) ||
            trimmed.equals("Filme & Specials", ignoreCase = true) ||
            trimmed.equals("Movies", ignoreCase = true) ||
            trimmed.equals("Movies & Specials", ignoreCase = true)
    return when {
        movies -> if (I18n.isEnglish) "Movies & Specials" else "Filme & Specials"
        !I18n.isEnglish -> label
        trimmed.startsWith("Staffel ", ignoreCase = true) -> "Season " + trimmed.substringAfter(" ")
        trimmed.equals("Staffel", ignoreCase = true) -> "Season"
        else -> label
    }
}

fun localizeMediaStatus(raw: String?): String? {
    val value = raw?.trim().orEmpty()
    if (value.isEmpty()) return null
    return when (value.lowercase()) {
        "finished", "finished airing", "ended", "ended series", "abgeschlossen" -> t("status.finished")
        "releasing", "currently airing", "running", "returning series", "laufend" -> t("status.airing")
        "not_yet_released", "not yet aired", "in development", "to be determined", "upcoming", "angekündigt" -> t("status.upcoming")

        "hiatus", "on hiatus", "pausiert" -> t("status.hiatus")
        "cancelled", "canceled", "abgebrochen" -> t("status.cancelled")
        else -> value
    }
}

/** Picks the default stream: first German stream if available, otherwise the first listed. */
fun pickDefaultServer(servers: List<StreamServer>): StreamServer {
    if (servers.isEmpty()) throw SourceException(t("common.no_streams_found"))
    val ranked = rankServers(servers)
    return ranked.firstOrNull { it.languageKind == LanguageKind.DUB && isGermanLanguageLabel(it.languageLabel) }
        ?: ranked.firstOrNull { isGermanLanguageLabel(it.languageLabel) }
        ?: ranked.firstOrNull { it.languageKind == LanguageKind.DUB }
        ?: ranked.first()
}

/** Picks the server matching the user's last language/provider preference. */
fun pickPreferredServer(servers: List<StreamServer>): StreamServer {
    if (servers.isEmpty()) throw SourceException(t("common.no_streams_found"))
    val ranked = rankServers(servers)
    val lang = Store.lastLanguageKind
    val langLabel = Store.lastLanguageLabel
    val provider = Store.lastProvider
    val kindMatch = { s: StreamServer -> lang == null || s.languageKind == lang }
    val providerMatch = { s: StreamServer ->
        provider != null && s.provider.startsWith(provider, ignoreCase = true) && ServerRanking.risk(s) < 2
    }
    val isGerman = { s: StreamServer -> isGermanLanguageLabel(s.languageLabel) }
    return ranked.firstOrNull { langLabel != null && it.languageLabel == langLabel && providerMatch(it) }
        ?: ranked.firstOrNull { langLabel != null && it.languageLabel == langLabel }
        ?: ranked.firstOrNull { kindMatch(it) && isGerman(it) && providerMatch(it) }
        ?: ranked.firstOrNull { kindMatch(it) && isGerman(it) }
        ?: ranked.firstOrNull { kindMatch(it) && providerMatch(it) }
        ?: ranked.firstOrNull { kindMatch(it) }
        ?: ranked.firstOrNull { providerMatch(it) }
        ?: ranked.first()
}


/** Like [runCatching] but never swallows coroutine cancellation. */
suspend inline fun <T> runCatchingSafe(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (e: kotlinx.coroutines.CancellationException) {
    throw e
} catch (e: Throwable) {
    Result.failure(e)
}
