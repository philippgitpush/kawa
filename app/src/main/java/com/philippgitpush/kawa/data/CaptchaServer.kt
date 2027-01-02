package com.philippgitpush.kawa.data

import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.RequestBody.Companion.toRequestBody
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadFactory
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

sealed class CaptchaState {
    data object Pending : CaptchaState()
    data object Solving : CaptchaState()
    data object Success : CaptchaState()
    data class Failed(val message: String) : CaptchaState()
}

data class CaptchaSession(
    val id: String,
    val provider: String,
    val targetUrl: String,
    val refererUrl: String?,
    val scrollToSelector: String?,
    val state: StateFlow<CaptchaState>,
    /** Signals that browser state has changed and playback can be checked again. */
    val probeTick: StateFlow<Int>,
    /** True once silent auto-solving did not finish and the manual QR flow should be shown. */
    val autoFailed: StateFlow<Boolean>,
    internal val setState: (CaptchaState) -> Unit,
    internal val requestProbe: () -> Unit,
    internal val setAutoFailed: (Boolean) -> Unit,
) {
    /**
     * True while a DDoS-Guard JavaScript challenge is still running in the WebView. Resolver
     * probes must not hit the protected URL during that time: concurrent requests invalidate
     * the challenge and the browser would restart its fingerprint check forever.
     */
    internal val gateActive = java.util.concurrent.atomic.AtomicBoolean(false)

    /** True after the first page finished loading and was classified as challenge or regular page. */
    internal val pageChecked = java.util.concurrent.atomic.AtomicBoolean(false)
}

object CaptchaBroker {
    private val sessions = ConcurrentHashMap<String, CaptchaSession>()
    private val phoneLinks = mutableMapOf<String, String>()
    private val random = java.security.SecureRandom()
    private val animals = listOf(
        "ant", "bat", "bear", "bee", "cat", "cow", "crab", "crow", "deer", "dog",
        "duck", "elk", "fish", "fox", "frog", "goat", "hawk", "lion", "lynx", "mole",
        "owl", "panda", "pig", "puma", "seal", "swan", "tiger", "wolf", "yak", "zebra",
    )
    private var retryAfterMs = 0L

    @Synchronized
    fun openPhoneLink(id: String): String {
        var code: String
        do {
            code = animals[random.nextInt(animals.size)] + (1000 + random.nextInt(9000))
        } while (code in phoneLinks)
        phoneLinks[code] = id
        return code
    }

    @Synchronized
    fun closePhoneLink(code: String) {
        phoneLinks.remove(code)
    }

    @Synchronized
    fun resolvePhoneLink(code: String): String? {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now < retryAfterMs) return null
        val id = phoneLinks[code.lowercase()]
        if (id == null) retryAfterMs = now + 500L
        return id
    }

    fun create(challenge: CaptchaRequiredException): CaptchaSession =
        register(challenge.provider, challenge.challengeUrl, challenge.refererUrl, challenge.scrollToSelector)

    /** Creates a standalone captcha session for the in-app preview screen. */
    fun createPreview(targetUrl: String, provider: String = "Vorschau"): CaptchaSession =
        register(provider, targetUrl, null)

    private fun register(
        provider: String,
        targetUrl: String,
        refererUrl: String?,
        scrollToSelector: String? = null,
    ): CaptchaSession {
        val id = UUID.randomUUID().toString().replace("-", "")
        val safeTarget = targetUrl.takeIf { isSafeWebUrl(it) } ?: "about:blank"
        val safeReferer = refererUrl?.takeIf { isHttpUrl(it) }
        val state = MutableStateFlow<CaptchaState>(CaptchaState.Pending)
        val probe = MutableStateFlow(0)
        val autoFailed = MutableStateFlow(false)
        val session = CaptchaSession(
            id = id,
            provider = provider,
            targetUrl = safeTarget,
            refererUrl = safeReferer,
            scrollToSelector = scrollToSelector,
            state = state,
            probeTick = probe,
            autoFailed = autoFailed,
            setState = { state.value = it },
            requestProbe = { probe.value = probe.value + 1 },
            setAutoFailed = { autoFailed.value = it },
        )
        sessions[id] = session
        LocalWebServer.ensureStarted()
        Log.i("KawaWeb", "session $id provider=$provider target=$targetUrl")
        return session
    }

    fun get(id: String): CaptchaSession? = sessions[id]

    fun markSolving(id: String) {
        val s = sessions[id] ?: return
        if (s.state.value is CaptchaState.Pending || s.state.value is CaptchaState.Failed) {
            s.setState(CaptchaState.Solving)
        }
    }

    fun markSuccess(id: String) {
        sessions[id]?.setState(CaptchaState.Success)
    }

    fun markFailed(id: String, message: String) {
        sessions[id]?.setState(CaptchaState.Failed(message))
    }

    fun reset(id: String) {
        sessions[id]?.let {
            it.setAutoFailed(false)
            it.setState(CaptchaState.Pending)
        }
    }

    fun remove(id: String) {
        sessions.remove(id)
    }
}

fun localIpAddress(): String {
    return try {
        val interfaces = NetworkInterface.getNetworkInterfaces()
        val candidates = ArrayList<Pair<Int, String>>()
        for (nif in interfaces) {
            if (!nif.isUp || nif.isLoopback || nif.isVirtual) continue
            for (addr in nif.inetAddresses) {
                if (addr is Inet4Address && addr.isSiteLocalAddress && !addr.isLoopbackAddress) {
                    val priority = if (nif.name.startsWith("wlan") || nif.name.startsWith("eth")) 0 else 1
                    candidates.add(priority to addr.hostAddress.orEmpty())
                }
            }
        }
        candidates.sortedBy { it.first }.firstOrNull()?.second ?: "127.0.0.1"
    } catch (_: Exception) {
        "127.0.0.1"
    }
}

