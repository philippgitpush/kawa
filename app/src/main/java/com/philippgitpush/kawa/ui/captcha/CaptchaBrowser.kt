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
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import com.philippgitpush.kawa.data.CaptchaBroker
import com.philippgitpush.kawa.data.CaptchaSession
import com.philippgitpush.kawa.data.CaptchaState
import com.philippgitpush.kawa.data.DnsSettings
import com.philippgitpush.kawa.data.ErrorReports
import com.philippgitpush.kawa.data.HlsProbe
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

// Used to inspect captured media playlists off the WebView request thread.
private val MEDIA_PROBE_SCOPE = kotlinx.coroutines.CoroutineScope(
    kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO
)

private fun isFilemoonTarget(host: String): Boolean {
    val h = host.lowercase()
    return h.contains("filemoon") || h.contains("byse") || h.contains("bxpway")
}

// The WebView must keep its own cookie store. Sharing the app's HTTP cookie jar would inject
// stale challenge cookies from a failed resolve attempt and break verification challenges.
private val WEBVIEW_PROXY_CLIENT by lazy {
    Net.hostNoRedirectClient.newBuilder()
        .cookieJar(okhttp3.CookieJar.NO_COOKIES)
        .build()
}

private val KNOWN_HOSTER_HOSTS = listOf(
    "voe.", "jilliandescribe", "allisonargueworker", "mikaylaarealike", "michelewrongrise",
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
            return /(voe\.|jilliandescribe|allisonargueworker|mikaylaarealike|michelewrongrise|vidmoly|dood|playmogo|dsvplay|myvidplay|do7go|d000d|vide0\.net|filemoon|byse|bxpway|vidsrc|mp4upload|streamtape|mixdrop)/.test(host);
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

/**
 * Makes software-rendered WebViews report anisotropic texture filtering support. The hoster
 * verification probe treats a missing extension as an automated client and escalates to a
 * manual captcha, so provide a stable value before any page script runs.
 */
private fun buildFingerprintJs(): String = """
    (function(){
      try {
        if (window.__kawaGlPatched) return;
        window.__kawaGlPatched = true;
        var ANISO = 0x84FF;
        function patch(proto) {
          if (!proto) return;
          if (proto.getExtension) {
            var origExt = proto.getExtension;
            var extStr = Function.prototype.toString.call(origExt);
            var ext = function(name) {
              if (/anisotropic/i.test(String(name))) return { MAX_TEXTURE_MAX_ANISOTROPY_EXT: ANISO };
              return origExt.call(this, name);
            };
            try { Object.defineProperty(ext, 'toString', { value: function(){ return extStr; } }); } catch (e) {}
            proto.getExtension = ext;
          }
          if (proto.getParameter) {
            var origPar = proto.getParameter;
            var parStr = Function.prototype.toString.call(origPar);
            var par = function(p) {
              if (p === ANISO) return 16;
              return origPar.call(this, p);
            };
            try { Object.defineProperty(par, 'toString', { value: function(){ return parStr; } }); } catch (e) {}
            proto.getParameter = par;
          }
        }
        patch(window.WebGLRenderingContext && WebGLRenderingContext.prototype);
        patch(window.WebGL2RenderingContext && WebGL2RenderingContext.prototype);
      } catch (e) {}
    })();
""".trimIndent()

/**
 * The verification overlay is rendered after the initial HTML loads. The script runs
 * in both the page and its embedded player, automatically clicking the verification
 * control and requesting playback.
 */
private fun buildFilemoonAutoJs(): String = """
    (function(){
      if (window.__kawaAutoPlay) return;
      window.__kawaAutoPlay = true;
      function clickGate() {
        try {
          if (document.querySelector('.captcha-gate[data-phase="image"]')) return;
          var b = document.querySelector('button.captcha-gate__play');
          if (b) { b.click(); return; }
          var g = document.querySelector('.captcha-gate');
          if (g && g.getAttribute('data-phase') === 'idle') { g.click(); }
        } catch (e) {}
      }
      function kickPlayer() {
        try {
          var p = window.jwplayer ? window.jwplayer() : null;
          var item = p && p.getPlaylistItem ? p.getPlaylistItem() : null;
          var hasSources = !!(item && item.sources && item.sources.length);
          var state = p && p.getState ? p.getState() : '';
          if (hasSources && state !== 'playing' && state !== 'buffering') {
            try { p.play(); } catch (e) {}
          } else if (!hasSources) {
            var icon = document.querySelector('.jw-display-icon-display, .jw-icon-display');
            if (icon) { try { icon.click(); } catch (e) {} }
          }
          var v = document.querySelector('video');
          if (v && v.paused && v.readyState > 0) { try { v.play(); } catch (e) {} }
        } catch (e) {}
      }
      var ticks = 0;
      var timer = setInterval(function(){
        ticks++;
        clickGate();
        kickPlayer();
        if (ticks > 240) clearInterval(timer);
      }, 350);
      function start() { clickGate(); kickPlayer(); }
      if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', start);
      } else {
        start();
      }
    })();
""".trimIndent()

/**
 * Activates deferred media elements before they enter the viewport, including elements
 * added after the initial page load.
 */
private fun buildLazyMediaJs(): String = """
    (function(){
      if (window.__kawaLazyMedia) return;
      window.__kawaLazyMedia = true;
      var ATTRS = ['data-src', 'data-lazy', 'data-lazy-src', 'data-original', 'data-url', 'data-iframe', 'data-embed', 'data-player', 'data-video', 'data-file', 'data-href'];
      function tagOf(el) { return (el && el.tagName || '').toLowerCase(); }
      function isMediaish(el) {
        if (!el || el.nodeType !== 1) return false;
        var tag = tagOf(el);
        if (tag === 'iframe' || tag === 'video' || tag === 'source' || tag === 'embed' || tag === 'object') return true;
        var name = ((el.className || '') + ' ' + (el.id || '')).toLowerCase();
        return /(player|video|embed|watch|media)/.test(name);
      }
      function lazyUrl(el) {
        for (var i = 0; i < ATTRS.length; i++) {
          var v = el.getAttribute ? el.getAttribute(ATTRS[i]) : '';
          if (v && /^(https?:)?\/\//i.test(v.trim())) return v.trim();
        }
        return '';
      }
      function forceLoad(el) {
        try {
          var tag = tagOf(el);
          if (tag === 'iframe' || tag === 'video' || tag === 'source') {
            if (el.hasAttribute('loading')) el.setAttribute('loading', 'eager');
          }
          if (tag === 'iframe') {
            var cur = (el.getAttribute('src') || '').trim();
            var url = lazyUrl(el);
            if ((!cur || cur === 'about:blank') && url) el.setAttribute('src', url);
          } else if (tag === 'video') {
            var s = (el.getAttribute('src') || '').trim();
            if (!s && !el.querySelector('source[src]')) {
              var vurl = lazyUrl(el);
              if (vurl) {
                el.setAttribute('src', vurl);
                el.setAttribute('preload', 'auto');
                try { el.load(); } catch (e) {}
              }
            }
          } else if (tag === 'source') {
            if (!(el.getAttribute('src') || '').trim()) {
              var surl = lazyUrl(el);
              if (surl) el.setAttribute('src', surl);
            }
          } else if (tag === 'embed') {
            if (!(el.getAttribute('src') || '').trim()) {
              var eurl = lazyUrl(el);
              if (eurl) el.setAttribute('src', eurl);
            }
          } else if (tag === 'object') {
            if (!(el.getAttribute('data') || '').trim()) {
              var ourl = lazyUrl(el);
              if (ourl) el.setAttribute('data', ourl);
            }
          }
        } catch (e) {}
      }
      var SEL = 'iframe,video,source,embed,object,[data-src],[data-lazy],[data-lazy-src],[data-original],[data-url],[data-embed],[class*="lazy"],[class*="player"],[id*="player"]';
      function scan(root) {
        try {
          if (!root || root.nodeType !== 1) return;
          if (isMediaish(root)) forceLoad(root);
          if (!root.querySelectorAll) return;
          var list = root.querySelectorAll(SEL);
          for (var i = 0; i < list.length && i < 250; i++) {
            if (isMediaish(list[i]) || lazyUrl(list[i])) forceLoad(list[i]);
          }
        } catch (e) {}
      }
      window.__kawaLazyKick = function() { scan(document.documentElement); };
      // Some loaders wait for an intersection event even when native lazy loading is disabled.
      try {
        var NativeIO = window.IntersectionObserver;
        if (NativeIO) {
          var KawaIO = function(cb, opts) {
            var self = this;
            this._cb = cb;
            this._targets = [];
            this.root = (opts && opts.root) || null;
            this.rootMargin = (opts && opts.rootMargin) || '0px';
            this.thresholds = (opts && opts.thresholds) || [0];
            this._io = new NativeIO(function(entries) { try { cb(entries, self); } catch (e) {} }, opts);
          };
          KawaIO.prototype.observe = function(el) {
            try { this._io.observe(el); } catch (e) {}
            if (!el) return;
            this._targets.push(el);
            scan(el);
            if (!isMediaish(el) && !lazyUrl(el)) return;
            var self = this;
            var fire = function() {
              try {
                var r = el.getBoundingClientRect ? el.getBoundingClientRect() : { top: 0, left: 0, width: 320, height: 180, bottom: 180, right: 320, x: 0, y: 0 };
                self._cb([{ target: el, isIntersecting: true, intersectionRatio: 1, boundingClientRect: r, intersectionRect: r, rootBounds: null, time: (window.performance && performance.now) ? performance.now() : 0 }], self);
              } catch (e) {}
            };
            setTimeout(fire, 0);
            setTimeout(fire, 500);
          };
          KawaIO.prototype.unobserve = function(el) { try { this._io.unobserve(el); } catch (e) {} };
          KawaIO.prototype.disconnect = function() { try { this._io.disconnect(); } catch (e) {} };
          KawaIO.prototype.takeRecords = function() { try { return this._io.takeRecords(); } catch (e) { return []; } };
          window.IntersectionObserver = KawaIO;
        }
      } catch (e) {}
      function watch() {
        scan(document.documentElement);
        try {
          var mo = new MutationObserver(function(muts) {
            for (var i = 0; i < muts.length && i < 40; i++) {
              var m = muts[i];
              if (m.type === 'attributes') scan(m.target);
              else for (var j = 0; j < m.addedNodes.length; j++) scan(m.addedNodes[j]);
            }
          });
          mo.observe(document.documentElement, { childList: true, subtree: true, attributes: true, attributeFilter: ['data-src', 'data-lazy', 'data-lazy-src', 'data-original', 'data-url', 'data-embed', 'src'] });
        } catch (e) {}
      }
      if (document.documentElement) watch();
      else document.addEventListener('DOMContentLoaded', watch);
      setTimeout(function() { scan(document.documentElement); }, 700);
      setTimeout(function() { scan(document.documentElement); }, 1800);
    })();
""".trimIndent()

/**
 * Prefers the configured selector over generic media containers and reports which matched.
 */
private fun buildScrollKickJs(selector: String?): String {
    val quoted = selector?.let { org.json.JSONObject.quote(it) } ?: "null"
    return """
        (function(){
          try {
            try { if (window.__kawaLazyKick) window.__kawaLazyKick(); } catch (e) {}
            function visible(el) {
              try {
                var r = el.getBoundingClientRect();
                return r.width > 0 && r.height > 0;
              } catch (e) { return false; }
            }
            var sel = $quoted;
            if (sel) {
              try {
                var direct = document.querySelector(sel);
                if (direct) {
                  direct.scrollIntoView({ block: 'center', inline: 'center' });
                  window.dispatchEvent(new Event('scroll'));
                  document.dispatchEvent(new Event('scroll'));
                  return 'selector';
                }
              } catch (e) {}
            }
            var list = document.querySelectorAll('iframe[data-src], iframe[data-lazy], iframe[data-lazy-src], iframe[data-original], iframe[loading="lazy"], iframe.lazy, iframe[src*="embed"], iframe[src*="player"], video, [id*="player"], [class*="player"], [id*="video"], [class*="video"]');
            var pick = null;
            for (var i = 0; i < list.length && i < 200; i++) {
              if (visible(list[i])) { pick = list[i]; break; }
            }
            if (!pick && list.length) pick = list[0];
            if (!pick) return sel ? 'selector-missing' : 'missing';
            try {
              pick.scrollIntoView({ block: 'center', inline: 'center' });
              window.dispatchEvent(new Event('scroll'));
              document.dispatchEvent(new Event('scroll'));
            } catch (e) {}
            return 'fallback';
          } catch (e) { return 'error'; }
        })()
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
    val targetHost = runCatching { URI(session.targetUrl).host?.lowercase() }.getOrNull().orEmpty()
    // Match the layout selected by ConfigurableSource for the same page.
    val sessionUa = if (!session.scrollToSelector.isNullOrBlank()) Net.DESKTOP_UA else Net.MOBILE_UA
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
        userAgentString = sessionUa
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
    fun hostAllowed(host: String): Boolean {
        if (host.isBlank() || isLocalHost(host)) return false
        if (LocalWebServer.isAdHost(host)) return false
        if (targetHost.isBlank()) return false
        if (host == targetHost || host.endsWith("." + targetHost) || targetHost.endsWith("." + host)) return true
        return isKnownHosterHost(host)
    }

    val adBlockJs = buildAdBlockJs(targetHost)
    val fingerprintJs = buildFingerprintJs()
    val filemoonAutoJs = buildFilemoonAutoJs()
    val lazyMediaJs = buildLazyMediaJs()
    val currentPageUrl = java.util.concurrent.atomic.AtomicReference<String?>(null)

    // WebView resolves hosts with the device resolver, which ignores Kawa's DNS preset.
    // With a custom preset active, GET requests go through the app's HTTP client instead so
    // the page uses the same DNS, cookies and TLS handling as the rest of the app.
    val proxyThroughApp = DnsSettings.selected().servers.isNotEmpty()
    val filemoonSession = isFilemoonTarget(targetHost)

    fun appProxiedResponse(request: WebResourceRequest): WebResourceResponse? {
        if (!request.method.equals("GET", ignoreCase = true)) return null
        val uri = request.url ?: return null
        val url = uri.toString()
        val requestHeaders = request.requestHeaders.orEmpty()
        // Filemoon's SPA documents (the outer page and its embed iframe) need proxying even
        // without a DNS preset so the auto-gate script can be injected into them.
        val documentRequest = requestHeaders.entries.any {
            it.key.equals("accept", ignoreCase = true) && it.value.contains("text/html", ignoreCase = true)
        }
        if (!proxyThroughApp && !(filemoonSession && documentRequest)) return null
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
            if (!hasUserAgent) builder.header("User-Agent", sessionUa)
            val cookies = LinkedHashMap<String, String>()
            fun absorb(header: String?, overwrite: Boolean) {
                header?.split(';')?.forEach { part ->
                    val idx = part.indexOf('=')
                    if (idx <= 0) return@forEach
                    val name = part.substring(0, idx).trim()
                    if (overwrite || !cookies.containsKey(name)) {
                        cookies[name] = part.substring(idx + 1).trim()
                    }
                }
            }
            // The WebView's own Cookie header contains HttpOnly cookies (e.g. DDoS-Guard's
            // __ddg2_). Prefer it and the WebView cookie store; the app's shared HTTP jar may
            // still hold stale challenge cookies from an earlier resolve attempt, which would
            // make the verification server issue a different challenge than the page shows.
            absorb(requestHeaders.entries.firstOrNull { it.key.equals("cookie", true) }?.value, true)
            absorb(runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull(), false)
            if (cookies.isNotEmpty()) {
                builder.header("Cookie", cookies.entries.joinToString("; ") { "${it.key}=${it.value}" })
            }
            // Keep redirects visible to the WebView so hoster pages load on their real origin;
            // following them here would render hoster HTML under the source origin and break
            // relative scripts such as hoster challenge/captcha assets.
            val response = WEBVIEW_PROXY_CLIENT.newCall(builder.build()).execute()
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
                val bodyBytes = if (mime.equals("text/html", ignoreCase = true) && bytes.isNotEmpty()) {
                    runCatching {
                        val cs = java.nio.charset.Charset.forName(charset.ifBlank { "utf-8" })
                        val html = String(bytes, cs)
                        val host = uri.host?.lowercase().orEmpty()
                        val scripts = StringBuilder()
                        if (host == targetHost && html.contains("ddos-guard", ignoreCase = true) &&
                            !html.contains("__kawaGlPatched")
                        ) {
                            scripts.append(fingerprintJs)
                        }
                        if ((filemoonSession ||
                                    html.contains("captcha-gate", ignoreCase = true) ||
                                    html.contains("video-embed-page", ignoreCase = true)) &&
                            !html.contains("__kawaAutoPlay")
                        ) {
                            scripts.append(filemoonAutoJs)
                            Log.i("KawaCaptcha", "injected filemoon autoplay into ${uri.host}${uri.path?.take(40)}")
                        }
                        if (scripts.isEmpty()) {
                            bytes
                        } else {
                            val tag = "<script>" + scripts + "</script>"
                            val head = html.indexOf("<head", ignoreCase = true)
                            val headEnd = if (head >= 0) html.indexOf('>', head) else -1
                            val patched = if (headEnd >= 0) {
                                html.substring(0, headEnd + 1) + tag + html.substring(headEnd + 1)
                            } else {
                                tag + html
                            }
                            patched.toByteArray(cs)
                        }
                    }.getOrDefault(bytes)
                } else {
                    bytes
                }
                Log.i("KawaCaptcha", "webview proxy ${resp.code} ${uri.host}${uri.path?.take(80)}")
                WebResourceResponse(
                    mime,
                    charset.ifBlank { null },
                    resp.code,
                    resp.message.ifBlank { "OK" },
                    responseHeaders,
                    ByteArrayInputStream(bodyBytes),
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

    val scrollKickJs = buildScrollKickJs(session.scrollToSelector)

    fun runScrollKick(attempt: Int) {
        if (control.webView !== wv) return
        if (WebBridge.resolve(session.targetUrl) != null) return
        if (session.state.value !is CaptchaState.Pending) return
        runCatching {
            wv.evaluateJavascript(scrollKickJs) { raw ->
                if (control.webView !== wv) return@evaluateJavascript
                val mode = runCatching {
                    org.json.JSONTokener(raw).nextValue() as? String
                }.getOrNull() ?: raw
                Log.i("KawaCaptcha", "scroll kick #$attempt -> $mode")
                if (WebBridge.resolve(session.targetUrl) != null) return@evaluateJavascript
                if (session.state.value !is CaptchaState.Pending) return@evaluateJavascript
                val next = attempt + 1
                if (next > MAX_SCROLL_KICKS) {
                    Log.i("KawaCaptcha", "scroll kicks exhausted without media ($mode)")
                    return@evaluateJavascript
                }
                val delayMs = when (next) {
                    1 -> 400L
                    2 -> 800L
                    3 -> 1200L
                    else -> 1800L
                }
                wv.postDelayed({ runScrollKick(next) }, delayMs)
            }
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
            val newHost = runCatching { URI(url.orEmpty()).host?.lowercase() }.getOrNull()
            if (!url.isNullOrBlank() && newHost.orEmpty().isNotBlank() && newHost != targetHost) {
                // Navigation moved to a hoster page (either after the gate passed or because the
                // gate answered with a redirect). Probes are safe again now.
                session.gateActive.set(false)
                session.pageChecked.set(true)
                view?.postDelayed(
                    { if (control.webView === wv && !session.gateActive.get()) session.requestProbe() },
                    600L
                )
                view?.postDelayed(
                    { if (control.webView === wv && !session.gateActive.get()) session.requestProbe() },
                    1800L
                )
            }
            onPageState(false)
            scrollKickActive = false
            if (view != null) {
                syncWebViewCookies(view, session, control)
                val injected = buildString {
                    append(adBlockJs).append('\n').append(fingerprintJs).append('\n').append(lazyMediaJs)
                    if (filemoonSession) append('\n').append(filemoonAutoJs)
                }
                runCatching { view.evaluateJavascript(injected, null) }
            }
        }

        private var scrollKickActive = false

        override fun onPageFinished(view: WebView?, url: String?) {
            if (control.webView !== wv) return
            super.onPageFinished(view, url)
            if (!url.isNullOrBlank()) currentPageUrl.set(url)
            Log.i("KawaCaptcha", "webview finish $url")
            onPageState(true)
            if (view != null) {
                syncWebViewCookies(view, session, control)
                val injected = buildString {
                    append(adBlockJs).append('\n').append(fingerprintJs).append('\n').append(lazyMediaJs)
                    if (filemoonSession) append('\n').append(filemoonAutoJs)
                }
                runCatching { view.evaluateJavascript(injected, null) }
                if (session.scrollToSelector != null && !scrollKickActive) {
                    scrollKickActive = true
                    runScrollKick(1)
                }
                view.evaluateJavascript(
                    "(function(){try{var t=(document.title||'').toLowerCase();if(t.indexOf('ddos-guard')>=0)return '1';var h=document.documentElement?document.documentElement.innerHTML:'';return (h.indexOf('ddos-guard/js-challenge')>=0||h.indexOf('check.ddos-guard.net')>=0)?'1':'0'}catch(e){return '0'}})()"
                ) { raw ->
                    if (control.webView !== wv) return@evaluateJavascript
                    val gate = raw.contains("1")
                    session.gateActive.set(gate)
                    session.pageChecked.set(true)
                    if (gate) {
                        Log.i("KawaCaptcha", "ddos-guard challenge active, holding probes")
                        view.postDelayed({
                            if (control.webView === wv && session.state.value is CaptchaState.Pending) {
                                session.setAutoFailed(true)
                            }
                        }, CAPTCHA_AUTO_FALLBACK_GATE_MS)
                        return@evaluateJavascript
                    }
                    session.requestProbe()
                    view.postDelayed(
                        { if (control.webView === wv && !session.gateActive.get()) session.requestProbe() },
                        900L
                    )
                    view.postDelayed(
                        { if (control.webView === wv && !session.gateActive.get()) session.requestProbe() },
                        2300L
                    )
                    view.postDelayed({
                        if (control.webView !== wv) return@postDelayed
                        if (session.state.value is CaptchaState.Pending) session.setAutoFailed(true)
                    }, CAPTCHA_AUTO_FALLBACK_PAGE_MS)
                }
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
                // DDoS-Guard runs part of its challenge over a WebSocket; let those handshakes
                // through instead of answering them with an empty 403.
                if (scheme == "about" || scheme == "blob" || scheme == "data" ||
                    scheme == "ws" || scheme == "wss"
                ) return null
                runCatching { Log.i("KawaCaptcha", "blocked request scheme=$scheme ${uri.host}") }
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
                val mediaUrl = uri.toString()
                val referer = currentPageUrl.get()?.takeIf { isHttpUrl(it) } ?: session.targetUrl
                val publish = {
                    control.postIfActive(wv) {
                        if (WebBridge.resolve(session.targetUrl) != null) return@postIfActive
                        Log.i("KawaCaptcha", "captured media request host=$host")
                        WebBridge.publish(
                            session.targetUrl,
                            ResolvedStream(
                                url = mediaUrl,
                                headers = mapOf("Referer" to referer, "User-Agent" to sessionUa),
                                isHls = path.contains(".m3u8"),
                                subtitles = emptyList(),
                            ),
                        )
                        // A capture after an early manual "done" must still be able to resume.
                        if (session.state.value is CaptchaState.Failed) CaptchaBroker.reset(session.id)
                        session.requestProbe()
                    }
                }
                if (isFilemoonTarget(targetHost)) {
                    // Short HLS playlists may be previews rather than the selected media.
                    if (!path.contains(".m3u8")) {
                        Log.i("KawaCaptcha", "ignored filemoon non-hls media host=$host")
                    } else {
                        MEDIA_PROBE_SCOPE.launch {
                            val seconds = HlsProbe.durationSeconds(mediaUrl, referer = referer)
                            if (seconds != null && seconds < HlsProbe.MIN_FEATURE_SECONDS) {
                                Log.i("KawaCaptcha", "ignored short filemoon media (${seconds}s) host=$host")
                                return@launch
                            }
                            publish()
                        }
                    }
                } else {
                    publish()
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
            headers = mapOf(
                "Referer" to pageUrl,
                "User-Agent" to if (!session.scrollToSelector.isNullOrBlank()) Net.DESKTOP_UA else Net.MOBILE_UA,
            ),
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
private const val CAPTCHA_AUTO_FALLBACK_GATE_MS = 12_000L
private const val MAX_SCROLL_KICKS = 7
private const val MAX_PROXIED_BODY_BYTES = 8L * 1024 * 1024
