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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.philippgitpush.kawa.data.StreamServer
import com.philippgitpush.kawa.data.pickPreferredServer
import com.philippgitpush.kawa.data.t

private val MenuShape = RoundedCornerShape(8.dp)
private val DialogShape = RoundedCornerShape(16.dp)

@Composable
internal fun EpisodeActionMenu(
    title: String,
    watched: Boolean,
    onToggleWatched: () -> Unit,
    onMarkUntil: () -> Unit,
    onPickStream: () -> Unit,
    onDismiss: () -> Unit,
) {
    val focus = remember { FocusRequester() }
    Dialog(
        onDismissRequest = {
            onDismiss()
        },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        ProvideKawaDensity {
            LaunchedEffect(Unit) {
                if (!requestFocusNow(focus, attempts = 24)) {
                    requestFocusRetry(focus, attempts = 6, delayMs = 60)
                }
            }
            ModalBackdrop(
                onDismiss = onDismiss,
                scrimColor = Palette.Deep.copy(alpha = 0.72f),
                modifier = Modifier.onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown &&
                        (event.key == Key.Back || event.key == Key.Escape)
                    ) {
                        onDismiss()
                        true
                    } else false
                },
            ) { panelModifier ->
                Column(
                    modifier = panelModifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 44.dp, bottom = 36.dp)
                        .width(430.dp)
                        .clip(DialogShape)
                        .background(Palette.Deep.copy(alpha = 0.97f))
                        .border(1.dp, Palette.HairlineStrong, DialogShape)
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
                    EpisodeMenuRow(
                        label = if (watched) t("detail.mark_as_unwatched") else t("detail.mark_as_watched"),
                        icon = KawaIcons.Check,
                        focusRequester = focus,
                        onClick = onToggleWatched,
                    )
                    EpisodeMenuRow(
                        label = t("detail.mark_all_up_to_here_as_watched"),
                        icon = KawaIcons.Checks,
                        onClick = onMarkUntil,
                    )
                    EpisodeMenuRow(
                        label = t("detail.choose_stream"),
                        icon = KawaIcons.Server,
                        onClick = onPickStream,
                    )
                }
            }
        }
    }
}

@Composable
private fun EpisodeMenuRow(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    focusRequester: FocusRequester? = null,
) {
    TvClickable(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        focusRequester = focusRequester,
    ) { focused ->
        val shape = MenuShape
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
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (focused) Color.White else Palette.Secondary,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = label,
                color = if (focused) Palette.Text else Palette.Secondary,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun PlaySheet(
    title: String,
    loading: Boolean,
    error: String?,
    servers: List<StreamServer>,
    selectedLang: LangOption?,
    onSelectLang: (LangOption) -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    onPick: (StreamServer) -> Unit,
    focusRequester: FocusRequester,
) {
    val choices = remember(servers) { playbackChoices(servers) }
    val preferred = remember(choices) { choices.takeIf { it.isNotEmpty() }?.let { pickPreferredServer(it) } }
    val language = selectedLang ?: preferred?.let { LangOption(it.languageKind, it.languageLabel) }
    val providers = remember(choices, language) {
        choices.filter { LangOption(it.languageKind, it.languageLabel) == language }
    }
    val preferredProvider = remember(providers) {
        providers.takeIf { it.isNotEmpty() }?.let { pickPreferredServer(it) }
    }
    if (!loading && error == null && choices.size == 1) {
        LaunchedEffect(choices) { onPick(choices.single()) }
        return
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
                scrimColor = Palette.Deep.copy(alpha = 0.82f),
                modifier = Modifier.onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown &&
                        (event.key == Key.Back || event.key == Key.Escape)
                    ) {
                        onDismiss()
                        true
                    } else false
                },
                contentAlignment = Alignment.Center,
            ) { panelModifier ->
                val entries = buildList {
                    when {
                        loading -> Unit
                        error != null -> {
                            add(MenuEntry("retry", t("common.try_again"), onClick = onRetry))
                            add(MenuEntry("cancel", t("common.cancel"), onClick = onDismiss))
                        }

                        else -> {
                            val languages = choices.map { LangOption(it.languageKind, it.languageLabel) }.distinct()
                            if (languages.size > 1) {
                                add(MenuEntry("languages", t("detail.language_version"), header = true))
                                languages.forEachIndexed { index, option ->
                                    add(
                                        MenuEntry(
                                            "lang_$index", option.label, selected = option == language,
                                            onClick = { onSelectLang(option) })
                                    )
                                }
                            }
                            add(MenuEntry("providers", t("common.provider"), header = true))
                            providers.forEachIndexed { index, server ->
                                add(
                                    MenuEntry(
                                        "host_$index", server.displayLabel, selected = server == preferredProvider,
                                        onClick = { onPick(server) })
                                )
                            }
                        }
                    }
                }
                PlayerMenuPanel(
                    title = title,
                    visibleEntries = entries,
                    focusRequester = focusRequester,
                    modifier = panelModifier.padding(12.dp),
                    description = if (loading) t("stream.searching") else error,
                    fadeEdges = true,
                    initialFocusId = entries.firstOrNull { it.selected && it.id.startsWith("host_") }?.id,
                ) {
                    if (loading) CircularProgressIndicator(
                        color = Palette.AccentHigh, strokeWidth = 2.dp,
                        modifier = Modifier.padding(12.dp).size(20.dp),
                    )
                }
            }
        }
    }
}

internal fun playbackChoices(servers: List<StreamServer>): List<StreamServer> = servers.distinctBy {
    Triple(
        LangOption(it.languageKind, it.languageLabel),
        it.provider.trim().lowercase(),
        it.quality.orEmpty().trim().lowercase()
    )
}
