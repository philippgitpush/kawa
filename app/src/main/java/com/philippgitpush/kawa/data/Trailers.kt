package com.philippgitpush.kawa.data

/** Normalizes trailer references (raw YouTube IDs or URLs) to a watch URL. */
object Trailers {
    private val ID_PATTERN = Regex("^[A-Za-z0-9_-]{11}$")
    private val URL_PATTERN = Regex(
        "(?:youtube(?:-nocookie)?\\.com/(?:watch\\?[^#]*?v=|embed/|shorts/|v/)|youtu\\.be/)([A-Za-z0-9_-]{11})",
        RegexOption.IGNORE_CASE,
    )

    fun youtubeUrl(raw: String?): String? {
        val id = youtubeId(raw) ?: return null
        return "https://www.youtube.com/watch?v=$id"
    }

    fun youtubeId(raw: String?): String? {
        val value = raw?.trim()?.replace("&amp;", "&").orEmpty()
        if (value.isEmpty()) return null
        if (ID_PATTERN.matches(value)) return value
        return URL_PATTERN.find(value)?.groupValues?.getOrNull(1)
    }
}
