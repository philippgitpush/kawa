package com.philippgitpush.kawa.data

import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.os.Debug
import android.os.Handler
import android.os.HandlerThread
import android.view.Choreographer
import android.view.FrameMetrics
import android.view.Window
import androidx.compose.runtime.mutableStateOf
import coil3.SingletonImageLoader
import com.philippgitpush.kawa.KawaApp
import java.io.File

/** Persisted on/off switch for the in-app performance HUD. Own prefs file, reactive state. */
object PerfOverlayPrefs {
    private const val PREFS = "kawa_perf_overlay"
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

data class PerfSnapshot(
    val frameSamples: Int = 0,
    val fps: Float = 0f,
    val recentFps: Float = 0f,
    val recentFrameMs: Float = 0f,
    val avgFrameMs: Float = 0f,
    val maxFrameMs: Float = 0f,
    val jankCount: Int = 0,
    val jankPercent: Float = 0f,
    val fmSamples: Int = 0,
    val fmTotalMs: Float = 0f,
    val fmUiMs: Float = 0f,
    val fmRenderMs: Float = 0f,
    val cpuAvailable: Boolean = false,
    val appCpuPercent: Float = 0f,
    val deviceCpuPercent: Float = -1f,
    val coreLoads: List<Float> = emptyList(),
    val heapUsedMb: Long = 0,
    val heapMaxMb: Long = 0,
    val pssMb: Long = 0,
    val nativePssMb: Long = 0,
    val availRamMb: Long = 0,
    val totalRamMb: Long = 0,
    val coilMemUsedMb: Long = -1,
    val coilMemMaxMb: Long = 0,
    val coilDiskUsedMb: Long = -1,
    val coilDiskMaxMb: Long = 0,
    val gpuRenderer: String? = null,
)

/**
 * Low-overhead sampler for the perf HUD. Frame pacing comes from Choreographer on the main
 * thread (must be started/stopped/read on main); CPU/memory/Coil are sampled on a single
 * background HandlerThread at ~1 Hz so the UI thread never touches /proc or caches.
 */
class PerfSampler(
    private val appContext: Context,
    private val activity: Activity?,
) {
    private val stateLock = Any()
    private val choreographer by lazy { Choreographer.getInstance() }
    private var bgThread: HandlerThread? = null

    @Volatile
    private var bgHandler: Handler? = null

    @Volatile
    private var running = false

    // ---- FRAME PACING (main thread only) ----
    private val frameDurations = LongArray(180)
    private var frameIndex = 0
    private var frameCount = 0
    private var lastFrameNanos = 0L
    private val refreshRate: Float = runCatching {
        activity?.let {
            val display = it.window.decorView.display
                ?: it.getSystemService(android.hardware.display.DisplayManager::class.java)
                    ?.getDisplay(android.view.Display.DEFAULT_DISPLAY)
            display?.refreshRate
        }
    }.getOrNull()?.takeIf { it > 1f } ?: 60f
    private val jankThresholdNanos: Long =
        ((1_000_000_000f / refreshRate).toLong() * 1.5f).toLong()

    private val frameCallback: Choreographer.FrameCallback = Choreographer.FrameCallback { frameTimeNanos ->
        if (!running) return@FrameCallback
        val last = lastFrameNanos
        if (last != 0L) {
            val dt = frameTimeNanos - last
            if (dt > 0L) {
                frameDurations[frameIndex] = dt
                frameIndex = (frameIndex + 1) % frameDurations.size
                if (frameCount < frameDurations.size) frameCount++
            }
        }
        lastFrameNanos = frameTimeNanos
        if (running) choreographer.postFrameCallback(frameCallback)
    }

    // ---- FRAME METRICS (bg handler thread) ----
    private val fmLock = Any()
    private val fmTotal = LongArray(120)
    private val fmUi = LongArray(120)
    private val fmRender = LongArray(120)
    private var fmIndex = 0
    private var fmCount = 0
    private var fmListener: Window.OnFrameMetricsAvailableListener? = null

    // ---- CPU / MEMORY / CACHE (bg handler thread, guarded by stateLock) ----
    private var cpuAvailable = false
    private var appCpuPercent = 0f
    private var deviceCpuPercent = -1f
    private val coreLoads = FloatArray(MAX_CORES)
    private var coreCount = 0
    private var coreLoadsSnapshot: List<Float> = emptyList()
    private var prevTotalAll = 0L
    private var prevIdleAll = 0L
    private val prevCoreTotals = LongArray(MAX_CORES)
    private val prevCoreIdles = LongArray(MAX_CORES)
    private var prevAppTicks = -1L
    private var prevAppTimeNs = 0L

    private var heapUsedMb = 0L
    private var heapMaxMb = 0L
    private var pssMb = 0L
    private var nativePssMb = 0L
    private var availRamMb = 0L
    private var totalRamMb = 0L
    private var coilMemUsedMb = -1L
    private var coilMemMaxMb = 0L
    private var coilDiskUsedMb = -1L
    private var coilDiskMaxMb = 0L
    private var gpuRenderer: String? = null
    private var gpuAttempted = false
    private var coilTick = 0

    private fun sampleAll() {
        runCatching { sampleAppCpu() }
        runCatching { sampleCpu() }
        runCatching { sampleMemory() }
        if (coilTick++ % 2 == 0) runCatching { sampleCoil() }
        if (!gpuAttempted) {
            gpuAttempted = true
            runCatching {
                val g = queryGpuRenderer()
                if (g.isNotBlank()) synchronized(stateLock) { gpuRenderer = g }
            }
        }
    }

    fun start() {
        if (running) return
        running = true
        lastFrameNanos = 0L
        frameIndex = 0
        frameCount = 0
        runCatching { choreographer.postFrameCallback(frameCallback) }
        // A fresh thread per start lets the sampler be stopped/started across lifecycle pauses.
        val thread = HandlerThread("kawa-perf")
        bgThread = thread
        thread.start()
        val handler = Handler(thread.looper)
        bgHandler = handler
        attachFrameMetrics(handler)
        val tick = object : Runnable {
            override fun run() {
                if (!running || bgHandler !== handler) return
                sampleAll()
                if (running && bgHandler === handler) handler.postDelayed(this, 1000L)
            }
        }
        handler.postDelayed(tick, 150L)
    }

    fun stop() {
        if (!running) return
        running = false
        runCatching { choreographer.removeFrameCallback(frameCallback) }
        detachFrameMetrics()
        val handler = bgHandler
        bgHandler = null
        handler?.removeCallbacksAndMessages(null)
        val thread = bgThread
        bgThread = null
        if (thread != null) runCatching { thread.quitSafely() }
    }

    private fun attachFrameMetrics(handler: Handler) {
        val window = activity?.window ?: return
        val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
            val total = metrics.getMetric(FrameMetrics.TOTAL_DURATION).coerceAtLeast(0L)
            val ui = (metrics.getMetric(FrameMetrics.ANIMATION_DURATION) +
                    metrics.getMetric(FrameMetrics.LAYOUT_MEASURE_DURATION) +
                    metrics.getMetric(FrameMetrics.DRAW_DURATION)).coerceAtLeast(0L)
            val render = (metrics.getMetric(FrameMetrics.SYNC_DURATION) +
                    metrics.getMetric(FrameMetrics.COMMAND_ISSUE_DURATION) +
                    metrics.getMetric(FrameMetrics.SWAP_BUFFERS_DURATION)).coerceAtLeast(0L)
            synchronized(fmLock) {
                fmTotal[fmIndex] = total
                fmUi[fmIndex] = ui
                fmRender[fmIndex] = render
                fmIndex = (fmIndex + 1) % fmTotal.size
                if (fmCount < fmTotal.size) fmCount++
            }
        }
        runCatching {
            window.addOnFrameMetricsAvailableListener(listener, handler)
            fmListener = listener
        }
    }

