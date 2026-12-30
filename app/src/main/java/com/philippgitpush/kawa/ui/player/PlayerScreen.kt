package com.philippgitpush.kawa.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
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
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.source.SingleSampleMediaSource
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
import com.philippgitpush.kawa.data.preferredSubtitle
import com.philippgitpush.kawa.data.subtitleLanguageCode
import com.philippgitpush.kawa.data.subtitleMimeType
import com.philippgitpush.kawa.data.runCatchingSafe
import com.philippgitpush.kawa.data.t
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private sealed interface Phase {
    data object Resolving : Phase
    data object Ready : Phase
    data class Error(val message: String) : Phase
    data class Captcha(val session: CaptchaSession) : Phase
    data class NoStream(val message: String? = null) : Phase
}

private const val RESOLVE_TIMEOUT_MS = 12_000L
private const val PLAYBACK_READY_TIMEOUT_MS = 10_000L

/** An episode plus the season it belongs to, used for cross-season navigation. */
private data class EpisodeTarget(
    val episode: EpisodeItem,
    val seasonId: String,
    val seasonNumber: Int?,
)

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(
    source: Source,
    route: Route.Player,
    onBack: () -> Unit,
    onBackToOverview: () -> Unit,
) {
    if (route.episode?.upcoming == true) {
        LaunchedEffect(route) { onBack() }
        return
    }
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
    val subtitlesByDefault = remember { Store.subtitlesByDefault }
    val subtitleKey = remember(route.media, currentSeasonId, currentEpisode) { Any() }
    val visibleTextTracks = remember(trackState, subtitleLanguages) {
        collectTracks(trackState, C.TRACK_TYPE_TEXT).filter { choice ->
            val code = subtitleLanguageCode(choice.language, choice.label)
            code != null && code in subtitleLanguages
        }
    }
    var autoSubtitleApplied by remember(subtitleKey, currentServer) { mutableStateOf(false) }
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
        UiCache.cachedEpisodes(key)?.let { return it }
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
        val curEpisodes = loadEpisodesFor(curSid).filterNot { it.upcoming }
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
            if (isRegularSeason(season.number, season.number != 0 && source.isExtrasSeason(season.id, season.label))) {
                val eps = loadEpisodesFor(season.id).filterNot { it.upcoming }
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
            val subtitleConfigs = stream.subtitles.mapNotNull { sub ->
                val code = subtitleLanguageCode(sub.language, sub.label)
                if (code == null || code !in subtitleLanguages) return@mapNotNull null
                MediaItem.SubtitleConfiguration.Builder(Uri.parse(sub.url))
                    .setMimeType(subtitleMimeType(sub.url))
                    .setLanguage(code)
                    .setLabel(sub.label)
                    .build()
            }
            val item = builder.build()
            val mainSource = if (stream.isHls) {
                HlsMediaSource.Factory(dsf)
                    .setAllowChunklessPreparation(true)
                    .createMediaSource(item)
            } else {
                ProgressiveMediaSource.Factory(dsf).createMediaSource(item)
            }
            val mediaSource = if (subtitleConfigs.isEmpty()) {
                mainSource
            } else {
                val singleFactory = SingleSampleMediaSource.Factory(dsf)
                val subtitles = subtitleConfigs.map { singleFactory.createMediaSource(it, C.TIME_UNSET) }
                MergingMediaSource(mainSource, *subtitles.toTypedArray())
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
        if (target.episode.upcoming) return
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
    LaunchedEffect(controlsVisible, menuOpen, phase, scrubbing, ui.isPlaying) {
        if (!controlsVisible || menuOpen || phase !is Phase.Ready || scrubbing) return@LaunchedEffect
        while (ui.isPlaying) {
            val remaining = 4500L - (System.currentTimeMillis() - lastInteraction[0])
            if (remaining <= 0L) {
                controlsVisible = false
                controlsFocused = false
                if (!upNextVisible && !skipOverlayVisible && !ended) {
                    scope.launch { requestFocusNow(rootFocus, attempts = 20) }
                }
                break
            }
            delay(remaining)
        }
    }

    LaunchedEffect(controlsVisible, menuOpen, upNextVisible, nextLoading) {
        if (!controlsVisible || menuOpen || upNextVisible || nextLoading) controlsFocused = false
    }

    LaunchedEffect(phase, currentServer, visibleTextTracks, onlineTracks, subtitlesByDefault) {
        if (!subtitlesByDefault || autoSubtitleApplied || phase !is Phase.Ready) return@LaunchedEffect
        val language = I18n.effectiveLanguage
        val track = visibleTextTracks.preferredSubtitle(language) { subtitleLanguageCode(it.language, it.label) }
        if (track != null) {
            selectText(track)
        } else {
            val pick = onlineTracks.preferredSubtitle(language) { it.language } ?: return@LaunchedEffect
            selectText(null)
            onlineChoice = pick
        }
        autoSubtitleApplied = true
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
        if (phase is Phase.Ready) {
            if (onlineChoice != null) {
                SubtitleOverlay(exo, captions, subtitleDelay)
            } else if (!textDisabled) {
                PlayerSubtitleOverlay(exo, playerViewRef)
            }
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
                    val hasTextTracks = visibleTextTracks.isNotEmpty() || onlineTracks.isNotEmpty()
                    val selectedTextLabel =
                        onlineChoice?.language?.uppercase() ?: remember(visibleTextTracks, textDisabled) {
                            if (!textDisabled) visibleTextTracks.firstOrNull { it.selected }?.label else null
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
                            currentServers, currentServer, trackState, visibleTextTracks, textDisabled,
                            I18n.effectiveLanguage, subtitleKey, onlineChoice, onlineTracks, subtitleStatus
                        ) {
                            buildMenuEntries(
                                servers = currentServers,
                                currentServer = currentServer,
                                trackState = trackState,
                                textTracks = visibleTextTracks,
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
                                    autoSubtitleApplied = true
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
                                    autoSubtitleApplied = true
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
                subtitleView?.visibility = android.view.View.INVISIBLE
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
