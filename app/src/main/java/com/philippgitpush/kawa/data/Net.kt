package com.philippgitpush.kawa.data

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import okhttp3.Cache
import okhttp3.Call
import okhttp3.Callback
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager
import java.security.SecureRandom
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class Fetched(
    val doc: Document,
    val html: String,
    val finalUrl: String,
    val code: Int,
)

internal data class RawResponse(
    val html: String,
    val finalUrl: String,
    val code: Int,
)

/** Bounded per-key mutex pool used to coalesce identical in-flight work. */
internal class KeyLocks(private val maxEntries: Int = 64) {
    private val locks = object : LinkedHashMap<String, Mutex>(maxEntries + 1, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Mutex>?): Boolean =
            size > maxEntries
    }

    fun lock(key: String): Mutex = synchronized(locks) {
        locks.getOrPut(key) { Mutex() }
    }
}

internal fun sanitizeHeaderName(name: String): String? {
    val trimmed = name.trim()
    if (trimmed.isEmpty()) return null
    for (c in trimmed) {
        if (c <= ' ' || c == ':' || c.code >= 127) return null
    }
    return trimmed
}

internal fun sanitizeHeaderValue(value: String): String {
    val sb = StringBuilder(value.length)
    for (c in value) {
        if (c == '\r' || c == '\n' || c == '\u0000') continue
        if (c == '\t' || c >= ' ') sb.append(c)
    }
    return sb.toString()
}

internal fun sanitizeReferer(referer: String?): String? =
    referer?.let(::sanitizeHeaderValue)?.trim()?.takeIf { it.isNotEmpty() }

object Net {
    const val UA =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    const val MOBILE_UA = UA

    /** Keeps page requests and the embedded browser on the same desktop layout. */
    const val DESKTOP_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    private object MemoryCookieJar : okhttp3.CookieJar {
        private val cookies = ArrayList<okhttp3.Cookie>()
        override fun saveFromResponse(url: okhttp3.HttpUrl, cookies: List<okhttp3.Cookie>) {
            synchronized(this) {
                val now = System.currentTimeMillis()
                for (c in cookies) {
                    this.cookies.removeAll { it.name == c.name && it.domain == c.domain && it.path == c.path }
                    if (c.expiresAt > now) this.cookies.add(c)
                }
            }
        }

        override fun loadForRequest(url: okhttp3.HttpUrl): List<okhttp3.Cookie> = synchronized(this) {
            val now = System.currentTimeMillis()
            cookies.removeAll { it.expiresAt <= now }
            cookies.filter { it.matches(url) }
        }

        fun header(url: okhttp3.HttpUrl): String? = synchronized(this) {
            loadForRequest(url).joinToString("; ") { "${it.name}=${it.value}" }.ifBlank { null }
        }
    }

    private val cookieJar: okhttp3.CookieJar = MemoryCookieJar

    private data class RequestKey(
        val client: OkHttpClient,
        val url: String,
        val referer: String?,
        val headers: Map<String, String>,
    )

    private data class CachedRaw(val at: Long, val raw: RawResponse)
    private data class CachedDoc(val at: Long, val raw: RawResponse, val doc: Document)

    // Short-lived in-memory cache for identical GETs (home + genres, details + servers + resolve)
    // and in-flight coalescing so concurrent identical requests share one network exchange.
    private const val MAX_TEXT_BYTES = 4L * 1024 * 1024
    private const val MAX_CACHE_CHARS = 512 * 1024
    private const val RAW_CACHE_TTL_MS = 10_000L
    private const val RAW_CACHE_MAX = 16
    private const val DOC_CACHE_TTL_MS = 10_000L
    private const val DOC_CACHE_MAX = 8

