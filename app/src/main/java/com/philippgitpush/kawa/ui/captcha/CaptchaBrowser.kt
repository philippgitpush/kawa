package com.philippgitpush.kawa.ui

import android.graphics.Bitmap
import android.os.Build
import android.util.Log
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.philippgitpush.kawa.data.CaptchaSession
import com.philippgitpush.kawa.data.CaptchaState
import com.philippgitpush.kawa.data.DnsSettings
import com.philippgitpush.kawa.data.ErrorReports
import com.philippgitpush.kawa.data.LocalWebServer
import com.philippgitpush.kawa.data.Net
import com.philippgitpush.kawa.data.ResolvedStream
import com.philippgitpush.kawa.data.VoeDecoder
import com.philippgitpush.kawa.data.WebBridge
import com.philippgitpush.kawa.data.isLocalHost
import com.philippgitpush.kawa.data.isHttpUrl
import com.philippgitpush.kawa.data.isRemoteHttpUrl
import com.philippgitpush.kawa.data.isSafeWebUrl
import java.io.ByteArrayInputStream
import java.net.URI

private val EMPTY_BYTES = ByteArray(0)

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

internal fun FrameLayout.releaseBrowser(wv: WebView, control: WebCaptchaControl) {
    // Invalidate callbacks before removal. A dead renderer cannot navigate to about:blank.
    if (control.webView === wv) control.detach()
    runCatching { removeView(wv) }
    runCatching { wv.destroy() }
}

internal fun configureCaptchaWebView(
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

internal fun extractWebStreamUrl(wv: WebView, session: CaptchaSession, control: WebCaptchaControl) {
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

internal fun syncWebViewCookies(wv: WebView, session: CaptchaSession, control: WebCaptchaControl): Boolean {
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

private const val CAPTCHA_AUTO_FALLBACK_PAGE_MS = 2_800L
private const val MAX_PROXIED_BODY_BYTES = 8L * 1024 * 1024
