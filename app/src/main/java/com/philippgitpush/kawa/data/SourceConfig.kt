package com.philippgitpush.kawa.data

import org.json.JSONArray
import org.json.JSONObject

enum class CoverFormat { PORTRAIT, LANDSCAPE }

/** Optional capabilities that let the rest of the app stay source-agnostic. */
data class SourceCapabilities(
    val episodeArt: Boolean = false,
    val shikimoriFallback: Boolean = false,
    val animeSkip: Boolean = false,
    val metadataPoster: Boolean = false,
    val coverFormat: CoverFormat = CoverFormat.PORTRAIT,
)

data class ImagePolicyConfig(
    val widthHintsRegex: List<RegexHint> = emptyList(),
    val widthHintsContains: List<Pair<String, Int>> = emptyList(),
    val rewrites: List<ImageRewrite> = emptyList(),
) {
    fun inferWidth(url: String): Int? {
        val path = url.substringBefore('?')
        for (hint in widthHintsRegex) {
            hint.regex.find(path)?.groupValues?.getOrNull(hint.group)?.toIntOrNull()?.let { return it }
        }
        for ((needle, width) in widthHintsContains) {
            if (path.contains(needle)) return width
        }
        return null
    }

    fun upgrade(url: String): String {
        var out = url
        for (rule in rewrites) {
            out = when {
                rule.contains != null -> if (out.contains(rule.contains)) out.replace(
                    rule.contains,
                    rule.replace
                ) else out

                rule.regex != null -> {
                    val match = rule.regex.find(out)
                    if (match == null) {
                        out
                    } else {
                        val groupValue = match.groupValues.getOrNull(rule.groupIndex)?.toIntOrNull()
                        if (rule.groupGreaterThan == null ||
                            (groupValue != null && groupValue > rule.groupGreaterThan)
                        ) {
                            out.replaceRange(match.range, rule.replace)
                        } else {
                            out
                        }
                    }
                }

                else -> out
            }
        }
        return out
    }

    companion object {
        val EMPTY = ImagePolicyConfig()
    }
}

data class RegexHint(val regex: Regex, val group: Int = 1)

data class ImageRewrite(
    val contains: String? = null,
    val regex: Regex? = null,
    val replace: String,
    val groupIndex: Int = 1,
    val groupGreaterThan: Int? = null,
)

sealed interface IdRule {
    data class PathSegment(val marker: String) : IdRule
    data class LastSegment(val prefix: String) : IdRule
    data class FullPath(val requirePrefix: String? = null) : IdRule
    data class RegexRule(val pattern: Regex, val replace: String) : IdRule
}

data class PreviousSiblingSpec(
    val select: String,
    val ownText: Boolean = false,
    val fallbackText: Boolean = true,
    val skipContains: List<String> = emptyList(),
)

/** One extraction rule. Used for DOM, JSON, URL strings and response HTML. */
data class ValueSpec(
    val css: List<String> = emptyList(),
    val attr: String = "text",
    val context: String = "self",
    val stripHidden: Boolean = false,
    val stripSelectors: List<String> = emptyList(),
    val regex: String? = null,
    val regexGroup: Int = 0,
    val regexIgnoreCase: Boolean = false,
    val fallback: List<ValueSpec> = emptyList(),
    val jsonPath: String? = null,
    val rule: String? = null,
    val transforms: List<String> = emptyList(),
    val constant: String? = null,
    val defaultValue: String? = null,
    val all: Boolean = false,
    val distinct: Boolean = false,
    val take: Int? = null,
    val required: Boolean = false,
    val previousSibling: PreviousSiblingSpec? = null,
    val substringAfter: String? = null,
    val trimChars: String? = null,
    val valueMap: Map<String, String> = emptyMap(),
)

data class RequestConfig(
    val method: String = "GET",
    val url: String,
    val query: List<Pair<String, String>> = emptyList(),
    val headers: List<Pair<String, String>> = emptyList(),
    val referer: String? = null,
    val client: String = "source",
    val jsonBody: List<Pair<String, String>> = emptyList(),
)

