package com.philippgitpush.kawa.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.philippgitpush.kawa.data.RequestOverlayPrefs
import com.philippgitpush.kawa.data.RequestStats
import com.philippgitpush.kawa.data.t
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale

private const val REQUEST_OVERLAY_WIDTH_DP = 360

private val HudText = Color(0xFFE8F4FF)
private val HudMuted = Color(0xFF9FB3C8)
private val HudPanel = Color(0xD9000000)
private val HudBorder = Color(0x33FFFFFF)
private val HudTile = Color(0x1AFFFFFF)
private val OkColor = Color(0xFF6FE0D0)
private val DeniedColor = Color(0xFFEF5B5B)
private val ErrorColor = Color(0xFFF2C66D)

/**
 * Non-interactive request-stats HUD, toggled from Settings → Debug. Shows global OK/denied/error
 * counters and the busiest hosts for all OkHttp traffic (sources, APIs, images and media).
 */
@Composable
fun RequestOverlayHost() {
    // Read the toggle off the main thread; flip to enabled reactively if it was persisted on.
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) { runCatching { RequestOverlayPrefs.load() } }
    }
    if (!RequestOverlayPrefs.enabled.value) return

    val lifecycleOwner = LocalLifecycleOwner.current
    var resumed by remember {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    DisposableEffect(lifecycleOwner) {
        val lifecycle = lifecycleOwner.lifecycle
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> resumed = true
                Lifecycle.Event.ON_PAUSE -> resumed = false
                else -> {}
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    var snapshot by remember { mutableStateOf(RequestStats.snapshot()) }
    LaunchedEffect(resumed) {
        if (!resumed) return@LaunchedEffect
        while (true) {
            snapshot = RequestStats.snapshot()
            delay(350L)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 34.dp)
            .padding(top = 24.dp, bottom = 24.dp),
        contentAlignment = Alignment.TopStart,
    ) {
        Column(
            modifier = Modifier
                .width(REQUEST_OVERLAY_WIDTH_DP.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(HudPanel)
                .border(1.dp, HudBorder, RoundedCornerShape(8.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "KAWA REQUESTS",
                    color = HudText,
                    fontFamily = PlexSans,
                    fontSize = 11.sp,
                    lineHeight = 13.sp,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "OK / DENY / ERR",
                    color = HudMuted,
                    fontFamily = PlexSans,
                    fontSize = 8.sp,
                    lineHeight = 10.sp,
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                RequestTile("OK", snapshot.ok.toString(), OkColor, Modifier.weight(1f))
                RequestTile("DENIED", snapshot.denied.toString(), DeniedColor, Modifier.weight(1f))
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                RequestTile("TOTAL", snapshot.total.toString(), HudText, Modifier.weight(1f))
                RequestTile("ERR", snapshot.errors.toString(), ErrorColor, Modifier.weight(1f))
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = String.format(
                    Locale.US,
                    "Rate %.1f%% · Live %d · %d Hosts",
                    snapshot.ratePercent,
                    snapshot.inFlight,
                    snapshot.hostCount,
                ),
                color = HudText,
                fontFamily = PlexSans,
                fontSize = 10.sp,
                lineHeight = 13.sp,
            )
            val lastDeniedHost = snapshot.lastDeniedHost
            val lastDeniedCode = snapshot.lastDeniedCode
            if (lastDeniedHost != null && lastDeniedCode != null) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = t("request_overlay.last_denied", lastDeniedHost, lastDeniedCode),
                    color = DeniedColor.copy(alpha = 0.9f),
                    fontFamily = PlexSans,
                    fontSize = 9.sp,
                    lineHeight = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (snapshot.hosts.isEmpty()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = t("request_overlay.no_requests"),
                    color = HudMuted,
                    fontFamily = PlexSans,
                    fontSize = 9.sp,
                    lineHeight = 12.sp,
                )
            } else {
                Spacer(Modifier.height(5.dp))
                snapshot.hosts.forEach { host ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = host.host,
                            color = HudText,
                            fontFamily = PlexSans,
                            fontSize = 10.sp,
                            lineHeight = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "${host.ok} / ${host.denied} / ${host.errors}",
                            color = when {
                                host.denied > 0 -> DeniedColor
                                host.errors > 0 -> ErrorColor
                                else -> HudText
                            },
                            fontFamily = PlexSans,
                            fontSize = 10.sp,
                            lineHeight = 13.sp,
                            textAlign = TextAlign.End,
                            maxLines = 1,
                            modifier = Modifier.width(104.dp),
                        )
                    }
                }
                if (snapshot.hostCount > snapshot.hosts.size) {
                    Text(
                        text = t("request_overlay.more_hosts", snapshot.hostCount - snapshot.hosts.size),
                        color = HudMuted,
                        fontFamily = PlexSans,
                        fontSize = 9.sp,
                        lineHeight = 12.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun RequestTile(
    title: String,
    value: String,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(5.dp))
            .background(HudTile)
            .padding(horizontal = 6.dp, vertical = 4.dp),
    ) {
        Text(
            text = title,
            color = HudMuted,
            fontFamily = PlexSans,
            fontSize = 8.sp,
            lineHeight = 10.sp,
        )
        Spacer(Modifier.height(1.dp))
        Text(
            text = value,
            color = color,
            fontFamily = PlexSans,
            fontSize = 15.sp,
            lineHeight = 17.sp,
        )
    }
}
