package com.philippgitpush.kawa.ui

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.safeDrawingPadding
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.philippgitpush.kawa.R
import com.philippgitpush.kawa.data.Profile
import com.philippgitpush.kawa.data.t

@Composable
private fun useNarrowProfileLayout(width: Dp): Boolean {
    val uiMode = LocalConfiguration.current.uiMode
    return (uiMode and Configuration.UI_MODE_TYPE_MASK) !=
            Configuration.UI_MODE_TYPE_TELEVISION && (width < 600.dp || isHandheldPortrait())
}

private val EditorRowShape = RoundedCornerShape(12.dp)
private val PickerTileShape = RoundedCornerShape(10.dp)
private val ProfileTileScaleSpec = tween<Float>(130)

private class ProfileFocusHolder(var id: Long)

private const val AddProfileFocusId = -1L

@Composable
fun ProfileSelectScreen(
    profiles: List<Profile>,
    activeProfileId: Long,
    onSelect: (Profile) -> Unit,
    onCreate: (String, String, Int) -> Unit,
    onBack: (() -> Unit)? = null,
) {
    var creating by remember { mutableStateOf(false) }
    val tileFocus = remember { mutableMapOf<Long, FocusRequester>() }
    val addFocus = remember { FocusRequester() }
    fun requesterFor(id: Long): FocusRequester = tileFocus.getOrPut(id) { FocusRequester() }
    val focusTarget = remember { ProfileFocusHolder(activeProfileId) }
    val rowScroll = rememberScrollState()

    BackHandler(enabled = creating) {
        creating = false
    }

    // Only focus on entry/restore (not on profile list changes) so adding/removing a profile
    // never steals focus from the user while they are navigating the row.
    LaunchedEffect(creating) {
        if (!creating) {
            val desired = focusTarget.id.takeIf { id ->
                id == AddProfileFocusId || profiles.any { it.id == id }
            }
                ?: profiles.firstOrNull { it.id == activeProfileId }?.id
                ?: profiles.firstOrNull()?.id
                ?: AddProfileFocusId
            focusTarget.id = desired
            val requester = if (desired == AddProfileFocusId) addFocus else requesterFor(desired)
            requestFocusNow(requester)
        }
    }

    KawaBackground {
        Box(Modifier.fillMaxSize()) {
            if (!creating) {
                Image(
                    painter = painterResource(R.drawable.kawa_logo),
                    contentDescription = "Kawa",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(36.dp)
                        .height(34.dp)
                        .width(101.dp),
                )
            }
            if (creating) {
                ProfileEditorScreen(
                    title = t("profile.new"),
                    initialName = "",
                    initialSeed = "",
                    initialColor = profiles.size % ProfileBackdrops.size,
                    saveLabel = t("profile.create"),
                    onSave = { name, seed, color -> onCreate(name, seed, color) },
                )
            } else {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = t("profile.who_is_watching"),
                        color = Palette.Text,
                        style = MaterialTheme.typography.headlineLarge.copy(fontSize = 42.sp),
                        modifier = Modifier.padding(horizontal = 48.dp),
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(56.dp))
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .horizontalScroll(rowScroll)
                                .widthIn(min = maxWidth),
                            horizontalArrangement = Arrangement.spacedBy(36.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.Top,
                        ) {
                            // 12dp + 36dp spacing = the row's 48dp resting inset, while scrolled
                            // content runs edge to edge and clips at the screen boundary.
                            Spacer(Modifier.width(12.dp))
                            profiles.forEach { profile ->
                                ProfileTile(
                                    profile = profile,
                                    active = profile.id == activeProfileId,
                                    focusRequester = requesterFor(profile.id),
                                    onClick = { onSelect(profile) },
                                    onFocus = { focusTarget.id = profile.id },
                                )
                            }
                            AddProfileTile(
                                onClick = { creating = true },
                                onFocus = { focusTarget.id = AddProfileFocusId },
                                focusRequester = addFocus,
                            )
                            Spacer(Modifier.width(12.dp))
                        }
                    }
                    if (onBack != null) {
                        Spacer(Modifier.height(56.dp))
                        SecondaryButton(text = t("common.back"), onClick = onBack)
                    }
                }
            }
        }
    }
}

private enum class EditorScreen { MAIN, AVATAR, BACKGROUND }

