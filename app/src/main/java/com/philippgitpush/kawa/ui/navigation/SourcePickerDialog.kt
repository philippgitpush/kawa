package com.philippgitpush.kawa.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.philippgitpush.kawa.data.Sources
import com.philippgitpush.kawa.data.t

private val NavItemShape = RoundedCornerShape(12.dp)

@Composable
internal fun SourcePickerDialog(
    activeSourceId: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val sourceRevision = Sources.revision
    val allSources = remember(sourceRevision) { Sources.enabled }
    val activeIndex = allSources.indexOfFirst { it.id == activeSourceId }.coerceAtLeast(0)
    val activeFocus = remember { FocusRequester() }
    Dialog(
        onDismissRequest = {
            onDismiss()
        },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        ProvideKawaDensity {
            val colors = KawaTheme.colors
            ModalBackdrop(
                onDismiss = onDismiss,
                scrimColor = colors.window.copy(alpha = 0.72f),
            ) { panelModifier ->
                Column(
                    modifier = panelModifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 16.dp, vertical = 34.dp)
                        .widthIn(max = 420.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(colors.window.copy(alpha = 0.97f))
                        .border(1.dp, colors.outlineStrong, RoundedCornerShape(16.dp))
                        .padding(14.dp),
                ) {
                    Text(
                        text = t("nav.source"),
                        color = colors.textMuted,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                    val listState = rememberLazyListState(initialFirstVisibleItemIndex = activeIndex)
                    val activeId = allSources.getOrNull(activeIndex)?.id
                    LaunchedEffect(activeId) {
                        if (activeId != null) requestFocusNow(activeFocus, attempts = 20)
                    }
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.weight(1f, fill = false)
                            .then(rememberSoftEdgeFade(listState, top = 20.dp, bottom = 20.dp)),
                    ) {
                        items(allSources, key = { it.id }) { source ->
                            TvClickable(
                                onClick = { onSelect(source.id) },
                                modifier = Modifier.fillMaxWidth(),
                                focusRequester = if (source.id == activeId) activeFocus else null,
                            ) { focused ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(NavItemShape)
                                        .background(if (focused) colors.surfaceFocused else Color.Transparent)
                                        .then(
                                            if (focused) Modifier.border(
                                                2.dp,
                                                colors.focusRing,
                                                NavItemShape
                                            ) else Modifier
                                        )
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    SourceAvatar(sourceId = source.id, label = source.displayName, size = 34.dp)
                                    Spacer(Modifier.width(14.dp))
                                    Text(
                                        text = source.displayName,
                                        color = if (focused) colors.text else colors.textSecondary,
                                        style = MaterialTheme.typography.titleMedium,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
