package com.philippgitpush.kawa.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Build

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.MotionEvent
import android.view.PixelCopy
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.runtime.key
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
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import kotlin.math.roundToInt
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.key.Key


import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.philippgitpush.kawa.data.CaptchaFrame
import com.philippgitpush.kawa.data.CaptchaRemote
import com.philippgitpush.kawa.data.CaptchaRemoteControl
import com.philippgitpush.kawa.data.CaptchaBroker
import com.philippgitpush.kawa.data.CaptchaSession
import com.philippgitpush.kawa.data.CaptchaState
import com.philippgitpush.kawa.data.DnsSettings
import com.philippgitpush.kawa.data.ErrorReports
import com.philippgitpush.kawa.data.LocalWebServer
import com.philippgitpush.kawa.data.Net
import com.philippgitpush.kawa.data.Store
import com.philippgitpush.kawa.data.ResolvedStream
import com.philippgitpush.kawa.data.StreamServer
import com.philippgitpush.kawa.data.VoeDecoder
import com.philippgitpush.kawa.data.WebBridge
import com.philippgitpush.kawa.data.Work
import com.philippgitpush.kawa.data.isLocalHost
import com.philippgitpush.kawa.data.isHttpUrl
import com.philippgitpush.kawa.data.isRemoteHttpUrl
import com.philippgitpush.kawa.data.isSafeWebUrl
import com.philippgitpush.kawa.data.localIpAddress
import com.philippgitpush.kawa.data.t
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.URI
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.coroutines.resume

private val EMPTY_BYTES = ByteArray(0)