    private fun detachFrameMetrics() {
        val listener = fmListener ?: return
        fmListener = null
        runCatching { activity?.window?.removeOnFrameMetricsAvailableListener(listener) }
    }

    /** Must be called on the main thread (same thread as the Choreographer callback). */
    fun snapshot(): PerfSnapshot {
        val n = frameCount
        var sum = 0L
        var max = 0L
        var jank = 0
        for (i in 0 until n) {
            val d = frameDurations[i]
            sum += d
            if (d > max) max = d
            if (d > jankThresholdNanos) jank++
        }
        val avgNanos = if (n > 0) sum.toDouble() / n else 0.0
        val avgMs = (avgNanos / 1_000_000.0).toFloat()
        val fps = if (avgNanos > 0.0) (1_000_000_000.0 / avgNanos).toFloat() else 0f
        val maxMs = max / 1_000_000f
        val jankPercent = if (n > 0) jank * 100f / n else 0f
        // Short window (~0.5 s) so the live graph reacts faster than the 180-frame average.
        val recentN = minOf(n, 30)
        var recentSum = 0L
        if (recentN > 0) {
            val size = frameDurations.size
            for (i in 0 until recentN) {
                val idx = ((frameIndex - 1 - i) % size + size) % size
                recentSum += frameDurations[idx]
            }
        }
        val recentAvgNanos = if (recentN > 0) recentSum.toDouble() / recentN else 0.0
        val recentFps = if (recentAvgNanos > 0.0) (1_000_000_000.0 / recentAvgNanos).toFloat() else 0f
        val recentFrameMs = (recentAvgNanos / 1_000_000.0).toFloat()

        var fmN = 0
        var fmTotalSum = 0L
        var fmUiSum = 0L
        var fmRenderSum = 0L
        synchronized(fmLock) {
            fmN = fmCount
            for (i in 0 until fmN) {
                fmTotalSum += fmTotal[i]
                fmUiSum += fmUi[i]
                fmRenderSum += fmRender[i]
            }
        }
        val fmTotalMs = if (fmN > 0) fmTotalSum / 1_000_000f / fmN else 0f
        val fmUiMs = if (fmN > 0) fmUiSum / 1_000_000f / fmN else 0f
        val fmRenderMs = if (fmN > 0) fmRenderSum / 1_000_000f / fmN else 0f

        return synchronized(stateLock) {
            PerfSnapshot(
                frameSamples = n,
                fps = fps,
                recentFps = recentFps,
                recentFrameMs = recentFrameMs,
                avgFrameMs = avgMs,
                maxFrameMs = maxMs,
                jankCount = jank,
                jankPercent = jankPercent,
                fmSamples = fmN,
                fmTotalMs = fmTotalMs,
                fmUiMs = fmUiMs,
                fmRenderMs = fmRenderMs,
                cpuAvailable = cpuAvailable,
                appCpuPercent = appCpuPercent,
                deviceCpuPercent = deviceCpuPercent,
                coreLoads = coreLoadsSnapshot,
                heapUsedMb = heapUsedMb,
                heapMaxMb = heapMaxMb,
                pssMb = pssMb,
                nativePssMb = nativePssMb,
                availRamMb = availRamMb,
                totalRamMb = totalRamMb,
                coilMemUsedMb = coilMemUsedMb,
                coilMemMaxMb = coilMemMaxMb,
                coilDiskUsedMb = coilDiskUsedMb,
                coilDiskMaxMb = coilDiskMaxMb,
                gpuRenderer = gpuRenderer,
            )
        }
    }

