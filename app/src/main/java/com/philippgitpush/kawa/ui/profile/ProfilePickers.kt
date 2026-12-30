package com.philippgitpush.kawa.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.philippgitpush.kawa.data.t

private val PickerTileShape = RoundedCornerShape(10.dp)

@Composable
internal fun AvatarPickerScreen(
    title: String,
    seeds: List<String>,
    selectedSeed: String,
    colorIndex: Int,
    name: String,
    onPick: (String) -> Unit,
    onBack: () -> Unit,
) {
    val previewSeed = remember { mutableStateOf(selectedSeed) }
    val selectedIndex = seeds.indexOf(selectedSeed)
    val startIndex = if (selectedIndex >= 0) selectedIndex else 0
    val contentReturn = LocalContentFocusReturn.current
    val navFocus = LocalFocusActiveNavTab.current
    val scope = rememberCoroutineScope()

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val narrow = useNarrowProfileLayout(maxWidth)
        val compact = maxWidth < 1400.dp || maxHeight < 620.dp
        val hPad = if (narrow) 16.dp else if (compact) 30.dp else 44.dp
        val gapBetween = if (compact) 26.dp else 40.dp
        val previewCol = if (compact) 280.dp else 440.dp
        val previewSize = if (compact) 208.dp else 240.dp
        val gap = if (compact) 8.dp else 12.dp
        val columns = if (narrow) ((maxWidth.value - 24) / 56).toInt().coerceIn(1, 6) else if (compact) 6 else 8
        val gridState = rememberLazyGridState(
            initialFirstVisibleItemIndex = (startIndex / columns) * columns
        )
        val gridFocus = remember(gridState, columns) { GridFocusController(gridState, columns) }
        gridFocus.itemCount = seeds.size

        LaunchedEffect(gridFocus) {
            if (seeds.isNotEmpty()) gridFocus.focusIndex(startIndex)
        }

        SideEffect {
            contentReturn?.onReturnFocus = {
                if (gridFocus.itemCount <= 0) {
                    false
                } else {
                    gridFocus.focus(gridFocus.currentIndex, scope)
                    true
                }
            }
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = hPad)
                .padding(top = if (compact) 24.dp else 28.dp, bottom = if (compact) 24.dp else 28.dp),
        ) {
            Text(
                text = title,
                color = Palette.Text,
                style = if (compact) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.headlineMedium,
            )
            Spacer(Modifier.height(if (compact) 10.dp else 14.dp))
            val grid: @Composable (Modifier) -> Unit = { modifier ->
                CompositionLocalProvider(LocalManagedFocusScroll provides true) {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(columns),
                        state = gridState,
                        modifier = modifier
                            .then(rememberSoftEdgeFade(gridState, top = 18.dp, bottom = 28.dp)),
                        horizontalArrangement = Arrangement.spacedBy(gap),
                        verticalArrangement = Arrangement.spacedBy(gap),
                        contentPadding = PaddingValues(top = 2.dp, bottom = 8.dp),
                    ) {
                        itemsIndexed(
                            seeds,
                            key = { _, seed -> seed },
                            contentType = { _, _ -> "avatar" },
                        ) { index, option ->
                            Box(
                                Modifier.directionKeyHandlerWithRepeat { key, repeat ->
                                    val lastIndex = seeds.lastIndex
                                    val count = gridFocus.itemCount
                                    val base = gridFocus.currentIndex
                                        .coerceIn(0, (count - 1).coerceAtLeast(0))
                                    when (key) {
                                        Key.DirectionLeft -> {
                                            if (base % columns == 0) {
                                                if (gridFocus.focusedIndex == base && repeat == 0) {
                                                    gridFocus.cancelNavigation()
                                                    navFocus()
                                                }
                                            } else {
                                                gridFocus.focus(base - 1, scope)
                                            }
                                            true
                                        }

                                        Key.DirectionRight -> {
                                            if (base % columns != columns - 1 && base < lastIndex) {
                                                gridFocus.focus(base + 1, scope)
                                            }
                                            true
                                        }

                                        Key.DirectionUp -> {
                                            if (base >= columns) {
                                                gridFocus.focus(base - columns, scope)
                                            }
                                            true
                                        }

                                        Key.DirectionDown -> {
                                            if (base + columns <= lastIndex) {
                                                gridFocus.focus(base + columns, scope)
                                            }
                                            true
                                        }

                                        else -> false
                                    }
                                }
                            ) {
                                AvatarPickerTile(
                                    seed = option,
                                    colorIndex = colorIndex,
                                    previewSeed = previewSeed,
                                    onClick = {
                                        previewSeed.value = option
                                        onPick(option)
                                    },
                                    onFocus = {
                                        previewSeed.value = option
                                        gridFocus.onItemFocused(index)
                                    },
                                    focusRequester = gridFocus.requester(index),
                                    modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                                )
                            }
                        }
                    }
                }
            }
            if (narrow) {
                AvatarPreviewColumn(
                    name = name,
                    colorIndex = colorIndex,
                    seed = previewSeed,
                    width = this@BoxWithConstraints.maxWidth,
                    stacked = true,
                    previewSize = 64.dp,
                    gap = 4.dp,
                )
                Spacer(Modifier.height(8.dp))
                grid(Modifier.fillMaxWidth().weight(1f))
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(gapBetween),
                ) {
                    grid(Modifier.weight(1f).fillMaxHeight())
                    AvatarPreviewColumn(
                        name = name,
                        colorIndex = colorIndex,
                        seed = previewSeed,
                        width = previewCol,
                        previewSize = previewSize,
                        gap = if (compact) 12.dp else 16.dp,
                    )
                }
            }
        }
    }
    BackHandler {
        onBack()
    }
}

