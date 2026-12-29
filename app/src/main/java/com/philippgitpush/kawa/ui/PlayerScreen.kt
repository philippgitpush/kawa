package com.philippgitpush.kawa.ui

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.IntState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.philippgitpush.kawa.data.CaptchaBroker
import com.philippgitpush.kawa.data.CaptchaRequiredException
import com.philippgitpush.kawa.data.CaptchaSession
import com.philippgitpush.kawa.data.CaptchaState
import com.philippgitpush.kawa.data.ContentCache
import com.philippgitpush.kawa.data.EpisodeArt
import com.philippgitpush.kawa.data.EpisodeItem
import com.philippgitpush.kawa.data.ErrorReports
import com.philippgitpush.kawa.data.I18n
import com.philippgitpush.kawa.data.MediaKind
import com.philippgitpush.kawa.data.Net
import com.philippgitpush.kawa.data.ProgressEntry
import com.philippgitpush.kawa.data.ResolvedStream
import com.philippgitpush.kawa.data.SeasonRef
import com.philippgitpush.kawa.data.ServerCache
import com.philippgitpush.kawa.data.ServerRanking
import com.philippgitpush.kawa.data.SkipIntroPrefs
import com.philippgitpush.kawa.data.SkipSegment
import com.philippgitpush.kawa.data.SkipTimes
import com.philippgitpush.kawa.data.Source
import com.philippgitpush.kawa.data.Store
import com.philippgitpush.kawa.data.OnlineSubtitle
import com.philippgitpush.kawa.data.OnlineSubtitles
import com.philippgitpush.kawa.data.SubtitleLine
import com.philippgitpush.kawa.data.pickPreferredServer
import com.philippgitpush.kawa.data.progressKey
import com.philippgitpush.kawa.data.runCatchingSafe
import com.philippgitpush.kawa.data.t
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import kotlin.coroutines.resume

private sealed interface Phase {
    data object Resolving : Phase
    data object Ready : Phase
    data class Error(val message: String) : Phase
    data class Captcha(val session: CaptchaSession) : Phase
    data class NoStream(val message: String? = null) : Phase
}

private const val RESOLVE_TIMEOUT_MS = 12_000L
private const val PLAYBACK_READY_TIMEOUT_MS = 10_000L

private val PlayerControlsScrim = Brush.verticalGradient(
    0f to Palette.Deep.copy(alpha = 0.88f),
    0.16f to Palette.Deep.copy(alpha = 0.50f),
    0.32f to Color.Transparent,
    0.68f to Color.Transparent,
    1f to Palette.Deep.copy(alpha = 0.92f),
)
private val ScrubberShape = RoundedCornerShape(12.dp)

private val ActionPillShape = RoundedCornerShape(10.dp)
private val SettingsPanelShape = RoundedCornerShape(16.dp)
private val MenuRowShape = RoundedCornerShape(8.dp)
private val UpNextCardShape = RoundedCornerShape(14.dp)
private val UpNextCancelShape = RoundedCornerShape(12.dp)
private val SkipButtonShape = RoundedCornerShape(10.dp)
private val ButtonScaleSpec = tween<Float>(110)
private val UpNextScaleSpec = tween<Float>(120)

/** Playback time holder so 400 ms clock ticks only invalidate the scrubber, not the player screen. */
@Stable
private class PlaybackClock {
    var positionMs by mutableLongStateOf(0L)
    var durationMs by mutableLongStateOf(0L)
    var previewPositionMs by mutableLongStateOf(-1L)
}

/** Play/pause state kept out of PlayerScreen's composition scope so toggles only redraw controls. */
@Stable
private class PlaybackUiState {
    var isPlaying by mutableStateOf(false)
}

private data class MenuEntry(
    val id: String,
    val label: String,
    val header: Boolean = false,
    val selected: Boolean = false,
    val hint: String? = null,
    val onClick: (() -> Unit)? = null,
)

private data class PlayerAction(
    val label: String,
    val section: String,
    val icon: ImageVector,
)

private data class TrackChoice(
    val type: Int,
    val group: Tracks.Group,
    val index: Int,
    val label: String,
    val selected: Boolean,
)

/** An episode plus the season it belongs to, used for cross-season navigation. */
private data class EpisodeTarget(
    val episode: EpisodeItem,
    val seasonId: String,
    val seasonNumber: Int?,
)

private data class ScrubberRange(val from: Float, val to: Float)

private data class ScrubberSkipLine(
    val from: Float,
    val to: Float,
    val priority: Int,
    val highlight: Boolean,
)

private class ScrubberGeometry(
    val free: List<ScrubberRange>,
    val skipLines: List<ScrubberSkipLine>,
)

private fun skipPriority(type: String): Int = when (type) {
    "recap" -> 0
    "preview" -> 1
    "credits" -> 2
    "intro" -> 3
    else -> 0
}

/** Precomputes the static scrubber track/skip geometry; only the playhead fraction changes per tick. */
private fun buildScrubberGeometry(
    skipSegments: List<SkipSegment>,
    durationMs: Long,
    widthPx: Int,
    insetPx: Float,
    strokePx: Float,
    gapPx: Float,
): ScrubberGeometry {
    val span = (widthPx - insetPx * 2f).coerceAtLeast(1f)
    val marks = ArrayList<ScrubberSkipLine>(skipSegments.size)
    if (durationMs > 0L) {
        for (seg in skipSegments) {
            val endMs = (seg.endMs ?: durationMs).coerceIn(0L, durationMs)
            val startMs = seg.startMs.coerceIn(0L, durationMs)
            if (endMs > startMs) {
                marks.add(
                    ScrubberSkipLine(
                        from = startMs.toFloat() / durationMs,
                        to = endMs.toFloat() / durationMs,
                        priority = skipPriority(seg.type),
                        highlight = seg.type == "intro" || seg.type == "credits",
                    )
                )
            }
        }
    }
    if (marks.isEmpty()) {
        return ScrubberGeometry(
            free = listOf(ScrubberRange(0f, 1f)),
            skipLines = emptyList(),
        )
    }
    val skipLines = marks.sortedWith(compareBy<ScrubberSkipLine>({ it.priority }, { it.from }))
    if (widthPx <= 0) {
        // Before first layout the pixel gap is unknown; draw the full track and refine on size.
        return ScrubberGeometry(
            free = listOf(ScrubberRange(0f, 1f)),
            skipLines = skipLines,
        )
    }
    val halfGap = (strokePx + gapPx) / span
    val blocked = ArrayList<ScrubberRange>(marks.size)
    for (mark in marks.sortedBy { it.from }) {
        val from = (mark.from - halfGap).coerceAtLeast(0f)
        val to = (mark.to + halfGap).coerceAtMost(1f)
        if (blocked.isEmpty() || from > blocked[blocked.lastIndex].to) {
            blocked.add(ScrubberRange(from, to))
        } else {
            val last = blocked[blocked.lastIndex]
            if (to > last.to) blocked[blocked.lastIndex] = ScrubberRange(last.from, to)
        }
    }
    val free = ArrayList<ScrubberRange>(blocked.size + 1)
    var cursor = 0f
    for (range in blocked) {
        if (range.from > cursor) free.add(ScrubberRange(cursor, range.from))
        if (range.to > cursor) cursor = range.to
    }
    if (cursor < 1f) free.add(ScrubberRange(cursor, 1f))
    return ScrubberGeometry(free = free, skipLines = skipLines)
}