    private fun sampleCpu() {
        val lines = runCatching { File("/proc/stat").readLines() }.getOrNull() ?: return
        var totalAll = 0L
        var idleAll = 0L
        var seenCores = 0
        val coreTotals = LongArray(MAX_CORES)
        val coreIdles = LongArray(MAX_CORES)
        for (line in lines) {
            if (!line.startsWith("cpu")) break
            val parts = line.split(' ', '\t').filter { it.isNotEmpty() }
            if (parts.isEmpty()) continue
            val name = parts[0]
            if (name.length > 3 && name != "cpu") {
                val idx = name.removePrefix("cpu").toIntOrNull() ?: continue
                if (idx !in 0 until MAX_CORES) continue
                var total = 0L
                for (i in 1 until minOf(parts.size, 9)) {
                    total += parts[i].toLongOrNull() ?: 0L
                }
                val idle = (parts.getOrNull(4)?.toLongOrNull() ?: 0L) +
                        (parts.getOrNull(5)?.toLongOrNull() ?: 0L)
                coreTotals[idx] = total
                coreIdles[idx] = idle
                if (idx + 1 > seenCores) seenCores = idx + 1
            } else if (name == "cpu") {
                var total = 0L
                for (i in 1 until minOf(parts.size, 9)) {
                    total += parts[i].toLongOrNull() ?: 0L
                }
                idleAll = (parts.getOrNull(4)?.toLongOrNull() ?: 0L) +
                        (parts.getOrNull(5)?.toLongOrNull() ?: 0L)
                totalAll = total
            }
        }
        if (totalAll <= 0L) return
        synchronized(stateLock) {
            if (prevTotalAll > 0L && totalAll > prevTotalAll) {
                val dTotal = totalAll - prevTotalAll
                val dIdle = (idleAll - prevIdleAll).coerceAtLeast(0L)
                val busy = (dTotal - dIdle).coerceAtLeast(0L)
                deviceCpuPercent = (busy * 100f / dTotal).coerceIn(0f, 100f)
                coreCount = seenCores
                for (i in 0 until seenCores) {
                    val dT = coreTotals[i] - prevCoreTotals[i]
                    if (dT > 0L) {
                        val dI = (coreIdles[i] - prevCoreIdles[i]).coerceAtLeast(0L)
                        coreLoads[i] = ((dT - dI).coerceAtLeast(0L) * 100f / dT).coerceIn(0f, 100f)
                    }
                }
            }
            cpuAvailable = true
            prevTotalAll = totalAll
            prevIdleAll = idleAll
            for (i in 0 until seenCores) {
                prevCoreTotals[i] = coreTotals[i]
                prevCoreIdles[i] = coreIdles[i]
            }
            if (seenCores > 0) {
                coreCount = seenCores
                // Build the immutable list once per sample instead of once per UI poll.
                coreLoadsSnapshot = List(seenCores) { coreLoads[it] }
            }
        }
    }

