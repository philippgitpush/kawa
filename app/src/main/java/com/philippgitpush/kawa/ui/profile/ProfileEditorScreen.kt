package com.philippgitpush.kawa.ui

import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.philippgitpush.kawa.data.t

@Composable
internal fun useNarrowProfileLayout(width: Dp): Boolean {
    val uiMode = LocalConfiguration.current.uiMode
    return (uiMode and Configuration.UI_MODE_TYPE_MASK) !=
            Configuration.UI_MODE_TYPE_TELEVISION && (width < 600.dp || isHandheldPortrait())
}

private val EditorRowShape = RoundedCornerShape(12.dp)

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
