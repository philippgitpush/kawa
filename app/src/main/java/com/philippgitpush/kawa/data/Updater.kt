package com.philippgitpush.kawa.data

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.FileProvider
import com.philippgitpush.kawa.KawaApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.io.File

data class KawaUpdate(
    val version: String,
    val tag: String,
    val changelog: String,
    val apkUrl: String,
    val releaseUrl: String,
)

object UpdatePrefs {
    private const val PREFS = "kawa_updates"
    private const val KEY_SIMULATE = "simulate_update"
    private val prefs by lazy {
        KawaApp.instance.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    @Volatile
    private var loaded = false
    val simulateEnabled = mutableStateOf(false)

    fun load() {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            simulateEnabled.value = runCatching { prefs.getBoolean(KEY_SIMULATE, false) }.getOrDefault(false)
            loaded = true
        }
    }

    fun setSimulateEnabled(value: Boolean) {
        load()
        simulateEnabled.value = value
        runCatching { prefs.edit().putBoolean(KEY_SIMULATE, value).apply() }
    }
}

object AppUpdater {
    private const val LATEST_RELEASE_URL =
        "https://api.github.com/repos/philippgitpush/kawa/releases/latest"

    private val checkLock = Mutex()
    private val _available = MutableStateFlow<KawaUpdate?>(null)
    val available: StateFlow<KawaUpdate?> = _available.asStateFlow()

    suspend fun checkOnResume(context: Context) {
        if (!checkLock.tryLock()) return
        try {
            checkNow(context)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Throwable) {
            _available.value = null
        } finally {
            checkLock.unlock()
        }
    }

    suspend fun checkNow(
        context: Context,
        simulate: Boolean = UpdatePrefs.apply { load() }.simulateEnabled.value,
    ) {
        try {
            val raw = runCatching {
                Net.fetchRaw(
                    LATEST_RELEASE_URL,
                    headers = mapOf("Accept" to "application/vnd.github+json"),
                )
            }.getOrNull()
            if (raw == null || raw.code !in 200..299) return
            val json = runCatching { JSONObject(raw.html) }.getOrNull() ?: return
            val tag = json.optString("tag_name").trim()
            val version = tag.removePrefix("v").ifBlank { json.optString("name").trim() }
            if (version.isBlank()) return
            if (!simulate && !isNewerVersion(version, appVersion(context))) {
                _available.value = null
                return
            }
            val apkUrl = pickApkAsset(json) ?: return
            _available.value = KawaUpdate(
                version = version,
                tag = tag,
                changelog = json.optString("body").trim(),
                apkUrl = apkUrl,
                releaseUrl = json.optString("html_url").trim(),
            )
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Throwable) {
            _available.value = null
        }
    }

    fun dismiss() {
        _available.value = null
    }

    suspend fun downloadApk(context: Context, update: KawaUpdate): File = withContext(Dispatchers.IO) {
        val url = update.apkUrl
        if (!url.startsWith("https://")) error(t("update.failed"))
        val safeVersion = update.version.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "update" }
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        val target = File(dir, "Kawa-$safeVersion.apk")
        val temp = File(dir, "Kawa-$safeVersion.apk.part")
        val request = Request.Builder().url(url).header("User-Agent", Net.UA).build()
        Net.client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) error("HTTP ${response.code}")
            val body = response.body ?: error(t("update.failed"))
            temp.outputStream().use { out -> body.byteStream().copyTo(out) }
        }
        if (temp.length() <= 0L) {
            temp.delete()
            error(t("update.failed"))
        }
        if (target.exists()) target.delete()
        if (!temp.renameTo(target)) {
            temp.copyTo(target, overwrite = true)
            temp.delete()
        }
        target
    }

    fun installApk(context: Context, file: File) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            val settings = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(settings) }
            error(t("update.allow_install_permission"))
        }
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file,
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            clipData = ClipData.newRawUri("apk", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(Intent.EXTRA_NOT_UNKNOWN_SOURCE, true)
        }
        context.startActivity(intent)
    }

    private fun appVersion(context: Context): String = runCatching {
        val pm = context.packageManager
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(context.packageName, 0)
        }
        info.versionName.orEmpty()
    }.getOrDefault("")

    private fun pickApkAsset(release: JSONObject): String? {
        val assets = release.optJSONArray("assets") ?: return null
        val apks = ArrayList<Pair<String, String>>()
        for (i in 0 until assets.length()) {
            val asset = assets.optJSONObject(i) ?: continue
            val name = asset.optString("name").trim()
            val url = asset.optString("browser_download_url").trim()
            if (name.endsWith(".apk", ignoreCase = true) && url.startsWith("https://")) {
                apks.add(name to url)
            }
        }
        return apks.firstOrNull { it.first.contains("universal", ignoreCase = true) }?.second
            ?: apks.firstOrNull()?.second
    }

    internal fun isNewerVersion(remote: String, current: String): Boolean {
        val a = parseVersion(remote)
        val b = parseVersion(current)
        if (a.isEmpty()) return false
        val count = maxOf(a.size, b.size)
        for (i in 0 until count) {
            val r = a.getOrElse(i) { 0 }
            val c = b.getOrElse(i) { 0 }
            if (r != c) return r > c
        }
        return false
    }

    private fun parseVersion(version: String): List<Int> =
        Regex("\\d+").findAll(version).mapNotNull { it.value.toIntOrNull() }.toList()
}