    private fun sampleAppCpu() {
        val text = runCatching { File("/proc/self/stat").readText() }.getOrNull() ?: return
        val close = text.lastIndexOf(')')
        if (close < 0) return
        val parts = text.substring(close + 1).trim().split(' ')
        if (parts.size < 13) return
        val utime = parts[11].toLongOrNull() ?: return
        val stime = parts[12].toLongOrNull() ?: return
        val ticks = utime + stime
        val now = System.nanoTime()
        val prevTicks = prevAppTicks
        val prevNs = prevAppTimeNs
        if (prevTicks >= 0L && prevNs > 0L) {
            val dTicks = ticks - prevTicks
            val dSec = (now - prevNs) / 1_000_000_000.0
            if (dTicks >= 0L && dSec > 0.05) {
                val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
                val pct = (dTicks / 100.0 / dSec / cores * 100.0).toFloat().coerceIn(0f, 100f)
                synchronized(stateLock) {
                    appCpuPercent = pct
                    cpuAvailable = true
                }
            }
        }
        prevAppTicks = ticks
        prevAppTimeNs = now
    }

    private fun sampleMemory() {
        val rt = Runtime.getRuntime()
        val heapUsed = (rt.totalMemory() - rt.freeMemory()) / MB
        val heapMax = rt.maxMemory() / MB
        val mi = Debug.MemoryInfo()
        runCatching { Debug.getMemoryInfo(mi) }
        val pss = mi.totalPss / 1024L
        val nativePss = mi.nativePss / 1024L
        var avail = 0L
        var total = 0L
        runCatching {
            val am = appContext.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val info = ActivityManager.MemoryInfo()
            am.getMemoryInfo(info)
            avail = info.availMem / MB
            total = info.totalMem / MB
        }
        synchronized(stateLock) {
            heapUsedMb = heapUsed
            heapMaxMb = heapMax
            pssMb = pss
            nativePssMb = nativePss
            if (total > 0L) {
                availRamMb = avail
                totalRamMb = total
            }
        }
    }

