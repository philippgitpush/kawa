package com.philippgitpush.kawa.ui

import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.philippgitpush.kawa.data.ContentCache
import com.philippgitpush.kawa.data.CoverFormat
import com.philippgitpush.kawa.data.ErrorReports
import com.philippgitpush.kawa.data.EpisodeArt
import com.philippgitpush.kawa.data.EpisodeItem
import com.philippgitpush.kawa.data.LanguageKind
import com.philippgitpush.kawa.data.MediaInfo
import com.philippgitpush.kawa.data.MediaSummary
import com.philippgitpush.kawa.data.ProgressEntry
import com.philippgitpush.kawa.data.ServerCache
import com.philippgitpush.kawa.data.Source
import com.philippgitpush.kawa.data.Sources
import com.philippgitpush.kawa.data.Store
import com.philippgitpush.kawa.data.StreamServer
import com.philippgitpush.kawa.data.isGermanLanguageLabel
import com.philippgitpush.kawa.data.pickDefaultServer
import com.philippgitpush.kawa.data.progressKey
import com.philippgitpush.kawa.data.runCatchingSafe
import com.philippgitpush.kawa.data.t
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private val DetailRailWidth = 180.dp
private val DetailRailGap = 24.dp

@Composable
fun DetailScreen(
    source: Source,
    item: MediaSummary,
    stage: DetailStage = DetailStage.OVERVIEW,
    onStageChange: (DetailStage) -> Unit = {},
    onBack: () -> Unit,
    onPlay: (Route.Player) -> Unit,
) {

    val cacheKey = item.sourceId + "|" + item.id
    val memory = remember(cacheKey) { DetailMemory.forKey(cacheKey) }
    var details by remember { mutableStateOf(UiCache.details[cacheKey]) }
    var loading by remember { mutableStateOf(details == null) }
    var error by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val overviewActionFocus = remember { FocusRequester() }
    val infoFocus = remember { FocusRequester() }
    val trailerFocus = remember { FocusRequester() }
    val favoriteFocus = remember { FocusRequester() }
    val sheetFocus = remember { FocusRequester() }
    val emptyFocus = remember { FocusRequester() }
    val listAnchorFocus = remember { FocusRequester() }
    val pageAnchorFocus = remember { FocusRequester() }
    val episodeListState = remember(cacheKey) { memory.episodeListState }
    val seasonListState = remember(cacheKey) { memory.seasonListState }
    val listFocusMarginPx = with(LocalDensity.current) { 16.dp.roundToPx() }
    val episodeController = remember(cacheKey, listFocusMarginPx) {
        RowFocusController(episodeListState, focusMarginPx = listFocusMarginPx)
    }
    val seasonController = remember(cacheKey, listFocusMarginPx) {
        RowFocusController(seasonListState, focusMarginPx = listFocusMarginPx)
    }
    var didInitialFocus by remember { mutableStateOf(false) }
    var infoFocused by remember { mutableStateOf(false) }
    var overviewLastButton by remember { mutableStateOf(0) }

    var selectedSeasonId by remember { mutableStateOf(memory.seasonId) }
    var episodes by remember { mutableStateOf<List<EpisodeItem>>(emptyList()) }
    var episodesSeasonId by remember { mutableStateOf<String?>(null) }
    var episodesLoading by remember { mutableStateOf(memory.seasonId != null) }
    var episodesError by remember { mutableStateOf<String?>(null) }
    var episodesReload by remember { mutableStateOf(0) }
    var focusEpisodeId by remember { mutableStateOf<String?>(null) }
    var restoreEpisodeFocus by remember { mutableStateOf(false) }
    var focusOnSeasonRail by remember { mutableStateOf(false) }
    var seasonResetPending by remember { mutableStateOf(false) }
    var episodeThumbs by remember { mutableStateOf<Map<Int, String>>(emptyMap()) }
    var episodeThumbsLoading by remember { mutableStateOf(false) }
    var watchedRevision by remember { mutableStateOf(0) }
    var actionEpisode by remember { mutableStateOf<EpisodeItem?>(null) }

    var sheetOpen by remember { mutableStateOf(false) }
    var sheetEpisode by remember { mutableStateOf<EpisodeItem?>(null) }
    var sheetServers by remember { mutableStateOf<List<StreamServer>>(emptyList()) }
    var sheetLoading by remember { mutableStateOf(false) }
    var sheetError by remember { mutableStateOf<String?>(null) }
    seasonController.itemCount = details?.seasons?.size ?: 0
    episodeController.itemCount = episodes.size
    var sheetLang by remember { mutableStateOf<LangOption?>(null) }
    var directJob by remember { mutableStateOf<Job?>(null) }
    var directBusyKey by remember { mutableStateOf<String?>(null) }
    var enrichedTitle by remember(cacheKey) { mutableStateOf<String?>(null) }

    LaunchedEffect(item.id, reloadKey) {
        if (reloadKey == 0) {
            val fromUi = UiCache.details[cacheKey]
            if (fromUi != null) {
                details = fromUi
                loading = false
                if (!fromUi.trailerUrl.isNullOrBlank()) return@LaunchedEffect
            } else {
                val cached = withContext(Dispatchers.IO) { ContentCache.loadDetails(item.sourceId, item.id) }
                if (cached != null) {
                    UiCache.details[cacheKey] = cached
                    details = cached
                    loading = false
                    if (!cached.trailerUrl.isNullOrBlank()) return@LaunchedEffect
                }
            }
        }
        if (details == null) loading = true
        error = null
        runCatchingSafe { source.details(item) }
            .onSuccess { fresh ->
                val current = details
                val next = if (current != null) {
                    fresh.copy(
                        overview = fresh.overview?.takeIf { it.isNotBlank() } ?: current.overview,
                        genres = if (fresh.genres.isNotEmpty()) fresh.genres else current.genres,
                        cast = if (fresh.cast.isNotEmpty()) fresh.cast else current.cast,
                        year = fresh.year?.takeIf { it.isNotBlank() } ?: current.year,
                        rating = fresh.rating ?: current.rating,
                        status = fresh.status?.takeIf { it.isNotBlank() } ?: current.status,
                        episodeCount = fresh.episodeCount ?: current.episodeCount,
                        runtimeMinutes = fresh.runtimeMinutes ?: current.runtimeMinutes,
                        studio = fresh.studio?.takeIf { it.isNotBlank() } ?: current.studio,
                        originalTitle = fresh.originalTitle?.takeIf { it.isNotBlank() } ?: current.originalTitle,
                        trailerUrl = fresh.trailerUrl?.takeIf { it.isNotBlank() } ?: current.trailerUrl,
                    )
                } else fresh
                UiCache.details[cacheKey] = next
                withContext(Dispatchers.IO) { ContentCache.saveDetails(item.sourceId, item.id, next) }
                details = next
            }
            .onFailure {
                ErrorReports.report(
                    "details",
                    it.message ?: it.javaClass.simpleName,
                    it,
                    mapOf("source" to item.sourceId),
                )
                if (details == null) error =
                    it.message ?: t("detail.load_failed")
            }
        loading = false
    }

    LaunchedEffect(details, item.sourceId, item.id) {
        val d = details ?: return@LaunchedEffect
        val title = d.summary.title.ifBlank { item.title }
        if (enrichedTitle == title) return@LaunchedEffect
        val overviewLength = d.overview?.trim()?.length ?: 0
        val caps = Sources.capabilities(item.sourceId)
        val preferPoster = caps.metadataPoster && caps.coverFormat == CoverFormat.PORTRAIT
        val needs = overviewLength < 200 || d.genres.isEmpty() || d.year.isNullOrBlank() ||
                d.trailerUrl.isNullOrBlank() || preferPoster
        if (!needs) {
            enrichedTitle = title
            return@LaunchedEffect
        }
        val info = MediaInfo.lookup(title, item.kind, d.isMovie, item.sourceId)
        enrichedTitle = title
        if (info == null) return@LaunchedEffect
        val latest = details ?: d
        val merged = MediaInfo.merge(latest, info, preferPoster = preferPoster)
        if (merged != latest) {
            details = merged
            UiCache.details[cacheKey] = merged
            withContext(Dispatchers.IO) { ContentCache.saveDetails(item.sourceId, item.id, merged) }
        }
    }

    LaunchedEffect(selectedSeasonId) {
        if (selectedSeasonId != null) memory.seasonId = selectedSeasonId
    }

    LaunchedEffect(details) {
        val d = details ?: return@LaunchedEffect
        if (d.isMovie) return@LaunchedEffect
        val existing = selectedSeasonId
        if (existing == null || d.seasons.none { it.id == existing }) {
            val last = Store.lastEpisodeFor(item.sourceId, item.id)
            val season = d.seasons.firstOrNull { it.number == last?.season }
                ?: d.seasons.firstOrNull { it.number > 0 }
                ?: d.seasons.firstOrNull()
            selectedSeasonId = season?.id ?: item.id
            episodes = emptyList()
            episodesSeasonId = null
            episodesError = null
            episodesLoading = true
            restoreEpisodeFocus = false
        }
    }

    LaunchedEffect(selectedSeasonId, details, episodesReload) {
        val d = details ?: return@LaunchedEffect
        if (d.isMovie) return@LaunchedEffect
        val seasonId = selectedSeasonId ?: return@LaunchedEffect
        val key = item.sourceId + "|" + seasonId
        if (episodesSeasonId == seasonId && episodes.isNotEmpty()) {
            // Reloading the visible season: focus was most likely on a row.
            restoreEpisodeFocus = true
        }
        episodesLoading = true
        episodesError = null
        val loadStartedAt = System.currentTimeMillis()
        val cached = UiCache.cachedEpisodes(key)
        if (cached != null && episodesReload == 0) {
            episodes = cached
            episodesSeasonId = seasonId
            episodesLoading = false
        } else {
            val persisted = if (episodesReload == 0) {
                withContext(Dispatchers.IO) { ContentCache.loadEpisodes(item.sourceId, seasonId) }
            } else null
            if (persisted != null) {
                UiCache.episodes[key] = persisted
                episodes = persisted
                episodesSeasonId = seasonId
                episodesLoading = false
            } else {
                runCatchingSafe { source.episodes(seasonId) }
                    .onSuccess {
                        UiCache.episodes[key] = it
                        withContext(Dispatchers.IO) { ContentCache.saveEpisodes(item.sourceId, seasonId, it) }
                        episodes = it
                        episodesSeasonId = seasonId
                    }
                    .onFailure {
                        ErrorReports.report(
                            "episodes",
                            it.message ?: it.javaClass.simpleName,
                            it,
                            mapOf("source" to item.sourceId),
                        )
                        episodes = emptyList()
                        episodesSeasonId = seasonId
                        episodesError =
                            it.message ?: t("detail.episodes_load_failed")
                    }
                episodesLoading = false
            }
        }

        // Don't repeatedly reload if the source still reports a past release.
        val nextRelease = episodes.asSequence().mapNotNull { it.releaseAtMs }
            .filter { it > loadStartedAt }.minOrNull() ?: return@LaunchedEffect
        delay(nextRelease - System.currentTimeMillis())
        episodesReload++
    }

    LaunchedEffect(episodes, selectedSeasonId, details) {
        val d = details ?: return@LaunchedEffect
        if (d.isMovie) return@LaunchedEffect
        if (episodes.isEmpty()) {
            episodeThumbs = emptyMap()
            episodeThumbsLoading = false
            return@LaunchedEffect
        }
        val seasonNumber = d.seasons.firstOrNull { it.id == selectedSeasonId }?.number ?: 1
        val key = item.sourceId + "|" + item.id + "|" + (selectedSeasonId ?: "") + "|" + seasonNumber
        UiCache.episodeThumbs[key]?.let {
            episodeThumbs = it
            episodeThumbsLoading = false
            return@LaunchedEffect
        }
        val stored = runCatchingSafe {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Store.loadEpisodeArt(key) }
        }.getOrNull()
        if (stored != null) {
            UiCache.episodeThumbs[key] = stored
            episodeThumbs = stored
            episodeThumbsLoading = false
            return@LaunchedEffect
        }
        episodeThumbs = emptyMap()
        episodeThumbsLoading = true
        val fetched = runCatchingSafe {
            EpisodeArt.forSeason(
                sourceId = item.sourceId,
                title = d.summary.title.ifBlank { item.title },
                seasonNumber = seasonNumber,
                episodes = episodes,
            )
        }.getOrElse { emptyMap() }
        if (fetched.isNotEmpty()) Store.saveEpisodeArt(key, fetched)
        UiCache.episodeThumbs[key] = fetched
        episodeThumbs = fetched
        episodeThumbsLoading = false
    }

    suspend fun focusEpisode(id: String, attempts: Int = 60): Boolean {
        val index = episodes.indexOfFirst { it.id == id }
        if (index < 0) return false
        return episodeController.focusIndex(index, attempts)
    }

    suspend fun focusSeason(id: String, attempts: Int = 60): Boolean {
        val d = details ?: return false
        val index = d.seasons.indexOfFirst { it.id == id }
        if (index < 0) return false
        return seasonController.focusIndex(index, attempts)
    }

    suspend fun focusSelectedSeason(attempts: Int = 24): Boolean {
        val selected = selectedSeasonId ?: return false
        return focusSeason(selected, attempts)
    }

    fun rememberFocusedEpisode(episodeId: String) {
        memory.focusedEpisodeId = episodeId
        selectedSeasonId?.let { memory.focusedEpisodeBySeason[it] = episodeId }
    }

    fun seasonStartEpisodeIndex(seasonNumber: Int?): Int {
        if (episodes.isEmpty()) return 0
        var bestIndex = -1
        var bestAt = Long.MIN_VALUE
        episodes.forEachIndexed { index, ep ->
            val entry = Store.getProgress(progressKey(item.sourceId, item.id, seasonNumber, ep.number))
            if (entry != null && entry.updatedAt > bestAt) {
                bestAt = entry.updatedAt
                bestIndex = index
            }
        }
        return if (bestIndex >= 0) bestIndex else 0
    }

    fun focusEpisodeListFromSeasons() {
        val count = episodes.size
        if (count <= 0) return
        val seasonId = selectedSeasonId
        val rememberedId = seasonId?.let { memory.focusedEpisodeBySeason[it] }
            ?: memory.focusedEpisodeId
        val rememberedIndex = rememberedId?.let { id -> episodes.indexOfFirst { it.id == id } } ?: -1
        val target = if (rememberedIndex >= 0) {
            rememberedIndex
        } else {
            val seasonNumber = details?.seasons?.firstOrNull { it.id == seasonId }?.number
            seasonStartEpisodeIndex(seasonNumber)
        }
        episodeController.cancelNavigation()
        focusOnSeasonRail = false
        scope.launch { episodeController.focusIndex(target) }
    }

    fun focusSeasonsFromEpisodes() {
        val d = details ?: return
        val count = d.seasons.size
        if (count <= 0) return
        val targetId = memory.focusedSeasonId ?: selectedSeasonId
        val rememberedIndex = targetId?.let { id -> d.seasons.indexOfFirst { it.id == id } } ?: -1
        val target = if (rememberedIndex >= 0) {
            rememberedIndex
        } else {
            seasonController.currentIndex.coerceIn(0, count - 1)
        }
        episodeController.cancelNavigation()
        focusOnSeasonRail = true
        scope.launch { seasonController.focusIndex(target) }
    }

    LaunchedEffect(
        seasonResetPending,
        episodes,
        episodesLoading,
        episodesError,
        episodesSeasonId,
        selectedSeasonId,
        details
    ) {
        if (!seasonResetPending) return@LaunchedEffect
        val d = details ?: return@LaunchedEffect
        if (d.isMovie) return@LaunchedEffect
        val seasonId = selectedSeasonId ?: return@LaunchedEffect
        if (episodesLoading || episodesError != null || episodesSeasonId != seasonId || episodes.isEmpty()) {
            return@LaunchedEffect
        }
        val seasonNumber = d.seasons.firstOrNull { it.id == seasonId }?.number
        val targetIndex = seasonStartEpisodeIndex(seasonNumber)
        val target = episodes.getOrNull(targetIndex) ?: return@LaunchedEffect
        memory.focusedEpisodeBySeason[seasonId] = target.id
        episodeController.onItemFocused(targetIndex)
        withFrameNanos { }
        try {
            episodeListState.scrollToItem(targetIndex)
        } catch (_: Throwable) {
        }
        seasonResetPending = false
    }

    fun reloadEpisodes() {
        episodesLoading = true
        episodesError = null
        restoreEpisodeFocus = true
        episodesReload++
    }

    rememberTouchScrollFocus(episodeListState) { index ->
        if (episodes.isNotEmpty()) {
            episodeController.focusVisible(index.coerceIn(0, episodes.lastIndex))
        }
    }

    val handheld = isHandheld()
    val portrait = isHandheldPortrait()
    val episodeKeyModifier = remember(episodeController, seasonController, scope, portrait) {
        Modifier.directionKeyHandlerWithRepeat { key, repeat ->
            val count = episodeController.itemCount
            if (count <= 0) return@directionKeyHandlerWithRepeat true
            val base = episodeController.currentIndex.coerceIn(0, count - 1)
            when (key) {
                Key.DirectionUp -> {
                    if (base > 0) {
                        episodeController.focus(base - 1, scope)
                    } else if (portrait && repeat == 0 && details?.seasons?.isNotEmpty() == true) {
                        focusSeasonsFromEpisodes()
                    }
                    true
                }

                Key.DirectionDown -> {
                    if (base < count - 1) episodeController.focus(base + 1, scope)
                    true
                }

                Key.DirectionLeft -> {
                    if (!portrait && details?.seasons?.isNotEmpty() == true) {
                        if (repeat == 0) focusSeasonsFromEpisodes()
                        true
                    } else {
                        episodeController.cancelNavigation()
                        repeat > 0
                    }
                }

                Key.DirectionRight -> {
                    episodeController.cancelNavigation()
                    true
                }

                else -> false
            }
        }
    }

    val detailsReady = details != null
    LaunchedEffect(loading, details, error) {
        if (details == null && loading && error == null) {
            requestFocusNow(pageAnchorFocus, attempts = 8)
        }
    }

    LaunchedEffect(stage, loading, detailsReady, error) {
        if (stage != DetailStage.OVERVIEW) return@LaunchedEffect
        if (!detailsReady || loading || error != null) return@LaunchedEffect
        requestFocusNow(overviewActionFocus, attempts = 24)
    }

    LaunchedEffect(
        stage,
        details,
        episodes,
        episodesLoading,
        episodesError,
        episodesSeasonId,
        selectedSeasonId,
        restoreEpisodeFocus,
        focusEpisodeId,
        didInitialFocus,
    ) {
        if (stage != DetailStage.EPISODES) return@LaunchedEffect
        val d = details ?: return@LaunchedEffect
        if (d.isMovie) return@LaunchedEffect
        val seasonReady = selectedSeasonId != null && episodesSeasonId == selectedSeasonId
        val listReady = !episodesLoading && episodesError == null && seasonReady && episodes.isNotEmpty()
        if (listReady) {
            if (!didInitialFocus) {
                val target = focusEpisodeId?.takeIf { id -> episodes.any { it.id == id } }
                    ?: memory.focusedEpisodeId?.takeIf { id -> episodes.any { it.id == id } }
                    ?: Store.lastEpisodeFor(item.sourceId, item.id)?.episodeId
                        ?.takeIf { id -> episodes.any { it.id == id } }
                    ?: episodes.firstOrNull()?.id
                if (target != null && focusEpisode(target)) {
                    focusEpisodeId = target
                    didInitialFocus = true
                    rememberFocusedEpisode(target)
                    restoreEpisodeFocus = false
                    focusOnSeasonRail = false
                }
            } else if (restoreEpisodeFocus) {
                val target = memory.focusedEpisodeId?.takeIf { id -> episodes.any { it.id == id } }
                    ?: episodes.firstOrNull()?.id
                if (target != null && focusEpisode(target)) {
                    restoreEpisodeFocus = false
                    focusOnSeasonRail = false
                }
            }
            return@LaunchedEffect
        }
        if (episodesError != null) return@LaunchedEffect // ErrorBox focuses its retry button.
        val showEmpty = !episodesLoading && seasonReady
        if (showEmpty) {
            if (d.seasons.isNotEmpty()) {
                if (!focusOnSeasonRail) focusSelectedSeason()
            } else {
                requestFocusNow(emptyFocus, attempts = 24)
            }
            return@LaunchedEffect
        }
        // Loading state: keep focus on the season rail (or a stable anchor) instead of nowhere.
        if (d.seasons.isNotEmpty()) {
            if (!focusOnSeasonRail && (!didInitialFocus || restoreEpisodeFocus)) {
                focusSelectedSeason()
            }
        } else if (!didInitialFocus || restoreEpisodeFocus) {
            requestFocusNow(listAnchorFocus, attempts = 16)
        }
    }

    suspend fun loadSeasonEpisodes(seasonId: String): List<EpisodeItem> {
        val key = item.sourceId + "|" + seasonId
        UiCache.cachedEpisodes(key)?.let { return it }
        val persisted = withContext(Dispatchers.IO) { ContentCache.loadEpisodes(item.sourceId, seasonId) }
        if (persisted != null && persisted.isNotEmpty()) {
            UiCache.episodes[key] = persisted
            return persisted
        }
        val fetched = runCatchingSafe { source.episodes(seasonId) }.getOrNull().orEmpty()
        if (fetched.isNotEmpty()) {
            UiCache.episodes[key] = fetched
            withContext(Dispatchers.IO) { ContentCache.saveEpisodes(item.sourceId, seasonId, fetched) }
        }
        return fetched
    }

    fun applyWatched(targets: List<EpisodeItem>, watched: Boolean) {
        val d = details ?: return
        if (targets.isEmpty()) return
        val currentSeasonId = selectedSeasonId
        val seasonNumber = d.seasons.firstOrNull { it.id == currentSeasonId }?.number
        val now = System.currentTimeMillis()
        val mediaTitle = d.summary.title.ifBlank { item.title }
        val poster = d.summary.poster ?: item.poster
        val banner = d.summary.banner ?: item.banner
        val entries = targets.map { ep ->
            ProgressEntry(
                key = progressKey(item.sourceId, item.id, seasonNumber, ep.number),
                sourceId = item.sourceId,
                mediaId = item.id,
                kind = item.kind,
                title = mediaTitle,
                episodeTitle = ep.title,
                poster = poster,
                banner = banner,
                thumbnailPath = null,
                season = seasonNumber,
                episode = ep.number,
                episodeId = ep.id,
                positionMs = 0,
                durationMs = 0,
                updatedAt = now,
                watched = watched,
            )
        }
        val continueBefore = if (watched && !d.isMovie) {
            Store.continueEntryFor(item.sourceId, item.id)
        } else null
        val promote = continueBefore != null && entries.any { it.key == continueBefore.key }
        val previousBackup = if (promote) {
            val previous = continueBefore.thumbnailPath?.let { File(it) }
                ?.takeIf { it.exists() && it.length() > 0L }
            previous?.let { file ->
                runCatching {
                    val tmp = File(file.parentFile, file.name + ".next.tmp")
                    file.copyTo(tmp, overwrite = true)
                    tmp
                }.getOrNull()
            }
        } else null
        val currentEpisodes = episodes
        Store.setWatched(entries, watched)
        watchedRevision++
        if (!promote) return
        val lastTarget = targets.maxByOrNull { it.number } ?: return
        scope.launch {
            val backup = previousBackup
            try {
                val curEps = if (currentSeasonId != null && episodesSeasonId == currentSeasonId) {
                    currentEpisodes
                } else if (currentSeasonId != null) {
                    loadSeasonEpisodes(currentSeasonId)
                } else emptyList()
                var nextSeasonId = currentSeasonId
                var nextSeasonNumber = seasonNumber
                var nextEpisode = curEps.filter { it.number > lastTarget.number }
                    .minByOrNull { it.number }
                if (nextEpisode == null && currentSeasonId != null) {
                    val seasons = d.seasons
                    val curIdx = seasons.indexOfFirst { it.id == currentSeasonId }.let { idx ->
                        if (idx >= 0) idx else seasons.indexOfFirst { it.number == seasonNumber }
                    }
                    if (curIdx >= 0) {
                        for (i in curIdx + 1 until seasons.size) {
                            val season = seasons[i]
                            val eps = loadSeasonEpisodes(season.id)
                            if (eps.isNotEmpty()) {
                                nextSeasonId = season.id
                                nextSeasonNumber = season.number
                                nextEpisode = eps.first()
                                break
                            }
                        }
                    }
                }
                val next = nextEpisode?.takeUnless { it.upcoming } ?: return@launch
                val nextSeason = nextSeasonId ?: return@launch
                val nextKey = progressKey(item.sourceId, item.id, nextSeasonNumber, next.number)
                val nextFile = Store.frameFile(Store.activeProfileId, nextKey)
                if ((!nextFile.exists() || nextFile.length() <= 0L) && backup != null) {
                    withContext(Dispatchers.IO) {
                        runCatching {
                            nextFile.parentFile?.mkdirs()
                            backup.copyTo(nextFile, overwrite = true)
                        }
                    }
                }
                val savedThumb = withContext(Dispatchers.IO) {
                    nextFile.takeIf { it.exists() && it.length() > 0L }?.absolutePath
                }
                val nextEntry = ProgressEntry(
                    key = nextKey,
                    sourceId = item.sourceId,
                    mediaId = item.id,
                    kind = item.kind,
                    title = mediaTitle,
                    episodeTitle = next.title,
                    poster = poster,
                    banner = banner,
                    thumbnailPath = savedThumb,
                    season = nextSeasonNumber,
                    episode = next.number,
                    episodeId = next.id,
                    positionMs = 0,
                    durationMs = 0,
                    updatedAt = System.currentTimeMillis(),
                )
                Store.saveUpNext(nextEntry)
                val artKey = item.sourceId + "|" + item.id + "|" + nextSeason + "|" + (nextSeasonNumber ?: 1)
                val cached = UiCache.episodeThumbs[artKey]
                    ?: withContext(Dispatchers.IO) { Store.loadEpisodeArt(artKey) }
                val thumbs = if (cached != null) {
                    UiCache.episodeThumbs[artKey] = cached
                    cached
                } else {
                    val artEpisodes = if (nextSeason == currentSeasonId && episodesSeasonId == currentSeasonId) {
                        currentEpisodes
                    } else {
                        loadSeasonEpisodes(nextSeason)
                    }
                    val fetched = runCatchingSafe {
                        EpisodeArt.forSeason(
                            sourceId = item.sourceId,
                            title = mediaTitle,
                            seasonNumber = nextSeasonNumber ?: 1,
                            episodes = artEpisodes.ifEmpty { listOf(next) },
                        )
                    }.getOrNull().orEmpty()
                    if (fetched.isNotEmpty()) {
                        Store.saveEpisodeArt(artKey, fetched)
                        UiCache.episodeThumbs[artKey] = fetched
                    }
                    fetched
                }
                val artUrl = thumbs[next.number] ?: return@launch
                val downloaded = downloadThumbnail(artUrl, nextFile) ?: return@launch
                Store.saveUpNext(nextEntry.copy(thumbnailPath = downloaded))
            } finally {
                backup?.let { runCatching { it.delete() } }
            }
        }
    }

    fun openPlayer(ep: EpisodeItem?, servers: List<StreamServer>, server: StreamServer) {
        if (ep?.upcoming == true) return
        Store.lastProvider = server.provider.substringBefore(" (").trim()
        Store.lastLanguageKind = server.languageKind
        Store.lastLanguageLabel = server.languageLabel
        val season = details?.seasons?.firstOrNull { it.id == selectedSeasonId }
        val progress = Store.getProgress(
            progressKey(item.sourceId, item.id, season?.number, ep?.number)
        )
        onPlay(
            Route.Player(
                media = item,
                details = details,
                episode = ep,
                seasonId = if (ep != null) selectedSeasonId else null,
                seasonNumber = season?.number,
                servers = servers,
                server = server,
                startPositionMs = progress?.positionMs ?: 0L,
            )
        )
    }

    fun restoreOpenerFocus(episodeId: String?, movie: Boolean) {
        scope.launch {
            withFrameNanos { }
            if (movie) {
                requestFocusNow(overviewActionFocus, attempts = 24)
            } else if (episodeId != null) {
                if (!focusEpisode(episodeId)) {
                    if (!focusSelectedSeason()) requestFocusNow(listAnchorFocus, attempts = 16)
                }
            } else {
                if (!focusSelectedSeason()) requestFocusNow(listAnchorFocus, attempts = 16)
            }
        }
    }

    fun openSheet(ep: EpisodeItem?) {
        if (ep?.upcoming == true) return
        sheetEpisode = ep
        sheetOpen = true
        sheetServers = emptyList()
        sheetError = null
        sheetLoading = true
        sheetLang = null
        scope.launch {
            runCatchingSafe { ServerCache.servers(source, item, ep?.id ?: item.id) }
                .onSuccess { list ->
                    sheetServers = list
                    if (list.isEmpty()) {
                        sheetError = t("common.no_streams_available")
                    } else {
                        val options = list.map { LangOption(it.languageKind, it.languageLabel) }.distinct()
                        sheetLang = options.firstOrNull {
                            it.kind == LanguageKind.DUB && isGermanLanguageLabel(it.label)
                        } ?: options.firstOrNull {
                            isGermanLanguageLabel(it.label)
                        } ?: options.first()
                    }
                }
                .onFailure {
                    ErrorReports.report(
                        "servers",
                        it.message ?: it.javaClass.simpleName,
                        it,
                        mapOf("source" to item.sourceId),
                    )
                    sheetError = it.message ?: t("stream.list_load_failed")
                }
            sheetLoading = false
        }
    }

    fun playDirect(ep: EpisodeItem?) {
        if (ep?.upcoming == true) return
        val lookupKey = ep?.id ?: item.id
        // Ignore repeated OK presses while the same lookup is already in flight.
        if (directBusyKey == lookupKey) return
        directJob?.cancel()
        directBusyKey = lookupKey
        directJob = scope.launch {
            try {
                val result = runCatchingSafe { ServerCache.servers(source, item, lookupKey) }
                val list = result.getOrNull()
                if (list.isNullOrEmpty()) {
                    // Fall back to the stream picker so the error and retry stay available.
                    sheetEpisode = ep
                    sheetOpen = true
                    sheetServers = emptyList()
                    sheetLoading = false
                    sheetLang = null
                    sheetError =
                        result.exceptionOrNull()?.message ?: t("common.no_streams_available")
                    return@launch
                }
                val server = pickDefaultServer(list)
                openPlayer(ep, list, server)
            } finally {
                if (directBusyKey == lookupKey) directBusyKey = null
            }
        }
    }

    val portraitInsets = if (portrait) Modifier.safeDrawingPadding() else Modifier
    Box(Modifier.fillMaxSize().background(Palette.Bg).then(portraitInsets)) {
        val banner = details?.summary?.banner ?: item.banner
        val backdrop = banner ?: details?.summary?.poster ?: item.poster
        DetailBackdrop(backdrop)

        when {
            loading && details == null -> LoadingBox(
                showBackdrop = !backdrop.isNullOrBlank(),
                modifier = Modifier.focusRequester(pageAnchorFocus).focusable(),
            )

            details == null && error != null -> ErrorBox(
                showBackdrop = !backdrop.isNullOrBlank(),
                message = error ?: "",
                onRetry = { reloadKey++ },
                onBack = onBack,
            )

            else -> {
                val d = details ?: return@Box
                val posterModel = d.summary.poster ?: item.poster
                val showEpisodes = stage == DetailStage.EPISODES && !d.isMovie
                if (!showEpisodes) {
                    val progress = remember(item.sourceId, item.id, d.isMovie) {
                        if (d.isMovie) {
                            Store.getProgress(progressKey(item.sourceId, item.id, null, null))
                        } else null
                    }
                    val movieBusy = d.isMovie && directBusyKey == item.id
                    val trailerUrl = d.trailerUrl?.takeIf { it.isNotBlank() }
                    val favoriteItem = item.copy(
                        title = d.summary.title.ifBlank { item.title },
                        poster = d.summary.poster ?: item.poster,
                        banner = d.summary.banner ?: item.banner,
                    )
                    val isFavorite = Store.isFavorite(item.sourceId, item.id)
                    val buttonsAlpha = animateFloatAsState(
                        targetValue = if (infoFocused) 0.38f else 1f,
                        animationSpec = tween(220, easing = FastOutSlowInEasing),
                        label = "overviewButtonsAlpha",
                    )
                    val focusInfoFromButtons: (Key) -> Boolean = { key ->
                        if (!portrait && key == Key.DirectionUp) {
                            scope.launch {
                                withFrameNanos { }
                                requestFocusNow(infoFocus, attempts = 24)
                            }
                            true
                        } else false
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .then(if (handheld) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                            .padding(horizontal = if (portrait) 16.dp else 40.dp)
                            .padding(vertical = if (portrait) 16.dp else 0.dp),
                        verticalArrangement = if (portrait) Arrangement.Top else Arrangement.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { infoFocused = it.isFocused }
                                .focusRequester(infoFocus)
                                .focusable(enabled = !portrait)
                                .directionKeyHandler { key ->
                                    when (key) {
                                        Key.DirectionDown -> {
                                            val target = when (overviewLastButton) {
                                                1 -> if (trailerUrl != null) trailerFocus else overviewActionFocus
                                                2 -> favoriteFocus
                                                else -> overviewActionFocus
                                            }
                                            scope.launch {
                                                withFrameNanos { }
                                                requestFocusNow(target, attempts = 24)
                                            }
                                            true
                                        }

                                        Key.DirectionUp,
                                        Key.DirectionLeft,
                                        Key.DirectionRight -> true

                                        else -> false
                                    }
                                },
                        ) {
                            DetailHero(
                                details = d,
                                item = item,
                                posterModel = posterModel,
                                expanded = infoFocused,
                                portrait = portrait,
                                handheld = handheld,
                                landscapeCover = isLandscapeCover(item.sourceId),
                            )
                        }
                        Spacer(Modifier.height(24.dp))
                        Row(
                            modifier = Modifier.graphicsLayer { alpha = if (portrait) 1f else buttonsAlpha.value }
                                .then(if (portrait) Modifier.horizontalScroll(rememberScrollState()) else Modifier),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            PrimaryButton(
                                text = when {
                                    movieBusy -> t("stream.searching_ellipsis")
                                    d.isMovie && progress != null && progress.positionMs > 4000 ->
                                        t("detail.resume", formatTime(progress.positionMs))

                                    d.isMovie -> t("detail.play")
                                    else -> t("detail.choose_episode")
                                },
                                onClick = {
                                    if (d.isMovie) {
                                        playDirect(null)
                                    } else {
                                        didInitialFocus = false
                                        restoreEpisodeFocus = false
                                        focusOnSeasonRail = false
                                        onStageChange(DetailStage.EPISODES)
                                    }
                                },
                                icon = when {
                                    movieBusy -> null
                                    d.isMovie -> KawaIcons.Play
                                    else -> KawaIcons.ArrowRight
                                },
                                modifier = Modifier.directionKeyHandler(focusInfoFromButtons),
                                focusRequester = overviewActionFocus,
                                onFocusChanged = { focused ->
                                    if (focused) overviewLastButton = 0
                                },
                            )
                            if (trailerUrl != null) {
                                SecondaryButton(
                                    text = t("detail.trailer"),
                                    onClick = { openTrailer(context, trailerUrl) },
                                    icon = KawaIcons.Play,
                                    modifier = Modifier.directionKeyHandler(focusInfoFromButtons),
                                    focusRequester = trailerFocus,
                                    onFocusChanged = { focused ->
                                        if (focused) overviewLastButton = 1
                                    },
                                )
                            }
                            IconActionButton(
                                icon = if (isFavorite) KawaIcons.HeartFilled else KawaIcons.Heart,
                                contentDescription = if (isFavorite) t("favorites.remove") else t("favorites.add"),
                                onClick = { toggleFavoriteWithToast(favoriteItem, isFavorite) },
                                tint = if (isFavorite) Palette.Negative else null,
                                modifier = Modifier.directionKeyHandler(focusInfoFromButtons),
                                focusRequester = favoriteFocus,
                                onFocusChanged = { focused ->
                                    if (focused) overviewLastButton = 2
                                },
                            )
                        }
                    }
                } else {
                    val handheld = isHandheld()
                    Column(
                        Modifier.fillMaxSize()
                            .then(if (handheld && !portrait) Modifier.statusBarsPadding() else Modifier)
                            .padding(horizontal = if (portrait) 16.dp else 40.dp),
                    ) {
                        Spacer(Modifier.height(if (portrait) 12.dp else 22.dp))
                        Text(
                            text = d.summary.title.ifBlank { item.title },
                            color = Palette.Text,
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth()
                                .then(if (handheld) Modifier.basicMarquee(iterations = Int.MAX_VALUE) else Modifier),
                        )
                        Spacer(Modifier.height(if (portrait) 12.dp else 16.dp))
                        val seasons: @Composable (Modifier) -> Unit = { railModifier ->
                            SeasonRail(
                                seasons = d.seasons,
                                portrait = portrait,
                                selectedId = selectedSeasonId,
                                listState = seasonListState,
                                controller = seasonController,
                                onItemFocused = { seasonId ->
                                    focusOnSeasonRail = true
                                    memory.focusedSeasonId = seasonId
                                },
                                onFocusRight = { focusEpisodeListFromSeasons() },
                                onSelect = { season ->
                                    if (selectedSeasonId != season.id) {
                                        selectedSeasonId = season.id
                                        episodes = emptyList()
                                        episodesSeasonId = null
                                        episodesError = null
                                        episodesLoading = true
                                        restoreEpisodeFocus = false
                                        focusEpisodeId = null
                                        // The season row stays focused: no focus is left on a disposed episode row.
                                    }
                                    seasonResetPending = true
                                },
                                modifier = railModifier,
                            )
                        }
                        if (portrait && d.seasons.isNotEmpty()) {
                            seasons(Modifier.fillMaxWidth())
                            Spacer(Modifier.height(10.dp))
                        }
                        Row(Modifier.fillMaxWidth().weight(1f)) {
                            if (!portrait && d.seasons.isNotEmpty()) {
                                seasons(Modifier.width(DetailRailWidth).fillMaxHeight())
                                Spacer(Modifier.width(DetailRailGap))
                            }
                            Box(Modifier.weight(1f).fillMaxHeight()) {
                                val episodesResolving = episodesLoading ||
                                        selectedSeasonId == null ||
                                        (episodesSeasonId != selectedSeasonId && episodes.isEmpty())
                                when {
                                    episodesResolving -> LoadingBox(
                                        showBackdrop = !backdrop.isNullOrBlank(),
                                        label = t("detail.loading_episodes"),
                                        modifier = if (d.seasons.isEmpty()) {
                                            Modifier.focusRequester(listAnchorFocus).focusable()
                                        } else {
                                            Modifier
                                        },
                                    )

                                    episodesError != null -> ErrorBox(
                                        showBackdrop = !backdrop.isNullOrBlank(),
                                        message = episodesError ?: "",
                                        onRetry = { reloadEpisodes() },
                                    )

                                    episodes.isEmpty() -> Column(
                                        modifier = Modifier.fillMaxSize(),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.Center,
                                    ) {
                                        Text(
                                            text = t("detail.no_episodes"),
                                            color = Palette.Secondary,
                                            style = MaterialTheme.typography.bodyLarge,
                                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                            modifier = Modifier.padding(32.dp),
                                        )
                                        Spacer(Modifier.height(8.dp))
                                        SecondaryButton(
                                            text = t("common.try_again"),
                                            onClick = { reloadEpisodes() },
                                            focusRequester = emptyFocus,
                                            onFocusChanged = { focused ->
                                                if (focused) {
                                                    focusOnSeasonRail = false
                                                }
                                            },
                                        )
                                    }

                                    else -> {
                                        val currentSeasonNumber = remember(d.seasons, selectedSeasonId) {
                                            d.seasons.firstOrNull { it.id == selectedSeasonId }?.number
                                        }
                                        CompositionLocalProvider(LocalManagedFocusScroll provides true) {
                                            LazyColumn(
                                                state = episodeListState,
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .then(episodeKeyModifier)
                                                    .then(rememberSoftEdgeFade(episodeListState)),
                                                contentPadding = PaddingValues(bottom = 32.dp),
                                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                            ) {
                                                itemsIndexed(
                                                    episodes,
                                                    key = { _, ep -> ep.id },
                                                    contentType = { _, _ -> "episode" },
                                                ) { index, ep ->
                                                    val progress = remember(
                                                        ep.id,
                                                        ep.number,
                                                        currentSeasonNumber,
                                                        watchedRevision,
                                                        item.sourceId,
                                                        item.id,
                                                    ) {
                                                        Store.getProgress(
                                                            progressKey(
                                                                item.sourceId,
                                                                item.id,
                                                                currentSeasonNumber,
                                                                ep.number
                                                            )
                                                        )
                                                    }
                                                    EpisodeRow(
                                                        portrait = portrait,
                                                        episode = ep,
                                                        showNumber = (currentSeasonNumber ?: 1) > 0,
                                                        progress = progress,
                                                        previewImage = episodeThumbs[ep.number],
                                                        previewLoading = episodeThumbsLoading,
                                                        busy = directBusyKey == ep.id,
                                                        onClick = { playDirect(ep) },
                                                        onLongClick = { actionEpisode = ep },
                                                        onFocusChanged = { focused ->
                                                            if (focused) {
                                                                episodeController.onItemFocused(index)
                                                                focusOnSeasonRail = false
                                                                rememberFocusedEpisode(ep.id)
                                                            }
                                                        },
                                                        focusRequester = episodeController.requester(index),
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

        }

    }

    val menuEp = actionEpisode
    if (menuEp != null) {
        val menuSeasonNumber = details?.seasons?.firstOrNull { it.id == selectedSeasonId }?.number
        val menuIsMovie = menuSeasonNumber != null && menuSeasonNumber <= 0
        val menuKey = progressKey(item.sourceId, item.id, menuSeasonNumber, menuEp.number)
        val menuWatched = remember(watchedRevision, menuKey) { Store.getProgress(menuKey)?.watched == true }
        EpisodeActionMenu(
            title = if (menuIsMovie) menuEp.title else "${menuEp.number}. ${menuEp.title}",
            watched = menuWatched,
            onToggleWatched = {
                applyWatched(listOf(menuEp), !menuWatched)
                actionEpisode = null
                restoreOpenerFocus(menuEp.id, movie = false)
            },
            onMarkUntil = {
                applyWatched(episodes.filter { it.number <= menuEp.number }, true)
                actionEpisode = null
                restoreOpenerFocus(menuEp.id, movie = false)
            },
            onPickStream = {
                val ep = menuEp
                actionEpisode = null
                openSheet(ep)
            },
            onDismiss = {
                actionEpisode = null
                restoreOpenerFocus(menuEp.id, movie = false)
            },
        )
    }

    if (sheetOpen) {
        val sheetSeasonNumber = details?.seasons?.firstOrNull { it.id == selectedSeasonId }?.number
        PlaySheet(
            title = sheetEpisode?.let { ep ->
                if (sheetSeasonNumber != null && sheetSeasonNumber <= 0) ep.title
                else "${ep.number}. ${ep.title}"
            } ?: item.title,
            loading = sheetLoading,
            error = sheetError,
            servers = sheetServers,
            selectedLang = sheetLang,
            onSelectLang = { sheetLang = it },
            onRetry = { openSheet(sheetEpisode) },
            onDismiss = {
                val ep = sheetEpisode
                sheetOpen = false
                restoreOpenerFocus(ep?.id, movie = ep == null)
            },
            focusRequester = sheetFocus,
            onPick = { server ->
                sheetOpen = false
                openPlayer(sheetEpisode, sheetServers, server)
            },
        )
    }
}
