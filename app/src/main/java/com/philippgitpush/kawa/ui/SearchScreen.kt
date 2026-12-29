package com.philippgitpush.kawa.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed as lazyItemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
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
private const val YEAR_PICKER_MIN_YEAR = 1950

/** Local restoration of the last focused search area across SearchScreen remounts. */
private object SearchLocalState {
    val lastSearchArea = HashMap<String, Int>()
}

internal fun resetSearchNavigationMemory() {
    UiCache.searchMemories.clear()
    SearchLocalState.lastSearchArea.clear()
}

private fun itemKey(item: MediaSummary): String = item.sourceId + "|" + item.id

private val CategoryShape = RoundedCornerShape(14.dp)
private val ResultShape = RoundedCornerShape(10.dp)
private val YearDialogShape = RoundedCornerShape(16.dp)
private val YearMenuShape = RoundedCornerShape(8.dp)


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
    val mem = remember(source.id) { UiCache.searchMemories.getOrPut(source.id) { SearchMemory() } }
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
            when (key) {
                Key.DirectionLeft -> {
                    if (base % genreColumns == 0) {
                        if (genreController.focusedIndex == base && repeat == 0) {
                            genreController.cancelNavigation()
                            navFocusHeld = true
                            currentNavFocus.value()
                        }
                    } else {
                        genreController.focus(base - 1, scope)
                    }
                    true
                }

                Key.DirectionRight -> {
                    if (base % genreColumns != genreColumns - 1 && base + 1 < count) genreController.focus(
                        base + 1,
                        scope
                    )
                    true
                }

                Key.DirectionUp -> {
                    if (base < genreColumns) {
                        if (genreController.focusedIndex == base && repeat == 0) {
                            genreController.cancelNavigation()
                            val ok = runCatching { fieldFocus.requestFocus() }.getOrDefault(false)
                            if (ok) {
                                lastSearchArea = 0
                                navFocusHeld = false
                            }
                        }
                    } else {
                        genreController.focus(base - genreColumns, scope)
                    }
                    true
                }

                Key.DirectionDown -> {
                    if (base + genreColumns < count) genreController.focus(base + genreColumns, scope)
                    true
                }

                else -> false
            }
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
                                    when (key) {
                                        Key.DirectionLeft -> {
                                            if (base >= results.size || base % columns == 0) {
                                                if (resultController.focusedIndex == base && repeat == 0) {
                                                    resultController.cancelNavigation()
                                                    navFocusHeld = true
                                                    currentNavFocus.value()
                                                }
                                            } else {
                                                resultController.focus(base - 1, scope)
                                            }
                                            true
                                        }

                                        Key.DirectionRight -> {
                                            if (base < results.size && base % columns != columns - 1 && base + 1 < results.size) {
                                                resultController.focus(base + 1, scope)
                                            }
                                            true
                                        }

                                        Key.DirectionUp -> {
                                            when {
                                                base >= results.size -> {
                                                    if (results.isNotEmpty()) resultController.focus(
                                                        results.lastIndex,
                                                        scope
                                                    )
                                                }

                                                base < columns -> {
                                                    if (activeGenre == null && resultController.focusedIndex == base && repeat == 0) {
                                                        resultController.cancelNavigation()
                                                        val ok =
                                                            runCatching { fieldFocus.requestFocus() }.getOrDefault(false)
                                                        if (ok) {
                                                            lastSearchArea = 0
                                                            navFocusHeld = false
                                                        }
                                                    }
                                                }

                                                else -> resultController.focus(base - columns, scope)
                                            }
                                            true
                                        }

                                        Key.DirectionDown -> {
                                            if (base < results.size) {
                                                val next = base + columns
                                                if (next < results.size) {
                                                    resultController.focus(next, scope)
                                                } else if (loadMoreIndex >= 0) {
                                                    resultController.focus(loadMoreIndex, scope)
                                                }
                                            }
                                            true
                                        }

                                        else -> false
                                    }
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

@Composable
private fun YearFilterButton(
    year: Int?,
    onClick: () -> Unit,
    focusRequester: FocusRequester?,
    onFocusChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    matchField: Boolean = false,
    compact: Boolean = false,
) {
    val fieldHeight = if (matchField) {
        val lineHeight = with(LocalDensity.current) {
            MaterialTheme.typography.titleLarge.lineHeight.toDp()
        }
        lineHeight + FieldVerticalPadding * 2
    } else {
        46.dp
    }
    SecondaryButton(
        text = if (year == null) t("search.year_all") else t("search.year_value", year),
        onClick = onClick,
        icon = KawaIcons.Selector,
        modifier = modifier,
        focusRequester = focusRequester,
        onFocusChanged = onFocusChanged,
        height = fieldHeight,
        shape = if (matchField) FieldShape else RoundedCornerShape(8.dp),
        contentPaddingHorizontal = if (compact) 10.dp else if (matchField) 18.dp else 22.dp,
    )
}