/** Tiny HTTP server hosted by the TV. Serves the mobile captcha page and a same-origin relay. */
object LocalWebServer {
    private const val TAG = "KawaWeb"
    private const val PREFERRED_PORT = 8765
    private const val MAX_REQUEST_BODY_BYTES = 1024 * 1024

    @Volatile
    private var serverSocket: ServerSocket? = null

    @Volatile
    var port: Int = 0
        private set
    private val terminator = byteArrayOf(13, 10, 13, 10)
    private val skippedRequestHeaders = setOf(
        "host", "connection", "accept-encoding", "content-length",
        "origin", "referer", "cookie", "user-agent",
    )
    private val rewriteAttrs = listOf(
        "src", "href", "action", "poster", "data-src", "data-url", "data-href", "data-play-url", "formaction",
    )
    private val srcsetAttrs = listOf("srcset", "data-srcset")
    private val nonAdTags = setOf("html", "body", "head")
    private val whitespaceRegex = Regex("\\s+")
    private val cssUrlRegex = Regex("url\\(([^)]+)\\)")
    private val cssImportRegex = Regex("@import\\s+['\"]([^'\"]+)['\"]")

    // Bounded, short-lived daemon workers: a cached pool kept up to 60 s idle threads around
    // and could grow without limit when the phone page opens many connections.
    private val pool = ThreadPoolExecutor(
        0,
        24,
        15L,
        TimeUnit.SECONDS,
        SynchronousQueue(),
        ThreadFactory { r ->
            Thread({
                runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND) }
                r.run()
            }, "kawa-web").apply { isDaemon = true }
        },
    )

    fun ensureStarted(): Int {
        val existing = serverSocket
        if (existing != null && existing.isBound && !existing.isClosed) return port
        synchronized(this) {
            val again = serverSocket
            if (again != null && again.isBound && !again.isClosed) return port
            // Prefer a stable port so an adb forward / phone bookmark keeps working across launches.
            val ss = try {
                ServerSocket(PREFERRED_PORT)
            } catch (_: Exception) {
                ServerSocket(0)
            }
            serverSocket = ss
            port = ss.localPort
            val thread = Thread {
                while (!ss.isClosed) {
                    try {
                        val client = ss.accept()
                        try {
                            pool.execute { handleClient(client) }
                        } catch (_: Exception) {
                            runCatching { client.close() }
                        }
                    } catch (e: Exception) {
                        if (ss.isClosed) break
                        runCatching { Thread.sleep(50) }
                    }
                }
            }
            thread.isDaemon = true
            thread.name = "kawa-web-accept"
            thread.start()
            return port
        }
    }

    private data class HttpReq(
        val method: String,
        val target: String,
        val headers: Map<String, String>,
        val body: ByteArray,
    )

    private fun handleClient(socket: Socket) {
        try {
            socket.soTimeout = 20_000
            val input = BufferedInputStream(socket.getInputStream())
            val req = readRequest(input) ?: return
            val output = socket.getOutputStream()
            route(req, output)
            output.flush()
        } catch (e: Exception) {
            Log.w(TAG, "request failed: ${e.message}")
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun readRequest(input: InputStream): HttpReq? {
        val headerBytes = ByteArrayOutputStream(512)
        var match = 0
        while (true) {
            val b = input.read()
            if (b < 0) return null
            headerBytes.write(b)
            if (b.toByte() == terminator[match]) {
                match++
                if (match == 4) break
            } else {
                match = if (b.toByte() == terminator[0]) 1 else 0
            }
            if (headerBytes.size() > 64 * 1024) return null
        }
        val headerText = headerBytes.toString(Charsets.ISO_8859_1.name())
        val lines = headerText.split("\r\n")
        val first = lines.firstOrNull() ?: return null
        val parts = first.split(" ")
        if (parts.size < 2) return null
        val method = parts[0].uppercase()
        val target = parts[1]
        val headers = LinkedHashMap<String, String>()
        for (i in 1 until lines.size) {
            val line = lines[i]
            val idx = line.indexOf(':')
            if (idx <= 0) continue
            headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
        }
        val contentLength = headers["content-length"]?.toIntOrNull() ?: 0
        if (contentLength < 0 || contentLength > MAX_REQUEST_BODY_BYTES) return null
        val body = ByteArray(contentLength)
        var read = 0
        while (read < contentLength) {
            val n = input.read(body, read, contentLength - read)
            if (n < 0) break
            read += n
        }
        return HttpReq(method, target, headers, body)
    }

    private fun route(req: HttpReq, out: OutputStream) {
        val target = req.target
        val path = target.substringBefore('?')
        if (path.startsWith("/px/") || path.startsWith("/c/") || path.startsWith("/api/s/")) {
            runCatching { Log.i(TAG, "${req.method} ${target.take(400)}") }
        }
        when {
            path == "/" -> respond(
                out,
                200,
                "text/html; charset=utf-8",
                pageHtml("Kawa", "<p>${t("captcha.no_active_session")}</p>")
            )

            path.startsWith("/c/") -> {
                val key = path.removePrefix("/c/").trimEnd('/')
                val id = if (key.length == 32) key else CaptchaBroker.resolvePhoneLink(key)
                handlePage(id.orEmpty(), req, out)
            }

            path.startsWith("/px/") -> {
                val params = parseQuery(target.substringAfter('?', ""))
                if (params["u"] != null) {
                    handleProxy(path.removePrefix("/px/"), params, req, out)
                } else {
                    handleFallback(req, out)
                }
            }

            path.startsWith("/api/s/") -> handleApi(
                path.removePrefix("/api/s/"),
                parseQuery(target.substringAfter('?', "")),
                req,
                out,
            )

            path == "/favicon.ico" -> respond(out, 204, "text/plain", "")
            else -> handleFallback(req, out)
        }
    }

    /**
     * Relative/dynamic navigations inside the proxied page (for example embedded player buttons)
     * resolve against the TV's server origin. Redirect them through the proxy using the page's
     * upstream URL from the Referer header instead of returning 404.
     */
    private fun handleFallback(req: HttpReq, out: OutputStream) {
        val referer = req.headers["referer"].orEmpty()
        val refPathQuery = referer.substringAfter("://", "").substringAfter('/', "")
        if (!refPathQuery.startsWith("px/")) {
            runCatching { Log.i(TAG, "fallback 404 ${req.method} ${req.target.take(200)} referer=$referer") }
            respond(out, 404, "text/plain; charset=utf-8", "not found")
            return
        }
        val id = refPathQuery.removePrefix("px/").substringBefore('?').substringBefore('/')
        val query = refPathQuery.substringAfter('?', "")
        val upstream = parseQuery(query)["u"]?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrNull() }
        if (id.isBlank() || id.any { !it.isLetterOrDigit() } || upstream.isNullOrBlank() ||
            !isHttpUrl(upstream) || CaptchaBroker.get(id) == null
        ) {
            respond(out, 404, "text/plain; charset=utf-8", "not found")
            return
        }
        val upstreamHost = runCatching { URI(upstream).host?.lowercase() }.getOrNull().orEmpty()
        if (upstreamHost.isBlank() || isLocalHost(upstreamHost)) {
            respond(out, 404, "text/plain; charset=utf-8", "not found")
            return
        }
        val target = req.target
        val relative = if (target.startsWith("/px/")) target.removePrefix("/px/") else target
        val abs = absoluteUrl(upstream, relative)
        if (abs == null || !(abs.startsWith("http://") || abs.startsWith("https://"))) {
            respond(out, 404, "text/plain; charset=utf-8", "not found")
            return
        }
        val proxied = "/px/$id?u=" + URLEncoder.encode(abs, "UTF-8")
        runCatching { Log.i(TAG, "fallback redirect $relative -> $abs") }
        val sb = StringBuilder()
        sb.append("HTTP/1.1 302 Found\r\n")
        sb.append("Location: $proxied\r\n")
        sb.append("Content-Length: 0\r\n")
        sb.append("Connection: close\r\n\r\n")
        out.write(sb.toString().toByteArray(Charsets.ISO_8859_1))
    }

    private fun handlePage(id: String, req: HttpReq, out: OutputStream) {
        val session = CaptchaBroker.get(id)
        if (session == null) {
            respond(
                out,
                404,
                "text/html; charset=utf-8",
                pageHtml("Kawa", "<p>${t("captcha.this_session_has_expired")}</p>")
            )
            return
        }
        if (CaptchaRemote.get(id) != null) {
            respond(out, 200, "text/html; charset=utf-8", remotePageHtml(id, session))
            return
        }
        val proxyUrl = "/px/$id?u=" + URLEncoder.encode(session.targetUrl, "UTF-8")
        val html = pageHtml(
            t("captcha.verification"),
            """
            <p class="lead">${
                t("captcha.solve_for_html", escapeHtml(session.provider))
            }</p>
            <p class="muted">${
                t("captcha.the_stream_starts_automatically_once_you_are_done")
            }</p>
            <div id="frame-wrap">
              <iframe id="frame" src="$proxyUrl" allow="clipboard-write" sandbox="allow-scripts allow-same-origin allow-forms"></iframe>
            </div>
            <p class="muted small">${
                t("captcha.if_the_window_does_not_load")
            } <a id="direct" href="${escapeHtml(session.targetUrl)}" target="_blank" rel="noopener">${
                t("captcha.open_directly")
            }</a></p>
            <div id="status">
              <button id="done" class="btn">${t("captcha.verification_complete")}</button>
            </div>
            <div id="result" class="hidden"></div>
            <script>
              (function(){
                var id = ${jsString(id)};
                var done = document.getElementById('done');
                var status = document.getElementById('status');
                var result = document.getElementById('result');
                var frameWrap = document.getElementById('frame-wrap');
                function showResult(html){ status.classList.add('hidden'); frameWrap.classList.add('hidden'); result.classList.remove('hidden'); result.innerHTML = html; }
                done.addEventListener('click', function(){
                  done.disabled = true;
                  done.textContent = '${t("captcha.checking")}';
                  fetch('/api/s/' + id + '/done', {method:'POST'}).catch(function(){});
                  poll();
                });
                var timer = null;
                function poll(){
                  fetch('/api/s/' + id + '/status').then(function(r){ return r.json(); }).then(function(s){
                    if (s.state === 'success') {
                      clearTimeout(timer);
                      showResult('<div class="ok">${
                t("captcha.done_you_can_close_this_tab_now")
            }</div>');
                    } else if (s.state === 'failed') {
                      clearTimeout(timer);
                      frameWrap.classList.add('hidden');
                      status.classList.add('hidden');
                      result.classList.remove('hidden');
                      result.innerHTML = '<div class="err">${
                t("captcha.verification_failed")
            }' + (s.message ? ': ' + escapeHtml(s.message) : '') + '</div><button class="btn" id="retry">${
                t("common.try_again")
            }</button>';
                      document.getElementById('retry').addEventListener('click', function(){
                        fetch('/api/s/' + id + '/retry', {method:'POST'}).then(function(){ location.reload(); });
                      });
                    } else {
                      timer = setTimeout(poll, 700);
                    }
                  }).catch(function(){ timer = setTimeout(poll, 1200); });
                }
                poll();
                function escapeHtml(v){ var d=document.createElement('div'); d.textContent=v||''; return d.innerHTML; }
              })();
            </script>
            """.trimIndent(),
        )
        respond(out, 200, "text/html; charset=utf-8", html)
    }

    private fun handleApi(rest: String, params: Map<String, String>, req: HttpReq, out: OutputStream) {
        val id = rest.substringBefore('/')
        val action = rest.substringAfter('/', "")
        val session = CaptchaBroker.get(id)
        if (session == null) {
            respondJson(
                out,
                "{\"state\":\"failed\",\"message\":${jsString(t("captcha.session_expired"))}}"
            )
            return
        }
        when (action) {
            "frame" -> handleFrame(id, params, out)
            "input" -> handleInput(id, params, out)
            "done" -> {
                CaptchaBroker.markSolving(id)
                respondJson(out, "{\"state\":\"solving\"}")
            }

            "retry" -> {
                CaptchaBroker.reset(id)
                respondJson(out, "{\"state\":\"pending\"}")
            }

            "status" -> {
                val state = session.state.value
                val body = when (state) {
                    is CaptchaState.Pending -> "{\"state\":\"pending\"}"
                    is CaptchaState.Solving -> "{\"state\":\"solving\"}"
                    is CaptchaState.Success -> "{\"state\":\"success\"}"
                    is CaptchaState.Failed -> "{\"state\":\"failed\",\"message\":${jsString(state.message)}}"
                }
                respondJson(out, body)
            }

            else -> respondJson(out, "{\"state\":\"unknown\"}")
        }
    }

    private fun handleFrame(id: String, params: Map<String, String>, out: OutputStream) {
        val control = CaptchaRemote.get(id)
        if (control == null) {
            respond(out, 204, "text/plain", "")
            return
        }
        val since = params["since"]?.toLongOrNull() ?: -1L
        val frame = control.awaitFrame(since, 1100L)
        if (frame == null) {
            respond(out, 204, "text/plain", "")
            return
        }
        val sb = StringBuilder()
        sb.append("HTTP/1.1 200 OK\r\n")
        sb.append("Content-Type: image/jpeg\r\n")
        sb.append("Content-Length: ${frame.jpeg.size}\r\n")
        sb.append("Cache-Control: no-store\r\n")
        sb.append("X-Kawa-Seq: ${frame.seq}\r\n")
        sb.append("X-Kawa-Width: ${frame.width}\r\n")
        sb.append("X-Kawa-Height: ${frame.height}\r\n")
        sb.append("Connection: close\r\n\r\n")
        out.write(sb.toString().toByteArray(Charsets.ISO_8859_1))
        out.write(frame.jpeg)
    }

    private fun handleInput(id: String, params: Map<String, String>, out: OutputStream) {
        val control = CaptchaRemote.get(id)
        if (control == null) {
            respondJson(out, "{\"ok\":false}")
            return
        }
        when (params["type"]) {
            "tap" -> {
                val nx = params["nx"]?.toFloatOrNull()
                val ny = params["ny"]?.toFloatOrNull()
                if (nx != null && ny != null) control.tap(nx, ny)
            }

            "scroll" -> {
                val dy = params["dy"]?.toFloatOrNull() ?: 0f
                if (dy != 0f) control.scroll(dy)
            }

            "back" -> control.back()
            "reload" -> control.reload()
        }
        respondJson(out, "{\"ok\":true}")
    }

    private fun remotePageHtml(id: String, session: CaptchaSession): String {
        val body = """
            <p class="lead">${
            t("captcha.solve_for_html", escapeHtml(session.provider))
        }</p>
            <p class="muted small">${
            t("captcha.you_control_the_browser_running_on_the_tv_tap_the_image_to_click")
        }</p>
            <div id="view-wrap">
              <div id="loader">${t("captcha.loading_screen")}</div>
              <img id="screen" alt="${t("captcha.tv_browser")}" draggable="false">
            </div>
            <div id="controls">
              <div class="row">
                <button id="back" class="btn small-btn">${t("common.back")}</button>
                <button id="reload" class="btn small-btn">${t("captcha.reload")}</button>
                                <button id="zoom" class="btn small-btn">1×</button>
              </div>
              <button id="done" class="btn">${t("captcha.verification_complete")}</button>
            </div>
            <div id="result" class="hidden"></div>
            <style>
              body { padding: 12px; }
              .card { max-width: 960px; }
              h1 { font-size: 18px; margin: 4px 0 8px; }
              .lead { font-size: 15px; margin: 0 0 2px; }
              .muted { margin: 0 0 8px; }
              #view-wrap { background: #000; border-radius: 14px; overflow: auto; margin: 8px 0; text-align: center; min-height: 120px; }
              #screen { display: block; width: 100%; height: auto; background: #000; touch-action: pan-x pinch-zoom; user-select: none; -webkit-user-drag: none; }
              #loader { color: #9ca3bc; padding: 20px 12px; font-size: 14px; }
              .row { display: flex; gap: 10px; }
              .small-btn { flex: 1; margin-top: 0; padding: 10px; font-size: 15px; background: #23283a; }
              #done { padding: 12px; font-size: 16px; margin-top: 10px; }
            </style>
            <script>
              (function(){
                var id = ${jsString(id)};
                var img = document.getElementById('screen');
                var loader = document.getElementById('loader');
                var controls = document.getElementById('controls');
                var viewWrap = document.getElementById('view-wrap');
                var result = document.getElementById('result');
                var done = document.getElementById('done');
                var seq = -1;
                var rendered = 0;
                var stopped = false;
                function pollFrame(){
                  if (stopped) return;
                  var nextDelay = 40;
                  fetch('/api/s/' + id + '/frame?since=' + seq).then(function(r){
                    if (r.status === 200) {
                      var s = parseInt(r.headers.get('X-Kawa-Seq') || '0', 10);
                      if (s > seq) {
                        seq = s;
                        return r.blob().then(function(b){
                          var url = URL.createObjectURL(b);
                          var old = img.getAttribute('data-url');
                          img.src = url;
                          img.setAttribute('data-url', url);
                          if (old) { try { URL.revokeObjectURL(old); } catch(e){} }
                          loader.style.display = 'none';
                          rendered++;
                        });
                      }
                    } else {
                      nextDelay = 300;
                    }
                  }).catch(function(){ nextDelay = 400; }).then(function(){ setTimeout(pollFrame, nextDelay); });
                }
                pollFrame();
                function send(params){
                  var q = Object.keys(params).map(function(k){ return encodeURIComponent(k)+'='+encodeURIComponent(params[k]); }).join('&');
                  fetch('/api/s/' + id + '/input?' + q).catch(function(){});
                }
                var zoom = document.getElementById('zoom');
                                var scale = 1;
                                zoom.onclick = function(){
                                  scale = scale === 1 ? 1.5 : scale === 1.5 ? 2 : 1;
                                  img.style.width = (scale * 100) + '%';

                                  zoom.textContent = scale + '×';
                                };
                                var startX = 0, startY = 0, tracking = false;
                img.addEventListener('pointerdown', function(e){ tracking = true; startX = e.clientX; startY = e.clientY; });
                img.addEventListener('pointercancel', function(){ tracking = false; });
                img.addEventListener('pointerup', function(e){
                  if (!tracking) return;
                  tracking = false;
                  var r = img.getBoundingClientRect();
                  if (r.width <= 0 || r.height <= 0) return;
                  var nx = (e.clientX - r.left) / r.width;
                  var ny = (e.clientY - r.top) / r.height;
                  if (nx < 0 || nx > 1 || ny < 0 || ny > 1) return;
                  var dx = e.clientX - startX;
                  var dy = e.clientY - startY;
                  if (Math.abs(dy) > 14 && Math.abs(dy) > Math.abs(dx)) {
                    send({ type: 'scroll', dy: ((startY - e.clientY) / r.height).toFixed(4) });
                  } else if (Math.abs(dx) <= 14) {
                    send({ type: 'tap', nx: nx.toFixed(4), ny: ny.toFixed(4) });
                  }
                });
                document.getElementById('back').addEventListener('click', function(){ send({ type: 'back' }); });
                document.getElementById('reload').addEventListener('click', function(){ send({ type: 'reload' }); });
                function escapeHtml(v){ var d=document.createElement('div'); d.textContent=v||''; return d.innerHTML; }
                function showResult(html){
                  stopped = true;
                  controls.classList.add('hidden');
                  viewWrap.classList.add('hidden');
                  result.classList.remove('hidden');
                  result.innerHTML = html;
                }
                done.addEventListener('click', function(){
                  done.disabled = true;
                  done.textContent = '${t("captcha.checking")}';
                  fetch('/api/s/' + id + '/done', {method:'POST'}).catch(function(){});
                  pollStatus();
                });
                var timer = null;
                function pollStatus(){
                  fetch('/api/s/' + id + '/status').then(function(r){ return r.json(); }).then(function(s){
                    if (s.state === 'success') {
                      clearTimeout(timer);
                      showResult('<div class="ok">${
            t("captcha.done_you_can_close_this_tab_now")
        }</div>');
                    } else if (s.state === 'failed') {
                      clearTimeout(timer);
                      result.classList.remove('hidden');
                      result.style.display = 'block';
                      result.innerHTML = '<div class="err">${
            t("captcha.verification_failed")
        }' + (s.message ? ': ' + escapeHtml(s.message) : '') + '</div><button class="btn" id="retry">${
            t("common.try_again")
        }</button>';
                      document.getElementById('retry').addEventListener('click', function(){
                        fetch('/api/s/' + id + '/retry', {method:'POST'}).then(function(){ location.reload(); });
                      });
                    } else {
                      timer = setTimeout(pollStatus, 700);
                    }
                  }).catch(function(){ timer = setTimeout(pollStatus, 1200); });
                }
              })();
            </script>
        """.trimIndent()
        return pageHtml(t("captcha.verification"), body)
    }

    // -------------------------------------------------------------- Proxy

    private fun handleProxy(id: String, params: Map<String, String>, req: HttpReq, out: OutputStream) {
        val rawTarget = params["u"] ?: return respond(out, 400, "text/plain", "missing url")
        val upstreamUrl = runCatching { URLDecoder.decode(rawTarget, "UTF-8") }.getOrNull()
            ?: return respond(out, 400, "text/plain", "bad url")
        val session = CaptchaBroker.get(id)
            ?: return respond(out, 404, "text/plain; charset=utf-8", "not found")
        val sessionReferer = session.refererUrl

        if (!isHttpUrl(upstreamUrl)) {
            return respond(out, 400, "text/plain", "bad url")
        }
        val upstreamHost = runCatching { URI(upstreamUrl).host?.lowercase() }.getOrNull().orEmpty()
        if (upstreamHost.isBlank() || isLocalHost(upstreamHost)) {
            return respond(out, 403, "text/plain; charset=utf-8", "forbidden host")
        }
        if (isAdHost(upstreamHost)) {
            respond(out, 204, "text/plain", "")
            return
        }

        val headersMap = LinkedHashMap<String, String>()
        for ((k, v) in req.headers) {
            when {
                k in skippedRequestHeaders -> continue
                k.startsWith("sec-ch-ua") || k.startsWith("proxy-") -> continue
                else -> headersMap[k] = v
            }
        }
        // Include cookies the phone's JS set via document.cookie; prefer them over stale jar values.
        val cookies = LinkedHashMap<String, String>()
        fun absorbCookies(header: String?) {
            header?.split(';')?.forEach { part ->
                val idx = part.indexOf('=')
                if (idx <= 0) return@forEach
                val name = part.substring(0, idx).trim()
                val value = part.substring(idx + 1).trim()
                if (name.isNotBlank()) cookies[name] = value
            }
        }

        val sessionHosts = listOfNotNull(
            runCatching { URI(session.targetUrl).host?.lowercase() }.getOrNull(),
            session.refererUrl?.let { runCatching { URI(it).host?.lowercase() }.getOrNull() },
        )
        val sameSiteAsSession = sessionHosts.any { h ->
            upstreamHost == h || upstreamHost.endsWith(".$h") || h.endsWith(".$upstreamHost")
        }
        if (sameSiteAsSession) absorbCookies(Net.cookieHeader(upstreamUrl))
        absorbCookies(req.headers["cookie"])
        if (cookies.isNotEmpty()) {
            headersMap["Cookie"] = cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }
        }
        // Map browser referer back to upstream
        val browserReferer = req.headers["referer"]
        if (browserReferer != null && browserReferer.contains("/px/")) {
            headersMap["Referer"] = upstreamUrl
        } else if (sessionReferer != null) {
            headersMap["Referer"] = sessionReferer
        }
        headersMap["Accept-Language"] = "de-DE,de;q=0.9,en;q=0.6"

        val requestBody = if (req.method == "POST" || req.method == "PUT") {
            req.body
        } else null
        val builder = try {
            // Match the app's later retry request exactly: clearance cookies are UA-bound.
            val sessionUa = if (!session.scrollToSelector.isNullOrBlank()) Net.DESKTOP_UA else Net.UA
            okhttp3.Request.Builder()
                .url(upstreamUrl)
                .header("User-Agent", sessionUa)
        } catch (e: Exception) {
            return respond(out, 400, "text/plain; charset=utf-8", "bad url: ${e.message}")
        }
        for ((k, v) in headersMap) builder.header(k, v)
        if (requestBody != null) {
            val ct = req.headers["content-type"] ?: "application/octet-stream"
            builder.method(req.method, requestBody.toRequestBody(ct.toMediaTypeOrNull()))
        }
        val resp = try {
            Net.hostNoRedirectClient.newCall(builder.build()).execute()
        } catch (e: Exception) {
            return respond(
                out,
                502,
                "text/plain; charset=utf-8",
                t("captcha.upstream_error", e.message)
            )
        }
        resp.use { r ->
            val code = r.code
            val contentType = r.header("Content-Type") ?: "application/octet-stream"
            val location = r.header("Location")
            if (code in 300..399 && !location.isNullOrBlank()) {
                val next = absoluteUrl(upstreamUrl, location) ?: upstreamUrl
                val nextHost = runCatching { URI(next).host?.lowercase() }.getOrNull().orEmpty()
                if (!isHttpUrl(next) || nextHost.isBlank() || isLocalHost(nextHost)) {
                    writeResponse(out, 502, "text/plain; charset=utf-8", "bad redirect".toByteArray())
                    return
                }
                val proxied = "/px/$id?u=" + URLEncoder.encode(next, "UTF-8")
                val hdrs = StringBuilder()
                hdrs.append("HTTP/1.1 302 Found\r\n")
                hdrs.append("Location: $proxied\r\n")
                hdrs.append("Content-Length: 0\r\n")
                r.headers("Set-Cookie").forEach { c ->
                    val simple = cookieRewrite(c)
                    if (simple != null) hdrs.append("Set-Cookie: $simple\r\n")
                }
                hdrs.append("Connection: close\r\n\r\n")
                out.write(hdrs.toString().toByteArray())
                return
            }
            val bytes = r.body?.bytes() ?: ByteArray(0)
            val lowerType = contentType.lowercase()
            if (lowerType.contains("text/html") && looksLikeHtml(bytes)) {
                val html = String(bytes, Charsets.UTF_8)
                val rewritten = rewriteHtml(id, upstreamUrl, html)
                val respBytes = rewritten.toByteArray(Charsets.UTF_8)
                writeResponse(
                    out,
                    code,
                    "text/html; charset=utf-8",
                    respBytes,
                    r.headers("Set-Cookie"),
                    keepSetCookie = true
                )
            } else if (lowerType.contains("text/css")) {
                val css = String(bytes, Charsets.UTF_8)
                val rewritten = rewriteCss(id, upstreamUrl, css)
                writeResponse(
                    out,
                    code,
                    "text/css; charset=utf-8",
                    rewritten.toByteArray(Charsets.UTF_8),
                    r.headers("Set-Cookie"),
                    keepSetCookie = true
                )
            } else {
                writeResponse(out, code, contentType, bytes, r.headers("Set-Cookie"), keepSetCookie = true)
            }
        }
    }

    private fun cookieRewrite(cookie: String): String? {
        val parts = cookie.split(';').map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.isEmpty()) return null
        val kept = ArrayList<String>()
        kept.add(parts[0])
        for (p in parts.drop(1)) {
            val lower = p.lowercase()
            if (lower.startsWith("domain=") || lower.startsWith("secure") || lower.startsWith("samesite=") ||
                lower.startsWith("path=") || lower.startsWith("httponly") || lower.startsWith("max-age=") || lower.startsWith(
                    "expires="
                )
            ) continue
            kept.add(p)
        }
        kept.add("Path=/")
        return kept.joinToString("; ")
    }

    private fun writeResponse(
        out: OutputStream,
        code: Int,
        contentType: String,
        body: ByteArray,
        setCookies: List<String> = emptyList(),
        keepSetCookie: Boolean = false,
    ) {
        val sb = StringBuilder()
        sb.append("HTTP/1.1 $code ${statusText(code)}\r\n")
        sb.append("Content-Type: $contentType\r\n")
        sb.append("Content-Length: ${body.size}\r\n")
        sb.append("Cache-Control: no-store\r\n")
        if (keepSetCookie) {
            setCookies.forEach { c -> cookieRewrite(c)?.let { sb.append("Set-Cookie: $it\r\n") } }
        }
        sb.append("Connection: close\r\n\r\n")
        out.write(sb.toString().toByteArray(Charsets.ISO_8859_1))
        out.write(body)
    }

    private fun looksLikeHtml(bytes: ByteArray): Boolean {
        if (bytes.isEmpty()) return false
        val head = String(bytes, 0, minOf(bytes.size, 512), Charsets.UTF_8).trimStart().lowercase()
        return head.startsWith("<!doctype") || head.startsWith("<html") ||
                head.contains("<head") || head.contains("<body") || head.contains("<script") ||
                head.contains("<div") || head.contains("<meta") || head.contains("<title")
    }

    private fun statusText(code: Int): String = when (code) {
        200 -> "OK"; 204 -> "No Content"; 302 -> "Found"; 400 -> "Bad Request"; 403 -> "Forbidden"
        404 -> "Not Found"; 500 -> "Internal Server Error"; 502 -> "Bad Gateway"; else -> "OK"
    }

    private fun rewriteHtml(id: String, upstreamUrl: String, html: String): String {
        val doc: Document = try {
            Jsoup.parse(html, upstreamUrl)
        } catch (_: Exception) {
            return html
        }
        doc.select("base").remove()
        sanitizeAds(doc, upstreamUrl)
        val prefix = "/px/$id?u="
        fun proxy(abs: String): String = prefix + URLEncoder.encode(abs, "UTF-8")
        fun rewriteAttr(element: org.jsoup.nodes.Element, attr: String) {
            if (!element.hasAttr(attr)) return
            val raw = element.attr(attr).trim()
            if (raw.isBlank() || raw.startsWith("#") || raw.startsWith("javascript:") ||
                raw.startsWith("data:") || raw.startsWith("mailto:") || raw.startsWith("blob:")
            ) return
            if (raw.startsWith(prefix)) return
            val abs = absoluteUrl(upstreamUrl, raw) ?: return
            element.attr(attr, proxy(abs))
        }
        for (el in doc.select("[src], [href], [action], [poster], [data-src], [data-url], [data-href], [data-play-url], [formaction]")) {
            for (attr in rewriteAttrs) {
                rewriteAttr(el, attr)
            }
            for (attr in srcsetAttrs) {
                if (el.hasAttr(attr)) {
                    val parts = el.attr(attr).split(',').mapNotNull { part ->
                        val bits = part.trim().split(whitespaceRegex)
                        if (bits.isEmpty() || bits[0].isBlank()) return@mapNotNull null
                        if (bits[0].startsWith("data:")) return@mapNotNull null
                        val abs = absoluteUrl(upstreamUrl, bits[0]) ?: return@mapNotNull null
                        val rest = bits.drop(1).joinToString(" ")
                        proxy(abs) + if (rest.isNotBlank()) " $rest" else ""
                    }
                    if (parts.isNotEmpty()) el.attr(attr, parts.joinToString(", "))
                }
            }
            if (el.hasAttr("style")) {
                el.attr("style", rewriteCss(id, upstreamUrl, el.attr("style")))
            }
        }
        for (style in doc.select("style")) {
            style.text(rewriteCss(id, upstreamUrl, style.data()))
        }
        val script = """
            (function(){
              var P = ${jsString(prefix)};
              var UP = ${jsString(upstreamUrl)};
              function rw(u){
                if (u == null) return u;
                try {
                  u = String(u);
                  if (u.indexOf(P) >= 0) return u;
                  if (u.indexOf('data:') === 0 || u.indexOf('blob:') === 0 || u.indexOf('javascript:') === 0 || u.indexOf('about:') === 0 || u.charAt(0) === '#') return u;
                  var abs = new URL(u, UP).href;
                  return P + encodeURIComponent(abs);
                } catch(e){ return u; }
              }
              window.__kawaProxy = rw;
              try { window.open = function(){ return null; }; } catch(e){}
              var of = window.fetch;
              if (of) {
                window.fetch = function(input, init){
                  try {
                    if (typeof input === 'string') input = rw(input);
                    else if (input && input.url) input = new Request(rw(input.url), input);
                  } catch(e){}
                  return of.call(this, input, init);
                };
              }
              var ox = XMLHttpRequest.prototype.open;
              XMLHttpRequest.prototype.open = function(method, url){
                var args = Array.prototype.slice.call(arguments);
                try { args[1] = rw(args[1]); } catch(e){}
                return ox.apply(this, args);
              };
              try {
                var mo = new MutationObserver(function(muts){
                  muts.forEach(function(m){
                    m.addedNodes && m.addedNodes.forEach(function(n){
                      if (n.nodeType !== 1) return;
                      var els = [n].concat(Array.prototype.slice.call(n.querySelectorAll ? n.querySelectorAll('[src],[href],[action]') : []));
                      els.forEach(function(el){
                        ['src','href','action'].forEach(function(a){
                          if (el.hasAttribute && el.hasAttribute(a)) {
                            var v = el.getAttribute(a);
                            var r = rw(v);
                            if (r !== v) el.setAttribute(a, r);
                          }
                        });
                      });
                    });
                  });
                });
                mo.observe(document.documentElement, {childList:true, subtree:true});
              } catch(e){}
            })();
        """.trimIndent()
        try {
            val style = doc.head().prependElement("style")
            style.appendChild(org.jsoup.nodes.DataNode(adBlockCss))
            val s = doc.head().prependElement("script")
            s.attr("type", "text/javascript")
            s.appendChild(org.jsoup.nodes.DataNode(script))
        } catch (_: Exception) {
        }
        return doc.outerHtml()
    }

    internal val AdHostParts = listOf(
        "doubleclick", "googlesyndication", "googleadservices", "adservice.google", "amazon-adsystem",
        "exoclick", "exosrv", "juicyads", "trafficjunky", "trafficfactory", "popads", "popcash",
        "propellerads", "adsterra", "onclickads", "clickadu", "hilltopads", "mgid.com", "taboola",
        "outbrain.com", "revcontent", "adnxs", "criteo", "pubmatic", "rubiconproject", "openx",
        "a-ads.com", "adcash", "bidvertiser", "adroll", "quantserve", "scorecardresearch",
        "adnetwork", "adsystem", "adserver", "popunder", "ad-srv", "adskeeper", "admaven",
        "galaksion", "pushnami", "zeropark", "voluum", "trafficstars", "tsyndicate", "realsrv",
        "exdynsrv", "bngtrk", "marketgid", "luckyads", "adprovider", "ad-delivery", "adsrvr",
        "casalemedia", "contextweb", "sharethrough", "spotxchange", "teads.tv", "yieldmo",
        "smaato", "inmobi", "applovin", "unityads", "vungle", "adcolony", "chartboost",
        "startapp", "leadbolt", "adblockdetector", "netriven", "popads", "adnxs",
        // Hoster ad scripts/networks: Filemoon's llvpn tag, its ExoClick VAST/creative hosts and
        // the popunder/tracker domains used by Doodstream and Filemoon pages.
        "llvpn", "luugy", "magsrv", "bxcdn", "adsco.re", "eartismadeofl", "ukankingwithea",
        "ozotypealisp", "vaguityapsisgoalee", "antsyunboned", "blockadsnot",
    )

    internal fun isAdHost(host: String): Boolean {
        if (host.isBlank()) return false
        return AdHostParts.any { host.contains(it) }
    }

    private val AdTokenRegex = Regex(
        "(?i)(^|[-_ ])(ads?|advert|adverts|advertisement|adsbygoogle|adserver|adslot|adunit|adbox|adwrap|adwidget|popunder|popads|sponsored)([-_ ]|$)"
    )

    private val adBlockCss = """
        ins.adsbygoogle,
        iframe[src*="doubleclick"], iframe[src*="googlesyndication"], iframe[src*="exoclick"],
        [id^="ad-"], [id$="-ad"], [id*="_ad_"], [id*="advert"], [id*="popunder"],
        [class^="ad-"], [class$="-ad"], [class*=" ad-"], [class*="advert"], [class*="popunder"],
        [class*="adsbygoogle"] {
          display: none !important;
          visibility: hidden !important;
          pointer-events: none !important;
        }
    """.trimIndent()

    private fun sanitizeAds(doc: Document, upstreamUrl: String) {
        // Drop third-party ad/tracker scripts, iframes, images and embeds.
        for (el in doc.select("script[src], iframe[src], img[src], embed[src], object[data], link[href]")) {
            val attr = when {
                el.hasAttr("src") -> "src"
                el.hasAttr("data") -> "data"
                else -> "href"
            }
            val raw = el.attr(attr).trim()
            if (raw.isBlank() || raw.startsWith("data:")) continue
            val abs = absoluteUrl(upstreamUrl, raw) ?: continue
            val host = runCatching { URI(abs).host?.lowercase() }.getOrNull().orEmpty()
            if (isAdHost(host)) el.remove()
        }
        // Drop common ad containers by id/class token.
        val all = doc.body().allElements.toList()
        for (el in all) {
            if (el.tagName() in nonAdTags) continue
            val tokens = (el.id() + " " + el.className()).split(whitespaceRegex)
            if (tokens.any { it.isNotBlank() && AdTokenRegex.matches(it) }) {
                el.remove()
            }
        }
    }

    private fun rewriteCss(id: String, upstreamUrl: String, css: String): String {
        val prefix = "/px/$id?u="
        fun proxy(raw: String): String {
            val v = raw.trim('\'', '"', ' ')
            if (v.isBlank() || v.startsWith("data:") || v.startsWith("#") || v.startsWith("javascript:")) return raw
            if (v.any { it == '"' || it == '\'' || it == '\n' || it == '\r' || it == ';' || it == '{' || it == '}' }) return raw
            val abs = absoluteUrl(upstreamUrl, v) ?: return raw
            return prefix + URLEncoder.encode(abs, "UTF-8")
        }

        var result = cssUrlRegex.replace(css) { m ->
            val inner = m.groupValues[1]
            "url(" + proxy(inner) + ")"
        }
        result = cssImportRegex.replace(result) { m ->
            "@import '" + proxy(m.groupValues[1]) + "'"
        }
        return result
    }

    // ------------------------------------------------------------- helpers

    private fun parseQuery(query: String): Map<String, String> {
        if (query.isBlank()) return emptyMap()
        val out = LinkedHashMap<String, String>()
        for (pair in query.split('&')) {
            val k = pair.substringBefore('=')
            val v = pair.substringAfter('=', "")
            out[URLDecoder.decode(k, "UTF-8")] = v
        }
        return out
    }

    private fun respond(out: OutputStream, code: Int, contentType: String, body: String) {
        writeResponse(out, code, contentType, body.toByteArray(Charsets.UTF_8))
    }

    private fun respondJson(out: OutputStream, json: String) {
        writeResponse(out, 200, "application/json; charset=utf-8", json.toByteArray(Charsets.UTF_8))
    }

    private fun escapeHtml(s: String): String = s
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;").replace("'", "&#39;")

    private fun jsString(s: String): String = org.json.JSONObject.quote(s)

    private fun pageHtml(title: String, body: String): String = """
        <!DOCTYPE html>
        <html lang="de">
        <head>
          <meta charset="utf-8">
          <meta name="viewport" content="width=device-width, initial-scale=1">
          <title>${escapeHtml(title)}</title>
          <style>
            * { box-sizing: border-box; }
            body { margin: 0; padding: 20px; background: #07080d; color: #f4f5fa;
                   font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif; }
            .card { max-width: 560px; margin: 0 auto; }
            h1 { font-size: 22px; margin: 8px 0 16px; }
            .lead { font-size: 16px; margin: 0 0 4px; }
            .muted { color: #9ca3bc; font-size: 14px; margin: 0 0 16px; }
            .small { font-size: 13px; }
            #frame-wrap { background: #10131d; border-radius: 14px; overflow: hidden; margin: 16px 0;
                          height: 62vh; min-height: 360px; }
            #frame { width: 100%; height: 100%; border: 0; background: #fff; }
            .btn { display: block; width: 100%; padding: 16px; border: 0; border-radius: 12px;
                   background: #637cf9; color: #fff; font-size: 17px; font-weight: 600; margin-top: 14px; }
            .btn[disabled] { opacity: .6; }
            .ok { background: #12331f; color: #8ff0b0; border-radius: 14px; padding: 24px; text-align: center; font-size: 18px; font-weight: 600; }
            .err { background: #3a1618; color: #ffb4b4; border-radius: 14px; padding: 20px; text-align: center; margin-bottom: 14px; }
            .hidden { display: none; }
            a { color: #a9b7ff; }
          </style>
        </head>
        <body>
          <div class="card">
            <h1>Kawa · ${t("captcha.verification")}</h1>
            $body
          </div>
        </body>
        </html>
    """.trimIndent()
}