@Composable
private fun rememberQrBitmap(text: String, enabled: Boolean): ImageBitmap? = remember(text, enabled) {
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

/**
 * Fullscreen captcha handoff. The challenge page runs in a real WebView on the TV (correct IP,
 * cookies, UA and browser JS) and its rendered frames are streamed to the phone page, which
 * forwards taps/scroll/back/reload back to the WebView.
 */
@Composable
fun CaptchaScreen(
    session: CaptchaSession,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
    serverOptions: List<StreamServer> = emptyList(),
    currentServer: StreamServer? = null,
    onSelectServer: ((StreamServer) -> Unit)? = null,
) {
    val portrait = isHandheldPortrait()
    val state by session.state.collectAsState()
    val autoFailed by session.autoFailed.collectAsState()
    var browserFailed by remember(session.id) { mutableStateOf(false) }
    val showManual = !browserFailed && state !is CaptchaState.Success && (autoFailed || state is CaptchaState.Failed)
    val lifecycleOwner = LocalLifecycleOwner.current
    val alternatives = remember(serverOptions, currentServer, onSelectServer) {
        if (onSelectServer == null) emptyList()
        else serverOptions.filter { it != currentServer }
    }
    val switchVisible = alternatives.isNotEmpty() && state !is CaptchaState.Success
    var pickerOpen by remember(session.id) { mutableStateOf(false) }
    val phoneBase = remember(session.id) {
        LocalWebServer.ensureStarted()
        val host = Store.captchaHostOverride ?: localIpAddress()
        "http://$host:${LocalWebServer.port}/c/"
    }
    var phoneCode by remember(session.id) { mutableStateOf("") }
    if (showManual) {
        DisposableEffect(session.id) {
            val code = CaptchaBroker.openPhoneLink(session.id)
            phoneCode = code
            onDispose { CaptchaBroker.closePhoneLink(code) }
        }
    }
    val url = phoneBase + phoneCode
    val qr = rememberQrBitmap(phoneBase + session.id, showManual)
    val cancelFocus = remember { FocusRequester() }
    val retryFocus = remember { FocusRequester() }
    val switchFocus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val contentReturn = LocalContentFocusReturn.current
    val retryVisible = !browserFailed && state is CaptchaState.Failed
    val actionFocuses = buildList {
        if (retryVisible) add(retryFocus)
        if (switchVisible) add(switchFocus)
        add(cancelFocus)
    }
    val retryIndex = actionFocuses.indexOf(retryFocus)
    val switchIndex = actionFocuses.indexOf(switchFocus)
    val cancelIndex = actionFocuses.lastIndex
    var focusedAction by remember { mutableStateOf(cancelIndex) }
    val context = LocalContext.current
    val control = remember(session.id) { WebCaptchaControl() }
    var webView by remember(session.id) { mutableStateOf<WebView?>(null) }
    val previewBounds = remember(session.id) { Rect() }
    var pageLoaded by remember(session.id) { mutableStateOf(false) }

    if (!browserFailed) DisposableEffect(session.id) {
        CaptchaRemote.register(session.id, control)
        onDispose {
            CaptchaRemote.unregister(session.id)
            control.detach()
            WebBridge.remove(session.targetUrl)
        }
    }

    LaunchedEffect(webView, session.id) {
        val wv = webView ?: return@LaunchedEffect
        // Give the page time to render/run its JS, then let the player probe silently.
        delay(1500)
        if (control.webView !== wv) return@LaunchedEffect
        session.requestProbe()
        delay(2200)
        if (control.webView !== wv) return@LaunchedEffect
        session.requestProbe()
        delay(3000)
        if (control.webView !== wv) return@LaunchedEffect
        if (session.state.value is CaptchaState.Pending) session.setAutoFailed(true)
    }

    // Capture the on-screen WebView (portrait 9:16) and publish JPEG frames for the phone.
    LaunchedEffect(webView, session.id, lifecycleOwner) {
        val wv = webView ?: return@LaunchedEffect
        val activity = context.findActivity() ?: return@LaunchedEffect
        val mainHandler = Handler(Looper.getMainLooper())
        val rect = Rect()
        val jpegOut = ByteArrayOutputStream(96 * 1024)
        var frameBitmap: Bitmap? = null
        var lastW = 0
        var lastH = 0
        var tick = 0
        try {
            while (isActive && control.webView === wv) {
                if (!lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                    delay(200)
                    continue
                }
                val started = SystemClock.uptimeMillis()
                val watching = control.hasFrameDemand()
                if (watching) {
                    val w = wv.width
                    val h = wv.height
                    if (w <= 0 || h <= 0) {
                        delay(80)
                        continue
                    }
                    if (frameBitmap == null || lastW != w || lastH != h) {
                        frameBitmap?.recycle()
                        frameBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        lastW = w
                        lastH = h
                    }
                    val bitmap = frameBitmap
                    rect.set(previewBounds)
                    val ok = !rect.isEmpty && captureInto(activity, wv, bitmap, rect, mainHandler)
                    if (ok) {
                        val jpeg = withContext(Work.imageDecodeDispatcher) {
                            jpegOut.reset()
                            if (bitmap.compress(
                                    Bitmap.CompressFormat.JPEG,
                                    62,
                                    jpegOut
                                )
                            ) jpegOut.toByteArray() else null
                        }
                        if (control.webView !== wv) break
                        if (jpeg != null) control.publish(jpeg, w, h)
                    }
                }
                if (control.webView !== wv) break
                val maintenanceEvery = if (watching) 2 else 8
                if (tick % 4 == 0 && syncWebViewCookies(wv, session, control)) {
                    session.requestProbe()
                }
                if (tick % maintenanceEvery == 0) extractWebStreamUrl(wv, session, control)
                tick++
                // Low frame rate keeps slow TVs cool; the remote is for tapping, not video watching.
                val elapsed = SystemClock.uptimeMillis() - started
                delay(if (watching) (520L - elapsed).coerceAtLeast(40L) else 250L)
            }
        } finally {
            frameRunCatching { frameBitmap?.recycle() }
        }
    }

    LaunchedEffect(state, webView) {
        val wv = webView ?: return@LaunchedEffect
        if (control.webView === wv && state is CaptchaState.Solving) syncWebViewCookies(wv, session, control)
    }

    LaunchedEffect(showManual, state, switchVisible, browserFailed) {
        when {
            retryVisible -> {
                focusedAction = retryIndex
                if (!requestFocusNow(retryFocus, attempts = 12)) {
                    focusedAction = cancelIndex
                    requestFocusNow(cancelFocus, attempts = 12)
                }
            }

            else -> {

                focusedAction = cancelIndex
                requestFocusNow(cancelFocus, attempts = 12)
            }
        }
    }

    // The captcha page is modal: if the nav rail is reachable (preview inside Settings), D-pad
    // right must come back to the captcha actions instead of dropping focus.
    SideEffect {

        contentReturn?.onReturnFocus = {
            val target = if (retryVisible) retryFocus else cancelFocus
            focusedAction = actionFocuses.indexOf(target).let { if (it < 0) cancelIndex else it }
            scope.launch { requestFocusNow(target, attempts = 10) }
            true
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Palette.Deep)
            .then(if (portrait) Modifier.safeDrawingPadding() else Modifier)
            .directionKeyHandler { key ->
                when (key) {
                    Key.DirectionLeft, Key.DirectionRight -> {
                        if (switchVisible) {
                            val toSwitch = key == Key.DirectionLeft
                            focusedAction = if (toSwitch) switchIndex else cancelIndex
                            scope.launch {
                                requestFocusNow(if (toSwitch) switchFocus else cancelFocus, attempts = 8)
                            }
                        }
                        true
                    }

                    Key.DirectionUp, Key.DirectionDown -> {
                        if (retryVisible) {
                            val rowFocus = if (switchVisible) switchFocus else cancelFocus
                            val rowIndex = if (switchVisible) switchIndex else cancelIndex
                            if (key == Key.DirectionUp && focusedAction != retryIndex) {
                                focusedAction = retryIndex
                                scope.launch { requestFocusNow(retryFocus, attempts = 8) }
                            } else if (key == Key.DirectionDown && focusedAction == retryIndex) {
                                focusedAction = rowIndex
                                scope.launch { requestFocusNow(rowFocus, attempts = 8) }
                            }
                        }
                        true
                    }

                    else -> false
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        CaptchaContentLayout(portrait = portrait, showManual = showManual) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = if (portrait) Modifier.widthIn(max = 380.dp).fillMaxWidth()
                else Modifier.width(380.dp),
            ) {
                if (browserFailed && state !is CaptchaState.Success) {
                    Text(
                        text = t("captcha.browser_unavailable"),
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        color = Palette.Text,
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center,
                    )
                } else if (!showManual) {
                    AutoVerifyPanel(pageLoaded = pageLoaded, state = state)
                } else {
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
                    Spacer(Modifier.height(8.dp))
                    when (val s = state) {
                        is CaptchaState.Solving -> Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                color = Palette.AccentHigh,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = t("captcha.solving_captcha"),
                                color = Palette.Text,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }

                        else -> Text(
                            text = if (s is CaptchaState.Failed && s.message.isNotBlank()) {
                                t("captcha.auto_solve_failed_reason", s.message)
                            } else {
                                t("captcha.automatic_solving_was_not_possible")
                            },
                            color = Palette.Muted,
                            style = MaterialTheme.typography.bodySmall,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Box(
                        Modifier
                            .size(if (portrait) 112.dp else 176.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.White)
                            .padding(10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (qr != null) {
                            Image(
                                bitmap = qr,
                                contentDescription = "QR-Code",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Text(t("captcha.qr_code_not_available"), color = Color.Black)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = url,
                        color = Palette.Secondary,
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = t("captcha.scan_the_qr_code_or_open_the_link_on_your_phone_solve_the_captch"),
                        color = Palette.Secondary,
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center,
                    )
                    if (state is CaptchaState.Failed) {
                        Spacer(Modifier.height(12.dp))
                        PrimaryButton(
                            t("common.try_again"),
                            onClick = onRetry,
                            focusRequester = retryFocus,
                            onFocusChanged = { if (it) focusedAction = retryIndex },
                        )
                    }
                }

                Spacer(Modifier.height(if (state is CaptchaState.Failed) 10.dp else 14.dp))
                Row(
                    modifier = if (portrait) Modifier.horizontalScroll(rememberScrollState()) else Modifier,
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (switchVisible) {
                        SecondaryButton(
                            text = t("captcha.switch_source"),
                            onClick = { pickerOpen = true },
                            focusRequester = switchFocus,
                            onFocusChanged = { if (it) focusedAction = switchIndex },
                        )
                    }
                    SecondaryButton(
                        text = if (state is CaptchaState.Success) t("common.close") else t("common.cancel"),
                        onClick = onCancel,
                        focusRequester = cancelFocus,
                        onFocusChanged = { if (it) focusedAction = cancelIndex },
                    )
                }
            }

            if (!browserFailed) key(session.id) {
                val previewScale = if (portrait) 1f else 0.68f
                // Keep the WebView measured and running without reserving space in the status row.
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.layout { measurable, constraints ->
                        val gap = if (showManual || portrait) 0 else 86.dp.roundToPx()
                        val preview =
                            measurable.measure(constraints.copy(maxWidth = (constraints.maxWidth - gap).coerceAtLeast(0)))
                        layout(
                            if (showManual) preview.width else 0,
                            if (portrait && !showManual) 0 else preview.height,
                        ) {
                            preview.placeWithLayer(0, 0) { alpha = if (showManual) 1f else 0f }
                        }
                    },
                ) {
                    Text(
                        text = t("captcha.virtual_browser"),
                        color = Palette.Muted,
                        style = MaterialTheme.typography.labelMedium,
                    )
                    Spacer(Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .layout { measurable, constraints ->
                                val browser = measurable.measure(constraints)
                                layout(
                                    (browser.width * previewScale).roundToInt(),
                                    (browser.height * previewScale).roundToInt(),
                                ) {
                                    browser.place(0, 0)
                                }
                            }
                            .then(
                                if (portrait) Modifier.widthIn(max = 320.dp).fillMaxWidth().height(440.dp)
                                else Modifier.fillMaxSize()
                            )
                            .graphicsLayer {
                                scaleX = previewScale
                                scaleY = previewScale
                                transformOrigin = TransformOrigin(0f, 0f)
                            }
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.Black)
                            .border(
                                1.dp,
                                Palette.HairlineStrong,
                                RoundedCornerShape(10.dp),
                            ),
                    ) {
                        AndroidView(
                            factory = { ctx ->
                                FrameLayout(ctx).apply {
                                    runCatching {
                                        val wv = WebView(ctx)
                                        webView = wv
                                        control.webView = wv
                                        addView(wv)
                                        configureCaptchaWebView(
                                            wv, session, control,
                                            onPageState = { pageLoaded = it },
                                            onFailure = {
                                                releaseBrowser(it, control)
                                                webView = null
                                                browserFailed = true
                                            },
                                        )
                                    }.onFailure { error ->
                                        Log.w("KawaCaptcha", "Browser initialization failed", error)
                                        webView?.let { releaseBrowser(it, control) }
                                        webView = null
                                        browserFailed = true
                                    }
                                }
                            },
                            onRelease = { host ->
                                (host.getChildAt(0) as? WebView)?.let { wv ->
                                    host.releaseBrowser(wv, control)
                                    if (webView === wv) webView = null
                                }
                            },
                            modifier = Modifier.fillMaxSize().onGloballyPositioned { coordinates ->
                                // PixelCopy reads window pixels, but remote taps use the unscaled viewport.
                                val bounds = coordinates.boundsInWindow()
                                previewBounds.set(
                                    bounds.left.roundToInt(), bounds.top.roundToInt(),
                                    bounds.right.roundToInt(), bounds.bottom.roundToInt(),
                                )
                            },
                        )
                    }
                }
            }
        }

    }
    if (pickerOpen && alternatives.isNotEmpty() && onSelectServer != null) {
        CaptchaSourcePicker(
            options = alternatives,
            onSelect = { server ->
                pickerOpen = false
                onSelectServer(server)
            },
            onDismiss = { pickerOpen = false },
        )
    }
}

@Composable
private fun CaptchaContentLayout(
    portrait: Boolean,
    showManual: Boolean,
    content: @Composable () -> Unit,
) {
    // Moving the content between layouts keeps the session WebView alive on rotation.
    val currentContent by rememberUpdatedState(content)
    val movable = remember { movableContentOf { currentContent() } }
    if (portrait) {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(if (showManual) 16.dp else 0.dp),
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
private fun CaptchaSourcePicker(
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
private fun AutoVerifyPanel(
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

private val KNOWN_HOSTER_HOSTS = listOf(
    "voe.", "jilliandescribe", "allisonargueworker", "mikaylaarealike",
    "vidmoly", "dood", "playmogo", "dsvplay", "myvidplay", "do7go", "d000d", "vide0.net",
    "filemoon", "byse", "bxpway", "vidsrc", "mp4upload", "streamtape", "mixdrop",
)

private fun isKnownHosterHost(host: String): Boolean {
    val h = host.lowercase()
    return KNOWN_HOSTER_HOSTS.any { h.contains(it) }
}

private fun buildAdBlockJs(targetHost: String): String {
    val hostJson = org.json.JSONObject.quote(targetHost)
    return """
        (function(){
          if (window.__kawaInstalled) return;
          window.__kawaInstalled = true;
          var TARGET = $hostJson;
          function allowed(host) {
            if (!TARGET) return true;
            host = (host || '').toLowerCase();
            if (host === TARGET || host.endsWith('.' + TARGET) || TARGET.endsWith('.' + host)) return true;
            return /(voe\.|jilliandescribe|allisonargueworker|mikaylaarealike|vidmoly|dood|playmogo|dsvplay|myvidplay|do7go|d000d|vide0\.net|filemoon|byse|bxpway|vidsrc|mp4upload|streamtape|mixdrop)/.test(host);
          }
          try { window.open = function(){ return null; }; } catch (e) {}
          try { window.close = function(){}; } catch (e) {}
          function installLayoutCss() {
            try {
              if (document.getElementById('kawa-layout-css')) return;
              var st = document.createElement('style');
              st.id = 'kawa-layout-css';
              var H = window.innerHeight + 'px';
              st.textContent = 'html,body{margin:0!important;padding:0!important;width:100%!important;height:' + H + '!important;min-height:' + H + '!important;background:#000!important;}#videoPlayerWrap,#os_player,#os_player>div,.video-js{width:100%!important;height:' + H + '!important;min-height:' + H + '!important;}';

              (document.head || document.documentElement).appendChild(st);
            } catch (e) {}
          }
          if (document.readyState === 'loading') {
            document.addEventListener('DOMContentLoaded', installLayoutCss);
          } else {
            installLayoutCss();
          }
          document.addEventListener('click', function(e){
            var el = e.target;
            while (el && el !== document.documentElement && el !== document.body) {
              if (el.tagName === 'A' && el.href) {
                try {
                  var u = new URL(el.href, location.href);
                  if (/^https?:$/i.test(u.protocol) && !allowed(u.hostname)) {
                    e.preventDefault(); e.stopPropagation();
                    return false;
                  }
                } catch (err) {}
              }
              el = el.parentElement;
            }
          }, true);
          document.addEventListener('submit', function(e){
            try {
              var f = e.target;
              var act = f && f.action ? new URL(f.action, location.href) : null;
              if (act && /^https?:$/i.test(act.protocol) && !allowed(act.hostname)) {
                e.preventDefault(); e.stopPropagation();
              }
            } catch (err) {}
          }, true);
        })();
    """.trimIndent()
}

private fun FrameLayout.releaseBrowser(wv: WebView, control: WebCaptchaControl) {
    // Invalidate callbacks before removal. A dead renderer cannot navigate to about:blank.
    if (control.webView === wv) control.detach()
    runCatching { removeView(wv) }
    runCatching { wv.destroy() }
}

private fun configureCaptchaWebView(
    wv: WebView,
    session: CaptchaSession,
    control: WebCaptchaControl,
    onPageState: (Boolean) -> Unit,
    onFailure: (WebView) -> Unit,
) {

    // WebView's initial scale is a percentage of physical pixels, not dp.
    wv.setInitialScale((wv.resources.displayMetrics.density * 85f).roundToInt())
    wv.setBackgroundColor(android.graphics.Color.BLACK)
    wv.isFocusable = false
    wv.isFocusableInTouchMode = false
    wv.settings.apply {
        javaScriptEnabled = true
        domStorageEnabled = true
        // Older WebViews still support WebSQL; newer ones may drop the setter.
        android.webkit.WebSettings::class.java.methods
            .firstOrNull { it.name == "setDatabaseEnabled" && it.parameterTypes.singleOrNull() == Boolean::class.javaPrimitiveType }
            ?.invoke(this, true)
        loadsImagesAutomatically = true
        mediaPlaybackRequiresUserGesture = false
        useWideViewPort = true
        loadWithOverviewMode = true
        builtInZoomControls = true
        displayZoomControls = false
        setSupportMultipleWindows(false)
        javaScriptCanOpenWindowsAutomatically = false
        userAgentString = Net.UA
        @Suppress("DEPRECATION")
        allowFileAccess = false
        @Suppress("DEPRECATION")
        allowContentAccess = false
        @Suppress("DEPRECATION")
        allowFileAccessFromFileURLs = false
        @Suppress("DEPRECATION")
        allowUniversalAccessFromFileURLs = false
        setGeolocationEnabled(false)
        @Suppress("DEPRECATION")
        mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
        cacheMode = WebSettings.LOAD_DEFAULT
    }
    runCatching { CookieManager.getInstance().setAcceptCookie(true) }
    runCatching { CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true) }
    val targetHost = runCatching { URI(session.targetUrl).host?.lowercase() }.getOrNull().orEmpty()
    fun hostAllowed(host: String): Boolean {
        if (host.isBlank() || isLocalHost(host)) return false
        if (LocalWebServer.isAdHost(host)) return false
        if (targetHost.isBlank()) return false
        if (host == targetHost || host.endsWith("." + targetHost) || targetHost.endsWith("." + host)) return true
        return isKnownHosterHost(host)
    }

    val adBlockJs = buildAdBlockJs(targetHost)
    val currentPageUrl = java.util.concurrent.atomic.AtomicReference<String?>(null)

    // WebView resolves hosts with the device resolver, which ignores Kawa's DNS preset.
    // With a custom preset active, GET requests go through the app's HTTP client instead so
    // the page uses the same DNS, cookies and TLS handling as the rest of the app.
    val proxyThroughApp = DnsSettings.selected().servers.isNotEmpty()

    fun appProxiedResponse(request: WebResourceRequest): WebResourceResponse? {
        if (!proxyThroughApp) return null
        if (!request.method.equals("GET", ignoreCase = true)) return null
        val uri = request.url ?: return null
        val url = uri.toString()
        val requestHeaders = request.requestHeaders.orEmpty()
        if (requestHeaders.keys.any { it.equals("range", ignoreCase = true) }) return null
        return runCatching {
            val builder = okhttp3.Request.Builder().url(url)
            var hasUserAgent = false
            for ((name, value) in requestHeaders) {
                when {
                    name.equals("accept-encoding", true) || name.equals("host", true) ||
                            name.equals("connection", true) || name.equals("content-length", true) ||
                            name.equals("cookie", true) -> continue

                    value.isBlank() -> continue
                }
                if (name.equals("user-agent", true)) hasUserAgent = true
                builder.header(name, value)
            }
            if (!hasUserAgent) builder.header("User-Agent", Net.UA)
            val cookies = LinkedHashMap<String, String>()
            fun absorb(header: String?) {
                header?.split(';')?.forEach { part ->
                    val idx = part.indexOf('=')
                    if (idx > 0) cookies[part.substring(0, idx).trim()] = part.substring(idx + 1).trim()
                }
            }
            absorb(Net.cookieHeader(url))
            absorb(runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull())
            if (cookies.isNotEmpty()) {
                builder.header("Cookie", cookies.entries.joinToString("; ") { "${it.key}=${it.value}" })
            }
            val response = Net.hostClient.newCall(builder.build()).execute()
            response.use { resp ->
                val body = resp.body ?: return@use null
                if (body.contentLength() > MAX_PROXIED_BODY_BYTES ||
                    body.source().request(MAX_PROXIED_BODY_BYTES + 1)
                ) return@use null
                val bytes = body.bytes()
                val responseHeaders = LinkedHashMap<String, String>()
                for ((name, value) in resp.headers) {
                    when {
                        name.equals("content-encoding", true) || name.equals("content-length", true) ||
                                name.equals("transfer-encoding", true) || name.equals("connection", true) ||
                                name.equals("content-type", true) -> Unit

                        name.equals("set-cookie", true) -> {
                            runCatching { CookieManager.getInstance().setCookie(url, value) }
                        }

                        else -> responseHeaders[name] = value
                    }
                }
                val contentType = resp.header("Content-Type").orEmpty()
                val mime = contentType.substringBefore(';').trim().ifBlank { "text/plain" }
                val textLike = mime.startsWith("text/") || mime.contains("javascript") ||
                        mime.contains("json") || mime.contains("xml")
                val charset = contentType.substringAfter("charset=", "").substringBefore(';').trim()
                    .ifBlank { if (textLike) "utf-8" else "" }
                Log.i("KawaCaptcha", "webview proxy ${resp.code} ${uri.host}${uri.path?.take(80)}")
                WebResourceResponse(
                    mime,
                    charset.ifBlank { null },
                    resp.code,
                    resp.message.ifBlank { "OK" },
                    responseHeaders,
                    ByteArrayInputStream(bytes),
                )
            }
        }.onFailure { error ->
            // Network failures are already reported by the HTTP layer.
            if (error !is java.io.IOException) {
                ErrorReports.report(
                    "webview_proxy",
                    "${error.javaClass.simpleName}: ${error.message}",
                    error,
                    mapOf("url" to (uri.host + (uri.path ?: "")).take(140)),
                    dedupeKey = uri.host,
                )
            }
        }.getOrNull()
    }

    wv.webChromeClient = object : WebChromeClient() {
        override fun onCloseWindow(window: WebView?) {
            Log.i("KawaCaptcha", "ignored window.close()")
        }
    }
    wv.webViewClient = object : WebViewClient() {
        override fun onRenderProcessGone(view: WebView, detail: android.webkit.RenderProcessGoneDetail): Boolean {
            val didCrash = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) detail.didCrash() else false
            ErrorReports.report("webview_crash", "didCrash=$didCrash")
            if (control.webView === view) onFailure(view)
            return true
        }

        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
            if (control.webView !== wv) return
            super.onPageStarted(view, url, favicon)
            if (!url.isNullOrBlank()) currentPageUrl.set(url)
            Log.i("KawaCaptcha", "webview start $url")
            onPageState(false)
            if (view != null) {
                syncWebViewCookies(view, session, control)
                runCatching { view.evaluateJavascript(adBlockJs, null) }
            }
        }

        private var pendingScroll = session.scrollToSelector

        override fun onPageFinished(view: WebView?, url: String?) {
            if (control.webView !== wv) return
            super.onPageFinished(view, url)
            if (!url.isNullOrBlank()) currentPageUrl.set(url)
            Log.i("KawaCaptcha", "webview finish $url")
            onPageState(true)
            if (view != null) {
                syncWebViewCookies(view, session, control)
                runCatching { view.evaluateJavascript(adBlockJs, null) }
                pendingScroll?.let { selector ->
                    pendingScroll = null
                    if (url == session.targetUrl && !session.autoFailed.value && session.state.value is CaptchaState.Pending) {
                        val quoted = org.json.JSONObject.quote(selector)
                        view.evaluateJavascript(
                            "(function(){try{var el=document.querySelector($quoted);if(el)el.scrollIntoView({block:'center',inline:'center'});}catch(e){}})()",
                            null,
                        )
                    }
                }
                session.requestProbe()
                view.postDelayed({ if (control.webView === wv) session.requestProbe() }, 900L)
                view.postDelayed({ if (control.webView === wv) session.requestProbe() }, 2300L)
                view.postDelayed({
                    if (control.webView !== wv) return@postDelayed
                    if (session.state.value is CaptchaState.Pending) session.setAutoFailed(true)
                }, CAPTCHA_AUTO_FALLBACK_PAGE_MS)
            }
        }

        override fun onReceivedError(
            view: WebView?,
            request: WebResourceRequest?,
            error: WebResourceError?,
        ) {
            runCatching { Log.i("KawaCaptcha", "webview error ${request?.url} ${error?.description}") }
            runCatching {
                val uri = request?.url
                val host = uri?.host?.lowercase().orEmpty()
                val mainFrame = request?.isForMainFrame == true
                if (mainFrame || host == targetHost) {
                    ErrorReports.report(
                        "webview_error",
                        "${error?.description} · ${uri?.host}${uri?.path?.take(90)}",
                        extra = mapOf("mainFrame" to mainFrame.toString()),
                        dedupeKey = "${uri?.host}|$mainFrame",
                    )
                }
            }
        }

        override fun onReceivedHttpError(
            view: WebView?,
            request: WebResourceRequest?,
            errorResponse: WebResourceResponse?,
        ) {
            runCatching {
                val uri = request?.url
                val host = uri?.host?.lowercase().orEmpty()
                val mainFrame = request?.isForMainFrame == true
                if (mainFrame || host == targetHost) {
                    ErrorReports.report(
                        "webview_http",
                        "HTTP ${errorResponse?.statusCode} · ${uri?.host}${uri?.path?.take(90)}",
                        extra = mapOf("mainFrame" to mainFrame.toString()),
                        dedupeKey = "${uri?.host}|$mainFrame",
                    )
                }
            }
        }

        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
            val req = request ?: return true
            val uri = req.url ?: return true
            val scheme = uri.scheme?.lowercase().orEmpty()
            val mainFrame = req.isForMainFrame
            if (scheme != "http" && scheme != "https") {
                val harmless = scheme == "about" || scheme == "blob" || (!mainFrame && scheme == "data")
                if (!harmless) {
                    runCatching { Log.i("KawaCaptcha", "blocked scheme $scheme") }
                    return true
                }
                return false
            }
            val host = uri.host?.lowercase().orEmpty()
            if (host.isBlank() || isLocalHost(host) || (mainFrame && !hostAllowed(host))) {
                runCatching { Log.i("KawaCaptcha", "blocked navigation $uri") }
                return true
            }
            return false
        }

        override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
            val uri = request?.url ?: return null
            val scheme = uri.scheme?.lowercase().orEmpty()
            if (scheme != "http" && scheme != "https") {
                if (scheme == "about" || scheme == "blob" || scheme == "data") return null
                return WebResourceResponse(
                    "text/plain",
                    "utf-8",
                    403,
                    "Forbidden",
                    emptyMap(),
                    ByteArrayInputStream(EMPTY_BYTES)
                )
            }
            val host = uri.host?.lowercase().orEmpty()
            if (host.isBlank() || isLocalHost(host) || LocalWebServer.isAdHost(host)) {
                return WebResourceResponse(
                    "text/plain",
                    "utf-8",
                    204,
                    "No Content",
                    emptyMap(),
                    ByteArrayInputStream(EMPTY_BYTES)
                )
            }
            val path = uri.path?.lowercase().orEmpty()
            val isMedia = path.contains(".m3u8") || path.contains(".mp4")
            if (isMedia && WebBridge.resolve(session.targetUrl) == null && isRemoteHttpUrl(uri.toString())) {
                val referer = currentPageUrl.get()?.takeIf { isHttpUrl(it) } ?: session.targetUrl
                control.postIfActive(wv) {
                    if (WebBridge.resolve(session.targetUrl) != null) return@postIfActive
                    Log.i("KawaCaptcha", "captured media request host=$host")
                    WebBridge.publish(
                        session.targetUrl,
                        ResolvedStream(
                            url = uri.toString(),
                            headers = mapOf("Referer" to referer, "User-Agent" to Net.UA),
                            isHls = path.contains(".m3u8"),
                            subtitles = emptyList(),
                        ),
                    )
                    session.requestProbe()
                }
            }
            if (!isMedia && uri.path?.lowercase().orEmpty().let {
                    !it.contains(".m4s") && !it.endsWith(".ts") && !it.endsWith(".mpd")
                }
            ) {
                appProxiedResponse(request)?.let { return it }
            }
            return null
        }
    }
    require(isSafeWebUrl(session.targetUrl))
    wv.loadUrl(session.targetUrl)
}

private fun Context.findActivity(): Activity? {
    var ctx: Context? = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

private suspend fun captureInto(
    activity: Activity,
    wv: WebView,
    bitmap: Bitmap,
    rect: Rect,
    handler: Handler,
): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
        return runCatching {
            val canvas = Canvas(bitmap)
            wv.draw(canvas)
            true
        }.getOrDefault(false)
    }

    return suspendCancellableCoroutine { cont ->
        try {
            PixelCopy.request(
                activity.window,
                rect,
                bitmap,
                { result -> if (cont.isActive) cont.resume(result == PixelCopy.SUCCESS) },
                handler,
            )
        } catch (_: Throwable) {
            if (cont.isActive) cont.resume(false)
        }
    }
}

private fun publishWebStreamUrl(wv: WebView, session: CaptchaSession, src: String) {
    if (!isRemoteHttpUrl(src)) return
    if (WebBridge.resolve(session.targetUrl)?.url == src) return
    val pageUrl = wv.url?.takeIf { isHttpUrl(it) } ?: session.targetUrl
    Log.i("KawaCaptcha", "extracted stream src=${src.substringBefore('?').take(140)}")
    WebBridge.publish(
        session.targetUrl,
        ResolvedStream(
            url = src,
            headers = mapOf("Referer" to pageUrl, "User-Agent" to Net.UA),
            isHls = src.contains(".m3u8") || src.contains("/hls", ignoreCase = true),
            subtitles = emptyList(),
        ),
    )
    session.requestProbe()
}

private fun parseJsUrl(raw: String): String? =
    runCatching { org.json.JSONTokener(raw).nextValue() as? String }.getOrNull()
        ?.trim()
        ?.takeIf { isRemoteHttpUrl(it) }

private fun extractWebStreamUrl(wv: WebView, session: CaptchaSession, control: WebCaptchaControl) {
    val job = runCatching {
        wv.evaluateJavascript(
            "(function(){var v=document.querySelector('video');if(!v)return '';var s=v.currentSrc||v.src||'';if(!s){var so=document.querySelector('video source');if(so)s=so.src||'';}return s;})()"
        ) { raw ->
            if (control.webView !== wv) return@evaluateJavascript
            val src = parseJsUrl(raw)
            if (src != null) publishWebStreamUrl(wv, session, src) else extractWebStreamUrlFromHtml(
                wv,
                session,
                control
            )
        }
    }
    if (job.isFailure) extractWebStreamUrlFromHtml(wv, session, control)
}

private fun extractWebStreamUrlFromHtml(wv: WebView, session: CaptchaSession, control: WebCaptchaControl) {
    if (WebBridge.resolve(session.targetUrl) != null) return
    val job = runCatching {
        wv.evaluateJavascript(
            "(function(){var h=document.documentElement?document.documentElement.innerHTML:'';var m=h.match(/sources\\s*:\\s*\\[\\s*\\{[^}]*?file\\s*:\\s*['\"]([^'\"]+)['\"]/i);if(m&&/^https?:\\/\\//i.test(m[1]))return m[1];var n=h.match(/https?:\\/\\/[^'\"\\\\\\s<>]+?\\.m3u8[^'\"\\\\\\s<>]*/i);return n?n[0]:'';})()"
        ) { raw ->
            if (control.webView !== wv) return@evaluateJavascript
            val src = parseJsUrl(raw)
            if (src != null) publishWebStreamUrl(wv, session, src) else extractWebStreamUrlFromJson(
                wv,
                session,
                control
            )
        }
    }
    if (job.isFailure) extractWebStreamUrlFromJson(wv, session, control)
}

private fun extractWebStreamUrlFromJson(wv: WebView, session: CaptchaSession, control: WebCaptchaControl) {
    if (WebBridge.resolve(session.targetUrl) != null) return
    runCatching {
        wv.evaluateJavascript(
            "(function(){var out=[];var els=document.querySelectorAll('script[type=\"application/json\"]');for(var i=0;i<els.length&&i<8;i++){out.push((els[i].textContent||'').trim());}return JSON.stringify(out);})()"
        ) { raw ->
            if (control.webView !== wv) return@evaluateJavascript
            val text = runCatching { org.json.JSONTokener(raw).nextValue() as? String }.getOrNull()
                ?: return@evaluateJavascript
            val arr = runCatching { org.json.JSONArray(text) }.getOrNull() ?: return@evaluateJavascript
            for (i in 0 until minOf(arr.length(), 8)) {
                val candidate = arr.optString(i)
                if (candidate.isBlank()) continue
                val decoded = VoeDecoder.decode(candidate) ?: continue
                val src = decoded.optString("source")
                if (isRemoteHttpUrl(src)) {
                    publishWebStreamUrl(wv, session, src)
                    break
                }
            }
        }
    }
}

private fun syncWebViewCookies(wv: WebView, session: CaptchaSession, control: WebCaptchaControl): Boolean {
    val baseUrls = LinkedHashSet<String>()
    session.targetUrl.takeIf { isHttpUrl(it) }?.let { baseUrls.add(it) }
    wv.url?.takeIf { isHttpUrl(it) }?.let { baseUrls.add(it) }
    session.refererUrl?.takeIf { isHttpUrl(it) }?.let { baseUrls.add(it) }
    if (baseUrls.isEmpty()) return false
    val candidates = LinkedHashSet<String>(baseUrls)
    for (u in baseUrls) {
        val host = runCatching { URI(u).host }.getOrNull() ?: continue
        candidates.add("https://$host/")
        candidates.add("http://$host/")
    }
    val cm = CookieManager.getInstance()
    var changed = false
    for (url in candidates) {
        val cookie = runCatching { cm.getCookie(url) }.getOrNull()
        if (!cookie.isNullOrBlank() && control.seedCookiesIfChanged(url, cookie)) changed = true
    }
    return changed
}

private inline fun frameRunCatching(block: () -> Unit) {
    runCatching(block)
}

private const val CAPTCHA_FRAME_DEMAND_TTL_MS = 4_000L
private const val CAPTCHA_AUTO_FALLBACK_PAGE_MS = 2_800L
private const val MAX_PROXIED_BODY_BYTES = 8L * 1024 * 1024


private class WebCaptchaControl : CaptchaRemoteControl {
    private val lock = ReentrantLock()
    private val frameAvailable = lock.newCondition()
    private var seq = 0L
    private var frame: CaptchaFrame? = null
    private val handler = Handler(Looper.getMainLooper())
    private val syncedCookies = java.util.concurrent.ConcurrentHashMap<String, String>()

    @Volatile
    private var lastDemandAt = 0L

    @Volatile
    var webView: WebView? = null

    /** True while the phone page is polling for frames, so the TV only captures when watched. */
    fun hasFrameDemand(): Boolean =
        System.currentTimeMillis() - lastDemandAt < CAPTCHA_FRAME_DEMAND_TTL_MS

    fun publish(jpeg: ByteArray, width: Int, height: Int) {
        lock.withLock {
            seq += 1
            frame = CaptchaFrame(seq, jpeg, width, height)
            frameAvailable.signalAll()
        }
    }

    fun seedCookiesIfChanged(url: String, cookie: String): Boolean {
        val previous = syncedCookies.put(url, cookie)
        if (previous == cookie) return false
        Net.seedCookies(url, cookie)
        return true
    }

    fun postIfActive(wv: WebView, action: () -> Unit) {
        handler.post { if (webView === wv) runCatching(action) }
    }

    fun detach() {
        webView = null
        handler.removeCallbacksAndMessages(null)
        lastDemandAt = 0L
        syncedCookies.clear()
        lock.withLock {
            frame = null
        }
    }

    override fun awaitFrame(sinceSeq: Long, timeoutMs: Long): CaptchaFrame? {
        lastDemandAt = System.currentTimeMillis()
        lock.withLock {
            val deadline = System.currentTimeMillis() + timeoutMs
            while (true) {
                val current = frame
                if ((current != null && current.seq > sinceSeq) || System.currentTimeMillis() >= deadline) {
                    return current
                }
                try {
                    val remaining = (deadline - System.currentTimeMillis()).coerceAtLeast(1L)
                    frameAvailable.await(remaining, TimeUnit.MILLISECONDS)
                } catch (_: InterruptedException) {
                    return frame
                }
            }
        }
    }

    override fun tap(nx: Float, ny: Float) {
        handler.post {
            val wv = webView ?: return@post
            val w = wv.width
            val h = wv.height
            if (w <= 0 || h <= 0) return@post
            val x = nx.coerceIn(0f, 1f) * w
            val y = ny.coerceIn(0f, 1f) * h
            val downTime = SystemClock.uptimeMillis()
            val down = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, x, y, 0)
            runCatching { wv.dispatchTouchEvent(down) }
            down.recycle()
            handler.postDelayed({
                if (webView !== wv) return@postDelayed
                val upTime = SystemClock.uptimeMillis()
                val up = MotionEvent.obtain(downTime, upTime, MotionEvent.ACTION_UP, x, y, 0)
                runCatching { wv.dispatchTouchEvent(up) }
                up.recycle()
            }, 70L)
        }
    }

    override fun scroll(dyNorm: Float) {
        handler.post {
            val wv = webView ?: return@post
            val h = wv.height
            if (h <= 0) return@post
            val delta = (dyNorm * h).coerceIn(-h * 2f, h * 2f)
            runCatching {
                wv.evaluateJavascript("window.scrollBy({top: $delta, behavior: 'auto'})", null)
            }
        }
    }

    override fun back() {
        handler.post {
            val wv = webView ?: return@post
            runCatching { if (wv.canGoBack()) wv.goBack() }
        }
    }

    override fun reload() {
        handler.post {
            val wv = webView ?: return@post
            runCatching { wv.reload() }
        }
    }
}