data class ImageSourceConfig(val context: String = "self", val selector: String? = null)

data class ImagePickConfig(
    val targetWidth: Int = COVER_TARGET_WIDTH,
    val sources: List<ImageSourceConfig> = emptyList(),
)

data class ImageRoleConfig(
    val sources: List<ImageSourceConfig> = emptyList(),
    val posterTargetWidth: Int = COVER_TARGET_WIDTH,
    val backdropTargetWidth: Int = BACKDROP_TARGET_WIDTH,
    val posterMarker: String = "/img/poster/",
)

data class MediaMapConfig(
    val anchorSelector: String? = null,
    val anchorSelfIfTag: String = "a",
    val scopeClosest: List<String> = emptyList(),
    val idRule: String = "media",
    val title: List<ValueSpec>,
    val poster: ImagePickConfig? = null,
    val banner: ImagePickConfig? = null,
    val imageRole: ImageRoleConfig? = null,
    val fallbackTitleFromId: Boolean = true,
    val requireTitle: Boolean = false,
    val kind: ValueSpec? = null,
)

data class HeroConfig(val itemSelector: String, val map: MediaMapConfig)

data class ItemQueryConfig(val within: String? = null, val selector: String)

data class RowTitleConfig(
    val selectors: String? = null,
    val ownText: Boolean = false,
    val labelSelector: String? = null,
    val labelAttr: String? = null,
    val previousSibling: PreviousSiblingSpec? = null,
    val fallback: String? = null,
)

data class CollectionEnrichConfig(
    val linkSelector: String = "a[href*=/collections/]",
    val itemSelector: String,
    val posterMarker: String = "/img/poster/",
    val cacheTtlMs: Long = 30L * 60 * 1000,
    val emptyTtlMs: Long = 2L * 60 * 1000,
    val concurrency: Int = 3,
)

data class RowConfig(
    val containerSelector: String,
    val title: RowTitleConfig,
    val itemQueries: List<ItemQueryConfig>,
    val map: MediaMapConfig? = null,
    val enrich: CollectionEnrichConfig? = null,
    val metadataPoster: Boolean = false,
    val request: RequestConfig? = null,
)

data class FallbackRowConfig(
    val itemSelector: String,
    val map: MediaMapConfig? = null,
    val take: Int = 30,
    val title: String,
)

data class JsonRowConfig(
    val arrayPath: String = "",
    val request: RequestConfig? = null,
    val title: ValueSpec? = null,
    val itemsPath: String = "",
    val map: JsonMediaMapConfig,
    val take: Int? = null,
    val excludeTitleRegex: Regex? = null,
)

data class HomeConfig(
    val request: RequestConfig,
    val hero: HeroConfig?,
    val rows: List<RowConfig>,
    val fallbackRow: FallbackRowConfig?,
    val jsonStartRegex: String? = null,
    val jsonRows: List<JsonRowConfig> = emptyList(),
)

data class JsonMediaMapConfig(
    val id: ValueSpec,
    val title: List<ValueSpec>,
    val poster: ValueSpec? = null,
    val banner: ValueSpec? = null,
    val kind: ValueSpec? = null,
)

data class SearchSourceConfig(
    val type: String = "html",
    val request: RequestConfig,
    val itemSelector: String? = null,
    val map: MediaMapConfig? = null,
    val arrayPath: String? = null,
    val jsonMap: JsonMediaMapConfig? = null,
    val merge: String = "overwrite",
    val jsonStartRegex: String? = null,
)

data class SearchConfig(
    val minLength: Int = 1,
    val concurrent: Boolean = false,
    val sources: List<SearchSourceConfig>,
    val pagination: PaginationConfig? = null,
    val yearFilter: YearFilterConfig? = null,
)

data class PaginationConfig(
    val param: String = "page",
    val start: Int = 1,
    val nextSelector: String = "a[rel=next]",
)

