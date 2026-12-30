package com.philippgitpush.kawa.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.philippgitpush.kawa.data.ContentCache
import com.philippgitpush.kawa.data.ErrorReports
import com.philippgitpush.kawa.data.GenreRef
import com.philippgitpush.kawa.data.I18n
import com.philippgitpush.kawa.data.MediaKind
import com.philippgitpush.kawa.data.MediaPage
import com.philippgitpush.kawa.data.MediaSummary
import com.philippgitpush.kawa.data.ProgressEntry
import com.philippgitpush.kawa.data.Sources
import com.philippgitpush.kawa.data.Store
import com.philippgitpush.kawa.data.runCatchingSafe
import com.philippgitpush.kawa.data.t
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val SEARCH_CACHE_TTL_MS = 6L * 60 * 60 * 1000

private fun itemKey(item: MediaSummary): String = item.sourceId + "|" + item.id

internal val ResultShape = RoundedCornerShape(10.dp)

private val GenreGridHArrangement = Arrangement.spacedBy(14.dp)
private val GenreGridVArrangement = Arrangement.spacedBy(12.dp)
private val GenreItemKey: (Int, GenreRef) -> Any = { _, genre -> genre.id }
private val GenreItemContentType: (Int, GenreRef) -> Any? = { _, _ -> "category" }
private val ResultItemKey: (Int, MediaSummary) -> Any = { _, item -> itemKey(item) }
private val ResultItemContentType: (Int, MediaSummary) -> Any? = { _, _ -> "result" }

