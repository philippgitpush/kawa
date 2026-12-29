package com.philippgitpush.kawa

import android.content.pm.ApplicationInfo
import android.os.Bundle
import android.os.Build
import android.content.res.Configuration
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge

import android.view.accessibility.AccessibilityManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.lifecycle.lifecycleScope
import com.philippgitpush.kawa.data.AppUpdater
import com.philippgitpush.kawa.data.DebugEntry
import com.philippgitpush.kawa.data.Net
import com.philippgitpush.kawa.data.isHttpUrl
import com.philippgitpush.kawa.data.Store
import com.philippgitpush.kawa.ui.KawaRoot
import com.philippgitpush.kawa.ui.KawaTheme
import com.philippgitpush.kawa.ui.PerfOverlayHost
import com.philippgitpush.kawa.ui.RepoUnlockHost
import com.philippgitpush.kawa.ui.RequestOverlayHost
import com.philippgitpush.kawa.ui.UiSounds
import com.philippgitpush.kawa.ui.isDirectionKey
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onResume() {
        super.onResume()
        lifecycleScope.launch { runCatching { AppUpdater.checkOnResume(this@MainActivity) } }
    }


    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val isTv = (resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK) ==
            Configuration.UI_MODE_TYPE_TELEVISION
        if (!isTv) {
            enableEdgeToEdge(
                statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
                navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                window.isNavigationBarContrastEnforced = false
            }
        }
        Net.init(applicationContext)
        val debuggable = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        if (savedInstanceState == null && debuggable) {
            intent?.getStringExtra("captcha_host")?.takeIf { it.matches(Regex("[A-Za-z0-9.:_-]+")) }?.let {
                // Rare debug launch path: persist the override before StoreGate starts.
                Store.init(applicationContext)
                Store.captchaHostOverride = it
            }
            intent?.getStringExtra("captcha_url")?.takeIf { isHttpUrl(it) }?.let { DebugEntry.previewCaptchaUrl = it }
            if (intent?.getBooleanExtra("open_captcha", false) == true) {
                DebugEntry.openCaptchaPreview = true
            }
        }
        setContent {
            KawaTheme {
                val exposeSemantics = !isTv || (getSystemService(ACCESSIBILITY_SERVICE) as? AccessibilityManager)
                    ?.isTouchExplorationEnabled == true
                Box(
                    Modifier
                        .fillMaxSize()
                        .onPreviewKeyEvent { event ->
                            if (event.type == KeyEventType.KeyDown && isDirectionKey(event.key)) {
                                UiSounds.noteDirectionKey()
                            }
                            false
                        }
                        .then(if (exposeSemantics) Modifier else Modifier.clearAndSetSemantics {})
                ) {
                    RepoUnlockHost {
                        KawaRoot()
                    }
                    PerfOverlayHost()
                    RequestOverlayHost()
                }
            }
        }
    }
}
