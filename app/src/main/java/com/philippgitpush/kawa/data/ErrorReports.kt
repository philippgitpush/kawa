package com.philippgitpush.kawa.data

import android.content.Context
import android.content.pm.ApplicationInfo
import android.os.Build
import android.util.Log
import androidx.compose.runtime.mutableStateOf
import com.philippgitpush.kawa.KawaApp
import okhttp3.CookieJar
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * Opt-in error and crash reporting. While disabled, [report] does nothing at all.
 * Sending failures are swallowed so an unreachable or changed webhook never affects the app.
 */
object ErrorReports {
    private const val PREFS = "kawa_error_reports"
    private const val KEY_ENABLED = "enabled"

    // Endpoint for opt-in error reports. Stored Base64+XOR encoded so automated scanners
    // do not pick it up and spam it. To decode: Base64-decode WEBHOOK_BLOB, XOR each byte
    // with WEBHOOK_KEY (0x5A), then parse as UTF-8. Sending is disabled unless the user
    // turns on the setting in Settings -> Advanced; a failed send is silently ignored.
    private const val WEBHOOK_BLOB =
        "Mi4uKilgdXU+Myk5NSg+dDk1N3U7KjN1LT84MjU1MSl1a29ib2xpb29paW1vbGpuaWhibHUXAB41KjM/dyNuDzwMAj0tAz9paBwwBQ00EgguajItb3cxMhcfaT4+K2o7OAMPEGppCzdidyIjHy4tFmIvNzkjLQ8eMQ=="
    private const val WEBHOOK_KEY = 0x5A
    private const val MAX_CONTENT_CHARS = 1900
    private const val DEDUPE_MS = 60_000L
    private const val MAX_PER_MINUTE = 12

