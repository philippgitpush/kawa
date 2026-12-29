package com.philippgitpush.kawa.ui

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.philippgitpush.kawa.data.ContentCache
import com.philippgitpush.kawa.data.ErrorReports
import com.philippgitpush.kawa.data.EpisodeArt
import com.philippgitpush.kawa.data.EpisodeItem
import com.philippgitpush.kawa.data.EpisodeLanguageKind
import com.philippgitpush.kawa.data.I18n
import com.philippgitpush.kawa.data.LanguageKind
import com.philippgitpush.kawa.data.MediaDetails
import com.philippgitpush.kawa.data.MediaInfo
import com.philippgitpush.kawa.data.MediaSummary
import com.philippgitpush.kawa.data.ProgressEntry
import com.philippgitpush.kawa.data.ServerCache
import com.philippgitpush.kawa.data.Source
import com.philippgitpush.kawa.data.Store
import com.philippgitpush.kawa.data.StreamServer
import com.philippgitpush.kawa.data.Trailers
import com.philippgitpush.kawa.data.isGermanLanguageLabel
import com.philippgitpush.kawa.data.localizeMediaStatus
import com.philippgitpush.kawa.data.localizeSeasonLabel
import com.philippgitpush.kawa.data.pickDefaultServer
import com.philippgitpush.kawa.data.progressKey
import com.philippgitpush.kawa.data.runCatchingSafe
import com.philippgitpush.kawa.data.t
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

private data class LangOption(val kind: LanguageKind, val label: String)

enum class DetailStage { OVERVIEW, EPISODES }

/**
 * Per-title detail state that survives the route being unmounted while the player is open.
 * Mirrors the LazyListState retention pattern used by UiCache for home rows.
 */
private class DetailMemoryState {
    var seasonId: String? = null
    var focusedSeasonId: String? = null
    var focusedEpisodeId: String? = null
    val focusedEpisodeBySeason = HashMap<String, String>()
    val episodeListState = LazyListState()
    val seasonListState = LazyListState()
}

private object DetailMemory {
    private val entries = HashMap<String, DetailMemoryState>()
    fun forKey(key: String): DetailMemoryState = entries.getOrPut(key) { DetailMemoryState() }
    fun clear() = entries.clear()
}

internal fun resetDetailMemory() {
    DetailMemory.clear()
}

private val DetailHorizontalScrim = Brush.horizontalGradient(
    0f to Palette.Bg.copy(alpha = 0.97f),
    0.42f to Palette.Bg.copy(alpha = 0.86f),
    0.76f to Palette.Bg.copy(alpha = 0.42f),
    1f to Palette.Bg.copy(alpha = 0.20f),
)

private val DetailVerticalScrim = Brush.verticalGradient(
    0f to Palette.Deep.copy(alpha = 0.50f),
    0.22f to Palette.Bg.copy(alpha = 0.58f),
    0.56f to Palette.Bg.copy(alpha = 0.94f),
    1f to Palette.Deep.copy(alpha = 0.99f),
)

private val DetailRailWidth = 180.dp
private val DetailRailGap = 24.dp

private val MetaChipShape = RoundedCornerShape(6.dp)
private val PosterArtShape = RoundedCornerShape(14.dp)
private val SeasonShape = RoundedCornerShape(8.dp)
private val EpisodeShape = RoundedCornerShape(10.dp)
private val EpisodeThumbShape = RoundedCornerShape(8.dp)
private val ProviderShape = RoundedCornerShape(5.dp)
private val MenuShape = RoundedCornerShape(8.dp)
private val DialogShape = RoundedCornerShape(16.dp)

