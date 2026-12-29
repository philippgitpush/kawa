package com.philippgitpush.kawa.ui

import android.content.res.Configuration
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.layout.LazyLayoutCacheWindow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.philippgitpush.kawa.KawaApp
import com.philippgitpush.kawa.data.AppUpdater
import com.philippgitpush.kawa.data.ErrorReports
import com.philippgitpush.kawa.data.HomeFeed
import com.philippgitpush.kawa.data.I18n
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
private val RowContentPadding = PaddingValues(horizontal = 40.dp, vertical = 4.dp)
private val RowArrangement = Arrangement.spacedBy(16.dp)
private val PortraitRowContentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)
private val PortraitRowArrangement = Arrangement.spacedBy(12.dp)

@Composable
internal fun usePortraitScreenLayout(): Boolean {
    val configuration = LocalConfiguration.current
    return configuration.orientation == Configuration.ORIENTATION_PORTRAIT &&
        (configuration.uiMode and Configuration.UI_MODE_TYPE_MASK) != Configuration.UI_MODE_TYPE_TELEVISION
}
private val FeedRowKey: (HomeRow) -> Any = { it.title }
private val FeedRowContentType: (HomeRow) -> Any? = { "feedRow" }
private val ContinueItemKey: (Int, ProgressEntry) -> Any = { _, entry -> entry.key }
private val ContinueItemContentType: (Int, ProgressEntry) -> Any? = { _, _ -> "continue" }
private fun posterItemKey(item: MediaSummary): String = item.sourceId + "|" + item.id
private val PosterItemKey: (Int, MediaSummary) -> Any = { _, item -> posterItemKey(item) }
private val PosterItemContentType: (Int, MediaSummary) -> Any? = { _, _ -> "poster" }

private data class ContinueFocusTarget(val key: String?, val fallbackIndex: Int)

/** Non-observable holder so remembering the focused item never triggers recomposition. */
private class FocusedKey(var key: String? = null)

/** Row the D-pad is moving toward, so rapid key presses accumulate before focus catches up. */
private class PendingRowKey(var key: String? = null)

/** Last focused continue-watching entry key per "sourceId|continue" row memory key. */
private val continueFocusKeys = HashMap<String, String>()

internal fun resetHomeFocusMemory() {
    continueFocusKeys.clear()
    UiCache.homeFocus.clear()
    UiCache.homeRowFocus.clear()
    UiCache.homeListStates.clear()
    UiCache.homeRowStates.clear()
}

private fun ProgressEntry.toSummary() = MediaSummary(
    sourceId = sourceId,
    kind = kind,
    id = mediaId,
    title = title,
    poster = poster,
    banner = banner,
)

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
        UiCache.homeListStates.getOrPut(source.id) {
            LazyListState(
                cacheWindow = LazyLayoutCacheWindow(ahead = 600.dp, behind = 600.dp)
            )
        }
    }
    val rowControllers = remember(source.id) { mutableMapOf<String, RowFocusController>() }
    val verticalScroller = remember(listState) { RetargetableScroller(listState) }
    val pendingRow = remember(source.id) { PendingRowKey() }
    val rowHeights = remember(source.id) { mutableMapOf<String, Int>() }
    val density = LocalDensity.current
    val feedRowHeightPx = remember(density) { with(density) { 330.dp.roundToPx() } }
    val continueRowHeightPx = remember(density) { with(density) { 224.dp.roundToPx() } }
    val updateRowHeightPx = remember(density) { with(density) { 100.dp.roundToPx() } }
    val startTarget = remember(source.id) { UiCache.homeFocus[source.id] }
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
                        val remembered = UiCache.homeRowFocus["${source.id}|$targetKey"] ?: 0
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
                        val remembered = UiCache.homeFocus[source.id]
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
            UiCache.homeRowFocus[continueMemoryKey] = 0
            if (orderedKeys.isNotEmpty()) focusHomeRow(orderedKeys.first(), 0)
            return@LaunchedEffect
        }
        val resolved = target.key
            ?.let { key -> list.indexOfFirst { it.key == key } }
            ?.takeIf { it >= 0 }
            ?: target.fallbackIndex.coerceIn(0, list.lastIndex)
        continueFocusKeys[continueMemoryKey] = list[resolved].key
        UiCache.homeFocus[source.id] = HomeFocus("continue", resolved)
        UiCache.homeRowFocus[continueMemoryKey] = resolved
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
                                                    UiCache.homeFocus[source.id] = HomeFocus(UpdateRowKey, 0)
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
                                                UiCache.homeFocus[source.id] = HomeFocus("continue", index)
                                                UiCache.homeRowFocus[continueMemoryKey] = index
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
                                            UiCache.homeFocus[source.id] = HomeFocus(rowTitle, itemIndex)
                                            UiCache.homeRowFocus[rowKey] = itemIndex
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

