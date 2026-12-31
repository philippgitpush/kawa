package com.philippgitpush.kawa.data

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