@Composable
private fun LoadMoreRow(
    loading: Boolean,
    error: String?,
    onLoadMore: () -> Unit,
    focusRequester: FocusRequester? = null,
    onFocusChanged: (Boolean) -> Unit = {},
    onLeft: () -> Unit = {},
    onUp: () -> Unit = {},
) {
    val keyModifier = remember(onLeft, onUp) {
        Modifier.directionKeyHandlerWithRepeat { key, repeat ->
            when (key) {
                Key.DirectionLeft -> {
                    if (repeat == 0) onLeft()
                    true
                }

                Key.DirectionRight -> true
                Key.DirectionUp -> {
                    onUp()
                    true
                }

                Key.DirectionDown -> true
                else -> false
            }
        }
    }
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 8.dp).then(keyModifier),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (error != null) {
            Text(
                text = error,
                color = Palette.Negative,
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
            )
        }
        TvClickable(
            onClick = { if (!loading) onLoadMore() },
            modifier = Modifier.height(46.dp),
            focusRequester = focusRequester,
            onFocusChanged = onFocusChanged,
        ) { focused ->
            val shape = ResultShape
            Row(
                modifier = Modifier
                    .height(46.dp)
                    .clip(shape)
                    .background(if (focused) Palette.RaisedHigh else Palette.Raised.copy(alpha = 0.88f))
                    .border(
                        width = if (focused) 2.dp else 1.dp,
                        color = if (focused) Palette.FocusRing else Palette.HairlineStrong,
                        shape = shape,
                    )
                    .padding(horizontal = 22.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (loading) {
                    CircularProgressIndicator(
                        color = Palette.AccentHigh,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Text(
                    text = when {
                        loading -> t("search.loading_more")
                        error != null -> t("common.try_again")
                        else -> t("search.load_more")
                    },
                    color = Palette.Text,
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

@Composable
private fun YearPickerDialog(
    selectedYear: Int?,
    onSelect: (Int?) -> Unit,
    onDismiss: () -> Unit,
) {
    val maxYear = remember {
        java.util.Calendar.getInstance().get(java.util.Calendar.YEAR) + 1
    }
    val years: List<Int?> = remember(maxYear) {
        listOf<Int?>(null) + (maxYear downTo YEAR_PICKER_MIN_YEAR).toList()
    }
    val selectedIndex = remember(selectedYear, years) {
        years.indexOf(selectedYear).takeIf { it >= 0 } ?: 0
    }
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = (selectedIndex - 3).coerceAtLeast(0)
    )
    val itemFocus = remember(years) { List(years.size) { FocusRequester() } }
    var currentFocusIndex by remember { mutableIntStateOf(selectedIndex) }
    val scope = rememberCoroutineScope()
    val keyModifier = remember(scope, listState, itemFocus, years) {
        fun focusYear(target: Int) {
            val clamped = target.coerceIn(0, years.lastIndex)
            currentFocusIndex = clamped
            scope.launch {
                val visible = listState.layoutInfo.visibleItemsInfo.any { it.index == clamped }
                if (!visible) {
                    try {
                        listState.scrollToItem(clamped)
                    } catch (_: Throwable) {
                    }
                    withFrameNanos { }
                }
                repeat(12) {
                    val ok = try {
                        itemFocus[clamped].requestFocus()
                    } catch (_: Throwable) {
                        false
                    }
                    if (ok) return@launch
                    withFrameNanos { }
                }
            }
        }
        Modifier.directionKeyHandler { key ->
            when (key) {
                Key.DirectionDown -> {
                    focusYear(currentFocusIndex + 1)
                    true
                }

                Key.DirectionUp -> {
                    focusYear(currentFocusIndex - 1)
                    true
                }

                Key.DirectionLeft, Key.DirectionRight -> true
                else -> false
            }
        }
    }
    LaunchedEffect(Unit) {
        val requester = itemFocus[selectedIndex]
        if (!requestFocusRetry(requester, attempts = 12, delayMs = 60)) {
            requestFocusNow(requester, attempts = 16)
        }
    }
    Dialog(
        onDismissRequest = {
            onDismiss()
        },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        ProvideKawaDensity {
            ModalBackdrop(
                onDismiss = onDismiss,
                scrimColor = Palette.Deep.copy(alpha = 0.72f),
            ) { panelModifier ->
                Column(
                    modifier = panelModifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 44.dp, bottom = 36.dp)
                        .width(430.dp)
                        .clip(YearDialogShape)
                        .background(Palette.Deep.copy(alpha = 0.97f))
                        .border(1.dp, Palette.HairlineStrong, YearDialogShape)
                        .padding(14.dp),
                ) {
                    Text(
                        text = t("search.release_year"),
                        color = Palette.Muted,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 420.dp)
                            .then(rememberSoftEdgeFade(listState, top = 24.dp, bottom = 28.dp))
                            .then(keyModifier),
                        contentPadding = PaddingValues(bottom = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        lazyItemsIndexed(
                            years,
                            key = { _, value -> value?.toString() ?: "all" },
                            contentType = { _, _ -> "year" },
                        ) { index, value ->
                            val selected = value == selectedYear
                            val label = value?.toString() ?: t("search.all_years")
                            TvClickable(
                                onClick = { onSelect(value) },
                                modifier = Modifier.fillMaxWidth(),
                                focusRequester = itemFocus[index],
                                onFocusChanged = { focused -> if (focused) currentFocusIndex = index },
                            ) { focused ->
                                val shape = YearMenuShape
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(shape)
                                        .background(
                                            if (focused) Palette.RaisedHigh.copy(alpha = 0.9f)
                                            else Color.Transparent
                                        )
                                        .then(
                                            if (focused) Modifier.border(2.dp, Palette.FocusRing, shape)
                                            else Modifier
                                        )
                                        .padding(horizontal = 12.dp, vertical = 13.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Text(
                                        text = label,
                                        color = if (focused || selected) Palette.Text else Palette.Secondary,
                                        style = MaterialTheme.typography.titleMedium,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                    )
                                    if (selected) {
                                        Icon(
                                            imageVector = KawaIcons.Check,
                                            contentDescription = t("common.selected"),
                                            tint = if (focused) Color.White else Palette.Accent,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}


@Composable
private fun rememberGenreEdgeFade(
    state: LazyGridState,
    top: Dp = 24.dp,
    bottom: Dp = 36.dp,
): Modifier {
    val background = KawaTheme.colors.background
    val fadeTop = remember(state) {
        derivedStateOf { state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > 0 }
    }
    val fadeBottom = remember(state) {
        derivedStateOf { state.canScrollForward }
    }
    return remember(state, background, top, bottom) {
        Modifier.drawWithContent {
            drawContent()
            val h = size.height
            if (h <= 1f) return@drawWithContent
            val topPx = if (fadeTop.value) top.toPx().coerceAtMost(h) else 0f
            val bottomPx = if (fadeBottom.value) bottom.toPx().coerceAtMost(h) else 0f
            if (topPx > 0f) {
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(background, background.copy(alpha = 0f)),
                        startY = 0f,
                        endY = topPx,
                    ),
                    topLeft = Offset.Zero,
                    size = Size(size.width, topPx),
                )
            }
            if (bottomPx > 0f) {
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(background.copy(alpha = 0f), background),
                        startY = h - bottomPx,
                        endY = h,
                    ),
                    topLeft = Offset(0f, h - bottomPx),
                    size = Size(size.width, bottomPx),
                )
            }
        }
    }
}

@Composable
private fun CategoryTile(
    name: String,
    compact: Boolean,
    onClick: () -> Unit,
    focusRequester: FocusRequester?,
    onFocus: (() -> Unit)? = null,
) {
    val brush = remember(name) {
        val color = tagColor(name)
        Brush.linearGradient(listOf(color, color.copy(alpha = 0.76f)))
    }
    val focusChanged: (Boolean) -> Unit = remember(onFocus) {
        { focused -> if (focused) onFocus?.invoke() }
    }
    TvClickable(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().height(if (compact) 64.dp else 84.dp),
        focusRequester = focusRequester,
        onFocusChanged = focusChanged,
    ) { focused ->
        val scale = animateFloatAsState(if (focused) 1.025f else 1f, tween(110), label = "genreScale")
        val shape = CategoryShape
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale.value
                    scaleY = scale.value
                }
                .clip(shape)
                .background(brush)
                .border(
                    width = if (focused) 3.dp else 1.dp,
                    color = if (focused) Palette.FocusRing else Color.White.copy(alpha = 0.14f),
                    shape = shape,
                )
                .padding(horizontal = if (compact) 8.dp else 18.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = name,
                color = Color.White,
                style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = if (compact) 2 else 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }
}
