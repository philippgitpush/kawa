package com.philippgitpush.kawa.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

internal val FieldShape = RoundedCornerShape(10.dp)
internal val FieldVerticalPadding = 16.dp

/**
 * Remote-friendly text field: focus with the D-pad, press OK to open the system keyboard.
 * Typing with a physical keyboard works directly.
 */
@Composable
@OptIn(ExperimentalLayoutApi::class)
fun TvTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    imeAction: ImeAction = ImeAction.Done,
    onImeAction: (() -> Unit)? = null,
    textStyle: TextStyle = MaterialTheme.typography.titleLarge,
    maxLength: Int? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    onFocused: ((Boolean) -> Unit)? = null,
    onDirectionKey: ((FocusDirection) -> Boolean)? = null,
) {
    val focusedState = remember { mutableStateOf(false) }
    // Two-step text entry: focusing the field only selects it; pressing OK activates editing and
    // opens the system keyboard.
    val activatedState = remember { mutableStateOf(false) }
    val activated = activatedState.value
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val touchFocus = remember { FocusRequester() }
    val effectiveFocusRequester = focusRequester ?: touchFocus
    val shape = FieldShape
    val colors = KawaTheme.colors
    val currentOnValueChange = rememberUpdatedState(onValueChange)
    val currentOnImeAction = rememberUpdatedState(onImeAction)
    val currentOnFocused = rememberUpdatedState(onFocused)
    val currentOnDirectionKey = rememberUpdatedState(onDirectionKey)
    val styledTextStyle = remember(textStyle, colors.text) { textStyle.copy(color = colors.text) }
    val cursorBrush = remember(colors.accentBright) { SolidColor(colors.accentBright) }
    val keyboardOptions = remember(imeAction, keyboardType) {
        if (keyboardType == KeyboardType.Uri) {
            KeyboardOptions(
                keyboardType = keyboardType,
                imeAction = imeAction,
                capitalization = KeyboardCapitalization.None,
                autoCorrectEnabled = false,
            )
        } else {
            KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction)
        }
    }

    if (activated) {
        val imeVisible = WindowInsets.isImeVisible
        val wasVisible = remember { mutableStateOf(false) }
        LaunchedEffect(imeVisible) {
            // Back can dismiss the keyboard without changing focus or sending an IME action.
            if (imeVisible) wasVisible.value = true
            else if (wasVisible.value) activatedState.value = false
        }
    }

    LaunchedEffect(activated) {
        if (activated) {
            delay(40)
            keyboard?.show()
        }
    }

    val finishEditing: () -> Unit = remember(keyboard, activatedState) {
        {
            if (activatedState.value) {
                activatedState.value = false
                keyboard?.hide()
            }
        }
    }
    val keyboardActions = remember(keyboard, finishEditing) {
        KeyboardActions(
            onSearch = {
                finishEditing()
                currentOnImeAction.value?.invoke()
            },
            onDone = {
                finishEditing()
                currentOnImeAction.value?.invoke()
            },
            onGo = {
                finishEditing()
                currentOnImeAction.value?.invoke()
            },
            onSend = {
                finishEditing()
                currentOnImeAction.value?.invoke()
            },
            onNext = {
                finishEditing()
                currentOnImeAction.value?.invoke()
            },
        )
    }
    val onValueChangeWrapper: (String) -> Unit = remember(maxLength, currentOnValueChange) {
        { next ->
            val clipped = if (maxLength != null && next.length > maxLength) next.take(maxLength) else next
            currentOnValueChange.value.invoke(clipped)
        }
    }
    val focusHandler: (FocusState) -> Unit = remember(focusedState, finishEditing, currentOnFocused) {
        { state: FocusState ->
            val focused = state.isFocused
            val wasFocused = focusedState.value
            if (focused != wasFocused) {
                focusedState.value = focused
                if (focused) UiSounds.focus()
                if (!focused) finishEditing()
            }
            currentOnFocused.value?.invoke(focused)
        }
    }
    val keyHandler: (KeyEvent) -> Boolean = remember(finishEditing, focusManager) {
        fun handleDirection(direction: FocusDirection): Boolean {
            finishEditing()
            if (currentOnDirectionKey.value?.invoke(direction) != true) {
                focusManager.moveFocus(direction)
            }
            return true
        }
        { event: KeyEvent ->
            if (event.type != KeyEventType.KeyDown) {
                false
            } else if (activatedState.value &&
                (event.key == Key.DirectionLeft || event.key == Key.DirectionRight)
            ) {
                // The system keyboard sends cursor moves as D-pad events.
                false
            } else {
                if (isDirectionKey(event.key) || isActivationKey(event.key)) {
                    FocusInputMode.onTvKey()
                }
                when (event.key) {
                    Key.DirectionLeft -> handleDirection(FocusDirection.Left)
                    Key.DirectionRight -> handleDirection(FocusDirection.Right)
                    Key.DirectionUp -> handleDirection(FocusDirection.Up)
                    Key.DirectionDown -> handleDirection(FocusDirection.Down)
                    else -> if (!activatedState.value && isActivationKey(event.key)) {
                        activatedState.value = true
                        true
                    } else {
                        false
                    }
                }
            }
        }
    }

    Box(modifier = modifier.fillMaxWidth()) {
        BasicTextField(
            value = value,
            onValueChange = onValueChangeWrapper,
            readOnly = !activated,
            singleLine = true,
            textStyle = styledTextStyle,
            cursorBrush = cursorBrush,
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(effectiveFocusRequester)
                .onFocusChanged(focusHandler)
                .onPreviewKeyEvent(keyHandler),
        ) { inner ->
            val focused = focusedState.value
            val borderWidth = if (focused) 2.dp else 1.dp
            val borderColor = if (focused) colors.focusRing else colors.outlineStrong
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.surface, shape)
                    .border(
                        width = borderWidth,
                        color = borderColor,
                        shape = shape,
                    )
                    .padding(horizontal = 18.dp, vertical = FieldVerticalPadding),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        color = colors.textMuted,
                        style = textStyle,
                    )
                }
                inner()
            }
        }
        if (!activated) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .pointerInput(effectiveFocusRequester) {
                        detectTapGestures(
                            onTap = {
                                FocusInputMode.onTouch()
                                runCatching { effectiveFocusRequester.requestFocus() }
                                activatedState.value = true
                            },
                        )
                    },
            )
        }
    }
}
