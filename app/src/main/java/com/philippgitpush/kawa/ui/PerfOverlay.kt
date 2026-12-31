package com.philippgitpush.kawa.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.philippgitpush.kawa.data.I18n
import com.philippgitpush.kawa.data.PerfOverlayPrefs
import com.philippgitpush.kawa.data.PerfSampler
import com.philippgitpush.kawa.data.PerfSnapshot
import com.philippgitpush.kawa.data.t
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale

private const val HISTORY_SIZE = 44
private const val OVERLAY_WIDTH_DP = 384

private val HudText = Color(0xFFE8F4FF)
private val HudMuted = Color(0xFF9FB3C8)
private val HudPanel = Color(0xD9000000)
private val HudBorder = Color(0x33FFFFFF)
private val HudTile = Color(0x1AFFFFFF)
private val FpsColor = Color(0xFF6FE0D0)
private val FrameColor = Color(0xFFF2C66D)
private val CpuColor = Color(0xFF57B8F2)
private val RamColor = Color(0xFFB2A4F5)

private data class HudHistory(
    val fps: List<Float> = emptyList(),
    val frame: List<Float> = emptyList(),
    val cpu: List<Float> = emptyList(),
    val ram: List<Float> = emptyList(),
)

private data class HudFrame(
    val snapshot: PerfSnapshot = PerfSnapshot(),
    val history: HudHistory = HudHistory(),
)

private fun List<Float>.plusSample(value: Float): List<Float> =
    if (size >= HISTORY_SIZE) drop(size - HISTORY_SIZE + 1) + value else this + value

/**
 * Non-interactive gamer-style perf HUD. Reactively shown/hidden via [PerfOverlayPrefs].
 * Draws above all screens (including the player) but has no focusable or clickable modifiers,
 * so D-pad focus and touches pass straight through to the app underneath.
 */
@Composable
fun PerfOverlayHost() {
    // Read the toggle off the main thread; flip to enabled reactively if it was persisted on.
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { runCatching { PerfOverlayPrefs.load() } }
    }
    if (!PerfOverlayPrefs.enabled.value) return

    val context = LocalContext.current
    val view = LocalView.current
    val activity = remember(context) { context.findActivity() }
    val sampler = remember(activity) { PerfSampler(context.applicationContext, activity) }
    val lifecycleOwner = LocalLifecycleOwner.current
    var resumed by remember {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }

    // Only sample while the screen is actually resumed: no Choreographer/FrameMetrics work in background.
    DisposableEffect(lifecycleOwner, sampler) {
        val lifecycle = lifecycleOwner.lifecycle
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    sampler.start()
                    resumed = true
                }

                Lifecycle.Event.ON_PAUSE -> {
                    resumed = false
                    sampler.stop()
                }

                else -> {}
            }
        }
        lifecycle.addObserver(observer)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) sampler.start()
        onDispose {
            lifecycle.removeObserver(observer)
            sampler.stop()
        }
    }

    var hud by remember { mutableStateOf(HudFrame()) }
    LaunchedEffect(sampler, resumed) {
        if (!resumed) return@LaunchedEffect
        while (true) {
            val s = sampler.snapshot()
            val previous = hud.history
            hud = HudFrame(
                snapshot = s,
                history = HudHistory(
                    fps = previous.fps.plusSample(s.recentFps),
                    frame = previous.frame.plusSample(s.recentFrameMs),
                    cpu = previous.cpu.plusSample(s.appCpuPercent),
                    ram = previous.ram.plusSample(s.pssMb.toFloat()),
                ),
            )
            delay(1_000L)
        }
    }
    val snapshot = hud.snapshot
    val history = hud.history

    val deviceLines = remember(context, view, I18n.effectiveLanguage) {
        val dm = context.resources.displayMetrics
        val refresh = runCatching { view.display?.refreshRate }
            .getOrNull()
            ?.takeIf { it > 1f } ?: 60f
        buildString {
            append("Display ").append(dm.widthPixels).append('x').append(dm.heightPixels)
            append(" @").append(dm.densityDpi).append("dpi ")
            append(String.format(Locale.US, "%.1f", refresh)).append("Hz\n")
            append(t("perf_overlay.device_prefix"))
            append(Build.MANUFACTURER).append(' ').append(Build.MODEL.take(24))
            append(" · Android ").append(Build.VERSION.RELEASE)
            append(" (API ").append(Build.VERSION.SDK_INT).append(')')
        }
    }

    val details = remember(snapshot, deviceLines, I18n.effectiveLanguage) {
        formatDetails(snapshot, deviceLines)
    }
    val fpsMax = remember(history.fps) {
        maxOf(60f, (history.fps.maxOrNull() ?: 0f) * 1.08f)
    }
    val frameMax = remember(history.frame) {
        maxOf(33.4f, ((history.frame.maxOrNull() ?: 0f) * 1.1f).coerceAtMost(120f))
    }
    val ramMax = remember(history.ram) {
        maxOf(64f, (history.ram.maxOrNull() ?: 0f) * 1.15f)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 34.dp)
            .padding(top = 24.dp, bottom = 24.dp),
        contentAlignment = Alignment.TopEnd,
    ) {
        Column(
            modifier = Modifier
                .width(OVERLAY_WIDTH_DP.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(HudPanel)
                .border(1.dp, HudBorder, RoundedCornerShape(8.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp),
        ) {
            Text(
                text = "KAWA PERF",
                color = HudText,
                fontFamily = PlexSans,
                fontSize = 11.sp,
                lineHeight = 13.sp,
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MetricTile(
                    title = "FPS",
                    value = fmt1(snapshot.recentFps),
                    values = history.fps,
                    maxValue = fpsMax,
                    color = FpsColor,
                    modifier = Modifier.weight(1f),
                )
                MetricTile(
                    title = "FRAME",
                    value = fmt1(snapshot.recentFrameMs) + "ms",
                    values = history.frame,
                    maxValue = frameMax,
                    color = FrameColor,
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MetricTile(
                    title = "CPU APP",
                    value = fmt1(snapshot.appCpuPercent) + "%",
                    values = history.cpu,
                    maxValue = 100f,
                    color = CpuColor,
                    modifier = Modifier.weight(1f),
                )
                MetricTile(
                    title = "RAM PSS",
                    value = snapshot.pssMb.toString() + "MB",
                    values = history.ram,
                    maxValue = ramMax,
                    color = RamColor,
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = details,
                color = HudText,
                fontFamily = PlexSans,
                fontSize = 10.sp,
                lineHeight = 13.sp,
            )
        }
    }
}

@Composable
private fun MetricTile(
    title: String,
    value: String,
    values: List<Float>,
    maxValue: Float,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(5.dp))
            .background(HudTile)
            .padding(horizontal = 6.dp, vertical = 4.dp),
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = title,
                color = HudMuted,
                fontFamily = PlexSans,
                fontSize = 8.sp,
                lineHeight = 10.sp,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = value,
                color = HudText,
                fontFamily = PlexSans,
                fontSize = 10.sp,
                lineHeight = 12.sp,
            )
        }
        Spacer(Modifier.height(3.dp))
        Sparkline(
            values = values,
            maxValue = maxValue,
            color = color,
            modifier = Modifier.fillMaxWidth().height(22.dp),
        )
    }
}