/** Create or edit a profile with a Switch-style picture menu (avatar + background sub-screens). */
@Composable
fun ProfileEditorScreen(
    title: String,
    initialName: String,
    initialSeed: String,
    initialColor: Int,
    saveLabel: String,
    onSave: (String, String, Int) -> Unit,
) {
    var name by remember { mutableStateOf(initialName) }
    var colorIndex by remember { mutableStateOf(initialColor.mod(ProfileBackdrops.size)) }
    val options = remember { MascotAvatars.all.map { it.key } }
    var seed by remember { mutableStateOf(initialSeed.ifBlank { options.random() }) }
    var screen by remember { mutableStateOf(EditorScreen.MAIN) }
    var returnFocus by remember { mutableStateOf<EditorScreen?>(null) }
    val nameFocus = remember { FocusRequester() }
    val avatarRowFocus = remember { FocusRequester() }
    val backgroundRowFocus = remember { FocusRequester() }
    val saveFocus = remember { FocusRequester() }
    var lastMainTarget by remember { mutableIntStateOf(0) }
    val contentReturn = LocalContentFocusReturn.current

    BackHandler(enabled = screen != EditorScreen.MAIN) {
        screen = EditorScreen.MAIN
    }

    LaunchedEffect(screen) {
        if (screen == EditorScreen.MAIN) {
            val target = when (returnFocus) {
                EditorScreen.AVATAR -> avatarRowFocus
                EditorScreen.BACKGROUND -> backgroundRowFocus
                else -> nameFocus
            }
            returnFocus = null
            requestFocusNow(target)
        }
    }

    val mainReturnFocus: () -> Boolean = remember(contentReturn) {
        {
            val target = when (lastMainTarget) {
                1 -> avatarRowFocus
                2 -> backgroundRowFocus
                3 -> saveFocus
                else -> nameFocus
            }
            runCatching { target.requestFocus() }.getOrDefault(false)
        }
    }

    SideEffect {
        if (screen == EditorScreen.MAIN) {
            contentReturn?.onReturnFocus = mainReturnFocus
        }
    }

    fun submit() {
        onSave(name.trim().ifBlank { t("settings.tab.profile") }, seed, colorIndex)
    }

    val handheld = (LocalConfiguration.current.uiMode and Configuration.UI_MODE_TYPE_MASK) !=
            Configuration.UI_MODE_TYPE_TELEVISION
    Box(Modifier.fillMaxSize().background(Palette.Bg).then(if (handheld) Modifier.safeDrawingPadding() else Modifier)) {
        when (screen) {
                EditorScreen.MAIN -> EditorMainScreen(
                    title = title,
                    name = name,
                    onNameChange = { name = it },
                    seed = seed,
                    colorIndex = colorIndex,
                    nameFocus = nameFocus,
                    avatarRowFocus = avatarRowFocus,
                    backgroundRowFocus = backgroundRowFocus,
                    saveFocus = saveFocus,
                    onFocusTarget = { lastMainTarget = it },
                    saveLabel = saveLabel,
                    onSubmit = { submit() },
                    onOpenAvatar = {
                        returnFocus = EditorScreen.AVATAR
                        screen = EditorScreen.AVATAR
                    },
                    onOpenBackground = {
                        returnFocus = EditorScreen.BACKGROUND
                        screen = EditorScreen.BACKGROUND
                    },
                )

                EditorScreen.AVATAR -> AvatarPickerScreen(
                    title = "Avatar",
                    seeds = options,
                    selectedSeed = seed,
                    colorIndex = colorIndex,
                    name = name,
                    onPick = {
                        seed = it
                        screen = EditorScreen.MAIN
                    },
                    onBack = { screen = EditorScreen.MAIN },
                )

                EditorScreen.BACKGROUND -> BackgroundPickerScreen(
                    title = t("profile.background"),
                    selectedIndex = colorIndex,
                    seed = seed,
                    name = name,
                    onPick = {
                        colorIndex = it
                        screen = EditorScreen.MAIN
                    },
                    onBack = { screen = EditorScreen.MAIN },
                )
        }
    }
}