@Composable
private fun ContinueRow(
    sourceId: String,
    entries: List<ProgressEntry>,
    portrait: Boolean,
    onClick: (ProgressEntry) -> Unit,
    onLongClick: (ProgressEntry) -> Unit,
    controllers: MutableMap<String, RowFocusController>,
    onNavigateVertical: (delta: Int) -> Unit,
    onItemFocus: (Int, String) -> Unit,
) {
    val memoryKey = remember(sourceId) { "$sourceId|continue" }
    val rowState = remember(memoryKey) {
        UiCache.homeRowStates.getOrPut(memoryKey) { LazyListState() }
    }
    val focusMarginPx = with(LocalDensity.current) { 16.dp.roundToPx() }
    val controller = remember(memoryKey, controllers, focusMarginPx) {
        controllers.getOrPut("continue") {
            val storedKey = continueFocusKeys[memoryKey]
            val storedIndex = UiCache.homeRowFocus[memoryKey] ?: 0
            val byKey = storedKey?.let { key -> entries.indexOfFirst { it.key == key } } ?: -1
            val initial = (if (byKey >= 0) byKey else storedIndex)
                .coerceIn(0, (entries.size - 1).coerceAtLeast(0))
            RowFocusController(rowState, initialIndex = initial, focusMarginPx = focusMarginPx)
        }
    }
    controller.itemCount = entries.size
    rememberTouchScrollFocus(rowState) { index ->
        if (entries.isNotEmpty()) {
            controller.focusVisible(index.coerceIn(0, entries.lastIndex))
        }
    }
    val focusedKey = remember(memoryKey) { FocusedKey(continueFocusKeys[memoryKey]) }
    val scope = rememberCoroutineScope()
    val navFocus = LocalFocusActiveNavTab.current
    val currentNavFocus = rememberUpdatedState(navFocus)
    val currentOnClick = rememberUpdatedState(onClick)
    val currentOnLongClick = rememberUpdatedState(onLongClick)
    val currentOnItemFocus = rememberUpdatedState(onItemFocus)
    val currentOnNavigateVertical = rememberUpdatedState(onNavigateVertical)
    LaunchedEffect(entries, memoryKey) {
        val key = focusedKey.key
        if (key != null) {
            val newIndex = entries.indexOfFirst { it.key == key }
            if (newIndex >= 0) {
                if (controller.currentIndex != newIndex) controller.onItemFocused(newIndex)
                UiCache.homeRowFocus[memoryKey] = newIndex
                val remembered = UiCache.homeFocus[sourceId]
                if (remembered?.rowKey == "continue") {
                    UiCache.homeFocus[sourceId] = remembered.copy(itemIndex = newIndex)
                }
            }
        } else if (entries.isNotEmpty() && controller.currentIndex > entries.lastIndex) {
            controller.onItemFocused(entries.lastIndex)
        }
    }
    val keyModifier = remember(controller, scope, currentNavFocus, currentOnNavigateVertical) {
        Modifier.directionKeyHandlerWithRepeat { key, repeat ->
            when (key) {
                Key.DirectionLeft -> {
                    val idx = controller.currentIndex.coerceIn(0, (controller.itemCount - 1).coerceAtLeast(0))
                    if (idx > 0) {
                        controller.focus(idx - 1, scope)
                    } else if (controller.focusedIndex == idx && repeat == 0) {
                        currentNavFocus.value()
                    }
                    true
                }

                Key.DirectionRight -> {
                    val idx = controller.currentIndex.coerceIn(0, (controller.itemCount - 1).coerceAtLeast(0))
                    if (idx < controller.itemCount - 1) controller.focus(idx + 1, scope)
                    true
                }

                Key.DirectionUp -> {
                    currentOnNavigateVertical.value(-1)
                    true
                }

                Key.DirectionDown -> {
                    currentOnNavigateVertical.value(1)
                    true
                }

                else -> false
            }
        }
    }
    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Text(
            text = t("home.continue_watching"),
            color = Palette.Text,
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(
                horizontal = if (portrait) 16.dp else 40.dp,
                vertical = if (portrait) 8.dp else 10.dp,
            ),
        )
        LazyRow(
            state = rowState,
            modifier = keyModifier,
            contentPadding = if (portrait) PortraitRowContentPadding else RowContentPadding,
            horizontalArrangement = if (portrait) PortraitRowArrangement else RowArrangement,
        ) {
            itemsIndexed(
                entries,
                key = ContinueItemKey,
                contentType = ContinueItemContentType,
            ) { index, entry ->
                val entryKey = entry.key
                val itemClick = remember(entry, currentOnClick) { { currentOnClick.value.invoke(entry) } }
                val itemLongClick =
                    remember(entry, currentOnLongClick) { { currentOnLongClick.value.invoke(entry) } }
                val itemFocus = remember(entryKey, index, controller, currentOnItemFocus) {
                    {
                        focusedKey.key = entryKey
                        controller.onItemFocused(index)
                        currentOnItemFocus.value.invoke(index, entryKey)
                    }
                }
                ContinueCard(
                    entry = entry,
                    width = if (portrait) 240.dp else 288.dp,
                    height = if (portrait) 135.dp else 162.dp,
                    onClick = itemClick,
                    onFocus = itemFocus,
                    onLongClick = itemLongClick,
                    focusRequester = controller.requester(index),
                )
            }
        }
    }
}