    private fun sampleCoil() {
        val loader = SingletonImageLoader.get(appContext)
        val mem = loader.memoryCache
        val disk = loader.diskCache
        val memUsed = mem?.size ?: -1L
        val memMax = mem?.maxSize ?: 0L
        val diskUsed = disk?.size ?: -1L
        val diskMax = disk?.maxSize ?: 0L
        synchronized(stateLock) {
            coilMemUsedMb = if (memUsed >= 0L) memUsed / MB else -1L
            coilMemMaxMb = memMax / MB
            coilDiskUsedMb = if (diskUsed >= 0L) diskUsed / MB else -1L
            coilDiskMaxMb = diskMax / MB
        }
    }

    private fun queryGpuRenderer(): String {
        var display: android.opengl.EGLDisplay? = null
        var surface: android.opengl.EGLSurface? = null
        var context: android.opengl.EGLContext? = null
        try {
            display = android.opengl.EGL14.eglGetDisplay(android.opengl.EGL14.EGL_DEFAULT_DISPLAY)
            if (display == android.opengl.EGL14.EGL_NO_DISPLAY) return ""
            val version = IntArray(2)
            if (!android.opengl.EGL14.eglInitialize(display, version, 0, version, 1)) return ""
            val configAttribs = intArrayOf(
                android.opengl.EGL14.EGL_RENDERABLE_TYPE, android.opengl.EGL14.EGL_OPENGL_ES2_BIT,
                android.opengl.EGL14.EGL_SURFACE_TYPE, android.opengl.EGL14.EGL_PBUFFER_BIT,
                android.opengl.EGL14.EGL_RED_SIZE, 8,
                android.opengl.EGL14.EGL_GREEN_SIZE, 8,
                android.opengl.EGL14.EGL_BLUE_SIZE, 8,
                android.opengl.EGL14.EGL_NONE,
            )
            val configs = arrayOfNulls<android.opengl.EGLConfig>(1)
            val numConfigs = IntArray(1)
            if (!android.opengl.EGL14.eglChooseConfig(display, configAttribs, 0, configs, 0, 1, numConfigs, 0) ||
                numConfigs[0] <= 0
            ) return ""
            val config = configs[0] ?: return ""
            val ctxAttribs = intArrayOf(
                android.opengl.EGL14.EGL_CONTEXT_CLIENT_VERSION, 2,
                android.opengl.EGL14.EGL_NONE,
            )
            context = android.opengl.EGL14.eglCreateContext(
                display, config, android.opengl.EGL14.EGL_NO_CONTEXT, ctxAttribs, 0,
            )
            if (context == android.opengl.EGL14.EGL_NO_CONTEXT) return ""
            val surfAttribs = intArrayOf(
                android.opengl.EGL14.EGL_WIDTH, 1,
                android.opengl.EGL14.EGL_HEIGHT, 1,
                android.opengl.EGL14.EGL_NONE,
            )
            surface = android.opengl.EGL14.eglCreatePbufferSurface(display, config, surfAttribs, 0)
            if (surface == android.opengl.EGL14.EGL_NO_SURFACE) return ""
            if (!android.opengl.EGL14.eglMakeCurrent(display, surface, surface, context)) return ""
            val renderer = android.opengl.GLES20.glGetString(android.opengl.GLES20.GL_RENDERER)
            return renderer?.trim()?.take(48) ?: ""
        } catch (_: Throwable) {
            return ""
        } finally {
            val d = display
            if (d != null && d != android.opengl.EGL14.EGL_NO_DISPLAY) {
                runCatching {
                    android.opengl.EGL14.eglMakeCurrent(
                        d,
                        android.opengl.EGL14.EGL_NO_SURFACE,
                        android.opengl.EGL14.EGL_NO_SURFACE,
                        android.opengl.EGL14.EGL_NO_CONTEXT,
                    )
                    surface?.let { android.opengl.EGL14.eglDestroySurface(d, it) }
                    context?.let { android.opengl.EGL14.eglDestroyContext(d, it) }
                    android.opengl.EGL14.eglTerminate(d)
                }
            }
        }
    }

    companion object {
        private const val MAX_CORES = 8
        private const val MB = 1024L * 1024L
    }
}