data class YearFilterConfig(
    val params: List<String> = emptyList(),
    val clientSide: Boolean = false,
    val detailRegex: String? = null,
)

data class GenreFilterConfig(
    val excludeClass: List<String> = emptyList(),
    val excludeAncestorClass: List<String> = emptyList(),
    val idNotIn: List<String> = emptyList(),
    val idNotContains: List<String> = emptyList(),
    val idNotBlank: Boolean = true,
    val nameMaxLength: Int? = null,
    val nameNotContainsIgnoreCase: List<String> = emptyList(),
    val requireIdPrefix: String? = null,
)

data class GenreItemConfig(val id: String, val name: String)

data class JsonGenresConfig(
    val arrayPath: String,
    val id: ValueSpec,
    val name: ValueSpec,
    val filter: GenreFilterConfig = GenreFilterConfig(),
)

data class GenresConfig(
    val request: RequestConfig,
    val itemSelector: String = "",
    val id: ValueSpec? = null,
    val name: ValueSpec? = null,
    val filter: GenreFilterConfig = GenreFilterConfig(),
    val nameFallbackFromIdSlug: Boolean = false,
    val jsonStartRegex: String? = null,
    val json: JsonGenresConfig? = null,
    val items: List<GenreItemConfig> = emptyList(),
)

data class JsonGenreConfig(
    val jsonStartRegex: String? = null,
    val arrayPath: String,
    val map: JsonMediaMapConfig,
    val hasMorePath: String? = null,
    val totalCountPath: String? = null,
    val pageSizePath: String? = null,
)

data class GenreConfig(
    val request: RequestConfig,
    val itemSelector: String = "",
    val map: MediaMapConfig? = null,
    val pagination: PaginationConfig? = null,
    val yearFilter: YearFilterConfig? = null,
    val json: JsonGenreConfig? = null,
)

data class GenreListConfig(
    val selectors: List<String> = emptyList(),
    val filter: GenreFilterConfig = GenreFilterConfig(),
    val json: ValueSpec? = null,
)

data class ListSelectorConfig(
    val selector: String = "",
    val take: Int? = null,
    val attr: String = "text",
    val json: ValueSpec? = null,
)

data class SeasonsConfig(
    val selector: String,
    val pathRegex: Regex,
    val numberRegex: Regex? = null,
    val movieSuffix: String = "/filme",
    val movieNumber: Int = 0,
    val labelPrefix: String = "Staffel",
    val moviesLabel: String = "Filme & Specials",
    val movieLast: Boolean = true,
)

data class JsonSeasonsConfig(
    val array: ValueSpec,
    val number: ValueSpec,
    val label: ValueSpec? = null,
    val minNumber: Int = 1,
    val idTemplate: String = "\${media.id}#\${number}",
    val labelPrefix: String = "Staffel",
)

data class DetailsConfig(
    val request: RequestConfig,
    val title: List<ValueSpec>,
    val overview: List<ValueSpec> = emptyList(),
    val genres: GenreListConfig? = null,
    val cast: List<ListSelectorConfig> = emptyList(),
    val year: List<ValueSpec> = emptyList(),
    val rating: ValueSpec? = null,
    val seasons: SeasonsConfig? = null,
    val jsonSeasons: JsonSeasonsConfig? = null,
    val extrasLabelRegex: Regex? = null,
    val extrasPathRegex: Regex? = null,
    val poster: ImagePickConfig? = null,
    val posterFallbackValue: ValueSpec? = null,
    val banner: ImagePickConfig? = null,
    val bannerFallbackValue: ValueSpec? = null,
    val isMovie: Boolean = false,
    val kind: ValueSpec? = null,
    val embeddedJson: Boolean = false,
)

data class JsonSkipConfig(
    val value: ValueSpec,
    val inValues: List<String> = emptyList(),
    val contains: List<String> = emptyList(),
)

data class RequestSignConfig(
    val name: String,
    val algorithm: String = "hashAesCbcHex",
    val parts: List<String>,
    val separator: String = "|",
    val hashIndex: Int? = null,
    val keyHex: String,
    val ivHex: String,
)