@Composable
internal fun isHandheldPortrait(): Boolean {
    val configuration = LocalConfiguration.current
    val packageManager = LocalContext.current.packageManager
    val hasLeanback = remember(packageManager) { packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK) }
    val isTv = (configuration.uiMode and Configuration.UI_MODE_TYPE_MASK) == Configuration.UI_MODE_TYPE_TELEVISION
    return !isTv && !hasLeanback && configuration.orientation == Configuration.ORIENTATION_PORTRAIT
}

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
        val needs = overviewLength < 200 || d.genres.isEmpty() || d.year.isNullOrBlank() ||
                d.trailerUrl.isNullOrBlank()
        if (!needs) {
            enrichedTitle = title
            return@LaunchedEffect
        }
        val info = MediaInfo.lookup(title, item.kind, d.isMovie, item.sourceId)
        enrichedTitle = title
        if (info == null) return@LaunchedEffect
        val latest = details ?: d
        val merged = MediaInfo.merge(latest, info)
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
        val cached = UiCache.episodes[key]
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
        UiCache.episodes[key]?.let { return it }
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
                val next = nextEpisode ?: return@launch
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
                            .then(if (portrait) Modifier.verticalScroll(rememberScrollState()) else Modifier)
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
                    Column(Modifier.fillMaxSize().padding(horizontal = if (portrait) 12.dp else 40.dp)) {
                        Spacer(Modifier.height(16.dp))
                        Text(
                            text = d.summary.title.ifBlank { item.title },
                            color = Palette.Text,
                            style = MaterialTheme.typography.headlineMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(14.dp))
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

@Composable
internal fun rememberSoftEdgeFade(
    state: LazyListState,
    top: Dp = 30.dp,
    bottom: Dp = 40.dp,
): Modifier {
    val fadeTop = remember(state) {
        derivedStateOf { state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > 0 }
    }
    val fadeBottom = remember(state) {
        derivedStateOf { state.canScrollForward }
    }
    return remember(state, top, bottom) {
        Modifier.scrollSoftEdgeFade(
            top = top,
            bottom = bottom,
            topActive = { fadeTop.value },
            bottomActive = { fadeBottom.value },
        )
    }
}

@Composable
internal fun rememberSoftEdgeFade(
    state: LazyGridState,
    top: Dp = 30.dp,
    bottom: Dp = 40.dp,
): Modifier {
    val fadeTop = remember(state) {
        derivedStateOf { state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > 0 }
    }
    val fadeBottom = remember(state) {
        derivedStateOf { state.canScrollForward }
    }
    return remember(state, top, bottom) {
        Modifier.scrollSoftEdgeFade(
            top = top,
            bottom = bottom,
            topActive = { fadeTop.value },
            bottomActive = { fadeBottom.value },
        )
    }
}

internal fun Modifier.scrollSoftEdgeFade(
    top: Dp,
    bottom: Dp,
    topActive: () -> Boolean,
    bottomActive: () -> Boolean,
): Modifier {
    if (top <= 0.dp && bottom <= 0.dp) return this
    return this
        .graphicsLayer {
            val fade = (top > 0.dp && topActive()) || (bottom > 0.dp && bottomActive())
            compositingStrategy = if (fade) CompositingStrategy.Offscreen else CompositingStrategy.Auto
        }
        .drawWithCache {
            val h = size.height
            val topFull = top.toPx().coerceAtLeast(0f)
            val bottomFull = bottom.toPx().coerceAtLeast(0f)
            val transparent = Color.Black.copy(alpha = 0f)
            val topPx = if (topFull > 0f && topActive()) topFull else 0f
            val bottomPx = if (bottomFull > 0f && bottomActive()) bottomFull else 0f
            val scale = if (topPx + bottomPx > h) h / (topPx + bottomPx) else 1f
            val topHeight = topPx * scale
            val bottomHeight = bottomPx * scale
            val bottomY = h - bottomHeight
            val topBrush = if (topHeight > 0f) Brush.verticalGradient(
                listOf(transparent, Color.Black), endY = topHeight,
            ) else null
            val bottomBrush = if (bottomHeight > 0f) Brush.verticalGradient(
                listOf(Color.Black, transparent), startY = bottomY, endY = h,
            ) else null
            onDrawWithContent {
                drawContent()
                if (h <= 1f) return@onDrawWithContent
                // The center is fully opaque, so only the edge strips need blending.
                if (topBrush != null) drawRect(
                    brush = topBrush, size = size.copy(height = topHeight), blendMode = BlendMode.DstIn,
                )
                if (bottomBrush != null) drawRect(
                    brush = bottomBrush, topLeft = androidx.compose.ui.geometry.Offset(0f, bottomY),
                    size = size.copy(height = bottomHeight), blendMode = BlendMode.DstIn,
                )
            }
        }
}

private data class MetaFact(val text: String, val accent: Boolean = false)

/**
 * Static backdrop and scrims live in their own retained graphics layer so animating the hero
 * content (expand/collapse overview) only redraws the moving content, not the full-screen
 * image + two full-screen gradients every frame.
 */
@Composable
private fun DetailBackdrop(backdrop: String?) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer(),
    ) {
        if (!backdrop.isNullOrBlank()) {
            AsyncImage(
                model = backdrop,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(DetailHorizontalScrim)
                .background(DetailVerticalScrim)
        )
    }
}

