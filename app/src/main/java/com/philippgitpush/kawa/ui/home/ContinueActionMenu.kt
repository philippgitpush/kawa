package com.philippgitpush.kawa.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.philippgitpush.kawa.data.I18n
import com.philippgitpush.kawa.data.MediaKind
import com.philippgitpush.kawa.data.ProgressEntry
import com.philippgitpush.kawa.data.t

private val ContinueMenuShape = RoundedCornerShape(8.dp)
private val ContinueDialogShape = RoundedCornerShape(16.dp)

@Composable
internal fun ContinueActionMenu(
    entry: ProgressEntry,
    isFavorite: Boolean,
    onOpenOverview: () -> Unit,
    onToggleFavorite: () -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        if (!requestFocusNow(focus, attempts = 24)) {
            requestFocusRetry(focus, attempts = 4, delayMs = 40)
        }
    }
    val isMovie = entry.kind == MediaKind.MOVIE || entry.episode == null
    val title = remember(entry, I18n.effectiveLanguage) {
        buildString {
            append(entry.title)
            entry.season?.let { season -> if (season > 0) append(t("home.season_dot", season)) }
            entry.episode?.let { episode -> append(t("home.episode_dot", episode)) }
        }
    }
    Dialog(
        onDismissRequest = {
            onDismiss()
        },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        ProvideKawaDensity {
            ModalBackdrop(
                onDismiss = onDismiss,
                scrimColor = Palette.Deep.copy(alpha = 0.72f),
            ) { panelModifier ->
                Column(
                    modifier = panelModifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 44.dp, bottom = 36.dp)
                        .width(430.dp)
                        .clip(ContinueDialogShape)
                        .background(Palette.Deep.copy(alpha = 0.97f))
                        .border(1.dp, Palette.HairlineStrong, ContinueDialogShape)
                        .padding(14.dp),
                ) {
                    Text(
                        text = title,
                        color = Palette.Secondary,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                    ContinueMenuRow(
                        label = if (isMovie) t("detail.movie_overview") else t("detail.series_overview"),
                        icon = KawaIcons.ArrowRight,
                        focusRequester = focus,
                        onClick = onOpenOverview,
                    )
                    ContinueMenuRow(
                        label = if (isFavorite) t("favorites.remove") else t("favorites.add"),
                        icon = if (isFavorite) KawaIcons.HeartFilled else KawaIcons.Heart,
                        onClick = onToggleFavorite,
                    )
                    ContinueMenuRow(
                        label = t("common.remove_from_continue"),
                        icon = KawaIcons.Trash,
                        onClick = onRemove,
                    )
                }
            }
        }
    }
}

@Composable
private fun ContinueMenuRow(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    focusRequester: FocusRequester? = null,
) {
    TvClickable(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        focusRequester = focusRequester,
    ) { focused ->
        val shape = ContinueMenuShape
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(if (focused) Palette.RaisedHigh.copy(alpha = 0.9f) else Color.Transparent)
                .then(if (focused) Modifier.border(2.dp, Palette.FocusRing, shape) else Modifier)
                .padding(horizontal = 12.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val trailingIcon = icon === KawaIcons.ArrowRight || icon === KawaIcons.ChevronsRight
            if (!trailingIcon) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (focused) Color.White else Palette.Secondary,
                    modifier = Modifier.size(18.dp),
                )
            }
            Text(
                text = label,
                color = if (focused) Palette.Text else Palette.Secondary,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = if (trailingIcon) Modifier.weight(1f) else Modifier,
            )
            if (trailingIcon) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (focused) Color.White else Palette.Secondary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}
