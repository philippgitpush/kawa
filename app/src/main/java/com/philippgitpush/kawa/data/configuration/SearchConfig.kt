package com.philippgitpush.kawa.data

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