@Composable
internal fun BackgroundPickerScreen(
    title: String,
    selectedIndex: Int,
    seed: String,
    name: String,
    onPick: (Int) -> Unit,
    onBack: () -> Unit,
) {
    val paletteSize = ProfileBackdrops.size
    val previewIndex = remember { mutableStateOf(selectedIndex.mod(paletteSize)) }
    val startIndex = if (selectedIndex in 0 until paletteSize) selectedIndex else 0
    val backgroundIndices = remember { ProfileBackdrops.indices.toList() }
    val contentReturn = LocalContentFocusReturn.current
    val navFocus = LocalFocusActiveNavTab.current
    val scope = rememberCoroutineScope()

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val narrow = useNarrowProfileLayout(maxWidth)
        val compact = maxWidth < 1400.dp || maxHeight < 620.dp
        val hPad = if (narrow) 16.dp else if (compact) 30.dp else 44.dp
        val gapBetween = if (compact) 26.dp else 40.dp
        val previewCol = if (compact) 280.dp else 440.dp
        val previewSize = if (compact) 208.dp else 240.dp
        val gap = if (compact) 8.dp else 12.dp
        val columns = if (narrow) ((maxWidth.value - 24) / 56).toInt().coerceIn(1, 6) else if (compact) 6 else 8
        val gridState = rememberLazyGridState(
            initialFirstVisibleItemIndex = (startIndex / columns) * columns
        )
        val gridFocus = remember(gridState, columns) { GridFocusController(gridState, columns) }
        gridFocus.itemCount = backgroundIndices.size

        LaunchedEffect(gridFocus) {
            if (backgroundIndices.isNotEmpty()) gridFocus.focusIndex(startIndex)
        }

        SideEffect {
            contentReturn?.onReturnFocus = {
                if (gridFocus.itemCount <= 0) {
                    false
                } else {
                    gridFocus.focus(gridFocus.currentIndex, scope)
                    true
                }
            }
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = hPad)
                .padding(top = if (compact) 24.dp else 28.dp, bottom = if (compact) 24.dp else 28.dp),
        ) {
            Text(
                text = title,
                color = Palette.Text,
                style = if (compact) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.headlineMedium,
            )
            Spacer(Modifier.height(if (compact) 10.dp else 14.dp))
            val grid: @Composable (Modifier) -> Unit = { modifier ->
                CompositionLocalProvider(LocalManagedFocusScroll provides true) {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(columns),
                        state = gridState,
                        modifier = modifier
                            .then(rememberSoftEdgeFade(gridState, top = 18.dp, bottom = 28.dp)),
                        horizontalArrangement = Arrangement.spacedBy(gap),
                        verticalArrangement = Arrangement.spacedBy(gap),
                        contentPadding = PaddingValues(top = 2.dp, bottom = 8.dp),
                    ) {
                        itemsIndexed(
                            backgroundIndices,
                            key = { _, index -> index },
                            contentType = { _, _ -> "backdrop" },
                        ) { index, colorIndex ->
                            Box(
                                Modifier.directionKeyHandlerWithRepeat { key, repeat ->
                                    val lastIndex = backgroundIndices.lastIndex
                                    val count = gridFocus.itemCount
                                    val base = gridFocus.currentIndex
                                        .coerceIn(0, (count - 1).coerceAtLeast(0))
                                    when (key) {
                                        Key.DirectionLeft -> {
                                            if (base % columns == 0) {
                                                if (gridFocus.focusedIndex == base && repeat == 0) {
                                                    gridFocus.cancelNavigation()
                                                    navFocus()
                                                }
                                            } else {
                                                gridFocus.focus(base - 1, scope)
                                            }
                                            true
                                        }

                                        Key.DirectionRight -> {
                                            if (base % columns != columns - 1 && base < lastIndex) {
                                                gridFocus.focus(base + 1, scope)
                                            }
                                            true
                                        }

                                        Key.DirectionUp -> {
                                            if (base >= columns) {
                                                gridFocus.focus(base - columns, scope)
                                            }
                                            true
                                        }

                                        Key.DirectionDown -> {
                                            if (base + columns <= lastIndex) {
                                                gridFocus.focus(base + columns, scope)
                                            }
                                            true
                                        }

                                        else -> false
                                    }
                                }
                            ) {
                                BackgroundPickerTile(
                                    index = colorIndex,
                                    previewIndex = previewIndex,
                                    onClick = {
                                        previewIndex.value = colorIndex
                                        onPick(colorIndex)
                                    },
                                    onFocus = {
                                        previewIndex.value = colorIndex
                                        gridFocus.onItemFocused(index)
                                    },
                                    focusRequester = gridFocus.requester(index),
                                    modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                                )
                            }
                        }
                    }
                }
            }
            if (narrow) {
                BackgroundPreviewColumn(
                    name = name,
                    seed = seed,
                    previewIndex = previewIndex,
                    width = this@BoxWithConstraints.maxWidth,
                    stacked = true,
                    previewSize = 64.dp,
                    gap = 4.dp,
                )
                Spacer(Modifier.height(8.dp))
                grid(Modifier.fillMaxWidth().weight(1f))
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(gapBetween),
                ) {
                    grid(Modifier.weight(1f).fillMaxHeight())
                    BackgroundPreviewColumn(
                        name = name,
                        seed = seed,
                        previewIndex = previewIndex,
                        width = previewCol,
                        previewSize = previewSize,
                        gap = if (compact) 12.dp else 16.dp,
                    )
                }
            }
        }
    }
    BackHandler {
        onBack()
    }
}

