package com.philippgitpush.kawa.data

import android.os.Process
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import java.util.concurrent.Executors

/**
 * Low-priority, bounded worker pools for scraping and image decoding. Keeps heavy background
 * work from stealing CPU and scheduling time from the UI/render threads on low-end TV boxes.
 */
internal object Work {
    private fun backgroundThread(name: String, r: Runnable): Thread =
        Thread({
            runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND) }
            r.run()
        }, name).apply { isDaemon = true }

    /** Single worker: scraped pages are parsed one at a time, never in parallel bursts. */
    val parseDispatcher: CoroutineDispatcher = Executors
        .newSingleThreadExecutor { r -> backgroundThread("kawa-parse", r) }
        .asCoroutineDispatcher()

    /** Two workers: image decoding is the main source of CPU spikes while navigating. */
    val imageDecodeDispatcher: CoroutineDispatcher = Executors
        .newFixedThreadPool(2) { r -> backgroundThread("kawa-decode", r) }
        .asCoroutineDispatcher()

    /** Single low-priority worker for app-level I/O (image-loader warmup, cache clears). */
    val ioDispatcher: CoroutineDispatcher = Executors
        .newSingleThreadExecutor { r -> backgroundThread("kawa-io", r) }
        .asCoroutineDispatcher()
}
