package com.philippgitpush.kawa.data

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
