package com.philippgitpush.kawa.ui

import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.philippgitpush.kawa.data.HomeRow
import com.philippgitpush.kawa.data.MediaSummary
import com.philippgitpush.kawa.data.ProgressEntry
import com.philippgitpush.kawa.data.t

private val RowContentPadding = PaddingValues(horizontal = 40.dp, vertical = 4.dp)
private val RowArrangement = Arrangement.spacedBy(16.dp)
private val PortraitRowContentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)
private val PortraitRowArrangement = Arrangement.spacedBy(12.dp)

private val ContinueItemKey: (Int, ProgressEntry) -> Any = { _, entry -> entry.key }
private val ContinueItemContentType: (Int, ProgressEntry) -> Any? = { _, _ -> "continue" }
private fun posterItemKey(item: MediaSummary): String = item.sourceId + "|" + item.id
private val PosterItemKey: (Int, MediaSummary) -> Any = { _, item -> posterItemKey(item) }
private val PosterItemContentType: (Int, MediaSummary) -> Any? = { _, _ -> "poster" }

internal fun ProgressEntry.toSummary() = MediaSummary(
    sourceId = sourceId,
    kind = kind,
    id = mediaId,
    title = title,
    poster = poster,
    banner = banner,
)

@Composable
internal fun ContinueRow(
    sourceId: String,
    entries: List<ProgressEntry>,
    portrait: Boolean,
    onClick: (ProgressEntry) -> Unit,
    onLongClick: (ProgressEntry) -> Unit,
    controllers: MutableMap<String, RowFocusController>,
    onNavigateVertical: (delta: Int) -> Unit,
    onItemFocus: (Int, String) -> Unit,
) {
    val memoryKey = remember(sourceId) { "$sourceId|continue" }
    val rowState = remember(memoryKey) {
        NavigationMemory.homeRowStates.getOrPut(memoryKey) { LazyListState() }
    }
    val focusMarginPx = with(LocalDensity.current) { 16.dp.roundToPx() }
    val controller = remember(memoryKey, controllers, focusMarginPx) {
        controllers.getOrPut("continue") {
            val storedKey = continueFocusKeys[memoryKey]
            val storedIndex = NavigationMemory.homeRowFocus[memoryKey] ?: 0
            val byKey = storedKey?.let { key -> entries.indexOfFirst { it.key == key } } ?: -1
            val initial = (if (byKey >= 0) byKey else storedIndex)
                .coerceIn(0, (entries.size - 1).coerceAtLeast(0))
            RowFocusController(rowState, initialIndex = initial, focusMarginPx = focusMarginPx)
        }
    }
    controller.itemCount = entries.size
    rememberTouchScrollFocus(rowState) { index ->
        if (entries.isNotEmpty()) {
            controller.focusVisible(index.coerceIn(0, entries.lastIndex))
        }
    }
    val focusedKey = remember(memoryKey) { FocusedKey(continueFocusKeys[memoryKey]) }
    val scope = rememberCoroutineScope()
    val navFocus = LocalFocusActiveNavTab.current
    val currentNavFocus = rememberUpdatedState(navFocus)
    val currentOnClick = rememberUpdatedState(onClick)
    val currentOnLongClick = rememberUpdatedState(onLongClick)
    val currentOnItemFocus = rememberUpdatedState(onItemFocus)
    val currentOnNavigateVertical = rememberUpdatedState(onNavigateVertical)
    LaunchedEffect(entries, memoryKey) {
        val key = focusedKey.key
        if (key != null) {
            val newIndex = entries.indexOfFirst { it.key == key }
            if (newIndex >= 0) {
                if (controller.currentIndex != newIndex) controller.onItemFocused(newIndex)
                NavigationMemory.homeRowFocus[memoryKey] = newIndex
                val remembered = NavigationMemory.homeFocus[sourceId]
                if (remembered?.rowKey == "continue") {
                    NavigationMemory.homeFocus[sourceId] = remembered.copy(itemIndex = newIndex)
                }
            }
        } else if (entries.isNotEmpty() && controller.currentIndex > entries.lastIndex) {
            controller.onItemFocused(entries.lastIndex)
        }
    }
    val keyModifier = remember(controller, scope, currentNavFocus, currentOnNavigateVertical) {
        Modifier.directionKeyHandlerWithRepeat { key, repeat ->
            when (key) {
                Key.DirectionLeft -> {
                    val idx = controller.currentIndex.coerceIn(0, (controller.itemCount - 1).coerceAtLeast(0))
                    if (idx > 0) {
                        controller.focus(idx - 1, scope)
                    } else if (controller.focusedIndex == idx && repeat == 0) {
                        currentNavFocus.value()
                    }
                    true
                }

                Key.DirectionRight -> {
                    val idx = controller.currentIndex.coerceIn(0, (controller.itemCount - 1).coerceAtLeast(0))
                    if (idx < controller.itemCount - 1) controller.focus(idx + 1, scope)
                    true
                }

                Key.DirectionUp -> {
                    currentOnNavigateVertical.value(-1)
                    true
                }

                Key.DirectionDown -> {
                    currentOnNavigateVertical.value(1)
                    true
                }

                else -> false
            }
        }
    }
    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Text(
            text = t("home.continue_watching"),
            color = Palette.Text,
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(
                horizontal = if (portrait) 16.dp else 40.dp,
                vertical = if (portrait) 8.dp else 10.dp,
            ),
        )
        LazyRow(
            state = rowState,
            modifier = keyModifier,
            contentPadding = if (portrait) PortraitRowContentPadding else RowContentPadding,
            horizontalArrangement = if (portrait) PortraitRowArrangement else RowArrangement,
        ) {
            itemsIndexed(
                entries,
                key = ContinueItemKey,
                contentType = ContinueItemContentType,
            ) { index, entry ->
                val entryKey = entry.key
                val itemClick = remember(entry, currentOnClick) { { currentOnClick.value.invoke(entry) } }
                val itemLongClick =
                    remember(entry, currentOnLongClick) { { currentOnLongClick.value.invoke(entry) } }
                val itemFocus = remember(entryKey, index, controller, currentOnItemFocus) {
                    {
                        focusedKey.key = entryKey
                        controller.onItemFocused(index)
                        currentOnItemFocus.value.invoke(index, entryKey)
                    }
                }
                ContinueCard(
                    entry = entry,
                    width = if (portrait) 240.dp else 288.dp,
                    height = if (portrait) 135.dp else 162.dp,
                    onClick = itemClick,
                    onFocus = itemFocus,
                    onLongClick = itemLongClick,
                    focusRequester = controller.requester(index),
                )
            }
        }
    }
}

