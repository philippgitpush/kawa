package com.philippgitpush.kawa.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.philippgitpush.kawa.data.AppUpdater
import com.philippgitpush.kawa.data.KawaUpdate
import com.philippgitpush.kawa.data.t
import kotlinx.coroutines.launch

private val UpdateCardShape = RoundedCornerShape(14.dp)
private val UpdateDialogShape = RoundedCornerShape(16.dp)

@Composable
fun UpdateBanner(
    version: String,
    onUpdateClick: () -> Unit,
    onNavigateDown: () -> Unit,
    focusRequester: FocusRequester?,
    onFocusChanged: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 40.dp, vertical = 8.dp)
            .clip(UpdateCardShape)
            .background(Palette.Card)
            .border(1.dp, Palette.Hairline, UpdateCardShape)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = t("update.available_title", version),
                color = Palette.Text,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = t("update.available_subtitle"),
                color = Palette.Secondary,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(12.dp))
        SecondaryButton(
            text = t("update.update_action"),
            onClick = onUpdateClick,
            focusRequester = focusRequester,
            onFocusChanged = onFocusChanged,
            modifier = Modifier.directionKeyHandler { key ->
                when (key) {
                    Key.DirectionDown -> {
                        onNavigateDown()
                        true
                    }

                    Key.DirectionUp, Key.DirectionLeft, Key.DirectionRight -> true
                    else -> false
                }
            },
        )
    }
}

@Composable
fun UpdateDialog(update: KawaUpdate, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val updateFocus = remember { FocusRequester() }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        requestFocusNow(updateFocus, attempts = 24)
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                scope.launch { requestFocusNow(updateFocus, attempts = 24) }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Dialog(
        onDismissRequest = { if (!busy) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        ProvideKawaDensity {
            ModalBackdrop(
                onDismiss = if (busy) null else onDismiss,
                scrimColor = Palette.Deep.copy(alpha = 0.72f),
                contentAlignment = Alignment.Center,
            ) { panelModifier ->
                Column(
                    modifier = panelModifier
                        .widthIn(max = 640.dp)
                        .fillMaxWidth(0.9f)
                        .heightIn(max = 560.dp)
                        .clip(UpdateDialogShape)
                        .background(Palette.Deep.copy(alpha = 0.97f))
                        .border(1.dp, Palette.HairlineStrong, UpdateDialogShape)
                        .padding(20.dp),
                ) {
                    Text(
                        text = t("update.dialog_title"),
                        color = Palette.Text,
                        style = MaterialTheme.typography.headlineSmall,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = t("update.dialog_subtitle", update.version),
                        color = Palette.Secondary,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = t("update.changelog"),
                        color = Palette.Muted,
                        style = MaterialTheme.typography.labelMedium,
                    )
                    Spacer(Modifier.height(6.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .heightIn(max = 300.dp)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        MarkdownContent(
                            markdown = update.changelog.ifBlank { t("update.no_changelog") },
                        )
                    }
                    if (error != null) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = error ?: "",
                            color = Palette.Negative,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Spacer(Modifier.height(18.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        SecondaryButton(
                            text = t("update.later"),
                            onClick = onDismiss,
                            enabled = !busy,
                        )
                        PrimaryButton(
                            text = t("update.install_button"),
                            onClick = {
                                if (busy) return@PrimaryButton
                                busy = true
                                error = null
                                scope.launch {
                                    runCatching {
                                        val file = AppUpdater.downloadApk(context, update)
                                        AppUpdater.installApk(context, file)
                                    }.onSuccess {
                                        onDismiss()
                                    }.onFailure {
                                        error = it.message ?: t("update.failed")
                                    }
                                    busy = false
                                }
                            },
                            focusRequester = updateFocus,
                            enabled = !busy,
                            loading = busy,
                        )
                    }
                }
            }
        }
    }
}