@Composable
private fun DetailHero(
    details: MediaDetails,
    item: MediaSummary,
    posterModel: String?,
    expanded: Boolean,
    portrait: Boolean,
) {
    val d = details
    val seasonCount = remember(d.seasons) {
        d.seasons.map { it.number }.filter { it > 0 }.distinct().size
    }
    val metaParts = remember(
        d.isMovie,
        d.year,
        d.rating,
        d.status,
        d.episodeCount,
        d.runtimeMinutes,
        seasonCount,
        I18n.effectiveLanguage,
    ) {
        buildList {
            d.year?.takeIf { it.isNotBlank() }?.let { add(MetaFact(it)) }
            d.rating?.let {
                add(
                    MetaFact(
                        String.format(if (I18n.isEnglish) Locale.US else Locale.GERMANY, "%.1f / 10", it),
                        accent = true
                    )
                )
            }
            d.status?.takeIf { it.isNotBlank() }?.let { add(MetaFact(localizeMediaStatus(it) ?: it)) }
            if (d.isMovie) {
                d.runtimeMinutes?.let { add(MetaFact(t("detail.minutes_short", it))) }
            } else {
                d.episodeCount?.let { add(MetaFact(t("detail.episode_count", it))) }
                if (seasonCount > 1) add(MetaFact(t("detail.season_count", seasonCount)))
                d.runtimeMinutes?.let { add(MetaFact(t("detail.minutes_per_episode", it))) }
            }
        }
    }

    Column(Modifier.fillMaxWidth()) {
        AnimatedVisibility(
            visible = portrait || !expanded,
            enter = fadeIn(tween(180)) + expandVertically(
                animationSpec = tween(260, easing = FastOutSlowInEasing),
                expandFrom = Alignment.Top,
            ),
            exit = fadeOut(tween(140)) + shrinkVertically(
                animationSpec = tween(220, easing = FastOutSlowInEasing),
                shrinkTowards = Alignment.Top,
            ),
        ) {
            Box(
                modifier = Modifier
                    .padding(bottom = 10.dp)
                    .width(120.dp)
                    .height(180.dp)
                    .clip(PosterArtShape)
                    .background(Palette.Card)
                    .border(1.dp, Palette.HairlineStrong, PosterArtShape),
            ) {
                CoverImage(
                    model = posterModel,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    iconSize = 32.dp,
                )
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0.62f to Color.Transparent,
                                1f to Palette.Deep.copy(alpha = 0.38f),
                            )
                        ),
                )
            }
        }
        Text(
            text = d.summary.title.ifBlank { item.title },
            color = Palette.Text,
            style = MaterialTheme.typography.headlineLarge.copy(
                fontSize = 32.sp,
                lineHeight = 36.sp,
            ),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
        if (metaParts.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = if (portrait) Modifier.horizontalScroll(rememberScrollState()) else Modifier,
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                metaParts.forEachIndexed { index, part ->
                    if (index > 0) {
                        Box(
                            Modifier
                                .size(3.dp)
                                .clip(CircleShape)
                                .background(Palette.Muted.copy(alpha = 0.75f)),
                        )
                    }
                    Text(
                        text = part.text,
                        color = if (part.accent) Palette.AccentHigh else Palette.Secondary,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = 14.sp,
                            lineHeight = 19.sp,
                            fontWeight = if (part.accent) FontWeight.SemiBold else FontWeight.Medium,
                        ),
                        maxLines = 1,
                    )
                }
            }
        }
        if (d.genres.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            if (portrait || expanded) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    d.genres.forEach { InfoChip(it) }
                }
            } else {
                val genres = remember(d.genres) { d.genres.take(6) }
                val extraGenres = d.genres.size - genres.size
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    genres.forEach { InfoChip(it) }
                    if (extraGenres > 0) InfoChip("+$extraGenres")
                }
            }
        }
        if (!d.overview.isNullOrBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = d.overview,
                color = Palette.Secondary,
                style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 21.sp),
                maxLines = if (portrait) Int.MAX_VALUE else if (expanded) 12 else 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize(tween(240, easing = FastOutSlowInEasing)),
            )
        }
        AnimatedVisibility(
            visible = portrait || expanded,
            enter = fadeIn(tween(200)) + expandVertically(
                animationSpec = tween(240, easing = FastOutSlowInEasing),
                expandFrom = Alignment.Top,
            ),
            exit = fadeOut(tween(140)) + shrinkVertically(
                animationSpec = tween(200, easing = FastOutSlowInEasing),
                shrinkTowards = Alignment.Top,
            ),
        ) {
            DetailCredits(
                details = d,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

@Composable
private fun DetailCredits(details: MediaDetails, modifier: Modifier = Modifier) {
    val d = details
    val studio = d.studio?.trim().orEmpty().takeIf { it.isNotEmpty() }
    val originalTitle = d.originalTitle?.trim().orEmpty().takeIf {
        it.isNotEmpty() && !it.equals(d.summary.title, ignoreCase = true)
    }
    val cast = d.cast.take(6)
    if (studio == null && originalTitle == null && cast.isEmpty()) return
    val hasOther = studio != null || originalTitle != null
    Column(modifier.fillMaxWidth()) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(Palette.Hairline),
        )
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
            verticalAlignment = Alignment.Top,
        ) {
            if (studio != null) {
                CreditField(
                    label = "Studio",
                    value = studio,
                    modifier = Modifier.weight(if (hasOther) 0.9f else 1f),
                )
            }
            if (originalTitle != null) {
                CreditField(
                    label = t("detail.original_title"),
                    value = originalTitle,
                    modifier = Modifier.weight(1.1f),
                )
            }
            if (cast.isNotEmpty()) {
                CreditField(
                    label = t("detail.cast"),
                    value = cast.joinToString(", "),
                    modifier = Modifier.weight(if (hasOther) 1.8f else 1f),
                    maxLines = 2,
                )
            }
        }
    }
}

