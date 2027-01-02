package com.philippgitpush.kawa.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.IntState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.C
import androidx.media3.common.Tracks
import com.philippgitpush.kawa.data.EpisodeItem
import com.philippgitpush.kawa.data.I18n
import com.philippgitpush.kawa.data.OnlineSubtitle
import com.philippgitpush.kawa.data.t

private val SettingsPanelShape = RoundedCornerShape(16.dp)
private val MenuRowShape = RoundedCornerShape(8.dp)
private val UpNextCardShape = RoundedCornerShape(14.dp)
private val UpNextCancelShape = RoundedCornerShape(12.dp)
private val SkipButtonShape = RoundedCornerShape(10.dp)

private val UpNextScaleSpec = tween<Float>(120)

internal data class MenuEntry(
    val id: String,
    val label: String,
    val header: Boolean = false,
    val selected: Boolean = false,
    val hint: String? = null,
    val onClick: (() -> Unit)? = null,
)

@Composable
internal fun NoStreamScreen(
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

internal fun buildMenuEntries(
    servers: List<com.philippgitpush.kawa.data.StreamServer>,
    currentServer: com.philippgitpush.kawa.data.StreamServer,
    trackState: Tracks?,
    textTracks: List<TrackChoice>,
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

        languages.forEach { label ->
            val selected = label == currentServer.languageLabel
            add(MenuEntry("lang_$label", label, selected = selected, onClick = { onSelectLanguage(label) }))
        }
    }
    val text = textTracks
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
internal fun SettingsPanel(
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


            else -> null
        }

        "audio" -> t("player.audio_track_current")
        else -> null
    }
    val visibleEntries = remember(entries, startSection) {
        when (startSection) {
            "lang" -> entries.filter {
                it.id.startsWith("lang_") || it.id.startsWith("audio_") ||
                        it.id == "h_audio"
            }

            "host" -> entries.filter { it.id.startsWith("host_") }
            "audio" -> entries.filter { it.id.startsWith("audio_") }
            "sub" -> entries.filter { it.id.startsWith("sub_") }
            else -> entries
        }
    }
    PlayerMenuPanel(title, visibleEntries, focusRequester, modifier, description, fadeEdges = startSection == "sub") {
        if (startSection == "sub" && visibleEntries.any { it.onClick != null && it.id != "sub_off" }) {
            SubtitleDelayControls(delaySeconds, onDelayChange)
        }
    }
}

@Composable
internal fun PlayerMenuPanel(
    title: String,
    visibleEntries: List<MenuEntry>,
    focusRequester: FocusRequester,
    modifier: Modifier = Modifier,
    description: String? = null,
    fadeEdges: Boolean = false,
    initialFocusId: String? = null,
    footer: @Composable () -> Unit = {},
) {
    val targetId = initialFocusId ?: remember(visibleEntries) {
        visibleEntries.firstOrNull { it.onClick != null && it.selected }?.id
            ?: visibleEntries.firstOrNull { it.onClick != null }?.id
    }

    LaunchedEffect(targetId != null) {
        if (targetId != null) requestFocusNow(focusRequester, attempts = 40)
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
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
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
        val fade = remember(fadeEdges, scroll) {
            if (fadeEdges) Modifier.scrollSoftEdgeFade(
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
        footer()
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
                        modifier = if (isHandheld() || focused) Modifier.basicMarquee(iterations = Int.MAX_VALUE) else Modifier,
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
internal fun UpNextOverlay(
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


internal fun skipLabel(type: String): String = when (type) {
    "intro" -> t("player.skip_intro")
    "recap" -> t("player.skip_recap")
    "preview" -> t("player.skip_preview")
    "credits" -> t("player.skip_credits")
    else -> t("player.skip")
}

@Composable
internal fun SkipButton(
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
internal fun SkipDismissButton(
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
internal fun SkipIntroOverlay(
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
