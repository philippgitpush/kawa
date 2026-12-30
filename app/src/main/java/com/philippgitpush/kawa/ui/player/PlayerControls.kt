package com.philippgitpush.kawa.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.philippgitpush.kawa.data.SkipSegment

private val PlayerControlsScrim = Brush.verticalGradient(
    0f to Palette.Deep.copy(alpha = 0.88f),
    0.16f to Palette.Deep.copy(alpha = 0.50f),
    0.32f to Color.Transparent,
    0.68f to Color.Transparent,
    1f to Palette.Deep.copy(alpha = 0.92f),
)
private val ScrubberShape = RoundedCornerShape(12.dp)

private val ActionPillShape = RoundedCornerShape(10.dp)

private val ButtonScaleSpec = tween<Float>(110)

internal data class PlayerAction(
    val label: String,
    val section: String,
    val icon: ImageVector,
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

@Composable
internal fun PlayerControls(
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