@Composable
private fun AvatarPreviewColumn(
    name: String,
    colorIndex: Int,
    seed: State<String>,
    width: Dp,
    previewSize: Dp,
    gap: Dp,
    stacked: Boolean = false,
) {
    val effectiveSeed = seed.value
    val displayName = remember(name) { name.ifBlank { "?" } }
    Column(
        modifier = if (stacked) Modifier.fillMaxWidth() else Modifier.width(width).fillMaxHeight(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        ProfileAvatar(
            name = displayName,
            colorIndex = colorIndex,
            seed = effectiveSeed,
            size = previewSize,
        )
        Spacer(Modifier.height(gap))
        Text(
            text = t("profile.preview"),
            color = Palette.Muted,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun BackgroundPreviewColumn(
    name: String,
    seed: String,
    previewIndex: State<Int>,
    width: Dp,
    previewSize: Dp,
    gap: Dp,
    stacked: Boolean = false,
) {
    val colorIndex = previewIndex.value
    val displayName = remember(name) { name.ifBlank { "?" } }
    Column(
        modifier = if (stacked) Modifier.fillMaxWidth() else Modifier.width(width).fillMaxHeight(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        ProfileAvatar(
            name = displayName,
            colorIndex = colorIndex,
            seed = seed,
            size = previewSize,
        )
        Spacer(Modifier.height(gap))
        Text(
            text = t("profile.preview"),
            color = Palette.Muted,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

@Composable
private fun AvatarPickerTile(
    seed: String,
    colorIndex: Int,
    previewSeed: State<String>,
    onClick: () -> Unit,
    onFocus: () -> Unit,
    focusRequester: FocusRequester?,
    modifier: Modifier = Modifier,
) {
    TvClickable(
        onClick = onClick,
        modifier = modifier,
        focusRequester = focusRequester,
        onFocusChanged = { if (it) onFocus() },
    ) { focused ->
        val selected by remember(seed, previewSeed) {
            derivedStateOf { previewSeed.value == seed }
        }
        val shape = PickerTileShape
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(shape)
                .background(
                    when {
                        selected -> Palette.Accent.copy(alpha = 0.22f)
                        focused -> Palette.RaisedHigh
                        else -> Palette.Raised.copy(alpha = 0.52f)
                    }
                )
                .border(
                    width = when {
                        focused -> 3.dp
                        selected -> 3.dp
                        else -> 1.dp
                    },
                    color = when {
                        focused -> Palette.FocusRing
                        selected -> Palette.AccentHigh
                        else -> Palette.Hairline
                    },
                    shape = shape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier.fillMaxSize().padding(8.dp),
                contentAlignment = Alignment.Center,
            ) {
                ProfileAvatarCircle(
                    name = "",
                    colorIndex = colorIndex,
                    seed = seed,
                )
            }
        }
    }
}

@Composable
private fun BackgroundPickerTile(
    index: Int,
    previewIndex: State<Int>,
    onClick: () -> Unit,
    onFocus: () -> Unit,
    focusRequester: FocusRequester?,
    modifier: Modifier = Modifier,
) {
    val brush = remember(index) { profileBackdropBrush(index) }
    TvClickable(
        onClick = onClick,
        modifier = modifier,
        focusRequester = focusRequester,
        onFocusChanged = { if (it) onFocus() },
    ) { focused ->
        val selected by remember(index, previewIndex) {
            derivedStateOf { previewIndex.value == index }
        }
        val shape = PickerTileShape
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(shape)
                .background(brush)
                .border(
                    width = when {
                        focused -> 3.dp
                        selected -> 3.dp
                        else -> 1.dp
                    },
                    color = when {
                        focused -> Palette.FocusRing
                        selected -> Palette.AccentHigh
                        else -> Palette.Hairline
                    },
                    shape = shape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(Palette.Deep.copy(alpha = 0.55f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = KawaIcons.Check,
                        contentDescription = t("common.selected"),
                        tint = Color.White,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}