@Composable
internal fun FeedRow(
    sourceId: String,
    row: HomeRow,
    portrait: Boolean,
    onClick: (MediaSummary) -> Unit,
    onLongClick: (MediaSummary) -> Unit,
    controllers: MutableMap<String, RowFocusController>,
    onNavigateVertical: (delta: Int) -> Unit,
    onItemFocus: (Int) -> Unit,
) {
    val memoryKey = remember(sourceId, row.title) { "$sourceId|${row.title}" }
    val rowState = remember(memoryKey) {
        NavigationMemory.homeRowStates.getOrPut(memoryKey) { LazyListState() }
    }
    val focusMarginPx = with(LocalDensity.current) { 16.dp.roundToPx() }
    val controller = remember(memoryKey, controllers, focusMarginPx) {
        controllers.getOrPut(row.title) {
            RowFocusController(
                rowState,
                initialIndex = NavigationMemory.homeRowFocus[memoryKey] ?: 0,
                focusMarginPx = focusMarginPx,
            )
        }
    }
    controller.itemCount = row.items.size
    rememberTouchScrollFocus(rowState) { index ->
        if (row.items.isNotEmpty()) {
            controller.focusVisible(index.coerceIn(0, row.items.lastIndex))
        }
    }
    val focusedKey = remember(memoryKey) { FocusedKey() }
    val marqueeKey = remember(memoryKey) { mutableStateOf<Any?>(null) }
    val scope = rememberCoroutineScope()
    val navFocus = LocalFocusActiveNavTab.current
    val currentNavFocus = rememberUpdatedState(navFocus)
    val currentOnClick = rememberUpdatedState(onClick)
    val currentOnLongClick = rememberUpdatedState(onLongClick)
    val currentOnItemFocus = rememberUpdatedState(onItemFocus)
    val currentOnNavigateVertical = rememberUpdatedState(onNavigateVertical)
    LaunchedEffect(row.items, memoryKey) {
        val key = focusedKey.key
        if (key != null) {
            val newIndex = row.items.indexOfFirst { posterItemKey(it) == key }
            if (newIndex >= 0) {
                if (controller.currentIndex != newIndex) controller.onItemFocused(newIndex)
                NavigationMemory.homeRowFocus[memoryKey] = newIndex
                val remembered = NavigationMemory.homeFocus[sourceId]
                if (remembered?.rowKey == row.title) {
                    NavigationMemory.homeFocus[sourceId] = remembered.copy(itemIndex = newIndex)
                }
            }
        } else if (row.items.isNotEmpty() && controller.currentIndex > row.items.lastIndex) {
            controller.onItemFocused(row.items.lastIndex)
        }
    }
    val keyModifier = remember(controller, scope, currentNavFocus, currentOnNavigateVertical) {
        Modifier.directionKeyHandlerWithRepeat { key, repeat ->
            when (key) {
                Key.DirectionLeft -> {
                    val idx = controller.currentIndex.coerceIn(0, (controller.itemCount - 1).coerceAtLeast(0))
                    if (idx > 0) {
                        controller.focus(idx - 1, scope)
                    } else if (controller.focusedIndex == idx && repeat == 0) {
                        currentNavFocus.value()
                    }
                    true
                }

                Key.DirectionRight -> {
                    val idx = controller.currentIndex.coerceIn(0, (controller.itemCount - 1).coerceAtLeast(0))
                    if (idx < controller.itemCount - 1) controller.focus(idx + 1, scope)
                    true
                }

                Key.DirectionUp -> {
                    currentOnNavigateVertical.value(-1)
                    true
                }

                Key.DirectionDown -> {
                    currentOnNavigateVertical.value(1)
                    true
                }

                else -> false
            }
        }
    }
    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Text(
            text = row.title,
            color = Palette.Text,
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(
                horizontal = if (portrait) 16.dp else 40.dp,
                vertical = if (portrait) 8.dp else 10.dp,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        LazyRow(
            state = rowState,
            modifier = keyModifier,
            contentPadding = if (portrait) PortraitRowContentPadding else RowContentPadding,
            horizontalArrangement = if (portrait) PortraitRowArrangement else RowArrangement,
        ) {
            itemsIndexed(
                row.items,
                key = PosterItemKey,
                contentType = PosterItemContentType,
            ) { index, item ->
                val itemKey = posterItemKey(item)
                val itemClick = remember(item, currentOnClick) { { currentOnClick.value.invoke(item) } }
                val itemLongClick = remember(item, currentOnLongClick) { { currentOnLongClick.value.invoke(item) } }
                val itemFocus = remember(itemKey, index, controller, currentOnItemFocus, marqueeKey) {
                    { isFocused: Boolean ->
                        if (isFocused) {
                            focusedKey.key = itemKey
                            marqueeKey.value = itemKey
                            controller.onItemFocused(index)
                            currentOnItemFocus.value.invoke(index)
                        } else if (marqueeKey.value == itemKey) {
                            marqueeKey.value = null
                        }
                    }
                }
                val cardWidth = if (portrait) 128.dp else 148.dp
                Column(Modifier.width(cardWidth)) {
                    PosterCard(
                        item = item,
                        width = cardWidth,
                        height = cardWidth * 1.5f,
                        onClick = itemClick,
                        onFocus = itemFocus,
                        onLongClick = itemLongClick,
                        focusRequester = controller.requester(index),
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = item.title,
                        color = Palette.Secondary,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .padding(horizontal = 2.dp)
                            .then(
                                if (isHandheld() || marqueeKey.value == itemKey) {
                                    Modifier.basicMarquee(
                                        iterations = Int.MAX_VALUE,
                                        repeatDelayMillis = 1400,
                                        initialDelayMillis = 600,
                                        velocity = 32.dp,
                                    )
                                } else {
                                    Modifier
                                }
                            ),
                    )
                }
            }
        }
    }
}
