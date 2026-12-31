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
