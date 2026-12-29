package com.philippgitpush.kawa.data

import android.graphics.Color
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI

/** Optional capabilities that let the rest of the app stay source-agnostic. */
data class SourceCapabilities(
    val episodeArt: Boolean = false,
    val shikimoriFallback: Boolean = false,
    val animeSkip: Boolean = false,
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
)

data class JsonGenreConfig(
    val jsonStartRegex: String? = null,
    val arrayPath: String,
    val map: JsonMediaMapConfig,
    val hasMorePath: String? = null,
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

data class RequestStep(
    val request: RequestConfig,
    val whenTemplate: String? = null,
    val unlessTemplate: String? = null,
    val embeddedJson: Boolean = false,
    val extract: Map<String, ValueSpec> = emptyMap(),
)

data class JsonEpisodesConfig(
    val steps: List<RequestStep>,
    val arrayPath: String,
    val number: ValueSpec,
    val title: ValueSpec? = null,
    val originalTitle: ValueSpec? = null,
    val idTemplate: String = "\${season.media}#\${season.number}#\${number}",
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

data class HosterResolveConfig(
    val referer: String? = null,
    val hostHandlers: List<HostHandlerConfig> = emptyList(),
    val webFallbackHosts: List<String> = emptyList(),
    val scrollToSelector: String? = null,
) : ResolveConfig

sealed interface ResolveConfig

data class SourceDefinition(
    val id: String,
    val name: String,
    val version: String,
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

object SourcePackageParser {
    fun parseSource(o: JSONObject, repoId: String, repoUrl: String = ""): SourceDefinition {
        val id = o.strOrNull("id") ?: error("source id missing")
        val name = o.strOrNull("name") ?: id
        val baseUrl = o.strOrNull("baseUrl")?.trim()?.takeIf { it.isNotEmpty() }?.let {
            if (it.endsWith("/")) it else "$it/"
        } ?: error("source $id: baseUrl missing")
        require(isHttpUrl(baseUrl)) { "source $id: baseUrl must be http(s)" }
        val mediaMap = parseMediaMap(o.optJSONObject("mediaMap") ?: JSONObject())
        val homeObj = o.optJSONObject("home") ?: JSONObject()
        val homeRequest = parseRequest(homeObj.optJSONObject("request"), defaultUrl = baseUrl)
        val home = HomeConfig(
            request = homeRequest,
            hero = homeObj.optJSONObject("hero")?.let { h ->
                val iconMap = h.optJSONObject("map")?.let(::parseMediaMap) ?: mediaMap
                HeroConfig(h.strOrNull("itemSelector") ?: error("hero itemSelector missing"), iconMap)
            },
            rows = homeObj.optJSONArray("rows")?.let { arr ->
                (0 until arr.length()).mapNotNull { idx -> arr.optJSONObject(idx)?.let(::parseRow) }
            } ?: emptyList(),
            fallbackRow = homeObj.optJSONObject("fallbackRow")?.let { f ->
                FallbackRowConfig(
                    itemSelector = f.strOrNull("itemSelector") ?: error("fallbackRow itemSelector missing"),
                    map = f.optJSONObject("map")?.let(::parseMediaMap),
                    take = f.optInt("take", 30),
                    title = f.optString("title", "Filme"),
                )
            },
            jsonStartRegex = homeObj.strOrNull("jsonStartRegex"),
            jsonRows = homeObj.optJSONArray("jsonRows")?.let { arr ->
                (0 until arr.length()).mapNotNull { idx ->
                    arr.optJSONObject(idx)?.let { r ->
                        val mapObj = r.optJSONObject("map") ?: r.optJSONObject("mediaMap") ?: return@let null
                        JsonRowConfig(
                            arrayPath = r.optString("arrayPath", ""),
                            request = r.optJSONObject("request")?.let { parseRequest(it, defaultUrl = null) },
                            title = r.optJSONObject("title")?.let(::parseValueSpec),
                            itemsPath = r.optString("itemsPath", ""),
                            map = parseJsonMediaMap(mapObj),
                            take = if (r.has("take")) r.optInt("take") else null,
                        )
                    }
                }
            } ?: emptyList(),
        )

        val searchObj = o.optJSONObject("search") ?: JSONObject()
        val search = SearchConfig(
            minLength = searchObj.optInt("minLength", 1),
            concurrent = searchObj.optBoolean("concurrent", false),
            pagination = parsePagination(searchObj.optJSONObject("pagination")),
            yearFilter = parseYearFilter(searchObj.optJSONObject("yearFilter")),
            sources = searchObj.optJSONArray("sources")?.let { arr ->
                (0 until arr.length()).mapNotNull { idx ->
                    arr.optJSONObject(idx)?.let { s ->
                        val req = parseRequest(s.optJSONObject("request"), defaultUrl = null)
                        val jsonMap = s.optJSONObject("jsonMap")?.let { jm ->
                            val idSpec = jm.optJSONObject("id")?.let(::parseValueSpec)
                                ?: error("jsonMap.id missing in $id")
                            val titleSpecs = parseValueSpecs(jm.opt("title"))
                            JsonMediaMapConfig(
                                id = idSpec,
                                title = titleSpecs,
                                poster = jm.optJSONObject("poster")?.let(::parseValueSpec),
                                banner = jm.optJSONObject("banner")?.let(::parseValueSpec),
                                kind = jm.optJSONObject("kind")?.let(::parseValueSpec),
                            )
                        }
                        SearchSourceConfig(
                            type = s.optString("type", "html"),
                            request = req,
                            itemSelector = s.strOrNull("itemSelector"),
                            map = s.optJSONObject("mediaMap")?.let(::parseMediaMap),
                            arrayPath = s.strOrNull("arrayPath"),
                            jsonMap = jsonMap,
                            merge = s.optString("merge", "overwrite"),
                            jsonStartRegex = s.strOrNull("jsonStartRegex"),
                        )
                    }
                }
            } ?: emptyList(),
        )

        val genresObj = o.optJSONObject("genres") ?: error("source $id: genres missing")
        val genresJson = genresObj.optJSONObject("json")?.let { j ->
            JsonGenresConfig(
                arrayPath = j.strOrNull("arrayPath") ?: error("source $id: genres.json.arrayPath missing"),
                id = j.optJSONObject("id")?.let(::parseValueSpec)
                    ?: error("source $id: genres.json.id missing"),
                name = j.optJSONObject("name")?.let(::parseValueSpec)
                    ?: error("source $id: genres.json.name missing"),
                filter = parseGenreFilter(j.optJSONObject("filter")),
            )
        }
        val genres = GenresConfig(
            request = parseRequest(genresObj.optJSONObject("request"), defaultUrl = baseUrl),
            itemSelector = genresObj.strOrNull("itemSelector").orEmpty(),
            id = genresObj.optJSONObject("id")?.let(::parseValueSpec),
            name = genresObj.optJSONObject("name")?.let(::parseValueSpec),
            filter = parseGenreFilter(genresObj.optJSONObject("filter")),
            nameFallbackFromIdSlug = genresObj.optBoolean("nameFallbackFromIdSlug", false),
            jsonStartRegex = genresObj.strOrNull("jsonStartRegex"),
            json = genresJson,
        )
        if (genres.json == null) {
            require(genres.itemSelector.isNotBlank()) { "source $id: genres.itemSelector missing" }
            require(genres.id != null) { "source $id: genres.id missing" }
            require(genres.name != null) { "source $id: genres.name missing" }
        }

        val genreObj = o.optJSONObject("genre") ?: error("source $id: genre missing")
        val genreJson = genreObj.optJSONObject("json")?.let { j ->
            val mapObj = j.optJSONObject("map") ?: j.optJSONObject("mediaMap")
            ?: error("source $id: genre.json.map missing")
            JsonGenreConfig(
                jsonStartRegex = j.strOrNull("jsonStartRegex"),
                arrayPath = j.strOrNull("arrayPath") ?: error("source $id: genre.json.arrayPath missing"),
                map = parseJsonMediaMap(mapObj),
                hasMorePath = j.strOrNull("hasMorePath"),
            )
        }
        val genre = GenreConfig(
            request = parseRequest(genreObj.optJSONObject("request"), defaultUrl = "\${baseUrl}\${genreId}"),
            itemSelector = genreObj.strOrNull("itemSelector").orEmpty(),
            map = genreObj.optJSONObject("map")?.let(::parseMediaMap),
            pagination = parsePagination(genreObj.optJSONObject("pagination")),
            yearFilter = parseYearFilter(genreObj.optJSONObject("yearFilter")),
            json = genreJson,
        )
        if (genre.json == null) {
            require(genre.itemSelector.isNotBlank()) { "source $id: genre.itemSelector missing" }
        }

        val detailsObj = o.optJSONObject("details") ?: error("source $id: details missing")
        val seasonsObj = detailsObj.optJSONObject("seasons")
        val jsonSeasons = seasonsObj?.optJSONObject("json")?.let(::parseJsonSeasons)
        val details = DetailsConfig(
            request = parseRequest(detailsObj.optJSONObject("request"), defaultUrl = "\${baseUrl}\${media.id}"),
            title = parseValueSpecs(detailsObj.opt("title")),
            overview = parseValueSpecs(detailsObj.opt("overview")),
            genres = detailsObj.optJSONObject("genres")?.let { g ->
                GenreListConfig(
                    selectors = g.stringList("selectors").ifEmpty { g.stringList("selector") },
                    filter = parseGenreFilter(g.optJSONObject("filter")),
                    json = g.optJSONObject("json")?.let(::parseValueSpec),
                )
            },
            cast = detailsObj.optJSONArray("cast")?.let { arr ->
                (0 until arr.length()).mapNotNull { idx ->
                    val c = arr.optJSONObject(idx) ?: return@mapNotNull null
                    val selector = c.strOrNull("selector").orEmpty()
                    val json = c.optJSONObject("json")?.let(::parseValueSpec)
                    if (selector.isBlank() && json == null) return@mapNotNull null
                    ListSelectorConfig(
                        selector = selector,
                        take = if (c.has("take")) c.optInt("take") else null,
                        attr = c.optString("attr", "text"),
                        json = json,
                    )
                }
            } ?: emptyList(),
            year = parseValueSpecs(detailsObj.opt("year")),
            rating = detailsObj.optJSONObject("rating")?.let(::parseValueSpec),
            seasons = if (jsonSeasons == null) seasonsObj?.let(::parseSeasons) else null,
            jsonSeasons = jsonSeasons,
            extrasLabelRegex = seasonsObj?.strOrNull("extrasLabelRegex")?.let(::Regex),
            extrasPathRegex = seasonsObj?.strOrNull("extrasPathRegex")?.let(::Regex),
            poster = detailsObj.optJSONObject("poster")?.let(::parseImagePick),
            posterFallbackValue = detailsObj.optJSONObject("posterFallbackValue")?.let(::parseValueSpec),
            banner = detailsObj.optJSONObject("banner")?.let(::parseImagePick),
            bannerFallbackValue = detailsObj.optJSONObject("bannerFallbackValue")?.let(::parseValueSpec),
            isMovie = detailsObj.optBoolean("isMovie", false),
            kind = detailsObj.optJSONObject("kind")?.let(::parseValueSpec),
            embeddedJson = detailsObj.optBoolean("embeddedJson", false),
        )

        val episodesObj = o.optJSONObject("episodes")
        val jsonEpisodes = episodesObj?.optJSONObject("json")?.let(::parseJsonEpisodes)
        val episodes = if (jsonEpisodes == null) episodesObj?.let { e ->
            val req = parseRequest(e.optJSONObject("request"), defaultUrl = "\${baseUrl}\${seasonId}")
            EpisodesConfig(
                request = req,
                rowSelector = e.strOrNull("rowSelector") ?: error("source $id: episodes.rowSelector missing"),
                href = parseValueSpecs(e.opt("href")),
                number = parseValueSpecs(e.opt("number")),
                numberFromPathRegex = e.strOrNull("numberFromPathRegex"),
                title = parseValueSpecs(e.opt("title")),
                originalTitle = parseValueSpecs(e.opt("originalTitle")),
                providers = e.optJSONObject("providers")?.let(::parseValueSpec),
                labels = e.optJSONObject("labels")?.let(::parseValueSpec),
                upcomingSelector = e.strOrNull("upcomingSelector"),
                languages = e.optJSONArray("languages")?.let { rules ->
                    (0 until rules.length()).mapNotNull { index ->
                        val rule = rules.optJSONObject(index) ?: return@mapNotNull null
                        val selector = rule.strOrNull("selector") ?: return@mapNotNull null
                        val label = rule.strOrNull("label") ?: return@mapNotNull null
                        EpisodeLanguageRule(
                            selector = selector,
                            language = EpisodeLanguage(
                                flag = rule.strOrNull("flag"),
                                label = label,
                                kind = EpisodeLanguageKind.entries.firstOrNull {
                                    it.name.equals(rule.optString("kind"), ignoreCase = true)
                                },
                            ),
                        )
                    }
                }.orEmpty(),
                titleFallbackPrefix = e.optString("titleFallbackPrefix", "Episode"),
            )
        } else null

        val serversObj = o.optJSONObject("servers") ?: error("source $id: servers missing")
        val serversJson = serversObj.optJSONObject("json")?.let { j ->
            val fieldsObj = j.optJSONObject("fields") ?: error("source $id: servers.json.fields missing")
            val playUrl = fieldsObj.optJSONObject("playUrl")?.let(::parseValueSpec)
                ?: error("source $id: servers.json.fields.playUrl missing")
            val fieldSkip = fieldsObj.opt("skipIf")?.let(::parseJsonSkipList).orEmpty()
            val arrayPaths = j.stringList("arrayPaths").ifEmpty { listOfNotNull(j.strOrNull("arrayPath")) }
            require(arrayPaths.isNotEmpty()) { "source $id: servers.json.arrayPath missing" }
            JsonServersConfig(
                steps = j.optJSONArray("steps")?.let(::parseSteps).orEmpty().ifEmpty {
                    error("source $id: servers.json.steps missing")
                },
                arrayPaths = arrayPaths,
                fields = JsonServerFields(
                    playUrl = playUrl,
                    provider = fieldsObj.optJSONObject("provider")?.let(::parseValueSpec),
                    language = fieldsObj.optJSONObject("language")?.let(::parseValueSpec),
                    quality = fieldsObj.optJSONObject("quality")?.let(::parseValueSpec),
                    defaultProvider = fieldsObj.optString("defaultProvider", "Hoster"),
                    defaultLanguage = fieldsObj.optString("defaultLanguage", "Deutsch"),
                    skipIf = fieldSkip,
                ),
            )
        }
        val servers = ServersConfig(
            request = if (serversJson == null) {
                parseRequest(serversObj.optJSONObject("request"), defaultUrl = "\${baseUrl}\${pageId}")
            } else {
                RequestConfig(url = baseUrl)
            },
            pageIdMode = serversObj.optString("pageIdMode", "episodeOrMedia"),
            refererMode = serversObj.optString("refererMode", "media"),
            itemSelector = serversObj.strOrNull("itemSelector"),
            itemFields = serversObj.optJSONObject("itemFields")?.let(::parseServerFields),
            rows = serversObj.optJSONObject("rows")?.let { r ->
                ServerRowsConfig(
                    rowSelector = r.strOrNull("rowSelector") ?: error("source $id: servers.rows.rowSelector missing"),
                    language = r.optJSONObject("language")?.let(::parseValueSpec),
                    itemSelector = r.strOrNull("itemSelector")
                        ?: error("source $id: servers.rows.itemSelector missing"),
                    itemFields = r.optJSONObject("itemFields")?.let(::parseServerFields)
                        ?: error("source $id: servers.rows.itemFields missing"),
                )
            },
            dedupeStages = serversObj.optJSONArray("dedupeStages")?.let { arr ->
                (0 until arr.length()).mapNotNull { idx ->
                    val stage = arr.optJSONArray(idx) ?: return@mapNotNull null
                    (0 until stage.length()).mapNotNull { i -> stage.optString(i).takeIf { it.isNotBlank() } }
                }
            } ?: listOf(listOf("playUrl")),
            json = serversJson,
        )

        val resolveObj = o.optJSONObject("resolve") ?: error("source $id: resolve missing")
        val resolve = parseResolve(resolveObj, id)

        val color = o.strOrNull("color")?.let { raw ->
            runCatching { Color.parseColor(raw) }.getOrNull()
        }
        return SourceDefinition(
            id = id,
            name = name,
            version = o.optString("version", "1.0.0"),
            kind = parseKind(o.optString("kind", "anime")),
            baseUrl = baseUrl,
            language = o.strOrNull("language"),
            color = color,
            icon = resolveSourceIcon(o.strOrNull("icon"), repoUrl),
            darkText = o.optBoolean("darkText", true),
            capabilities = o.optJSONObject("capabilities")?.let { c ->
                SourceCapabilities(
                    episodeArt = c.optBoolean("episodeArt", false),
                    shikimoriFallback = c.optBoolean("shikimoriFallback", false),
                    animeSkip = c.optBoolean("animeSkip", false),
                )
            } ?: SourceCapabilities(),
            imagePolicy = parseImagePolicy(o.optJSONObject("imagePolicy")),
            idRules = parseIdRules(o.optJSONObject("idRules")),
            hiddenTextSelectors = o.stringList("hiddenTextSelectors"),
            mediaMap = mediaMap,
            home = home,
            search = search,
            genres = genres,
            genre = genre,
            details = details,
            episodes = episodes,
            jsonEpisodes = jsonEpisodes,
            servers = servers,
            resolve = resolve,
        )
    }

    /**
     * Resolves a source icon against the repository file it was declared in.
     *
     * Relative paths (for example `assets/logo.webp`) are resolved next to the repository
     * JSON URL, so repositories hosted on GitHub or any other server can reference images
     * without hardcoding absolute URLs. `drawable:<name>`, `asset://` paths and absolute
     * http(s) URLs are kept; other schemes are rejected.
     */
    private fun resolveSourceIcon(raw: String?, repoUrl: String): String? {
        val icon = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (icon.startsWith("drawable:")) return icon
        if (icon.startsWith("asset://")) return assetUriToCoilUri(icon)
        if (icon.startsWith("http://", true) || icon.startsWith("https://", true)) {
            return icon.takeIf { isHttpUrl(it) }
        }
        if (icon.contains(':')) return null
        // Bare icon names map to Android drawable resources.
        if (!icon.contains('/') && !icon.contains('.')) {
            return icon.takeIf { it.matches(Regex("[A-Za-z_][A-Za-z0-9_]*")) }
        }
        if (repoUrl.isBlank()) return null
        return runCatching {
            val base = URI(repoUrl)
            val baseScheme = base.scheme?.lowercase()
            if (baseScheme != "http" && baseScheme != "https" && baseScheme != "asset") return@runCatching null
            val resolved = base.resolve(icon.replace(" ", "%20"))
            when (resolved.scheme?.lowercase()) {
                "http", "https" -> resolved.toString().takeIf { isHttpUrl(it) }
                "asset" -> assetUriToCoilUri(resolved.toString())
                else -> null
            }
        }.getOrNull()
    }

    /** Maps an `asset://` URI to Coil's `file:///android_asset/...` URI. */
    private fun assetUriToCoilUri(raw: String): String? {
        val uri = runCatching { URI(raw) }.getOrNull() ?: return null
        val host = uri.host.orEmpty()
        val path = uri.path.orEmpty().trimStart('/')
        val assetPath = when {
            host.isNotEmpty() && path.isNotEmpty() -> "$host/$path"
            host.isNotEmpty() -> host
            else -> path
        }
        if (assetPath.isBlank()) return null
        val segments = assetPath.split('/')
        if (segments.any { it.isEmpty() || it == "." || it == ".." || it.contains('\\') || it.contains('\u0000') }) {
            return null
        }
        return "file:///android_asset/" + segments.joinToString("/")
    }

    private fun parseKind(raw: String): MediaKind = when (raw.lowercase()) {
        "series", "serie" -> MediaKind.SERIES
        "movie", "film", "filme" -> MediaKind.MOVIE
        else -> MediaKind.ANIME
    }

    private fun parseIdRules(o: JSONObject?): Map<String, IdRule> {
        if (o == null) return emptyMap()
        val out = LinkedHashMap<String, IdRule>()
        val keys = o.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            val rule = o.optJSONObject(key) ?: continue
            val ruleValue = when (rule.optString("type", "pathSegment")) {
                "lastSegment" -> IdRule.LastSegment(rule.optString("prefix", ""))
                "fullPath" -> IdRule.FullPath(rule.strOrNull("requirePrefix"))
                else -> IdRule.PathSegment(rule.strOrNull("marker") ?: error("idRule $key marker missing"))
            }
            out[key] = ruleValue
        }
        return out
    }

    private fun parseImagePolicy(o: JSONObject?): ImagePolicyConfig {
        if (o == null) return ImagePolicyConfig.EMPTY
        val regexHints = ArrayList<RegexHint>()
        o.optJSONArray("widthHintsRegex")?.let { arr ->
            for (i in 0 until arr.length()) {
                val h = arr.optJSONObject(i) ?: continue
                val pattern = h.strOrNull("pattern") ?: continue
                regexHints.add(RegexHint(Regex(pattern), h.optInt("group", 1)))
            }
        }
        val containsHints = ArrayList<Pair<String, Int>>()
        o.optJSONObject("widthHintsContains")?.let { obj ->
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                containsHints.add(key to obj.optInt(key, 0))
            }
        }
        val rewrites = ArrayList<ImageRewrite>()
        o.optJSONArray("rewrites")?.let { arr ->
            for (i in 0 until arr.length()) {
                val r = arr.optJSONObject(i) ?: continue
                rewrites.add(
                    ImageRewrite(
                        contains = r.strOrNull("contains"),
                        regex = r.strOrNull("regex")?.let { Regex(it) },
                        replace = r.optString("replace"),
                        groupIndex = r.optInt("group", 1),
                        groupGreaterThan = if (r.has("groupGreaterThan")) r.optInt("groupGreaterThan") else null,
                    )
                )
            }
        }
        return ImagePolicyConfig(regexHints, containsHints, rewrites)
    }

    private fun parseValueSpecs(value: Any?): List<ValueSpec> = when (value) {
        is JSONArray -> (0 until value.length()).mapNotNull { value.optJSONObject(it)?.let(::parseValueSpec) }
        is JSONObject -> listOf(parseValueSpec(value))
        else -> emptyList()
    }

    private fun parseValueSpec(o: JSONObject): ValueSpec {
        val transforms = o.stringList("transforms").ifEmpty { o.stringList("transform") }
        return ValueSpec(
            css = o.stringList("css"),
            attr = o.optString("attr", "text"),
            context = o.optString("context", "self"),
            stripHidden = o.optBoolean("stripHidden", false),
            stripSelectors = o.stringList("stripSelectors"),
            regex = o.strOrNull("regex"),
            regexGroup = o.optInt("group", 0),
            regexIgnoreCase = o.optBoolean("ignoreCase", false),
            fallback = parseValueSpecs(o.opt("fallback")),
            jsonPath = o.strOrNull("jsonPath"),
            rule = o.strOrNull("rule"),
            transforms = transforms,
            constant = if (o.has("constant") && !o.isNull("constant")) o.optString("constant") else null,
            defaultValue = if (o.has("default") && !o.isNull("default")) o.optString("default") else null,
            all = o.optBoolean("all", false),
            distinct = o.optBoolean("distinct", false),
            take = if (o.has("take")) o.optInt("take") else null,
            required = o.optBoolean("required", false),
            previousSibling = o.optJSONObject("previousSibling")?.let(::parsePreviousSibling),
            substringAfter = o.strOrNull("substringAfter"),
            trimChars = o.strOrNull("trimChars"),
            valueMap = parseStringMap(o.optJSONObject("valueMap")),
        )
    }

    private fun parsePreviousSibling(o: JSONObject): PreviousSiblingSpec = PreviousSiblingSpec(
        select = o.strOrNull("select") ?: "h2, h3",
        ownText = o.optBoolean("ownText", false),
        fallbackText = o.optBoolean("fallbackText", true),
        skipContains = o.stringList("skipContains"),
    )

    private fun parseRequest(o: JSONObject?, defaultUrl: String?): RequestConfig {
        val base = o ?: JSONObject()
        val url = base.strOrNull("url") ?: defaultUrl ?: error("request url missing")
        val query = ArrayList<Pair<String, String>>()
        base.optJSONObject("query")?.let { q ->
            val keys = q.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                query.add(key to q.optString(key))
            }
        }
        val headers = ArrayList<Pair<String, String>>()
        base.optJSONObject("headers")?.let { h ->
            val keys = h.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                headers.add(key to h.optString(key))
            }
        }
        return RequestConfig(
            method = base.optString("method", "GET").uppercase(),
            url = url,
            query = query,
            headers = headers,
            referer = base.strOrNull("referer"),
            client = base.optString("client", "source"),
            jsonBody = parseStringPairs(base.optJSONObject("jsonBody")),
        )
    }

    private fun parseImagePick(o: JSONObject): ImagePickConfig {
        val sources = ArrayList<ImageSourceConfig>()
        o.optJSONArray("sources")?.let { arr ->
            for (i in 0 until arr.length()) {
                val s = arr.optJSONObject(i) ?: continue
                sources.add(
                    ImageSourceConfig(
                        context = s.optString("context", "self"),
                        selector = s.strOrNull("selector"),
                    )
                )
            }
        }
        return ImagePickConfig(
            targetWidth = o.optInt("targetWidth", COVER_TARGET_WIDTH),
            sources = sources,
        )
    }

    private fun parseImageRole(o: JSONObject): ImageRoleConfig {
        val sources = ArrayList<ImageSourceConfig>()
        o.optJSONArray("sources")?.let { arr ->
            for (i in 0 until arr.length()) {
                val s = arr.optJSONObject(i) ?: continue
                sources.add(
                    ImageSourceConfig(
                        context = s.optString("context", "self"),
                        selector = s.strOrNull("selector"),
                    )
                )
            }
        }
        return ImageRoleConfig(
            sources = sources,
            posterTargetWidth = o.optInt("posterTargetWidth", COVER_TARGET_WIDTH),
            backdropTargetWidth = o.optInt("backdropTargetWidth", BACKDROP_TARGET_WIDTH),
            posterMarker = o.optString("posterMarker", "/img/poster/"),
        )
    }

    private fun parseMediaMap(o: JSONObject): MediaMapConfig = MediaMapConfig(
        anchorSelector = o.strOrNull("anchorSelector"),
        anchorSelfIfTag = o.optString("anchorSelfIfTag", "a"),
        scopeClosest = o.stringList("scopeClosest"),
        idRule = o.optString("idRule", "media"),
        title = parseValueSpecs(o.opt("title")),
        poster = o.optJSONObject("poster")?.let(::parseImagePick),
        banner = o.optJSONObject("banner")?.let(::parseImagePick),
        imageRole = o.optJSONObject("imageRole")?.let(::parseImageRole),
        fallbackTitleFromId = o.optBoolean("fallbackTitleFromId", true),
        requireTitle = o.optBoolean("requireTitle", false),
        kind = o.optJSONObject("kind")?.let(::parseValueSpec),
    )

    private fun parseJsonMediaMap(o: JSONObject): JsonMediaMapConfig {
        val idSpec = o.optJSONObject("id")?.let(::parseValueSpec)
            ?: error("json map id missing")
        return JsonMediaMapConfig(
            id = idSpec,
            title = parseValueSpecs(o.opt("title")),
            poster = o.optJSONObject("poster")?.let(::parseValueSpec),
            banner = o.optJSONObject("banner")?.let(::parseValueSpec),
            kind = o.optJSONObject("kind")?.let(::parseValueSpec),
        )
    }

    private fun parseRow(o: JSONObject): RowConfig? {
        val container = o.strOrNull("containerSelector") ?: return null
        val titleObj = o.optJSONObject("title") ?: JSONObject()
        val title = RowTitleConfig(
            selectors = titleObj.strOrNull("selectors") ?: titleObj.strOrNull("selector"),
            ownText = titleObj.optBoolean("ownText", false),
            labelSelector = titleObj.strOrNull("labelSelector"),
            labelAttr = titleObj.strOrNull("labelAttr"),
            previousSibling = titleObj.optJSONObject("previousSibling")?.let(::parsePreviousSibling),
            fallback = titleObj.strOrNull("fallback"),
        )
        val queries = ArrayList<ItemQueryConfig>()
        o.optJSONArray("itemQueries")?.let { arr ->
            for (i in 0 until arr.length()) {
                val q = arr.optJSONObject(i) ?: continue
                val selector = q.strOrNull("selector") ?: continue
                queries.add(ItemQueryConfig(q.strOrNull("within"), selector))
            }
        }
        if (queries.isEmpty()) {
            o.strOrNull("itemSelector")?.let { queries.add(ItemQueryConfig(null, it)) }
        }
        return RowConfig(
            containerSelector = container,
            title = title,
            itemQueries = queries,
            request = o.optJSONObject("request")?.let { parseRequest(it, defaultUrl = null) },
            map = o.optJSONObject("mediaMap")?.let(::parseMediaMap),
            enrich = o.optJSONObject("enrichPoster")?.let { e ->
                CollectionEnrichConfig(
                    linkSelector = e.optString("linkSelector", "a[href*=/collections/]"),
                    itemSelector = e.strOrNull("itemSelector") ?: return@let null,
                    posterMarker = e.optString("posterMarker", "/img/poster/"),
                    cacheTtlMs = e.optLong("cacheTtlMs", 30L * 60 * 1000),
                    emptyTtlMs = e.optLong("emptyTtlMs", 2L * 60 * 1000),
                    concurrency = e.optInt("concurrency", 3),
                )
            },
        )
    }

    private fun parsePagination(o: JSONObject?): PaginationConfig? {
        if (o == null) return null
        return PaginationConfig(
            param = o.optString("param", "page"),
            start = o.optInt("start", 1),
            nextSelector = o.optString("nextSelector", "a[rel=next]"),
        )
    }

    private fun parseYearFilter(o: JSONObject?): YearFilterConfig? {
        if (o == null) return null
        val params = o.stringList("params")
        val clientSide = o.optBoolean("clientSide", false)
        if (params.isEmpty() && !clientSide) return null
        return YearFilterConfig(
            params = params,
            clientSide = clientSide,
            detailRegex = o.strOrNull("detailRegex"),
        )
    }

    private fun parseGenreFilter(o: JSONObject?): GenreFilterConfig {
        if (o == null) return GenreFilterConfig()
        return GenreFilterConfig(
            excludeClass = o.stringList("excludeClass"),
            excludeAncestorClass = o.stringList("excludeAncestorClass"),
            idNotIn = o.stringList("idNotIn"),
            idNotContains = o.stringList("idNotContains"),
            idNotBlank = o.optBoolean("idNotBlank", true),
            nameMaxLength = if (o.has("nameMaxLength")) o.optInt("nameMaxLength") else null,
            nameNotContainsIgnoreCase = o.stringList("nameNotContainsIgnoreCase"),
            requireIdPrefix = o.strOrNull("requireIdPrefix"),
        )
    }

    private fun parseSeasons(o: JSONObject): SeasonsConfig = SeasonsConfig(
        selector = o.strOrNull("selector") ?: error("seasons.selector missing"),
        pathRegex = Regex(o.strOrNull("pathRegex") ?: error("seasons.pathRegex missing")),
        numberRegex = o.strOrNull("numberRegex")?.let { Regex(it) },
        movieSuffix = o.optString("movieSuffix", "/filme"),
        movieNumber = o.optInt("movieNumber", 0),
        labelPrefix = o.optString("labelPrefix", "Staffel"),
        moviesLabel = o.optString("moviesLabel", "Filme & Specials"),
        movieLast = o.optBoolean("movieLast", true),
    )

    private fun parseJsonSeasons(o: JSONObject): JsonSeasonsConfig = JsonSeasonsConfig(
        array = o.optJSONObject("array")?.let(::parseValueSpec)
            ?: error("seasons.json.array missing"),
        number = o.optJSONObject("number")?.let(::parseValueSpec)
            ?: error("seasons.json.number missing"),
        label = o.optJSONObject("label")?.let(::parseValueSpec),
        minNumber = o.optInt("minNumber", 1),
        idTemplate = o.optString("idTemplate", "\${media.id}#\${number}"),
        labelPrefix = o.optString("labelPrefix", "Staffel"),
    )

    private fun parseJsonSkipList(value: Any?): List<JsonSkipConfig> = when (value) {
        is JSONArray -> (0 until value.length()).mapNotNull { idx ->
            value.optJSONObject(idx)?.let(::parseJsonSkip)
        }

        is JSONObject -> listOfNotNull(parseJsonSkip(value))
        else -> emptyList()
    }

    private fun parseJsonSkip(o: JSONObject): JsonSkipConfig? {
        val value = o.optJSONObject("value")?.let(::parseValueSpec) ?: return null
        return JsonSkipConfig(
            value = value,
            inValues = o.stringList("in"),
            contains = o.stringList("contains"),
        )
    }

    private fun parseStringMap(o: JSONObject?): Map<String, String> {
        if (o == null) return emptyMap()
        val out = LinkedHashMap<String, String>()
        val keys = o.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            out[key] = o.optString(key)
        }
        return out
    }

    private fun parseSteps(arr: JSONArray): List<RequestStep> =
        (0 until arr.length()).mapNotNull { idx ->
            val s = arr.optJSONObject(idx) ?: return@mapNotNull null
            val req = parseRequest(s.optJSONObject("request"), defaultUrl = null)
            val extract = LinkedHashMap<String, ValueSpec>()
            s.optJSONObject("extract")?.let { ex ->
                val keys = ex.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    ex.optJSONObject(key)?.let { spec -> extract[key] = parseValueSpec(spec) }
                }
            }
            RequestStep(
                request = req,
                whenTemplate = s.strOrNull("when"),
                unlessTemplate = s.strOrNull("unless"),
                embeddedJson = s.optBoolean("embeddedJson", false),
                extract = extract,
            )
        }

    private fun parseJsonEpisodes(o: JSONObject): JsonEpisodesConfig = JsonEpisodesConfig(
        steps = o.optJSONArray("steps")?.let(::parseSteps).orEmpty()
            .ifEmpty { error("episodes.json.steps missing") },
        arrayPath = o.strOrNull("arrayPath") ?: error("episodes.json.arrayPath missing"),
        number = o.optJSONObject("number")?.let(::parseValueSpec)
            ?: error("episodes.json.number missing"),
        title = o.optJSONObject("title")?.let(::parseValueSpec),
        originalTitle = o.optJSONObject("originalTitle")?.let(::parseValueSpec),
        idTemplate = o.optString("idTemplate", "\${season.media}#\${season.number}#\${number}"),
        skipIf = o.opt("skipIf")?.let { v -> parseJsonSkipList(v).firstOrNull() },
        titleFallbackPrefix = o.optString("titleFallbackPrefix", "Episode"),
    )

    private fun parseServerFields(o: JSONObject): ServerItemFields = ServerItemFields(
        playUrl = o.optJSONObject("playUrl")?.let(::parseValueSpec)
            ?: error("servers fields playUrl missing"),
        provider = o.optJSONObject("provider")?.let(::parseValueSpec),
        language = o.optJSONObject("language")?.let(::parseValueSpec),
        quality = o.optJSONObject("quality")?.let { q ->
            QualityConfig(
                selector = q.strOrNull("selector") ?: error("quality selector missing"),
                attr = q.optString("attr", "text"),
                regexes = q.stringList("regexes"),
            )
        },
        defaultProvider = o.optString("defaultProvider", "Hoster"),
        defaultLanguage = o.optString("defaultLanguage", "Deutsch"),
    )

    private fun parseResolve(o: JSONObject, sourceId: String): ResolveConfig {
        return when (val type = o.optString("type", "siteGate")) {
            "tokenExchange" -> TokenExchangeResolveConfig(
                pageUrl = o.optString("pageUrl", "\${baseUrl}\${server.refererPath}"),
                csrfSelector = o.optString("csrfSelector", "meta[name=csrf-token]"),
                csrfAttr = o.optString("csrfAttr", "content"),
                cookieName = o.strOrNull("cookieName") ?: error("$sourceId: cookieName missing"),
                cookieUrl = o.optString("cookieUrl", "\${baseUrl}"),
                cookieDecode = o.optBoolean("cookieDecode", true),
                tokenUrl = o.optString("tokenUrl", "\${baseUrl}n"),
                tokenJsonField = o.optString("tokenJsonField", "x"),
                tokenBodyField = o.optString("tokenBodyField", "p"),
                tokenBodyValue = o.optString("tokenBodyValue", "\${server.playUrl}"),
                tokenHeaders = parseStringPairs(o.optJSONObject("tokenHeaders")),
                openUrl = o.optString("openUrl", "\${baseUrl}n/\${token}"),
                openReferer = o.optString("openReferer", "\${pageUrl}"),
                openClient = o.optString("openClient", "hostNoRedirect"),
                openHeaders = parseStringPairs(o.optJSONObject("openHeaders")),
                locationHeader = o.strOrNull("locationHeader") ?: "Location",
                locationFallbacks = parseValueSpecs(o.opt("locationFallbacks")),
                errorMissingSession = o.optString("errorMissingSession", "Session-Cookie fehlt"),
                errorMissingToken = o.optString("errorMissingToken", "Stream-Token fehlt"),
                errorMissingHoster = o.optString("errorMissingHoster", "Hoster-Adresse fehlt"),
            )

            "hoster" -> {
                val handlers = ArrayList<HostHandlerConfig>()
                o.optJSONArray("hostHandlers")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val h = arr.optJSONObject(i) ?: continue
                        val contains = h.strOrNull("contains") ?: continue
                        val handler = h.strOrNull("handler") ?: continue
                        handlers.add(HostHandlerConfig(contains, handler))
                    }
                }
                HosterResolveConfig(
                    referer = o.strOrNull("referer"),
                    hostHandlers = handlers,
                    webFallbackHosts = o.stringList("webFallbackHosts"),
                    scrollToSelector = o.strOrNull("scrollToSelector")?.takeIf { it.length <= 512 },
                )
            }

            "siteGate" -> {
                val gateObj = o.optJSONObject("gate") ?: error("$sourceId: gate missing")
                val patterns = ArrayList<RedirectPatternConfig>()
                gateObj.optJSONArray("redirectPatterns")?.let { arr ->
                    for (i in 0 until arr.length()) {
                        val p = arr.optJSONObject(i) ?: continue
                        patterns.add(RedirectPatternConfig(p.optString("regex"), p.optInt("group", 1)))
                    }
                }
                val gate = GateConfig(
                    redirectPatterns = patterns,
                    formSelectors = gateObj.stringList("formSelectors"),
                    csrfInputSelector = gateObj.optString("csrfInputSelector", "input[name=_token]"),
                    csrfMetaSelector = gateObj.optString("csrfMetaSelector", "meta[name=csrf-token]"),
                    tokenInputSelector = gateObj.optString("tokenInputSelector", "input[name=t]"),
                    tokenQueryParam = gateObj.optString("tokenQueryParam", "t"),
                    tierSelector = gateObj.optString("tierSelector", "#episode-redirect-gate-root"),
                    tierAttr = gateObj.optString("tierAttr", "data-redirect-gate-tier"),
                    turnstileTier = gateObj.optString("turnstileTier", "turnstile"),
                    turnstileMarkers = gateObj.stringList("turnstileMarkers"),
                    turnstileNoAltchaMarker = gateObj.optString("turnstileNoAltchaMarker", "turnstile-sitekey"),
                    altchaTier = gateObj.optString("altchaTier", "altcha"),
                    altchaMarker = gateObj.optString("altchaMarker", "data-altcha-challenge-url"),
                    altchaUrlSelector = gateObj.optString("altchaUrlSelector", "[data-altcha-challenge-url]"),
                    altchaUrlAttr = gateObj.optString("altchaUrlAttr", "data-altcha-challenge-url"),
                    altchaDefaultUrl = gateObj.optString("altchaDefaultUrl", "\${baseUrl}api/inline/verify-init"),
                    altchaSubmitUrl = gateObj.optString("altchaSubmitUrl", "\${baseUrl}r"),
                    failureMessage = gateObj.optString("failureMessage", "\${provider}: Verifizierung fehlgeschlagen"),
                )
                SiteGateResolveConfig(
                    cloudflareMarkers = o.stringList("cloudflareMarkers"),
                    gate = gate,
                )
            }

            else -> error("$sourceId: unknown resolve type $type")
        }
    }

    private fun parseStringPairs(o: JSONObject?): List<Pair<String, String>> {
        if (o == null) return emptyList()
        val out = ArrayList<Pair<String, String>>()
        val keys = o.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            out.add(key to o.optString(key))
        }
        return out
    }
}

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
