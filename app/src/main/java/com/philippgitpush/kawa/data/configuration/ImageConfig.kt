package com.philippgitpush.kawa.data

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
