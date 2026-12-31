package com.philippgitpush.kawa.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.philippgitpush.kawa.data.EpisodeItem
import com.philippgitpush.kawa.data.EpisodeLanguageKind
import com.philippgitpush.kawa.data.ProgressEntry
import com.philippgitpush.kawa.data.localizeSeasonLabel
import com.philippgitpush.kawa.data.t
import java.io.File
import com.philippgitpush.kawa.data.I18n
import java.util.Locale
import java.text.DateFormat
import java.util.Date

private val SeasonShape = RoundedCornerShape(8.dp)
private val EpisodeShape = RoundedCornerShape(10.dp)
private val EpisodeThumbShape = RoundedCornerShape(8.dp)
private val ProviderShape = RoundedCornerShape(5.dp)

@Composable
internal fun SeasonRail(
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
internal fun EpisodeRow(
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
    val providers = remember(episode.providers) { episode.providers.distinct() }
    val visibleProviders = remember(providers, portrait) { providers.take(if (portrait) 1 else 2) }
    val groups = remember(episode.languages) {
        episode.languages.distinctBy { it.kind to it.label }.groupBy { it.kind }
    }
    val resume = progress?.takeIf { !watched && it.positionMs > 4000 }
    val progressFraction = resume?.takeIf { it.durationMs > 0 }?.let {
        (it.positionMs.toFloat() / it.durationMs).coerceIn(0f, 1f)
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
        val rowColor = if (focused) Palette.Raised.copy(alpha = 0.62f) else Color.Transparent
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(rowColor)
                .then(if (focused) Modifier.border(1.dp, Palette.HairlineStrong, shape) else Modifier)
                .padding(horizontal = if (portrait) 0.dp else 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val thumbShape = EpisodeThumbShape
            Box(
                Modifier
                    .then(
                        if (portrait) Modifier.fillMaxWidth(0.32f).aspectRatio(16f / 9f)
                        else Modifier.width(160.dp).height(90.dp)
                    )
                    .clip(thumbShape)
                    .background(Palette.Card)
                    .border(
                        width = if (focused) 2.dp else 1.dp,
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
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.75f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = KawaIcons.Check,
                            contentDescription = t("detail.watched"),
                            tint = Color.White,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
                if (resume != null && !busy) {
                    val elapsed = formatTime(resume.positionMs)
                    val time = if (resume.durationMs > 0) "$elapsed / ${formatTime(resume.durationMs)}" else elapsed
                    Text(
                        time, color = Color.White, style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp)
                            .background(Color.Black.copy(alpha = 0.74f), RoundedCornerShape(4.dp))
                            .padding(horizontal = 5.dp, vertical = 2.dp),
                    )
                }
                if (progressFraction != null) {
                    Box(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(3.dp)
                            .background(Palette.ImageShade),
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth(progressFraction)
                                .height(3.dp)
                                .background(Palette.AccentHigh),
                        )
                    }
                }
            }
            Spacer(Modifier.width(if (portrait) 12.dp else 16.dp))
            Column(Modifier.weight(1f)) {
                val marquee =
                    if (isHandheld() || focused) Modifier.basicMarquee(iterations = Int.MAX_VALUE) else Modifier
                val scheduled = episode.upcoming && episode.releaseAtMs != null
                val showHeading = !episode.upcoming || showNumber || scheduled
                if (showHeading) {
                    Text(
                        text = if (episode.upcoming) t("media.episode", episode.number) else titleText,
                        color = Palette.Text,
                        style = MaterialTheme.typography.titleLarge.copy(fontSize = 18.sp),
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
                    if (showHeading) Spacer(Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (episode.upcoming) {
                            EpisodeBadge(EpisodeScheduleColor, emphasis = true) {
                                Text(
                                    if (scheduled) t("media.episode_upcoming") else episode.title,
                                    color = EpisodeScheduleColor,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            episode.releaseAtMs?.let { release ->
                                val language = I18n.effectiveLanguage
                                val label = remember(release, language) {
                                    DateFormat.getDateTimeInstance(
                                        DateFormat.MEDIUM,
                                        DateFormat.SHORT,
                                        Locale.forLanguageTag(language)
                                    )
                                        .format(Date(release))
                                }
                                EpisodeBadge(EpisodeScheduleColor) {
                                    Text(
                                        label,
                                        color = EpisodeScheduleColor,
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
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
                if (groups.isNotEmpty() || providers.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        (EpisodeLanguageKind.entries + listOf(null)).forEach { kind ->
                            val languages = groups[kind] ?: return@forEach
                            val (icon, role) = when (kind) {
                                EpisodeLanguageKind.AUDIO -> KawaIcons.Speaker to t("detail.badge_audio")
                                EpisodeLanguageKind.SUBTITLES -> KawaIcons.Subtitles to t("detail.badge_subtitles")
                                null -> KawaIcons.Language to t("detail.badge_language")
                            }
                            EpisodeBadge(Palette.Secondary) {
                                Icon(icon, role, Modifier.size(16.dp), tint = Palette.Secondary)
                                languages.forEach { EpisodeFlag(it.flag, it.label) }
                            }
                        }
                        if (providers.isNotEmpty()) {
                            EpisodeBadge(Palette.Secondary) {
                                Icon(KawaIcons.Server, null, Modifier.size(16.dp), tint = Palette.Secondary)
                                Text(
                                    visibleProviders.joinToString(" · "), color = Palette.Secondary,
                                    style = MaterialTheme.typography.labelSmall, maxLines = 1,
                                    modifier = Modifier.weight(1f, fill = false), overflow = TextOverflow.Ellipsis,
                                )
                                val extra = providers.size - visibleProviders.size
                                if (extra > 0) {
                                    Text("+$extra", color = Palette.Text, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private val EpisodeScheduleColor = Color(0xFFFFCF78)

@Composable
private fun EpisodeBadge(
    tint: Color,
    emphasis: Boolean = false,
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit
) {
    Row(
        modifier = Modifier.clip(ProviderShape)
            .background(tint.copy(alpha = if (emphasis) 0.22f else 0.10f))
            .padding(horizontal = 6.dp, vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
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
                model = ImageRequest.Builder(LocalContext.current)
                    .data(model)
                    .crossfade(220)
                    .build(),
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
