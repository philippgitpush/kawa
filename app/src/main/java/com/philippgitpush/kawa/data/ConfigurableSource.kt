package com.philippgitpush.kawa.data

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URLDecoder
import java.util.concurrent.ConcurrentHashMap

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
        val json: JSONObject? = null,
        val html: String? = null,
    )

    private fun siteUrl(path: String): String =
        absoluteUrl(baseUrl, path) ?: (baseUrl.trimEnd('/') + "/" + path.trimStart('/'))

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
        }
    }

    private fun render(template: String?, vars: Map<String, String?>): String? {
        var out: String = template ?: return null
        for ((key, value) in vars) {
            out = out.replace("\${$key}", value ?: "")
        }
        return out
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
        if (query != null) vars["query"] = query
        if (seasonId != null) vars["seasonId"] = seasonId
        if (genreId != null) vars["genreId"] = genreId
        if (episodeId != null) vars["episodeId"] = episodeId
        if (pageId != null) vars["pageId"] = pageId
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

    private fun requestUrl(
        req: RequestConfig,
        vars: Map<String, String?>,
        extraQuery: List<Pair<String, String>> = emptyList(),
    ): String {
        val rawUrl = render(req.url, vars).orEmpty()
        val query = req.query.map { (k, v) -> k to render(v, vars).orEmpty() } + extraQuery
        return if (query.isEmpty()) rawUrl else Net.withQuery(rawUrl, query.toMap())
    }

    private fun requestHeaders(req: RequestConfig, vars: Map<String, String?>): Map<String, String> =
        req.headers.associate { (k, v) -> k to render(v, vars).orEmpty() }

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
        return transformed?.takeIf { it.isNotBlank() }
    }

    private fun jsonPathValue(obj: JSONObject, path: String): String? {
        var current: Any? = obj
        for (part in path.split('.')) {
            val o = current as? JSONObject ?: return null
            if (!o.has(part) || o.isNull(part)) return null
            current = o.opt(part)
        }
        return when (current) {
            is String -> current
            is Number, is Boolean -> current.toString()
            else -> null
        }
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
            spec.jsonPath != null && ctx.json != null -> jsonPathValue(ctx.json, spec.jsonPath)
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
        return MediaSummary(
            sourceId = id,
            kind = defaultKind,
            id = mediaId,
            title = title,
            poster = poster,
            banner = banner,
        )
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
            val doc = Net.fetch(url).doc
            val out = HashMap<String, String>()
            for (card in doc.select(cfg.itemSelector)) {
                val summary = parseMedia(card, map, doc) ?: continue
                val poster = summary.poster ?: continue
                if (poster.contains(cfg.posterMarker)) out[summary.id] = poster
            }
            out
        }.getOrDefault(emptyMap())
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
            for (container in doc.select(rowCfg.containerSelector)) {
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
                        .mapNotNull { parseMedia(it, map, doc) }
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
                rows.add(HomeRow(title, items))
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
                val headers = cfg.request.headers.associate { (k, v) -> k to render(v, vars).orEmpty() }
                val body = Net.getText(
                    url,
                    referer = render(cfg.request.referer, vars),
                    headers = headers,
                    httpClient = clientFor(cfg.request.client)
                )
                val root = JSONObject(body)
                val arr = cfg.arrayPath?.split('.')?.let { parts ->
                    var current: Any? = root
                    for (p in parts) {
                        val o = current as? JSONObject ?: return@let null
                        current = o.opt(p)
                    }
                    current as? org.json.JSONArray
                } ?: root.optJSONArray(cfg.arrayPath ?: "")
                if (arr == null || cfg.jsonMap == null) return SearchSourceResult(emptyList(), false)
                val map = cfg.jsonMap
                val out = ArrayList<MediaSummary>()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val jctx = EvalContext(json = o)
                    val mediaId = evalSpec(map.id, jctx) ?: continue
                    val title = evalSpecs(map.title, jctx)
                        ?: cleanText(mediaId.substringAfterLast('/'))
                        ?: mediaId.substringAfterLast('/')
                    val poster = map.poster?.let { evalSpec(it, jctx) }
                    val banner = map.banner?.let { evalSpec(it, jctx) }
                    out.add(MediaSummary(id, defaultKind, mediaId, title, poster, banner))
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

    private fun matchesGenreFilter(el: Element, slug: String, name: String, filter: GenreFilterConfig): Boolean {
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
        if (filter.idNotBlank && slug.isBlank()) return false
        if (slug in filter.idNotIn) return false
        if (filter.idNotContains.any { slug.contains(it) }) return false
        if (filter.nameMaxLength != null && name.length > filter.nameMaxLength) return false
        if (filter.nameNotContainsIgnoreCase.any { name.contains(it, ignoreCase = true) }) return false
        return true
    }

    override suspend fun genres(): List<GenreRef> = withContext(Work.parseDispatcher) {
        val page = fetchRequest(def.genres.request, baseVars())
        val cfg = def.genres
        page.doc.select(cfg.itemSelector).mapNotNull { element ->
            val ctx = EvalContext(doc = page.doc, element = element, anchor = element, scope = element)
            val genreId = evalSpec(cfg.id, ctx) ?: return@mapNotNull null
            if (cfg.filter.requireIdPrefix != null && !genreId.startsWith(cfg.filter.requireIdPrefix)) {
                return@mapNotNull null
            }
            val slug = genreId.substringAfterLast('/')
            var name = evalSpec(cfg.name, ctx)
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

    override suspend fun details(item: MediaSummary): MediaDetails = withContext(Work.parseDispatcher) {
        val cfg = def.details
        val page = fetchRequest(cfg.request, baseVars(media = item))
        val doc = page.doc
        val ctx = EvalContext(doc = doc, element = doc, html = page.html)
        val title = evalSpecs(cfg.title, ctx) ?: item.title
        val overview = evalSpecs(cfg.overview, ctx)

        val genres = cfg.genres?.let { g ->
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
        } ?: emptyList()

        var cast: List<String> = emptyList()
        for (chain in cfg.cast) {
            val values = doc.select(chain.selector).mapNotNull { node ->
                cleanText(if (chain.attr == "text") node.text() else node.attr(chain.attr))
            }.distinct()
            if (values.isNotEmpty()) {
                cast = chain.take?.let { values.take(it) } ?: values
                break
            }
        }

        val year = evalSpecs(cfg.year, ctx)
        val rating = cfg.rating?.let { evalSpec(it, ctx)?.toDoubleOrNull() }
        val seasons = cfg.seasons?.let { parseSeasons(doc, it) } ?: emptyList()
        val trailerUrl = extractTrailerUrl(doc)

        val poster = cfg.poster?.let { pickImage(it, ctx) }
            ?: cfg.posterFallbackValue?.let { evalSpec(it, ctx)?.let { url -> imagePolicy.upgrade(url) } }
            ?: item.poster?.let { imagePolicy.upgrade(it) }
        val banner = cfg.banner?.let { pickImage(it, ctx) }
            ?: cfg.bannerFallbackValue?.let { evalSpec(it, ctx)?.let { url -> imagePolicy.upgrade(url) } }
            ?: item.banner?.let { imagePolicy.upgrade(it) }

        MediaDetails(
            summary = item.copy(title = title, poster = poster, banner = banner),
            overview = overview,
            genres = genres,
            cast = cast,
            year = year,
            rating = rating,
            seasons = seasons,
            isMovie = cfg.isMovie,
            trailerUrl = trailerUrl,
        )
    }

    // ------------------------------------------------------------------ episodes

    override suspend fun episodes(seasonId: String): List<EpisodeItem> = withContext(Work.parseDispatcher) {
        val cfg = def.episodes ?: return@withContext emptyList()
        val page = fetchRequest(cfg.request, baseVars(seasonId = seasonId))
        val doc = page.doc
        val numberRegex = cfg.numberFromPathRegex?.let { Regex(it) }
        doc.select(cfg.rowSelector).mapNotNull { row ->
            val ctx = EvalContext(doc = doc, element = row, anchor = row, scope = row)
            val href = evalSpecs(cfg.href, ctx) ?: return@mapNotNull null
            val path = hrefPath(href) ?: return@mapNotNull null
            val number = evalSpecs(cfg.number, ctx)?.toIntOrNull()
                ?: numberRegex?.find(path)?.groupValues?.getOrNull(1)?.toIntOrNull()
                ?: return@mapNotNull null
            val title = evalSpecs(cfg.title, ctx) ?: "${cfg.titleFallbackPrefix} $number"
            val original = evalSpecs(cfg.originalTitle, ctx)?.takeIf { it != title }
            val providers = cfg.providers?.let { evalListSpec(it, ctx) } ?: emptyList()
            EpisodeItem(number, title, original, path, providers)
        }.distinctBy { it.id }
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
        val provider = fields.provider?.let { evalSpec(it, ctx) } ?: fields.defaultProvider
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
        return markers.any { html.contains(it, ignoreCase = true) }
    }

    private suspend fun resolveSiteGate(
        media: MediaSummary,
        server: StreamServer,
        cfg: SiteGateResolveConfig
    ): ResolvedStream {
        val referer = siteUrl(server.refererPath)
        val target = siteUrl(server.playUrl)
        val raw = Net.fetchRaw(target, referer = referer)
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
        val page = Net.fetch(pageUrl)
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

    override suspend fun resolveServer(media: MediaSummary, server: StreamServer): ResolvedStream =
        withContext(Work.parseDispatcher) {
            when (val cfg = def.resolve) {
                is SiteGateResolveConfig -> resolveSiteGate(media, server, cfg)
                is TokenExchangeResolveConfig -> resolveTokenExchange(media, server, cfg)
            }
        }
}
