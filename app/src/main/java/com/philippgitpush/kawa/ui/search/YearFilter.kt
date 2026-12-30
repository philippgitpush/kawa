package com.philippgitpush.kawa.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed as lazyItemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.philippgitpush.kawa.data.t
import kotlinx.coroutines.launch

private const val YEAR_PICKER_MIN_YEAR = 1950

private val YearDialogShape = RoundedCornerShape(16.dp)
private val YearMenuShape = RoundedCornerShape(8.dp)

@Composable
internal fun YearFilterButton(
    year: Int?,
    onClick: () -> Unit,
    focusRequester: FocusRequester?,
    onFocusChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    matchField: Boolean = false,
    compact: Boolean = false,
) {
    val fieldHeight = if (matchField) {
        val lineHeight = with(LocalDensity.current) {
            MaterialTheme.typography.titleLarge.lineHeight.toDp()
        }
        lineHeight + FieldVerticalPadding * 2
    } else {
        46.dp
    }
    SecondaryButton(
        text = if (year == null) t("search.year_all") else t("search.year_value", year),
        onClick = onClick,
        icon = KawaIcons.Selector,
        modifier = modifier,
        focusRequester = focusRequester,
        onFocusChanged = onFocusChanged,
        height = fieldHeight,
        shape = if (matchField) FieldShape else RoundedCornerShape(8.dp),
        contentPaddingHorizontal = if (compact) 10.dp else if (matchField) 18.dp else 22.dp,
    )
}

@Composable
internal fun YearPickerDialog(
    selectedYear: Int?,
    onSelect: (Int?) -> Unit,
    onDismiss: () -> Unit,
) {
    val maxYear = remember {
        java.util.Calendar.getInstance().get(java.util.Calendar.YEAR) + 1
    }
    val years: List<Int?> = remember(maxYear) {
        listOf<Int?>(null) + (maxYear downTo YEAR_PICKER_MIN_YEAR).toList()
    }
    val selectedIndex = remember(selectedYear, years) {
        years.indexOf(selectedYear).takeIf { it >= 0 } ?: 0
    }
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = (selectedIndex - 3).coerceAtLeast(0)
    )
    val itemFocus = remember(years) { List(years.size) { FocusRequester() } }
    var currentFocusIndex by remember { mutableIntStateOf(selectedIndex) }
    val scope = rememberCoroutineScope()
    val keyModifier = remember(scope, listState, itemFocus, years) {
        fun focusYear(target: Int) {
            val clamped = target.coerceIn(0, years.lastIndex)
            currentFocusIndex = clamped
            scope.launch {
                val visible = listState.layoutInfo.visibleItemsInfo.any { it.index == clamped }
                if (!visible) {
                    try {
                        listState.scrollToItem(clamped)
                    } catch (_: Throwable) {
                    }
                    withFrameNanos { }
                }
                repeat(12) {
                    val ok = try {
                        itemFocus[clamped].requestFocus()
                    } catch (_: Throwable) {
                        false
                    }
                    if (ok) return@launch
                    withFrameNanos { }
                }
            }
        }
        Modifier.directionKeyHandler { key ->
            when (key) {
                Key.DirectionDown -> {
                    focusYear(currentFocusIndex + 1)
                    true
                }

                Key.DirectionUp -> {
                    focusYear(currentFocusIndex - 1)
                    true
                }

                Key.DirectionLeft, Key.DirectionRight -> true
                else -> false
            }
        }
    }
    LaunchedEffect(Unit) {
        val requester = itemFocus[selectedIndex]
        if (!requestFocusRetry(requester, attempts = 12, delayMs = 60)) {
            requestFocusNow(requester, attempts = 16)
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
                        .clip(YearDialogShape)
                        .background(Palette.Deep.copy(alpha = 0.97f))
                        .border(1.dp, Palette.HairlineStrong, YearDialogShape)
                        .padding(14.dp),
                ) {
                    Text(
                        text = t("search.release_year"),
                        color = Palette.Muted,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 420.dp)
                            .then(rememberSoftEdgeFade(listState, top = 24.dp, bottom = 28.dp))
                            .then(keyModifier),
                        contentPadding = PaddingValues(bottom = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        lazyItemsIndexed(
                            years,
                            key = { _, value -> value?.toString() ?: "all" },
                            contentType = { _, _ -> "year" },
                        ) { index, value ->
                            val selected = value == selectedYear
                            val label = value?.toString() ?: t("search.all_years")
                            TvClickable(
                                onClick = { onSelect(value) },
                                modifier = Modifier.fillMaxWidth(),
                                focusRequester = itemFocus[index],
                                onFocusChanged = { focused -> if (focused) currentFocusIndex = index },
                            ) { focused ->
                                val shape = YearMenuShape
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(shape)
                                        .background(
                                            if (focused) Palette.RaisedHigh.copy(alpha = 0.9f)
                                            else Color.Transparent
                                        )
                                        .then(
                                            if (focused) Modifier.border(2.dp, Palette.FocusRing, shape)
                                            else Modifier
                                        )
                                        .padding(horizontal = 12.dp, vertical = 13.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Text(
                                        text = label,
                                        color = if (focused || selected) Palette.Text else Palette.Secondary,
                                        style = MaterialTheme.typography.titleMedium,
                                        modifier = Modifier.weight(1f),
                                        maxLines = 1,
                                    )
                                    if (selected) {
                                        Icon(
                                            imageVector = KawaIcons.Check,
                                            contentDescription = t("common.selected"),
                                            tint = if (focused) Color.White else Palette.Accent,
                                            modifier = Modifier.size(18.dp),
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
}