    private val rawCacheLock = Any()
    private val rawCache = object : LinkedHashMap<RequestKey, CachedRaw>(RAW_CACHE_MAX + 1, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<RequestKey, CachedRaw>?): Boolean =
            size > RAW_CACHE_MAX
    }
    private val docCacheLock = Any()
    private val docCache = object : LinkedHashMap<RequestKey, CachedDoc>(DOC_CACHE_MAX + 1, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<RequestKey, CachedDoc>?): Boolean =
            size > DOC_CACHE_MAX
    }
    private val inFlightLock = Any()

    private class Flight(val result: Deferred<RawResponse>, var waiters: Int = 0)

    private val inFlight = HashMap<RequestKey, Flight>()
    private val coalesceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var cacheDir: File? = null

    fun init(context: Context) {
        if (cacheDir != null) return
        synchronized(this) {
            if (cacheDir == null) {
                // The disk cache is built lazily on a background thread: building OkHttp's cache
                // reads its journal, which must not happen during app startup.
                cacheDir = File(context.cacheDir, "http-cache")
            }
        }
    }

    private fun ensureBuilt(): OkHttpClient {
        baseClient?.let { return it }
        synchronized(this) {
            baseClient?.let { return it }
            val dir = cacheDir
            val cache = dir?.let { Cache(it, 32L * 1024 * 1024) }
            httpCache = cache
            val built = baseClientBuilder()
                .apply { if (cache != null) cache(cache) }
                .cookieJar(cookieJar)
                .build()
            // Derive from the built client so both share the same connection pool, dispatcher
            // and cache instead of allocating a second pool (and redoing TLS warmup on redirects).
            unredirectedClient = built.newBuilder()
                .followRedirects(false)
                .followSslRedirects(false)
                .build()
            baseClient = built
            return built
        }
    }

    private fun baseClientBuilder(): OkHttpClient.Builder = OkHttpClient.Builder()
        .dns(DnsSettings.dns)
        .addInterceptor(RequestStatsInterceptor())
        // OkHttp 4.12 hangs when a server answers an HTTP/2 conditional request with
        // `103 Early Hints` followed by `304 Not Modified` (seen on Cloudflare-fronted sites).
        // Dropping the conditional headers makes the server return a full 200 instead.
        .addNetworkInterceptor { chain ->
            val request = chain.request()
            val response = if (
                request.header("If-Modified-Since") != null || request.header("If-None-Match") != null
            ) {
                request.newBuilder()
                    .removeHeader("If-Modified-Since")
                    .removeHeader("If-None-Match")
                    .build()
            } else {
                request
            }
            chain.proceed(response)
        }
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .callTimeout(40, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)

    @Volatile
    private var httpCache: Cache? = null

    fun clearCache() {
        synchronized(rawCacheLock) { rawCache.clear() }
        synchronized(docCacheLock) { docCache.clear() }
        Thread({
            runCatching { android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND) }
            runCatching { httpCache?.evictAll() }
        }, "kawa-http-cache-clear").start()
    }

    /** Drops pooled connections so a DNS preset change takes effect on the next request. */
    fun evictConnections() {
        runCatching { baseClient?.connectionPool?.evictAll() }
    }

    @Volatile
    private var baseClient: OkHttpClient? = null

    @Volatile
    private var unredirectedClient: OkHttpClient? = null

    val client: OkHttpClient
        get() = ensureBuilt()

    /**
     * Client for third-party media hosts and CDNs. Their rotating domains regularly use
     * new certificates (and TV boxes can have a wrong clock), so a relaxed trust manager
     * avoids breaking playback. Source and metadata requests keep strict TLS validation.
     */
    private fun relaxedBuilder(): OkHttpClient.Builder {
        val trustAll = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<java.security.cert.X509Certificate>, authType: String) {}
            override fun checkServerTrusted(chain: Array<java.security.cert.X509Certificate>, authType: String) {}
            override fun getAcceptedIssuers(): Array<java.security.cert.X509Certificate> = emptyArray()
        }
        val sslContext = SSLContext.getInstance("TLS")
        sslContext.init(null, arrayOf(trustAll), SecureRandom())
        // Derive from the base client so the hoster client shares its connection pool, dispatcher,
        // cookie jar and cache instead of allocating a second pool and dispatcher.
        return client.newBuilder()
            .sslSocketFactory(sslContext.socketFactory, trustAll)
            .hostnameVerifier { _, _ -> true }
    }

    val hostClient: OkHttpClient by lazy { relaxedBuilder().build() }

    val hostNoRedirectClient: OkHttpClient by lazy {
        // Reuse hostClient's connection pool and relaxed TLS setup; a second builder here would
        // initialize another SSLContext and throw away warm connections between redirect probes.
        hostClient.newBuilder().followRedirects(false).followSslRedirects(false).build()
    }

    /** Does not follow redirects, so Location headers can be inspected. */
    val noRedirectClient: OkHttpClient
        get() {
            ensureBuilt()
            return unredirectedClient ?: client
        }

    fun newRequest(url: String, referer: String? = null, headers: Map<String, String> = emptyMap()): Request {
        val b = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .header("Accept-Language", "de-DE,de;q=0.9,en;q=0.6")
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
        val safeReferer = sanitizeReferer(referer)
        if (safeReferer != null) b.header("Referer", safeReferer)
        for ((k, v) in headers) {
            val name = sanitizeHeaderName(k) ?: continue
            b.header(name, sanitizeHeaderValue(v))
        }
        return b.build()
    }

    private fun isCertError(e: Throwable): Boolean {
        var t: Throwable? = e
        var depth = 0
        while (t != null && depth < 8) {
            if (t is javax.net.ssl.SSLException || t is java.security.cert.CertificateException) return true
            val m = t.message.orEmpty()
            if (m.contains("Chain validation failed", true) || m.contains("certificate", true)) return true
            t = t.cause
            depth++
        }
        return false
    }

    private suspend fun <T> withTlsFallback(
        preferred: OkHttpClient,
        block: suspend (OkHttpClient) -> T,
    ): T {
        return try {
            block(preferred)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (isCertError(e) && preferred !== hostClient) block(hostClient) else throw e
        }
    }

    suspend fun execute(
        request: Request,
        httpClient: OkHttpClient = client,
    ): Response = withContext(Dispatchers.IO) {
        withTlsFallback(httpClient) { c -> c.newCall(request).awaitResponse() }
    }

    private fun requestKey(
        url: String,
        referer: String?,
        headers: Map<String, String>,
        httpClient: OkHttpClient,
    ): RequestKey = RequestKey(
        client = httpClient,
        url = url,
        referer = referer?.takeIf { it.isNotBlank() },
        headers = if (headers.isEmpty()) emptyMap() else LinkedHashMap(headers),
    )

    private fun isCacheable(headers: Map<String, String>, raw: RawResponse): Boolean {
        if (raw.code !in 200..299 || raw.html.length > MAX_CACHE_CHARS) return false
        return headers.keys.none { it.equals("Range", ignoreCase = true) }
    }

    private suspend fun performGet(
        url: String,
        referer: String?,
        headers: Map<String, String>,
        httpClient: OkHttpClient,
    ): RawResponse = withTlsFallback(httpClient) { c ->
        val call = c.newCall(newRequest(url, referer, headers))
        suspendCancellableCoroutine<RawResponse> { cont ->
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    runCatching {
                        val host = runCatching { call.request().url.host }.getOrDefault("")
                        ErrorReports.report(
                            "network",
                            "${e.javaClass.simpleName}: ${e.message}",
                            e,
                            mapOf("host" to host),
                        )
                    }
                    cont.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    cont.resumeWith(runCatching { response.use { it.readRaw() } })
                }
            })
        }
    }

    private fun Response.readRaw(): RawResponse {
        val html = body?.let {
            // Probe through EOF before string() so OkHttp still handles BOM and charset.
            if (it.contentLength() > MAX_TEXT_BYTES || it.source().request(MAX_TEXT_BYTES + 1)) {
                throw IOException("Text response exceeds $MAX_TEXT_BYTES bytes")
            }
            it.string()
        }.orEmpty()
        return RawResponse(html, request.url.toString(), code)
    }

    /**
     * Raw GET with coalescing of identical in-flight requests and a tiny TTL cache for successful
     * responses. Avoids re-fetching and re-parsing the same page (e.g. details -> servers -> play)
     * and lets callers that only inspect HTML skip Jsoup entirely.
     */
    internal suspend fun fetchRaw(
        url: String,
        referer: String? = null,
        headers: Map<String, String> = emptyMap(),
        httpClient: OkHttpClient = client,
    ): RawResponse {
        val key = requestKey(url, referer, headers, httpClient)
        val now = System.currentTimeMillis()
        synchronized(rawCacheLock) {
            val cached = rawCache[key]
            if (cached != null) {
                if (now - cached.at <= RAW_CACHE_TTL_MS) return cached.raw
                rawCache.remove(key)
            }
        }
        val flight = synchronized(inFlightLock) {
            inFlight.getOrPut(key) {
                Flight(coalesceScope.async(start = CoroutineStart.LAZY) {
                    performGet(url, referer, key.headers, httpClient)
                })
            }.also { it.waiters++ }
        }
        try {
            val raw = flight.result.await()
            if (isCacheable(key.headers, raw)) {
                synchronized(rawCacheLock) {
                    rawCache[key] = CachedRaw(System.currentTimeMillis(), raw)
                }
            }
            return raw
        } finally {
            val last = synchronized(inFlightLock) {
                flight.waiters--
                if (flight.waiters == 0) inFlight.remove(key)
                flight.waiters == 0
            }
            if (last) flight.result.cancel()
        }
    }

    suspend fun fetch(
        url: String,
        referer: String? = null,
        headers: Map<String, String> = emptyMap(),
        httpClient: OkHttpClient = client,
    ): Fetched {
        val key = requestKey(url, referer, headers, httpClient)
        val now = System.currentTimeMillis()
        synchronized(docCacheLock) {
            val cached = docCache[key]
            if (cached != null) {
                if (now - cached.at <= DOC_CACHE_TTL_MS && now >= cached.at) {
                    return Fetched(cached.doc, cached.raw.html, cached.raw.finalUrl, cached.raw.code)
                }
                docCache.remove(key)
            }
        }
        val raw = fetchRaw(url, referer, headers, httpClient)
        if (!isCacheable(key.headers, raw)) {
            val doc = withContext(Work.parseDispatcher) { Jsoup.parse(raw.html, raw.finalUrl) }
            return Fetched(doc, raw.html, raw.finalUrl, raw.code)
        }
        synchronized(docCacheLock) {
            val cached = docCache[key]
            if (cached != null && cached.raw === raw && System.currentTimeMillis() - cached.at <= DOC_CACHE_TTL_MS) {
                return Fetched(cached.doc, raw.html, raw.finalUrl, raw.code)
            }
        }
        // DOM parsing on the low-priority single parser worker.
        val doc = withContext(Work.parseDispatcher) { Jsoup.parse(raw.html, raw.finalUrl) }
        synchronized(docCacheLock) {
            val existing = docCache[key]
            if (existing != null && existing.raw === raw && System.currentTimeMillis() - existing.at <= DOC_CACHE_TTL_MS) {
                return Fetched(existing.doc, raw.html, raw.finalUrl, raw.code)
            }
            docCache[key] = CachedDoc(System.currentTimeMillis(), raw, doc)
        }
        return Fetched(doc, raw.html, raw.finalUrl, raw.code)
    }

    suspend fun getText(
        url: String,
        referer: String? = null,
        headers: Map<String, String> = emptyMap(),
        httpClient: OkHttpClient = client,
    ): String = fetchRaw(url, referer, headers, httpClient).html

    suspend fun postForm(
        url: String,
        fields: Map<String, String>,
        referer: String? = null,
        headers: Map<String, String> = emptyMap(),
        httpClient: OkHttpClient = client,
    ): Response = withContext(Dispatchers.IO) {
        val form = FormBody.Builder()
        for ((k, v) in fields) form.add(k, v)
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .header("Accept-Language", "de-DE,de;q=0.9,en;q=0.6")
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .apply { sanitizeReferer(referer)?.let { header("Referer", it) } }
            .apply { for ((k, v) in headers) sanitizeHeaderName(k)?.let { header(it, sanitizeHeaderValue(v)) } }
            .post(form.build())
            .build()
        withTlsFallback(httpClient) { c -> c.newCall(req).awaitResponse() }
    }

    suspend fun postJson(
        url: String,
        json: String,
        referer: String? = null,
        headers: Map<String, String> = emptyMap(),
        httpClient: OkHttpClient = client,
    ): Response = postText(
        url = url,
        body = json,
        contentType = "application/json; charset=utf-8",
        referer = referer,
        headers = headers,
        httpClient = httpClient,
    )

    suspend fun postText(
        url: String,
        body: String,
        contentType: String,
        referer: String? = null,
        headers: Map<String, String> = emptyMap(),
        httpClient: OkHttpClient = client,
    ): Response = withContext(Dispatchers.IO) {
        val requestBody = body.toRequestBody(contentType.toMediaType())
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .header("Accept", "application/json, text/plain, */*")
            .header("Accept-Language", "de-DE,de;q=0.9,en;q=0.6")
            .apply { sanitizeReferer(referer)?.let { header("Referer", it) } }
            .apply { for ((k, v) in headers) sanitizeHeaderName(k)?.let { header(it, sanitizeHeaderValue(v)) } }
            .post(requestBody)
            .build()
        withTlsFallback(httpClient) { c -> c.newCall(req).awaitResponse() }
    }

    suspend fun postEmpty(
        url: String,
        referer: String? = null,
        headers: Map<String, String> = emptyMap(),
        httpClient: OkHttpClient = client,
    ): Response = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .header("Accept", "application/json, text/plain, */*")
            .header("Accept-Language", "de-DE,de;q=0.9,en;q=0.6")
            .apply { sanitizeReferer(referer)?.let { header("Referer", it) } }
            .apply { for ((k, v) in headers) sanitizeHeaderName(k)?.let { header(it, sanitizeHeaderValue(v)) } }
            .post(ByteArray(0).toRequestBody(null))
            .build()
        withTlsFallback(httpClient) { c -> c.newCall(req).awaitResponse() }
    }

    fun withQuery(base: String, params: Map<String, String>): String {
        val parsed = okhttp3.HttpUrl.Companion.run { base.toHttpUrlOrNull() } ?: return base
        return parsed.newBuilder().apply {
            for ((k, v) in params) addQueryParameter(k, v)
        }.build().toString()
    }

    fun cookieHeader(url: String): String? = runCatching {
        url.toHttpUrlOrNull()?.let { MemoryCookieJar.header(it) }
    }.getOrNull()

    /** Imports cookies from a WebView cookie header into the shared HTTP cookie jar. */
    fun seedCookies(url: String, cookieHeader: String?) {
        if (cookieHeader.isNullOrBlank()) return
        val httpUrl = url.toHttpUrlOrNull() ?: return
        val parsed = cookieHeader.split(';').mapNotNull { part ->
            val idx = part.indexOf('=')
            if (idx <= 0) return@mapNotNull null
            val name = part.substring(0, idx).trim()
            val value = part.substring(idx + 1).trim()
            if (name.isBlank()) return@mapNotNull null
            runCatching {
                okhttp3.Cookie.Builder()
                    .name(name)
                    .value(value)
                    .domain(httpUrl.host)
                    .path("/")
                    .build()
            }.getOrNull()
        }
        if (parsed.isNotEmpty()) MemoryCookieJar.saveFromResponse(httpUrl, parsed)
    }
}

/** Suspends for the HTTP response and cancels the underlying call when the coroutine is cancelled. */
internal suspend fun Call.awaitResponse(): Response = suspendCancellableCoroutine { cont ->
    cont.invokeOnCancellation { runCatching { cancel() } }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (cont.isActive) cont.resumeWithException(e)
        }

        override fun onResponse(call: Call, response: Response) {
            if (cont.isActive) cont.resume(response) else runCatching { response.close() }
        }
    })
}
