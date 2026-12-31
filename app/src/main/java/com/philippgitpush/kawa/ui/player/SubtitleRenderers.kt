package com.philippgitpush.kawa.ui

import android.content.Context
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.text.TextOutput
import androidx.media3.exoplayer.text.TextRenderer

@OptIn(UnstableApi::class)
internal class SubtitleRenderers(context: Context) : DefaultRenderersFactory(context) {
    /** Positive values show subtitles later. */
    @Volatile
    var delaySeconds: Int = 0

    @androidx.annotation.OptIn(androidx.media3.common.util.ExperimentalApi::class)
    override fun buildTextRenderers(
        context: Context,
        output: TextOutput,
        outputLooper: Looper,
        extensionRendererMode: Int,
        out: ArrayList<Renderer>,
    ) {
        val firstTextIndex = out.size
        super.buildTextRenderers(context, output, outputLooper, extensionRendererMode, out)
        for (index in firstTextIndex until out.size) {
            val renderer = out[index]
            if (renderer is TextRenderer) {
                renderer.experimentalSetLegacyDecodingEnabled(true)
            }
            out[index] = object : Renderer by renderer {
                override fun render(positionUs: Long, elapsedRealtimeUs: Long) {
                    renderer.render(positionUs - delaySeconds * 1_000_000L, elapsedRealtimeUs)
                }
            }
        }
    }
}
