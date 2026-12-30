package com.philippgitpush.kawa.ui

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.PixelCopy
import android.webkit.WebView
import com.philippgitpush.kawa.data.CaptchaFrame
import com.philippgitpush.kawa.data.CaptchaRemoteControl
import com.philippgitpush.kawa.data.Net
import kotlinx.coroutines.isActive
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.coroutines.resume

internal suspend fun captureInto(
    activity: Activity,
    wv: WebView,
    bitmap: Bitmap,
    rect: Rect,
    handler: Handler,
): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
        return runCatching {
            val canvas = Canvas(bitmap)
            wv.draw(canvas)
            true
        }.getOrDefault(false)
    }

    return suspendCancellableCoroutine { cont ->
        try {
            PixelCopy.request(
                activity.window,
                rect,
                bitmap,
                { result -> if (cont.isActive) cont.resume(result == PixelCopy.SUCCESS) },
                handler,
            )
        } catch (_: Throwable) {
            if (cont.isActive) cont.resume(false)
        }
    }
}

internal inline fun frameRunCatching(block: () -> Unit) {
    runCatching(block)
}

private const val CAPTCHA_FRAME_DEMAND_TTL_MS = 4_000L

internal class WebCaptchaControl : CaptchaRemoteControl {
    private val lock = ReentrantLock()
    private val frameAvailable = lock.newCondition()
    private var seq = 0L
    private var frame: CaptchaFrame? = null
    private val handler = Handler(Looper.getMainLooper())
    private val syncedCookies = java.util.concurrent.ConcurrentHashMap<String, String>()

    @Volatile
    private var lastDemandAt = 0L

    @Volatile
    var webView: WebView? = null

    /** True while the phone page is polling for frames, so the TV only captures when watched. */
    fun hasFrameDemand(): Boolean =
        System.currentTimeMillis() - lastDemandAt < CAPTCHA_FRAME_DEMAND_TTL_MS

    fun publish(jpeg: ByteArray, width: Int, height: Int) {
        lock.withLock {
            seq += 1
            frame = CaptchaFrame(seq, jpeg, width, height)
            frameAvailable.signalAll()
        }
    }

    fun seedCookiesIfChanged(url: String, cookie: String): Boolean {
        val previous = syncedCookies.put(url, cookie)
        if (previous == cookie) return false
        Net.seedCookies(url, cookie)
        return true
    }

    fun postIfActive(wv: WebView, action: () -> Unit) {
        handler.post { if (webView === wv) runCatching(action) }
    }

    fun detach() {
        webView = null
        handler.removeCallbacksAndMessages(null)
        lastDemandAt = 0L
        syncedCookies.clear()
        lock.withLock {
            frame = null
        }
    }

    override fun awaitFrame(sinceSeq: Long, timeoutMs: Long): CaptchaFrame? {
        lastDemandAt = System.currentTimeMillis()
        lock.withLock {
            val deadline = System.currentTimeMillis() + timeoutMs
            while (true) {
                val current = frame
                if ((current != null && current.seq > sinceSeq) || System.currentTimeMillis() >= deadline) {
                    return current
                }
                try {
                    val remaining = (deadline - System.currentTimeMillis()).coerceAtLeast(1L)
                    frameAvailable.await(remaining, TimeUnit.MILLISECONDS)
                } catch (_: InterruptedException) {
                    return frame
                }
            }
        }
    }

    override fun tap(nx: Float, ny: Float) {
        handler.post {
            val wv = webView ?: return@post
            val w = wv.width
            val h = wv.height
            if (w <= 0 || h <= 0) return@post
            val x = nx.coerceIn(0f, 1f) * w
            val y = ny.coerceIn(0f, 1f) * h
            val downTime = SystemClock.uptimeMillis()
            val down = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, x, y, 0)
            runCatching { wv.dispatchTouchEvent(down) }
            down.recycle()
            handler.postDelayed({
                if (webView !== wv) return@postDelayed
                val upTime = SystemClock.uptimeMillis()
                val up = MotionEvent.obtain(downTime, upTime, MotionEvent.ACTION_UP, x, y, 0)
                runCatching { wv.dispatchTouchEvent(up) }
                up.recycle()
            }, 70L)
        }
    }

    override fun scroll(dyNorm: Float) {
        handler.post {
            val wv = webView ?: return@post
            val h = wv.height
            if (h <= 0) return@post
            val delta = (dyNorm * h).coerceIn(-h * 2f, h * 2f)
            runCatching {
                wv.evaluateJavascript("window.scrollBy({top: $delta, behavior: 'auto'})", null)
            }
        }
    }

    override fun back() {
        handler.post {
            val wv = webView ?: return@post
            runCatching { if (wv.canGoBack()) wv.goBack() }
        }
    }

    override fun reload() {
        handler.post {
            val wv = webView ?: return@post
            runCatching { wv.reload() }
        }
    }
}
