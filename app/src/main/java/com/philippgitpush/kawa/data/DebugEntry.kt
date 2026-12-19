package com.philippgitpush.kawa.data

/** Debug-only entry points for previewing flows like the captcha handoff. */
object DebugEntry {
    @Volatile var openCaptchaPreview: Boolean = false
    @Volatile var previewCaptchaUrl: String? = null
}