private fun collectTracks(tracks: Tracks?, type: Int): List<TrackChoice> {
    if (tracks == null) return emptyList()
    val out = ArrayList<TrackChoice>()
    for (group in tracks.groups) {
        if (group.type != type) continue
        val count = runCatching { group.length }.getOrDefault(0)
        for (i in 0 until count) {
            val fmt = runCatching { group.getTrackFormat(i) }.getOrNull() ?: continue
            val label = listOfNotNull(fmt.label, fmt.language, fmt.id)
                .firstOrNull { !it.isNullOrBlank() } ?: t("player.track_number", out.size + 1)
            val selected = runCatching { group.isTrackSelected(i) }.getOrDefault(false)
            out.add(TrackChoice(type, group, i, label, selected))
        }
    }
    return out
}

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    source: Source,
    route: Route.Player,
    onBack: () -> Unit,
    onBackToOverview: () -> Unit,
) {
    val context = LocalContext.current
    val portrait = isHandheldPortrait()
    SkipIntroPrefs.load()

    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    val renderers = remember { SubtitleRenderers(context.applicationContext) }
    val exo = remember {
        // Smaller rolling buffer than the 50 s default: less RAM/CPU churn on 2 GB TV boxes
        // while keeping the default startup/rebuffer thresholds for slow networks.
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(15_000, 30_000, 2_500, 5_000)
            .build()
        ExoPlayer.Builder(context.applicationContext, renderers)
            .setLoadControl(loadControl)
            .setHandleAudioBecomingNoisy(true)
            .build()
    }

    var phase by remember { mutableStateOf<Phase>(Phase.Resolving) }
    var activeCaptcha by remember { mutableStateOf<CaptchaSession?>(null) }
    var captchaSilentProbe by remember { mutableStateOf(false) }
    var lastCaptchaProbeAt by remember { mutableLongStateOf(0L) }
    var currentEpisode by remember { mutableStateOf(route.episode) }
    var currentSeasonId by remember { mutableStateOf(route.seasonId) }
    var currentSeasonNumber by remember { mutableStateOf(route.seasonNumber) }
    var currentServers by remember { mutableStateOf(route.servers) }
    var currentServer by remember { mutableStateOf(route.server) }
    var requestTick by remember { mutableStateOf(0) }
    var startAtMs by remember { mutableStateOf(route.startPositionMs) }

    val ui = remember { PlaybackUiState() }
    val clock = remember { PlaybackClock() }
    var trackState by remember { mutableStateOf<Tracks?>(null) }
    var textDisabled by remember { mutableStateOf(true) }
    val subtitleLanguages = remember { Store.subtitleLanguages }
    val subtitleKey = remember(route.media, currentSeasonId, currentEpisode) { Any() }
    var onlineTracks by remember(subtitleKey) { mutableStateOf(emptyList<OnlineSubtitle>()) }
    var onlineChoice by remember(subtitleKey) { mutableStateOf<OnlineSubtitle?>(null) }
    var captions by remember(subtitleKey) { mutableStateOf(emptyList<SubtitleLine>()) }
    var subtitleStatus by remember(subtitleKey) { mutableStateOf<String?>(null) }
    var subtitleDelay by remember(subtitleKey) { mutableIntStateOf(0) }
    LaunchedEffect(subtitleKey, subtitleDelay) { renderers.delaySeconds = subtitleDelay }
    LaunchedEffect(subtitleKey) {
        if (subtitleLanguages.isEmpty()) return@LaunchedEffect
        subtitleStatus = "player.sub_searching"
        try {
            onlineTracks =
                OnlineSubtitles.search(route.media, currentSeasonNumber, currentEpisode?.number, subtitleLanguages)
            subtitleStatus = null
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            subtitleStatus = "player.sub_error"
        }
    }
    LaunchedEffect(subtitleKey, onlineChoice) {
        val selected = onlineChoice ?: return@LaunchedEffect
        subtitleStatus = "common.loading"
        try {
            val lines = OnlineSubtitles.download(selected)
            if (onlineChoice != selected) return@LaunchedEffect
            check(lines.isNotEmpty())
            captions = lines
            subtitleStatus = null
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            if (onlineChoice == selected) {
                onlineChoice = null
                subtitleStatus = "player.sub_error"
            }
        }
    }

    var controlsVisible by remember { mutableStateOf(true) }
    val lastInteraction = remember { longArrayOf(System.currentTimeMillis()) }
    var controlsFocused by remember { mutableStateOf(false) }
    var scrubbing by remember { mutableStateOf(false) }
    var skipFocused by remember { mutableStateOf(false) }
    var skipDismissFocused by remember { mutableStateOf(false) }
    var rootHasFocus by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var ended by remember { mutableStateOf(false) }
    var nextLoading by remember { mutableStateOf(false) }
    var upNextTarget by remember { mutableStateOf<EpisodeTarget?>(null) }
    var prevEpisodeTarget by remember { mutableStateOf<EpisodeTarget?>(null) }
    var nextEpisodeTarget by remember { mutableStateOf<EpisodeTarget?>(null) }
    var upNextThumb by remember { mutableStateOf<String?>(null) }
    val upNextSeconds = remember { mutableIntStateOf(0) }
    var upNextVisible by remember { mutableStateOf(false) }
    var upNextPendingShow by remember { mutableStateOf(false) }
    var upNextCancelled by remember { mutableStateOf(false) }
    var upNextLookupDone by remember { mutableStateOf(false) }
    var upNextAutoStartAtMs by remember { mutableLongStateOf(Long.MAX_VALUE) }
    var skipSegments by remember { mutableStateOf<List<SkipSegment>>(emptyList()) }
    var activeSkipSegment by remember { mutableStateOf<SkipSegment?>(null) }
    var skipOverlayVisible by remember { mutableStateOf(false) }
    var skipDismissedId by remember { mutableStateOf<String?>(null) }
    var playbackError by remember { mutableStateOf<String?>(null) }
    var triedKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    var pendingEpisodeTarget by remember { mutableStateOf<EpisodeTarget?>(null) }

    val playerViewRef = remember { arrayOfNulls<PlayerView>(1) }
    var framePath by remember {
        mutableStateOf(
            Store.getProgress(
                progressKey(source.id, route.media.id, route.seasonNumber, route.episode?.number)
            )?.thumbnailPath
        )
    }
    val queuedThumbRequests = remember { HashSet<String>() }

    val rootFocus = remember { FocusRequester() }
    val playPauseFocus = remember { FocusRequester() }
    val scrubberFocus = remember { FocusRequester() }
    val menuFocus = remember { FocusRequester() }
    var menuSection by remember { mutableStateOf<String?>(null) }
    val upNextFocus = remember { FocusRequester() }
    val upNextCancelFocus = remember { FocusRequester() }
    val skipFocus = remember { FocusRequester() }
    val skipDismissFocus = remember { FocusRequester() }
    val prevEpisodeFocus = remember { FocusRequester() }
    val nextEpisodeFocus = remember { FocusRequester() }
    val actionFocuses = remember {
        mapOf(
            "host" to FocusRequester(),
            "lang" to FocusRequester(),
            "audio" to FocusRequester(),
            "sub" to FocusRequester(),
        )
    }

    fun clearOverlays(resetSkipDismissed: Boolean = false) {
        menuOpen = false
        menuSection = null
        upNextVisible = false
        upNextPendingShow = false
        upNextTarget = null
        upNextThumb = null
        upNextSeconds.intValue = 0
        upNextCancelled = false
        upNextLookupDone = false
        upNextAutoStartAtMs = Long.MAX_VALUE
        skipOverlayVisible = false
        activeSkipSegment = null
        skipFocused = false
        skipDismissFocused = false
        if (resetSkipDismissed) skipDismissedId = null
    }

    fun focusRootClean() {
        if (phase is Phase.Ready && (menuOpen || upNextVisible || skipOverlayVisible)) return
        if (phase is Phase.Ready) {
            controlsVisible = false
            controlsFocused = false
        }
        scope.launch { requestFocusNow(rootFocus, attempts = 20) }
    }

    fun hideControls() {
        controlsVisible = false
        controlsFocused = false
        focusRootClean()
    }

    fun openControlsAndFocus(target: FocusRequester) {
        lastInteraction[0] = System.currentTimeMillis()
        controlsVisible = true
        controlsFocused = false
        scope.launch {
            withFrameNanos { }
            requestFocusNow(target, attempts = 30)
        }
    }

    fun restoreFocusAfterOverlay(force: Boolean = true) {
        if (menuOpen) return
        scope.launch {
            if (menuOpen) return@launch
            if (skipOverlayVisible && activeSkipSegment != null) {
                requestFocusNow(skipFocus, attempts = 30)
                return@launch
            }
            if (upNextVisible) {
                requestFocusNow(upNextFocus, attempts = 30)
                return@launch
            }
            if (phase is Phase.Ready && controlsVisible) {
                if (force || !controlsFocused) requestFocusNow(playPauseFocus, attempts = 30)
            } else if (phase is Phase.Ready) {
                requestFocusNow(rootFocus, attempts = 20)
            }
        }
    }

    fun closeMenu(restoreFocus: Boolean = true) {
        val opener = menuSection
        menuOpen = false
        menuSection = null
        controlsVisible = true
        lastInteraction[0] = System.currentTimeMillis()
        if (!restoreFocus) return
        val requester = opener?.let { actionFocuses[it] }
        scope.launch {
            val ok = requester != null && requestFocusNow(requester, attempts = 40)
            if (!ok && !menuOpen && controlsVisible && phase is Phase.Ready) {
                if (!requestFocusNow(playPauseFocus, attempts = 20)) focusRootClean()
            }
        }
    }

    fun currentProgressKey(): String =
        progressKey(source.id, route.media.id, currentSeasonNumber, currentEpisode?.number)

    // During resolution ExoPlayer can still hold the previous episode, even after stop().
    fun playbackId(): String = "${currentProgressKey()}|${currentEpisode?.id.orEmpty()}"

    fun currentPlaybackPosition(): Long? = runCatching {
        if (exo.currentMediaItem?.mediaId == playbackId()) exo.currentPosition.coerceAtLeast(0L) else null
    }.getOrNull()

    suspend fun loadEpisodesFor(seasonId: String): List<EpisodeItem> {
        val key = route.media.sourceId + "|" + seasonId
        UiCache.episodes[key]?.let { return it }
        val persisted = withContext(Dispatchers.IO) {
            ContentCache.loadEpisodes(route.media.sourceId, seasonId)
        }
        if (persisted != null && persisted.isNotEmpty()) {
            UiCache.episodes[key] = persisted
            return persisted
        }
        val fetched = runCatchingSafe { source.episodes(seasonId) }.getOrNull().orEmpty()
        if (fetched.isNotEmpty()) {
            UiCache.episodes[key] = fetched
            withContext(Dispatchers.IO) {
                ContentCache.saveEpisodes(route.media.sourceId, seasonId, fetched)
            }
        }
        return fetched
    }

    fun queueUpNext(target: EpisodeTarget?) {
        if (route.media.kind == MediaKind.MOVIE || currentEpisode == null) return
        val next = target ?: return
        val key = progressKey(source.id, route.media.id, next.seasonNumber, next.episode.number)
        val existing = Store.getProgress(key)
        if (existing != null && (existing.watched || existing.positionMs > 0L || existing.durationMs > 0L)) return
        val file = Store.frameFile(Store.activeProfileId, key)
        if (!file.exists() || file.length() <= 0L) {
            val previous = framePath ?: Store.getProgress(currentProgressKey())?.thumbnailPath
            val sourceFile = previous?.let { File(it) }?.takeIf { it.exists() && it.length() > 0L }
            if (sourceFile != null) runCatching {
                file.parentFile?.mkdirs()
                sourceFile.copyTo(file, overwrite = true)
            }
        }
        val entry = ProgressEntry(
            key = key,
            sourceId = source.id,
            mediaId = route.media.id,
            kind = route.media.kind,
            title = route.media.title,
            episodeTitle = next.episode.title,
            poster = route.media.poster,
            banner = route.media.banner,
            thumbnailPath = file.takeIf { it.exists() && it.length() > 0L }?.absolutePath,
            season = next.seasonNumber,
            episode = next.episode.number,
            episodeId = next.episode.id,
            positionMs = 0L,
            durationMs = 0L,
            updatedAt = System.currentTimeMillis(),
        )
        Store.saveUpNext(entry)
        if (!queuedThumbRequests.add(key)) return
        val seasonNumber = next.seasonNumber ?: 1
        val artKey = route.media.sourceId + "|" + route.media.id + "|" + next.seasonId + "|" + seasonNumber
        scope.launch {
            val cached = UiCache.episodeThumbs[artKey]
                ?: withContext(Dispatchers.IO) { Store.loadEpisodeArt(artKey) }
            val thumbs = if (cached != null) {
                UiCache.episodeThumbs[artKey] = cached
                cached
            } else {
                val episodes = runCatchingSafe { loadEpisodesFor(next.seasonId) }.getOrNull().orEmpty()
                val fetched = runCatchingSafe {
                    EpisodeArt.forSeason(
                        sourceId = route.media.sourceId,
                        title = route.media.title,
                        seasonNumber = seasonNumber,
                        episodes = episodes.ifEmpty { listOf(next.episode) },
                    )
                }.getOrNull().orEmpty()
                if (fetched.isNotEmpty()) {
                    Store.saveEpisodeArt(artKey, fetched)
                    UiCache.episodeThumbs[artKey] = fetched
                }
                fetched
            }
            val url = thumbs[next.episode.number] ?: return@launch
            val saved = downloadThumbnail(url, file) ?: return@launch
            Store.saveUpNext(entry.copy(thumbnailPath = saved))
        }
    }

    fun saveProgressNow(frameOverride: String? = null) {
        if (phase !is Phase.Ready) return
        val pos = currentPlaybackPosition() ?: return
        val durRaw = runCatching { exo.duration }.getOrDefault(0L)
        val dur = if (durRaw == C.TIME_UNSET) 0L else durRaw
        if (pos <= 1000) return
        val ep = currentEpisode
        val key = currentProgressKey()
        val entry = ProgressEntry(
            key = key,
            sourceId = source.id,
            mediaId = route.media.id,
            kind = route.media.kind,
            title = route.media.title,
            episodeTitle = ep?.title,
            poster = route.media.poster,
            banner = route.media.banner,
            thumbnailPath = frameOverride ?: framePath ?: Store.getProgress(key)?.thumbnailPath,
            season = currentSeasonNumber,
            episode = ep?.number,
            episodeId = ep?.id ?: route.media.id,
            positionMs = pos,
            durationMs = dur,
            updatedAt = System.currentTimeMillis(),
        )
        val finished = dur > 0L && pos > 0L && dur - pos <= Store.WATCHED_REMAINING_MS
        if (finished) queueUpNext(nextEpisodeTarget ?: upNextTarget)
        Store.saveProgress(entry)
    }

    fun cancelCaptcha(session: CaptchaSession) {
        CaptchaBroker.markFailed(session.id, t("status.cancelled"))
        activeCaptcha = null
        clearOverlays(resetSkipDismissed = true)
        saveProgressNow()
        onBack()
    }

    var resumeOnStart by remember(exo) { mutableStateOf(false) }
    val positionRevision = remember(exo) { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
        resumeOnStart = exo.playWhenReady && exo.playbackState != Player.STATE_ENDED
        exo.pause()
        runCatching { saveProgressNow() }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_START) {
        if (resumeOnStart) {
            resumeOnStart = false
            if (playbackError == null && exo.playbackState != Player.STATE_ENDED) exo.play()
        }
    }

    fun seekBy(deltaMs: Long) {
        if (phase !is Phase.Ready) return
        val dur = runCatching { exo.duration }.getOrDefault(0L).let { if (it == C.TIME_UNSET) 0L else it }
        val target = (exo.currentPosition + deltaMs).coerceAtLeast(0L)
        val clamped = if (dur > 0) target.coerceAtMost(dur) else target
        exo.seekTo(clamped)
        clock.positionMs = clamped
        controlsVisible = true
    }

    fun seekTo(targetMs: Long) {
        if (phase !is Phase.Ready) return
        val dur = runCatching { exo.duration }.getOrDefault(0L).let { if (it == C.TIME_UNSET) 0L else it }
        val clamped = if (dur > 0) targetMs.coerceIn(0L, dur) else targetMs.coerceAtLeast(0L)
        exo.seekTo(clamped)
        clock.positionMs = clamped
        controlsVisible = true
        lastInteraction[0] = System.currentTimeMillis()
    }

    fun togglePlay() {
        if (phase !is Phase.Ready) return
        if (exo.isPlaying) exo.pause() else {
            if (ended) {
                ended = false
                upNextCancelled = false
                upNextLookupDone = false
                upNextVisible = false
                upNextTarget = null
                upNextThumb = null
                upNextSeconds.intValue = 0
                upNextAutoStartAtMs = Long.MAX_VALUE
                skipDismissedId = null
                activeSkipSegment = null
                skipOverlayVisible = false
                exo.seekTo(0L)
            }
            exo.play()
        }
        controlsVisible = true
    }

    suspend fun loadSeasons(): List<SeasonRef> {
        route.details?.takeIf { it.seasons.isNotEmpty() }?.let { return it.seasons }
        val key = route.media.sourceId + "|" + route.media.id
        UiCache.details[key]?.takeIf { it.seasons.isNotEmpty() }?.let { return it.seasons }
        val persisted = withContext(Dispatchers.IO) {
            ContentCache.loadDetails(route.media.sourceId, route.media.id)
        }
        if (persisted != null && persisted.seasons.isNotEmpty()) {
            UiCache.details[key] = persisted
            return persisted.seasons
        }
        val fetched = runCatchingSafe { source.details(route.media) }.getOrNull() ?: return emptyList()
        UiCache.details[key] = fetched
        withContext(Dispatchers.IO) {
            ContentCache.saveDetails(route.media.sourceId, route.media.id, fetched)
        }
        return fetched.seasons
    }

    /** Resolves the previous (-1) or next (+1) episode, crossing seasons at the boundaries. */
    suspend fun resolveEpisodeTarget(direction: Int): EpisodeTarget? {
        val ep = currentEpisode ?: return null
        if (route.media.kind == MediaKind.MOVIE) return null
        val seasons = loadSeasons()
        val curSid = currentSeasonId
            ?: seasons.firstOrNull { it.number == currentSeasonNumber }?.id
            ?: return null
        val currentSeason = seasons.firstOrNull { it.id == curSid }
        val curSeasonNumber = currentSeasonNumber ?: currentSeason?.number
        if (direction > 0 && (curSeasonNumber == 0 || source.isExtrasSeason(curSid, currentSeason?.label))) {
            return null
        }
        val curEpisodes = loadEpisodesFor(curSid)
        val currentIdx = curEpisodes.indexOfFirst { it.id == ep.id }.let { idx ->
            if (idx >= 0) idx else curEpisodes.indexOfFirst { it.number == ep.number }
        }
        if (currentIdx >= 0) {
            val adjacent = currentIdx + direction
            if (adjacent in curEpisodes.indices) {
                return EpisodeTarget(curEpisodes[adjacent], curSid, curSeasonNumber)
            }
        } else if (curEpisodes.isNotEmpty()) {
            val candidate = if (direction > 0) {
                curEpisodes.firstOrNull { it.number > ep.number }
            } else {
                curEpisodes.lastOrNull { it.number < ep.number }
            }
            if (candidate != null) return EpisodeTarget(candidate, curSid, curSeasonNumber)
        }
        val seasonIdx = seasons.indexOfFirst { it.id == curSid }.let { idx ->
            if (idx >= 0) idx else seasons.indexOfFirst { it.number == curSeasonNumber }
        }
        if (seasonIdx < 0) return null
        var i = seasonIdx + direction
        while (i in seasons.indices) {
            val season = seasons[i]
            if (season.number != 0 && !source.isExtrasSeason(season.id, season.label)) {
                val eps = loadEpisodesFor(season.id)
                if (eps.isNotEmpty()) {
                    val target = if (direction > 0) eps.first() else eps.last()
                    return EpisodeTarget(target, season.id, season.number)
                }
            }
            i += direction
        }
        return null
    }

    fun startPlayback(stream: ResolvedStream, atMs: Long): Boolean {
        return runCatching {
            val headers = stream.headers.toMutableMap()
            if (!headers.containsKey("User-Agent")) headers["User-Agent"] = Net.UA
            val dsf = OkHttpDataSource.Factory(Net.hostClient)
                .setDefaultRequestProperties(headers)
            val builder = MediaItem.Builder().setMediaId(playbackId()).setUri(stream.url)
            if (stream.isHls) builder.setMimeType("application/x-mpegURL")
            if (stream.subtitles.isNotEmpty()) {
                val subs = stream.subtitles.map { sub ->
                    val mime = when {
                        sub.url.contains(".vtt", true) -> "text/vtt"
                        sub.url.contains(".srt", true) -> "application/x-subrip"
                        else -> "text/vtt"
                    }
                    MediaItem.SubtitleConfiguration.Builder(Uri.parse(sub.url))
                        .setMimeType(mime)
                        .setLanguage(sub.language ?: "de")
                        .setLabel(sub.label)
                        .build()
                }
                builder.setSubtitleConfigurations(subs)
            }
            val item = builder.build()
            val mediaSource = if (stream.isHls) {
                HlsMediaSource.Factory(dsf)
                    .setAllowChunklessPreparation(true)
                    .createMediaSource(item)
            } else {
                ProgressiveMediaSource.Factory(dsf).createMediaSource(item)
            }
            // Reused decoders can retain the previous stream's output dimensions.
            if (exo.playbackState != Player.STATE_IDLE) exo.stop()
            exo.setMediaSource(mediaSource, atMs.coerceAtLeast(0L))
            textDisabled = true
            exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .build()
            exo.prepare()
            resumeOnStart = !lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            exo.playWhenReady = !resumeOnStart
            true
        }.getOrElse {
            android.util.Log.i("KawaPlay", "startPlayback failed: ${it.message}")
            false
        }
    }

    fun switchServer(server: com.philippgitpush.kawa.data.StreamServer, markPreviousTried: Boolean = false) {
        if (server == currentServer) {
            closeMenu()
            return
        }
        saveProgressNow()
        val previous = currentServer
        Store.lastProvider = server.provider.substringBefore(" (").trim()
        Store.lastLanguageKind = server.languageKind
        Store.lastLanguageLabel = server.languageLabel
        currentPlaybackPosition()?.let { startAtMs = it }
        clearOverlays(resetSkipDismissed = true)
        pendingEpisodeTarget = null
        controlsVisible = false
        controlsFocused = false
        ended = false
        playbackError = null
        activeCaptcha?.let { CaptchaBroker.markFailed(it.id, t("status.cancelled")) }
        activeCaptcha = null
        triedKeys = if (markPreviousTried) setOf(server.playUrl, previous.playUrl) else setOf(server.playUrl)
        lastInteraction[0] = System.currentTimeMillis()
        phase = Phase.Resolving
        currentServer = server
        requestTick++
        focusRootClean()
    }

    /** Tries the next untried stream (same language first); shows the no-stream screen when exhausted. */
    fun failCurrentServer(reason: String) {
        if (phase is Phase.Ready) runCatching { saveProgressNow() }
        clearOverlays(resetSkipDismissed = true)
        pendingEpisodeTarget = null
        controlsVisible = false
        controlsFocused = false
        val failed = currentServer
        val newTried = triedKeys + failed.playUrl
        triedKeys = newTried
        val preferredLang = failed.languageLabel
        var next: com.philippgitpush.kawa.data.StreamServer? = null
        for (candidate in currentServers) {
            if (candidate.playUrl in newTried) continue
            if (next == null) {
                next = candidate
            } else if (candidate.languageLabel == preferredLang && next.languageLabel != preferredLang) {
                next = candidate
            }
        }
        val pos = currentPlaybackPosition()
        if (pos != null && pos > 1500L) startAtMs = pos
        runCatching { exo.stop() }
        playbackError = null
        activeCaptcha?.let { CaptchaBroker.markFailed(it.id, reason) }
        activeCaptcha = null
        ended = false
        if (next == null) {
            android.util.Log.i("KawaPlay", "all streams failed: $reason")
            phase = Phase.NoStream(reason)
        } else {
            android.util.Log.i("KawaPlay", "fallback ($reason) -> ${next.provider} ${next.languageLabel}")
            currentServer = next
            phase = Phase.Resolving
            requestTick++
        }
    }

    fun selectText(choice: TrackChoice?) {
        val builder = exo.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_TEXT)
        if (choice == null) {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            textDisabled = true
        } else {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            builder.addOverride(TrackSelectionOverride(choice.group.mediaTrackGroup, choice.index))
            textDisabled = false
        }
        exo.trackSelectionParameters = builder.build()
    }

    fun selectAudio(choice: TrackChoice) {
        val params = exo.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
            .addOverride(TrackSelectionOverride(choice.group.mediaTrackGroup, choice.index))
            .build()
        exo.trackSelectionParameters = params
    }

    fun startEpisode(target: EpisodeTarget) {
        if (nextLoading) return
        nextLoading = true
        clearOverlays(resetSkipDismissed = true)
        pendingEpisodeTarget = null
        skipSegments = emptyList()
        controlsVisible = false
        controlsFocused = false
        scope.launch {
            runCatchingSafe {
                val next = target.episode
                val servers = ServerCache.servers(source, route.media, next.id)
                if (servers.isNotEmpty()) {
                    val server = pickPreferredServer(servers)
                    startAtMs = 0L
                    framePath = null
                    playbackError = null
                    activeCaptcha = null
                    triedKeys = setOf(server.playUrl)
                    currentEpisode = next
                    currentSeasonId = target.seasonId
                    currentSeasonNumber = target.seasonNumber
                    currentServers = servers
                    currentServer = server
                    phase = Phase.Resolving
                    ended = false
                    requestTick++
                    focusRootClean()
                } else {
                    pendingEpisodeTarget = target
                    ended = false
                    phase = Phase.NoStream(
                        t("player.no_stream_is_available_for_the_next_episode")
                    )
                }
            }.onFailure {
                pendingEpisodeTarget = target
                phase = Phase.NoStream(
                    t("player.the_next_episode_could_not_be_loaded")
                )
            }
            nextLoading = false
        }
    }

    suspend fun prepareUpNext(autoStartAtMs: Long) {
        if (currentEpisode == null || currentSeasonId == null) return
        runCatchingSafe {
            val target = resolveEpisodeTarget(1) ?: return@runCatchingSafe
            if (upNextCancelled || upNextTarget != null) return@runCatchingSafe
            val next = target.episode
            val sid = target.seasonId
            val seasonNumber = target.seasonNumber ?: 1
            val eps = loadEpisodesFor(sid)
            val artKey = route.media.sourceId + "|" + route.media.id + "|" + sid + "|" + seasonNumber
            val thumbs = UiCache.episodeThumbs[artKey]
                ?: withContext(Dispatchers.IO) { Store.loadEpisodeArt(artKey) }
            if (thumbs != null) UiCache.episodeThumbs[artKey] = thumbs
            val pos = runCatching { exo.currentPosition }.getOrDefault(0L)
            upNextTarget = target
            upNextThumb = thumbs?.get(next.number)
            upNextAutoStartAtMs = autoStartAtMs
            upNextSeconds.intValue = (((autoStartAtMs - pos) + 999L) / 1000L).toInt().coerceAtLeast(1)
            if (skipOverlayVisible) {
                skipOverlayVisible = false
                activeSkipSegment = null
                skipFocused = false
                skipDismissFocused = false
            }
            if (!menuOpen && !controlsVisible && !nextLoading) {
                upNextPendingShow = false
                upNextVisible = true
            } else {
                upNextVisible = false
                upNextPendingShow = true
            }
            if (upNextThumb == null) {
                scope.launch {
                    val fetched = runCatchingSafe {
                        EpisodeArt.forSeason(
                            sourceId = route.media.sourceId,
                            title = route.media.title,
                            seasonNumber = seasonNumber,
                            episodes = eps.ifEmpty { listOf(next) },
                        )
                    }.getOrNull()
                    if (!fetched.isNullOrEmpty()) {
                        Store.saveEpisodeArt(artKey, fetched)
                        UiCache.episodeThumbs[artKey] = fetched
                        val thumb = fetched[next.number]
                        if (thumb != null && (upNextVisible || upNextPendingShow) && !upNextCancelled && upNextTarget?.episode?.id == next.id) {
                            upNextThumb = thumb
                        }
                    }
                }
            }
        }
    }

    suspend fun handleEnded() {
        val ep = currentEpisode
        val sid = currentSeasonId
        if (route.media.kind == MediaKind.MOVIE || ep == null || sid == null) {
            ended = true
            return
        }
        val prepared = upNextTarget
        queueUpNext(prepared ?: nextEpisodeTarget)
        if (upNextCancelled) {
            ended = true
            return
        }
        if (prepared != null) {
            startEpisode(prepared)
            return
        }
        nextLoading = true
        val next = runCatchingSafe { resolveEpisodeTarget(1) }.getOrNull()
        nextLoading = false
        if (next != null) {
            queueUpNext(next)
            startEpisode(next)
        } else {
            ended = true
        }
    }

    fun dismissUpNext() {
        upNextVisible = false
        upNextPendingShow = false
        upNextTarget = null
        upNextThumb = null
        upNextSeconds.intValue = 0
        upNextAutoStartAtMs = Long.MAX_VALUE
        upNextCancelled = true
        if (ended) {
            focusRootClean()
        } else {
            restoreFocusAfterOverlay(force = true)
        }
    }

    fun dismissSkip() {
        skipDismissedId = activeSkipSegment?.id
        skipOverlayVisible = false
        activeSkipSegment = null
        skipFocused = false
        skipDismissFocused = false
        restoreFocusAfterOverlay(force = true)
    }

    fun skipSegment(seg: SkipSegment) {
        val durRaw = runCatching { exo.duration }.getOrDefault(0L)
        val dur = if (durRaw == C.TIME_UNSET) 0L else durRaw
        val end = seg.endMs ?: if (dur > 0L) dur - 500L else null
        if (end != null) {
            val maxTarget = if (dur > 500L) dur - 250L else dur.coerceAtLeast(0L)
            val target = end.coerceIn(0L, maxTarget)
            runCatching { exo.seekTo(target) }
            clock.positionMs = target
        }
        skipDismissedId = seg.id
        skipOverlayVisible = false
        activeSkipSegment = null
        skipFocused = false
        skipDismissFocused = false
        controlsVisible = false
        controlsFocused = false
        focusRootClean()
    }

    // ------------------------------------------------------------ listeners

    DisposableEffect(exo) {
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) {
                if (events.contains(Player.EVENT_POSITION_DISCONTINUITY) ||
                    events.contains(Player.EVENT_TIMELINE_CHANGED) ||
                    events.contains(Player.EVENT_PLAYBACK_STATE_CHANGED)
                ) positionRevision.intValue++
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                if (ui.isPlaying != playing) ui.isPlaying = playing
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) {
                    ended = true
                    controlsVisible = false
                    runCatching { saveProgressNow() }
                    scope.launch { handleEnded() }
                }
            }

            override fun onTracksChanged(tracks: Tracks) {
                if (trackState !== tracks) trackState = tracks
            }

            override fun onPlayerError(error: PlaybackException) {
                val msg = error.message ?: t("player.playback_error")
                android.util.Log.i("KawaPlay", "player error: $msg")
                ErrorReports.report(
                    "playback",
                    msg,
                    error,
                    mapOf(
                        "source" to route.media.sourceId,
                        "provider" to currentServer.provider,
                        "code" to error.errorCodeName,
                    ),
                )
                playbackError = msg
            }
        }
        exo.addListener(listener)
        onDispose {
            runCatching { saveProgressNow() }
            runCatching { exo.removeListener(listener) }
            runCatching { exo.release() }
        }
    }

    // Falls back automatically when playback errors after the stream was ready.
    LaunchedEffect(playbackError, phase) {
        val err = playbackError ?: return@LaunchedEffect
        if (phase is Phase.Ready) {
            playbackError = null
            failCurrentServer(t("player.playback_error_detail", err))
        }
    }

    LaunchedEffect(currentServer, currentEpisode, requestTick) {
        val retryingCaptcha = phase is Phase.Captcha
        val silentProbe = retryingCaptcha && captchaSilentProbe
        captchaSilentProbe = false
        if (!retryingCaptcha) {
            resumeOnStart = false
            runCatching { exo.pause() }
            phase = Phase.Resolving
        }
        playbackError = null
        android.util.Log.i(
            "KawaPlay",
            "resolve provider=${currentServer.provider} lang=${currentServer.languageLabel} retryCaptcha=$retryingCaptcha"
        )
        try {
            val stream = kotlinx.coroutines.withTimeoutOrNull(RESOLVE_TIMEOUT_MS) {
                withContext(Dispatchers.IO) {
                    source.resolveServer(route.media, currentServer)
                }
            }
            if (stream == null) {
                android.util.Log.i("KawaPlay", "resolve timeout for ${currentServer.provider}")
                val cap = activeCaptcha
                if (retryingCaptcha && cap != null) {
                    if (!silentProbe) CaptchaBroker.markFailed(cap.id, t("common.timeout"))
                    runCatching { exo.pause() }
                    phase = Phase.Captcha(cap)
                } else {
                    failCurrentServer(t("common.timeout"))
                }
                return@LaunchedEffect
            }
            android.util.Log.i("KawaPlay", "resolved hls=${stream.isHls} subs=${stream.subtitles.size}")
            val cap = activeCaptcha
            val hadCaptcha = cap != null
            if (cap != null) {
                CaptchaBroker.markSuccess(cap.id)
                activeCaptcha = null
            }
            ended = false
            triedKeys = triedKeys + currentServer.playUrl
            if (!startPlayback(stream, startAtMs)) {
                failCurrentServer(t("common.playback_start_failed"))
                return@LaunchedEffect
            }
            startAtMs = 0L
            val ready = kotlinx.coroutines.withTimeoutOrNull(PLAYBACK_READY_TIMEOUT_MS) {
                var ok = false
                while (true) {
                    if (playbackError != null) break
                    val st = runCatching { exo.playbackState }.getOrDefault(Player.STATE_IDLE)
                    if (st == Player.STATE_READY || st == Player.STATE_ENDED) {
                        ok = true
                        break
                    }
                    delay(120L)
                }
                ok
            } ?: false
            if (ready) {
                if (hadCaptcha) ServerRanking.markCaptcha(currentServer)
                else ServerRanking.markPlayable(currentServer)
                phase = Phase.Ready
            } else {
                android.util.Log.i(
                    "KawaPlay",
                    "playback not ready for ${currentServer.provider}: ${playbackError ?: "timeout"}"
                )
                ErrorReports.report(
                    "playback_not_ready",
                    playbackError ?: "timeout",
                    extra = mapOf("source" to route.media.sourceId, "provider" to currentServer.provider),
                )
                playbackError = null
                failCurrentServer(t("stream.did_not_load"))
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: CaptchaRequiredException) {
            ServerRanking.markCaptcha(currentServer)
            runCatching { exo.pause() }
            val existing = activeCaptcha
            if (existing != null && existing.state.value !is CaptchaState.Pending && !silentProbe) {
                CaptchaBroker.markFailed(
                    existing.id,
                    t("captcha.verification_not_completed")
                )
                phase = Phase.Captcha(existing)
            } else {
                val session = existing ?: CaptchaBroker.create(e).also { activeCaptcha = it }
                phase = Phase.Captcha(session)
            }
        } catch (e: Exception) {
            android.util.Log.i("KawaPlay", "resolve error: ${e.javaClass.simpleName}: ${e.message}")
            ErrorReports.report(
                "resolve",
                "${e.javaClass.simpleName}: ${e.message}",
                e,
                mapOf("source" to route.media.sourceId, "provider" to currentServer.provider),
            )
            val msg = e.message ?: t("common.stream_load_failed")
            val cap = activeCaptcha
            if (cap != null) {
                if (!silentProbe) CaptchaBroker.markFailed(cap.id, msg)
                runCatching { exo.pause() }
                phase = Phase.Captcha(cap)
            } else {
                failCurrentServer(msg)
            }
        }
    }

    val captchaSession = (phase as? Phase.Captcha)?.session
    LaunchedEffect(captchaSession?.id) {
        val session = captchaSession ?: return@LaunchedEffect
        lastCaptchaProbeAt = 0L
        launch {
            session.state.collect { st ->
                if (st is CaptchaState.Solving) {
                    // Let CaptchaScreen flush the WebView cookies before the retry starts.
                    delay(450)
                    captchaSilentProbe = false
                    requestTick++
                }
            }
        }
        launch {
            // Silent probes: when rendering the WebView was already enough, start playback
            // without waiting for the user to press "Verifizierung abgeschlossen".
            session.probeTick.collect { tick ->
                if (tick <= 0) return@collect
                delay(180)
                if (phase !is Phase.Captcha || session.state.value !is CaptchaState.Pending) {
                    return@collect
                }
                val now = System.currentTimeMillis()
                val mediaReady = com.philippgitpush.kawa.data.WebBridge.resolve(session.targetUrl) != null
                if (!mediaReady && now - lastCaptchaProbeAt < 1400L) return@collect
                lastCaptchaProbeAt = now
                captchaSilentProbe = true
                requestTick++
            }
        }
    }

    // Only poll the player clock while the scrubber is actually on screen and the app is resumed.
    LaunchedEffect(phase, controlsVisible, menuOpen, lifecycleOwner, ui.isPlaying, positionRevision.intValue) {
        if (phase !is Phase.Ready || !controlsVisible || menuOpen) return@LaunchedEffect
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                val pos = exo.currentPosition.coerceAtLeast(0L)
                if (clock.positionMs != pos) clock.positionMs = pos
                val d = exo.duration
                if (d > 0 && d != C.TIME_UNSET && clock.durationMs != d) clock.durationMs = d
                if (!exo.isPlaying) break
                delay(400)
            }
        }
    }

    LaunchedEffect(phase, lifecycleOwner) {
        if (phase !is Phase.Ready && phase !is Phase.Captcha) return@LaunchedEffect
        while (true) {
            delay(3000)
            if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                saveProgressNow()
            }
        }
    }

    // Grabs a still from the live video every ~12s so continue-watching shows a 16:9 preview.
    LaunchedEffect(lifecycleOwner) {
        var first = true
        while (true) {
            delay(if (first) 7_000 else 20_000)
            first = false
            if (!lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) continue
            if (phase !is Phase.Ready || ended) continue
            val playing = runCatching { exo.isPlaying }.getOrDefault(false)
            val hasVideo = runCatching { exo.videoSize.width > 0 && exo.videoSize.height > 0 }.getOrDefault(false)
            if (!playing || !hasVideo) continue
            val id = playbackId()
            if (exo.currentMediaItem?.mediaId != id) continue
            val key = currentProgressKey()
            val file = Store.frameFile(Store.activeProfileId, key)
            val saved = captureVideoFrame(playerViewRef[0], file)
            if (saved != null && playbackId() == id && exo.currentMediaItem?.mediaId == id) {
                framePath = saved
                saveProgressNow(saved)
            }
        }
    }

    // Hide the controls after a period without any remote input. Focusing a control does not
    // count as activity by itself: on TV focus always sits on a control while controls are open.
    LaunchedEffect(controlsVisible, menuOpen, phase, scrubbing) {
        if (!controlsVisible || menuOpen || phase !is Phase.Ready || scrubbing) return@LaunchedEffect
        while (true) {
            if (!ui.isPlaying) {
                delay(250)
                continue
            }
            val remaining = 4500L - (System.currentTimeMillis() - lastInteraction[0])
            if (remaining <= 0L) {
                controlsVisible = false
                controlsFocused = false
                if (!upNextVisible && !skipOverlayVisible && !ended) {
                    scope.launch { requestFocusNow(rootFocus, attempts = 20) }
                }
                break
            }
            delay(minOf(remaining, 250L))
        }
    }

    LaunchedEffect(controlsVisible, menuOpen, upNextVisible, nextLoading) {
        if (!controlsVisible || menuOpen || upNextVisible || nextLoading) controlsFocused = false
    }

    LaunchedEffect(phase) {
        if (phase is Phase.Ready) {
            controlsVisible = true
            controlsFocused = false
            lastInteraction[0] = System.currentTimeMillis()
            val ok = requestFocusNow(playPauseFocus, attempts = 40)
            if (!ok && phase is Phase.Ready && controlsVisible && !menuOpen && !upNextVisible && !skipOverlayVisible) {
                controlsVisible = false
                focusRootClean()
            }
        } else {
            clearOverlays()
            controlsVisible = false
            controlsFocused = false
            skipFocused = false
            skipDismissFocused = false
        }
    }

    LaunchedEffect(menuOpen) {
        if (menuOpen) {
            controlsVisible = true
            lastInteraction[0] = System.currentTimeMillis()
        }
    }

    LaunchedEffect(ended, upNextVisible, nextLoading) {
        if (ended && !upNextVisible && !nextLoading && phase is Phase.Ready) {
            if (!controlsVisible) requestFocusNow(rootFocus, attempts = 20)
        }
    }

    LaunchedEffect(
        upNextPendingShow,
        upNextVisible,
        upNextTarget?.episode?.id,
        menuOpen,
        controlsVisible,
        controlsFocused,
        skipOverlayVisible,
        nextLoading,
        phase,
    ) {
        if (phase !is Phase.Ready) return@LaunchedEffect
        if (upNextPendingShow && upNextTarget != null && !menuOpen && !controlsVisible && !nextLoading) {
            upNextPendingShow = false
            if (skipOverlayVisible) {
                skipOverlayVisible = false
                activeSkipSegment = null
                skipFocused = false
                skipDismissFocused = false
            }
            upNextVisible = true
        }
        if (upNextVisible && upNextTarget != null && !menuOpen && !skipOverlayVisible && !nextLoading && !controlsVisible) {
            requestFocusNow(upNextFocus, attempts = 40)
        }
    }

    LaunchedEffect(
        skipOverlayVisible,
        activeSkipSegment?.id,
        controlsFocused,
        controlsVisible,
        menuOpen,
        upNextVisible,
        phase,
    ) {
        val seg = activeSkipSegment
        if (phase !is Phase.Ready || !skipOverlayVisible || seg == null || menuOpen || upNextVisible || controlsFocused || controlsVisible) {
            return@LaunchedEffect
        }
        requestFocusNow(skipFocus, attempts = 40)
    }

    // Load community skip markers for the current episode (also drawn on the seek bar).
    LaunchedEffect(source.id, route.media.id, currentEpisode?.id, currentSeasonId, currentSeasonNumber) {
        skipSegments = emptyList()
        activeSkipSegment = null
        skipOverlayVisible = false
        skipDismissedId = null
        val movie = route.media.kind == MediaKind.MOVIE || currentEpisode == null
        val ep = currentEpisode
        if (!movie && ep == null) return@LaunchedEffect
        val data = runCatching {
            SkipTimes.forEpisode(
                sourceId = route.media.sourceId,
                title = route.media.title,
                kind = route.media.kind,
                season = if (movie) null else currentSeasonNumber,
                episode = if (movie) null else ep?.number,
                isMovie = movie,
            )
        }.getOrNull()
        skipSegments = data?.segments ?: emptyList()
    }

    // Resolve the previous/next episode (including across seasons) for the transport buttons.
    LaunchedEffect(source.id, route.media.id, currentEpisode?.id, currentSeasonId, currentSeasonNumber) {
        prevEpisodeTarget = null
        nextEpisodeTarget = null
        if (route.media.kind == MediaKind.MOVIE || currentEpisode == null) return@LaunchedEffect
        prevEpisodeTarget = runCatchingSafe { resolveEpisodeTarget(-1) }.getOrNull()
        nextEpisodeTarget = runCatchingSafe { resolveEpisodeTarget(1) }.getOrNull()
    }

    // Drives the skip button, the up-next card and their countdowns while an episode is playing.
    LaunchedEffect(
        phase, currentEpisode?.id, currentSeasonId, lifecycleOwner, ui.isPlaying, ended,
        positionRevision.intValue, skipSegments, SkipIntroPrefs.enabled.value, menuOpen,
        upNextVisible, upNextPendingShow, upNextTarget, upNextCancelled, skipDismissedId,
    ) {
        if (phase !is Phase.Ready || ended) return@LaunchedEffect
        val leadMs = 15_000L
        val creditsGraceMs = 10_000L
        fun refreshOverlays() {
            val pos = runCatching { exo.currentPosition }.getOrDefault(0L)
            val durRaw = runCatching { exo.duration }.getOrDefault(0L)
            val dur = if (durRaw == C.TIME_UNSET) 0L else durRaw
            if (dur <= 0L) return

            val skipActive: SkipSegment? =
                if (SkipIntroPrefs.enabled.value && skipSegments.isNotEmpty() && pos > 1000L) {
                    var found: SkipSegment? = null
                    for (seg in skipSegments) {
                        val end = seg.endMs ?: dur
                        if (pos >= seg.startMs && pos < end - 500L) {
                            found = seg
                            break
                        }
                    }
                    found
                } else null
            val movieLike = route.media.kind == MediaKind.MOVIE || currentEpisode == null
            val canShowSkip = skipActive != null &&
                    (skipActive.type != "credits" || movieLike) &&
                    skipActive.id != skipDismissedId &&
                    !upNextVisible && !upNextPendingShow && !menuOpen
            if (!canShowSkip) {
                if (activeSkipSegment != null) activeSkipSegment = null
                if (skipOverlayVisible) {
                    val wasFocused = skipFocused || skipDismissFocused
                    skipOverlayVisible = false
                    skipFocused = false
                    skipDismissFocused = false
                    if (wasFocused && !upNextVisible && !menuOpen) {
                        restoreFocusAfterOverlay(force = true)
                    }
                }
            } else if (activeSkipSegment?.id != skipActive.id || !skipOverlayVisible) {
                activeSkipSegment = skipActive
                skipOverlayVisible = true
            }

            if (route.media.kind != MediaKind.MOVIE && currentEpisode != null) {
                var credits: SkipSegment? = null
                for (seg in skipSegments) {
                    if (seg.type == "credits" && seg.startMs > dur / 2 && seg.startMs < dur) {
                        credits = seg
                        break
                    }
                }
                val creditsTrigger = credits?.startMs
                val triggerAt = creditsTrigger ?: (dur - leadMs).coerceAtLeast(0L)
                if ((upNextVisible || upNextPendingShow) && !upNextCancelled) {
                    if (triggerAt > 2000L && pos < triggerAt - 2000L) {
                        val wasShown = upNextVisible
                        upNextVisible = false
                        upNextPendingShow = false
                        upNextTarget = null
                        upNextThumb = null
                        upNextSeconds.intValue = 0
                        upNextAutoStartAtMs = Long.MAX_VALUE
                        upNextLookupDone = false
                        if (wasShown && !skipOverlayVisible && !menuOpen) restoreFocusAfterOverlay(force = true)
                    } else {
                        if (upNextVisible) {
                            val remainingToNext = upNextAutoStartAtMs - pos
                            val seconds = ((remainingToNext + 999L) / 1000L).toInt().coerceIn(0, 99)
                            if (upNextSeconds.intValue != seconds) upNextSeconds.intValue = seconds
                        }
                        if (exo.isPlaying && upNextAutoStartAtMs < dur - 500L && pos >= upNextAutoStartAtMs - 250L) {
                            val next = upNextTarget
                            if (next != null) startEpisode(next)
                        }
                    }
                }
                if (pos >= triggerAt && pos < dur && !upNextCancelled && !upNextLookupDone) {
                    upNextLookupDone = true
                    val autoStartAt = if (creditsTrigger != null) {
                        minOf(dur, creditsTrigger + creditsGraceMs)
                    } else {
                        dur
                    }
                    scope.launch { prepareUpNext(autoStartAt) }
                }
            }
        }
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (!ended) {
                refreshOverlays()
                if (!exo.isPlaying) break
                delay(400)
            }
        }
    }

    BackHandler {
        when {
            phase is Phase.Captcha -> cancelCaptcha((phase as Phase.Captcha).session)
            phase is Phase.NoStream -> onBackToOverview()
            menuOpen -> closeMenu(restoreFocus = true)
            upNextVisible -> dismissUpNext()
            phase is Phase.Ready && controlsVisible -> hideControls()

            else -> {
                saveProgressNow()
                onBack()
            }
        }
    }

    if (phase is Phase.Captcha) {
        val session = (phase as Phase.Captcha).session
        CaptchaScreen(
            session = session,
            onRetry = {
                activeCaptcha = null
                requestTick++
            },
            onCancel = {
                cancelCaptcha(session)
            },
            serverOptions = currentServers,
            currentServer = currentServer,
            onSelectServer = { server ->
                CaptchaBroker.markFailed(session.id, t("status.cancelled"))
                activeCaptcha = null
                switchServer(server, markPreviousTried = true)
            },
        )
        return
    }

    val rootFocusEnabled = phase is Phase.Ready &&
            !menuOpen && !upNextVisible && !controlsVisible && !skipOverlayVisible

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .then(if (portrait) Modifier.safeDrawingPadding() else Modifier)
            .focusRequester(rootFocus)
            .onFocusChanged {
                val focused = it.isFocused
                if (rootHasFocus != focused) rootHasFocus = focused
            }
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown) {
                    lastInteraction[0] = System.currentTimeMillis()
                    if (isDirectionKey(event.key)) UiSounds.noteDirectionKey()
                }
                false
            }
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                lastInteraction[0] = System.currentTimeMillis()
                if (!rootHasFocus || phase !is Phase.Ready) return@onKeyEvent false
                if (menuOpen || nextLoading || upNextVisible || skipOverlayVisible) return@onKeyEvent false
                if (event.key == Key.DirectionUp && event.nativeKeyEvent.repeatCount > 0) return@onKeyEvent true
                if (ended) {
                    // Playback is paused on the last frame: OK replays, directions reveal controls.
                    return@onKeyEvent when (event.key) {
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.Spacebar -> {
                            togglePlay()
                            true
                        }

                        Key.DirectionUp -> {
                            controlsVisible = true
                            scope.launch { requestFocusNow(playPauseFocus) }
                            true
                        }

                        Key.DirectionDown -> {
                            controlsVisible = true
                            scope.launch { requestFocusNow(scrubberFocus) }
                            true
                        }

                        Key.DirectionLeft, Key.DirectionRight -> true
                        else -> false
                    }
                }
                if (!controlsVisible) {
                    when (event.key) {
                        Key.DirectionLeft -> {
                            seekBy(-10_000)
                            controlsVisible = true
                            scope.launch { requestFocusNow(scrubberFocus) }
                            true
                        }

                        Key.DirectionRight -> {
                            seekBy(10_000)
                            controlsVisible = true
                            scope.launch { requestFocusNow(scrubberFocus) }
                            true
                        }

                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.Spacebar, Key.DirectionUp -> {
                            controlsVisible = true
                            scope.launch { requestFocusNow(playPauseFocus) }
                            true
                        }

                        Key.DirectionDown -> {
                            controlsVisible = true
                            scope.launch { requestFocusNow(scrubberFocus) }
                            true
                        }

                        else -> false
                    }
                } else {
                    when (event.key) {
                        Key.DirectionLeft -> {
                            scope.launch {
                                if (prevEpisodeTarget == null || !requestFocusNow(prevEpisodeFocus)) {
                                    requestFocusNow(playPauseFocus)
                                }
                            }
                            true
                        }

                        Key.DirectionRight -> {
                            scope.launch {
                                if (nextEpisodeTarget == null || !requestFocusNow(nextEpisodeFocus)) {
                                    requestFocusNow(playPauseFocus)
                                }
                            }
                            true
                        }

                        Key.DirectionUp, Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.Spacebar -> {
                            scope.launch { requestFocusNow(playPauseFocus) }
                            true
                        }

                        Key.DirectionDown -> {
                            scope.launch { requestFocusNow(scrubberFocus) }
                            true
                        }

                        else -> false
                    }
                }
            }
            .then(
                if (rootFocusEnabled) {
                    Modifier.pointerInput(Unit) {
                        detectTapGestures {
                            if (phase !is Phase.Ready || menuOpen || upNextVisible ||
                                skipOverlayVisible || nextLoading || controlsVisible
                            ) return@detectTapGestures
                            lastInteraction[0] = System.currentTimeMillis()
                            openControlsAndFocus(playPauseFocus)
                        }
                    }
                } else Modifier
            )
            .focusable(enabled = rootFocusEnabled),
    ) {
        PlayerSurface(exo = exo, playerViewRef = playerViewRef)
        if (phase is Phase.Ready && captions.isNotEmpty()) {
            SubtitleOverlay(exo, captions, subtitleDelay)
        }

        when (val p = phase) {
            is Phase.Resolving -> LoadingBox(
                showBackdrop = true,
                label = if (triedKeys.isEmpty()) t("stream.loading") else t(
                    "player.trying_other_stream",
                    currentServer.provider
                )
            )

            is Phase.Error -> ErrorBox(
                showBackdrop = true,
                message = p.message,
                onRetry = {
                    requestTick++
                    phase = Phase.Resolving
                },
                onBack = onBack,
            )

            is Phase.Ready -> {
                val languageOptions = remember(currentServers) {
                    currentServers.filter { it.languageLabel.isNotBlank() && it.playUrl.isNotBlank() }
                        .groupBy { it.languageLabel }
                }
                val audioTracks = remember(trackState) { collectTracks(trackState, C.TRACK_TYPE_AUDIO) }
                val textTracks = remember(trackState) { collectTracks(trackState, C.TRACK_TYPE_TEXT) }
                if (nextLoading) {
                    Box(
                        Modifier.align(Alignment.Center)
                            .messageBackdrop(),
                    ) {
                        Text(
                            text = t("player.next_episode_loading"),
                            color = Palette.Text,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
                if (controlsVisible && !menuOpen && !upNextVisible && !nextLoading) {
                    val ep = currentEpisode
                    val seasonNumber = currentSeasonNumber
                    val subtitle = remember(ep, seasonNumber, route.media.kind, I18n.effectiveLanguage) {
                        buildString {
                            if (ep != null) {
                                if (seasonNumber != null) {
                                    if (seasonNumber > 0) append(
                                        t("media.season_dot", seasonNumber)
                                    ) else append(t("common.movies"))
                                }
                                append(t("media.episode_with_title", ep.number, ep.title))
                            } else {
                                append(kindName(route.media.kind))
                            }
                        }
                    }
                    val selectedAudioLabel = remember(audioTracks) {
                        audioTracks.firstOrNull { it.selected }?.label
                    }
                    val hasTextTracks = textTracks.isNotEmpty() || onlineTracks.isNotEmpty()
                    val selectedTextLabel =
                        onlineChoice?.language?.uppercase() ?: remember(textTracks, textDisabled) {
                            if (!textDisabled) textTracks.firstOrNull { it.selected }?.label else null
                        }
                    val server = currentServer
                    val actions =
                        remember(
                            server,
                            languageOptions,
                            audioTracks,
                            hasTextTracks,
                            selectedAudioLabel,
                            selectedTextLabel,
                            I18n.effectiveLanguage
                        ) {
                            buildList {
                                add(PlayerAction(server.displayLabel, "host", KawaIcons.Server))
                                if (languageOptions.size > 1 || audioTracks.size > 1) {
                                    val label = if (audioTracks.size > 1) {
                                        selectedAudioLabel ?: server.languageLabel
                                    } else {
                                        server.languageLabel
                                    }
                                    add(PlayerAction(label, "lang", KawaIcons.Language))
                                }
                                if (hasTextTracks) {
                                    add(
                                        PlayerAction(
                                            selectedTextLabel ?: t("common.subtitles"),
                                            "sub",
                                            KawaIcons.Subtitles
                                        )
                                    )
                                }
                            }
                        }
                    val onTogglePlay: () -> Unit = remember { { togglePlay() } }
                    val onSeekBack: () -> Unit = remember { { seekBy(-10_000) } }
                    val onSeekForward: () -> Unit = remember { { seekBy(10_000) } }
                    val onSeekTo: (Long) -> Unit = remember { { seekTo(it) } }
                    val onScrubbingChanged: (Boolean) -> Unit = remember { { scrubbing = it } }
                    val onPrevEpisode: () -> Unit = remember { { prevEpisodeTarget?.let { startEpisode(it) } } }
                    val onNextEpisode: () -> Unit = remember { { nextEpisodeTarget?.let { startEpisode(it) } } }

                    val onOpenSection: (String) -> Unit = remember(hasTextTracks) {
                        { section ->
                            if (section != "sub" || hasTextTracks) {
                                controlsVisible = true
                                lastInteraction[0] = System.currentTimeMillis()
                                menuSection = section
                                menuOpen = true
                            }
                        }
                    }
                    val controlsSkip = activeSkipSegment?.takeIf { skipOverlayVisible }
                    PlayerControls(
                        title = route.media.title,
                        subtitle = subtitle,
                        ui = ui,
                        clock = clock,
                        actions = actions,
                        portrait = portrait,

                        onHideControls = ::hideControls,
                        onTogglePlay = onTogglePlay,
                        onSeekBack = onSeekBack,
                        onSeekForward = onSeekForward,
                        onSeekTo = onSeekTo,
                        onScrubbingChanged = onScrubbingChanged,
                        onPrevEpisode = onPrevEpisode,
                        onNextEpisode = onNextEpisode,
                        prevEpisodeEnabled = prevEpisodeTarget != null,
                        nextEpisodeEnabled = nextEpisodeTarget != null,
                        showEpisodeNav = route.media.kind != MediaKind.MOVIE && currentEpisode != null,
                        onOpenSection = onOpenSection,
                        playPauseFocus = playPauseFocus,
                        scrubberFocus = scrubberFocus,
                        prevEpisodeFocus = prevEpisodeFocus,
                        nextEpisodeFocus = nextEpisodeFocus,
                        actionFocuses = actionFocuses,
                        onControlFocusChanged = { focused ->
                            if (controlsFocused != focused) {
                                controlsFocused = focused
                                if (!focused) lastInteraction[0] = System.currentTimeMillis()
                            }
                        },
                        skipSegments = skipSegments,
                        skipVisible = controlsSkip != null,
                        skipText = controlsSkip?.let { skipLabel(it.type) },
                        onSkip = { controlsSkip?.let { skipSegment(it) } },
                        onSkipDismiss = { dismissSkip() },
                        skipFocus = skipFocus,
                        onSkipFocusChanged = { skipFocused = it },
                        skipDismissFocus = skipDismissFocus,
                        onSkipDismissFocusChanged = { skipDismissFocused = it },
                    )
                }
                val skipSeg = activeSkipSegment
                if (skipOverlayVisible && skipSeg != null && !controlsVisible) {
                    SkipIntroOverlay(
                        label = skipLabel(skipSeg.type),
                        onSkip = { skipSegment(skipSeg) },
                        focusRequester = skipFocus,
                        onFocusChanged = { skipFocused = it },
                        onDismiss = { dismissSkip() },
                        dismissFocusRequester = skipDismissFocus,
                        onDismissFocusChanged = { skipDismissFocused = it },
                        onNavigateUp = { openControlsAndFocus(playPauseFocus) },
                        onNavigateDown = { openControlsAndFocus(scrubberFocus) },
                    )
                }
                val nextTarget = upNextTarget
                val nextEp = nextTarget?.episode
                if (upNextVisible && nextTarget != null && nextEp != null) {
                    UpNextOverlay(
                        seasonNumber = nextTarget.seasonNumber ?: currentSeasonNumber,
                        episode = nextEp,
                        thumbnail = upNextThumb ?: route.media.banner ?: route.media.poster,
                        secondsState = upNextSeconds,
                        onPlayNow = { startEpisode(nextTarget) },
                        onCancel = { dismissUpNext() },
                        previewFocus = upNextFocus,
                        cancelFocus = upNextCancelFocus,
                    )
                }
                if (menuOpen) {
                    val menuEntries =
                        remember(
                            currentServers, currentServer, trackState, textDisabled, I18n.effectiveLanguage,
                            subtitleKey, onlineChoice, onlineTracks, subtitleStatus
                        ) {
                            buildMenuEntries(
                                servers = currentServers,
                                currentServer = currentServer,
                                trackState = trackState,
                                textDisabled = textDisabled,
                                languages = languageOptions.keys,
                                onSelectLanguage = { label ->
                                    val filtered = languageOptions.getValue(label)
                                    val next = runCatching { pickPreferredServer(filtered) }.getOrNull()
                                    if (next != null) {
                                        Store.lastLanguageKind = next.languageKind
                                        Store.lastProvider = next.provider.substringBefore(" (").trim()
                                        switchServer(next)
                                    }
                                },
                                onSelectServer = { switchServer(it) },
                                onSelectAudio = { choice ->
                                    selectAudio(choice)
                                    closeMenu()
                                },
                                onSelectText = { choice ->
                                    onlineChoice = null
                                    captions = emptyList()
                                    if (onlineTracks.isNotEmpty()) subtitleStatus = null
                                    selectText(choice)
                                    closeMenu()
                                },

                                onlineTracks = onlineTracks,
                                onlineChoice = onlineChoice,
                                subtitleStatus = subtitleStatus,
                                onSelectOnline = { track ->
                                    if (onlineChoice != track) {
                                        selectText(null)
                                        captions = emptyList()
                                        onlineChoice = track
                                    }
                                    closeMenu()
                                },
                            )
                        }
                    SettingsPanel(
                        entries = menuEntries,
                        focusRequester = menuFocus,
                        startSection = menuSection,
                        delaySeconds = subtitleDelay,
                        onDelayChange = { subtitleDelay = it.coerceIn(-300, 300) },
                        modifier = if (portrait) {
                            Modifier.align(Alignment.BottomCenter).padding(horizontal = 12.dp, vertical = 12.dp)
                        } else Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = 24.dp),
                    )
                }
            }

            is Phase.Captcha -> Unit
            is Phase.NoStream -> NoStreamScreen(
                message = p.message,
                onRetry = {
                    val pending = pendingEpisodeTarget
                    clearOverlays(resetSkipDismissed = true)
                    playbackError = null
                    activeCaptcha = null
                    phase = Phase.Resolving
                    if (pending != null) {
                        pendingEpisodeTarget = null
                        startEpisode(pending)
                    } else {
                        triedKeys = emptySet()
                        requestTick++
                    }
                },
                onBackToOverview = onBackToOverview,
            )
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun PlayerSurface(exo: ExoPlayer, playerViewRef: Array<PlayerView?>) {
    AndroidView(
        factory = { ctx ->
            PlayerView(ctx).apply {
                playerViewRef[0] = this
                useController = false
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                player = exo
                setShutterBackgroundColor(android.graphics.Color.BLACK)
                setBackgroundColor(android.graphics.Color.BLACK)
                keepScreenOn = true
            }
        },
        update = { if (it.player !== exo) it.player = exo },
        modifier = Modifier.fillMaxSize(),
    )
}

@Composable
private fun NoStreamScreen(
    message: String?,
    onRetry: () -> Unit,
    onBackToOverview: () -> Unit,
) {
    val retryFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        requestFocusNow(retryFocus, attempts = 40)
    }
    Box(
        modifier = Modifier.fillMaxSize().background(Palette.Deep),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 48.dp, vertical = 32.dp).width(620.dp),
        ) {
            Icon(
                imageVector = KawaIcons.Server,
                contentDescription = null,
                tint = Palette.Muted,
                modifier = Modifier.size(46.dp),
            )
            Spacer(Modifier.height(18.dp))
            Text(
                text = t("stream.none_available"),
                color = Palette.Text,
                style = MaterialTheme.typography.headlineMedium,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = message?.takeIf { it.isNotBlank() }
                    ?: t("player.all_available_providers_were_tried_but_none_delivered_a_video"),
                color = Palette.Secondary,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(24.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PrimaryButton(
                    text = t("common.try_again"),
                    onClick = onRetry,
                    focusRequester = retryFocus,
                )
                SecondaryButton(
                    text = t("player.back_to_episode_list"),
                    onClick = onBackToOverview,
                )
            }
        }
    }
}

private const val MAX_THUMBNAIL_BYTES = 5 * 1024 * 1024

internal suspend fun downloadThumbnail(url: String, outFile: File): String? = withContext(Dispatchers.IO) {
    suspendCancellableCoroutine<String?> { cont ->
        val saved = try {
            val request = Request.Builder().url(url).header("User-Agent", Net.UA).build()
            val call = Net.client.newCall(request)
            cont.invokeOnCancellation { call.cancel() }
            call.execute().use download@{ response ->
                if (!response.isSuccessful || !cont.isActive) return@download null
                val body = response.body ?: return@download null
                if (body.contentLength() > MAX_THUMBNAIL_BYTES) return@download null
                val dir = outFile.absoluteFile.parentFile ?: return@download null
                dir.mkdirs()
                val tmp = File.createTempFile("thumb-", ".tmp", dir)
                try {
                    val input = body.byteStream()
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    var total = 0
                    FileOutputStream(tmp).use { output ->
                        while (cont.isActive) {
                            val remaining = MAX_THUMBNAIL_BYTES - total
                            val n = input.read(buffer, 0, minOf(buffer.size, remaining + 1))
                            if (n < 0) break
                            if (n > remaining) return@download null
                            output.write(buffer, 0, n)
                            total += n
                        }
                    }
                    if (total == 0 || !cont.isActive || !tmp.renameTo(outFile)) return@download null
                    outFile.absolutePath
                } finally {
                    tmp.delete()
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        cont.resume(saved)
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
private suspend fun captureVideoFrame(view: PlayerView?, outFile: File): String? {
    val surface = (view?.videoSurfaceView as? SurfaceView) ?: return null
    val bitmap = withContext(Dispatchers.Default) capture@{
        try {
            val w = surface.width
            val h = surface.height
            if (w <= 0 || h <= 0) return@capture null
            val full = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val ok = withContext(Dispatchers.Main) {
                suspendCancellableCoroutine<Boolean> { cont ->
                    try {
                        PixelCopy.request(surface, full, { result ->
                            if (cont.isActive) cont.resume(result == PixelCopy.SUCCESS)
                        }, Handler(Looper.getMainLooper()))
                    } catch (_: Throwable) {
                        if (cont.isActive) cont.resume(false)
                    }
                }
            }
            if (!ok) {
                full.recycle()
                return@capture null
            }
            val scaled = centerCrop(full, 480, 270)
            if (scaled !== full) full.recycle()
            scaled
        } catch (_: Throwable) {
            null
        }
    } ?: return null
    val savedPath = withContext(Dispatchers.IO) {
        val tmp = File(outFile.parentFile, outFile.name + ".tmp")
        try {
            outFile.parentFile?.mkdirs()
            FileOutputStream(tmp).use { out -> bitmap.compress(Bitmap.CompressFormat.JPEG, 82, out) }
            if (outFile.exists()) outFile.delete()
            if (!tmp.renameTo(outFile)) {
                tmp.copyTo(outFile, overwrite = true)
                tmp.delete()
            }
            outFile.absolutePath
        } catch (_: Throwable) {
            runCatching { tmp.delete() }
            null
        } finally {
            bitmap.recycle()
        }
    }
    return savedPath?.takeIf { path -> File(path).let { it.exists() && it.length() > 0L } }
}

private fun centerCrop(src: Bitmap, targetW: Int, targetH: Int): Bitmap {
    val srcRatio = src.width.toFloat() / src.height
    val targetRatio = targetW.toFloat() / targetH
    val cropW: Int
    val cropH: Int
    if (srcRatio > targetRatio) {
        cropH = src.height
        cropW = (src.height * targetRatio).toInt().coerceAtLeast(1)
    } else {
        cropW = src.width
        cropH = (src.width / targetRatio).toInt().coerceAtLeast(1)
    }
    val x = (src.width - cropW) / 2
    val y = (src.height - cropH) / 2
    // Draw the crop straight into the small target bitmap: one allocation instead of two
    // intermediates on every thumbnail refresh.
    val out = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(out)
    val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    canvas.drawBitmap(
        src,
        Rect(x, y, x + cropW, y + cropH),
        Rect(0, 0, targetW, targetH),
        paint,
    )
    return out
}

private fun buildMenuEntries(
    servers: List<com.philippgitpush.kawa.data.StreamServer>,
    currentServer: com.philippgitpush.kawa.data.StreamServer,
    trackState: Tracks?,
    textDisabled: Boolean,
    languages: Set<String>,
    onSelectLanguage: (String) -> Unit,
    onSelectServer: (com.philippgitpush.kawa.data.StreamServer) -> Unit,
    onSelectAudio: (TrackChoice) -> Unit,
    onSelectText: (TrackChoice?) -> Unit,

    onlineTracks: List<OnlineSubtitle>,
    onlineChoice: OnlineSubtitle?,
    subtitleStatus: String?,
    onSelectOnline: (OnlineSubtitle) -> Unit,
): List<MenuEntry> = buildList {

    val langServers = servers.filter { it.languageLabel == currentServer.languageLabel }
    if (langServers.isNotEmpty()) {
        add(MenuEntry("h_host", t("common.provider"), header = true))
        langServers.forEach { server ->
            val selected = server.playUrl == currentServer.playUrl
            add(
                MenuEntry(
                    id = "host_" + server.provider + "_" + server.playUrl.hashCode(),
                    label = server.displayLabel,
                    selected = selected,
                    onClick = { onSelectServer(server) },
                )
            )
        }
    }
    val audio = collectTracks(trackState, C.TRACK_TYPE_AUDIO)
    if (audio.size > 1) {
        add(MenuEntry("h_audio", t("player.audio_track"), header = true))
        audio.forEach { choice ->
            add(
                MenuEntry(
                    id = "audio_${choice.group.mediaTrackGroup.hashCode()}_${choice.index}",
                    label = choice.label,
                    selected = choice.selected,
                    onClick = { onSelectAudio(choice) },
                )
            )
        }
    }
    if (languages.size > 1) {
        add(MenuEntry("h_lang", t("player.source_language_version"), header = true))
        languages.forEach { label ->
            val selected = label == currentServer.languageLabel
            add(MenuEntry("lang_$label", label, selected = selected, onClick = { onSelectLanguage(label) }))
        }
    }
    val text = collectTracks(trackState, C.TRACK_TYPE_TEXT)
    if (text.isNotEmpty() || onlineTracks.isNotEmpty()) {
        add(MenuEntry("h_sub", t("common.subtitles"), header = true))
        val anySelected = onlineChoice != null || (text.any { it.selected } && !textDisabled)
        add(MenuEntry("sub_off", t("player.sub_none"), selected = !anySelected, onClick = { onSelectText(null) }))
        if (text.isNotEmpty()) add(MenuEntry("sub_embedded", t("player.sub_embedded"), header = true))
        text.forEach { choice ->
            add(
                MenuEntry(
                    id = "sub_${choice.group.mediaTrackGroup.hashCode()}_${choice.index}",
                    label = choice.label,
                    selected = choice.selected && !textDisabled,
                    onClick = { onSelectText(choice) },
                )
            )
        }
        if (onlineTracks.isNotEmpty() || subtitleStatus != null) {
            add(MenuEntry("sub_online", "OpenSubtitles", header = true))
            val locale = java.util.Locale.forLanguageTag(I18n.effectiveLanguage)
            val counts = onlineTracks.groupingBy { it.language }.eachCount()
            subtitleStatus?.let { add(MenuEntry("sub_status", t(it))) }
            onlineTracks.forEachIndexed { index, track ->
                add(
                    MenuEntry(
                        id = "sub_web_$index",
                        label = java.util.Locale.forLanguageTag(track.language).getDisplayLanguage(locale) +
                                if (counts.getValue(track.language) > 1) " · ${track.variant}" else "",
                        hint = track.release.replace('_', ' ').takeIf { it.isNotBlank() },
                        selected = onlineChoice == track,
                        onClick = { onSelectOnline(track) },
                    )
                )
            }
        }
    }
}

@Composable
private fun PlayerControls(
    title: String,
    subtitle: String,
    ui: PlaybackUiState,
    clock: PlaybackClock,
    actions: List<PlayerAction>,
    portrait: Boolean,

    onHideControls: () -> Unit,
    onTogglePlay: () -> Unit,
    onSeekBack: () -> Unit,
    onSeekForward: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onScrubbingChanged: (Boolean) -> Unit,
    onPrevEpisode: () -> Unit,
    onNextEpisode: () -> Unit,
    prevEpisodeEnabled: Boolean,
    nextEpisodeEnabled: Boolean,
    showEpisodeNav: Boolean,
    onOpenSection: (String) -> Unit,
    playPauseFocus: FocusRequester,
    scrubberFocus: FocusRequester,
    prevEpisodeFocus: FocusRequester,
    nextEpisodeFocus: FocusRequester,
    actionFocuses: Map<String, FocusRequester>,
    onControlFocusChanged: (Boolean) -> Unit,
    skipSegments: List<SkipSegment>,
    skipVisible: Boolean,
    skipText: String?,
    onSkip: () -> Unit,
    onSkipDismiss: () -> Unit,
    skipFocus: FocusRequester,
    onSkipFocusChanged: (Boolean) -> Unit,
    skipDismissFocus: FocusRequester,
    onSkipDismissFocusChanged: (Boolean) -> Unit,
) {
    val onFocusActions: () -> Unit = remember(actions, actionFocuses) {
        {
            actions.firstOrNull()?.section?.let { section ->
                actionFocuses[section]?.let { runCatching { it.requestFocus() } }
            }
        }
    }
    val focusBelowTransport: () -> Unit = {
        val target = if (skipVisible) skipFocus else scrubberFocus
        runCatching { target.requestFocus() }
    }
    Box(
        Modifier
            .fillMaxSize()
            .onFocusChanged { onControlFocusChanged(it.hasFocus) }
            .background(PlayerControlsScrim),
    ) {

        Column(
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                .padding(horizontal = if (portrait) 16.dp else 44.dp)
                .padding(top = if (portrait) 12.dp else 30.dp),
        ) {

            Text(
                text = title,
                color = Palette.Text,
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = subtitle,
                color = Palette.Secondary,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        // Center: transport controls centered on screen.
        Row(
            modifier = Modifier.align(Alignment.Center),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            if (showEpisodeNav) {
                Box(
                    Modifier.directionKeyHandler { key ->
                        when (key) {
                            Key.DirectionRight -> {
                                runCatching { playPauseFocus.requestFocus() }
                                true
                            }

                            Key.DirectionDown -> {
                                focusBelowTransport()
                                true
                            }

                            Key.DirectionLeft, Key.DirectionUp -> true
                            else -> false
                        }
                    }
                ) {
                    PlayerCircleButton(
                        icon = KawaIcons.SkipPrevious,
                        size = 54.dp,
                        iconSize = 24.dp,
                        primary = false,
                        onClick = onPrevEpisode,
                        focusRequester = prevEpisodeFocus,
                        enabled = prevEpisodeEnabled,
                    )
                }
                Spacer(Modifier.width(if (portrait) 8.dp else 26.dp))
            }
            Box(
                Modifier.directionKeyHandler { key ->
                    when (key) {
                        Key.DirectionLeft -> {
                            if (prevEpisodeEnabled) runCatching { prevEpisodeFocus.requestFocus() }
                            true
                        }

                        Key.DirectionRight -> {
                            if (nextEpisodeEnabled) runCatching { nextEpisodeFocus.requestFocus() }
                            true
                        }

                        Key.DirectionDown -> {
                            focusBelowTransport()
                            true
                        }

                        Key.DirectionUp -> {
                            onHideControls()
                            true
                        }

                        else -> false
                    }
                }
            ) {
                PlayerPlayPauseButton(
                    ui = ui,
                    onClick = onTogglePlay,
                    focusRequester = playPauseFocus,
                )
            }
            if (showEpisodeNav) {
                Spacer(Modifier.width(if (portrait) 8.dp else 26.dp))
                Box(
                    Modifier.directionKeyHandler { key ->
                        when (key) {
                            Key.DirectionLeft -> {
                                runCatching { playPauseFocus.requestFocus() }
                                true
                            }

                            Key.DirectionDown -> {
                                focusBelowTransport()
                                true
                            }

                            Key.DirectionRight, Key.DirectionUp -> true
                            else -> false
                        }
                    }
                ) {
                    PlayerCircleButton(
                        icon = KawaIcons.SkipNext,
                        size = 54.dp,
                        iconSize = 24.dp,
                        primary = false,
                        onClick = onNextEpisode,
                        focusRequester = nextEpisodeFocus,
                        enabled = nextEpisodeEnabled,
                    )
                }
            }
        }

        // Bottom: wide scrubber directly above the section shortcuts.
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(bottom = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (skipVisible && skipText != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = if (portrait) 16.dp else 44.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier.directionKeyHandler { key ->
                            when (key) {
                                Key.DirectionUp -> {
                                    runCatching { playPauseFocus.requestFocus() }
                                    true
                                }

                                Key.DirectionDown -> {
                                    runCatching { scrubberFocus.requestFocus() }
                                    true
                                }

                                Key.DirectionRight -> {
                                    runCatching { skipDismissFocus.requestFocus() }
                                    true
                                }

                                Key.DirectionLeft -> true
                                else -> false
                            }
                        }
                    ) {
                        SkipButton(
                            label = skipText,
                            onSkip = onSkip,
                            focusRequester = skipFocus,
                            onFocusChanged = onSkipFocusChanged,
                        )
                    }
                    Box(
                        Modifier.directionKeyHandler { key ->
                            when (key) {
                                Key.DirectionUp -> {
                                    runCatching { playPauseFocus.requestFocus() }
                                    true
                                }

                                Key.DirectionDown -> {
                                    runCatching { scrubberFocus.requestFocus() }
                                    true
                                }

                                Key.DirectionLeft -> {
                                    runCatching { skipFocus.requestFocus() }
                                    true
                                }

                                Key.DirectionRight -> true
                                else -> false
                            }
                        }
                    ) {
                        SkipDismissButton(
                            onDismiss = onSkipDismiss,
                            focusRequester = skipDismissFocus,
                            onFocusChanged = onSkipDismissFocusChanged,
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
            PlayerScrubber(
                clock = clock,
                horizontalPadding = if (portrait) 16.dp else 44.dp,
                skipSegments = skipSegments,
                onSeekBack = onSeekBack,
                onSeekForward = onSeekForward,
                onSeekTo = onSeekTo,
                onScrubbingChanged = onScrubbingChanged,
                onTogglePlay = onTogglePlay,
                onFocusActions = onFocusActions,
                scrubberFocus = scrubberFocus,
                playPauseFocus = playPauseFocus,
                skipFocus = if (skipVisible) skipFocus else null,
            )
            Spacer(Modifier.height(16.dp))
            Row(
                modifier = if (portrait) {
                    Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp)
                } else Modifier.padding(horizontal = 64.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                actions.forEachIndexed { index, action ->
                    val actionFocus = actionFocuses[action.section]
                    Box(
                        Modifier.directionKeyHandler { key ->
                            when (key) {
                                Key.DirectionUp -> {
                                    runCatching { scrubberFocus.requestFocus() }
                                    true
                                }

                                Key.DirectionDown -> true
                                Key.DirectionLeft -> {
                                    if (index > 0) {
                                        actionFocuses[actions[index - 1].section]?.let {
                                            runCatching { it.requestFocus() }
                                        }
                                    }
                                    true
                                }

                                Key.DirectionRight -> {
                                    if (index < actions.lastIndex) {
                                        actionFocuses[actions[index + 1].section]?.let {
                                            runCatching { it.requestFocus() }
                                        }
                                    }
                                    true
                                }

                                else -> false
                            }
                        }
                    ) {
                        PlayerActionPill(
                            action = action,
                            onClick = { onOpenSection(action.section) },
                            focusRequester = actionFocus,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayerScrubber(
    clock: PlaybackClock,
    horizontalPadding: Dp,
    skipSegments: List<SkipSegment>,
    onSeekBack: () -> Unit,
    onSeekForward: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onScrubbingChanged: (Boolean) -> Unit,
    onTogglePlay: () -> Unit,
    onFocusActions: () -> Unit,
    scrubberFocus: FocusRequester,
    playPauseFocus: FocusRequester,
    skipFocus: FocusRequester?,
) {
    val durationMs = clock.durationMs
    val currentOnSeekTo = rememberUpdatedState(onSeekTo)
    val currentOnScrubbingChanged = rememberUpdatedState(onScrubbingChanged)
    var scrubberFocused by remember { mutableStateOf(false) }
    var canvasWidthPx by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val geometry = remember(skipSegments, durationMs, canvasWidthPx, scrubberFocused, density) {
        val strokePx = with(density) { (if (scrubberFocused) 5.dp else 4.dp).toPx() }
        val gapPx = with(density) { 2.5.dp.toPx() }
        val insetPx = with(density) { 16.dp.toPx() }
        buildScrubberGeometry(skipSegments, durationMs, canvasWidthPx, insetPx, strokePx, gapPx)
    }
    val timeColor = if (scrubberFocused) Palette.Text else Palette.Secondary
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding)
            .focusRequester(scrubberFocus)
            .onFocusChanged {
                val focused = it.isFocused
                if (scrubberFocused != focused) {
                    scrubberFocused = focused
                    if (focused) UiSounds.focus()
                }
            }
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                FocusInputMode.onTvKey()
                when (event.key) {
                    Key.DirectionLeft -> {
                        onSeekBack(); true
                    }

                    Key.DirectionRight -> {
                        onSeekForward(); true
                    }

                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.Spacebar -> {
                        onTogglePlay()
                        true
                    }

                    Key.DirectionUp -> {
                        val target = skipFocus ?: playPauseFocus
                        runCatching { target.requestFocus() }
                        true
                    }

                    Key.DirectionDown -> {
                        onFocusActions()
                        true
                    }

                    else -> false
                }
            }
            .focusable()
            .pointerInput(durationMs) {
                if (durationMs <= 0L) return@pointerInput
                val inset = 16.dp.toPx()
                fun timeAt(x: Float): Long {
                    val span = (size.width - inset * 2f).coerceAtLeast(1f)
                    val fraction = ((x - inset) / span).coerceIn(0f, 1f)
                    return (fraction * durationMs).toLong()
                }
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    currentOnScrubbingChanged.value(true)
                    var target = timeAt(down.position.x)
                    clock.previewPositionMs = target
                    try {
                        val completed = drag(down.id) { change ->
                            val next = timeAt(change.position.x)
                            if (next != target) {
                                target = next
                                clock.previewPositionMs = target
                            }
                            change.consume()
                        }
                        if (completed) {
                            val up = currentEvent.changes.firstOrNull { it.id == down.id }
                                ?: currentEvent.changes.firstOrNull()
                            if (up != null) {
                                val next = timeAt(up.position.x)
                                if (next != target) {
                                    target = next
                                    clock.previewPositionMs = target
                                }
                            }
                            currentOnSeekTo.value(target)
                        }
                    } finally {
                        clock.previewPositionMs = -1L
                        currentOnScrubbingChanged.value(false)
                    }
                }
            }
            .clip(ScrubberShape)
            .padding(vertical = 4.dp),
    ) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(34.dp)
                .onSizeChanged { size ->
                    if (canvasWidthPx != size.width) canvasWidthPx = size.width
                },
        ) {
            // Draw-only state reads: clock ticks redraw the scrubber without recomposing it.
            val previewPositionMs = clock.previewPositionMs
            val positionMs = if (previewPositionMs >= 0L) previewPositionMs else clock.positionMs
            val dur = clock.durationMs
            val fraction = if (dur > 0L) (positionMs.toFloat() / dur).coerceIn(0f, 1f) else 0f
            val stroke = (if (scrubberFocused) 5.dp else 4.dp).toPx()
            val cy = size.height / 2f
            // Keep enough room around the track so the thumb (and its focus ring)
            // is never clipped at 0 % or 100 %.
            val inset = 16.dp.toPx()
            val startX = inset
            val endX = size.width - inset
            val span = (endX - startX).coerceAtLeast(1f)
            fun xAt(f: Float) = startX + span * f

            // Track spans between the skip chunks, precomputed in composition.
            for (range in geometry.free) {
                drawLine(
                    color = Palette.Track,
                    start = Offset(xAt(range.from), cy),
                    end = Offset(xAt(range.to), cy),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
            }
            for (range in geometry.free) {
                val playedEnd = minOf(range.to, fraction)
                if (playedEnd > range.from) {
                    drawLine(
                        color = Palette.Accent,
                        start = Offset(xAt(range.from), cy),
                        end = Offset(xAt(playedEnd), cy),
                        strokeWidth = stroke,
                        cap = StrokeCap.Round,
                    )
                }
            }
            for (line in geometry.skipLines) {
                drawLine(
                    color = if (line.highlight) Palette.Text else Palette.Secondary,
                    start = Offset(xAt(line.from), cy),
                    end = Offset(xAt(line.to), cy),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round,
                )
            }

            val thumbX = startX + span * fraction
            if (dur > 0L) {
                drawCircle(
                    color = Palette.AccentHigh,
                    radius = (if (scrubberFocused) 8.dp else 7.dp).toPx(),
                    center = Offset(thumbX, cy),
                )
                drawCircle(
                    color = Palette.Deep.copy(alpha = 0.55f),
                    radius = 2.5.dp.toPx(),
                    center = Offset(thumbX, cy),
                )
                if (scrubberFocused) {
                    drawCircle(
                        color = Palette.FocusRing,
                        radius = 13.dp.toPx(),
                        center = Offset(thumbX, cy),
                        style = Stroke(width = 2.5.dp.toPx()),
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth()) {
            ScrubberTimeText(clock = clock, color = timeColor, position = true)
            Spacer(Modifier.weight(1f))
            ScrubberTimeText(clock = clock, color = timeColor, position = false)
        }
    }
}

@Composable
private fun ScrubberTimeText(
    clock: PlaybackClock,
    color: Color,
    position: Boolean,
) {
    val seconds = remember(clock, position) {
        derivedStateOf {
            if (position) {
                val preview = clock.previewPositionMs
                (if (preview >= 0L) preview else clock.positionMs) / 1000L
            } else {
                clock.durationMs / 1000L
            }
        }
    }
    Text(
        text = formatTime(seconds.value * 1000L),
        color = color,
        style = MaterialTheme.typography.labelMedium,
        maxLines = 1,
        softWrap = false,
    )
}

@Composable
private fun PlayerPlayPauseButton(
    ui: PlaybackUiState,
    onClick: () -> Unit,
    focusRequester: FocusRequester,
) {
    PlayerCircleButton(
        icon = if (ui.isPlaying) KawaIcons.Pause else KawaIcons.Play,
        size = 78.dp,
        iconSize = 34.dp,
        primary = true,
        onClick = onClick,
        focusRequester = focusRequester,
    )
}

@Composable
private fun PlayerCircleButton(
    icon: ImageVector,
    size: Dp,
    iconSize: Dp,
    primary: Boolean,
    onClick: () -> Unit,
    focusRequester: FocusRequester? = null,
    enabled: Boolean = true,
) {
    TvClickable(
        onClick = onClick,
        focusRequester = focusRequester,
        enabled = enabled,
    ) { focused ->
        val scale by animateFloatAsState(
            if (focused) 1.06f else 1f,
            ButtonScaleSpec,
            label = "playerButtonScale",
        )
        Box(
            modifier = Modifier
                .size(size)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .clip(CircleShape)
                .background(
                    when {
                        !enabled -> Color(0x33000000)
                        focused && primary -> Palette.Accent.copy(alpha = 0.92f)
                        focused -> Palette.RaisedHigh.copy(alpha = 0.88f)
                        else -> Color(0x66000000)
                    }
                )
                .border(
                    width = if (focused) 2.5.dp else if (primary) 2.dp else 1.dp,
                    color = when {
                        !enabled -> Color(0x1AFFFFFF)
                        focused -> Palette.FocusRing
                        primary -> Palette.Accent.copy(alpha = 0.9f)
                        else -> Color(0x33FFFFFF)
                    },
                    shape = CircleShape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = when {
                    !enabled -> Palette.Secondary.copy(alpha = 0.4f)
                    primary || focused -> Color.White
                    else -> Palette.Text
                },
                modifier = Modifier.size(iconSize),
            )
        }
    }
}

@Composable
private fun PlayerActionPill(
    action: PlayerAction,
    onClick: () -> Unit,
    focusRequester: FocusRequester? = null,
) {
    TvClickable(onClick = onClick, focusRequester = focusRequester) { focused ->
        val shape = ActionPillShape
        Row(
            modifier = Modifier
                .clip(shape)
                .background(if (focused) Palette.RaisedHigh.copy(alpha = 0.9f) else Color(0x66000000))
                .border(
                    width = if (focused) 2.dp else 1.dp,
                    color = if (focused) Palette.FocusRing else Color(0x26FFFFFF),
                    shape = shape,
                )
                .padding(horizontal = 18.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Icon(
                imageVector = action.icon,
                contentDescription = null,
                tint = if (focused) Color.White else Palette.Text,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = action.label,
                color = if (focused) Palette.Text else Palette.Secondary,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
            )
            Icon(
                imageVector = KawaIcons.Selector,
                contentDescription = null,
                tint = if (focused) Palette.Secondary else Palette.Muted,
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

@Composable
private fun SettingsPanel(
    entries: List<MenuEntry>,
    focusRequester: FocusRequester,
    startSection: String?,
    delaySeconds: Int,
    onDelayChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val title = when (startSection) {
        "lang" -> t("common.language")
        "host" -> t("common.provider")
        "audio" -> t("player.audio_track")
        "sub" -> t("common.subtitles")
        else -> t("common.playback")
    }
    val hasLangEntries = entries.any { it.id.startsWith("lang_") }
    val hasAudioEntries = entries.any { it.id.startsWith("audio_") }
    val description = when (startSection) {
        "lang" -> when {
            hasAudioEntries && hasLangEntries -> t("player.audio_track_changes_instantly_language_version_reloads")

            hasAudioEntries -> t("player.audio_track_current")
            hasLangEntries -> t("player.source_language_version_reloads_the_stream")

            else -> null
        }

        "audio" -> t("player.audio_track_current")
        else -> null
    }
    val visibleEntries = remember(entries, startSection) {
        when (startSection) {
            "lang" -> entries.filter {
                it.id.startsWith("lang_") || it.id.startsWith("audio_") ||
                        it.id == "h_lang" || it.id == "h_audio"
            }

            "host" -> entries.filter { it.id.startsWith("host_") }
            "audio" -> entries.filter { it.id.startsWith("audio_") }
            "sub" -> entries.filter { it.id.startsWith("sub_") }
            else -> entries
        }
    }
    val targetId = remember(visibleEntries) {
        visibleEntries.firstOrNull { it.onClick != null && it.selected }?.id
            ?: visibleEntries.firstOrNull { it.onClick != null }?.id
    }

    LaunchedEffect(Unit) {
        requestFocusNow(focusRequester, attempts = 40)
    }

    Column(
        modifier = modifier
            .width(380.dp)
            .heightIn(max = 520.dp)
            .clip(SettingsPanelShape)
            .background(Palette.Deep.copy(alpha = 0.92f))
            .border(1.dp, Palette.HairlineStrong, SettingsPanelShape)
            .padding(16.dp),
    ) {
        Text(
            text = title,
            color = Palette.Text,
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        )

        if (description != null) {
            Text(
                text = description,
                color = Palette.Muted,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 4.dp),
            )
        }
        Spacer(Modifier.height(6.dp))
        val scroll = rememberScrollState()
        val fade = remember(startSection, scroll) {
            if (startSection == "sub") Modifier.scrollSoftEdgeFade(
                top = 20.dp,
                bottom = 20.dp,
                topActive = { scroll.canScrollBackward },
                bottomActive = { scroll.canScrollForward },
            ) else Modifier
        }
        Column(
            modifier = Modifier.weight(1f, fill = false).then(fade).verticalScroll(scroll),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            visibleEntries.forEach { entry ->
                if (entry.header) {
                    Text(
                        text = entry.label,
                        color = Palette.Secondary,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(start = 12.dp, top = 14.dp, bottom = 6.dp),
                    )
                } else {
                    MenuRow(
                        entry = entry,
                        onClick = { entry.onClick?.invoke() },
                        focusRequester = if (entry.id == targetId) focusRequester else null,
                    )
                }
            }
        }
        if (startSection == "sub" && visibleEntries.any { it.onClick != null && it.id != "sub_off" }) {
            SubtitleDelayControls(delaySeconds, onDelayChange)
        }
    }
}

@Composable
private fun MenuRow(
    entry: MenuEntry,
    onClick: () -> Unit,
    focusRequester: FocusRequester?,
) {
    val enabled = entry.onClick != null
    if (!enabled) {
        Text(
            text = entry.label,
            color = Palette.Muted,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
        )
        return
    }
    TvClickable(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        focusRequester = focusRequester,
    ) { focused ->
        val shape = MenuRowShape
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(if (focused) Palette.RaisedHigh.copy(alpha = 0.9f) else Color.Transparent)
                .then(if (focused) Modifier.border(2.dp, Palette.FocusRing, shape) else Modifier)
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val online = entry.id.startsWith("sub_web_")
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                Text(
                    text = entry.label,
                    color = if (focused || entry.selected) Palette.Text else Palette.Secondary,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (online && entry.hint != null) {
                    Text(
                        entry.hint, color = Palette.Secondary, style = MaterialTheme.typography.bodySmall,
                        modifier = if (focused) Modifier.basicMarquee(iterations = Int.MAX_VALUE) else Modifier,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (entry.selected) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(Palette.AccentHigh))
            } else if (!online && entry.hint != null) {
                Text(
                    text = entry.hint,
                    color = Palette.Muted,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}


@Composable
private fun UpNextCountdownText(
    secondsState: IntState,
    modifier: Modifier = Modifier,
) {
    val seconds = secondsState.intValue
    val countdown = when (seconds) {
        1 -> t("player.up_next_in_1_second")
        0 -> t("player.next_episode_loading")
        else -> t("player.up_next_seconds", seconds)
    }
    Text(
        text = countdown,
        color = Palette.Text,
        style = MaterialTheme.typography.labelLarge,
        fontWeight = FontWeight.SemiBold,
        modifier = modifier,
    )
}

@Composable
private fun UpNextOverlay(
    seasonNumber: Int?,
    episode: EpisodeItem,
    thumbnail: String?,
    secondsState: IntState,
    onPlayNow: () -> Unit,
    onCancel: () -> Unit,
    previewFocus: FocusRequester,
    cancelFocus: FocusRequester,
) {
    val shape = UpNextCardShape
    val heading = remember(episode.number, episode.title, I18n.effectiveLanguage) {
        episode.title.ifBlank { t("media.episode", episode.number) }
    }
    val episodeLine = remember(episode.number, seasonNumber, I18n.effectiveLanguage) {
        val season = seasonNumber
        if (season != null && season > 0) {
            t("media.season_episode", season, episode.number)
        } else {
            t("media.episode", episode.number)
        }
    }
    Box(
        Modifier.fillMaxSize().background(Palette.Deep.copy(alpha = 0.32f)),
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 24.dp, bottom = 24.dp)
                .width(360.dp),
        ) {
            UpNextCountdownText(
                secondsState = secondsState,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            Box(
                Modifier.directionKeyHandler { key ->
                    when (key) {
                        Key.DirectionDown -> {
                            runCatching { cancelFocus.requestFocus() }
                            true
                        }

                        Key.DirectionUp, Key.DirectionLeft, Key.DirectionRight -> true
                        else -> false
                    }
                }
            ) {
                TvClickable(
                    onClick = onPlayNow,
                    modifier = Modifier.fillMaxWidth(),
                    focusRequester = previewFocus,
                ) { focused ->
                    val scale = animateFloatAsState(
                        targetValue = if (focused) 1.02f else 1f,
                        animationSpec = UpNextScaleSpec,
                        label = "upNextScale",
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .graphicsLayer {
                                scaleX = scale.value
                                scaleY = scale.value
                            }
                            .clip(shape)
                            .background(Palette.Card)
                            .border(
                                width = if (focused) 3.dp else 1.dp,
                                color = if (focused) Palette.FocusRing else Palette.HairlineStrong,
                                shape = shape,
                            ),
                    ) {
                        CoverImage(
                            model = thumbnail,
                            contentDescription = heading,
                            modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
                            iconSize = 36.dp,
                        )
                        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                            Text(
                                text = heading,
                                color = Palette.Text,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = episodeLine,
                                color = Palette.Secondary,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            Box(
                Modifier
                    .align(Alignment.End)
                    .padding(top = 10.dp)
                    .directionKeyHandler { key ->
                        when (key) {
                            Key.DirectionUp -> {
                                runCatching { previewFocus.requestFocus() }
                                true
                            }

                            Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight -> true
                            else -> false
                        }
                    }
            ) {
                TvClickable(
                    onClick = onCancel,
                    modifier = Modifier.width(48.dp).height(48.dp),
                    focusRequester = cancelFocus,
                ) { focused ->
                    val cancelShape = UpNextCancelShape
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(cancelShape)
                            .background(if (focused) Palette.RaisedHigh else Palette.Card)
                            .border(
                                width = if (focused) 2.dp else 1.dp,
                                color = if (focused) Palette.FocusRing else Palette.HairlineStrong,
                                shape = cancelShape,
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = KawaIcons.Close,
                            contentDescription = t("common.cancel"),
                            tint = if (focused) Palette.Text else Palette.Secondary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }
    }
}


private fun skipLabel(type: String): String = when (type) {
    "intro" -> t("player.skip_intro")
    "recap" -> t("player.skip_recap")
    "preview" -> t("player.skip_preview")
    "credits" -> t("player.skip_credits")
    else -> t("player.skip")
}

@Composable
private fun SkipButton(
    label: String,
    onSkip: () -> Unit,
    focusRequester: FocusRequester,
    onFocusChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    TvClickable(
        onClick = onSkip,
        modifier = modifier,
        focusRequester = focusRequester,
        onFocusChanged = onFocusChanged,
    ) { focused ->
        val shape = SkipButtonShape
        Row(
            modifier = Modifier
                .clip(shape)
                .background(if (focused) Palette.RaisedHigh else Palette.Card.copy(alpha = 0.92f))
                .border(
                    width = if (focused) 2.dp else 1.dp,
                    color = if (focused) Palette.FocusRing else Palette.HairlineStrong,
                    shape = shape,
                )
                .padding(horizontal = 18.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = label,
                color = Palette.Text,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
            )
            Icon(
                imageVector = KawaIcons.ChevronsRight,
                contentDescription = null,
                tint = if (focused) Color.White else Palette.Text,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun SkipDismissButton(
    onDismiss: () -> Unit,
    focusRequester: FocusRequester,
    onFocusChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    TvClickable(
        onClick = onDismiss,
        modifier = modifier,
        focusRequester = focusRequester,
        onFocusChanged = onFocusChanged,
    ) { focused ->
        val shape = SkipButtonShape
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(shape)
                .background(if (focused) Palette.RaisedHigh else Palette.Card.copy(alpha = 0.92f))
                .border(
                    width = if (focused) 2.dp else 1.dp,
                    color = if (focused) Palette.FocusRing else Palette.HairlineStrong,
                    shape = shape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = KawaIcons.Close,
                contentDescription = t("player.skip_hide"),
                tint = if (focused) Color.White else Palette.Text,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun SkipIntroOverlay(
    label: String,
    onSkip: () -> Unit,
    focusRequester: FocusRequester,
    onFocusChanged: (Boolean) -> Unit,
    onDismiss: () -> Unit,
    dismissFocusRequester: FocusRequester,
    onDismissFocusChanged: (Boolean) -> Unit,
    onNavigateUp: () -> Unit,
    onNavigateDown: () -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 28.dp, bottom = 36.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.directionKeyHandler { key ->
                    when (key) {
                        Key.DirectionUp -> {
                            onNavigateUp()
                            true
                        }

                        Key.DirectionDown -> {
                            onNavigateDown()
                            true
                        }

                        Key.DirectionRight -> {
                            runCatching { dismissFocusRequester.requestFocus() }
                            true
                        }

                        Key.DirectionLeft -> true
                        else -> false
                    }
                }
            ) {
                SkipButton(
                    label = label,
                    onSkip = onSkip,
                    focusRequester = focusRequester,
                    onFocusChanged = onFocusChanged,
                )
            }
            Box(
                Modifier.directionKeyHandler { key ->
                    when (key) {
                        Key.DirectionUp -> {
                            onNavigateUp()
                            true
                        }

                        Key.DirectionDown -> {
                            onNavigateDown()
                            true
                        }

                        Key.DirectionLeft -> {
                            runCatching { focusRequester.requestFocus() }
                            true
                        }

                        Key.DirectionRight -> true
                        else -> false
                    }
                }
            ) {
                SkipDismissButton(
                    onDismiss = onDismiss,
                    focusRequester = dismissFocusRequester,
                    onFocusChanged = onDismissFocusChanged,
                )
            }
        }
    }
}
