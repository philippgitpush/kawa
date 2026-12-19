package com.philippgitpush.kawa.ui

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.philippgitpush.kawa.R
import com.philippgitpush.kawa.data.DbMigrationProgress
import com.philippgitpush.kawa.data.Store
import com.philippgitpush.kawa.data.t
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong

/** Keep the update screen visible briefly so fast migrations still read as an intentional step. */
private const val MIGRATION_MIN_VISIBLE_MS = 1400L

/** Minimum splash visibility on normal launches so the boot screen doesn't flash by. */
private const val BOOT_SPLASH_MIN_MS = 1000L

private sealed interface StartupState {
    data object Loading : StartupState
    data object Wiping : StartupState
    data class Migrating(val progress: DbMigrationProgress) : StartupState
    data class Failed(val message: String) : StartupState
    data object Ready : StartupState
}

/**
 * Runs [Store.prepare] off the main thread before any screen touches profiles/progress.
 * Pending schema migrations show a fullscreen progress UI; failures offer retry or a full
 * local data/cache wipe. Normal launches just pass through once the store is ready.
 */
@Composable
fun StoreGate(content: @Composable () -> Unit) {
    val appContext = LocalContext.current.applicationContext
    val stateFlow = remember { MutableStateFlow<StartupState>(StartupState.Loading) }
    val state by stateFlow.collectAsState()
    var attempt by remember { mutableStateOf(0) }
    var clearRequested by remember { mutableStateOf(false) }

    LaunchedEffect(attempt, appContext) {
        val clearing = clearRequested
        clearRequested = false
        stateFlow.value = if (clearing) StartupState.Wiping else StartupState.Loading
        val loadStartedAt = SystemClock.uptimeMillis()
        val migrationStartedAt = AtomicLong(0L)
        val result: Result<Unit> = withContext(Dispatchers.IO) {
            try {
                // Store.init() touches SharedPreferences and builds the SQLite helper; keeping it
                // on this worker avoids disk/prefs work on the main thread during cold start.
                if (clearing) {
                    runCatching {
                        Store.init(appContext)
                        Store.wipeAllData()
                    }
                }
                Store.init(appContext)
                Store.prepare { progress ->
                    migrationStartedAt.compareAndSet(0L, SystemClock.uptimeMillis())
                    stateFlow.value = StartupState.Migrating(progress)
                }
            } catch (t: Throwable) {
                if (t is kotlinx.coroutines.CancellationException) throw t
                Result.failure(t)
            }
        }
        if (result.isSuccess) {
            val started = migrationStartedAt.get()
            if (started > 0L) {
                val remaining = MIGRATION_MIN_VISIBLE_MS - (SystemClock.uptimeMillis() - started)
                if (remaining > 0L) delay(remaining)
            } else if (!clearing) {
                val remaining = BOOT_SPLASH_MIN_MS - (SystemClock.uptimeMillis() - loadStartedAt)
                if (remaining > 0L) delay(remaining)
            }
            stateFlow.value = StartupState.Ready
        } else {
            val message = result.exceptionOrNull()?.message?.takeIf { it.isNotBlank() }
                ?: t("common.unknown_error")
            stateFlow.value = StartupState.Failed(message)
        }
    }

    when (val s = state) {
        StartupState.Ready -> content()
        is StartupState.Migrating -> MigrationScreen(s.progress)
        is StartupState.Failed -> MigrationFailedScreen(
            message = s.message,
            onRetry = {
                stateFlow.value = StartupState.Loading
                attempt++
            },
            onClearData = {
                clearRequested = true
                stateFlow.value = StartupState.Wiping
                attempt++
            },
        )

        StartupState.Wiping -> {
            // Block Back while local data is being wiped so the app cannot exit mid-wipe.
            BackHandler(enabled = true) {}
            KawaBackground {
                LoadingBox(label = t("startup.deleting_data"))
            }
        }

        StartupState.Loading -> BootSplashScreen()
    }
}

@Composable
private fun BootSplashScreen() {
    val logoAlpha = remember { Animatable(0f) }
    val logoScale = remember { Animatable(0.92f) }
    val spinnerAlpha = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        launch { logoAlpha.animateTo(1f, tween(durationMillis = 220)) }
        launch { logoScale.animateTo(1f, tween(durationMillis = 400, easing = FastOutSlowInEasing)) }
        launch { spinnerAlpha.animateTo(1f, tween(durationMillis = 200)) }
    }
    KawaBackground {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Image(
                    painter = painterResource(R.drawable.kawa_logo),
                    contentDescription = "Kawa",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .height(72.dp)
                        .width(212.dp)
                        .graphicsLayer {
                            alpha = logoAlpha.value
                            scaleX = logoScale.value
                            scaleY = logoScale.value
                        },
                )
                Spacer(Modifier.height(28.dp))
                CircularProgressIndicator(
                    color = Palette.AccentHigh,
                    strokeWidth = 2.5.dp,
                    modifier = Modifier
                        .size(28.dp)
                        .graphicsLayer { alpha = spinnerAlpha.value },
                )
            }
        }
    }
}

@Composable
private fun MigrationScreen(progress: DbMigrationProgress) {
    BackHandler(enabled = true) {}
    val bar = remember { Animatable(0f) }
    LaunchedEffect(progress.fraction) {
        bar.animateTo(
            targetValue = progress.fraction.coerceIn(0f, 1f),
            animationSpec = tween(durationMillis = 420, easing = LinearEasing),
        )
    }
    KawaBackground {
        Box(
            modifier = Modifier.fillMaxSize().padding(48.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier.width(460.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = t("startup.updating"),
                    color = Palette.Text,
                    style = MaterialTheme.typography.headlineMedium,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    text = t("startup.your_data_is_being_prepared_for_the_new_version_this_only_takes"),
                    color = Palette.Secondary,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(28.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Palette.Track),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(bar.value.coerceIn(0.0001f, 1f))
                            .fillMaxHeight()
                            .background(Palette.AccentHigh),
                    )
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    text = progress.label,
                    color = Palette.Secondary,
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
private fun MigrationFailedScreen(
    message: String,
    onRetry: () -> Unit,
    onClearData: () -> Unit,
) {
    var confirmClear by remember { mutableStateOf(false) }
    val retryFocus = remember { FocusRequester() }
    LaunchedEffect(confirmClear) {
        if (!confirmClear) {
            if (!requestFocusNow(retryFocus, attempts = 16)) {
                requestFocusRetry(retryFocus, attempts = 6)
            }
        }
    }
    KawaBackground {
        Box(
            modifier = Modifier.fillMaxSize().padding(48.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier.width(600.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = t("repo.update_failed"),
                    color = Palette.Text,
                    style = MaterialTheme.typography.headlineMedium,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(14.dp))
                Text(
                    text = t("startup.the_data_could_not_be_migrated_to_the_new_version_try_again_or_d"),
                    color = Palette.Secondary,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = message,
                    color = Palette.Muted,
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(26.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    PrimaryButton(
                        text = t("common.try_again"),
                        onClick = onRetry,
                        focusRequester = retryFocus,
                    )
                    SecondaryButton(
                        text = t("startup.delete_data_cache"),
                        onClick = { confirmClear = true },
                        destructive = true,
                    )
                }
            }
        }
    }
    if (confirmClear) {
        DestructiveConfirmDialog(
            title = t("startup.delete_all_title"),
            message = t("startup.profiles_progress_settings_and_caches_will_be_permanently_delete"),
            confirmLabel = t("startup.delete_all_confirm"),
            onDismiss = { confirmClear = false },
            onConfirm = {
                confirmClear = false
                onClearData()
            },
        )
    }
}