data class RequestStep(
    val request: RequestConfig,
    val whenTemplate: String? = null,
    val unlessTemplate: String? = null,
    val embeddedJson: Boolean = false,
    val extract: Map<String, ValueSpec> = emptyMap(),
    val sign: List<RequestSignConfig> = emptyList(),
)

internal const val JSON_EPISODE_ID_TEMPLATE = "\${season.media}#\${season.number}#\${number}"

data class EpisodeCountdownConfig(
    val steps: List<RequestStep>,
    val status: ValueSpec? = null,
    val statusValue: String? = null,
    val target: ValueSpec,
)

data class EpisodeScheduleConfig(
    val nextId: ValueSpec,
    val checkLatestIf: JsonSkipConfig,
    val serverId: ValueSpec,
    val widgetUrl: String,
    val timestampRegex: Regex,
)

data class JsonEpisodesConfig(
    val schedule: EpisodeScheduleConfig? = null,
    val steps: List<RequestStep>,
    val arrayPath: String,
    val number: ValueSpec,
    val title: ValueSpec? = null,
    val originalTitle: ValueSpec? = null,
    val id: ValueSpec? = null,
    val idTemplate: String = JSON_EPISODE_ID_TEMPLATE,
    val skipIf: JsonSkipConfig? = null,
    val titleFallbackPrefix: String = "Episode",
)

data class EpisodeLanguageRule(val selector: String, val language: EpisodeLanguage)

data class EpisodesConfig(
    val request: RequestConfig,
    val rowSelector: String,
    val href: List<ValueSpec>,
    val number: List<ValueSpec> = emptyList(),
    val numberFromPathRegex: String? = null,
    val sortByNumber: Boolean = false,
    val schedule: EpisodeCountdownConfig? = null,
    val title: List<ValueSpec> = emptyList(),
    val originalTitle: List<ValueSpec> = emptyList(),
    val providers: ValueSpec? = null,
    val labels: ValueSpec? = null,
    val upcomingSelector: String? = null,
    val languages: List<EpisodeLanguageRule> = emptyList(),
    val titleFallbackPrefix: String = "Episode",
)

data class QualityConfig(
    val selector: String,
    val attr: String = "text",
    val regexes: List<String> = emptyList(),
)

data class ServerItemFields(
    val playUrl: ValueSpec,
    val provider: ValueSpec? = null,
    val language: ValueSpec? = null,
    val quality: QualityConfig? = null,
    val defaultProvider: String = "Hoster",
    val defaultLanguage: String = "Deutsch",
)

data class ServerRowsConfig(
    val rowSelector: String,
    val language: ValueSpec? = null,
    val itemSelector: String,
    val itemFields: ServerItemFields,
)

data class JsonServerFields(
    val playUrl: ValueSpec,
    val provider: ValueSpec? = null,
    val language: ValueSpec? = null,
    val quality: ValueSpec? = null,
    val defaultProvider: String = "Hoster",
    val defaultLanguage: String = "Deutsch",
    val skipIf: List<JsonSkipConfig> = emptyList(),
)

data class JsonServersConfig(
    val steps: List<RequestStep>,
    val arrayPaths: List<String>,
    val fields: JsonServerFields,
)

data class ServersConfig(
    val request: RequestConfig,
    val pageIdMode: String = "episodeOrMedia",
    val refererMode: String = "media",
    val itemSelector: String? = null,
    val itemFields: ServerItemFields? = null,
    val rows: ServerRowsConfig? = null,
    val dedupeStages: List<List<String>> = listOf(listOf("playUrl")),
    val json: JsonServersConfig? = null,
)

data class RedirectPatternConfig(val regex: String, val group: Int = 1)

