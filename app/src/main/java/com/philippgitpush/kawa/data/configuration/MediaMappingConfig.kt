package com.philippgitpush.kawa.data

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

data class JsonMediaMapConfig(
    val id: ValueSpec,
    val title: List<ValueSpec>,
    val poster: ValueSpec? = null,
    val banner: ValueSpec? = null,
    val kind: ValueSpec? = null,
)
