package com.philippgitpush.kawa.data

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