data class GateConfig(
    val redirectPatterns: List<RedirectPatternConfig>,
    val formSelectors: List<String>,
    val csrfInputSelector: String,
    val csrfMetaSelector: String,
    val tokenInputSelector: String,
    val tokenQueryParam: String,
    val tierSelector: String,
    val tierAttr: String,
    val turnstileTier: String,
    val turnstileMarkers: List<String>,
    val turnstileNoAltchaMarker: String,
    val altchaTier: String,
    val altchaMarker: String,
    val altchaUrlSelector: String,
    val altchaUrlAttr: String,
    val altchaDefaultUrl: String,
    val altchaSubmitUrl: String,
    val failureMessage: String,
)

data class SiteGateResolveConfig(
    val cloudflareMarkers: List<String>,
    val gate: GateConfig,
) : ResolveConfig

data class TokenExchangeResolveConfig(
    val pageUrl: String,
    val csrfSelector: String,
    val csrfAttr: String,
    val cookieName: String,
    val cookieUrl: String,
    val cookieDecode: Boolean,
    val tokenUrl: String,
    val tokenJsonField: String,
    val tokenBodyField: String,
    val tokenBodyValue: String,
    val tokenHeaders: List<Pair<String, String>>,
    val openUrl: String,
    val openReferer: String,
    val openClient: String,
    val openHeaders: List<Pair<String, String>>,
    val locationHeader: String?,
    val locationFallbacks: List<ValueSpec>,
    val errorMissingSession: String,
    val errorMissingToken: String,
    val errorMissingHoster: String,
) : ResolveConfig

data class HostHandlerConfig(val contains: String, val handler: String)

data class JsonSubtitlesConfig(
    val steps: List<RequestStep>,
    val arrayPath: String = "$",
    val url: ValueSpec,
    val label: ValueSpec? = null,
    val language: ValueSpec? = null,
)

data class JsonResolveSubtitlesConfig(
    val steps: List<RequestStep> = emptyList(),
    val arrayPath: String = "$",
    val url: ValueSpec,
    val label: ValueSpec? = null,
    val language: ValueSpec? = null,
)

data class JsonResolveConfig(
    val steps: List<RequestStep>,
    val arrayPaths: List<String> = listOf("$"),
    val playUrl: ValueSpec,
    val headers: Map<String, String> = emptyMap(),
    val subtitles: JsonResolveSubtitlesConfig? = null,
) : ResolveConfig

data class HosterResolveConfig(
    val referer: String? = null,
    val hostHandlers: List<HostHandlerConfig> = emptyList(),
    val webFallbackHosts: List<String> = emptyList(),
    val scrollToSelector: String? = null,
    val subtitles: JsonSubtitlesConfig? = null,
) : ResolveConfig

sealed interface ResolveConfig

data class SourceDefinition(
    val id: String,
    val name: String,
    val version: String,
    val minAppVersion: String? = null,
    val kind: MediaKind,
    val baseUrl: String,
    val language: String?,
    val color: Int?,
    val icon: String?,
    val darkText: Boolean,
    val capabilities: SourceCapabilities,
    val imagePolicy: ImagePolicyConfig,
    val idRules: Map<String, IdRule>,
    val hiddenTextSelectors: List<String>,
    val mediaMap: MediaMapConfig,
    val home: HomeConfig,
    val search: SearchConfig,
    val genres: GenresConfig,
    val genre: GenreConfig,
    val details: DetailsConfig,
    val episodes: EpisodesConfig?,
    val jsonEpisodes: JsonEpisodesConfig?,
    val servers: ServersConfig,
    val resolve: ResolveConfig,
)

internal fun JSONObject.strOrNull(name: String): String? {
    if (!has(name) || isNull(name)) return null
    val value = optString(name, "")
    return value.takeIf { it.isNotEmpty() }
}

internal fun JSONObject.stringList(name: String): List<String> {
    return when (val value = opt(name)) {
        null -> emptyList()
        is JSONArray -> (0 until value.length()).mapNotNull { idx ->
            val s = value.optString(idx, "")
            s.takeIf { it.isNotEmpty() }
        }

        is String -> if (value.isNotEmpty()) listOf(value) else emptyList()
        else -> emptyList()
    }
}