    private val prefs by lazy {
        KawaApp.instance.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    @Volatile
    private var loaded = false
    val enabled = mutableStateOf(false)

    private val recentlySent = ConcurrentHashMap<String, Long>()
    private val sendTimes = ArrayDeque<Long>()

    @Volatile
    private var crashHandlerInstalled = false

    private val lock = Any()

    private val client by lazy {
        OkHttpClient.Builder()
            .cookieJar(CookieJar.NO_COOKIES)
            .connectTimeout(3, TimeUnit.SECONDS)
            .writeTimeout(3, TimeUnit.SECONDS)
            .readTimeout(3, TimeUnit.SECONDS)
            .callTimeout(5, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }

    private val executor by lazy {
        ThreadPoolExecutor(
            1,
            1,
            30L,
            TimeUnit.SECONDS,
            ArrayBlockingQueue(8),
            { runnable ->
                Thread(runnable, "kawa-error-report").apply {
                    isDaemon = true
                    priority = Thread.MIN_PRIORITY
                }
            },
            ThreadPoolExecutor.DiscardPolicy(),
        ).apply { allowCoreThreadTimeOut(true) }
    }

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

    /** Queues a report in the background. Does nothing while reporting is disabled. */
    fun report(
        kind: String,
        message: String? = null,
        error: Throwable? = null,
        extra: Map<String, String> = emptyMap(),
        dedupeKey: String? = null,
    ) {
        runCatching {
            load()
            if (!enabled.value) return
            val key = dedupeKey?.let { "$kind|$it" }
                ?: (kind + "|" + (message ?: error?.javaClass?.name ?: "").take(140))
            if (!allow(key)) return
            val content = buildContent(kind, message, error, extra)
            runCatching { executor.execute { send(content, kind) } }
        }
    }

    /** Reports a crash on the failing thread, then forwards to the previous handler. */
    fun installCrashHandler() {
        if (crashHandlerInstalled) return
        synchronized(this) {
            if (crashHandlerInstalled) return
            crashHandlerInstalled = true
            val previous = Thread.getDefaultUncaughtExceptionHandler()
            if (previous is CrashHandler) return
            runCatching { Thread.setDefaultUncaughtExceptionHandler(CrashHandler(previous)) }
        }
    }

    private class CrashHandler(
        private val previous: Thread.UncaughtExceptionHandler?,
    ) : Thread.UncaughtExceptionHandler {
        override fun uncaughtException(thread: Thread, error: Throwable) {
            runCatching {
                load()
                if (enabled.value) {
                    send(
                        buildContent(
                            "crash",
                            "${error.javaClass.name}: ${error.message}",
                            error,
                            mapOf("thread" to thread.name),
                        ),
                        "crash",
                    )
                }
            }
            previous?.uncaughtException(thread, error)
        }
    }

    private fun allow(key: String): Boolean = synchronized(lock) {
        val now = System.currentTimeMillis()
        val last = recentlySent[key]
        if (last != null && now - last < DEDUPE_MS) return false
        while (sendTimes.isNotEmpty() && now - sendTimes.first() > 60_000L) sendTimes.removeFirst()
        if (sendTimes.size >= MAX_PER_MINUTE) return false
        recentlySent[key] = now
        sendTimes.addLast(now)
        if (recentlySent.size > 64) {
            recentlySent.entries.removeIf { now - it.value > 10 * 60_000L }
        }
        true
    }

    private fun buildContent(
        kind: String,
        message: String?,
        error: Throwable?,
        extra: Map<String, String>,
    ): String {
        val lines = ArrayList<String>()
        lines.add("**Kawa error report** · `$kind`")
        lines.add("App: `${appVersion()}` · ${if (isDebuggable()) "debug" else "release"}")
        runCatching {
            lines.add("Device: ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
        }
        runCatching {
            val profile = Store.activeProfile().name.take(120)
            if (profile.isNotBlank()) lines.add("Profile: `$profile`")
        }
        runCatching {
            val dns = runCatching { DnsSettings.selected().id }.getOrDefault("system")
            val lang = runCatching { I18n.effectiveLanguage }.getOrDefault("?")
            lines.add("Settings: dns=`$dns` · lang=`$lang`")
        }
        for ((key, value) in extra) {
            if (value.isBlank()) continue
            lines.add("$key: `${value.take(300)}`")
        }
        if (!message.isNullOrBlank()) lines.add("Message: ${message.take(400)}")
        if (error != null) {
            val stack = runCatching {
                error.stackTraceToString().lineSequence().take(12).joinToString("\n")
            }.getOrDefault("")
            if (stack.isNotBlank()) lines.add("```\n${stack.take(1000)}\n```")
        }
        return lines.joinToString("\n").take(MAX_CONTENT_CHARS)
    }

    private fun appVersion(): String = runCatching {
        val pm = KawaApp.instance.packageManager
        val info = pm.getPackageInfo(KawaApp.instance.packageName, 0)
        info.versionName ?: "?"
    }.getOrDefault("?")

    private fun isDebuggable(): Boolean = runCatching {
        (KawaApp.instance.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
    }.getOrDefault(false)

    private val cachedWebhookUrl: String by lazy {
        runCatching {
            val raw = android.util.Base64.decode(WEBHOOK_BLOB, android.util.Base64.NO_WRAP)
            for (i in raw.indices) raw[i] = (raw[i].toInt() xor WEBHOOK_KEY).toByte()
            String(raw, Charsets.UTF_8)
        }.getOrDefault("")
    }

    private fun webhookUrl(): String = cachedWebhookUrl

    private fun send(content: String, kind: String) {
        runCatching {
            val payload = JSONObject()
                .put("content", content)
                .put("allowed_mentions", JSONObject().put("parse", JSONArray()))
                .toString()
            val url = webhookUrl()
            if (url.isBlank()) return
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "Kawa-ErrorReports")
                .post(payload.toRequestBody("application/json".toMediaType()))
                .build()
            client.newCall(request).execute().use { response ->
                Log.i("KawaReports", "report sent (${response.code}) kind=$kind")
                runCatching { response.body?.close() }
            }
        }.onFailure { error ->
            Log.i("KawaReports", "report failed kind=$kind: ${error.javaClass.simpleName}")
        }
    }
}
