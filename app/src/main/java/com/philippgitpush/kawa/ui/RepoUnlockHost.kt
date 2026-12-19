package com.philippgitpush.kawa.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.philippgitpush.kawa.data.LockedRepo
import com.philippgitpush.kawa.data.SourceRepositories
import com.philippgitpush.kawa.data.t

object RepoUnlockRequest {
    var pendingUrl: String? by mutableStateOf(null)
}

@Composable
fun RepoUnlockHost(content: @Composable () -> Unit) {
    var progress by remember { mutableIntStateOf(0) }
    var showDialog by remember { mutableStateOf(false) }
    var pinInput by remember { mutableStateOf("") }
    var pinError by remember { mutableStateOf(false) }
    val hasNoRepo = SourceRepositories.repoState.value.isEmpty()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { event ->
                if (hasNoRepo &&
                    !showDialog &&
                    event.type == KeyEventType.KeyDown &&
                    event.nativeKeyEvent.repeatCount == 0
                ) {
                    val direction = when (event.key) {
                        Key.DirectionUp -> 0
                        Key.DirectionDown -> 1
                        Key.DirectionLeft -> 2
                        Key.DirectionRight -> 3
                        else -> -1
                    }
                    if (direction >= 0) {
                        val next = when {
                            LockedRepo.matchesStep(progress, direction) -> progress + 1
                            LockedRepo.matchesStep(0, direction) -> 1
                            else -> 0
                        }
                        if (next >= LockedRepo.patternLength) {
                            progress = 0
                            pinInput = ""
                            pinError = false
                            showDialog = true
                        } else {
                            progress = next
                        }
                    }
                }
                false
            },
    ) {
        content()
    }

    if (showDialog) {
        PinDialog(
            pin = pinInput,
            error = pinError,
            onPinChange = { value ->
                pinInput = value
                pinError = false
            },
            onSubmit = {
                val url = LockedRepo.decryptUrl(pinInput)
                if (url != null) {
                    showDialog = false
                    pinInput = ""
                    pinError = false
                    RepoUnlockRequest.pendingUrl = url
                } else {
                    pinError = true
                }
            },
            onDismiss = {
                showDialog = false
                pinInput = ""
                pinError = false
            },
        )
    }
}

@Composable
private fun PinDialog(
    pin: String,
    error: Boolean,
    onPinChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onDismiss: () -> Unit,
) {
    val pinFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        if (!requestFocusNow(pinFocus, attempts = 24)) {
            requestFocusRetry(pinFocus, attempts = 6)
        }
    }
    val shape = RoundedCornerShape(16.dp)
    Dialog(
        onDismissRequest = { onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        ProvideKawaDensity {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Palette.Deep.copy(alpha = 0.72f)),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    modifier = Modifier
                        .width(420.dp)
                        .clip(shape)
                        .background(Palette.Deep.copy(alpha = 0.97f))
                        .border(1.dp, Palette.HairlineStrong, shape)
                        .padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Text(
                        text = t("locked.pin_title"),
                        color = Palette.Text,
                        style = MaterialTheme.typography.titleLarge,
                    )
                    TvTextField(
                        value = pin,
                        onValueChange = onPinChange,
                        placeholder = t("locked.pin_placeholder"),
                        modifier = Modifier.fillMaxWidth(),
                        focusRequester = pinFocus,
                        imeAction = ImeAction.Done,
                        onImeAction = onSubmit,
                        textStyle = MaterialTheme.typography.bodyLarge,
                        maxLength = 16,
                    )
                    if (error) {
                        Text(
                            text = t("locked.pin_error"),
                            color = Palette.Negative,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        PrimaryButton(
                            text = t("locked.pin_confirm"),
                            onClick = onSubmit,
                            modifier = Modifier.weight(1f),
                        )
                        SecondaryButton(
                            text = t("common.cancel"),
                            onClick = onDismiss,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}
