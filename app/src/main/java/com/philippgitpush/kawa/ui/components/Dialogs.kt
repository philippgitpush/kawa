package com.philippgitpush.kawa.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.platform.LocalView
import com.philippgitpush.kawa.data.t

private val DialogScrim = KawaDarkColors.window.copy(alpha = 0.62f)
private val DialogBadgeBackground = KawaDarkColors.negative.copy(alpha = 0.16f)
private val DialogBadgeBorder = KawaDarkColors.negative.copy(alpha = 0.55f)
private val DialogTitleStyle = KawaTypography.headlineLarge.copy(fontSize = 34.sp)
private val ConfirmDialogProperties = DialogProperties(usePlatformDefaultWidth = false)

/** Fullscreen dialog backdrop that dismisses on a tap outside the content panel. */
@Composable
fun ModalBackdrop(
    onDismiss: (() -> Unit)?,
    scrimColor: Color,
    modifier: Modifier = Modifier,
    contentAlignment: Alignment = Alignment.TopStart,
    content: @Composable BoxScope.(Modifier) -> Unit,
) {
    var panelBounds by remember { mutableStateOf(Rect.Zero) }
    val dismiss = onDismiss
    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(modifier)
            .background(scrimColor)
            .then(
                if (dismiss != null) {
                    Modifier.pointerInput(dismiss) {
                        detectTapGestures { position ->
                            if (!panelBounds.contains(position)) dismiss()
                        }
                    }
                } else Modifier
            ),
        contentAlignment = contentAlignment,
    ) {
        content(
            Modifier.onGloballyPositioned { coordinates ->
                panelBounds = coordinates.boundsInParent()
            }
        )
    }
}

@Composable
fun DestructiveConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val cancelFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        requestFocusNow(cancelFocus, attempts = 24)
    }
    Dialog(
        onDismissRequest = {
            onDismiss()
        },
        properties = ConfirmDialogProperties,
    ) {
        ProvideKawaDensity {
            val dialogView = LocalView.current
            LaunchedEffect(dialogView) {
                // Blur the activity behind the dialog on Android 12+ where supported.
                val window = (dialogView.parent as? DialogWindowProvider)?.window
                if (window != null && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                    runCatching {
                        val radius = dialogView.resources.displayMetrics.density * 18f
                        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                        window.setBackgroundBlurRadius(radius.toInt().coerceAtLeast(1))
                    }
                }
            }
            ModalBackdrop(
                onDismiss = onDismiss,
                scrimColor = DialogScrim,
                contentAlignment = Alignment.Center,
            ) { panelModifier ->
                Column(
                    modifier = panelModifier
                        .widthIn(max = 760.dp)
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        modifier = Modifier
                            .size(84.dp)
                            .background(DialogBadgeBackground, CircleShape)
                            .border(1.5.dp, DialogBadgeBorder, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = KawaIcons.AlertTriangle,
                            contentDescription = null,
                            tint = Palette.Negative,
                            modifier = Modifier.size(42.dp),
                        )
                    }
                    Spacer(Modifier.height(24.dp))
                    Text(
                        text = title,
                        color = Palette.Text,
                        style = DialogTitleStyle,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = message,
                        color = Palette.Secondary,
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(36.dp))
                    Row(
                        modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        SecondaryButton(
                            text = t("common.cancel"),
                            onClick = onDismiss,
                            focusRequester = cancelFocus,
                            modifier = Modifier.weight(1f),
                            fillWidth = true,
                        )
                        SecondaryButton(
                            text = confirmLabel,
                            onClick = onConfirm,
                            destructive = true,
                            modifier = Modifier.weight(1f),
                            fillWidth = true,
                        )
                    }
                }
            }
        }
    }
}
