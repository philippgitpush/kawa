package com.philippgitpush.kawa.ui

import android.os.Handler
import android.view.View
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.border
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import androidx.media3.common.text.CueGroup
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.philippgitpush.kawa.data.SubtitleLine
import com.philippgitpush.kawa.data.t
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.math.ceil

@Composable
internal fun SubtitleOverlay(exo: ExoPlayer, lines: List<SubtitleLine>, delaySeconds: Int) {
    if (lines.isEmpty()) return
    var prepared by remember(lines) { mutableStateOf<List<CaptionChange>?>(null) }
    LaunchedEffect(lines) { prepared = subtitleTimeline(lines) }
    val timeline = prepared ?: return
    if (timeline.isEmpty()) return
    var caption by remember(exo, timeline, delaySeconds) { mutableStateOf("") }

    DisposableEffect(exo, timeline, delaySeconds) {
        val handler = Handler(exo.applicationLooper)
        val delayMs = delaySeconds * 1000L
        val starts = object : AbstractList<Long>() {
            override val size: Int get() = timeline.size
            override fun get(index: Int): Long = timeline[index].timeMs
        }
        val listener = object : Player.Listener, Runnable {
            override fun onEvents(player: Player, events: Player.Events) = run()

            override fun run() {
                handler.removeCallbacks(this)
                val position = exo.currentPosition - delayMs
                val index = cueIndex(starts, position)
                caption = timeline.getOrNull(index)?.text.orEmpty()

                if (!exo.isPlaying) return
                val next = timeline.getOrNull(index + 1) ?: return
                val waitMs = ceil((next.timeMs.toDouble() - position) / exo.playbackParameters.speed)
                handler.postDelayed(this, waitMs.toLong().coerceIn(32L, 60_000L))
            }
        }
        exo.addListener(listener)
        listener.run()
        onDispose {
            exo.removeListener(listener)
            handler.removeCallbacks(listener)
        }
    }

    CaptionText(caption)
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun PlayerSubtitleOverlay(exo: ExoPlayer, playerViewRef: Array<PlayerView?>) {
    var caption by remember(exo) { mutableStateOf("") }
    DisposableEffect(exo, playerViewRef) {
        val listener = object : Player.Listener {
            override fun onCues(cueGroup: CueGroup) {
                val cues = cueGroup.cues
                // Let Media3 place bitmap cues, including any text in the same group.
                val native = cues.any { it.bitmap != null }
                playerViewRef[0]?.subtitleView?.visibility = if (native) View.VISIBLE else View.INVISIBLE
                caption = if (native) "" else cues.mapNotNull { it.text }.joinToString("\n")
            }
        }
        exo.addListener(listener)
        listener.onCues(exo.currentCues)
        onDispose {
            exo.removeListener(listener)
            playerViewRef[0]?.subtitleView?.visibility = View.INVISIBLE
        }
    }
    CaptionText(caption)
}

@Composable
private fun CaptionText(caption: String) {
    if (caption.isBlank()) return
    Box(
        modifier = Modifier.fillMaxSize().padding(bottom = 32.dp),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Box(Modifier.fillMaxWidth(0.9f), contentAlignment = Alignment.Center) {
            Text(
                text = caption,
                modifier = Modifier
                    .background(Color.Black.copy(alpha = 0.88f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                color = Color.White,
                fontSize = 22.sp,
                lineHeight = 28.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                softWrap = true,
                maxLines = 6,
            )
        }
    }
}

// Change times are strictly increasing. Before the first change there is no caption.
internal fun cueIndex(starts: List<Long>, timeMs: Long): Int {
    val match = starts.binarySearch(timeMs)
    return if (match >= 0) match else -match - 2
}

private data class CaptionChange(val timeMs: Long, val text: String)

// Collapse simultaneous starts and ends so a seek needs just one lookup, even for overlapping cues.
private suspend fun subtitleTimeline(lines: List<SubtitleLine>): List<CaptionChange> =
    withContext(Dispatchers.Default) {
        val changes = sortedMapOf<Long, MutableList<Int>>()
        val cues = ArrayList<SubtitleLine>()
        for (line in lines) {
            ensureActive()
            if (line.endMs <= line.startMs || line.text.take(MAX_CAPTION_CHARS).isBlank()) continue
            val index = cues.size
            cues.add(line)
            changes.getOrPut(line.startMs) { mutableListOf() }.add(index)
            changes.getOrPut(line.endMs) { mutableListOf() }.add(index)
        }
        val active = linkedSetOf<Int>()
        val result = ArrayList<CaptionChange>()
        val text = StringBuilder(MAX_CAPTION_CHARS)
        for ((time, indices) in changes) {
            for (index in indices) {
                ensureActive()
                if (cues[index].startMs == time) active.add(index) else active.remove(index)
            }
            // Stop before copying hidden cues, even if thousands overlap.
            text.clear()
            for (index in active) {
                if (text.isNotEmpty()) text.append('\n')
                val cue = cues[index].text
                val count = minOf(cue.length, MAX_CAPTION_CHARS - text.length)
                text.append(cue, 0, count)
                if (text.length == MAX_CAPTION_CHARS) {
                    if (text.last().isHighSurrogate()) text.deleteCharAt(text.lastIndex)
                    break
                }
            }
            if (!result.lastOrNull()?.text.orEmpty().contentEquals(text)) {
                result.add(CaptionChange(time, text.toString()))
            }
        }
        result
    }

private const val MAX_CAPTION_CHARS = 512

@Composable
internal fun SubtitleDelayControls(seconds: Int, onChange: (Int) -> Unit) {
    val offset = if (seconds > 0) "+${seconds}s" else "${seconds}s"
    val earlier = t("player.sub_earlier")
    val reset = "${t("player.sub_delay")}: $offset. ${t("player.sub_reset")}"
    val later = t("player.sub_later")

    Text(
        t("player.sub_delay"), color = Palette.Secondary, style = MaterialTheme.typography.bodySmall,
        modifier = Modifier.padding(start = 12.dp, top = 14.dp, bottom = 6.dp)
    )
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        DelayButton("−", earlier, Modifier.weight(1f)) { onChange(seconds - 1) }
        DelayButton(offset, reset, Modifier.weight(1.3f)) { onChange(0) }
        DelayButton("+", later, Modifier.weight(1f)) { onChange(seconds + 1) }
    }
}

@Composable
private fun DelayButton(
    title: String, description: String, modifier: Modifier, onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(10.dp)
    TvClickable(onClick = onClick, modifier = modifier.semantics { contentDescription = description }) { focused ->
        Box(
            modifier = Modifier.fillMaxWidth()
                .background(Palette.RaisedHigh, shape)
                .then(if (focused) Modifier.border(2.dp, Palette.FocusRing, shape) else Modifier)
                .padding(vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(title, color = Palette.Text, fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}
