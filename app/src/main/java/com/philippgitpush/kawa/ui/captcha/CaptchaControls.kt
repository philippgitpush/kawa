package com.philippgitpush.kawa.ui

import android.graphics.Bitmap
import android.webkit.WebView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas as ComposeCanvas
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.philippgitpush.kawa.data.CaptchaState
import com.philippgitpush.kawa.data.StreamServer
import com.philippgitpush.kawa.data.t

@Composable
internal fun rememberQrBitmap(text: String, enabled: Boolean): ImageBitmap? = remember(text, enabled) {
    if (!enabled) return@remember null
    runCatching {
        val size = 512
        val hints = mapOf(
            EncodeHintType.MARGIN to 0,
            EncodeHintType.CHARACTER_SET to "UTF-8",
        )
        val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, hints)
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(size * size)
        for (y in 0 until size) {
            val offset = y * size
            for (x in 0 until size) {
                pixels[offset + x] =
                    if (matrix.get(x, y)) android.graphics.Color.BLACK else android.graphics.Color.WHITE
            }
        }
        bitmap.setPixels(pixels, 0, size, 0, 0, size, size)
        bitmap.asImageBitmap()
    }.getOrNull()
}

@Composable
internal fun CaptchaContentLayout(
    portrait: Boolean,
    showManual: Boolean,
    content: @Composable () -> Unit,
) {
    // Moving the content between layouts keeps the session WebView alive on rotation.
    val currentContent by rememberUpdatedState(content)
    val movable = remember { movableContentOf { currentContent() } }
    if (portrait) {
        Column(
            modifier = Modifier.fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = LocalBottomNavigationInset.current)
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(
                if (showManual) 16.dp else 0.dp, Alignment.CenterVertically,
            ),
        ) { movable() }
    } else {
        Row(
            modifier = Modifier.padding(vertical = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (showManual) 86.dp else 0.dp),
        ) { movable() }
    }
}

@Composable
internal fun CaptchaSourcePicker(
    options: List<StreamServer>,
    onSelect: (StreamServer) -> Unit,
    onDismiss: () -> Unit,
) {
    val portrait = isHandheldPortrait()
    val firstFocus = remember { FocusRequester() }
    val backFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { requestFocusNow(firstFocus, attempts = 20) }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        ProvideKawaDensity {
            ModalBackdrop(
                onDismiss = onDismiss,
                scrimColor = Palette.Deep.copy(alpha = 0.82f),
                contentAlignment = Alignment.Center,
            ) { panelModifier ->
                Column(
                    modifier = panelModifier
                        .then(
                            if (portrait) Modifier.safeDrawingPadding().padding(16.dp).width(560.dp)
                            else Modifier.width(560.dp)
                        )
                        .clip(RoundedCornerShape(16.dp))
                        .background(Palette.Card)
                        .border(1.dp, Palette.HairlineStrong, RoundedCornerShape(16.dp))
                        .padding(24.dp),
                ) {
                    Text(
                        text = t("captcha.choose_source"),
                        color = Palette.Text,
                        style = MaterialTheme.typography.headlineSmall,
                    )
                    Spacer(Modifier.height(14.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 420.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        options.forEachIndexed { index, server ->
                            TvClickable(
                                onClick = { onSelect(server) },
                                modifier = Modifier.fillMaxWidth(),
                                focusRequester = if (index == 0) firstFocus else null,
                            ) { focused ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (focused) Palette.RaisedHigh else Palette.Card)
                                        .border(
                                            width = if (focused) 2.dp else 1.dp,
                                            color = if (focused) Palette.AccentHigh else Palette.HairlineStrong,
                                            shape = RoundedCornerShape(8.dp),
                                        )
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            text = server.displayLabel,
                                            color = Palette.Text,
                                            style = MaterialTheme.typography.titleMedium,
                                            maxLines = 1,
                                        )
                                        if (server.languageLabel.isNotBlank()) {
                                            Text(
                                                text = server.languageLabel,
                                                color = Palette.Muted,
                                                style = MaterialTheme.typography.bodySmall,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    SecondaryButton(
                        text = t("common.back"),
                        onClick = onDismiss,
                        focusRequester = backFocus,
                    )
                }
            }
        }
    }
}

@Composable
internal fun AutoVerifyPanel(
    pageLoaded: Boolean,
    state: CaptchaState,
) {
    val complete = state is CaptchaState.Success
    val transition = rememberInfiniteTransition(label = "captchaAuto")
    val spin by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "captchaSpin",
    )
    val pulse by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "captchaPulse",
    )
    val pulse2 by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900, delayMillis = 650, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "captchaPulse2",
    )
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = t("captcha.verification_title"),
            color = Palette.Text,
            style = MaterialTheme.typography.headlineMedium,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = t("captcha.provider_requires_captcha"),
            color = Palette.Secondary,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(16.dp))
        Box(Modifier.size(150.dp), contentAlignment = Alignment.Center) {
            ComposeCanvas(Modifier.fillMaxSize()) {
                val c = center
                val minSide = size.minDimension
                drawCircle(
                    color = Palette.AccentHigh.copy(alpha = (1f - pulse) * 0.55f),
                    radius = minSide * (0.34f + 0.20f * pulse),
                    center = c,
                    style = Stroke(width = 2.dp.toPx()),
                )
                drawCircle(
                    color = Palette.Accent.copy(alpha = (1f - pulse2) * 0.4f),
                    radius = minSide * (0.34f + 0.20f * pulse2),
                    center = c,
                    style = Stroke(width = 1.5.dp.toPx()),
                )
                if (!complete) rotate(spin, pivot = c) {
                    val arcSize = Size(minSide * 0.70f, minSide * 0.70f)
                    val arcTopLeft = Offset(c.x - arcSize.width / 2f, c.y - arcSize.height / 2f)
                    drawArc(
                        color = Palette.AccentHigh,
                        startAngle = -90f,
                        sweepAngle = 110f,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round),
                    )
                    drawArc(
                        color = Palette.Accent.copy(alpha = 0.55f),
                        startAngle = 70f,
                        sweepAngle = 55f,
                        useCenter = false,
                        topLeft = arcTopLeft,
                        size = arcSize,
                        style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round),
                    )
                }
                drawCircle(color = Palette.Card, radius = minSide * 0.24f, center = c)
                drawCircle(
                    color = Palette.AccentHigh.copy(alpha = 0.8f),
                    radius = minSide * 0.24f,
                    center = c,
                    style = Stroke(width = 2.dp.toPx()),
                )
            }
            Crossfade(complete, animationSpec = tween(180), label = "verificationIcon") { done ->
                Icon(
                    imageVector = if (done) KawaIcons.Check else KawaIcons.BrandBilibili,
                    contentDescription = null,
                    tint = Palette.AccentHigh,
                    modifier = Modifier.size(42.dp),
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        Text(
            text = when {
                complete -> t("captcha.verification_complete")
                state is CaptchaState.Solving -> t("captcha.captcha_is_being_solved_automatically")
                pageLoaded -> t("captcha.automatic_solving_attempt_in_progress")
                else -> t("captcha.loading_browser")
            },
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            color = Palette.Text,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
        )
    }
}
