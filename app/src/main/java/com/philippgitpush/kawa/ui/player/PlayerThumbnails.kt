package com.philippgitpush.kawa.ui

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import androidx.compose.foundation.Canvas
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import com.philippgitpush.kawa.data.Net
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import kotlin.coroutines.resume

private const val MAX_THUMBNAIL_BYTES = 5 * 1024 * 1024

internal suspend fun downloadThumbnail(url: String, outFile: File): String? = withContext(Dispatchers.IO) {
    suspendCancellableCoroutine<String?> { cont ->
        val saved = try {
            val request = Request.Builder().url(url).header("User-Agent", Net.UA).build()
            val call = Net.client.newCall(request)
            cont.invokeOnCancellation { call.cancel() }
            call.execute().use download@{ response ->
                if (!response.isSuccessful || !cont.isActive) return@download null
                val body = response.body ?: return@download null
                if (body.contentLength() > MAX_THUMBNAIL_BYTES) return@download null
                val dir = outFile.absoluteFile.parentFile ?: return@download null
                dir.mkdirs()
                val tmp = File.createTempFile("thumb-", ".tmp", dir)
                try {
                    val input = body.byteStream()
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    var total = 0
                    FileOutputStream(tmp).use { output ->
                        while (cont.isActive) {
                            val remaining = MAX_THUMBNAIL_BYTES - total
                            val n = input.read(buffer, 0, minOf(buffer.size, remaining + 1))
                            if (n < 0) break
                            if (n > remaining) return@download null
                            output.write(buffer, 0, n)
                            total += n
                        }
                    }
                    if (total == 0 || !cont.isActive || !tmp.renameTo(outFile)) return@download null
                    outFile.absolutePath
                } finally {
                    tmp.delete()
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        cont.resume(saved)
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
internal suspend fun captureVideoFrame(view: PlayerView?, outFile: File, stillCurrent: () -> Boolean): String? {
    val surface = (view?.videoSurfaceView as? SurfaceView) ?: return null
    val w = surface.width
    val h = surface.height
    if (w <= 0 || h <= 0 || !surface.holder.surface.isValid) return null
    // PixelCopy scales to the destination. Preserve aspect ratio for the final center crop.
    val scale = minOf(1.0, 720.0 / maxOf(w, h), maxOf(480.0 / w, 270.0 / h))
    val bitmap = withContext(Dispatchers.Default) capture@{
        try {
            val full = Bitmap.createBitmap(
                kotlin.math.round(w * scale).toInt().coerceAtLeast(1),
                kotlin.math.round(h * scale).toInt().coerceAtLeast(1),
                Bitmap.Config.ARGB_8888,
            )
            val ok = withContext(Dispatchers.Main) {
                suspendCancellableCoroutine<Boolean> { cont ->
                    try {
                        PixelCopy.request(surface, full, { result ->
                            if (cont.isActive) cont.resume(result == PixelCopy.SUCCESS)
                        }, Handler(Looper.getMainLooper()))
                    } catch (_: Throwable) {
                        if (cont.isActive) cont.resume(false)
                    }
                }
            }
            if (!ok) {
                full.recycle()
                return@capture null
            }
            if (full.width == 480 && full.height == 270) return@capture full
            val scaled = centerCrop(full, 480, 270)
            if (scaled !== full) full.recycle()
            scaled
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    } ?: return null
    var staged: File? = null
    try {
        val tmp = withContext(Dispatchers.IO) {
            outFile.parentFile?.mkdirs()
            val file = File.createTempFile("preview", ".tmp", outFile.parentFile)
            staged = file
            val encoded = FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.JPEG, 82, it) }
            file.takeIf { encoded && it.length() > 0L }
        } ?: return null
        // Publish only after rechecking ownership on the player thread, without suspending again.
        if (!stillCurrent() || !tmp.renameTo(outFile)) return null
        staged = null
        return outFile.absolutePath
    } catch (_: java.io.IOException) {
        return null
    } finally {
        bitmap.recycle()
        staged?.delete()
    }
}

private fun centerCrop(src: Bitmap, targetW: Int, targetH: Int): Bitmap {
    val srcRatio = src.width.toFloat() / src.height
    val targetRatio = targetW.toFloat() / targetH
    val cropW: Int
    val cropH: Int
    if (srcRatio > targetRatio) {
        cropH = src.height
        cropW = (src.height * targetRatio).toInt().coerceAtLeast(1)
    } else {
        cropW = src.width
        cropH = (src.width / targetRatio).toInt().coerceAtLeast(1)
    }
    val x = (src.width - cropW) / 2
    val y = (src.height - cropH) / 2
    // Draw the crop straight into the small target bitmap: one allocation instead of two
    // intermediates on every thumbnail refresh.
    val out = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(out)
    val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    canvas.drawBitmap(
        src,
        Rect(x, y, x + cropW, y + cropH),
        Rect(0, 0, targetW, targetH),
        paint,
    )
    return out
}
