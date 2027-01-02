package com.philippgitpush.kawa.data

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.text.SimpleDateFormat
import java.util.Locale
import okhttp3.OkHttpClient
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URLDecoder
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

private val PLACEHOLDER_REGEX = Regex("\\$\\{([^{}]+)\\}")
private const val MAX_JSON_CHARS = 4_000_000
private const val MAX_EMBEDDED_OBJECTS = 4_000

internal fun parseReleaseTime(raw: String): Long? {
    for (pattern in listOf("yyyy-MM-dd'T'HH:mm:ssXXX", "yyyy-MM-dd'T'HH:mm:ss.SSSXXX")) {
        val format = SimpleDateFormat(pattern, Locale.US).apply { isLenient = false }
        val position = java.text.ParsePosition(0)
        format.parse(raw, position)?.let { if (position.index == raw.length) return it.time }
    }
    return null
}

private fun parseWholeInt(raw: String?): Int? {
    val value = raw?.trim() ?: return null
    return value.toIntOrNull() ?: value.toDoubleOrNull()
        ?.takeIf { it % 1.0 == 0.0 && it >= Int.MIN_VALUE && it <= Int.MAX_VALUE }
        ?.toInt()
}

private fun jsonRootPath(path: String): Boolean =
    path.trim().let { it.isEmpty() || it == "$" || it == "*" }

/**
 * Generic, data-driven [Source] implementation. Site-specific metadata, selectors, URL templates,
 * regexes, and resolver steps come from a [SourceDefinition] loaded out of a source repository
 * JSON file. Only generic scraping and transport primitives live in the app.
 */
class ConfigurableSource(val def: SourceDefinition) : Source {
    override val id: String = def.id
    override val displayName: String = def.name
    override val defaultKind: MediaKind = def.kind
    override val baseUrl: String = def.baseUrl
    override val version: String = def.version
    override val requiredUpdate = def.minAppVersion?.takeIf {
        AppUpdater.isNewerVersion(it, com.philippgitpush.kawa.BuildConfig.VERSION_NAME)
    }
    override val language: String? = def.language
    override val colorInt: Int? = def.color
    override val icon: String? = def.icon
    override val darkText: Boolean = def.darkText
    override val capabilities: SourceCapabilities = def.capabilities
    override val imagePolicy: ImagePolicyConfig = def.imagePolicy
    override val supportsSearchYearFilter: Boolean = def.search.yearFilter != null
    override val supportsGenreYearFilter: Boolean = def.genre.yearFilter != null

    private val posterFetchPermits = Semaphore(3)
    private val clientYearFetchPermits = Semaphore(6)
    private val clientYearCache = ConcurrentHashMap<String, Int>()
    private val collectionPosterCache = ConcurrentHashMap<String, Pair<Long, Map<String, String>>>()
    private val collectionPosterLocks = ConcurrentHashMap<String, Mutex>()

    private data class EvalContext(
        val doc: Document? = null,
        val element: Element? = null,
        val anchor: Element? = null,
        val scope: Element? = null,
        val json: Any? = null,
        val embedded: List<JSONObject>? = null,
        val html: String? = null,
    )

    private fun siteUrl(path: String): String =
        absoluteUrl(baseUrl, path) ?: (baseUrl.trimEnd('/') + "/" + path.trimStart('/'))

    private fun providerName(raw: String?): String {
        val value = raw?.trim().orEmpty()
        return if (value.isEmpty() || value.equals("Hoster", ignoreCase = true)) displayName else value
    }

    // ------------------------------------------------------------------ IDs & templates

    private fun extractId(raw: String, ruleName: String): String? {
        val rule = def.idRules[ruleName] ?: return null
        return when (rule) {
            is IdRule.PathSegment -> {
                val path = hrefPath(raw) ?: return null
                val marker = rule.marker
                var idx =
                    if (path.startsWith(marker)) 0 else path.indexOf("/$marker").let { if (it < 0) -1 else it + 1 }
                if (idx < 0) return null
                var rest = path.substring(idx + marker.length)
                while (rest.startsWith("/")) rest = rest.substring(1)
                if (rest.isEmpty()) return null
                val end = rest.indexOf('/')
                val slug = if (end < 0) rest else rest.substring(0, end)
                if (slug.isEmpty()) return null
                marker + slug
            }

            is IdRule.LastSegment -> {
                val path = hrefPath(raw) ?: return null
                val slug = path.substringAfterLast('/')
                if (slug.isBlank()) return null
                rule.prefix + slug
            }

            is IdRule.FullPath -> {
                val path = hrefPath(raw) ?: return null
                if (rule.requirePrefix != null && !path.startsWith(rule.requirePrefix)) return null
                path.takeIf { it.isNotBlank() }
            }

            is IdRule.RegexRule -> {
                val path = hrefPath(raw) ?: return null
                if (!rule.pattern.containsMatchIn(path)) return null
                rule.pattern.replace(path, rule.replace).trim('/').takeIf { it.isNotBlank() }
            }
        }
    }

    private fun render(template: String?, vars: Map<String, String?>): String? {
        val raw = template ?: return null
        return PLACEHOLDER_REGEX.replace(raw) { match ->
            val key = match.groupValues[1]
            if (vars.containsKey(key)) vars[key].orEmpty() else match.value
        }
    }

    private fun baseVars(
        query: String? = null,
        media: MediaSummary? = null,
        seasonId: String? = null,
        genreId: String? = null,
        episodeId: String? = null,
        pageId: String? = null,
        server: StreamServer? = null,
    ): MutableMap<String, String?> {
        val vars = LinkedHashMap<String, String?>()
        vars["baseUrl"] = baseUrl
        vars["origin"] = originOf(baseUrl)
        vars["baseHostLabel"] = runCatching {
            val host = java.net.URI(baseUrl).host?.lowercase().orEmpty().removePrefix("www.")
            host.substringBefore('.').ifBlank { host }
        }.getOrDefault("")
        if (query != null) {
            vars["query"] = query
            vars["queryEncoded"] = java.net.URLEncoder.encode(query, "UTF-8").replace("+", "%20")
        }
        if (seasonId != null) vars["seasonId"] = seasonId
        if (genreId != null) vars["genreId"] = genreId
        if (episodeId != null) vars["episodeId"] = episodeId
        if (pageId != null) vars["pageId"] = pageId
        val seasonParts = seasonId?.split('#') ?: emptyList()
        vars["season.media"] = seasonParts.getOrNull(0).orEmpty()
        vars["season.number"] = seasonParts.getOrNull(1).orEmpty()
        val episodeParts = episodeId?.split('#') ?: emptyList()
        vars["episode.media"] = episodeParts.getOrNull(0).orEmpty()
        vars["episode.season"] = episodeParts.getOrNull(1).orEmpty()
        vars["episode.number"] = episodeParts.getOrNull(2).orEmpty()
        vars["episode.sourceId"] = episodeParts.drop(3).joinToString("#")
        if (media != null) {
            vars["media.id"] = media.id
            vars["media.title"] = media.title
            vars["media.poster"] = media.poster
            vars["media.banner"] = media.banner
            vars["media.kind"] = media.kind.name.lowercase()
        }
        if (server != null) {
            vars["server.provider"] = server.provider
            vars["server.playUrl"] = server.playUrl
            vars["server.refererPath"] = server.refererPath
            vars["server.language"] = server.language
            vars["server.quality"] = server.quality
        }
        return vars
    }

    private fun clientFor(name: String): OkHttpClient = when (name) {
        "host" -> Net.hostClient
        "hostNoRedirect" -> Net.hostNoRedirectClient
        "noRedirect" -> Net.noRedirectClient
        else -> Net.client
    }

    /** The configured selector may not exist in the mobile layout. */
    private val usesDesktopLayout: Boolean
        get() = (def.resolve as? HosterResolveConfig)?.scrollToSelector?.isNotBlank() == true

    private fun withSourceUa(headers: Map<String, String>): Map<String, String> {
        if (!usesDesktopLayout) return headers
        if (headers.keys.any { it.equals("User-Agent", ignoreCase = true) }) return headers
        val out = LinkedHashMap(headers)
        out["User-Agent"] = Net.DESKTOP_UA
        return out
    }

    private fun requestUrl(
        req: RequestConfig,
        vars: Map<String, String?>,
        extraQuery: List<Pair<String, String>> = emptyList(),
    ): String {
        val rawUrl = render(req.url, vars).orEmpty().trim()
        val query = req.query.map { (k, v) -> k to render(v, vars).orEmpty() } + extraQuery
        val url = if (query.isEmpty()) rawUrl else Net.withQuery(rawUrl, query.toMap())
        if (!isHttpUrl(url)) throw SourceException(t("stream.invalid_address"))
        return url
    }

    private fun requestHeaders(req: RequestConfig, vars: Map<String, String?>): Map<String, String> {
        val headers = LinkedHashMap<String, String>()
        for ((rawName, rawValue) in req.headers) {
            val name = sanitizeHeaderName(rawName) ?: continue
            headers[name] = sanitizeHeaderValue(render(rawValue, vars).orEmpty())
        }
        return withSourceUa(headers)
    }

    private suspend fun fetchRequest(
        req: RequestConfig,
        vars: Map<String, String?>,
        extraQuery: List<Pair<String, String>> = emptyList(),
    ): Fetched {
        return Net.fetch(
            requestUrl(req, vars, extraQuery),
            referer = render(req.referer, vars),
            headers = requestHeaders(req, vars),
            httpClient = clientFor(req.client),
        )
    }

