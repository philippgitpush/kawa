package com.philippgitpush.kawa.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.philippgitpush.kawa.data.MediaKind
import com.philippgitpush.kawa.data.MediaSummary
import com.philippgitpush.kawa.data.ProgressEntry
import com.philippgitpush.kawa.data.Sources
import com.philippgitpush.kawa.data.Store
import com.philippgitpush.kawa.data.t
import kotlinx.coroutines.launch

private val FavoriteItemKey: (Int, MediaSummary) -> Any = { _, item -> favoriteKey(item) }
private val FavoriteItemContentType: (Int, MediaSummary) -> Any? = { _, _ -> "favorite" }

class FavoritesMemory {
    val gridState = LazyGridState()
    val controller = GridFocusController(gridState, columns = MinGridColumns)
    var focusKey: String? = null
}

private fun favoriteKey(item: MediaSummary): String = item.sourceId + "|" + item.id

@Composable
fun FavoritesScreen(
    dockPadding: Dp = 0.dp,
    onOpenDetail: (MediaSummary) -> Unit,
    onOpenSourcesSettings: () -> Unit,
) {
    val sourceRevision = Sources.revision
    val enabledSources = remember(sourceRevision) { Sources.enabled }
    if (enabledSources.isEmpty()) {
        NoSourcesState(onOpenSourcesSettings = onOpenSourcesSettings)
        return
    }
    val profileId = Store.activeProfileId
    val memory = remember(profileId) {
        UiCache.favoritesMemories.getOrPut(profileId) { FavoritesMemory() }
    }
    val controller = memory.controller
    val allFavorites = Store.favorites()
    val favorites = remember(allFavorites, enabledSources) {
        allFavorites.filter { item -> enabledSources.any { it.id == item.sourceId } }
    }
    val scope = rememberCoroutineScope()
    val portrait = usePortraitScreenLayout()
    val navFocus = LocalFocusActiveNavTab.current
    val contentReturn = LocalContentFocusReturn.current
    val emptyAnchorFocus = remember { FocusRequester() }
    var actionItem by remember { mutableStateOf<MediaSummary?>(null) }
    var actionItemEntry by remember { mutableStateOf<ProgressEntry?>(null) }
    val gridFocusMarginPx = with(LocalDensity.current) { 16.dp.roundToPx() }
    controller.focusMarginPx = gridFocusMarginPx
    controller.itemCount = favorites.size
    rememberTouchScrollFocus(controller.state) { index ->
        if (favorites.isNotEmpty()) {
            controller.focusVisible(index.coerceIn(0, favorites.lastIndex))
        }
    }

    val returnFocus: () -> Boolean = {
        if (actionItem != null) {
            false
        } else if (favorites.isEmpty()) {
            scope.launch { requestFocusNow(emptyAnchorFocus, attempts = 24) }
            true
        } else {
            val index = controller.currentIndex.coerceIn(0, favorites.lastIndex)
            controller.onItemFocused(index)
            memory.focusKey = favoriteKey(favorites[index])
            scope.launch { controller.focusIndex(index) }
            true
        }
    }
    SideEffect {
        contentReturn?.onReturnFocus = returnFocus
    }

    LaunchedEffect(favorites, actionItem) {
        if (actionItem != null) return@LaunchedEffect
        if (favorites.isEmpty()) {
            requestFocusNow(emptyAnchorFocus, attempts = 24)
            return@LaunchedEffect
        }
        val remembered = memory.focusKey?.let { key -> favorites.indexOfFirst { favoriteKey(it) == key } } ?: -1
        val index = if (remembered >= 0) remembered else controller.currentIndex.coerceIn(0, favorites.lastIndex)
        controller.onItemFocused(index)
        if (controller.focusIndex(index)) {
            memory.focusKey = favoriteKey(favorites[index])
        }
    }


    fun closeMenu() {
        actionItem = null
        actionItemEntry = null
        scope.launch {
            withFrameNanos { }
            val count = controller.itemCount
            if (count <= 0) {
                requestFocusNow(emptyAnchorFocus, attempts = 24)
            } else {
                val index = controller.currentIndex.coerceIn(0, count - 1)
                controller.onItemFocused(index)
                controller.focusIndex(index)
            }
        }
    }

    KawaBackground {
        Column(Modifier.fillMaxSize().padding(horizontal = if (portrait) 16.dp else 40.dp)) {
            Spacer(Modifier.height(if (portrait) 12.dp else 22.dp))
            Text(
                text = t("nav.favorites"),
                color = Palette.Text,
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
            )
            Spacer(Modifier.height(if (portrait) 12.dp else 16.dp))
            if (favorites.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .focusRequester(emptyAnchorFocus)
                        .focusable()
                        .directionKeyHandler { key ->
                            when (key) {
                                Key.DirectionLeft -> {
                                    navFocus()
                                    true
                                }

                                Key.DirectionUp, Key.DirectionDown, Key.DirectionRight -> true
                                else -> false
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        modifier = Modifier.widthIn(max = 640.dp).padding(horizontal = if (portrait) 8.dp else 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(84.dp)
                                .clip(CircleShape)
                                .background(Palette.Raised)
                                .border(1.dp, Palette.HairlineStrong, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = KawaIcons.Heart,
                                contentDescription = null,
                                tint = Palette.AccentHigh,
                                modifier = Modifier.size(36.dp),
                            )
                        }
                        Spacer(Modifier.height(22.dp))
                        Text(
                            text = t("favorites.empty"),
                            color = Palette.Text,
                            style = MaterialTheme.typography.headlineMedium,
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = t("favorites.empty_hint"),
                            color = Palette.Secondary,
                            style = MaterialTheme.typography.bodyLarge,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            } else {
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    val spacing = if (portrait) 12.dp else 16.dp
                    val columns = if (portrait) {
                        responsiveGridColumns(maxWidth, spacing, minColumns = 2)
                    } else {
                        responsiveGridColumns(maxWidth, spacing)
                    }
                    controller.columns = columns
                    val itemKeyModifier = remember(controller, scope, navFocus, columns) {
                        Modifier.directionKeyHandlerWithRepeat { key, repeat ->
                            val count = controller.itemCount
                            if (count <= 0) return@directionKeyHandlerWithRepeat true
                            val base = controller.currentIndex.coerceIn(0, count - 1)
                            when (key) {
                                Key.DirectionLeft -> {
                                    if (base % columns == 0) {
                                        if (controller.focusedIndex == base && repeat == 0) {
                                            controller.cancelNavigation()
                                            navFocus()
                                        }
                                    } else {
                                        controller.focus(base - 1, scope)
                                    }
                                    true
                                }

                                Key.DirectionRight -> {
                                    if (base % columns != columns - 1 && base + 1 < count) {
                                        controller.focus(base + 1, scope)
                                    }
                                    true
                                }

                                Key.DirectionUp -> {
                                    if (base >= columns) controller.focus(base - columns, scope)
                                    true
                                }

                                Key.DirectionDown -> {
                                    if (base + columns < count) {
                                        controller.focus(base + columns, scope)
                                    }
                                    true
                                }

                                else -> false
                            }
                        }
                    }
                    val cardWidth = (maxWidth - spacing * (columns - 1)) / columns
                    val cardHeight = cardWidth * 1.5f
                    val hPad = cardWidth * 0.025f + 2.dp
                    val vPad = cardHeight * 0.025f + 2.dp
                    CompositionLocalProvider(LocalManagedFocusScroll provides true) {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(columns),
                            state = controller.state,
                            modifier = Modifier
                                .fillMaxSize()
                                .layout { measurable, constraints ->
                                    val extra = hPad.roundToPx()
                                    val width = constraints.maxWidth + extra * 2
                                    val placeable = measurable.measure(
                                        constraints.copy(minWidth = width, maxWidth = width)
                                    )
                                    layout(constraints.maxWidth, placeable.height) {
                                        placeable.place(-extra, 0)
                                    }
                                }
                                .then(rememberSoftEdgeFade(controller.state, top = 12.dp, bottom = 32.dp)),
                            horizontalArrangement = Arrangement.spacedBy(spacing),
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                            contentPadding = PaddingValues(
                                start = hPad,
                                end = hPad,
                                top = vPad,
                                bottom = vPad + 24.dp + dockPadding,
                            ),
                        ) {
                            itemsIndexed(
                                favorites,
                                key = FavoriteItemKey,
                                contentType = FavoriteItemContentType,
                            ) { index, item ->
                                val key = remember(item) { favoriteKey(item) }
                                val itemClick = remember(item) {
                                    { onOpenDetail(item) }
                                }
                                val itemLongClick = remember(item) {
                                    {
                                        actionItem = item
                                        actionItemEntry = Store.continueEntryFor(item.sourceId, item.id)
                                    }
                                }
                                val itemFocus = remember(index, key, controller, memory) {
                                    { focused: Boolean ->
                                        if (focused) {
                                            controller.onItemFocused(index)
                                            memory.focusKey = key
                                        }
                                    }
                                }
                                Box(itemKeyModifier) {
                                    Column(Modifier.width(cardWidth)) {
                                        PosterCard(
                                            item = item,
                                            onClick = itemClick,
                                            modifier = Modifier,
                                            focusRequester = controller.requester(index),
                                            onFocus = itemFocus,
                                            onLongClick = itemLongClick,
                                            width = cardWidth,
                                            height = cardHeight,
                                            showSourceBadge = true,
                                            showFavoriteBadge = false,
                                        )
                                        Spacer(Modifier.height(10.dp))
                                        Text(
                                            text = item.title,
                                            color = Palette.Secondary,
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 2.dp),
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

    val menuItem = actionItem
    if (menuItem != null) {
        val menuFavorite = Store.isFavorite(menuItem.sourceId, menuItem.id)
        MediaActionMenu(
            title = menuItem.title,
            isMovie = menuItem.kind == MediaKind.MOVIE,
            canRemoveFromContinue = actionItemEntry != null,
            isFavorite = menuFavorite,
            onOpenOverview = {
                actionItem = null
                actionItemEntry = null
                onOpenDetail(menuItem)
            },
            onToggleFavorite = {
                toggleFavoriteWithToast(menuItem, menuFavorite)
                closeMenu()
            },
            onRemoveFromContinue = {
                actionItemEntry?.let { Store.removeFromContinueWatching(it) }
                closeMenu()
            },
            onDismiss = {
                closeMenu()
            },
        )
    }
}