@Composable
fun SearchScreen(
    sourceId: String,
    dockPadding: Dp = 0.dp,
    onOpenDetail: (MediaSummary) -> Unit,
    onOpenSourcesSettings: () -> Unit,
) {
    val sourceRevision = Sources.revision
    val enabledSources = remember(sourceRevision) { Sources.enabled }
    if (enabledSources.isEmpty()) {
        NoSourcesState(onOpenSourcesSettings = onOpenSourcesSettings)
        return
    }
    val source = remember(sourceId, sourceRevision) {
        Sources.byId(sourceId)?.takeIf { Sources.isEnabled(it.id) } ?: enabledSources.first()
    }
    val mem = remember(source.id) { NavigationMemory.searchMemories.getOrPut(source.id) { SearchMemory() } }
    var query by mem.queryState
    var activeGenre by mem.activeGenreState
    var results by mem.resultsState
    var hasSearched by mem.hasSearchedState
    var error by mem.errorState
    var year by mem.yearState
    var currentPage by mem.pageState
    var hasMore by mem.hasMoreState
    var loadingMore by remember(source.id) { mutableStateOf(false) }
    var loadMoreError by remember(source.id) { mutableStateOf<String?>(null) }
    var actionItem by remember { mutableStateOf<MediaSummary?>(null) }
    var actionItemEntry by remember { mutableStateOf<ProgressEntry?>(null) }
    var showYearPicker by remember { mutableStateOf(false) }
    var loading by remember(source.id) { mutableStateOf(false) }
    var genres by remember(source.id) { mutableStateOf(UiCache.genres[source.id] ?: emptyList()) }
    val fieldFocus = remember { FocusRequester() }
    val genreAnchorFocus = remember { FocusRequester() }
    val yearFocus = remember { FocusRequester() }
    val genreController = mem.genreGrid
    val resultController = mem.resultGrid
    val scope = rememberCoroutineScope()
    val portrait = usePortraitScreenLayout()
    val navFocus = LocalFocusActiveNavTab.current
    val currentNavFocus = rememberUpdatedState(navFocus)
    val contentReturn = LocalContentFocusReturn.current
    // 0 field, 1 genres, 2 results, 4 year
    var lastSearchArea by remember(source.id) {
        mutableIntStateOf(SearchLocalState.lastSearchArea[source.id] ?: 0)
    }
    var initialFocusDone by remember(source.id) { mutableStateOf(false) }
    var focusGenresAfterBack by remember { mutableStateOf(false) }
    var pendingGenreFocus by remember(source.id) { mutableStateOf(false) }
    var pendingImeFocus by remember(source.id) { mutableStateOf<String?>(null) }
    var navFocusHeld by remember(source.id) { mutableStateOf(false) }
    var loadMoreFocused by remember(source.id) { mutableStateOf(false) }
    var genreAnchorFocused by remember { mutableStateOf(false) }
    var retryNonce by remember(source.id) { mutableIntStateOf(0) }
    var completedRequestKey by remember(source.id) { mutableStateOf<String?>(mem.lastRequestKey) }
    val loadMoreAvailable = completedRequestKey != null && (hasMore || loadingMore || loadMoreError != null)
    val loadMoreIndex = if (loadMoreAvailable) results.size else -1
    val genreColumns = if (portrait) 2 else 3
    genreController.columns = genreColumns
    genreController.itemCount = genres.size
    resultController.itemCount = results.size + if (loadMoreAvailable) 1 else 0
    resultController.fullSpanIndex = loadMoreIndex
    val gridFocusMarginPx = with(LocalDensity.current) { 16.dp.roundToPx() }
    genreController.focusMarginPx = gridFocusMarginPx
    resultController.focusMarginPx = gridFocusMarginPx
    resultController.fullSpanHeightPx = with(LocalDensity.current) { 60.dp.roundToPx() }
    rememberTouchScrollFocus(genreController.state) { index ->
        if (genres.isNotEmpty()) {
            genreController.focusVisible(index.coerceIn(0, genres.lastIndex))
        }
    }
    rememberTouchScrollFocus(resultController.state) { index ->
        if (resultController.itemCount > 0) {
            resultController.focusVisible(index.coerceIn(0, resultController.itemCount - 1))
        }
    }

    fun resultRestoreIndex(): Int {
        val key = mem.focusKey
        if (key != null && results.isNotEmpty()) {
            val idx = results.indexOfFirst { itemKey(it) == key }
            if (idx >= 0) return idx
        }
        return resultController.currentIndex.coerceIn(0, (results.size - 1).coerceAtLeast(0))
    }

    val q = query.trim()
    val showingGrid = q.length < 2 && activeGenre == null && genres.isNotEmpty()

    val onBack: () -> Unit = {
        query = ""
        activeGenre = null
        if (!source.supportsSearchYearFilter) year = null
        mem.focusKey = null
        resultController.onItemFocused(0)
        pendingGenreFocus = false
        pendingImeFocus = null
        if (genres.isNotEmpty()) {
            focusGenresAfterBack = true
        } else {
            focusGenresAfterBack = false
            lastSearchArea = 0
            scope.launch {
                if (requestFocusNow(fieldFocus, attempts = 12)) {
                    lastSearchArea = 0
                    navFocusHeld = false
                }
            }
        }
    }
    BackHandler(enabled = query.isNotEmpty() || activeGenre != null) {
        onBack()
    }

    LaunchedEffect(source.id) {
        val memory = UiCache.genres[source.id]
        if (memory != null) {
            genres = memory
            return@LaunchedEffect
        }
        val persisted = withContext(Dispatchers.IO) { ContentCache.loadGenres(source.id) }
        if (persisted != null) {
            UiCache.genres[source.id] = persisted
            genres = persisted
            return@LaunchedEffect
        }
        val fetched = runCatchingSafe { source.genres() }.getOrElse { emptyList() }
        UiCache.genres[source.id] = fetched
        genres = fetched
        if (fetched.isNotEmpty()) {
            withContext(Dispatchers.IO) { ContentCache.saveGenres(source.id, fetched) }
        }
    }

    LaunchedEffect(showingGrid, focusGenresAfterBack) {
        if (showingGrid && focusGenresAfterBack) {
            if (genreController.focusIndex(genreController.currentIndex)) {
                focusGenresAfterBack = false
                lastSearchArea = 1
                navFocusHeld = false
                initialFocusDone = true
            }
        } else if (!showingGrid && focusGenresAfterBack) {
            focusGenresAfterBack = false
        }
    }

    val requestKey = remember(
        q, activeGenre, year, source.supportsSearchYearFilter, source.supportsGenreYearFilter,
    ) {
        when {
            q.length >= 2 -> if (source.supportsSearchYearFilter) "q:$q|y:${year ?: "-"}" else "q:$q"
            activeGenre != null -> if (source.supportsGenreYearFilter) {
                "g:${activeGenre!!.id}|y:${year ?: "-"}"
            } else {
                "g:${activeGenre!!.id}"
            }

            else -> "none"
        }
    }

    LaunchedEffect(source.id) {
        if (initialFocusDone) return@LaunchedEffect
        if (error != null) {
            initialFocusDone = true
            return@LaunchedEffect
        }
        var ok = false
        val area = lastSearchArea
        val genre = activeGenre
        val resultsReady = results.isNotEmpty() && !loading && requestKey != "none"
        when {
            genre != null -> {
                if (resultsReady) {
                    val idx = resultRestoreIndex()
                    resultController.onItemFocused(idx)
                    ok = resultController.focusIndex(idx)
                    if (ok) lastSearchArea = 2
                } else {
                    pendingGenreFocus = true
                    ok = requestFocusNow(genreAnchorFocus, attempts = 12)
                    if (ok) lastSearchArea = 2
                }
            }

            showingGrid && area == 1 -> {
                ok = genreController.focusIndex(genreController.currentIndex)
                if (ok) lastSearchArea = 1
            }

            area == 4 && source.supportsSearchYearFilter -> {
                ok = requestFocusNow(yearFocus, attempts = 12)
                if (ok) lastSearchArea = 4
            }

            resultsReady && area == 2 -> {
                val idx = resultRestoreIndex()
                resultController.onItemFocused(idx)
                ok = resultController.focusIndex(idx)
                if (ok) lastSearchArea = 2
            }

            else -> {
                ok = requestFocusNow(fieldFocus, attempts = 12)
                if (ok) lastSearchArea = 0
            }
        }
        if (!ok) {
            if (activeGenre != null) {
                pendingGenreFocus = true
                ok = requestFocusNow(genreAnchorFocus, attempts = 12)
                if (ok) lastSearchArea = 2
            } else {
                ok = requestFocusNow(fieldFocus, attempts = 12)
                if (ok) lastSearchArea = 0
            }
        }
        if (ok) {
            initialFocusDone = true
            navFocusHeld = false
        }
    }

    // One-shot pending focus after entering a genre: keep focus on the content anchor while
    // loading, then move to the first result when results arrive unless the user moved elsewhere.
    LaunchedEffect(
        pendingGenreFocus, activeGenre, loading, error, results, hasSearched,
        lastSearchArea, navFocusHeld,
    ) {
        if (!pendingGenreFocus || activeGenre == null) return@LaunchedEffect
        if (error != null) {
            pendingGenreFocus = false
            return@LaunchedEffect
        }
        if (!loading && results.isNotEmpty()) {
            pendingGenreFocus = false
            if (!navFocusHeld && (lastSearchArea == 2 || lastSearchArea == 3) && requestKey != "none") {
                resultController.onItemFocused(0)
                if (resultController.focusIndex(0)) {
                    lastSearchArea = 2
                    navFocusHeld = false
                }
            }
        } else if (!navFocusHeld && (lastSearchArea == 2 || lastSearchArea == 3)) {
            if (requestFocusNow(genreAnchorFocus, attempts = 12)) lastSearchArea = 2
        }
    }

    // IME search must only move focus to the result grid once the matching results are loaded.
    LaunchedEffect(
        pendingImeFocus, requestKey, loading, error, completedRequestKey, results,
        lastSearchArea, navFocusHeld,
    ) {
        val pending = pendingImeFocus ?: return@LaunchedEffect
        if (pending != requestKey) {
            pendingImeFocus = null
            return@LaunchedEffect
        }
        if (error != null) {
            pendingImeFocus = null
            return@LaunchedEffect
        }
        if (!loading && completedRequestKey == requestKey) {
            pendingImeFocus = null
            if (!navFocusHeld && lastSearchArea == 0 && results.isNotEmpty()) {
                val idx = resultRestoreIndex()
                resultController.onItemFocused(idx)
                if (resultController.focusIndex(idx)) {
                    lastSearchArea = 2
                    navFocusHeld = false
                }
            }
        }
    }

    LaunchedEffect(source.id, requestKey, retryNonce) {
        if (requestKey == mem.lastRequestKey && (requestKey == "none" || hasSearched)) {
            loading = false
            completedRequestKey = requestKey
            return@LaunchedEffect
        }
        error = null
        loadingMore = false
        loadMoreError = null
        // Keep pagination paired with results until a replacement request completes.
        completedRequestKey = null
        val cacheKey = source.id + "|" + requestKey
        fun memoryHit(): MediaPage? {
            val entry = UiCache.searchResults[cacheKey] ?: return null
            if (System.currentTimeMillis() - entry.first > SEARCH_CACHE_TTL_MS) {
                UiCache.searchResults.remove(cacheKey)
                return null
            }
            return entry.second
        }
        if (q.length >= 2) {
            val cached = memoryHit()
            if (cached != null) {
                results = cached.items
                currentPage = cached.page.coerceAtLeast(1)
                hasMore = cached.hasMore
                loading = false
                hasSearched = true
                mem.lastRequestKey = requestKey
                completedRequestKey = requestKey
                return@LaunchedEffect
            }
            delay(420)
            loading = true
            val pageResult = runCatchingSafe {
                val pageKey = "$requestKey|p:1"
                val persisted = withContext(Dispatchers.IO) { ContentCache.loadMediaPage(source.id, pageKey) }
                if (persisted != null) {
                    persisted
                } else {
                    source.search(q, page = 1, year = year).also { fetched ->
                        withContext(Dispatchers.IO) { ContentCache.saveMediaPage(source.id, pageKey, fetched) }
                    }
                }
            }.getOrElse {
                ErrorReports.report(
                    "search",
                    it.message ?: it.javaClass.simpleName,
                    it,
                    mapOf("source" to source.id, "query" to q.take(80)),
                )
                error = it.message ?: t("search.failed")
                MediaPage(emptyList(), 1, false)
            }
            if (error == null) {
                if (UiCache.searchResults.size > 60) UiCache.searchResults.clear()
                UiCache.searchResults[cacheKey] = System.currentTimeMillis() to pageResult
            }
            results = pageResult.items
            currentPage = pageResult.page.coerceAtLeast(1)
            hasMore = pageResult.hasMore
            loading = false
            hasSearched = true
            mem.lastRequestKey = requestKey
            completedRequestKey = requestKey
        } else if (activeGenre != null) {
            val cached = memoryHit()
            if (cached != null) {
                results = cached.items
                currentPage = cached.page.coerceAtLeast(1)
                hasMore = cached.hasMore
                loading = false
                hasSearched = true
                mem.lastRequestKey = requestKey
                completedRequestKey = requestKey
                return@LaunchedEffect
            }
            loading = true
            val genre = activeGenre!!
            val pageResult = runCatchingSafe {
                val pageKey = "$requestKey|p:1"
                val persisted = withContext(Dispatchers.IO) { ContentCache.loadMediaPage(source.id, pageKey) }
                if (persisted != null) {
                    persisted
                } else {
                    source.genre(genre.id, page = 1, year = year).also { fetched ->
                        withContext(Dispatchers.IO) { ContentCache.saveMediaPage(source.id, pageKey, fetched) }
                    }
                }
            }.getOrElse {
                ErrorReports.report(
                    "genre",
                    it.message ?: it.javaClass.simpleName,
                    it,
                    mapOf("source" to source.id, "genre" to genre.id),
                )
                error = it.message ?: t("search.category_failed")
                MediaPage(emptyList(), 1, false)
            }
            if (error == null) {
                if (UiCache.searchResults.size > 60) UiCache.searchResults.clear()
                UiCache.searchResults[cacheKey] = System.currentTimeMillis() to pageResult
            }
            results = pageResult.items
            currentPage = pageResult.page.coerceAtLeast(1)
            hasMore = pageResult.hasMore
            loading = false
            hasSearched = true
            mem.lastRequestKey = requestKey
            completedRequestKey = requestKey
        } else {
            results = emptyList()
            currentPage = 1
            hasMore = false
            loading = false
            hasSearched = false
            mem.lastRequestKey = "none"
            completedRequestKey = "none"
        }
    }

    val retry: () -> Unit = {
        mem.lastRequestKey = null
        completedRequestKey = null
        UiCache.searchResults.remove(source.id + "|" + requestKey)
        error = null
        loading = true
        loadingMore = false
        loadMoreError = null
        retryNonce += 1
        navFocusHeld = false
        if (activeGenre != null) {
            pendingGenreFocus = true
            lastSearchArea = 2
        } else {
            lastSearchArea = 0
            scope.launch {
                if (requestFocusNow(fieldFocus, attempts = 12)) lastSearchArea = 0
            }
        }
    }

    val loadMore: () -> Unit = {
        if (!loading && !loadingMore && hasMore && requestKey != "none" && completedRequestKey == requestKey) {
            val nextPage = currentPage + 1
            val snapshotKey = requestKey
            val querySnapshot = q
            val genreSnapshot = activeGenre
            val yearSnapshot = year
            loadingMore = true
            loadMoreError = null
            scope.launch {
                val pageKey = "$snapshotKey|p:$nextPage"
                val result = runCatchingSafe {
                    val persisted = withContext(Dispatchers.IO) {
                        ContentCache.loadMediaPage(source.id, pageKey)
                    }
                    if (persisted != null) {
                        persisted
                    } else {
                        val fetched = when {
                            querySnapshot.length >= 2 ->
                                source.search(querySnapshot, page = nextPage, year = yearSnapshot)

                            genreSnapshot != null ->
                                source.genre(genreSnapshot.id, page = nextPage, year = yearSnapshot)

                            else -> MediaPage(emptyList(), nextPage, false)
                        }
                        withContext(Dispatchers.IO) {
                            ContentCache.saveMediaPage(source.id, pageKey, fetched)
                        }
                        fetched
                    }
                }
                if (completedRequestKey != snapshotKey || mem.lastRequestKey != snapshotKey) {
                    loadingMore = false
                    return@launch
                }
                result.onSuccess { next ->
                    val previousSize = results.size
                    val combined = (results + next.items).distinctBy { it.id }
                    val hadNewItems = combined.size > previousSize
                    results = combined
                    currentPage = next.page.coerceAtLeast(nextPage)
                    hasMore = next.hasMore
                    if (UiCache.searchResults.size > 60) UiCache.searchResults.clear()
                    UiCache.searchResults[source.id + "|" + snapshotKey] =
                        System.currentTimeMillis() to MediaPage(combined, currentPage, next.hasMore)
                    if (loadMoreFocused && hadNewItems) {
                        val firstNewIndex = previousSize
                        val firstNewKey = itemKey(combined[firstNewIndex])
                        mem.focusKey = firstNewKey
                        lastSearchArea = 2
                        navFocusHeld = false
                        withFrameNanos { }
                        resultController.focus(firstNewIndex, scope)
                    } else if (loadMoreFocused && !next.hasMore && combined.isNotEmpty()) {
                        // Move focus off the load-more row before it unmounts.
                        val lastIndex = combined.lastIndex
                        val lastKey = itemKey(combined[lastIndex])
                        mem.focusKey = lastKey
                        lastSearchArea = 2
                        navFocusHeld = false
                        withFrameNanos { }
                        resultController.focus(lastIndex, scope)
                    }
                }.onFailure {
                    ErrorReports.report(
                        "search_more",
                        it.message ?: it.javaClass.simpleName,
                        it,
                        mapOf("source" to source.id, "page" to nextPage.toString()),
                    )
                    loadMoreError = it.message ?: t("search.load_more_failed")
                }
                loadingMore = false
            }
        }
    }

    val currentOnOpenDetail = rememberUpdatedState(onOpenDetail)

    val returnFocus: () -> Boolean = {
        val gridShowing = query.trim().length < 2 && activeGenre == null && genres.isNotEmpty()
        val focusField: () -> Boolean = {
            val ok = runCatching { fieldFocus.requestFocus() }.getOrDefault(false)
            if (ok) {
                lastSearchArea = 0
                navFocusHeld = false
            }
            ok
        }
        val focusGenreAnchor: () -> Boolean = {
            val ok = runCatching { genreAnchorFocus.requestFocus() }.getOrDefault(false)
            if (ok) {
                lastSearchArea = 2
                navFocusHeld = false
            }
            ok
        }
        val focusYear: () -> Boolean = {
            val ok = runCatching { yearFocus.requestFocus() }.getOrDefault(false)
            if (ok) {
                lastSearchArea = 4
                navFocusHeld = false
            }
            ok
        }
        val focusResults: () -> Boolean = {
            if (results.isNotEmpty() && !loading && requestKey != "none") {
                val idx = resultRestoreIndex()
                resultController.onItemFocused(idx)
                scope.launch { resultController.focusIndex(idx) }
                lastSearchArea = 2
                navFocusHeld = false
                true
            } else false
        }
        val focusGenres: () -> Boolean = {
            if (gridShowing && genreController.itemCount > 0) {
                scope.launch { genreController.focusIndex(genreController.currentIndex) }
                lastSearchArea = 1
                navFocusHeld = false
                true
            } else false
        }
        val yearSupported = activeGenre == null && source.supportsSearchYearFilter
        val handled = when {
            activeGenre == null && lastSearchArea == 0 -> focusField()
            activeGenre == null && lastSearchArea == 1 && gridShowing -> focusGenres()
            activeGenre == null && lastSearchArea == 4 && yearSupported -> focusYear()
            activeGenre != null -> if (results.isNotEmpty() && !loading) focusResults() else focusGenreAnchor()
            results.isNotEmpty() && !loading && !gridShowing -> focusResults()
            gridShowing -> focusGenres()
            else -> focusField()
        }
        if (handled) {
            initialFocusDone = true
            navFocusHeld = false
        } else {
            navFocusHeld = true
        }
        handled
    }
    SideEffect {
        SearchLocalState.lastSearchArea[source.id] = lastSearchArea
        contentReturn?.onReturnFocus = returnFocus
    }

    val genreKeyModifier = remember(
        source.id, currentNavFocus, fieldFocus, genreController, scope, genreColumns,
    ) {
        Modifier.directionKeyHandlerWithRepeat { key, repeat ->
            val count = genreController.itemCount
            if (count <= 0) return@directionKeyHandlerWithRepeat true
            val base = genreController.currentIndex.coerceIn(0, count - 1)
            val target = gridMoveTarget(base, count, genreColumns, key)
            if (target >= 0) {
                genreController.focus(target, scope)
            } else if (repeat == 0 && genreController.focusedIndex == base) {
                if (key == Key.DirectionLeft) {
                    genreController.cancelNavigation()
                    navFocusHeld = true
                    currentNavFocus.value()
                } else if (key == Key.DirectionUp) {
                    genreController.cancelNavigation()
                    if (runCatching { fieldFocus.requestFocus() }.getOrDefault(false)) {
                        lastSearchArea = 0
                        navFocusHeld = false
                    }
                }
            }
            true

        }
    }

    val headerTitle = remember(source.id, activeGenre, year, source.supportsGenreYearFilter, I18n.effectiveLanguage) {
        activeGenre?.let { genre ->
            buildString {
                append(t("search.genre_on_source", genre.name, source.displayName))
                if (year != null && source.supportsGenreYearFilter) append(t("search.from_year", year))
            }
        } ?: t("search.search_source", source.displayName)
    }
    val onQueryChange: (String) -> Unit = remember(mem, resultController) {
        { next ->
            query = next
            if (next.isNotBlank()) activeGenre = null
            mem.focusKey = null
            resultController.onItemFocused(0)
            pendingImeFocus = null
            pendingGenreFocus = false
        }
    }
    val onImeAction: () -> Unit = {
        val targetKey = requestKey
        if (targetKey != "none") {
            if (!loading && completedRequestKey == targetKey && error == null && results.isNotEmpty()) {
                pendingImeFocus = null
                val idx = resultRestoreIndex()
                resultController.onItemFocused(idx)
                scope.launch {
                    if (resultController.focusIndex(idx)) {
                        lastSearchArea = 2
                        navFocusHeld = false
                    }
                }
            } else {
                pendingImeFocus = targetKey
            }
        }
    }
    val fieldFocusChanged: (Boolean) -> Unit = remember(source.id) {
        { focused ->
            if (focused) {
                lastSearchArea = 0
                navFocusHeld = false
                pendingGenreFocus = false
            }
        }
    }
    val yearFocusChanged: (Boolean) -> Unit = remember(source.id) {
        { focused ->
            if (focused) {
                lastSearchArea = 4
                navFocusHeld = false
                pendingGenreFocus = false
                pendingImeFocus = null
            }
        }
    }
    val onDirectionKey: (FocusDirection) -> Boolean = remember(
        showingGrid, results, loading, scope, genreController, resultController, currentNavFocus,
        source.id, source.supportsSearchYearFilter, yearFocus, mem,
    ) {
        { direction ->
            when (direction) {
                FocusDirection.Down -> {
                    when {
                        showingGrid -> {
                            genreController.focus(genreController.currentIndex, scope)
                            true
                        }

                        results.isNotEmpty() && !loading -> {
                            val idx = resultRestoreIndex()
                            resultController.onItemFocused(idx)
                            resultController.focus(idx, scope)
                            true
                        }

                        else -> true
                    }
                }

                FocusDirection.Left -> {
                    navFocusHeld = true
                    currentNavFocus.value()
                    true
                }

                FocusDirection.Right -> {
                    if (source.supportsSearchYearFilter) {
                        val ok = runCatching { yearFocus.requestFocus() }.getOrDefault(false)
                        if (ok) {
                            lastSearchArea = 4
                            navFocusHeld = false
                        }
                        true
                    } else false
                }

                FocusDirection.Up -> true
                else -> false
            }
        }
    }
    val yearKeyModifier = remember(
        results, loading, scope, genreController, resultController, currentNavFocus, fieldFocus,
        source.id, showingGrid, source.supportsSearchYearFilter, mem,
    ) {
        Modifier.directionKeyHandler { key ->
            when (key) {
                Key.DirectionLeft -> {
                    val ok = runCatching { fieldFocus.requestFocus() }.getOrDefault(false)
                    if (ok) {
                        lastSearchArea = 0
                        navFocusHeld = false
                    }
                    true
                }

                Key.DirectionDown -> {
                    when {
                        showingGrid -> {
                            genreController.focus(genreController.currentIndex, scope)
                            true
                        }

                        results.isNotEmpty() && !loading -> {
                            val idx = resultRestoreIndex()
                            resultController.onItemFocused(idx)
                            resultController.focus(idx, scope)
                            true
                        }

                        else -> true
                    }
                }

                Key.DirectionUp -> true
                Key.DirectionRight -> false
                else -> false
            }
        }
    }

    KawaBackground {
        Column(Modifier.fillMaxSize().padding(horizontal = if (portrait) 16.dp else 40.dp)) {
            Spacer(Modifier.height(if (portrait) 12.dp else 22.dp))
            Text(
                text = headerTitle,
                color = Palette.Text,
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(if (portrait) 10.dp else if (activeGenre != null) 24.dp else 14.dp))

            if (activeGenre == null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TvTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        placeholder = t("search.title_hint"),
                        modifier = Modifier.weight(1f),
                        focusRequester = fieldFocus,
                        imeAction = ImeAction.Search,
                        onImeAction = onImeAction,
                        textStyle = MaterialTheme.typography.titleLarge,
                        maxLength = 40,
                        onFocused = fieldFocusChanged,
                        onDirectionKey = onDirectionKey,
                    )
                    if (source.supportsSearchYearFilter) {
                        Spacer(Modifier.width(if (portrait) 8.dp else 12.dp))
                        YearFilterButton(
                            year = year,
                            onClick = { showYearPicker = true },
                            focusRequester = yearFocus,
                            onFocusChanged = yearFocusChanged,
                            modifier = yearKeyModifier,
                            matchField = true,
                            compact = portrait,
                        )
                    }
                }

                Spacer(Modifier.height(if (portrait) 10.dp else 16.dp))
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .then(
                        if (activeGenre != null) {
                            Modifier
                                .onFocusChanged { genreAnchorFocused = it.isFocused }
                                .focusRequester(genreAnchorFocus)
                                .focusable()
                                .directionKeyHandler { key ->
                                    if (!genreAnchorFocused) return@directionKeyHandler false
                                    when (key) {
                                        Key.DirectionLeft -> {
                                            navFocusHeld = true
                                            currentNavFocus.value()
                                            true
                                        }

                                        Key.DirectionDown -> {
                                            if (results.isNotEmpty() && !loading) {
                                                val idx = resultRestoreIndex()
                                                resultController.onItemFocused(idx)
                                                resultController.focus(idx, scope)
                                            }
                                            true
                                        }

                                        Key.DirectionUp -> true
                                        else -> false
                                    }
                                }
                        } else {
                            Modifier
                        }
                    ),
            ) {
                when {
                    showingGrid -> CompositionLocalProvider(LocalManagedFocusScroll provides true) {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(genreColumns),
                            state = genreController.state,
                            modifier = Modifier
                                .fillMaxSize()
                                .then(rememberGenreEdgeFade(genreController.state)),
                            horizontalArrangement = GenreGridHArrangement,
                            verticalArrangement = GenreGridVArrangement,
                            contentPadding = PaddingValues(top = 2.dp, bottom = 32.dp + dockPadding),
                        ) {
                            itemsIndexed(
                                genres,
                                key = GenreItemKey,
                                contentType = GenreItemContentType,
                            ) { index, genre ->
                                val tileClick = remember(genre, mem, resultController) {
                                    {
                                        mem.focusKey = null
                                        resultController.onItemFocused(0)
                                        results = emptyList()
                                        hasSearched = false
                                        error = null
                                        loading = true
                                        pendingGenreFocus = true
                                        pendingImeFocus = null
                                        lastSearchArea = 2
                                        navFocusHeld = false
                                        activeGenre = genre
                                    }
                                }
                                val tileFocus = remember(source.id, index, genreController) {
                                    {
                                        genreController.onItemFocused(index)
                                        lastSearchArea = 1
                                        navFocusHeld = false
                                    }
                                }
                                Box(genreKeyModifier) {
                                    CategoryTile(
                                        name = genre.name,
                                        compact = portrait,
                                        onClick = tileClick,
                                        focusRequester = genreController.requester(index),
                                        onFocus = tileFocus,
                                    )
                                }
                            }
                        }
                    }

                    else -> when {
                        loading && results.isEmpty() -> LoadingBox(
                            label = if (activeGenre != null) t("search.loading_category") else t("search.searching"),
                        )

                        error != null -> ErrorBox(message = error ?: "", onRetry = retry)
                        results.isEmpty() -> {
                            if (hasSearched) EmptyBox(t("search.no_results"))
                        }

                        else -> BoxWithConstraints(Modifier.fillMaxSize()) {
                            val spacing = if (portrait) 12.dp else 16.dp
                            val columns = if (portrait) {
                                responsiveGridColumns(maxWidth, spacing, minColumns = 2)
                            } else {
                                responsiveGridColumns(maxWidth, spacing)
                            }
                            resultController.columns = columns
                            val resultItemKeyModifier = remember(
                                source.id, activeGenre, currentNavFocus, fieldFocus, resultController, scope,
                                results.size, loadMoreIndex, columns,
                            ) {
                                Modifier.directionKeyHandlerWithRepeat { key, repeat ->
                                    val count = resultController.itemCount
                                    val base = resultController.currentIndex.coerceIn(0, (count - 1).coerceAtLeast(0))
                                    val target = gridMoveTarget(base, results.size, columns, key, loadMoreIndex)
                                    if (target >= 0) {
                                        resultController.focus(target, scope)
                                    } else if (repeat == 0 && resultController.focusedIndex == base) {
                                        if (key == Key.DirectionLeft) {
                                            resultController.cancelNavigation()
                                            navFocusHeld = true
                                            currentNavFocus.value()
                                        } else if (key == Key.DirectionUp && activeGenre == null && base < results.size) {
                                            resultController.cancelNavigation()
                                            if (runCatching { fieldFocus.requestFocus() }.getOrDefault(false)) {
                                                lastSearchArea = 0
                                                navFocusHeld = false
                                            }
                                        }
                                    }
                                    true

                                }
                            }
                            val cardWidth = (maxWidth - spacing * (columns - 1)) / columns
                            val cardHeight = cardWidth * 1.5f
                            val hPad = cardWidth * 0.025f + 2.dp
                            val vPad = cardHeight * 0.025f + 2.dp
                            CompositionLocalProvider(LocalManagedFocusScroll provides true) {
                                LazyVerticalGrid(
                                    columns = GridCells.Fixed(columns),
                                    state = resultController.state,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .layout { measurable, constraints ->
                                            val extra = hPad.roundToPx()
                                            val width = constraints.maxWidth + extra * 2
                                            val placeable = measurable.measure(
                                                constraints.copy(minWidth = width, maxWidth = width)
                                            )
                                            layout(constraints.maxWidth, placeable.height) {
                                                placeable.place(-extra, 0)
                                            }
                                        }
                                        .then(
                                            rememberSoftEdgeFade(
                                                resultController.state,
                                                top = 16.dp,
                                                bottom = 32.dp
                                            )
                                        ),
                                    horizontalArrangement = Arrangement.spacedBy(spacing),
                                    verticalArrangement = Arrangement.spacedBy(16.dp),
                                    contentPadding = PaddingValues(
                                        start = hPad,
                                        end = hPad,
                                        top = vPad,
                                        bottom = vPad + 24.dp + dockPadding,
                                    ),
                                ) {
                                    itemsIndexed(
                                        results,
                                        key = ResultItemKey,
                                        contentType = ResultItemContentType,
                                    ) { index, item ->
                                        val key = remember(item) { itemKey(item) }
                                        val itemClick = remember(item, currentOnOpenDetail) {
                                            { currentOnOpenDetail.value.invoke(item) }
                                        }
                                        val itemLongClick = remember(item) {
                                            {
                                                actionItem = item
                                                actionItemEntry = Store.continueEntryFor(item.sourceId, item.id)
                                            }
                                        }
                                        val itemFocus = remember(source.id, key, index, mem, resultController) {
                                            { focused: Boolean ->
                                                if (focused) {
                                                    mem.focusKey = key
                                                    resultController.onItemFocused(index)
                                                    lastSearchArea = 2
                                                    navFocusHeld = false
                                                    pendingGenreFocus = false
                                                }
                                            }
                                        }
                                        Box(resultItemKeyModifier) {
                                            Column(Modifier.width(cardWidth)) {
                                                PosterCard(
                                                    item = item,
                                                    onClick = itemClick,
                                                    modifier = Modifier,
                                                    focusRequester = resultController.requester(index),
                                                    onFocus = itemFocus,
                                                    onLongClick = itemLongClick,
                                                    width = cardWidth,
                                                    height = cardHeight,
                                                )
                                                Spacer(Modifier.height(10.dp))
                                                Text(
                                                    text = item.title,
                                                    color = Palette.Secondary,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 2.dp),
                                                )
                                            }
                                        }
                                    }
                                    if (loadMoreAvailable) {
                                        item(
                                            key = "loadMore",
                                            span = { GridItemSpan(maxLineSpan) },
                                            contentType = "loadMore",
                                        ) {
                                            LoadMoreRow(
                                                loading = loadingMore,
                                                error = loadMoreError,
                                                onLoadMore = loadMore,
                                                focusRequester = if (loadMoreIndex >= 0) {
                                                    resultController.requester(loadMoreIndex)
                                                } else null,
                                                onFocusChanged = { focused ->
                                                    loadMoreFocused = focused
                                                    if (focused) {
                                                        if (loadMoreIndex >= 0) {
                                                            resultController.onItemFocused(loadMoreIndex)
                                                        }
                                                        lastSearchArea = 2
                                                        navFocusHeld = false
                                                        pendingGenreFocus = false
                                                    }
                                                },
                                                onLeft = {
                                                    resultController.cancelNavigation()
                                                    navFocusHeld = true
                                                    currentNavFocus.value()
                                                },
                                                onUp = {
                                                    if (results.isNotEmpty()) {
                                                        val targetIndex = results.lastIndex
                                                        val targetKey = itemKey(results[targetIndex])
                                                        mem.focusKey = targetKey
                                                        lastSearchArea = 2
                                                        navFocusHeld = false
                                                        resultController.focus(targetIndex, scope)
                                                    }
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                            if (loading) {
                                CircularProgressIndicator(
                                    color = Palette.AccentHigh,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(top = 8.dp, end = 8.dp)
                                        .size(22.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    val menuItem = actionItem
    if (menuItem != null) {
        val menuFavorite = Store.isFavorite(menuItem.sourceId, menuItem.id)
        val closeMenu: () -> Unit = {
            actionItem = null
            actionItemEntry = null
            scope.launch {
                withFrameNanos { }
                val idx = resultRestoreIndex()
                resultController.onItemFocused(idx)
                resultController.focusIndex(idx)
            }
        }
        MediaActionMenu(
            title = menuItem.title,
            isMovie = menuItem.kind == MediaKind.MOVIE,
            canRemoveFromContinue = actionItemEntry != null,
            isFavorite = menuFavorite,
            onOpenOverview = {
                actionItem = null
                actionItemEntry = null
                currentOnOpenDetail.value.invoke(menuItem)
            },
            onToggleFavorite = {
                toggleFavoriteWithToast(menuItem, menuFavorite)
                closeMenu()
            },
            onRemoveFromContinue = {
                actionItemEntry?.let { Store.removeFromContinueWatching(it) }
                actionItem = null
                actionItemEntry = null
                scope.launch {
                    withFrameNanos { }
                    val idx = resultRestoreIndex()
                    resultController.onItemFocused(idx)
                    resultController.focusIndex(idx)
                }
            },
            onDismiss = closeMenu,
        )
    }

    if (showYearPicker) {
        YearPickerDialog(
            selectedYear = year,
            onSelect = { selected ->
                year = selected
                showYearPicker = false
                mem.focusKey = null
                resultController.onItemFocused(0)
                pendingGenreFocus = false
                pendingImeFocus = null
                lastSearchArea = 4
                navFocusHeld = false
                scope.launch {
                    if (!requestFocusNow(yearFocus, attempts = 12)) {
                        if (requestFocusNow(fieldFocus, attempts = 12)) lastSearchArea = 0
                    } else {
                        lastSearchArea = 4
                    }
                }
            },
            onDismiss = {
                showYearPicker = false
                lastSearchArea = 4
                navFocusHeld = false
                scope.launch {
                    if (!requestFocusNow(yearFocus, attempts = 12)) {
                        if (requestFocusNow(fieldFocus, attempts = 12)) lastSearchArea = 0
                    } else {
                        lastSearchArea = 4
                    }
                }
            },
        )
    }
}
