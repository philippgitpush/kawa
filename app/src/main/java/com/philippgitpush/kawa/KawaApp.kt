package com.philippgitpush.kawa

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import androidx.compose.ui.AndroidComposeUiFlags
import androidx.compose.ui.ExperimentalComposeUiApi
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade

import com.philippgitpush.kawa.data.DnsSettings
import com.philippgitpush.kawa.data.ErrorReports
import com.philippgitpush.kawa.data.I18n
import com.philippgitpush.kawa.data.Net
import com.philippgitpush.kawa.data.PerfOverlayPrefs
import com.philippgitpush.kawa.data.RequestOverlayPrefs
import com.philippgitpush.kawa.data.SourceRepositories
import com.philippgitpush.kawa.data.Store
import com.philippgitpush.kawa.data.UpdatePrefs
import com.philippgitpush.kawa.data.Work
import com.philippgitpush.kawa.ui.UiSounds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.Dispatcher
import okio.Path.Companion.toPath
import java.io.File
import java.util.concurrent.TimeUnit

class KawaApp : Application(), SingletonImageLoader.Factory {
    @OptIn(ExperimentalComposeUiApi::class)
    override fun onCreate() {
        super.onCreate()
        AndroidComposeUiFlags.isInteractionSoundEffectsEnabled = false
        instance = this
        I18n.init(this)
        UiSounds.init(this)
        Net.init(this)
        runCatching { ErrorReports.installCrashHandler() }
        // Disk/prefs/client setup stays off the main thread; StoreGate initializes the store
        // before preparing it, so no screen can touch Store before init completes.
        ioScope.launch {
            runCatching { Store.init(this@KawaApp) }
            runCatching { SourceRepositories.load() }
            runCatching { DnsSettings.load() }
            runCatching { PerfOverlayPrefs.load() }
            runCatching { RequestOverlayPrefs.load() }
            runCatching { ErrorReports.load() }
            runCatching { UpdatePrefs.load() }
            // Warm the image loader and cover client on a low-priority worker so disk-cache
            // journal setup and TLS/client construction don't hitch the first cover row.
            runCatching { SingletonImageLoader.get(this@KawaApp) }
            runCatching { imageClient }
            // Lazy-check source repositories in the background: newer manifests are cached for
            // the next launch without mutating live sources; failures keep the cached rules.
            launch { runCatching { SourceRepositories.checkForUpdates() } }
        }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components {
                add(OkHttpNetworkFetcherFactory(callFactory = { imageClient }))
            }
            // Covers stay on disk across launches so remote images are fetched once, not per screen.
            // 128 MB is plenty for the small WebP variants (~40 KB each) and leaves room on 2 GB TV boxes.
            .diskCache {
                DiskCache.Builder()
                    .directory(File(context.cacheDir, IMAGE_CACHE_DIR).absolutePath.toPath())
                    .maxSizeBytes(128L * 1024 * 1024)
                    .build()
            }
            .memoryCache {
                MemoryCache.Builder()
                    // Modest bitmap cache for low-RAM TV boxes; ARGB_8888 avoids RGB565
                    // colour banding on posters/backdrops.
                    .maxSizePercent(context, 0.20)
                    .build()
            }
            // Instant image appearance keeps focus scrolling snappy on low-end TV GPUs.
            .crossfade(false)
            // Decode covers on a bounded low-priority pool so scrolling/focus never competes for CPU.
            .decoderCoroutineContext(Work.imageDecodeDispatcher)
            .build()

    companion object {
        internal const val IMAGE_CACHE_DIR = "image_cache"
        private val ioScope = CoroutineScope(SupervisorJob() + Work.ioDispatcher)

        lateinit var instance: KawaApp
            private set

        /**
         * Dedicated client for cover art: same connection pool/TLS setup as [Net.hostClient],
         * but with a small request budget so slow TV boxes don't decode dozens of posters at once.
         */
        private val imageClient: okhttp3.OkHttpClient by lazy {
            Net.hostClient.newBuilder()
                .addInterceptor { chain ->
                    val request = chain.request()
                    if (request.header("User-Agent") != null) {
                        chain.proceed(request)
                    } else {
                        chain.proceed(request.newBuilder().header("User-Agent", Net.UA).build())
                    }
                }
                .dispatcher(
                    Dispatcher().apply {
                        maxRequests = 8
                        maxRequestsPerHost = 4
                    }
                )
                // Cover files are small; fail/skip dead CDN slots sooner instead of holding the
                // request budget for the general 40s call timeout.
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(15, TimeUnit.SECONDS)
                .callTimeout(25, TimeUnit.SECONDS)
                .build()
        }

        /** Clears both the in-memory and on-disk cover caches without blocking the UI. */
        fun clearImageCaches() {
            ioScope.launch {
                runCatching {
                    val loader = SingletonImageLoader.get(instance)
                    loader.memoryCache?.clear()
                    loader.diskCache?.clear()
                }
            }
        }
    }
}