@Composable
private fun FeedRow(
    sourceId: String,
    row: HomeRow,
    portrait: Boolean,
    onClick: (MediaSummary) -> Unit,
    onLongClick: (MediaSummary) -> Unit,
    controllers: MutableMap<String, RowFocusController>,
    onNavigateVertical: (delta: Int) -> Unit,
    onItemFocus: (Int) -> Unit,
) {
    val memoryKey = remember(sourceId, row.title) { "$sourceId|${row.title}" }
    val rowState = remember(memoryKey) {
        UiCache.homeRowStates.getOrPut(memoryKey) { LazyListState() }
    }
    val focusMarginPx = with(LocalDensity.current) { 16.dp.roundToPx() }
    val controller = remember(memoryKey, controllers, focusMarginPx) {
        controllers.getOrPut(row.title) {
            RowFocusController(
                rowState,
                initialIndex = UiCache.homeRowFocus[memoryKey] ?: 0,
                focusMarginPx = focusMarginPx,
            )
        }
    }
    controller.itemCount = row.items.size
    rememberTouchScrollFocus(rowState) { index ->
        if (row.items.isNotEmpty()) {
            controller.focusVisible(index.coerceIn(0, row.items.lastIndex))
        }
    }
    val focusedKey = remember(memoryKey) { FocusedKey() }
    val marqueeKey = remember(memoryKey) { mutableStateOf<Any?>(null) }
    val scope = rememberCoroutineScope()
    val navFocus = LocalFocusActiveNavTab.current
    val currentNavFocus = rememberUpdatedState(navFocus)
    val currentOnClick = rememberUpdatedState(onClick)
    val currentOnLongClick = rememberUpdatedState(onLongClick)
    val currentOnItemFocus = rememberUpdatedState(onItemFocus)
    val currentOnNavigateVertical = rememberUpdatedState(onNavigateVertical)
    LaunchedEffect(row.items, memoryKey) {
        val key = focusedKey.key
        if (key != null) {
            val newIndex = row.items.indexOfFirst { posterItemKey(it) == key }
            if (newIndex >= 0) {
                if (controller.currentIndex != newIndex) controller.onItemFocused(newIndex)
                UiCache.homeRowFocus[memoryKey] = newIndex
                val remembered = UiCache.homeFocus[sourceId]
                if (remembered?.rowKey == row.title) {
                    UiCache.homeFocus[sourceId] = remembered.copy(itemIndex = newIndex)
                }
            }
        } else if (row.items.isNotEmpty() && controller.currentIndex > row.items.lastIndex) {
            controller.onItemFocused(row.items.lastIndex)
        }
    }
    val keyModifier = remember(controller, scope, currentNavFocus, currentOnNavigateVertical) {
        Modifier.directionKeyHandlerWithRepeat { key, repeat ->
            when (key) {
                Key.DirectionLeft -> {
                    val idx = controller.currentIndex.coerceIn(0, (controller.itemCount - 1).coerceAtLeast(0))
                    if (idx > 0) {
                        controller.focus(idx - 1, scope)
                    } else if (controller.focusedIndex == idx && repeat == 0) {
                        currentNavFocus.value()
                    }
                    true
                }

                Key.DirectionRight -> {
                    val idx = controller.currentIndex.coerceIn(0, (controller.itemCount - 1).coerceAtLeast(0))
                    if (idx < controller.itemCount - 1) controller.focus(idx + 1, scope)
                    true
                }

                Key.DirectionUp -> {
                    currentOnNavigateVertical.value(-1)
                    true
                }

                Key.DirectionDown -> {
                    currentOnNavigateVertical.value(1)
                    true
                }

                else -> false
            }
        }
    }
    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Text(
            text = row.title,
            color = Palette.Text,
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(
                horizontal = if (portrait) 16.dp else 40.dp,
                vertical = if (portrait) 8.dp else 10.dp,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        LazyRow(
            state = rowState,
            modifier = keyModifier,
            contentPadding = if (portrait) PortraitRowContentPadding else RowContentPadding,
            horizontalArrangement = if (portrait) PortraitRowArrangement else RowArrangement,
        ) {
            itemsIndexed(
                row.items,
                key = PosterItemKey,
                contentType = PosterItemContentType,
            ) { index, item ->
                val itemKey = posterItemKey(item)
                val itemClick = remember(item, currentOnClick) { { currentOnClick.value.invoke(item) } }
                val itemLongClick = remember(item, currentOnLongClick) { { currentOnLongClick.value.invoke(item) } }
                val itemFocus = remember(itemKey, index, controller, currentOnItemFocus, marqueeKey) {
                    { isFocused: Boolean ->
                        if (isFocused) {
                            focusedKey.key = itemKey
                            marqueeKey.value = itemKey
                            controller.onItemFocused(index)
                            currentOnItemFocus.value.invoke(index)
                        } else if (marqueeKey.value == itemKey) {
                            marqueeKey.value = null
                        }
                    }
                }
                val cardWidth = if (portrait) 128.dp else 148.dp
                Column(Modifier.width(cardWidth)) {
                    PosterCard(
                        item = item,
                        width = cardWidth,
                        height = cardWidth * 1.5f,
                        onClick = itemClick,
                        onFocus = itemFocus,
                        onLongClick = itemLongClick,
                        focusRequester = controller.requester(index),
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = item.title,
                        color = Palette.Secondary,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .padding(horizontal = 2.dp)
                            .then(
                                if (marqueeKey.value == itemKey) {
                                    Modifier.basicMarquee(
                                        iterations = Int.MAX_VALUE,
                                        repeatDelayMillis = 1400,
                                        initialDelayMillis = 600,
                                        velocity = 32.dp,
                                    )
                                } else {
                                    Modifier
                                }
                            ),
                    )
                }
            }
        }
    }
}


private val ContinueMenuShape = RoundedCornerShape(8.dp)
private val ContinueDialogShape = RoundedCornerShape(16.dp)

@Composable
private fun ContinueActionMenu(
    entry: ProgressEntry,
    isFavorite: Boolean,
    onOpenOverview: () -> Unit,
    onToggleFavorite: () -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        if (!requestFocusNow(focus, attempts = 24)) {
            requestFocusRetry(focus, attempts = 4, delayMs = 40)
        }
    }
    val isMovie = entry.kind == MediaKind.MOVIE || entry.episode == null
    val title = remember(entry, I18n.effectiveLanguage) {
        buildString {
            append(entry.title)
            entry.season?.let { season -> if (season > 0) append(t("home.season_dot", season)) }
            entry.episode?.let { episode -> append(t("home.episode_dot", episode)) }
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
                        .clip(ContinueDialogShape)
                        .background(Palette.Deep.copy(alpha = 0.97f))
                        .border(1.dp, Palette.HairlineStrong, ContinueDialogShape)
                        .padding(14.dp),
                ) {
                    Text(
                        text = title,
                        color = Palette.Secondary,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                    ContinueMenuRow(
                        label = if (isMovie) t("detail.movie_overview") else t("detail.series_overview"),
                        icon = KawaIcons.ArrowRight,
                        focusRequester = focus,
                        onClick = onOpenOverview,
                    )
                    ContinueMenuRow(
                        label = if (isFavorite) t("favorites.remove") else t("favorites.add"),
                        icon = if (isFavorite) KawaIcons.HeartFilled else KawaIcons.Heart,
                        onClick = onToggleFavorite,
                    )
                    ContinueMenuRow(
                        label = t("common.remove_from_continue"),
                        icon = KawaIcons.Trash,
                        onClick = onRemove,
                    )
                }
            }
        }
    }
}

@Composable
private fun ContinueMenuRow(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    focusRequester: FocusRequester? = null,
) {
    TvClickable(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        focusRequester = focusRequester,
    ) { focused ->
        val shape = ContinueMenuShape
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(if (focused) Palette.RaisedHigh.copy(alpha = 0.9f) else Color.Transparent)
                .then(if (focused) Modifier.border(2.dp, Palette.FocusRing, shape) else Modifier)
                .padding(horizontal = 12.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val trailingIcon = icon === KawaIcons.ArrowRight || icon === KawaIcons.ChevronsRight
            if (!trailingIcon) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (focused) Color.White else Palette.Secondary,
                    modifier = Modifier.size(18.dp),
                )
            }
            Text(
                text = label,
                color = if (focused) Palette.Text else Palette.Secondary,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = if (trailingIcon) Modifier.weight(1f) else Modifier,
            )
            if (trailingIcon) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (focused) Color.White else Palette.Secondary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}