@Composable
private fun CreditField(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    maxLines: Int = 1,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label.uppercase(),
            color = Palette.Muted,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 10.sp,
                lineHeight = 12.sp,
                letterSpacing = 0.9.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            maxLines = 1,
        )
        Text(
            text = value,
            color = Palette.Text,
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp),
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun openTrailer(context: Context, trailerUrl: String) {
    val videoId = Trailers.youtubeId(trailerUrl)
    if (videoId != null) {
        val watchIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://www.youtube.com/watch?v=$videoId"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { context.startActivity(watchIntent) }.isSuccess) return
        val appIntent = Intent(Intent.ACTION_VIEW, Uri.parse("vnd.youtube:$videoId"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { context.startActivity(appIntent) }.isSuccess) return
    }
    val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse(trailerUrl))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(webIntent) }
}

@Composable
private fun InfoChip(text: String) {
    Box(
        modifier = Modifier
            .clip(MetaChipShape)
            .background(Palette.Raised.copy(alpha = 0.55f))
            .border(1.dp, Palette.Hairline, MetaChipShape)
            .padding(horizontal = 9.dp, vertical = 4.dp),
    ) {
        Text(
            text = text,
            color = Palette.Secondary,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, lineHeight = 14.sp),
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
private fun SeasonRail(
    seasons: List<com.philippgitpush.kawa.data.SeasonRef>,
    portrait: Boolean,
    selectedId: String?,
    listState: LazyListState,
    controller: RowFocusController,
    onSelect: (com.philippgitpush.kawa.data.SeasonRef) -> Unit,
    modifier: Modifier = Modifier,
    onItemFocused: (String) -> Unit = {},
    onFocusUpFromFirst: (() -> Unit)? = null,
    onFocusRight: (() -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()
    rememberTouchScrollFocus(listState) { index ->
        if (seasons.isNotEmpty()) {
            controller.focusVisible(index.coerceIn(0, seasons.lastIndex))
        }
    }
    val keyModifier = remember(controller, scope, portrait, onFocusUpFromFirst, onFocusRight) {
        Modifier.directionKeyHandlerWithRepeat { key, repeat ->
            val count = controller.itemCount
            if (count <= 0) return@directionKeyHandlerWithRepeat true
            val base = controller.currentIndex.coerceIn(0, count - 1)
            val railKey = if (portrait) when (key) {
                Key.DirectionLeft -> Key.DirectionUp
                Key.DirectionRight -> Key.DirectionDown
                Key.DirectionUp -> Key.DirectionLeft
                Key.DirectionDown -> Key.DirectionRight
                else -> key
            } else key
            when (railKey) {
                Key.DirectionUp -> {
                    if (base > 0) {
                        controller.focus(base - 1, scope)
                    } else {
                        onFocusUpFromFirst?.invoke()
                    }
                    true
                }

                Key.DirectionDown -> {
                    if (base < count - 1) controller.focus(base + 1, scope)
                    true
                }

                Key.DirectionLeft -> {
                    controller.cancelNavigation()
                    repeat > 0
                }

                Key.DirectionRight -> {
                    if (onFocusRight != null) {
                        if (repeat == 0) onFocusRight.invoke()
                        true
                    } else {
                        controller.cancelNavigation()
                        repeat > 0
                    }
                }

                else -> false
            }
        }
    }
    val seasonItems: LazyListScope.() -> Unit = {
        val itemModifier = if (portrait) Modifier else Modifier.fillMaxWidth()
        itemsIndexed(
            seasons,
            key = { _, season -> season.id },
            contentType = { _, _ -> "season" }) { index, season ->
            val selected = season.id == selectedId
            TvClickable(
                onClick = { onSelect(season) },
                modifier = itemModifier,
                focusRequester = controller.requester(index),
                onFocusChanged = { focused ->
                    if (focused) {
                        controller.onItemFocused(index)
                        onItemFocused(season.id)
                    }
                },
            ) { focused ->
                val shape = SeasonShape
                Box(
                    modifier = Modifier
                        .then(itemModifier)
                        .clip(shape)
                        .background(
                            when {
                                focused -> Palette.RaisedHigh
                                selected -> Palette.Raised
                                else -> Color.Transparent
                            }
                        )
                        .then(
                            if (focused) Modifier.border(2.dp, Palette.FocusRing, shape)
                            else if (selected) Modifier.border(
                                1.dp,
                                Palette.Accent.copy(alpha = 0.6f),
                                shape
                            ) else Modifier
                        )
                        .padding(horizontal = if (portrait) 8.dp else 18.dp, vertical = 13.dp),
                ) {
                    Text(
                        text = localizeSeasonLabel(season.label),
                        color = if (selected || focused) Palette.Text else Palette.Secondary,
                        style = if (portrait) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleMedium,
                        maxLines = if (portrait) 2 else 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
    CompositionLocalProvider(LocalManagedFocusScroll provides true) {
        if (portrait) {
            LazyRow(
                state = listState,
                modifier = modifier.then(keyModifier),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                content = seasonItems,
            )
        } else {
            LazyColumn(
                state = listState,
                modifier = modifier
                    .then(keyModifier)
                    .then(rememberSoftEdgeFade(listState, top = 22.dp, bottom = 36.dp)),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                contentPadding = PaddingValues(bottom = 32.dp),
                content = seasonItems,
            )
        }
    }
}

@Composable
private fun EpisodeRow(
    portrait: Boolean,
    episode: EpisodeItem,
    showNumber: Boolean,
    progress: ProgressEntry?,
    previewImage: String?,
    previewLoading: Boolean,
    busy: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onFocusChanged: (Boolean) -> Unit,
    onFocusUp: (() -> Unit)? = null,
    focusRequester: FocusRequester?,
) {
    val watched = progress?.watched == true
    val titleText = remember(episode.number, episode.title, showNumber) {
        if (showNumber) "${episode.number}. ${episode.title}" else episode.title
    }
    val previewModel = remember(previewImage, progress?.thumbnailPath) {
        previewImage ?: progress?.thumbnailPath?.let { File(it) }
    }
    val providers = remember(episode.providers) { episode.providers.take(3) }
    val progressFraction = remember(progress, watched) {
        if (!watched && progress != null && progress.durationMs > 0) {
            (progress.positionMs.toFloat() / progress.durationMs).coerceIn(0f, 1f)
        } else null
    }
    val progressText = remember(progress, watched, I18n.effectiveLanguage) {
        if (watched || progress == null || progress.positionMs <= 4000) {
            null
        } else {
            val left = (progress.durationMs - progress.positionMs).coerceAtLeast(0)
            t("home.continue_watching") +
                    " · ${formatTime(progress.positionMs)} / ${formatTime(progress.durationMs)}" +
                    if (left > 0) t("media.time_left", formatDuration(left)) else ""
        }
    }
    val upHandler = onFocusUp
    TvClickable(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (upHandler != null) {
                    Modifier.directionKeyHandler { key ->
                        if (key == Key.DirectionUp) {
                            upHandler()
                            true
                        } else false
                    }
                } else Modifier
            ),
        focusRequester = focusRequester,
        onFocusChanged = onFocusChanged,
        onLongClick = onLongClick,
    ) { focused ->
        val shape = EpisodeShape
        val rowColor = when {
            episode.upcoming -> EpisodeScheduleColor.copy(alpha = if (focused) 0.16f else 0.07f)
            focused -> Palette.Raised.copy(alpha = 0.62f)
            else -> Color.Transparent
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(rowColor)
                .then(if (focused) Modifier.border(1.dp, Palette.HairlineStrong, shape) else Modifier)
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val thumbShape = EpisodeThumbShape
            Box(
                Modifier
                    .then(
                        if (portrait) Modifier.fillMaxWidth(0.32f).aspectRatio(16f / 9f)
                        else Modifier.width(198.dp).height(112.dp)
                    )
                    .clip(thumbShape)
                    .background(Palette.Card)
                    .border(
                        width = if (focused) 3.dp else 1.dp,
                        color = if (focused) Palette.FocusRing else Palette.Hairline,
                        shape = thumbShape,
                    ),
            ) {
                EpisodeThumbnail(
                    model = previewModel,
                    previewLoading = previewLoading,
                )
                if (busy) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(Palette.Deep.copy(alpha = 0.55f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(
                            color = Palette.AccentHigh,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
                if (watched) {
                    Box(
                        Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(Palette.Accent)
                            .border(1.5.dp, Color.White, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = KawaIcons.Check,
                            contentDescription = t("detail.watched"),
                            tint = Color.White,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                if (progressFraction != null) {
                    Box(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(4.dp)
                            .background(Palette.ImageShade),
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth(progressFraction)
                                .height(4.dp)
                                .background(Palette.AccentHigh),
                        )
                    }
                }
            }
            Spacer(Modifier.width(if (portrait) 8.dp else 22.dp))
            Column(Modifier.weight(1f)) {
                val marquee = if (focused) Modifier.basicMarquee(iterations = Int.MAX_VALUE) else Modifier
                if (!episode.upcoming || showNumber) {
                    Text(
                        text = if (episode.upcoming) t("media.episode", episode.number) else titleText,
                        color = Palette.Text,
                        style = MaterialTheme.typography.titleLarge.copy(fontSize = 19.sp),
                        modifier = Modifier.fillMaxWidth().then(marquee),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (!episode.upcoming && !episode.titleOriginal.isNullOrBlank() && episode.titleOriginal != episode.title) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = episode.titleOriginal,
                        color = Palette.Muted,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.fillMaxWidth().then(marquee),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (episode.upcoming || episode.labels.isNotEmpty()) {
                    if (!episode.upcoming || showNumber) Spacer(Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (episode.upcoming) {
                            EpisodeBadge(EpisodeScheduleColor, emphasis = true) {
                                Text(
                                    episode.title,
                                    color = EpisodeScheduleColor,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        }
                        val labelColor = if (episode.upcoming) EpisodeScheduleColor else Palette.Secondary
                        episode.labels.forEach { label ->
                            EpisodeBadge(labelColor) {
                                Text(label, color = labelColor, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
                if (episode.languages.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val groups = episode.languages.groupBy { it.kind }
                        (EpisodeLanguageKind.entries + listOf(null)).forEach { kind ->
                            val languages = groups[kind]?.distinctBy { it.label } ?: return@forEach
                            val (role, tint) = when (kind) {
                                EpisodeLanguageKind.AUDIO -> t("detail.badge_audio") to Palette.AccentHigh
                                EpisodeLanguageKind.SUBTITLES -> t("detail.badge_subtitles") to EpisodeSubtitleColor
                                null -> t("detail.badge_language") to Palette.Secondary
                            }
                            EpisodeBadge(tint) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        text = role,
                                        modifier = Modifier.align(Alignment.CenterVertically),
                                        color = tint,
                                        style = MaterialTheme.typography.labelSmall,
                                    )
                                    languages.forEach { language ->
                                        EpisodeFlag(
                                            language.flag,
                                            language.label,
                                            Modifier.align(Alignment.CenterVertically)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                if (episode.providers.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        providers.forEach { provider ->
                            Box(
                                modifier = Modifier
                                    .clip(ProviderShape)
                                    .background(Palette.Raised.copy(alpha = 0.8f))
                                    .padding(horizontal = 9.dp, vertical = 4.dp),
                            ) {
                                Text(
                                    text = provider,
                                    color = Palette.Secondary,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
                if (watched) {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = KawaIcons.Check,
                            contentDescription = null,
                            tint = Palette.AccentHigh,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = t("detail.watched"),
                            color = Palette.AccentHigh,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                        )
                    }
                } else if (progressText != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = progressText,
                        color = Palette.AccentHigh,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

private val EpisodeScheduleColor = Color(0xFFFFCF78)
private val EpisodeSubtitleColor = Color(0xFFCAB6FF)

@Composable
private fun EpisodeBadge(tint: Color, emphasis: Boolean = false, content: @Composable () -> Unit) {
    Row(
        modifier = Modifier.clip(ProviderShape)
            .background(tint.copy(alpha = if (emphasis) 0.22f else 0.10f))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

@Composable
private fun EpisodeFlag(flag: String?, label: String, modifier: Modifier = Modifier) {
    val code = flag?.trim()?.lowercase()
    if (code != "de" && code != "us" && code != "jp") {
        Text(label, modifier, color = Palette.Text, style = MaterialTheme.typography.labelSmall)
        return
    }

    Canvas(
        modifier.size(16.dp)
            .clip(CircleShape)
            .border(1.dp, Color.White, CircleShape)
            .semantics { contentDescription = label },
    ) {
        if (code == "jp") {
            drawRect(Color.White)
            drawCircle(Color(0xFFBC002D), radius = size.minDimension * 0.28f)
        } else if (code == "de") {
            val stripe = size.height / 3f
            drawRect(Color(0xFF171717), size = Size(size.width, stripe))
            drawRect(Color(0xFFDD0000), Offset(0f, stripe), Size(size.width, stripe))
            drawRect(Color(0xFFFFCE00), Offset(0f, 2 * stripe), Size(size.width, stripe))
        } else {
            drawRect(Color.White)
            val stripe = size.height / 13f
            for (index in 0 until 13 step 2) {
                drawRect(Color(0xFFB22234), Offset(0f, index * stripe), Size(size.width, stripe))
            }
            val canton = Size(size.width * 0.42f, stripe * 7f)
            drawRect(Color(0xFF3C3B6E), size = canton)
            for (row in 1..2) {
                for (column in 1..3) {
                    drawCircle(
                        Color.White,
                        stripe * 0.44f,
                        Offset(canton.width * column / 4f, canton.height * row / 3f)
                    )
                }
            }
        }
    }
}

@Composable
private fun EpisodeThumbnail(
    model: Any?,
    previewLoading: Boolean,
) {
    var loaded by remember(model) { mutableStateOf(false) }
    var failed by remember(model) { mutableStateOf(false) }

    Box(Modifier.fillMaxSize()) {
        // Blue-tinted placeholder shown below the image (also the permanent fallback).
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(CoverPlaceholderBrush),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = KawaIcons.ImagePlaceholder,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.34f),
                modifier = Modifier.size(36.dp),
            )
        }

        if (model != null && !failed) {
            AsyncImage(
                model = model,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                onLoading = { loaded = false },
                onSuccess = { loaded = true },
                onError = { failed = true; loaded = false },
                modifier = Modifier.fillMaxSize(),
            )
        }

        val fetching = when {
            model == null -> previewLoading
            failed -> false
            else -> !loaded
        }
        if (fetching) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(Palette.Deep.copy(alpha = 0.62f)),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(
                    color = Palette.AccentHigh,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(13.dp),
                )
            }
        }
    }
}

@Composable
private fun EpisodeActionMenu(
    title: String,
    watched: Boolean,
    onToggleWatched: () -> Unit,
    onMarkUntil: () -> Unit,
    onPickStream: () -> Unit,
    onDismiss: () -> Unit,
) {
    val focus = remember { FocusRequester() }
    Dialog(
        onDismissRequest = {
            onDismiss()
        },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        ProvideKawaDensity {
            LaunchedEffect(Unit) {
                if (!requestFocusNow(focus, attempts = 24)) {
                    requestFocusRetry(focus, attempts = 6, delayMs = 60)
                }
            }
            ModalBackdrop(
                onDismiss = onDismiss,
                scrimColor = Palette.Deep.copy(alpha = 0.72f),
                modifier = Modifier.onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown &&
                        (event.key == Key.Back || event.key == Key.Escape)
                    ) {
                        onDismiss()
                        true
                    } else false
                },
            ) { panelModifier ->
                Column(
                    modifier = panelModifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 44.dp, bottom = 36.dp)
                        .width(430.dp)
                        .clip(DialogShape)
                        .background(Palette.Deep.copy(alpha = 0.97f))
                        .border(1.dp, Palette.HairlineStrong, DialogShape)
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
                    EpisodeMenuRow(
                        label = if (watched) t("detail.mark_as_unwatched") else t("detail.mark_as_watched"),
                        icon = KawaIcons.Check,
                        focusRequester = focus,
                        onClick = onToggleWatched,
                    )
                    EpisodeMenuRow(
                        label = t("detail.mark_all_up_to_here_as_watched"),
                        icon = KawaIcons.Checks,
                        onClick = onMarkUntil,
                    )
                    EpisodeMenuRow(
                        label = t("detail.choose_stream"),
                        icon = KawaIcons.Server,
                        onClick = onPickStream,
                    )
                }
            }
        }
    }
}

@Composable
private fun EpisodeMenuRow(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    focusRequester: FocusRequester? = null,
) {
    TvClickable(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        focusRequester = focusRequester,
    ) { focused ->
        val shape = MenuShape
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
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (focused) Color.White else Palette.Secondary,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = label,
                color = if (focused) Palette.Text else Palette.Secondary,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun PlaySheet(
    title: String,
    loading: Boolean,
    error: String?,
    servers: List<StreamServer>,
    selectedLang: LangOption?,
    onSelectLang: (LangOption) -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    onPick: (StreamServer) -> Unit,
    focusRequester: FocusRequester,
) {
    val languages = remember(servers) {
        servers.map { LangOption(it.languageKind, it.languageLabel) }.distinct()
    }
    val langServers = remember(servers, selectedLang) {
        servers.filter { selectedLang == null || it.languageLabel == selectedLang.label }
    }
    val serverRows = remember(langServers) {
        val occurrences = mutableMapOf<StreamServer, Int>()
        langServers.map { server ->
            // Equal entries still need separate lazy slots and focus targets.
            val occurrence = occurrences[server] ?: 0
            occurrences[server] = occurrence + 1
            val key = org.json.JSONArray()
                .put(server.provider).put(server.language).put(server.languageKind.name)
                .put(server.languageLabel).put(server.playUrl).put(server.refererPath)
                .put(server.quality ?: org.json.JSONObject.NULL).put(occurrence).toString()
            key to server
        }
    }
    val preferredKey = serverRows.firstOrNull()?.first
    val serverListState = rememberLazyListState()
    val retryFocus = remember { FocusRequester() }
    val serverRequesters = remember(servers) { HashMap<String, FocusRequester>() }
    fun serverRequester(key: String): FocusRequester =
        serverRequesters.getOrPut(key) { FocusRequester() }

    // Only take focus once per load/result; changing the language must never steal focus from a chip.
    var resultFocusDone by remember { mutableStateOf(false) }
    LaunchedEffect(loading) {
        if (loading) resultFocusDone = false
    }
    LaunchedEffect(loading, error, servers) {
        if (loading || resultFocusDone) return@LaunchedEffect
        if (error != null) {
            val ok = requestFocusNow(retryFocus, attempts = 20) ||
                    requestFocusRetry(retryFocus, attempts = 4, delayMs = 60)
            if (ok) resultFocusDone = true
        } else if (servers.isNotEmpty()) {
            val target = preferredKey?.let { serverRequester(it) } ?: focusRequester
            val ok = requestFocusNow(target, attempts = 20) ||
                    requestFocusRetry(target, attempts = 4, delayMs = 60)
            if (ok) resultFocusDone = true
        }
    }
    LaunchedEffect(selectedLang) {
        // Keep the provider strip at its start when switching languages.
        runCatching { serverListState.scrollToItem(0) }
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
                scrimColor = Palette.Deep.copy(alpha = 0.82f),
                modifier = Modifier.onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown &&
                        (event.key == Key.Back || event.key == Key.Escape)
                    ) {
                        onDismiss()
                        true
                    } else false
                },
                contentAlignment = Alignment.Center,
            ) { panelModifier ->
                Column(
                    panelModifier
                        .width(720.dp)
                        .clip(DialogShape)
                        .background(Palette.Card)
                        .border(1.dp, Palette.HairlineStrong, DialogShape)
                        .padding(28.dp),
                ) {
                    Text(
                        text = title,
                        color = Palette.Text,
                        style = MaterialTheme.typography.headlineSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(20.dp))
                    when {
                        loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                color = Palette.AccentHigh,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                text = t("stream.searching"),
                                color = Palette.Secondary,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }

                        error != null -> Column {
                            Text(
                                text = error,
                                color = Palette.Negative,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Spacer(Modifier.height(16.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                PrimaryButton(
                                    text = t("common.try_again"),
                                    onClick = onRetry,
                                    focusRequester = retryFocus,
                                )
                                SecondaryButton(t("common.cancel"), onClick = onDismiss)
                            }
                        }

                        else -> {
                            if (languages.size > 1) {
                                Text(
                                    text = t("detail.language_version"),
                                    color = Palette.Muted,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                Spacer(Modifier.height(8.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    languages.forEach { lang ->
                                        ChoiceChip(
                                            text = lang.label,
                                            selected = lang == selectedLang,
                                            onClick = { onSelectLang(lang) },
                                        )
                                    }
                                }
                                Spacer(Modifier.height(18.dp))
                            }
                            Text(
                                text = t("common.provider"),
                                color = Palette.Muted,
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Spacer(Modifier.height(8.dp))
                            LazyRow(
                                state = serverListState,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                items(
                                    serverRows,
                                    key = { it.first },
                                    contentType = { "server" },
                                ) { (serverKey, server) ->
                                    ChoiceChip(
                                        text = server.displayLabel,
                                        selected = preferredKey == serverKey,
                                        onClick = { onPick(server) },
                                        focusRequester = serverRequester(serverKey),
                                    )
                                }
                            }
                            Spacer(Modifier.height(14.dp))
                            Text(
                                text = t("detail.language_provider_and_subtitles_can_also_be_changed_in_the_playe"),
                                color = Palette.Muted,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
        }
    }
}
