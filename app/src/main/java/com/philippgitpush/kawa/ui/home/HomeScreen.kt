package com.philippgitpush.kawa.ui

import android.content.res.Configuration
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.philippgitpush.kawa.KawaApp
import com.philippgitpush.kawa.data.AppUpdater
import com.philippgitpush.kawa.data.ErrorReports
import com.philippgitpush.kawa.data.HomeFeed
import com.philippgitpush.kawa.data.HomeRow
import com.philippgitpush.kawa.data.KawaUpdate
import com.philippgitpush.kawa.data.MediaKind
import com.philippgitpush.kawa.data.MediaSummary
import com.philippgitpush.kawa.data.Net
import com.philippgitpush.kawa.data.ProgressEntry
import com.philippgitpush.kawa.data.ServerCache
import com.philippgitpush.kawa.data.Sources
import com.philippgitpush.kawa.data.Store
import com.philippgitpush.kawa.data.pickPreferredServer
import com.philippgitpush.kawa.data.runCatchingSafe
import com.philippgitpush.kawa.data.t
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val FEED_TTL_MS = 30 * 60 * 1000L
private const val UpdateRowKey = "update"

private val EmptyFeed = HomeFeed(emptyList(), emptyList())

private val FeedRowKey: (HomeRow) -> Any = { it.title }
private val FeedRowContentType: (HomeRow) -> Any? = { "feedRow" }

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    activeSourceId: String,
    dockPadding: Dp = 0.dp,
    onOpenDetail: (MediaSummary) -> Unit,
    onOpenPlayer: (Route.Player) -> Unit,
    onOpenSourcesSettings: () -> Unit,
) {
    val portrait = usePortraitScreenLayout()
    val sourceRevision = Sources.revision
    val enabledSources = remember(sourceRevision) { Sources.enabled }
    if (enabledSources.isEmpty()) {
        NoSourcesState(onOpenSourcesSettings = onOpenSourcesSettings)
        return
    }
    val source = remember(activeSourceId, sourceRevision) {
        Sources.byId(activeSourceId)?.takeIf { Sources.isEnabled(it.id) } ?: enabledSources.first()
    }

    fun freshFeed() = UiCache.feeds[source.id]?.takeIf {
        System.currentTimeMillis() - it.fetchedAt in 0L until FEED_TTL_MS
    }?.feed

    var feed by remember(source.id) { mutableStateOf(freshFeed()) }
    var loading by remember(source.id) { mutableStateOf(feed == null) }
    var error by remember(source.id) { mutableStateOf<String?>(null) }
    var reloadKey by remember(source.id) { mutableStateOf(0) }
    var continueRevision by remember { mutableStateOf(0) }
    val update by AppUpdater.available.collectAsState()
    var updateDialog by remember { mutableStateOf<KawaUpdate?>(null) }
    val updateFocus = remember { FocusRequester() }
    val continueEntries = remember(continueRevision, sourceRevision) { Store.continueWatching().take(12) }
    var actionEntry by remember { mutableStateOf<ProgressEntry?>(null) }
    var actionMedia by remember { mutableStateOf<MediaSummary?>(null) }
    var actionMediaEntry by remember { mutableStateOf<ProgressEntry?>(null) }
    var pendingContinueFocus by remember { mutableStateOf<ContinueFocusTarget?>(null) }
    val scope = rememberCoroutineScope()
    var resumeBusy by remember { mutableStateOf(false) }
    var resumeError by remember { mutableStateOf<String?>(null) }
    var resumeEntry by remember { mutableStateOf<ProgressEntry?>(null) }

    val listState = remember(source.id) {
        NavigationMemory.homeListStates.getOrPut(source.id) {
            LazyListState(
                cacheWindow = LazyLayoutCacheWindow(ahead = 200.dp, behind = 200.dp)
            )
        }
    }
    val rowControllers = remember(source.id) { mutableMapOf<String, RowFocusController>() }
    val verticalScroller = remember(listState) { RetargetableScroller(listState) }
    val pendingRow = remember(source.id) { PendingRowKey() }
    val rowHeights = remember(source.id) { mutableMapOf<String, Int>() }
    val density = LocalDensity.current
    val landscapeCovers = isLandscapeCover(source.id)
    val feedRowHeightPx = remember(density, landscapeCovers) {
        with(density) { (if (landscapeCovers) 230.dp else 330.dp).roundToPx() }
    }
    val continueRowHeightPx = remember(density) { with(density) { 224.dp.roundToPx() } }
    val updateRowHeightPx = remember(density) { with(density) { 100.dp.roundToPx() } }
    val startTarget = remember(source.id) { NavigationMemory.homeFocus[source.id] }
    var fallbackToFirst by remember(source.id) { mutableStateOf(false) }
    var started by remember(source.id) { mutableStateOf(false) }
    var initialFocusRetries by remember(source.id) { mutableStateOf(0) }
    var leftToNav by remember(source.id) { mutableStateOf(false) }
    var contentHasFocus by remember(source.id) { mutableStateOf(false) }

    val appNavFocus = LocalFocusActiveNavTab.current
    val continueMemoryKey = remember(source.id) { "${source.id}|continue" }
    val currentContinueEntries = rememberUpdatedState(continueEntries)
    val resolveContinueIndex: (Int) -> Int = remember(continueMemoryKey, currentContinueEntries) {
        { fallback ->
            val list = currentContinueEntries.value
            val storedKey = continueFocusKeys[continueMemoryKey]
            val byKey = storedKey?.let { key -> list.indexOfFirst { it.key == key } } ?: -1
            val resolved = if (byKey >= 0) byKey else fallback
            resolved.coerceIn(0, (list.size - 1).coerceAtLeast(0))
        }
    }
    val homeFocusJob = remember { mutableStateOf<Job?>(null) }
    val focusNavRail: () -> Unit = remember(appNavFocus, source.id, rowControllers, verticalScroller) {
        {
            homeFocusJob.value?.cancel()
            rowControllers.values.forEach { it.cancelNavigation() }
            leftToNav = true
            appNavFocus()
        }
    }

    // Stable callbacks: rows and the menu keep the same lambda identities across
    // recompositions, so unrelated state changes do not invalidate every visible row.
    val currentOnOpenDetail = rememberUpdatedState(onOpenDetail)
    val currentOnOpenPlayer = rememberUpdatedState(onOpenPlayer)
    val openDetail: (MediaSummary) -> Unit = remember { { media -> currentOnOpenDetail.value(media) } }
    val openActionMenu: (ProgressEntry) -> Unit = remember { { entry -> actionEntry = entry } }
    val openMediaMenu: (MediaSummary) -> Unit = remember {
        { media ->
            actionMedia = media
            actionMediaEntry = Store.continueEntryFor(media.sourceId, media.id)
        }
    }

    val orderedKeys = remember(feed, continueEntries, update) {
        buildList {
            if (update != null) add(UpdateRowKey)
            val currentFeed = feed
            if (currentFeed != null) {
                if (continueEntries.isNotEmpty()) add("continue")
                currentFeed.rows.forEach { add(it.title) }
            }
        }
    }
    val currentOrderedKeys = rememberUpdatedState(orderedKeys)

    val verticalDelta: () -> Float = remember(
        listState, rowHeights, pendingRow, currentOrderedKeys, feedRowHeightPx, continueRowHeightPx, updateRowHeightPx,
    ) {
        {
            val keys = currentOrderedKeys.value
            val targetKey = pendingRow.key
            val targetPos = if (targetKey != null) keys.indexOf(targetKey) else -1
            val info = listState.layoutInfo
            val visible = info.visibleItemsInfo
            if (targetPos < 0 || visible.isEmpty()) {
                0f
            } else {
                visible.forEach { item ->
                    keys.getOrNull(item.index)?.let { key -> rowHeights[key] = item.size }
                }
                fun heightAt(pos: Int): Int {
                    val key = keys.getOrNull(pos)
                    return rowHeights[key] ?: when (key) {
                        "continue" -> continueRowHeightPx
                        UpdateRowKey -> updateRowHeightPx
                        else -> feedRowHeightPx
                    }
                }

                val span = info.viewportEndOffset - info.viewportStartOffset
                val targetVisible = visible.firstOrNull { it.index == targetPos }
                val height = targetVisible?.size ?: heightAt(targetPos)
                val centeredOffset = info.viewportStartOffset + ((span - height) / 2)
                val targetTop: Int
                if (targetVisible != null) {
                    targetTop = targetVisible.offset
                } else {
                    val anchor = visible.lastOrNull { it.index < targetPos } ?: visible.first()
                    if (anchor.index < targetPos) {
                        var top = anchor.offset + anchor.size
                        var i = anchor.index + 1
                        while (i < targetPos) {
                            top += heightAt(i)
                            i++
                        }
                        targetTop = top
                    } else {
                        var top = anchor.offset
                        var i = targetPos
                        while (i < anchor.index) {
                            top -= heightAt(i)
                            i++
                        }
                        targetTop = top
                    }
                }
                (targetTop - centeredOffset).toFloat()
            }
        }
    }

    val focusRowAt: suspend (String, Int, Int) -> Boolean =
        remember(listState, rowControllers, verticalScroller, verticalDelta, updateFocus, scope) {
            { rowKey, _, itemIndex ->
                pendingRow.key = rowKey
                verticalScroller.drive(scope, verticalDelta)
                if (rowKey == UpdateRowKey) {
                    rowControllers.values.forEach { it.cancelNavigation() }
                    requestFocusNow(updateFocus, attempts = 60)
                } else {
                    var tries = 0
                    while (tries < 60 && !rowControllers.containsKey(rowKey)) {
                        withFrameNanos { }
                        tries++
                    }
                    val controller = rowControllers[rowKey]
                    if (controller == null) {
                        false
                    } else {
                        rowControllers.forEach { (key, rowController) ->
                            if (key != rowKey) rowController.cancelNavigation()
                        }
                        controller.focus(itemIndex, scope)
                        true
                    }
                }
            }
        }

    val focusHomeRow: (String, Int) -> Boolean =
        remember(scope, focusRowAt, currentOrderedKeys, resolveContinueIndex, appNavFocus) {
            { rowKey, itemIndex ->
                val keys = currentOrderedKeys.value
                if (keys.isEmpty()) {
                    false
                } else {
                    val key = if (rowKey in keys) rowKey else {
                        keys.firstOrNull { it != UpdateRowKey } ?: keys.first()
                    }
                    val rawIndex = if (key == rowKey) itemIndex else 0
                    val index = if (key == "continue") resolveContinueIndex(rawIndex) else rawIndex
                    val pos = keys.indexOf(key)
                    leftToNav = false
                    started = true
                    pendingRow.key = key
                    homeFocusJob.value?.cancel()
                    homeFocusJob.value = scope.launch {
                        val focused = focusRowAt(key, pos, index)
                        if (!focused) {
                            if (pendingRow.key == key) pendingRow.key = null
                            if (!contentHasFocus && !leftToNav) {
                                pendingRow.key = null
                                appNavFocus()
                            }
                        }
                    }
                    true
                }
            }
        }

    val navigateVertical: (String, Int) -> Unit =
        remember(scope, source.id, focusHomeRow, currentOrderedKeys) {
            { fromKey, delta ->
                val keys = currentOrderedKeys.value
                val baseKey = pendingRow.key?.takeIf { it in keys } ?: fromKey
                val pos = keys.indexOf(baseKey)
                if (pos >= 0) {
                    val targetKey = keys.getOrNull(pos + delta)
                    if (targetKey != null) {
                        val remembered = NavigationMemory.homeRowFocus["${source.id}|$targetKey"] ?: 0
                        focusHomeRow(targetKey, remembered)
                    }
                }
            }
        }

    val returnFocus: () -> Boolean =
        remember(source.id, focusHomeRow, currentOrderedKeys, resolveContinueIndex) {
            {
                if (resumeBusy || resumeError != null || actionEntry != null || actionMedia != null) {
                    false
                } else {
                    val keys = currentOrderedKeys.value
                    if (keys.isEmpty()) {
                        false
                    } else {
                        val remembered = NavigationMemory.homeFocus[source.id]
                        val rowKey =
                            if (remembered != null && remembered.rowKey in keys) remembered.rowKey
                            else keys.firstOrNull { it != UpdateRowKey } ?: keys.first()
                        val rawIndex =
                            if (remembered != null && remembered.rowKey == rowKey) remembered.itemIndex else 0
                        val index = if (rowKey == "continue") resolveContinueIndex(rawIndex) else rawIndex
                        leftToNav = false
                        focusHomeRow(rowKey, index)
                    }
                }
            }
        }

    val resume: (ProgressEntry) -> Unit = remember(scope, currentOnOpenPlayer) {
        { entry ->
            if (!resumeBusy) {
                resumeEntry = entry
                resumeBusy = true
                resumeError = null
                scope.launch {
                    runCatchingSafe {
                        val src =
                            Sources.byId(entry.sourceId) ?: error(t("home.source_unavailable"))
                        val media = entry.toSummary()
                        val episode = entry.episode?.let { number ->
                            com.philippgitpush.kawa.data.EpisodeItem(
                                number = number,
                                title = entry.episodeTitle ?: "Episode $number",
                                id = entry.episodeId ?: entry.mediaId,
                            )
                        }
                        val targets = ServerCache.servers(src, media, entry.episodeId ?: entry.mediaId)
                        if (targets.isEmpty()) error(t("common.no_streams_found"))
                        val server = pickPreferredServer(targets)
                        val seasonId = if (entry.episode != null) {
                            entry.episodeId?.substringBeforeLast("/", "")?.takeIf { it.isNotBlank() }
                        } else null
                        Route.Player(
                            media = media,
                            details = null,
                            episode = episode,
                            seasonId = seasonId,
                            seasonNumber = entry.season,
                            servers = targets,
                            server = server,
                            startPositionMs = entry.positionMs,
                        )
                    }.onSuccess {
                        currentOnOpenPlayer.value(it)
                        resumeEntry = null
                    }
                        .onFailure {
                            ErrorReports.report(
                                "open_player",
                                it.message ?: it.javaClass.simpleName,
                                it,
                                mapOf("source" to source.id),
                            )
                            resumeError = it.message ?: t("common.playback_start_failed")
                        }
                    resumeBusy = false
                }
            }
        }
    }

    val closeResumeError: () -> Unit = remember(source.id, continueMemoryKey, currentContinueEntries) {
        {
            val failed = resumeEntry
            resumeEntry = null
            resumeError = null
            if (failed != null) {
                val list = currentContinueEntries.value
                val index = list.indexOfFirst { it.key == failed.key }.takeIf { it >= 0 } ?: 0
                pendingContinueFocus = ContinueFocusTarget(failed.key, index)
            }
        }
    }

    val contentReturn = LocalContentFocusReturn.current
    SideEffect {
        contentReturn?.onReturnFocus = returnFocus
    }

    LaunchedEffect(source.id, reloadKey) {
        if (reloadKey == 0) {
            // Store checks the original save time but doesn't return it; don't renew the TTL here.
            val cached = freshFeed()
                ?: withContext(Dispatchers.IO) { Store.loadFeedCache(source.id, FEED_TTL_MS) }
            if (cached != null) {
                feed = cached
                loading = false
                return@LaunchedEffect
            }
        }
        loading = true
        error = null
        runCatchingSafe { source.home() }
            .onSuccess {
                UiCache.feeds[source.id] = UiCache.CachedFeed(System.currentTimeMillis(), it)
                Store.saveFeedCache(source.id, it)
                feed = it
            }
            .onFailure {
                ErrorReports.report(
                    "home",
                    it.message ?: it.javaClass.simpleName,
                    it,
                    mapOf("source" to source.id),
                )
                val stale = withContext(Dispatchers.IO) { Store.loadFeedCache(source.id, 0) }
                    ?: UiCache.feeds[source.id]?.feed
                if (stale != null) {
                    feed = stale
                } else {
                    error = it.message ?: t("home.load_failed")
                }
            }
        loading = false
    }

    val loadingAnchorFocus = remember { FocusRequester() }
    val noFocusableContent = feed != null && feed?.rows.isNullOrEmpty() && continueEntries.isEmpty()
    LaunchedEffect(loading, feed == null, error != null, noFocusableContent) {
        if (loading && feed == null && error == null) {
            // Keep focus on an invisible content anchor instead of flashing the nav rail.
            requestFocusNow(loadingAnchorFocus, attempts = 16)
        } else if (noFocusableContent) {
            appNavFocus()
        }
    }

    LaunchedEffect(
        feed,
        orderedKeys,
        fallbackToFirst,
        initialFocusRetries,
        resumeBusy,
        resumeError != null,
        actionEntry != null,
    ) {
        if (started || leftToNav) return@LaunchedEffect
        if (resumeBusy || resumeError != null || actionEntry != null) return@LaunchedEffect
        if (feed == null) return@LaunchedEffect
        if (contentHasFocus) {
            started = true
            return@LaunchedEffect
        }
        val keys = orderedKeys
        if (keys.isEmpty()) return@LaunchedEffect
        val target = if (fallbackToFirst) null else startTarget
        val rowKey = target?.rowKey?.takeIf { it in keys && it != UpdateRowKey }
            ?: keys.firstOrNull { it != UpdateRowKey }
            ?: keys.first()
        val pos = keys.indexOf(rowKey)
        val rawIndex = if (target != null && target.rowKey == rowKey) target.itemIndex else 0
        val index = if (rowKey == "continue") resolveContinueIndex(rawIndex) else rawIndex
        if (focusRowAt(rowKey, pos, index)) {
            pendingRow.key = rowKey
            started = true
        } else if (!leftToNav && !started) {
            if (!fallbackToFirst && target != null && rowKey != keys.first()) {
                pendingRow.key = null
                fallbackToFirst = true
            } else if (initialFocusRetries < 12) {
                delay(80)
                initialFocusRetries++
            } else {
                // Never leave focus nowhere: fall back to the active nav tab.
                pendingRow.key = null
                started = true
                appNavFocus()
            }
        }
    }

    LaunchedEffect(continueEntries, pendingContinueFocus) {
        val target = pendingContinueFocus ?: return@LaunchedEffect
        pendingContinueFocus = null
        val list = continueEntries
        if (list.isEmpty()) {
            continueFocusKeys.remove(continueMemoryKey)
            NavigationMemory.homeRowFocus[continueMemoryKey] = 0
            if (orderedKeys.isNotEmpty()) focusHomeRow(orderedKeys.first(), 0)
            return@LaunchedEffect
        }
        val resolved = target.key
            ?.let { key -> list.indexOfFirst { it.key == key } }
            ?.takeIf { it >= 0 }
            ?: target.fallbackIndex.coerceIn(0, list.lastIndex)
        continueFocusKeys[continueMemoryKey] = list[resolved].key
        NavigationMemory.homeFocus[source.id] = HomeFocus("continue", resolved)
        NavigationMemory.homeRowFocus[continueMemoryKey] = resolved
        if (orderedKeys.isNotEmpty()) focusHomeRow("continue", resolved)
    }

    CompositionLocalProvider(LocalFocusActiveNavTab provides focusNavRail) {
        KawaBackground {
            Box(
                Modifier
                    .fillMaxSize()
                    .onFocusChanged { focusState ->
                        val loadingAnchor = loading && feed == null
                        contentHasFocus = focusState.hasFocus && !loadingAnchor
                        if (focusState.hasFocus && !loadingAnchor) leftToNav = false
                    }
            ) {
                when {
                    loading && feed == null -> Box(Modifier.fillMaxSize()) {
                        LoadingBox()
                        Box(
                            Modifier
                                .fillMaxSize()
                                .focusRequester(loadingAnchorFocus)
                                .focusable()
                                .directionKeyHandler { key ->
                                    if (key == Key.DirectionLeft) {
                                        leftToNav = true
                                        appNavFocus()
                                    }
                                    true
                                }
                        )
                    }

                    feed == null && error != null -> HomeErrorState(
                        sourceName = source.displayName,
                        message = error,
                        onRetry = { reloadKey++ },
                        onClearCache = {
                            Net.clearCache()
                            Store.clearFeedCache()
                            Store.clearMetaCache()
                            ServerCache.clear()
                            UiCache.clear()
                            KawaApp.clearImageCaches()
                            reloadKey++
                        },
                    )

                    else -> {
                        val f = feed ?: EmptyFeed
                        CompositionLocalProvider(LocalManagedFocusScroll provides true) {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(
                                    top = if (portrait) 8.dp else 18.dp,
                                    bottom = dockPadding + (if (portrait) 16.dp else 36.dp),
                                ),
                            ) {
                                update?.let { currentUpdate ->
                                    item(key = UpdateRowKey, contentType = "update") {
                                        UpdateBanner(
                                            version = currentUpdate.version,
                                            onUpdateClick = { updateDialog = currentUpdate },
                                            onNavigateDown = { navigateVertical(UpdateRowKey, 1) },
                                            focusRequester = updateFocus,
                                            onFocusChanged = { focused ->
                                                if (focused) {
                                                    pendingRow.key = UpdateRowKey
                                                    NavigationMemory.homeFocus[source.id] = HomeFocus(UpdateRowKey, 0)
                                                }
                                            },
                                        )
                                    }
                                }
                                if (continueEntries.isNotEmpty()) {
                                    item(key = "continue") {
                                        val continueNavigate = remember(navigateVertical) {
                                            { delta: Int -> navigateVertical("continue", delta) }
                                        }
                                        val continueFocus = remember(source.id, continueMemoryKey) {
                                            { index: Int, entryKey: String ->
                                                pendingRow.key = "continue"
                                                NavigationMemory.homeFocus[source.id] = HomeFocus("continue", index)
                                                NavigationMemory.homeRowFocus[continueMemoryKey] = index
                                                continueFocusKeys[continueMemoryKey] = entryKey
                                            }
                                        }
                                        ContinueRow(
                                            sourceId = source.id,
                                            entries = continueEntries,
                                            portrait = portrait,
                                            onClick = resume,
                                            onLongClick = openActionMenu,
                                            controllers = rowControllers,
                                            onNavigateVertical = continueNavigate,
                                            onItemFocus = continueFocus,
                                        )
                                    }
                                }
                                items(
                                    items = f.rows,
                                    key = FeedRowKey,
                                    contentType = FeedRowContentType,
                                ) { row ->
                                    val rowTitle = row.title
                                    val rowNavigate = remember(rowTitle, navigateVertical) {
                                        { delta: Int -> navigateVertical(rowTitle, delta) }
                                    }
                                    val rowItemFocus = remember(source.id, rowTitle) {
                                        val rowKey = "${source.id}|$rowTitle"
                                        { itemIndex: Int ->
                                            pendingRow.key = rowTitle
                                            NavigationMemory.homeFocus[source.id] = HomeFocus(rowTitle, itemIndex)
                                            NavigationMemory.homeRowFocus[rowKey] = itemIndex
                                        }
                                    }
                                    FeedRow(
                                        sourceId = source.id,
                                        row = row,
                                        portrait = portrait,
                                        onClick = openDetail,
                                        onLongClick = openMediaMenu,
                                        controllers = rowControllers,
                                        onNavigateVertical = rowNavigate,
                                        onItemFocus = rowItemFocus,
                                    )
                                }
                                if (f.rows.isEmpty() && continueEntries.isEmpty()) {
                                    item(key = "empty") {
                                        EmptyBox(
                                            message = t("home.no_content_for", source.displayName),
                                            modifier = Modifier.fillMaxWidth().height(280.dp),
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

    if (resumeBusy) {
        Dialog(
            onDismissRequest = {},
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            ProvideKawaDensity {
                val busyFocus = remember { FocusRequester() }
                LaunchedEffect(Unit) {
                    requestFocusNow(busyFocus, attempts = 24)
                }
                ModalBackdrop(
                    onDismiss = null,
                    scrimColor = Palette.Deep.copy(alpha = 0.78f),
                    modifier = Modifier
                        .focusRequester(busyFocus)
                        .onKeyEvent { true }
                        .focusable(),
                    contentAlignment = Alignment.Center,
                ) { _ ->
                    LoadingBox(label = t("stream.preparing"))
                }
            }
        }
    }

    val activeResumeError = resumeError
    if (activeResumeError != null) {
        Dialog(
            onDismissRequest = {
                closeResumeError()
            },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            ProvideKawaDensity {
                ModalBackdrop(
                    onDismiss = closeResumeError,
                    scrimColor = Palette.Deep.copy(alpha = 0.9f),
                    contentAlignment = Alignment.Center,
                ) { panelModifier ->
                    Box(panelModifier) {
                        ErrorBox(
                            message = activeResumeError,
                            onRetry = {
                                val failed = resumeEntry
                                resumeError = null
                                if (failed != null) resume(failed)
                            },
                            onBack = closeResumeError,
                        )
                    }
                }
            }
        }
    }

    val menuMedia = actionMedia
    if (menuMedia != null) {
        val menuFavorite = Store.isFavorite(menuMedia.sourceId, menuMedia.id)
        val closeMenu: () -> Unit = {
            actionMedia = null
            actionMediaEntry = null
            scope.launch {
                withFrameNanos { }
                returnFocus()
            }
        }
        MediaActionMenu(
            title = menuMedia.title,
            isMovie = menuMedia.kind == MediaKind.MOVIE,
            canRemoveFromContinue = actionMediaEntry != null,
            isFavorite = menuFavorite,
            onOpenOverview = {
                actionMedia = null
                actionMediaEntry = null
                openDetail(menuMedia)
            },
            onToggleFavorite = {
                toggleFavoriteWithToast(menuMedia, menuFavorite)
                closeMenu()
            },
            onRemoveFromContinue = {
                actionMediaEntry?.let { Store.removeFromContinueWatching(it) }
                actionMedia = null
                actionMediaEntry = null
                continueRevision++
                scope.launch {
                    withFrameNanos { }
                    returnFocus()
                }
            },
            onDismiss = closeMenu,
        )
    }

    val dialogUpdate = updateDialog
    if (dialogUpdate != null) {
        UpdateDialog(
            update = dialogUpdate,
            onDismiss = {
                updateDialog = null
                scope.launch {
                    withFrameNanos { }
                    returnFocus()
                }
            },
        )
    }

    val menuEntry = actionEntry
    if (menuEntry != null) {
        val menuFavorite = Store.isFavorite(menuEntry.sourceId, menuEntry.mediaId)
        val closeContinueMenu = {
            actionEntry = null
            val index = continueEntries.indexOfFirst { it.key == menuEntry.key }.takeIf { it >= 0 } ?: 0
            pendingContinueFocus = ContinueFocusTarget(menuEntry.key, index)
        }
        ContinueActionMenu(
            entry = menuEntry,
            isFavorite = menuFavorite,
            onOpenOverview = {
                actionEntry = null
                openDetail(menuEntry.toSummary())
            },
            onToggleFavorite = {
                toggleFavoriteWithToast(menuEntry.toSummary(), menuFavorite)
                closeContinueMenu()
            },
            onRemove = {
                val removedIndex = continueEntries.indexOfFirst { it.key == menuEntry.key }
                Store.removeFromContinueWatching(menuEntry)
                if (continueFocusKeys[continueMemoryKey] == menuEntry.key) {
                    continueFocusKeys.remove(continueMemoryKey)
                }
                actionEntry = null
                pendingContinueFocus = ContinueFocusTarget(null, removedIndex.coerceAtLeast(0))
                continueRevision++
            },
            onDismiss = closeContinueMenu,
        )
    }
}
