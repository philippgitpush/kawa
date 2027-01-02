package com.philippgitpush.kawa.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.MotionEvent
import android.view.PixelCopy
import android.webkit.WebView
import android.widget.FrameLayout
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.philippgitpush.kawa.data.CaptchaBroker
import com.philippgitpush.kawa.data.CaptchaRemote
import com.philippgitpush.kawa.data.CaptchaSession
import com.philippgitpush.kawa.data.CaptchaState
import com.philippgitpush.kawa.data.LocalWebServer
import com.philippgitpush.kawa.data.Store
import com.philippgitpush.kawa.data.StreamServer
import com.philippgitpush.kawa.data.WebBridge
import com.philippgitpush.kawa.data.Work
import com.philippgitpush.kawa.data.localIpAddress
import com.philippgitpush.kawa.data.t
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    val handheld = isHandheld()
    val portrait = isHandheldPortrait()
    val dockInset = LocalBottomNavigationInset.current
    val state by session.state.collectAsState()
    val autoFailed by session.autoFailed.collectAsState()
    var browserFailed by remember(session.id) { mutableStateOf(false) }
    var qrReady by remember(session.id, autoFailed, handheld) { mutableStateOf(false) }
    LaunchedEffect(session.id, autoFailed, handheld, state, browserFailed) {
        if (browserFailed || handheld || !autoFailed || qrReady) return@LaunchedEffect
        if (state is CaptchaState.Pending) {
            // Playback can start just after the manual fallback timer expires.
            delay(4_500L)
            qrReady = true
        } else if (state is CaptchaState.Failed) {
            qrReady = true
        }
    }
    val showManual = !browserFailed && state !is CaptchaState.Success &&
            (state is CaptchaState.Failed || (autoFailed && (handheld || qrReady)))
    val lifecycleOwner = LocalLifecycleOwner.current
    val alternatives = remember(serverOptions, currentServer, onSelectServer) {
        if (onSelectServer == null) emptyList()
        else groupedAlternatives(serverOptions, currentServer)
    }
    val switchVisible = alternatives.isNotEmpty() && state !is CaptchaState.Success
    var pickerOpen by remember(session.id) { mutableStateOf(false) }
    val phoneBase = remember(session.id, handheld) {
        if (handheld) "" else {
            LocalWebServer.ensureStarted()
            val host = Store.captchaHostOverride ?: localIpAddress()
            "http://$host:${LocalWebServer.port}/c/"
        }
    }
    var phoneCode by remember(session.id) { mutableStateOf("") }
    if (showManual && !handheld) {
        DisposableEffect(session.id) {
            val code = CaptchaBroker.openPhoneLink(session.id)
            phoneCode = code
            onDispose { CaptchaBroker.closePhoneLink(code) }
        }
    }
    val url = phoneBase + phoneCode
    val qr = rememberQrBitmap(phoneBase + session.id, showManual && !handheld)
    val cancelFocus = remember { FocusRequester() }
    val retryFocus = remember { FocusRequester() }
    val switchFocus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val contentReturn = LocalContentFocusReturn.current
    val confirmVisible = handheld && showManual
    val retryVisible = !browserFailed && (state is CaptchaState.Failed || confirmVisible)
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
        if (session.pageChecked.get() && !session.gateActive.get()) session.requestProbe()
        delay(2200)
        if (control.webView !== wv) return@LaunchedEffect
        if (session.pageChecked.get() && !session.gateActive.get()) session.requestProbe()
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
                if (tick % 4 == 0 && syncWebViewCookies(wv, session, control) &&
                    session.pageChecked.get() && !session.gateActive.get()
                ) {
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
            .then(
                when {
                    !handheld -> Modifier
                    dockInset == 0.dp -> Modifier.safeDrawingPadding()
                    portrait -> Modifier
                    else -> Modifier.padding(bottom = dockInset)
                }
            )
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

                        is CaptchaState.Failed -> Text(
                            text = if (s.message.isNotBlank()) {
                                t("captcha.auto_solve_failed_reason", s.message)
                            } else {
                                t("captcha.automatic_solving_was_not_possible")
                            },
                            color = Palette.Muted,
                            style = MaterialTheme.typography.bodySmall,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                        )

                        else -> Unit
                    }
                    Spacer(Modifier.height(12.dp))
                    if (handheld) {
                        Text(
                            text = t("captcha.handheld_instructions"),
                            color = Palette.Secondary,
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = TextAlign.Center,
                        )
                    } else {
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
                    }
                    if (retryVisible) {
                        Spacer(Modifier.height(12.dp))
                        PrimaryButton(
                            if (confirmVisible) t("captcha.confirm_playing") else t("common.try_again"),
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
                                        wv.setOnTouchListener { view, event ->
                                            when (event.actionMasked) {
                                                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE ->
                                                    view.parent?.requestDisallowInterceptTouchEvent(true)

                                                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                                                    view.parent?.requestDisallowInterceptTouchEvent(false)
                                            }
                                            false
                                        }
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

private fun Context.findActivity(): Activity? {
    var ctx: Context? = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}