@Composable
private fun EditorMainScreen(
    title: String,
    name: String,
    onNameChange: (String) -> Unit,
    seed: String,
    colorIndex: Int,
    nameFocus: FocusRequester,
    avatarRowFocus: FocusRequester,
    backgroundRowFocus: FocusRequester,
    saveFocus: FocusRequester,
    onFocusTarget: (Int) -> Unit,
    saveLabel: String,
    onSubmit: () -> Unit,
    onOpenAvatar: () -> Unit,
    onOpenBackground: () -> Unit,
) {
    val navFocus = LocalFocusActiveNavTab.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val narrow = useNarrowProfileLayout(maxWidth)
        val compact = maxWidth < 1400.dp || maxHeight < 620.dp
        val hPad = if (narrow) 16.dp else if (compact) 30.dp else 44.dp
        val gap = if (compact) 26.dp else 40.dp
        val previewCol = if (compact) 280.dp else 440.dp
        val previewSize = if (narrow) 96.dp else if (compact) 208.dp else 240.dp
        val thumbSize = if (compact) 46.dp else 54.dp

        Column(
            modifier = Modifier
                .fillMaxSize()
                .then(if (narrow) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                .padding(horizontal = hPad)
                .padding(top = if (compact) 24.dp else 28.dp, bottom = if (compact) 24.dp else 28.dp),
        ) {
            Text(
                text = title,
                color = Palette.Text,
                style = if (compact) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.headlineMedium,
            )
            Spacer(Modifier.height(if (compact) 10.dp else 14.dp))
            val form: @Composable (Modifier) -> Unit = { modifier ->
                Column(modifier) {
                    if (!narrow) Spacer(Modifier.weight(1f))
                    Text(
                        text = "Name",
                        color = Palette.Muted,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Spacer(Modifier.height(if (compact) 4.dp else 6.dp))
                    TvTextField(
                        value = name,
                        onValueChange = onNameChange,
                        placeholder = t("profile.name_hint"),
                        focusRequester = nameFocus,
                        imeAction = ImeAction.Done,
                        onImeAction = null,
                        maxLength = 18,
                        modifier = Modifier.fillMaxWidth(),
                        onFocused = { focused -> if (focused) onFocusTarget(0) },
                        onDirectionKey = { direction ->
                            when (direction) {
                                androidx.compose.ui.focus.FocusDirection.Left -> {
                                    navFocus()
                                    true
                                }

                                androidx.compose.ui.focus.FocusDirection.Down -> {
                                    avatarRowFocus.requestFocus()
                                    true
                                }

                                else -> false
                            }
                        },
                    )
                    Spacer(Modifier.height(if (compact) 18.dp else 24.dp))
                    EditorMenuRow(
                        title = "Avatar",
                        height = if (compact) 72.dp else 84.dp,
                        focusRequester = avatarRowFocus,
                        onUp = { nameFocus.requestFocus() },
                        onDown = { backgroundRowFocus.requestFocus() },
                        onFocus = { onFocusTarget(1) },
                        onClick = onOpenAvatar,
                    ) {
                        ProfileAvatar(
                            name = name.ifBlank { "?" },
                            colorIndex = colorIndex,
                            seed = seed,
                            size = thumbSize,
                        )
                    }
                    Spacer(Modifier.height(if (compact) 12.dp else 14.dp))
                    EditorMenuRow(
                        title = t("profile.background"),
                        height = if (compact) 72.dp else 84.dp,
                        focusRequester = backgroundRowFocus,
                        onUp = { avatarRowFocus.requestFocus() },
                        onDown = { saveFocus.requestFocus() },
                        onFocus = { onFocusTarget(2) },
                        onClick = onOpenBackground,
                    ) {
                        val shape = remember(compact) {
                            RoundedCornerShape(if (compact) 8.dp else 10.dp)
                        }
                        Box(
                            modifier = Modifier
                                .size(thumbSize)
                                .clip(shape)
                                .background(profileBackdropBrush(colorIndex))
                                .border(1.dp, Palette.HairlineStrong, shape),
                        )
                    }
                    if (narrow) Spacer(Modifier.height(16.dp)) else Spacer(Modifier.weight(1f))
                    PrimaryButton(
                        text = saveLabel,
                        fillWidth = narrow,
                        onClick = onSubmit,
                        modifier = (if (narrow) Modifier.fillMaxWidth().height(48.dp) else Modifier)
                            .directionKeyHandler { key ->
                                when (key) {
                                    Key.DirectionLeft -> {
                                        navFocus()
                                        true
                                    }

                                    Key.DirectionUp -> {
                                        backgroundRowFocus.requestFocus()
                                        true
                                    }

                                    Key.DirectionDown, Key.DirectionRight -> true
                                    else -> false
                                }
                            },
                        focusRequester = saveFocus,
                        onFocusChanged = { focused -> if (focused) onFocusTarget(3) },
                    )
                }
            }
            val preview: @Composable (Modifier) -> Unit = { modifier ->
                Column(
                    modifier = modifier,
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    ProfileAvatar(
                        name = name.ifBlank { "?" },
                        colorIndex = colorIndex,
                        seed = seed,
                        size = previewSize,
                    )
                    Spacer(Modifier.height(if (compact) 12.dp else 16.dp))
                    Text(
                        text = t("profile.preview"),
                        color = Palette.Muted,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            if (narrow) {
                preview(Modifier.fillMaxWidth())
                Spacer(Modifier.height(16.dp))
                form(Modifier.fillMaxWidth())
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(gap),
                ) {
                    form(Modifier.weight(1f).fillMaxHeight())
                    preview(Modifier.width(previewCol).fillMaxHeight())
                }
            }
        }
    }
}

@Composable
private fun EditorMenuRow(
    title: String,
    height: Dp,
    focusRequester: FocusRequester?,
    onUp: (() -> Unit)? = null,
    onDown: (() -> Unit)? = null,
    onFocus: (() -> Unit)? = null,
    onClick: () -> Unit,
    trailing: @Composable () -> Unit,
) {
    val navFocus = LocalFocusActiveNavTab.current
    TvClickable(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .height(height)
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown) {
                    when (event.key) {
                        Key.DirectionUp -> {
                            if (onUp != null) {
                                onUp()
                                true
                            } else {
                                false
                            }
                        }

                        Key.DirectionDown -> {
                            if (onDown != null) {
                                onDown()
                                true
                            } else {
                                false
                            }
                        }

                        Key.DirectionLeft -> {
                            navFocus()
                            true
                        }

                        else -> false
                    }
                } else {
                    false
                }
            },
        focusRequester = focusRequester,
        onFocusChanged = { focused -> if (focused) onFocus?.invoke() },
    ) { focused ->
        val shape = EditorRowShape
        Row(
            modifier = Modifier
                .fillMaxSize()
                .clip(shape)
                .background(if (focused) Palette.RaisedHigh else Palette.Card)
                .border(
                    width = if (focused) 2.dp else 1.dp,
                    color = if (focused) Palette.FocusRing else Palette.Hairline,
                    shape = shape,
                )
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                color = if (focused) Palette.Text else Palette.Secondary,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            trailing()
            Spacer(Modifier.width(10.dp))
            Icon(
                imageVector = KawaIcons.Selector,
                contentDescription = null,
                tint = if (focused) Palette.Secondary else Palette.Muted,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

@Composable
private fun AvatarPickerScreen(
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
private fun BackgroundPickerScreen(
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

@Composable
private fun ProfileTile(
    profile: Profile,
    active: Boolean,
    focusRequester: FocusRequester?,
    onClick: () -> Unit,
    onFocus: () -> Unit,
) {
    TvClickable(
        onClick = onClick,
        focusRequester = focusRequester,
        onFocusChanged = { if (it) onFocus() },
    ) { focused ->
        val scale = animateFloatAsState(if (focused) 1.07f else 1f, ProfileTileScaleSpec, label = "profileScale")
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.width(160.dp),
        ) {
            Box(
                modifier = Modifier
                    .graphicsLayer {
                        scaleX = scale.value
                        scaleY = scale.value
                    }
                    .clip(CircleShape)
                    .then(
                        if (focused) Modifier.border(4.dp, Palette.FocusRing, CircleShape)
                        else if (active) Modifier.border(3.dp, Palette.AccentHigh, CircleShape)
                        else Modifier.border(2.dp, Color.Transparent, CircleShape)
                    )
                    .padding(6.dp),
            ) {
                ProfileAvatar(
                    name = profile.name,
                    colorIndex = profile.color,
                    seed = profile.avatarSeed,
                    size = 132.dp,
                )
            }
            Spacer(Modifier.height(14.dp))
            Text(
                text = profile.name,
                color = if (focused || active) Palette.Text else Palette.Secondary,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun AddProfileTile(
    onClick: () -> Unit,
    onFocus: () -> Unit,
    focusRequester: FocusRequester? = null,
) {
    TvClickable(
        onClick = onClick,
        focusRequester = focusRequester,
        onFocusChanged = { if (it) onFocus() },
    ) { focused ->
        val scale = animateFloatAsState(if (focused) 1.07f else 1f, ProfileTileScaleSpec, label = "addProfileScale")
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.width(160.dp),
        ) {
            Box(
                modifier = Modifier
                    .graphicsLayer {
                        scaleX = scale.value
                        scaleY = scale.value
                    }
                    .size(144.dp)
                    .clip(CircleShape)
                    .background(if (focused) Palette.RaisedHigh else Palette.Raised.copy(alpha = 0.6f))
                    .border(
                        width = if (focused) 3.dp else 2.dp,
                        color = if (focused) Palette.FocusRing else Palette.HairlineStrong,
                        shape = CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = KawaIcons.Plus,
                    contentDescription = null,
                    tint = if (focused) Palette.Text else Palette.Secondary,
                    modifier = Modifier.size(44.dp),
                )
            }
            Spacer(Modifier.height(14.dp))
            Text(
                text = t("profile.add"),
                color = if (focused) Palette.Text else Palette.Secondary,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
            )
        }
    }
}