    private fun buildPageQuery(
        pagination: PaginationConfig?,
        yearFilter: YearFilterConfig?,
        page: Int,
        year: Int?,
    ): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        if (pagination != null && page > pagination.start) {
            out.add(pagination.param to page.toString())
        }
        if (yearFilter != null && year != null && !yearFilter.clientSide) {
            for (param in yearFilter.params) out.add(param to year.toString())
        }
        return out
    }

    private fun hasNextPage(doc: Document, pagination: PaginationConfig?): Boolean {
        if (pagination == null || pagination.nextSelector.isBlank()) return false
        return runCatching { doc.selectFirst(pagination.nextSelector) != null }.getOrDefault(false)
    }

    // ------------------------------------------------------------------ extraction

    private fun resolveElement(context: String, ctx: EvalContext): Element? {
        return when {
            context == "self" || context == "element" -> ctx.element
            context == "anchor" -> ctx.anchor ?: ctx.element
            context == "scope" -> ctx.scope ?: ctx.element
            context == "parent" -> ctx.element?.parent() ?: ctx.anchor?.parent()
            context == "doc" || context == "document" -> ctx.doc
            context.startsWith("closest:") -> {
                val selector = context.removePrefix("closest:")
                val start = ctx.anchor ?: ctx.element ?: return null
                var p = start.parent()
                while (p != null) {
                    if (matchesSimpleSelector(p, selector)) return p
                    p = p.parent()
                }
                null
            }

            else -> ctx.element
        }
    }

    private fun matchesSimpleSelector(el: Element, selector: String): Boolean {
        val s = selector.trim()
        if (s.startsWith(".")) return el.hasClass(s.substring(1))
        val dot = s.indexOf('.')
        if (dot >= 0) {
            val tag = s.substring(0, dot)
            val classes = s.substring(dot + 1).split('.').filter { it.isNotBlank() }
            if (tag.isNotEmpty() && !el.tagName().equals(tag, ignoreCase = true)) return false
            return classes.all { el.hasClass(it) }
        }
        return el.tagName().equals(s, ignoreCase = true)
    }

    private fun findClosestAncestor(el: Element, selectors: List<String>): Element? {
        var p = el.parent()
        while (p != null) {
            if (selectors.any { matchesSimpleSelector(p, it) }) return p
            p = p.parent()
        }
        return null
    }

    private fun extractText(node: Element, spec: ValueSpec): String {
        val selectors = buildList {
            if (spec.stripHidden) addAll(def.hiddenTextSelectors)
            addAll(spec.stripSelectors)
        }
        if (selectors.isEmpty()) return node.text()
        val copy = node.clone()
        for (sel in selectors) runCatching { copy.select(sel).remove() }
        return copy.text()
    }

    private fun applyTransform(value: String, name: String): String? = when (name) {
        "int" -> value.trim().toIntOrNull()?.toString()
        "afterLastSlash" -> value.substringAfterLast('/')
        "slugToSpaces" -> value.replace('-', ' ')
        "capitalizeFirst" -> value.replaceFirstChar { it.uppercase() }
        "replaceCommaDot" -> value.replace(',', '.')
        "urlDecode" -> runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)
        "lower" -> value.lowercase()
        "upper" -> value.uppercase()
        "trim" -> value.trim()
        else -> value
    }

    private fun finishSpec(spec: ValueSpec, rawInput: String?): String? {
        var raw = rawInput ?: return null
        if (spec.substringAfter != null) {
            raw = raw.substringAfter(spec.substringAfter, "")
        }
        if (spec.trimChars != null && spec.trimChars.isNotEmpty()) {
            raw = raw.trim(*spec.trimChars.toCharArray())
        }
        if (spec.regex != null) {
            val opts = if (spec.regexIgnoreCase) setOf(RegexOption.IGNORE_CASE) else emptySet()
            val match = runCatching { Regex(spec.regex, opts).find(raw) }.getOrNull() ?: return null
            raw = if (spec.regexGroup == 0) match.value else match.groupValues.getOrNull(spec.regexGroup) ?: return null
        }
        var value = cleanText(raw) ?: return null
        if (spec.rule != null) {
            value = extractId(value, spec.rule) ?: return null
        }
        var transformed: String? = value
        for (t in spec.transforms) {
            transformed = applyTransform(transformed ?: return null, t) ?: return null
        }
        if (spec.valueMap.isNotEmpty() && transformed != null) {
            val mapped = spec.valueMap[transformed]
                ?: spec.valueMap[transformed.trim()]
                ?: spec.valueMap[transformed.lowercase()]
            if (mapped != null) transformed = mapped
        }
        return transformed?.takeIf { it.isNotBlank() }
    }

    private fun jsonPathAny(obj: Any?, path: String): Any? {
        var current: Any? = obj
        val normalized = path.trim().removePrefix("$").removePrefix(".")
        if (normalized.isEmpty()) return current
        for (part in normalized.split('.')) {
            if (part.isEmpty()) continue
            current = when (val c = current) {
                is JSONObject -> when (part) {
                    "*", "[]" -> org.json.JSONArray().also { values ->
                        val keys = c.keys()
                        while (keys.hasNext()) values.put(c.opt(keys.next()))
                    }

                    else -> if (!c.has(part) || c.isNull(part)) return null else c.opt(part)
                }

                is org.json.JSONArray -> when (part) {
                    "*", "[]" -> c
                    else -> {
                        val idx = part.toIntOrNull() ?: return null
                        if (idx < 0 || idx >= c.length()) return null
                        c.opt(idx)
                    }
                }

                else -> return null
            }
        }
        return current
    }

    private fun jsonPathList(root: Any?, path: String): List<Any?> {
        var currents: List<Any?> = listOf(root)
        val normalized = path.trim().removePrefix("$").removePrefix(".")
        val parts = normalized.split('.').filter { it.isNotEmpty() }
        for (part in parts) {
            val next = ArrayList<Any?>()
            for (cur in currents) {
                when {
                    part == "*" || part == "[]" -> when (cur) {
                        is org.json.JSONArray -> for (i in 0 until cur.length()) next.add(cur.opt(i))
                        is JSONObject -> {
                            val keys = cur.keys()
                            while (keys.hasNext()) next.add(cur.opt(keys.next()))
                        }
                    }

                    cur is JSONObject -> {
                        if (cur.has(part) && !cur.isNull(part)) next.add(cur.opt(part))
                    }

                    cur is org.json.JSONArray -> {
                        val idx = part.toIntOrNull()
                        if (idx != null && idx >= 0 && idx < cur.length()) next.add(cur.opt(idx))
                    }
                }
            }
            currents = next
        }
        return currents.flatMap { v ->
            if (v is org.json.JSONArray) (0 until v.length()).map { v.opt(it) } else listOf(v)
        }
    }

    private fun jsonScalar(value: Any?): String? = when (value) {
        is String -> value
        is Number, is Boolean -> value.toString()
        else -> null
    }

    private fun jsonSpecValue(spec: ValueSpec, ctx: EvalContext): String? {
        val path = spec.jsonPath ?: return null
        val roots = ArrayList<Any?>()
        ctx.json?.let { roots.add(it) }
        ctx.embedded?.let { roots.addAll(it) }
        for (root in roots) {
            val raw = jsonScalar(jsonPathAny(root, path))
            if (raw != null) return raw
        }
        return null
    }

    private fun jsonPathObjects(spec: ValueSpec, ctx: EvalContext): List<JSONObject> {
        val path = spec.jsonPath ?: return emptyList()
        val roots = ArrayList<Any?>()
        ctx.json?.let { roots.add(it) }
        ctx.embedded?.let { roots.addAll(it) }
        for (root in roots) {
            val value = jsonPathAny(root, path) ?: continue
            val list = if (value is org.json.JSONArray) {
                (0 until value.length()).mapNotNull { value.optJSONObject(it) }
            } else {
                listOfNotNull(value as? JSONObject)
            }
            if (list.isNotEmpty()) return list
        }
        return emptyList()
    }

    private fun jsonArrayAt(root: Any, path: String?): org.json.JSONArray? =
        if (root is org.json.JSONArray && jsonRootPath(path.orEmpty())) root
        else path?.let { jsonPathAny(root, it) as? org.json.JSONArray }

    private fun jsonObjectsAt(root: Any?, paths: List<String>): List<JSONObject> {
        if (root == null) return emptyList()
        for (path in paths) {
            val value = if (jsonRootPath(path)) root else jsonPathAny(root, path) ?: continue
            when (value) {
                is JSONObject -> return listOf(value)
                is org.json.JSONArray -> return (0 until value.length()).mapNotNull { value.optJSONObject(it) }
            }
        }
        return emptyList()
    }

    private fun selectFirst(base: Element?, css: List<String>): Element? {
        if (base == null) return null
        for (selector in css) {
            val node = runCatching { base.selectFirst(selector) }.getOrNull()
            if (node != null) return node
        }
        return null
    }

    private fun previousSiblingValue(spec: ValueSpec, ctx: EvalContext): String? {
        val prev = spec.previousSibling ?: return null
        val start = ctx.element ?: ctx.anchor ?: return null
        var sibling = start.previousElementSibling()
        while (sibling != null) {
            val node = runCatching { sibling.selectFirst(prev.select) }.getOrNull()
            var text = if (node != null) {
                if (prev.ownText) cleanText(node.ownText()) else cleanText(node.text())
            } else {
                null
            }
            if (text == null && prev.fallbackText) text = cleanText(sibling.text())
            if (!text.isNullOrBlank() && prev.skipContains.none { text.contains(it, ignoreCase = true) }) {
                return text
            }
            sibling = sibling.previousElementSibling()
        }
        return null
    }

    private fun evalSpec(spec: ValueSpec, ctx: EvalContext): String? {
        if (spec.constant != null) {
            val finished = finishSpec(spec, spec.constant)
            if (!finished.isNullOrBlank()) return finished
            return spec.defaultValue
        }
        val raw: String? = when {
            spec.jsonPath != null && (ctx.json != null || ctx.embedded != null) -> jsonSpecValue(spec, ctx)
            spec.previousSibling != null -> previousSiblingValue(spec, ctx)
            spec.context == "html" && ctx.html != null -> ctx.html
            else -> {
                val base = resolveElement(spec.context, ctx)
                val node = if (spec.css.isEmpty()) base else selectFirst(base, spec.css)
                when {
                    node == null -> null
                    spec.attr == "text" -> extractText(node, spec)
                    spec.attr == "ownText" -> node.ownText()
                    else -> node.attr(spec.attr)
                }
            }
        }
        val finished = finishSpec(spec, raw)
        if (!finished.isNullOrBlank()) return finished
        for (fallback in spec.fallback) {
            val value = evalSpec(fallback, ctx)
            if (!value.isNullOrBlank()) return value
        }
        return spec.defaultValue
    }

    private fun evalSpecs(specs: List<ValueSpec>, ctx: EvalContext): String? {
        for (spec in specs) {
            val value = evalSpec(spec, ctx)
            if (!value.isNullOrBlank()) return value
        }
        return null
    }

    private fun evalListSpec(spec: ValueSpec, ctx: EvalContext): List<String> {
        if (spec.constant != null) return listOfNotNull(finishSpec(spec, spec.constant))
        if (spec.jsonPath != null && (ctx.json != null || ctx.embedded != null)) {
            val roots = ArrayList<Any?>()
            ctx.json?.let { roots.add(it) }
            ctx.embedded?.let { roots.addAll(it) }
            val values = ArrayList<String>()
            for (root in roots) {
                val rawValues = jsonPathList(root, spec.jsonPath)
                for (raw in rawValues) {
                    val scalar = jsonScalar(raw) ?: continue
                    val finished = finishSpec(
                        spec.copy(
                            jsonPath = null,
                            constant = null,
                            defaultValue = null,
                            fallback = emptyList()
                        ), scalar
                    )
                    if (!finished.isNullOrBlank()) values.add(finished)
                }
                if (values.isNotEmpty()) break
            }
            val deduped = if (spec.distinct) values.distinct() else values
            return spec.take?.let { deduped.take(it) } ?: deduped
        }
        val base = resolveElement(spec.context, ctx) ?: return emptyList()
        val nodes = if (spec.css.isEmpty()) {
            listOf(base)
        } else {
            spec.css.flatMap { selector -> runCatching { base.select(selector).toList() }.getOrDefault(emptyList()) }
        }
        val values = nodes.mapNotNull { node ->
            val raw = when {
                spec.attr == "text" -> extractText(node, spec)
                spec.attr == "ownText" -> node.ownText()
                else -> node.attr(spec.attr)
            }
            finishSpec(spec.copy(constant = null, defaultValue = null, fallback = emptyList()), raw)
        }
        val deduped = if (spec.distinct) values.distinct() else values
        return spec.take?.let { deduped.take(it) } ?: deduped
    }

    // ------------------------------------------------------------------ media mapping

    private fun pickImage(pick: ImagePickConfig, ctx: EvalContext): String? {
        for (src in pick.sources) {
            val base = resolveElement(src.context, ctx) ?: continue
            val node = if (src.selector != null) selectFirst(base, listOf(src.selector)) else base
            val url = imageUrl(baseUrl, node, pick.targetWidth, imagePolicy)
            if (url != null) return url
        }
        return null
    }

    private fun pickImageSources(
        sources: List<ImageSourceConfig>,
        targetWidth: Int,
        ctx: EvalContext,
    ): String? {
        for (src in sources) {
            val base = resolveElement(src.context, ctx) ?: continue
            val node = if (src.selector != null) selectFirst(base, listOf(src.selector)) else base
            val url = imageUrl(baseUrl, node, targetWidth, imagePolicy)
            if (url != null) return url
        }
        return null
    }

    private fun parseMedia(el: Element, map: MediaMapConfig, doc: Document?): MediaSummary? {
        val anchor = if (el.tagName().equals(map.anchorSelfIfTag, ignoreCase = true)) {
            el
        } else {
            map.anchorSelector?.let { runCatching { el.selectFirst(it) }.getOrNull() } ?: return null
        }
        val mediaId = extractId(anchor.attr("href"), map.idRule) ?: return null
        val scope = if (map.scopeClosest.isNotEmpty()) {
            findClosestAncestor(anchor, map.scopeClosest) ?: anchor
        } else {
            el
        }
        val ctx = EvalContext(doc = doc, element = el, anchor = anchor, scope = scope)
        val title = evalSpecs(map.title, ctx)
            ?: if (map.fallbackTitleFromId) {
                cleanText(mediaId.substringAfterLast('/').replace('-', ' '))
            } else {
                null
            }
        if (title.isNullOrBlank()) {
            if (map.requireTitle) return null
            return null
        }
        var poster: String? = null
        var banner: String? = null
        val role = map.imageRole
        if (role != null) {
            val first = pickImageSources(role.sources, role.posterTargetWidth, ctx)
            val image = if (first != null && !first.contains(role.posterMarker)) {
                pickImageSources(role.sources, role.backdropTargetWidth, ctx) ?: first
            } else {
                first
            }
            val isPoster = image?.contains(role.posterMarker) == true
            poster = if (isPoster) image else null
            banner = if (isPoster) null else image
        } else {
            map.poster?.let { poster = pickImage(it, ctx) }
            map.banner?.let { banner = pickImage(it, ctx) }
        }
        val kindRaw = map.kind?.let { evalSpec(it, ctx) }
        val kind = kindRaw?.let(::parseMediaKind) ?: defaultKind
        return MediaSummary(
            sourceId = id,
            kind = kind,
            id = mediaId,
            title = title,
            poster = poster,
            banner = banner,
        )
    }

    private fun parseMediaKind(raw: String): MediaKind? = when (raw.trim().lowercase()) {
        "series", "serie", "tv", "show" -> MediaKind.SERIES
        "movie", "film", "filme" -> MediaKind.MOVIE
        "anime" -> MediaKind.ANIME
        else -> null
    }

    private fun normalizeJsonImage(raw: String?): String? {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty()) return null
        val absolute = absoluteUrl(baseUrl, value) ?: value
        return imagePolicy.upgrade(absolute)
    }

    private fun parseJsonMedia(o: JSONObject, map: JsonMediaMapConfig): MediaSummary? {
        val ctx = EvalContext(json = o)
        val mediaId = evalSpec(map.id, ctx) ?: return null
        val title = evalSpecs(map.title, ctx)
            ?: cleanText(mediaId.substringAfterLast('/'))
            ?: mediaId.substringAfterLast('/')
        val poster = map.poster?.let { evalSpec(it, ctx) }?.let(::normalizeJsonImage)
        val banner = map.banner?.let { evalSpec(it, ctx) }?.let(::normalizeJsonImage)
        val kind = map.kind?.let { evalSpec(it, ctx) }?.let(::parseMediaKind) ?: defaultKind
        return MediaSummary(id, kind, mediaId, title, poster, banner)
    }

    private fun findJsonValueEnd(text: String, start: Int): Int? {
        val stack = java.util.ArrayDeque<Char>()
        var inString = false
        var escaped = false
        for (i in start until text.length) {
            if (i - start > MAX_JSON_CHARS) return null
            val c = text[i]
            if (inString) {
                when {
                    escaped -> escaped = false
                    c == '\\' -> escaped = true
                    c == '"' -> inString = false
                }
            } else {
                when (c) {
                    '"' -> inString = true
                    '{', '[' -> stack.addLast(c)
                    '}' -> {
                        if (stack.pollLast() != '{') return null
                        if (stack.isEmpty()) return i
                    }

                    ']' -> {
                        if (stack.pollLast() != '[') return null
                        if (stack.isEmpty()) return i
                    }
                }
            }
        }
        return null
    }

    private fun parseJsonValue(raw: String): Any? {
        val value = raw.trim()
        if (value.length > MAX_JSON_CHARS) return null
        return when (value.firstOrNull()) {
            '{' -> runCatching { JSONObject(value) }.getOrNull()
            '[' -> runCatching { org.json.JSONArray(value) }.getOrNull()
            else -> null
        }
    }

    private fun extractJsonAfterRegex(text: String, pattern: String): Any? {
        val regex = runCatching { Regex(pattern, RegexOption.DOT_MATCHES_ALL) }.getOrNull() ?: return null
        val match = regex.find(text) ?: return null
        val groupStart = if (match.groupValues.size > 1 && match.groupValues[1].isNotEmpty()) {
            match.groups[1]?.range?.first
        } else null
        val searchFrom = groupStart ?: (match.range.last + 1)
        val start = text.indexOfAny(charArrayOf('{', '['), searchFrom)
        if (start < 0) return null
        val end = findJsonValueEnd(text, start) ?: return null
        return parseJsonValue(text.substring(start, end + 1))
    }

    private fun parseJsonRoot(body: String, jsonStartRegex: String?): Any? {
        parseJsonValue(body)?.let { return it }
        if (jsonStartRegex != null) return extractJsonAfterRegex(body, jsonStartRegex)
        return null
    }

    private fun parseEmbeddedJson(html: String): List<JSONObject> {
        if (html.isBlank() || !html.contains("self.__next_f")) return emptyList()
        val out = ArrayList<JSONObject>()
        val scriptRegex = Regex("self\\.__next_f\\.push\\((\\[.*\\])\\)", RegexOption.DOT_MATCHES_ALL)
        fun visit(value: Any?, depth: Int) {
            if (depth > 60 || out.size >= MAX_EMBEDDED_OBJECTS) return
            when (value) {
                is JSONObject -> {
                    out.add(value)
                    val keys = value.keys()
                    while (keys.hasNext()) visit(value.opt(keys.next()), depth + 1)
                }

                is org.json.JSONArray -> {
                    for (i in 0 until value.length()) visit(value.opt(i), depth + 1)
                }
            }
        }
        for (script in Jsoup.parse(html).select("script")) {
            val data = script.data()
            val match = scriptRegex.find(data) ?: continue
            val flight = runCatching {
                org.json.JSONArray(match.groupValues[1]).optString(1)
            }.getOrNull() ?: continue
            if (flight.length > MAX_JSON_CHARS) continue
            for (line in flight.lineSequence()) {
                if (out.size >= MAX_EMBEDDED_OBJECTS) break
                val value = line.substringAfter(':', "").trim()
                if (value.startsWith("{")) {
                    runCatching { visit(JSONObject(value), 0) }
                } else if (value.startsWith("[")) {
                    runCatching { visit(org.json.JSONArray(value), 0) }
                }
            }
        }
        return out
    }

    // ------------------------------------------------------------------ home

    private fun rowTitle(container: Element, cfg: RowTitleConfig): String? {
        val heading = cfg.selectors?.let { runCatching { container.selectFirst(it) }.getOrNull() }
        if (heading != null) {
            val text = cleanText(if (cfg.ownText) heading.ownText() else heading.text())
            if (!text.isNullOrBlank()) return text
            if (cfg.labelSelector != null) {
                val label = cleanText(
                    runCatching { heading.selectFirst(cfg.labelSelector) }.getOrNull()
                        ?.attr(cfg.labelAttr ?: "aria-label")
                )
                if (!label.isNullOrBlank()) return label
            }
        }
        cfg.previousSibling?.let { prev ->
            val text = previousSiblingValue(ValueSpec(previousSibling = prev), EvalContext(element = container))
            if (!text.isNullOrBlank()) return text
        }
        return cleanText(cfg.fallback)
    }

    private fun cachedCollectionPosters(url: String, cfg: CollectionEnrichConfig): Map<String, String>? {
        val cached = collectionPosterCache[url] ?: return null
        val ttl = if (cached.second.isEmpty()) cfg.emptyTtlMs else cfg.cacheTtlMs
        return if (System.currentTimeMillis() - cached.first <= ttl) cached.second else null
    }

    private suspend fun fetchCollectionPosters(
        url: String,
        cfg: CollectionEnrichConfig,
        map: MediaMapConfig,
    ): Map<String, String> {
        return runCatching {
            val doc = Net.fetch(url, headers = withSourceUa(emptyMap())).doc
            val out = HashMap<String, String>()
            for (card in doc.select(cfg.itemSelector)) {
                val summary = parseMedia(card, map, doc) ?: continue
                val poster = summary.poster ?: continue
                if (poster.contains(cfg.posterMarker)) out[summary.id] = poster
            }
            out
        }.getOrDefault(emptyMap())
    }

    private suspend fun enrichMetadataPosters(items: List<MediaSummary>): List<MediaSummary> = coroutineScope {
        val permits = Semaphore(6)
        items.map { item ->
            async {
                val poster = permits.withPermit {
                    runCatchingSafe {
                        MediaInfo.lookup(item.title, item.kind, item.kind == MediaKind.MOVIE, def.id)?.poster
                    }.getOrNull()
                }
                if (poster.isNullOrBlank()) item else item.copy(poster = poster)
            }
        }.awaitAll()
    }

    private suspend fun enrichPosters(
        items: List<MediaSummary>,
        container: Element,
        cfg: CollectionEnrichConfig,
        map: MediaMapConfig,
    ): List<MediaSummary> {
        if (items.none { it.poster == null }) return items
        val link = runCatching { container.selectFirst(cfg.linkSelector) }.getOrNull()?.attr("href")
        val collectionUrl = absoluteUrl(baseUrl, link) ?: return items
        val posters = cachedCollectionPosters(collectionUrl, cfg) ?: run {
            val fresh = Mutex()
            val lock = collectionPosterLocks.putIfAbsent(collectionUrl, fresh) ?: fresh
            lock.withLock {
                cachedCollectionPosters(collectionUrl, cfg) ?: posterFetchPermits.withPermit {
                    val fetched = fetchCollectionPosters(collectionUrl, cfg, map)
                    collectionPosterCache[collectionUrl] = System.currentTimeMillis() to fetched
                    fetched
                }
            }
        }
        if (posters.isEmpty()) return items
        return items.map { item ->
            val poster = posters[item.id]
            if (poster != null) item.copy(poster = poster) else item
        }
    }

    override suspend fun home(): HomeFeed = withContext(Work.parseDispatcher) {
        val vars = baseVars()
        val page = fetchRequest(def.home.request, vars)
        val doc = page.doc
        val hero = def.home.hero?.let { h ->
            doc.select(h.itemSelector)
                .mapNotNull { parseMedia(it, h.map, doc) }
                .distinctBy { it.id }
        } ?: emptyList()

        val rows = ArrayList<HomeRow>()
        for (rowCfg in def.home.rows) {
            val map = rowCfg.map ?: def.mediaMap
            val rowDoc = if (rowCfg.request != null) {
                runCatching { fetchRequest(rowCfg.request, vars).doc }.getOrNull() ?: continue
            } else {
                doc
            }
            for (container in rowDoc.select(rowCfg.containerSelector)) {
                val title = rowTitle(container, rowCfg.title) ?: continue
                if (title.isBlank()) continue
                if (rows.any { it.title.equals(title, ignoreCase = true) }) continue
                var items = emptyList<MediaSummary>()
                for (query in rowCfg.itemQueries) {
                    val scope = if (query.within != null) {
                        runCatching { container.selectFirst(query.within) }.getOrNull()
                    } else {
                        container
                    } ?: continue
                    val mapped = scope.select(query.selector)
                        .mapNotNull { parseMedia(it, map, rowDoc) }
                        .distinctBy { it.id }
                    if (mapped.isNotEmpty()) {
                        items = mapped
                        break
                    }
                }
                if (items.isEmpty()) continue
                if (rowCfg.enrich != null) {
                    items = enrichPosters(items, container, rowCfg.enrich, map)
                }
                if (rowCfg.metadataPoster) {
                    items = enrichMetadataPosters(items)
                }
                rows.add(HomeRow(title, items))
            }
        }

        if (def.home.jsonRows.isNotEmpty()) {
            val root = parseJsonRoot(page.html, def.home.jsonStartRegex)
            for (rowCfg in def.home.jsonRows) {
                val rowRoot = if (rowCfg.request != null) {
                    val fetched = fetchRequest(rowCfg.request, vars)
                    parseJsonRoot(fetched.html, null)
                } else {
                    root
                }
                if (rowRoot == null) continue
                val sections = if (rowRoot is org.json.JSONArray || rowCfg.arrayPath.isBlank()) {
                    listOf(rowRoot)
                } else {
                    val sectionArray = jsonPathAny(rowRoot, rowCfg.arrayPath) as? org.json.JSONArray ?: continue
                    (0 until sectionArray.length()).mapNotNull { sectionArray.optJSONObject(it) }
                }
                for (section in sections) {
                    val sectionCtx = EvalContext(json = section)
                    val title = rowCfg.title?.let { evalSpec(it, sectionCtx) } ?: continue
                    if (title.isBlank()) continue
                    if (rows.any { it.title.equals(title, ignoreCase = true) }) continue
                    val path = if (section is org.json.JSONArray) rowCfg.arrayPath else rowCfg.itemsPath
                    val itemsArray = jsonArrayAt(section, path) ?: continue
                    var items = (0 until itemsArray.length())
                        .mapNotNull { i -> itemsArray.optJSONObject(i)?.let { parseJsonMedia(it, rowCfg.map) } }
                        .filter { rowCfg.excludeTitleRegex?.containsMatchIn(it.title) != true }
                        .distinctBy { it.id }
                    if (rowCfg.take != null) items = items.take(rowCfg.take)
                    if (items.isNotEmpty()) rows.add(HomeRow(title, items))
                }
            }
        }

        val fallback = def.home.fallbackRow
        val finalRows = if (rows.isEmpty() && fallback != null) {
            val map = fallback.map ?: def.mediaMap
            val items = doc.select(fallback.itemSelector)
                .mapNotNull { parseMedia(it, map, doc) }
                .distinctBy { it.id }
                .take(fallback.take)
            if (items.isNotEmpty()) listOf(HomeRow(fallback.title, items)) else emptyList()
        } else {
            rows
        }
        HomeFeed(hero, finalRows)
    }

    // ------------------------------------------------------------------ search

    private data class SearchSourceResult(val items: List<MediaSummary>, val hasMore: Boolean)

    private suspend fun searchSource(
        cfg: SearchSourceConfig,
        q: String,
        vars: Map<String, String?>,
        extraQuery: List<Pair<String, String>>,
    ): SearchSourceResult {
        return when (cfg.type) {
            "json" -> {
                val rawUrl = render(cfg.request.url, vars).orEmpty()
                val query = cfg.request.query.map { (k, v) -> k to render(v, vars).orEmpty() } + extraQuery
                val url = if (query.isEmpty()) rawUrl else Net.withQuery(rawUrl, query.toMap())
                val headers = withSourceUa(cfg.request.headers.associate { (k, v) -> k to render(v, vars).orEmpty() })
                val body = Net.getText(
                    url,
                    referer = render(cfg.request.referer, vars),
                    headers = headers,
                    httpClient = clientFor(cfg.request.client)
                )
                val root = parseJsonRoot(body, cfg.jsonStartRegex) ?: return SearchSourceResult(emptyList(), false)
                val arr = jsonArrayAt(root, cfg.arrayPath)
                if (arr == null || cfg.jsonMap == null) return SearchSourceResult(emptyList(), false)
                val map = cfg.jsonMap
                val out = ArrayList<MediaSummary>()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    parseJsonMedia(o, map)?.let { out.add(it) }
                }
                SearchSourceResult(out, false)
            }

            else -> {
                val page = fetchRequest(cfg.request, vars, extraQuery)
                val map = cfg.map ?: def.mediaMap
                val selector = cfg.itemSelector ?: return SearchSourceResult(emptyList(), false)
                val items = page.doc.select(selector)
                    .mapNotNull { parseMedia(it, map, page.doc) }
                    .distinctBy { it.id }
                SearchSourceResult(items, hasNextPage(page.doc, def.search.pagination))
            }
        }
    }

    private suspend fun releaseYearFor(item: MediaSummary, filter: YearFilterConfig): Int? {
        val cached = clientYearCache[item.id]
        if (cached != null) return cached.takeIf { it > 0 }
        val pattern = filter.detailRegex?.let { runCatching { Regex(it) }.getOrNull() } ?: return null
        val req = def.details.request
        val vars = baseVars(media = item)
        val html = clientYearFetchPermits.withPermit {
            runCatchingSafe {
                Net.getText(
                    requestUrl(req, vars),
                    referer = render(req.referer, vars),
                    headers = requestHeaders(req, vars),
                    httpClient = clientFor(req.client),
                )
            }.getOrNull()
        } ?: return null
        val year = pattern.find(html)?.groupValues?.getOrNull(1)?.toIntOrNull()
        clientYearCache[item.id] = year ?: 0
        return year
    }

    private suspend fun filterByReleaseYear(
        items: List<MediaSummary>,
        year: Int,
        filter: YearFilterConfig,
    ): List<MediaSummary> = coroutineScope {
        items.map { item ->
            async { if (releaseYearFor(item, filter) == year) item else null }
        }.awaitAll().filterNotNull()
    }

    override suspend fun search(query: String, page: Int, year: Int?): MediaPage =
        withContext(Work.parseDispatcher) {
            val q = query.trim()
            val currentPage = page.coerceAtLeast(1)
            if (q.length < def.search.minLength) {
                return@withContext MediaPage(emptyList(), currentPage, false)
            }
            val vars = baseVars(query = q)

            suspend fun loadPage(pageNumber: Int): MediaPage {
                val extraQuery = buildPageQuery(def.search.pagination, def.search.yearFilter, pageNumber, year)
                val results: List<SearchSourceResult> = if (def.search.concurrent) {
                    coroutineScope {
                        def.search.sources.map { cfg ->
                            async {
                                runCatchingSafe { searchSource(cfg, q, vars, extraQuery) }
                                    .getOrDefault(SearchSourceResult(emptyList(), false))
                            }
                        }.awaitAll()
                    }
                } else {
                    def.search.sources.map { cfg ->
                        runCatchingSafe { searchSource(cfg, q, vars, extraQuery) }
                            .getOrDefault(SearchSourceResult(emptyList(), false))
                    }
                }
                val out = LinkedHashMap<String, MediaSummary>()
                for ((idx, result) in results.withIndex()) {
                    val mode = def.search.sources[idx].merge
                    for (item in result.items) {
                        if (mode == "putIfAbsent") out.putIfAbsent(item.id, item) else out[item.id] = item
                    }
                }
                return MediaPage(out.values.toList(), pageNumber, results.any { it.hasMore })
            }

            val clientYearFilter = def.search.yearFilter?.takeIf { it.clientSide }?.let { cfg ->
                year?.let { cfg to it }
            }
            if (clientYearFilter != null) {
                val (filterCfg, targetYear) = clientYearFilter
                var remotePage = currentPage
                var scanned = 0
                var items: List<MediaSummary> = emptyList()
                var hasMore = false
                while (scanned < 3) {
                    val pageResult = loadPage(remotePage)
                    items = filterByReleaseYear(pageResult.items, targetYear, filterCfg)
                    hasMore = pageResult.hasMore
                    scanned++
                    if (items.isNotEmpty() || !hasMore) break
                    remotePage++
                }
                MediaPage(items, remotePage, hasMore)
            } else {
                loadPage(currentPage)
            }
        }

    // ------------------------------------------------------------------ genres

    private fun matchesGenreFilter(el: Element?, slug: String, name: String, filter: GenreFilterConfig): Boolean {
        if (el != null) {
            if (filter.excludeClass.any { el.hasClass(it) }) return false
            for (cls in filter.excludeAncestorClass) {
                var p = el.parent()
                var hit = false
                while (p != null) {
                    if (p.hasClass(cls)) {
                        hit = true; break
                    }
                    p = p.parent()
                }
                if (hit) return false
            }
        }
        if (filter.idNotBlank && slug.isBlank()) return false
        if (slug in filter.idNotIn) return false
        if (filter.idNotContains.any { slug.contains(it) }) return false
        if (filter.nameMaxLength != null && name.length > filter.nameMaxLength) return false
        if (filter.nameNotContainsIgnoreCase.any { name.contains(it, ignoreCase = true) }) return false
        return true
    }

    override suspend fun genres(): List<GenreRef> = withContext(Work.parseDispatcher) {
        val cfg = def.genres
        if (cfg.items.isNotEmpty()) {
            return@withContext cfg.items.map { GenreRef(it.id, it.name) }
        }
        val page = fetchRequest(cfg.request, baseVars())
        val jsonCfg = cfg.json
        if (jsonCfg != null) {
            val root = parseJsonRoot(page.html, cfg.jsonStartRegex) ?: return@withContext emptyList()
            return@withContext jsonPathList(root, jsonCfg.arrayPath)
                .filterIsInstance<JSONObject>()
                .mapNotNull { obj ->
                    val ctx = EvalContext(json = obj)
                    val genreId = evalSpec(jsonCfg.id, ctx) ?: return@mapNotNull null
                    if (jsonCfg.filter.requireIdPrefix != null &&
                        !genreId.startsWith(jsonCfg.filter.requireIdPrefix)
                    ) {
                        return@mapNotNull null
                    }
                    val slug = genreId.substringAfterLast('/')
                    var name = evalSpec(jsonCfg.name, ctx)
                    if (name.isNullOrBlank() && cfg.nameFallbackFromIdSlug) {
                        name = slug.replace('-', ' ').replaceFirstChar { it.uppercase() }
                    }
                    if (name.isNullOrBlank()) return@mapNotNull null
                    if (!matchesGenreFilter(null, slug, name, jsonCfg.filter)) return@mapNotNull null
                    GenreRef(genreId, name)
                }
                .distinctBy { it.id }
                .sortedBy { it.name.lowercase() }
        }
        val idSpec = cfg.id ?: return@withContext emptyList()
        val nameSpec = cfg.name ?: return@withContext emptyList()
        page.doc.select(cfg.itemSelector).mapNotNull { element ->
            val ctx = EvalContext(doc = page.doc, element = element, anchor = element, scope = element)
            val genreId = evalSpec(idSpec, ctx) ?: return@mapNotNull null
            if (cfg.filter.requireIdPrefix != null && !genreId.startsWith(cfg.filter.requireIdPrefix)) {
                return@mapNotNull null
            }
            val slug = genreId.substringAfterLast('/')
            var name = evalSpec(nameSpec, ctx)
            if (name.isNullOrBlank() && cfg.nameFallbackFromIdSlug) {
                name = slug.replace('-', ' ').replaceFirstChar { it.uppercase() }
            }
            if (name.isNullOrBlank()) return@mapNotNull null
            if (!matchesGenreFilter(element, slug, name, cfg.filter)) return@mapNotNull null
            GenreRef(genreId, name)
        }.distinctBy { it.id }.sortedBy { it.name.lowercase() }
    }

    override suspend fun genre(id: String, page: Int, year: Int?): MediaPage =
        withContext(Work.parseDispatcher) {
            val currentPage = page.coerceAtLeast(1)
            val extraQuery = buildPageQuery(
                def.genre.pagination,
                def.genre.yearFilter,
                currentPage,
                year,
            )
            val fetched = fetchRequest(def.genre.request, baseVars(genreId = id), extraQuery)
            val jsonCfg = def.genre.json
            if (jsonCfg != null) {
                val root = parseJsonRoot(fetched.html, jsonCfg.jsonStartRegex) ?: return@withContext MediaPage(
                    emptyList(),
                    currentPage,
                    false
                )
                val items = jsonPathList(root, jsonCfg.arrayPath)
                    .filterIsInstance<JSONObject>()
                    .mapNotNull { parseJsonMedia(it, jsonCfg.map) }
                    .distinctBy { it.id }
                val hasMore = jsonCfg.hasMorePath?.let { path ->
                    val raw = jsonScalar(jsonPathAny(root, path))
                    raw != null && raw.isNotBlank() && raw != "false" && raw != "0" && raw != "null"
                } ?: run {
                    val total = jsonCfg.totalCountPath?.let { path ->
                        jsonScalar(jsonPathAny(root, path))?.toIntOrNull()
                    }
                    val pageSize = jsonCfg.pageSizePath?.let { path ->
                        jsonScalar(jsonPathAny(root, path))?.toIntOrNull()
                    }
                    total != null && pageSize != null && pageSize > 0 && currentPage * pageSize < total
                }
                return@withContext MediaPage(items, currentPage, hasMore)
            }
            val map = def.genre.map ?: def.mediaMap
            val items = fetched.doc.select(def.genre.itemSelector)
                .mapNotNull { parseMedia(it, map, fetched.doc) }
                .distinctBy { it.id }
            MediaPage(items, currentPage, hasNextPage(fetched.doc, def.genre.pagination))
        }

    // ------------------------------------------------------------------ details

    private fun extractTrailerUrl(doc: Document): String? {
        val selectors = listOf(
            "[data-trailer-url]",
            "[data-embed-src]",
            ".trailer-modal a[href]",
            "#trailerModal a[href]",
            "#movie-trailer-modal a[href]",
            ".movie-trailer-modal a[href]",
        )
        for (selector in selectors) {
            for (el in doc.select(selector)) {
                val raw = when {
                    el.hasAttr("data-trailer-url") -> el.attr("data-trailer-url")
                    el.hasAttr("data-embed-src") -> el.attr("data-embed-src")
                    else -> el.attr("href")
                }
                Trailers.youtubeUrl(raw)?.let { return it }
            }
        }
        return null
    }

    private fun parseSeasons(doc: Document, cfg: SeasonsConfig): List<SeasonRef> {
        val list = doc.select(cfg.selector).mapNotNull { a ->
            val path = hrefPath(a.attr("href")) ?: return@mapNotNull null
            val isMovie = path.endsWith(cfg.movieSuffix, ignoreCase = true)
            if (!cfg.pathRegex.containsMatchIn(path) && !isMovie) return@mapNotNull null
            val number = cfg.numberRegex?.find(path)?.groupValues?.getOrNull(1)?.toIntOrNull()
                ?: if (isMovie) cfg.movieNumber else return@mapNotNull null
            val rawLabel = cleanText(a.text())
            val label = when {
                rawLabel == null -> if (number == cfg.movieNumber) cfg.moviesLabel else "${cfg.labelPrefix} $number"
                rawLabel.all { it.isDigit() } -> "${cfg.labelPrefix} $rawLabel"
                else -> rawLabel
            }
            SeasonRef(number, label, path)
        }.distinctBy { it.id }
        return if (cfg.movieLast) {
            list.sortedWith(compareBy({ if (it.number <= 0) 1 else 0 }, { it.number }))
        } else {
            list.sortedBy { it.number }
        }
    }

    private fun parseJsonSeasons(
        cfg: JsonSeasonsConfig,
        item: MediaSummary,
        ctx: EvalContext,
    ): List<SeasonRef> {
        val out = ArrayList<SeasonRef>()
        for (obj in jsonPathObjects(cfg.array, ctx)) {
            val itemCtx = EvalContext(json = obj)
            val number = parseWholeInt(evalSpec(cfg.number, itemCtx)) ?: continue
            if (number < cfg.minNumber) continue
            val rawLabel = cfg.label?.let { evalSpec(it, itemCtx) }
            val label = when {
                rawLabel.isNullOrBlank() -> "${cfg.labelPrefix} $number"
                rawLabel.all { it.isDigit() } -> "${cfg.labelPrefix} $rawLabel"
                else -> rawLabel
            }
            val vars = baseVars(media = item)
            vars["number"] = number.toString()
            vars["label"] = label
            val seasonId = render(cfg.idTemplate, vars)?.takeIf { it.isNotBlank() } ?: number.toString()
            out.add(SeasonRef(number, label, seasonId))
        }
        return out.distinctBy { it.id }.sortedBy { it.number }
    }

    override fun isExtrasSeason(seasonId: String, label: String?): Boolean {
        val config = def.details
        val path = seasonId.substringBefore('?').substringBefore('#').trimEnd('/')
        return (label != null && config.extrasLabelRegex?.containsMatchIn(label) == true) ||
                config.extrasPathRegex?.containsMatchIn(path) == true ||
                config.seasons?.movieSuffix?.takeIf { it.isNotBlank() }
                    ?.let { path.endsWith(it, ignoreCase = true) } == true
    }

    override suspend fun details(item: MediaSummary): MediaDetails = withContext(Work.parseDispatcher) {
        val cfg = def.details
        val page = fetchRequest(cfg.request, baseVars(media = item))
        val doc = page.doc
        val root = parseJsonRoot(page.html, null)
        val embedded = if (cfg.embeddedJson) parseEmbeddedJson(page.html) else null
        val ctx = EvalContext(doc = doc, element = doc, html = page.html, json = root, embedded = embedded)
        val title = evalSpecs(cfg.title, ctx) ?: item.title
        val overview = evalSpecs(cfg.overview, ctx)

        val genres = cfg.genres?.let { g ->
            if (g.json != null) {
                evalListSpec(g.json, ctx).mapNotNull { cleanText(it) }.distinct()
            } else {
                var result: List<String> = emptyList()
                for (selector in g.selectors) {
                    val values = doc.select(selector).mapNotNull { a ->
                        val slug = a.attr("href").substringAfterLast('/').substringBefore('?').trim('/')
                        val name = cleanText(a.text()) ?: return@mapNotNull null
                        if (!matchesGenreFilter(a, slug, name, g.filter)) return@mapNotNull null
                        name
                    }.distinct()
                    if (values.isNotEmpty()) {
                        result = values
                        break
                    }
                }
                result
            }
        } ?: emptyList()

        var cast: List<String> = emptyList()
        for (chain in cfg.cast) {
            val values = if (chain.json != null) {
                evalListSpec(chain.json, ctx).mapNotNull { cleanText(it) }.distinct()
            } else {
                doc.select(chain.selector).mapNotNull { node ->
                    cleanText(if (chain.attr == "text") node.text() else node.attr(chain.attr))
                }.distinct()
            }
            if (values.isNotEmpty()) {
                cast = chain.take?.let { values.take(it) } ?: values
                break
            }
        }

        val year = evalSpecs(cfg.year, ctx)
        val rating = cfg.rating?.let { evalSpec(it, ctx)?.toDoubleOrNull() }
        val seasons = cfg.jsonSeasons?.let { parseJsonSeasons(it, item, ctx) }
            ?: cfg.seasons?.let { parseSeasons(doc, it) }
            ?: emptyList()
        val kind = cfg.kind?.let { evalSpec(it, ctx) }?.let(::parseMediaKind) ?: item.kind
        val trailerUrl = extractTrailerUrl(doc)

        val poster = cfg.poster?.let { pickImage(it, ctx) }
            ?: cfg.posterFallbackValue?.let { evalSpec(it, ctx)?.let(::normalizeJsonImage) }
            ?: item.poster?.let(::normalizeJsonImage)
        val banner = cfg.banner?.let { pickImage(it, ctx) }
            ?: cfg.bannerFallbackValue?.let { evalSpec(it, ctx)?.let(::normalizeJsonImage) }
            ?: item.banner?.let(::normalizeJsonImage)

        MediaDetails(
            summary = item.copy(title = title, poster = poster, banner = banner, kind = kind),
            overview = overview,
            genres = genres,
            cast = cast,
            year = year,
            rating = rating,
            seasons = seasons,
            isMovie = cfg.isMovie || kind == MediaKind.MOVIE,
            trailerUrl = trailerUrl,
        )
    }

    // ------------------------------------------------------------------ request steps

    private suspend fun fetchStep(req: RequestConfig, vars: Map<String, String?>): Fetched {
        if (req.method == "POST" && req.jsonBody.isNotEmpty()) {
            val body = JSONObject()
            for ((key, template) in req.jsonBody) body.put(key, render(template, vars).orEmpty())
            val url = requestUrl(req, vars)
            val resp = Net.postJson(
                url = url,
                json = body.toString(),
                referer = render(req.referer, vars),
                headers = requestHeaders(req, vars),
            )
            val (text, finalUrl, code) = resp.use { r ->
                Triple(r.body?.string().orEmpty(), r.request.url.toString(), r.code)
            }
            val doc = Jsoup.parse(text, finalUrl)
            return Fetched(doc, text, finalUrl, code)
        }
        return fetchRequest(req, vars)
    }

    private fun hexToBytes(hex: String): ByteArray? {
        val clean = hex.trim()
        if (clean.length % 2 != 0) return null
        val out = ByteArray(clean.length / 2)
        for (i in out.indices) {
            val value = clean.substring(i * 2, i * 2 + 2).toIntOrNull(16) ?: return null
            out[i] = value.toByte()
        }
        return out
    }

    private fun javaStringHash(value: String): Long {
        var hash = 0L
        for (ch in value) {
            hash = ((hash.toInt() shl 5).toLong()) - hash + ch.code
        }
        return hash
    }

    private fun signRequest(cfg: RequestSignConfig, vars: Map<String, String?>): String {
        if (cfg.algorithm != "hashAesCbcHex") error("Unsupported sign algorithm: ${cfg.algorithm}")
        val parts = cfg.parts.map { render(it, vars).orEmpty() }.toMutableList()
        cfg.hashIndex?.let { index ->
            val hash = javaStringHash(parts.joinToString(cfg.separator))
            parts.add(index.coerceIn(0, parts.size), hash.toString())
        }
        val key = hexToBytes(cfg.keyHex) ?: error("Invalid sign key")
        val iv = hexToBytes(cfg.ivHex) ?: error("Invalid sign iv")
        require(key.size == 16 && iv.size == 16) { "Sign key and iv must be 16 bytes" }
        val input = parts.joinToString(cfg.separator).toByteArray(Charsets.UTF_8)
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        return cipher.doFinal(input).joinToString("") { "%02X".format(it) }
    }

    private suspend fun runSteps(steps: List<RequestStep>, vars: MutableMap<String, String?>): Fetched? {
        var last: Fetched? = null
        for (step in steps) {
            step.whenTemplate?.let { template ->
                val value = render(template, vars)?.trim().orEmpty()
                if (value.isEmpty() || value == "false" || value == "0") continue
            }
            step.unlessTemplate?.let { template ->
                val value = render(template, vars)?.trim().orEmpty()
                if (value.isNotEmpty() && value != "false" && value != "0") continue
            }
            for (signer in step.sign) {
                vars[signer.name] = signRequest(signer, vars)
            }
            val fetched = fetchStep(step.request, vars)
            val root = parseJsonRoot(fetched.html, null)
            val embedded = if (step.embeddedJson) parseEmbeddedJson(fetched.html) else null
            val ctx = EvalContext(
                doc = fetched.doc,
                element = fetched.doc,
                html = fetched.html,
                json = root,
                embedded = embedded,
            )
            for ((name, spec) in step.extract) {
                vars[name] = evalSpec(spec, ctx).orEmpty()
            }
            last = fetched
        }
        return last
    }

    private fun matchesSkip(cfg: JsonSkipConfig, ctx: EvalContext): Boolean {
        val raw = evalSpec(cfg.value, ctx).orEmpty()
        if (cfg.inValues.any { it == raw }) return true
        if (cfg.contains.any { raw.contains(it, ignoreCase = true) }) return true
        return false
    }

    // ------------------------------------------------------------------ episodes

    private suspend fun episodesJson(cfg: JsonEpisodesConfig, seasonId: String): List<EpisodeItem> {
        val vars = baseVars(seasonId = seasonId)
        val fetched = runSteps(cfg.steps, vars) ?: return emptyList()
        val root = parseJsonRoot(fetched.html, null) ?: return emptyList()
        val out = ArrayList<EpisodeItem>()
        var latest: EpisodeItem? = null
        var latestContext: EvalContext? = null
        for (obj in jsonPathList(root, cfg.arrayPath).filterIsInstance<JSONObject>()) {
            val ctx = EvalContext(json = obj)
            if (cfg.skipIf != null && matchesSkip(cfg.skipIf, ctx)) continue
            val number = parseWholeInt(evalSpec(cfg.number, ctx)) ?: continue
            val title = cfg.title?.let { evalSpec(it, ctx) }?.takeIf { it.isNotBlank() }
                ?: "${cfg.titleFallbackPrefix} $number"
            val original = cfg.originalTitle?.let { evalSpec(it, ctx) }?.takeIf { it != title }
            val itemVars = HashMap<String, String?>(vars)
            itemVars["number"] = number.toString()
            val sourceEpisodeId = cfg.id?.let { evalSpec(it, ctx) }.orEmpty()
            if (cfg.id != null && sourceEpisodeId.isBlank()) continue
            itemVars["episode.sourceId"] = sourceEpisodeId
            val episodeId = render(cfg.idTemplate, itemVars)?.takeIf { it.isNotBlank() } ?: continue
            val episode = EpisodeItem(number, title, original, episodeId)
            out.add(episode)
            if (latest == null || number > latest.number) {
                latest = episode
                latestContext = ctx
            }
        }
        val episodes = out.sortedBy { it.number }.distinctBy { it.id }
        val schedule = cfg.schedule ?: return episodes
        val last = latest ?: return episodes
        val nextId = evalSpec(schedule.nextId, EvalContext(json = root))?.toLongOrNull()?.takeIf { it > 0 }
        if (nextId == null && !matchesSkip(schedule.checkLatestIf, latestContext ?: return episodes)) return episodes
        val release = runCatchingSafe {
            withTimeoutOrNull(4000L) {
                val id = nextId ?: scheduleId(schedule, last.id) ?: return@withTimeoutOrNull null
                val url =
                    render(schedule.widgetUrl, mapOf("schedule.id" to id.toString())) ?: return@withTimeoutOrNull null
                val timestamp = schedule.timestampRegex.find(Net.getText(url))?.groupValues?.getOrNull(1)
                timestamp?.let(::parseReleaseTime)?.takeIf { it > System.currentTimeMillis() }
            }
        }.getOrNull() ?: return episodes
        if (nextId != null) {
            val number = last.number + 1
            return episodes + EpisodeItem(
                number,
                "${cfg.titleFallbackPrefix} $number",
                id = "$seasonId#scheduled#$nextId",
                upcoming = true,
                releaseAtMs = release
            )
        }
        return episodes.map { if (it.id == last.id) it.copy(upcoming = true, releaseAtMs = release) else it }
    }

    private suspend fun scheduleId(schedule: EpisodeScheduleConfig, episodeId: String): Long? {
        val servers = def.servers.json ?: return null
        val response = runSteps(servers.steps, baseVars(episodeId = episodeId, pageId = episodeId)) ?: return null
        val root = parseJsonRoot(response.html, null) ?: return null
        return jsonObjectsAt(root, servers.arrayPaths).firstNotNullOfOrNull { obj ->
            evalSpec(schedule.serverId, EvalContext(json = obj))?.toLongOrNull()?.takeIf { it > 0 }
        }
    }

    override suspend fun episodes(seasonId: String): List<EpisodeItem> = withContext(Work.parseDispatcher) {
        def.jsonEpisodes?.let { return@withContext episodesJson(it, seasonId) }
        val cfg = def.episodes ?: return@withContext emptyList()
        val page = fetchRequest(cfg.request, baseVars(seasonId = seasonId))
        val doc = page.doc
        val numberRegex = cfg.numberFromPathRegex?.let { Regex(it) }
        val episodes = doc.select(cfg.rowSelector).mapNotNull { row ->
            val ctx = EvalContext(doc = doc, element = row, anchor = row, scope = row)
            val href = evalSpecs(cfg.href, ctx) ?: return@mapNotNull null
            val path = hrefPath(href) ?: return@mapNotNull null
            val number = evalSpecs(cfg.number, ctx)?.toIntOrNull()
                ?: numberRegex?.find(path)?.groupValues?.getOrNull(1)?.toIntOrNull()
                ?: return@mapNotNull null
            val title = evalSpecs(cfg.title, ctx) ?: "${cfg.titleFallbackPrefix} $number"
            val original = evalSpecs(cfg.originalTitle, ctx)?.takeIf { it != title }
            val providers = cfg.providers?.let { evalListSpec(it, ctx) } ?: emptyList()
            fun matches(selector: String) = runCatching { row.`is`(selector) || row.selectFirst(selector) != null }
                .getOrDefault(false)
            EpisodeItem(
                number, title, original, path, providers,
                labels = cfg.labels?.let { evalListSpec(it, ctx).distinct() }.orEmpty(),
                upcoming = cfg.upcomingSelector?.let(::matches) == true,
                languages = cfg.languages.filter { matches(it.selector) }.map { it.language }.distinct(),
            )
        }.distinctBy { it.id }
        val ordered = if (cfg.sortByNumber) episodes.sortedBy { it.number } else episodes
        val schedule = cfg.schedule ?: return@withContext ordered
        val latest = ordered.maxByOrNull { it.number } ?: return@withContext ordered
        val release = runCatchingSafe {
            withTimeoutOrNull(6000L) {
                val vars = baseVars(seasonId = seasonId)
                vars["episode.id"] = latest.id
                val fetched = runSteps(schedule.steps, vars) ?: return@withTimeoutOrNull null
                val root = parseJsonRoot(fetched.html, null) ?: return@withTimeoutOrNull null
                val ctx = EvalContext(json = root)
                if (schedule.status != null && schedule.statusValue != null &&
                    evalSpec(schedule.status, ctx) != schedule.statusValue
                ) return@withTimeoutOrNull null
                val raw = evalSpec(schedule.target, ctx) ?: return@withTimeoutOrNull null
                parseReleaseTime(raw)?.takeIf { it > System.currentTimeMillis() }
            }
        }.getOrNull() ?: return@withContext ordered
        ordered.map { if (it.id == latest.id) it.copy(upcoming = true, releaseAtMs = release) else it }
    }

    // ------------------------------------------------------------------ servers

    private fun evalQuality(cfg: QualityConfig, ctx: EvalContext): String? {
        val base = resolveElement("self", ctx) ?: return null
        val nodes = runCatching { base.select(cfg.selector).toList() }.getOrDefault(emptyList())
        val values = nodes.mapNotNull { node ->
            val raw = if (cfg.attr == "text") node.text() else node.attr(cfg.attr)
            cleanText(raw)
        }
        for (pattern in cfg.regexes) {
            val regex = runCatching { Regex(pattern) }.getOrNull() ?: continue
            values.firstOrNull { regex.matches(it.trim()) }?.let { return it }
        }
        return null
    }

    private fun buildServer(
        element: Element,
        fields: ServerItemFields,
        rowLanguage: String?,
        media: MediaSummary,
        pageId: String,
        doc: Document,
    ): StreamServer? {
        val ctx = EvalContext(doc = doc, element = element, anchor = element, scope = element)
        val playUrl = evalSpec(fields.playUrl, ctx)?.trim().orEmpty()
        if (playUrl.isBlank()) return null
        val provider = providerName(fields.provider?.let { evalSpec(it, ctx) } ?: fields.defaultProvider)
        val rawLanguage = fields.language?.let { evalSpec(it, ctx) } ?: rowLanguage ?: fields.defaultLanguage
        val quality = fields.quality?.let { evalQuality(it, ctx) }
        return StreamServer(
            provider = provider,
            language = rawLanguage,
            languageKind = classifyLanguage(rawLanguage),
            languageLabel = normalizeLanguageLabel(rawLanguage),
            playUrl = playUrl,
            refererPath = if (def.servers.refererMode == "media") media.id else pageId,
            quality = quality,
        )
    }

    private fun dedupeServers(servers: List<StreamServer>, stages: List<List<String>>): List<StreamServer> {
        var current = servers
        for (stage in stages) {
            if (stage.isEmpty()) continue
            val seen = HashSet<String>()
            current = current.filter { s ->
                val key = stage.joinToString("|") { field ->
                    when (field) {
                        "playUrl" -> s.playUrl
                        "provider" -> s.provider
                        "language" -> s.language
                        "languageLabel" -> s.languageLabel
                        "quality" -> s.quality.orEmpty()
                        "refererPath" -> s.refererPath
                        else -> ""
                    }
                }
                seen.add(key)
            }
        }
        return current
    }

    override suspend fun servers(media: MediaSummary, episodeId: String?): List<StreamServer> =
        withContext(Work.parseDispatcher) {
            val cfg = def.servers
            val pageId = if (cfg.pageIdMode == "media") media.id else (episodeId ?: media.id)
            val vars = baseVars(media = media, episodeId = episodeId, pageId = pageId)
            val jsonCfg = cfg.json
            if (jsonCfg != null) {
                val fetched = runSteps(jsonCfg.steps, vars) ?: return@withContext emptyList()
                val root = parseJsonRoot(fetched.html, null) ?: return@withContext emptyList()
                val objects = jsonObjectsAt(root, jsonCfg.arrayPaths)
                if (objects.isEmpty()) return@withContext emptyList()
                val out = ArrayList<StreamServer>()
                for (obj in objects) {
                    val ctx = EvalContext(json = obj)
                    if (jsonCfg.fields.skipIf.any { matchesSkip(it, ctx) }) continue
                    val playUrl = evalSpec(jsonCfg.fields.playUrl, ctx)?.trim().orEmpty()
                    if (playUrl.isBlank()) continue
                    val provider = providerName(
                        jsonCfg.fields.provider?.let { evalSpec(it, ctx) } ?: jsonCfg.fields.defaultProvider
                    )
                    val rawLanguage = jsonCfg.fields.language?.let { evalSpec(it, ctx) }
                        ?.takeIf { it.isNotBlank() } ?: jsonCfg.fields.defaultLanguage
                    val quality = jsonCfg.fields.quality?.let { evalSpec(it, ctx) }
                        ?.takeIf { it.isNotBlank() }
                    out.add(
                        StreamServer(
                            provider = provider,
                            language = rawLanguage,
                            languageKind = classifyLanguage(rawLanguage),
                            languageLabel = normalizeLanguageLabel(rawLanguage),
                            playUrl = playUrl,
                            refererPath = if (cfg.refererMode == "media") media.id else pageId,
                            quality = quality,
                        )
                    )
                }
                return@withContext dedupeServers(out, cfg.dedupeStages)
            }
            val page = fetchRequest(cfg.request, vars)
            val doc = page.doc
            val out = ArrayList<StreamServer>()
            if (cfg.rows != null) {
                val rows = cfg.rows
                for (row in doc.select(rows.rowSelector)) {
                    val rowCtx = EvalContext(doc = doc, element = row, anchor = row, scope = row)
                    val rowLang = rows.language?.let { evalSpec(it, rowCtx) }
                    for (item in row.select(rows.itemSelector)) {
                        buildServer(item, rows.itemFields, rowLang, media, pageId, doc)?.let { out.add(it) }
                    }
                }
            } else {
                val selector = cfg.itemSelector ?: ""
                val fields = cfg.itemFields ?: return@withContext emptyList()
                for (item in doc.select(selector)) {
                    buildServer(item, fields, null, media, pageId, doc)?.let { out.add(it) }
                }
            }
            dedupeServers(out, cfg.dedupeStages)
        }

    // ------------------------------------------------------------------ resolve

    private fun isOwnUrl(url: String): Boolean {
        val ownHost = runCatching { java.net.URI(baseUrl).host }.getOrNull()?.lowercase() ?: return false
        val host = runCatching { java.net.URI(url).host }.getOrNull()?.lowercase() ?: return false
        return host == ownHost || host.endsWith(".$ownHost")
    }

    private fun isCloudflareChallenge(html: String, markers: List<String>): Boolean {
        if (html.isBlank()) return false
        if (isDdosGuardChallenge(html)) return true
        return markers.any { html.contains(it, ignoreCase = true) }
    }

    private suspend fun resolveSiteGate(
        media: MediaSummary,
        server: StreamServer,
        cfg: SiteGateResolveConfig
    ): ResolvedStream {
        val referer = siteUrl(server.refererPath)
        val target = siteUrl(server.playUrl)
        val raw = Net.fetchRaw(target, referer = referer, headers = withSourceUa(emptyMap()))
        val finalUrl = raw.finalUrl
        if (isCloudflareChallenge(raw.html, cfg.cloudflareMarkers)) {
            WebBridge.resolve(finalUrl)?.let { return it }
            throw CaptchaRequiredException(finalUrl, referer, server.provider)
        }
        if (!isOwnUrl(finalUrl)) {
            if (raw.code >= 400) throw SourceException("${server.provider}: HTTP ${raw.code}")
            return Hosts.resolve(finalUrl, referer = referer, provider = server.provider)
        }
        val hostUrl = GateHandler.handle(raw.html, finalUrl, baseUrl, referer, server.provider, cfg.gate)
        return Hosts.resolve(hostUrl, referer = referer, provider = server.provider)
    }

    private fun cookieValue(header: String, name: String): String {
        var pos = 0
        while (pos <= header.length) {
            var end = header.indexOf(';', pos)
            if (end < 0) end = header.length
            var start = pos
            while (start < end && header[start].isWhitespace()) start++
            val prefix = "$name="
            if (header.startsWith(prefix, start) && start + prefix.length <= end) {
                return header.substring(start + prefix.length, end).trim()
            }
            pos = end + 1
        }
        return ""
    }

    private suspend fun resolveTokenExchange(
        media: MediaSummary,
        server: StreamServer,
        cfg: TokenExchangeResolveConfig,
    ): ResolvedStream {
        val vars = baseVars(media = media, server = server)
        val pageUrl = render(cfg.pageUrl, vars) ?: siteUrl(server.refererPath)
        vars["pageUrl"] = pageUrl
        val page = Net.fetch(pageUrl, headers = withSourceUa(emptyMap()))
        val csrf = cleanText(page.doc.selectFirst(cfg.csrfSelector)?.attr(cfg.csrfAttr)).orEmpty()
        val cookieUrl = render(cfg.cookieUrl, vars) ?: baseUrl
        val rawCookie = cookieValue(Net.cookieHeader(cookieUrl).orEmpty(), cfg.cookieName)
        val xsrf = if (cfg.cookieDecode) {
            runCatching { URLDecoder.decode(rawCookie, "UTF-8") }.getOrDefault(rawCookie)
        } else {
            rawCookie
        }
        if (csrf.isBlank() || xsrf.isBlank()) throw SourceException(cfg.errorMissingSession)
        vars["csrf"] = csrf
        vars["xsrf"] = xsrf
        vars["origin"] = originOf(baseUrl)
        val tokenUrl = render(cfg.tokenUrl, vars) ?: (baseUrl + "n")
        val tokenHeaders = cfg.tokenHeaders.associate { (k, v) -> k to (render(v, vars) ?: "") }
        val bodyKey = render(cfg.tokenBodyField, vars) ?: cfg.tokenBodyField
        val bodyValue = render(cfg.tokenBodyValue, vars) ?: server.playUrl
        val mintResp = Net.postJson(
            url = tokenUrl,
            json = JSONObject().put(bodyKey, bodyValue).toString(),
            referer = pageUrl,
            headers = tokenHeaders,
        )
        val mintBody = mintResp.use { it.body?.string().orEmpty() }
        val token = runCatching { JSONObject(mintBody).optString(cfg.tokenJsonField) }.getOrNull().orEmpty()
        if (token.isBlank()) throw SourceException(cfg.errorMissingToken)
        vars["token"] = token
        val openUrl = render(cfg.openUrl, vars) ?: error("openUrl missing")
        val openReferer = render(cfg.openReferer, vars) ?: pageUrl
        val openHeaders = cfg.openHeaders.associate { (k, v) -> k to (render(v, vars) ?: "") }
        val openResp = Net.execute(
            Net.newRequest(openUrl, referer = openReferer, headers = openHeaders),
            clientFor(cfg.openClient),
        )
        val location: String? = openResp.use { resp ->
            val hdr = cfg.locationHeader?.let { resp.header(it) }
            if (!hdr.isNullOrBlank()) {
                hdr
            } else {
                val html = resp.body?.string().orEmpty()
                val doc = Jsoup.parse(html, baseUrl)
                var found: String? = null
                for (spec in cfg.locationFallbacks) {
                    val ctx = EvalContext(doc = doc, element = doc, html = html)
                    val value = evalSpec(spec, ctx)
                    if (!value.isNullOrBlank()) {
                        found = value
                        break
                    }
                }
                found
            }
        }
        val hoster = absoluteUrl(baseUrl, location) ?: throw SourceException(cfg.errorMissingHoster)
        return Hosts.resolve(hoster, referer = pageUrl, provider = server.provider)
    }

    private suspend fun fetchSubtitles(
        cfg: JsonSubtitlesConfig,
        media: MediaSummary,
        server: StreamServer,
    ): List<SubtitleTrack> {
        val vars = baseVars(media = media, episodeId = server.refererPath, server = server)
        val fetched = runSteps(cfg.steps, vars) ?: return emptyList()
        val root = parseJsonRoot(fetched.html, null) ?: return emptyList()
        val objects = jsonObjectsAt(root, listOf(cfg.arrayPath))
        return objects.mapNotNull { obj ->
            val ctx = EvalContext(json = obj)
            val rawUrl = evalSpec(cfg.url, ctx)?.trim().orEmpty()
            if (rawUrl.isBlank()) return@mapNotNull null
            val url = absoluteUrl(baseUrl, rawUrl) ?: rawUrl
            val label = cfg.label?.let { evalSpec(it, ctx) }?.takeIf { it.isNotBlank() }
                ?: t("common.subtitles")
            val language = cfg.language?.let { evalSpec(it, ctx) }?.takeIf { it.isNotBlank() }
            SubtitleTrack(url, label, language)
        }
    }

    private suspend fun resolveJson(
        media: MediaSummary,
        server: StreamServer,
        cfg: JsonResolveConfig,
    ): ResolvedStream {
        val vars = baseVars(media = media, server = server)
        val fetched = runSteps(cfg.steps, vars) ?: throw SourceException("${server.provider}: no response")
        val root = parseJsonRoot(fetched.html, null) ?: throw SourceException("${server.provider}: invalid response")
        var url: String? = null
        for (obj in jsonObjectsAt(root, cfg.arrayPaths)) {
            val raw = evalSpec(cfg.playUrl, EvalContext(json = obj))?.trim().orEmpty()
            if (raw.isBlank()) continue
            url = absoluteUrl(baseUrl, raw) ?: raw
            break
        }
        if (url.isNullOrBlank()) throw SourceException("${server.provider}: no stream")
        vars["stream.url"] = url
        val headers = cfg.headers.mapValues { (_, value) -> render(value, vars).orEmpty() }
            .filterValues { it.isNotBlank() }
        val subtitles = cfg.subtitles?.let { sub ->
            val subRoot = if (sub.steps.isNotEmpty()) {
                val fetched = runSteps(sub.steps, vars) ?: return@let emptyList()
                parseJsonRoot(fetched.html, null) ?: return@let emptyList()
            } else {
                root
            }
            jsonObjectsAt(subRoot, listOf(sub.arrayPath)).mapNotNull { obj ->
                val ctx = EvalContext(json = obj)
                val rawUrl = evalSpec(sub.url, ctx)?.trim().orEmpty()
                if (rawUrl.isBlank()) return@mapNotNull null
                val subUrl = absoluteUrl(baseUrl, rawUrl) ?: rawUrl
                val label = sub.label?.let { evalSpec(it, ctx) }?.takeIf { it.isNotBlank() }
                    ?: t("common.subtitles")
                val language = sub.language?.let { evalSpec(it, ctx) }?.takeIf { it.isNotBlank() }
                SubtitleTrack(subUrl, label, language)
            }
        }.orEmpty()
        return ResolvedStream(
            url = url,
            headers = headers,
            isHls = url.substringBefore('?').contains(".m3u8", ignoreCase = true),
            subtitles = subtitles,
        )
    }

    private suspend fun resolveHoster(
        media: MediaSummary,
        server: StreamServer,
        cfg: HosterResolveConfig,
    ): ResolvedStream {
        val vars = baseVars(media = media, server = server)
        val referer = render(cfg.referer, vars)?.takeIf { it.isNotBlank() }
        val url = absoluteUrl(baseUrl, server.playUrl) ?: server.playUrl
        val resolved = try {
            Hosts.resolve(
                url,
                referer = referer,
                provider = server.provider,
                hostHandlers = cfg.hostHandlers,
            )
        } catch (e: SourceException) {
            val host = runCatching { java.net.URI(url).host?.lowercase() }.getOrNull().orEmpty()
            if (host.isNotBlank() && cfg.webFallbackHosts.any { host.contains(it, ignoreCase = true) }) {
                throw CaptchaRequiredException(url, referer, server.provider, scrollToSelector = cfg.scrollToSelector)
            }
            throw e
        }
        if (cfg.subtitles == null) return resolved
        val subtitles = try {
            fetchSubtitles(cfg.subtitles, media, server)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Throwable) {
            emptyList()
        }
        return if (subtitles.isEmpty()) resolved else resolved.copy(subtitles = subtitles)
    }

    override suspend fun resolveServer(media: MediaSummary, server: StreamServer): ResolvedStream =
        withContext(Work.parseDispatcher) {
            when (val cfg = def.resolve) {
                is SiteGateResolveConfig -> resolveSiteGate(media, server, cfg)
                is TokenExchangeResolveConfig -> resolveTokenExchange(media, server, cfg)
                is HosterResolveConfig -> resolveHoster(media, server, cfg)
                is JsonResolveConfig -> resolveJson(media, server, cfg)
            }
        }
}
