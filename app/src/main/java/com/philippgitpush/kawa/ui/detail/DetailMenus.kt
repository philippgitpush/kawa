package com.philippgitpush.kawa.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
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
    val languages = remember(servers) {
        servers.map { LangOption(it.languageKind, it.languageLabel) }.distinct()
    }
    val langServers = remember(servers, selectedLang) {
        servers.filter { selectedLang == null || it.languageLabel == selectedLang.label }
    }
    val serverRows = remember(langServers) {
        val occurrences = mutableMapOf<StreamServer, Int>()
        langServers.map { server ->
            // Equal entries still need separate lazy slots and focus targets.
            val occurrence = occurrences[server] ?: 0
            occurrences[server] = occurrence + 1
            val key = org.json.JSONArray()
                .put(server.provider).put(server.language).put(server.languageKind.name)
                .put(server.languageLabel).put(server.playUrl).put(server.refererPath)
                .put(server.quality ?: org.json.JSONObject.NULL).put(occurrence).toString()
            key to server
        }
    }
    val preferredKey = serverRows.firstOrNull()?.first
    val serverListState = rememberLazyListState()
    val retryFocus = remember { FocusRequester() }
    val serverRequesters = remember(servers) { HashMap<String, FocusRequester>() }
    fun serverRequester(key: String): FocusRequester =
        serverRequesters.getOrPut(key) { FocusRequester() }

    // Only take focus once per load/result; changing the language must never steal focus from a chip.
    var resultFocusDone by remember { mutableStateOf(false) }
    LaunchedEffect(loading) {
        if (loading) resultFocusDone = false
    }
    LaunchedEffect(loading, error, servers) {
        if (loading || resultFocusDone) return@LaunchedEffect
        if (error != null) {
            val ok = requestFocusNow(retryFocus, attempts = 20) ||
                    requestFocusRetry(retryFocus, attempts = 4, delayMs = 60)
            if (ok) resultFocusDone = true
        } else if (servers.isNotEmpty()) {
            val target = preferredKey?.let { serverRequester(it) } ?: focusRequester
            val ok = requestFocusNow(target, attempts = 20) ||
                    requestFocusRetry(target, attempts = 4, delayMs = 60)
            if (ok) resultFocusDone = true
        }
    }
    LaunchedEffect(selectedLang) {
        // Keep the provider strip at its start when switching languages.
        runCatching { serverListState.scrollToItem(0) }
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
                Column(
                    panelModifier
                        .width(720.dp)
                        .clip(DialogShape)
                        .background(Palette.Card)
                        .border(1.dp, Palette.HairlineStrong, DialogShape)
                        .padding(28.dp),
                ) {
                    Text(
                        text = title,
                        color = Palette.Text,
                        style = MaterialTheme.typography.headlineSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(20.dp))
                    when {
                        loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                color = Palette.AccentHigh,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(
                                text = t("stream.searching"),
                                color = Palette.Secondary,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }

                        error != null -> Column {
                            Text(
                                text = error,
                                color = Palette.Negative,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Spacer(Modifier.height(16.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                PrimaryButton(
                                    text = t("common.try_again"),
                                    onClick = onRetry,
                                    focusRequester = retryFocus,
                                )
                                SecondaryButton(t("common.cancel"), onClick = onDismiss)
                            }
                        }

                        else -> {
                            if (languages.size > 1) {
                                Text(
                                    text = t("detail.language_version"),
                                    color = Palette.Muted,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                Spacer(Modifier.height(8.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    languages.forEach { lang ->
                                        ChoiceChip(
                                            text = lang.label,
                                            selected = lang == selectedLang,
                                            onClick = { onSelectLang(lang) },
                                        )
                                    }
                                }
                                Spacer(Modifier.height(18.dp))
                            }
                            Text(
                                text = t("common.provider"),
                                color = Palette.Muted,
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Spacer(Modifier.height(8.dp))
                            LazyRow(
                                state = serverListState,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                items(
                                    serverRows,
                                    key = { it.first },
                                    contentType = { "server" },
                                ) { (serverKey, server) ->
                                    ChoiceChip(
                                        text = server.displayLabel,
                                        selected = preferredKey == serverKey,
                                        onClick = { onPick(server) },
                                        focusRequester = serverRequester(serverKey),
                                    )
                                }
                            }
                            Spacer(Modifier.height(14.dp))
                            Text(
                                text = t("detail.language_provider_and_subtitles_can_also_be_changed_in_the_playe"),
                                color = Palette.Muted,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
            }
        }
    }
}
