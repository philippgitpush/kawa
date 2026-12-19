package com.philippgitpush.kawa.ui

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import com.philippgitpush.kawa.data.CaptchaBroker
import com.philippgitpush.kawa.data.CaptchaState
import com.philippgitpush.kawa.data.DebugEntry
import com.philippgitpush.kawa.data.Sources
import com.philippgitpush.kawa.data.isSafeWebUrl
import kotlinx.coroutines.delay

/**
 * Debug-only preview of the captcha handoff. Opens a live session with a test target URL; when
 * the phone page reports "done", the preview fakes a short verification and resets so the flow
 * can be inspected repeatedly without needing a real stream challenge.
 */
@Composable
fun CaptchaPreviewScreen(onClose: () -> Unit) {
    val session = remember {
        val target = DebugEntry.previewCaptchaUrl?.takeIf { isSafeWebUrl(it) }
            ?: Sources.first()?.baseUrl?.takeIf { isSafeWebUrl(it) }
            ?: "about:blank"
        CaptchaBroker.createPreview(target)
    }
    BackHandler {
        onClose()
    }
    LaunchedEffect(session.id) {
        session.state.collect { state ->
            if (state is CaptchaState.Solving) {
                delay(700)
                // Only advance if the cycle is still in Solving (e.g. not failed/cancelled).
                if (session.state.value is CaptchaState.Solving) {
                    CaptchaBroker.markSuccess(session.id)
                }
                delay(1400)
                if (session.state.value is CaptchaState.Success) {
                    CaptchaBroker.reset(session.id)
                }
            }
        }
    }
    CaptchaScreen(
        session = session,
        onRetry = { CaptchaBroker.reset(session.id) },
        onCancel = onClose,
    )
}
