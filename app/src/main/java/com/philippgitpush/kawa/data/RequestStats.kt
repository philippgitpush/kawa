package com.philippgitpush.kawa.data

import android.content.Context
import androidx.compose.runtime.mutableStateOf
import com.philippgitpush.kawa.KawaApp
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

/** Persisted on/off switch for the request-stats debug HUD. Own prefs file, reactive state. */
object RequestOverlayPrefs {
    private const val PREFS = "kawa_request_overlay"
    private const val KEY_ENABLED = "enabled"
    private val prefs by lazy {
        KawaApp.instance.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    @Volatile
    private var loaded = false
    val enabled = mutableStateOf(false)

    fun load() {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            enabled.value = runCatching { prefs.getBoolean(KEY_ENABLED, false) }.getOrDefault(false)
            loaded = true
        }
    }

    fun setEnabled(value: Boolean) {
        load()
        enabled.value = value
        runCatching { prefs.edit().putBoolean(KEY_ENABLED, value).apply() }
    }

    fun toggle() {
        load()
        setEnabled(!enabled.value)
    }
}

/**
 * Process-wide HTTP request counters gathered by [RequestStatsInterceptor] for every OkHttp
 * client in the app (sources, APIs, images and stream requests). Updates are synchronized and
 * polled by the debug overlay, so requests can be recorded from any OkHttp thread.
 */
object RequestStats {
    data class HostSnapshot(
        val host: String,
        val ok: Int,
        val denied: Int,
        val errors: Int,
    )

    data class Snapshot(
        val ok: Int = 0,
        val denied: Int = 0,
        val errors: Int = 0,
        val inFlight: Int = 0,
        val hosts: List<HostSnapshot> = emptyList(),
        val hostCount: Int = 0,
        val lastDeniedHost: String? = null,
        val lastDeniedCode: Int? = null,
    ) {
        val total: Int get() = ok + denied + errors
        val ratePercent: Float get() = if (total == 0) 0f else ok * 100f / total
    }

    private class Counts(var ok: Int = 0, var denied: Int = 0, var errors: Int = 0)

    private val lock = Any()
    private var ok = 0
    private var denied = 0
    private var errors = 0
    private val inFlight = AtomicInteger(0)
    private val hosts = HashMap<String, Counts>()
    private var lastDeniedHost: String? = null
    private var lastDeniedCode: Int? = null

    private fun counts(host: String): Counts = hosts.getOrPut(host) { Counts() }

    fun onStart() {
        inFlight.incrementAndGet()
    }

    fun onFinish() {
        while (true) {
            val current = inFlight.get()
            if (current <= 0) return
            if (inFlight.compareAndSet(current, current - 1)) return
        }
    }

    fun onOk(host: String) {
        synchronized(lock) {
            ok++
            counts(host).ok++
        }
    }

    fun onDenied(host: String, code: Int) {
        synchronized(lock) {
            denied++
            counts(host).denied++
            lastDeniedHost = host
            lastDeniedCode = code
        }
    }

    fun onError(host: String) {
        synchronized(lock) {
            errors++
            counts(host).errors++
        }
    }

    fun snapshot(maxHosts: Int = 6): Snapshot {
        val allHosts: List<HostSnapshot>
        val okNow: Int
        val deniedNow: Int
        val errorsNow: Int
        val lastHost: String?
        val lastCode: Int?
        // Copy immutable values under the lock, then sort outside it so network threads are
        // never blocked while the debug HUD re-renders its host table.
        synchronized(lock) {
            okNow = ok
            deniedNow = denied
            errorsNow = errors
            lastHost = lastDeniedHost
            lastCode = lastDeniedCode
            allHosts = if (hosts.isEmpty()) {
                emptyList()
            } else {
                ArrayList<HostSnapshot>(hosts.size).also { list ->
                    for ((host, counts) in hosts) {
                        list.add(HostSnapshot(host, counts.ok, counts.denied, counts.errors))
                    }
                }
            }
        }
        val limit = maxHosts.coerceAtLeast(0)
        val sorted = if (allHosts.size <= 1) {
            allHosts
        } else {
            allHosts.sortedWith(
                compareByDescending<HostSnapshot> { it.ok + it.denied + it.errors }
                    .thenBy { it.host }
            )
        }
        val topHosts = if (sorted.size > limit) ArrayList(sorted.subList(0, limit)) else sorted
        return Snapshot(
            ok = okNow,
            denied = deniedNow,
            errors = errorsNow,
            inFlight = inFlight.get(),
            hosts = topHosts,
            hostCount = allHosts.size,
            lastDeniedHost = lastHost,
            lastDeniedCode = lastCode,
        )
    }
}

/**
 * Counts every HTTP exchange across all app OkHttp clients. 2xx/3xx count as OK, auth/forbidden,
 * rate-limit, legal-block and Cloudflare-style 503 responses count as denied, everything else
 * (including network failures) counts as an error. Cancelled calls are only tracked as live.
 */
internal class RequestStatsInterceptor : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val host = request.url.host.ifBlank { request.url.toString() }
        RequestStats.onStart()
        try {
            val response = chain.proceed(request)
            val code = response.code
            when (code) {
                in 200..399 -> RequestStats.onOk(host)
                401, 403, 407, 429, 451, 503 -> RequestStats.onDenied(host, code)
                else -> RequestStats.onError(host)
            }
            return response
        } catch (e: IOException) {
            if (!chain.call().isCanceled()) RequestStats.onError(host)
            throw e
        } finally {
            RequestStats.onFinish()
        }
    }
}
