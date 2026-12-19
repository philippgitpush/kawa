package com.philippgitpush.kawa.data

import java.util.concurrent.ConcurrentHashMap

data class CaptchaFrame(
    val seq: Long,
    val jpeg: ByteArray,
    val width: Int,
    val height: Int,
)

interface CaptchaRemoteControl {
    fun awaitFrame(sinceSeq: Long, timeoutMs: Long): CaptchaFrame?
    fun tap(nx: Float, ny: Float)
    fun scroll(dyNorm: Float)
    fun back()
    fun reload()
}

/** Bridges the phone captcha page to the live browser surface hosted on the TV. */
object CaptchaRemote {
    private val controls = ConcurrentHashMap<String, CaptchaRemoteControl>()

    fun register(id: String, control: CaptchaRemoteControl) {
        controls[id] = control
    }

    fun unregister(id: String) {
        controls.remove(id)
    }

    fun get(id: String): CaptchaRemoteControl? = controls[id]
}