@Composable
private fun Sparkline(
    values: List<Float>,
    maxValue: Float,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val path = remember { Path() }
    val fill = remember { Path() }
    val fillColor = remember(color) { color.copy(alpha = 0.16f) }
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas
        // Baseline and a faint 50% guide line so scale changes are readable.
        drawLine(Color(0x26FFFFFF), Offset(0f, h - 0.5f), Offset(w, h - 0.5f), strokeWidth = 1.dp.toPx())
        drawLine(Color(0x14FFFFFF), Offset(0f, h * 0.5f), Offset(w, h * 0.5f), strokeWidth = 1.dp.toPx())
        if (values.size < 2) return@Canvas
        val safeMax = maxValue.coerceAtLeast(0.001f)
        val stepX = w / (values.size - 1).toFloat()
        val topPad = 1.dp.toPx()
        path.reset()
        fill.reset()
        values.forEachIndexed { index, raw ->
            val x = index * stepX
            val norm = (raw / safeMax).coerceIn(0f, 1f)
            val y = h - topPad - norm * (h - topPad * 2f)
            if (index == 0) {
                path.moveTo(x, y)
                fill.moveTo(x, h)
                fill.lineTo(x, y)
            } else {
                path.lineTo(x, y)
                fill.lineTo(x, y)
            }
        }
        fill.lineTo(w, h)
        fill.close()
        drawPath(fill, color = fillColor)
        drawPath(path, color = color, style = Stroke(width = 1.5.dp.toPx()))
    }
}

private fun formatDetails(s: PerfSnapshot, deviceLines: String): String {
    val sb = StringBuilder(512)
    if (s.frameSamples > 0) {
        sb.append("Ø ").append(fmt1(s.fps)).append(" fps · avg ")
            .append(fmt1(s.avgFrameMs)).append("ms · max ")
            .append(fmt1(s.maxFrameMs)).append("ms\n")
        sb.append("Jank ").append(s.jankCount)
            .append(" (").append(fmt1(s.jankPercent)).append("%) / ")
            .append(s.frameSamples).append("f\n")
    } else {
        sb.append("Frames --\n")
    }
    if (s.fmSamples > 0) {
        sb.append("Frame ").append(fmt1(s.fmTotalMs)).append("ms · UI ")
            .append(fmt1(s.fmUiMs)).append(" · Render ")
            .append(fmt1(s.fmRenderMs)).append("ms\n")
    }
    sb.append("Sys CPU ")
    if (s.deviceCpuPercent >= 0f) {
        sb.append(fmt1(s.deviceCpuPercent)).append("%")
    } else {
        sb.append("n/a")
    }
    if (s.coreLoads.isNotEmpty()) {
        sb.append(t("perf_overlay.cores"))
        for (v in s.coreLoads) sb.append(' ').append(v.toInt())
    }
    sb.append('\n')
    sb.append("Java ").append(s.heapUsedMb).append('/').append(s.heapMaxMb).append("MB")
    sb.append(" · Nat ").append(s.nativePssMb).append("MB\n")
    if (s.totalRamMb > 0) {
        sb.append(t("perf_overlay.free_ram_prefix")).append(s.availRamMb).append('/').append(s.totalRamMb)
            .append("MB\n")
    }
    if (s.coilMemUsedMb >= 0 || s.coilDiskUsedMb >= 0) {
        sb.append("Coil")
        if (s.coilMemUsedMb >= 0) {
            sb.append(" mem ").append(s.coilMemUsedMb).append('/').append(s.coilMemMaxMb).append("MB")
        }
        if (s.coilDiskUsedMb >= 0) {
            sb.append(" disk ").append(s.coilDiskUsedMb).append('/').append(s.coilDiskMaxMb).append("MB")
        }
        sb.append('\n')
    }
    val gpu = s.gpuRenderer
    if (!gpu.isNullOrBlank()) {
        val shortGpu = if (gpu.length > 40) gpu.take(39) + "…" else gpu
        sb.append("GL ").append(shortGpu).append("\n")
    }
    sb.append(deviceLines)
    return sb.toString().trimEnd()
}

private fun fmt1(v: Float): String = String.format(Locale.US, "%.1f", v)

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
