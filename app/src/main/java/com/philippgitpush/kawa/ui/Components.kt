package com.philippgitpush.kawa.ui

import android.content.Context
import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.focus.FocusTargetModifierNode
import androidx.compose.ui.focus.Focusability
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.relocation.bringIntoView
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import coil3.BitmapImage
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.philippgitpush.kawa.data.I18n
import com.philippgitpush.kawa.data.MediaKind
import com.philippgitpush.kawa.data.MediaSummary
import com.philippgitpush.kawa.data.Sources
import com.philippgitpush.kawa.data.ProgressEntry
import com.philippgitpush.kawa.data.Store
import com.philippgitpush.kawa.data.t
import java.io.File
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch


/** Fullscreen dialog backdrop that dismisses on a tap outside the content panel. */
@Composable
fun ModalBackdrop(
    onDismiss: (() -> Unit)?,
    scrimColor: Color,
    modifier: Modifier = Modifier,
    contentAlignment: Alignment = Alignment.TopStart,
    content: @Composable BoxScope.(Modifier) -> Unit,
) {
    var panelBounds by remember { mutableStateOf(Rect.Zero) }
    val dismiss = onDismiss
    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(modifier)
            .background(scrimColor)
            .then(
                if (dismiss != null) {
                    Modifier.pointerInput(dismiss) {
                        detectTapGestures { position ->
                            if (!panelBounds.contains(position)) dismiss()
                        }
                    }
                } else Modifier
            ),
        contentAlignment = contentAlignment,
    ) {
        content(
            Modifier.onGloballyPositioned { coordinates ->
                panelBounds = coordinates.boundsInParent()
            }
        )
    }
}

/** Focuses immediately after composition, retrying frame by frame while the node is laid out. */
suspend fun requestFocusNow(requester: FocusRequester, attempts: Int = 8): Boolean {
    repeat(attempts) {
        val ok = try {
            requester.requestFocus()
        } catch (_: Throwable) {
            false
        }
        if (ok) return true
        withFrameNanos { }
    }
    return false
}

suspend fun requestFocusRetry(requester: FocusRequester, attempts: Int = 8, delayMs: Long = 70): Boolean {
    repeat(attempts) {
        delay(delayMs)
        try {
            requester.requestFocus()
            return true
        } catch (_: Throwable) {
        }
    }
    return false
}

fun isActivationKey(key: Key): Boolean =
    key == Key.DirectionCenter || key == Key.Enter || key == Key.NumPadEnter || key == Key.Spacebar

private class LongPressTracker {
    var job: Job? = null
    var down: Boolean = false
    var longFired: Boolean = false

    fun cancel() {
        job?.cancel()
        job = null
        down = false
        longFired = false
    }
}

/** Non-observable holder for the latest callbacks; avoids per-clickable state allocations. */
private class TvClickableHandlers {
    var onClick: () -> Unit = {}
    var touchClick: (() -> Unit)? = null
    var onLongClick: (() -> Unit)? = null
    var onFocusChanged: (Boolean) -> Unit = {}
    var enabled: Boolean = true
}

private object CardImageLoader {
    @Volatile
    private var cached: coil3.ImageLoader? = null

    fun get(context: Context): coil3.ImageLoader =
        cached ?: SingletonImageLoader.get(context).also { cached = it }
}

/** Lightweight image loader for cards: skips Coil's painter/constraint state machine. */
@Composable
private fun CardImage(
    model: Any?,
    contentDescription: String?,
    widthPx: Int,
    heightPx: Int,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var bitmap by remember(model) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(model) {
        val data = model ?: return@LaunchedEffect
        val request = ImageRequest.Builder(context)
            .data(data)
            .size(widthPx.coerceAtLeast(1), heightPx.coerceAtLeast(1))
            .build()
        val result = runCatching { CardImageLoader.get(context).execute(request) }.getOrNull()
        val loaded = (result?.image as? BitmapImage)?.bitmap
        bitmap = loaded?.asImageBitmap()
    }
    val image = bitmap
    if (image != null) {
        Image(
            bitmap = image,
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            modifier = modifier,
        )
    }
}

private val ButtonShape = RoundedCornerShape(8.dp)
private val ChipShape = RoundedCornerShape(6.dp)
private const val CardCornerRadiusDp = 10f
private const val CardFocusInsetDp = 4f

internal const val MinGridColumns = 6
internal val GridMinCardWidth = 128.dp

internal fun responsiveGridColumns(
    availableWidth: Dp,
    spacing: Dp,
    minCardWidth: Dp = GridMinCardWidth,
    minColumns: Int = MinGridColumns,
): Int {
    if (availableWidth <= 0.dp) return minColumns
    val slot = (minCardWidth + spacing).value
    if (slot <= 0f) return minColumns
    return ((availableWidth + spacing).value / slot).toInt().coerceAtLeast(minColumns)
}

private val CardShape = RoundedCornerShape(CardCornerRadiusDp.dp)

// Concentric corners: inner radius = outer radius - inset, so the gap between the focus
// ring and the artwork stays visually even around the curve instead of ballooning at corners.
private val CardInnerShape = RoundedCornerShape((CardCornerRadiusDp - CardFocusInsetDp).dp)

internal val CoverPlaceholderBrush = Brush.linearGradient(listOf(KawaDarkColors.surfaceRaised, KawaDarkColors.surface))

private val ContinueScrimBrush = Brush.verticalGradient(
    0.45f to Color.Transparent,
    1f to KawaDarkColors.window.copy(alpha = 0.92f),
)

private val DangerContentColor = Color(0xFFFFB3B3)
private val DialogScrim = KawaDarkColors.window.copy(alpha = 0.62f)
private val DialogBadgeBackground = KawaDarkColors.negative.copy(alpha = 0.16f)
private val DialogBadgeBorder = KawaDarkColors.negative.copy(alpha = 0.55f)
private val DialogTitleStyle = KawaTypography.headlineLarge.copy(fontSize = 34.sp)
private val ConfirmDialogProperties = DialogProperties(usePlatformDefaultWidth = false)
private val PlaceholderIconTint = Color.White.copy(alpha = 0.30f)
private val FocusChangedNoOp: (Boolean) -> Unit = {}

/**
 * Lightweight focus target that keeps bring-into-view behavior but skips Compose's per-focus
 * semantics invalidation. On devices with a background accessibility service (key interceptors
 * that do not drive focus), that invalidation rebuilds the whole semantics tree on every D-pad move.
 */
private object TvFocusTargetElement : ModifierNodeElement<TvFocusTargetNode>() {
    override fun create(): TvFocusTargetNode = TvFocusTargetNode()
    override fun update(node: TvFocusTargetNode) {}
    override fun equals(other: Any?): Boolean = other === this
    override fun hashCode(): Int = System.identityHashCode(this)
}

private class TvFocusTargetElementManaged(private val managed: Boolean) :
    ModifierNodeElement<TvFocusTargetNode>() {
    override fun create(): TvFocusTargetNode = TvFocusTargetNode(managed)
    override fun update(node: TvFocusTargetNode) {
        node.managed = managed
    }

    override fun equals(other: Any?): Boolean =
        other is TvFocusTargetElementManaged && other.managed == managed

    override fun hashCode(): Int = managed.hashCode()
}

private class TvFocusTargetNode(var managed: Boolean = false) : DelegatingNode() {
    init {
        delegate(
            FocusTargetModifierNode(focusability = Focusability.Always) { previous, current ->
                if (!managed && current.isFocused && !previous.isFocused) {
                    coroutineScope.launch { bringIntoView() }
                }
            }
        )
    }
}

private fun Modifier.tvFocusTarget(managed: Boolean = false): Modifier =
    if (managed) this then TvFocusTargetElementManaged(true) else this then TvFocusTargetElement

private fun isTrailingArrowIcon(icon: ImageVector?): Boolean =
    icon === KawaIcons.ArrowRight || icon === KawaIcons.ChevronsRight || icon === KawaIcons.Selector

/** Focusable, D-pad activatable primitive with focus state exposed to the content lambda. */
@Composable
fun TvClickable(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    onFocusChanged: (Boolean) -> Unit = {},
    enabled: Boolean = true,
    onLongClick: (() -> Unit)? = null,
    touchClick: (() -> Unit)? = null,
    content: @Composable (focused: Boolean) -> Unit,
) {
    val focusedState = remember { mutableStateOf(false) }
    val focused = focusedState.value && !FocusInputMode.isTouch
    val handlers = remember { TvClickableHandlers() }
    handlers.onClick = onClick
    handlers.touchClick = touchClick
    handlers.onLongClick = onLongClick
    handlers.onFocusChanged = onFocusChanged
    handlers.enabled = enabled
    val tracker = remember { LongPressTracker() }
    // Most clickables never use long-press, so only allocate a coroutine scope when needed.
    val scope = if (onLongClick != null) rememberCoroutineScope() else null
    val context = LocalContext.current
    val exposeSemantics = (context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager)
        ?.isTouchExplorationEnabled == true
    val managedScroll = LocalManagedFocusScroll.current
    val touchFocus = remember { FocusRequester() }
    val effectiveFocusRequester = focusRequester ?: touchFocus

    val onFocusHandler = remember {
        { state: FocusState ->
            val f = state.isFocused
            if (f != focusedState.value) {
                focusedState.value = f
                if (f && !FocusInputMode.isTouch) UiSounds.focus()
                if (!f) tracker.cancel()
                handlers.onFocusChanged(f)
            }
        }
    }
    val keyHandler = remember(scope) {
        { event: KeyEvent ->
            if (event.type == KeyEventType.KeyDown &&
                (isDirectionKey(event.key) || isActivationKey(event.key))
            ) {
                FocusInputMode.onTvKey()
            }
            if (!handlers.enabled) {
                false
            } else if (event.type == KeyEventType.KeyDown && isDirectionKey(event.key)) {
                UiSounds.noteDirectionKey()
                false
            } else {
                val longClick = handlers.onLongClick
                if (longClick == null) {
                    if (event.type == KeyEventType.KeyDown && isActivationKey(event.key)) {
                        // Ignore held-key repeats so a newly opened dialog/menu is not activated
                        // by the same long press still being held.
                        if (event.nativeKeyEvent.repeatCount > 0) {
                            true
                        } else {
                            UiSounds.confirm()
                            handlers.onClick()
                            true
                        }
                    } else {
                        false
                    }
                } else if (event.type == KeyEventType.KeyDown && isActivationKey(event.key)) {
                    if (event.nativeKeyEvent.repeatCount > 0) {
                        true
                    } else {
                        if (!tracker.down) {
                            tracker.down = true
                            tracker.longFired = false
                            tracker.job?.cancel()
                            tracker.job = scope?.launch {
                                delay(500)
                                if (tracker.down && !tracker.longFired) {
                                    tracker.longFired = true
                                    UiSounds.confirm()
                                    longClick()
                                }
                            }
                        }
                        true
                    }
                } else if (event.type == KeyEventType.KeyUp && isActivationKey(event.key)) {
                    if (!tracker.down) {
                        tracker.cancel()
                        true
                    } else {
                        val fired = tracker.longFired
                        tracker.cancel()
                        if (!fired) {
                            UiSounds.confirm()
                            handlers.onClick()
                        }
                        true
                    }
                } else {
                    false
                }
            }
        }
    }

    Box(
        modifier = modifier
            .focusRequester(effectiveFocusRequester)
            .onFocusChanged(onFocusHandler)
            .onKeyEvent(keyHandler)
            .pointerInput(enabled, effectiveFocusRequester, onLongClick != null) {
                if (!enabled) return@pointerInput
                detectTapGestures(
                    onTap = {
                        FocusInputMode.onTouch()
                        runCatching { effectiveFocusRequester.requestFocus() }
                        UiSounds.confirm()
                        val touch = handlers.touchClick
                        if (touch != null) touch() else handlers.onClick()
                    },
                    onLongPress = if (onLongClick != null) {
                        {
                            FocusInputMode.onTouch()
                            runCatching { effectiveFocusRequester.requestFocus() }
                            val longClick = handlers.onLongClick
                            if (longClick != null) {
                                UiSounds.confirm()
                                longClick()
                            }
                        }
                    } else null,
                )
            }
            .then(
                when {
                    !enabled -> Modifier
                    exposeSemantics -> Modifier.focusable(enabled = true)
                    else -> Modifier.tvFocusTarget(managedScroll)
                }
            ),
    ) {
        content(focused)
    }
}

fun sourceName(sourceId: String): String = com.philippgitpush.kawa.data.Sources.displayName(sourceId)

@Composable
internal fun SourceAvatar(
    sourceId: String,
    label: String,
    size: Dp,
    dimmed: Boolean = false,
) {
    // Sources use a rounded square (profile avatars stay round) so the two read as separate things.
    val shape = RoundedCornerShape(size * 0.26f)
    val context = LocalContext.current
    val sourceRevision = Sources.revision
    val source = remember(sourceId, sourceRevision) { Sources.byId(sourceId) }
    val icon = source?.icon
    val logoRes = remember(icon, context) {
        val name = when {
            icon == null -> null
            icon.startsWith("drawable:") -> icon.removePrefix("drawable:")
            icon.contains("://") || icon.startsWith("data:") -> null
            else -> icon
        } ?: return@remember null
        context.resources.getIdentifier(name, "drawable", context.packageName).takeIf { it != 0 }
    }
    if (logoRes != null) {
        Image(
            painter = painterResource(logoRes),
            contentDescription = label,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(size)
                .clip(shape)
                .then(if (dimmed) Modifier.alpha(0.4f) else Modifier),
        )
        return
    }
    if (icon != null && (icon.contains("://") || icon.startsWith("data:"))) {
        AsyncImage(
            model = icon,
            contentDescription = label,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(size)
                .clip(shape)
                .then(if (dimmed) Modifier.alpha(0.4f) else Modifier),
        )
        return
    }
    val color = source?.colorInt?.let { Color(it) } ?: Palette.Accent
    val initial = label.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"
    val darkText = source?.darkText ?: true
    Box(
        modifier = Modifier
            .size(size)
            .clip(shape)
            .background(if (dimmed) color.copy(alpha = 0.24f) else color)
            .border(
                width = if (dimmed) 1.dp else 2.dp,
                color = if (dimmed) color.copy(alpha = 0.65f) else color,
                shape = shape,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = initial,
            color = when {
                dimmed -> color
                darkText -> Color(0xFF06202E)
                else -> Color.White
            },
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

fun kindName(kind: MediaKind): String = when (kind) {
    MediaKind.ANIME -> "Anime"
    MediaKind.SERIES -> t("media.kind.series")
    MediaKind.MOVIE -> t("media.kind.movie")
}

@Composable
fun Hairline(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(KawaTheme.colors.outline))
}

@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    focusRequester: FocusRequester? = null,
    enabled: Boolean = true,
    loading: Boolean = false,
    onFocusChanged: (Boolean) -> Unit = {},
    fillWidth: Boolean = false,
) {
    TvClickable(
        onClick = onClick,
        modifier = modifier.height(46.dp),
        focusRequester = focusRequester,
        onFocusChanged = onFocusChanged,
        enabled = enabled,
    ) { focused ->
        val colors = KawaTheme.colors
        val shape = ButtonShape
        val background = if (enabled) (if (focused) colors.accentBright else colors.accent) else colors.surface
        Row(
            modifier = Modifier
                .fillMaxHeight()
                .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier)
                .background(background, shape)
                .then(if (focused) Modifier.border(2.dp, colors.focusRing, shape) else Modifier)
                .padding(horizontal = 22.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val trailingIcon = isTrailingArrowIcon(icon)
                    if (icon != null && !trailingIcon) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = when {
                                !enabled -> colors.textMuted
                                loading -> Color.Transparent
                                else -> colors.onAccent
                            },
                            modifier = Modifier.size(17.dp),
                        )
                    }
                    Text(
                        text = text,
                        color = when {
                            !enabled -> colors.textMuted
                            loading -> Color.Transparent
                            else -> colors.onAccent
                        },
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                    )
                    if (icon != null && trailingIcon) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = when {
                                !enabled -> colors.textMuted
                                loading -> Color.Transparent
                                else -> colors.onAccent
                            },
                            modifier = Modifier.size(17.dp),
                        )
                    }
                }
                if (loading) {
                    CircularProgressIndicator(
                        color = if (enabled) colors.onAccent else colors.textMuted,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun SecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    focusRequester: FocusRequester? = null,
    enabled: Boolean = true,
    loading: Boolean = false,
    destructive: Boolean = false,
    fillWidth: Boolean = false,
    height: Dp = 46.dp,
    shape: RoundedCornerShape = ButtonShape,
    contentPaddingHorizontal: Dp = 22.dp,
    onFocusChanged: (Boolean) -> Unit = {},
) {
    TvClickable(
        onClick = onClick,
        modifier = modifier.height(height),
        focusRequester = focusRequester,
        onFocusChanged = onFocusChanged,
        enabled = enabled,
    ) { focused ->
        val colors = KawaTheme.colors
        val background = when {
            !enabled -> colors.surfaceRaised.copy(alpha = 0.88f)
            destructive && focused -> colors.negative.copy(alpha = 0.34f)
            destructive -> colors.negative.copy(alpha = 0.14f)
            focused -> colors.surfaceFocused
            else -> colors.surfaceRaised.copy(alpha = 0.88f)
        }
        val borderColor = when {
            focused -> colors.focusRing
            destructive -> colors.negative.copy(alpha = 0.6f)
            else -> colors.outlineStrong
        }
        val contentColor = when {
            !enabled -> colors.textMuted
            destructive && focused -> colors.onNegative
            destructive -> DangerContentColor
            else -> colors.text
        }
        Row(
            modifier = Modifier
                .fillMaxHeight()
                .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier)
                .background(background, shape)
                .border(
                    width = if (focused) 2.dp else 1.dp,
                    color = borderColor,
                    shape = shape,
                )
                .padding(horizontal = contentPaddingHorizontal),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val trailingIcon = isTrailingArrowIcon(icon)
                    if (icon != null && !trailingIcon) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = if (loading) Color.Transparent else contentColor,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                    Text(
                        text = text,
                        color = if (loading) Color.Transparent else contentColor,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                    )
                    if (icon != null && trailingIcon) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = if (loading) Color.Transparent else contentColor,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                }
                if (loading) {
                    CircularProgressIndicator(
                        color = contentColor,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun IconActionButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    tint: Color? = null,
    onFocusChanged: (Boolean) -> Unit = {},
) {
    TvClickable(
        onClick = onClick,
        modifier = modifier.size(46.dp),
        focusRequester = focusRequester,
        onFocusChanged = onFocusChanged,
    ) { focused ->
        val colors = KawaTheme.colors
        val shape = ButtonShape
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    if (focused) colors.surfaceFocused else colors.surfaceRaised.copy(alpha = 0.88f),
                    shape,
                )
                .border(
                    width = if (focused) 2.dp else 1.dp,
                    color = if (focused) colors.focusRing else colors.outlineStrong,
                    shape = shape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = tint ?: colors.text,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
fun DestructiveConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val cancelFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        requestFocusNow(cancelFocus, attempts = 24)
    }
    Dialog(
        onDismissRequest = {
            onDismiss()
        },
        properties = ConfirmDialogProperties,
    ) {
        ProvideKawaDensity {
            val dialogView = LocalView.current
            LaunchedEffect(dialogView) {
                // Blur the activity behind the dialog on Android 12+ where supported.
                val window = (dialogView.parent as? DialogWindowProvider)?.window
                if (window != null && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                    runCatching {
                        val radius = dialogView.resources.displayMetrics.density * 18f
                        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                        window.setBackgroundBlurRadius(radius.toInt().coerceAtLeast(1))
                    }
                }
            }
            ModalBackdrop(
                onDismiss = onDismiss,
                scrimColor = DialogScrim,
                contentAlignment = Alignment.Center,
            ) { panelModifier ->
                Column(
                    modifier = panelModifier
                        .widthIn(max = 760.dp)
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        modifier = Modifier
                            .size(84.dp)
                            .background(DialogBadgeBackground, CircleShape)
                            .border(1.5.dp, DialogBadgeBorder, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = KawaIcons.AlertTriangle,
                            contentDescription = null,
                            tint = Palette.Negative,
                            modifier = Modifier.size(42.dp),
                        )
                    }
                    Spacer(Modifier.height(24.dp))
                    Text(
                        text = title,
                        color = Palette.Text,
                        style = DialogTitleStyle,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = message,
                        color = Palette.Secondary,
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(36.dp))
                    Row(
                        modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        SecondaryButton(
                            text = t("common.cancel"),
                            onClick = onDismiss,
                            focusRequester = cancelFocus,
                            modifier = Modifier.weight(1f),
                            fillWidth = true,
                        )
                        SecondaryButton(
                            text = confirmLabel,
                            onClick = onConfirm,
                            destructive = true,
                            modifier = Modifier.weight(1f),
                            fillWidth = true,
                        )
                    }
                }
            }
        }
    }
}

/** Tab / filter pill used for source switches and navigation-like choices. */
@Composable
fun ChoiceChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    compact: Boolean = false,
) {
    TvClickable(
        onClick = onClick,
        modifier = modifier,
        focusRequester = focusRequester,
    ) { focused ->
        val shape = ChipShape
        val background = when {
            focused -> Palette.RaisedHigh
            selected -> Palette.Accent.copy(alpha = 0.24f)
            else -> Palette.Raised.copy(alpha = 0.72f)
        }
        val borderColor = when {
            focused -> Palette.FocusRing
            selected -> Palette.Accent.copy(alpha = 0.8f)
            else -> Palette.Hairline
        }
        Box(
            modifier = Modifier
                .background(background, shape)
                .border(
                    width = if (focused) 2.dp else 1.dp,
                    color = borderColor,
                    shape = shape,
                )
                .padding(horizontal = if (compact) 12.dp else 16.dp, vertical = if (compact) 8.dp else 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (selected) {
                    Box(Modifier.size(6.dp).background(Palette.AccentHigh, CircleShape))
                }
                Text(
                    text = text,
                    color = if (selected || focused) Palette.Text else Palette.Secondary,
                    style = if (compact) MaterialTheme.typography.bodySmall else MaterialTheme.typography.titleSmall,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * Cover art with a tinted placeholder background. Pass a null [model] to show the placeholder icon.
 */
@Composable
fun CoverImage(
    model: Any?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    iconSize: Dp = 36.dp,
) {
    Box(modifier.background(Palette.Card)) {
        if (model != null) {
            AsyncImage(
                model = model,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(
                imageVector = KawaIcons.ImagePlaceholder,
                contentDescription = null,
                tint = PlaceholderIconTint,
                modifier = Modifier.align(Alignment.Center).size(iconSize),
            )
        }
    }
}

@Composable
internal fun FavoriteHeartBadge(
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    iconSize: Dp = 14.dp,
) {
    Box(
        modifier = modifier
            .size(size)
            .background(Palette.Deep.copy(alpha = 0.72f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = KawaIcons.HeartFilled,
            contentDescription = null,
            tint = Palette.Negative,
            modifier = Modifier.size(iconSize),
        )
    }
}

@Composable
fun PosterCard(
    item: MediaSummary,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    onFocus: ((Boolean) -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    progress: Float? = null,
    width: Dp? = null,
    height: Dp? = null,
    showSourceBadge: Boolean = false,
    showFavoriteBadge: Boolean = true,
) {
    val cardWidth = width ?: 148.dp
    val cardHeight = height ?: 222.dp
    val density = LocalDensity.current
    val widthPx = remember(cardWidth, density) { with(density) { cardWidth.roundToPx() } }
    val heightPx = remember(cardHeight, density) { with(density) { cardHeight.roundToPx() } }
    TvClickable(
        onClick = onClick,
        modifier = modifier.width(cardWidth).height(cardHeight),
        focusRequester = focusRequester,
        onFocusChanged = onFocus ?: FocusChangedNoOp,
        onLongClick = onLongClick,
    ) { focused ->
        val shape = CardShape
        val scale = animateFloatAsState(
            targetValue = if (focused) 1.05f else 1f,
            animationSpec = tween(durationMillis = 140),
            label = "posterFocusScale",
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale.value
                    scaleY = scale.value
                },
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(CardFocusInsetDp.dp)
                    .clip(CardInnerShape)
                    .background(Palette.Card)
                    .border(1.dp, Palette.Hairline, CardInnerShape),
            ) {
                val url = item.poster ?: item.banner
                if (!url.isNullOrBlank()) {
                    CardImage(
                        model = url,
                        contentDescription = item.title,
                        widthPx = widthPx,
                        heightPx = heightPx,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Text(
                        text = item.title,
                        color = Palette.Secondary,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.align(Alignment.Center).padding(12.dp),
                        textAlign = TextAlign.Center,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (progress != null && progress > 0f) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(4.dp)
                            .background(Palette.ImageShade),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(progress.coerceIn(0f, 1f))
                                .height(4.dp)
                                .background(Palette.AccentHigh),
                        )
                    }
                }
                val isFavorite = showFavoriteBadge && Store.isFavorite(item.sourceId, item.id)
                if (isFavorite || showSourceBadge) {
                    Row(
                        modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (isFavorite) FavoriteHeartBadge()
                        if (showSourceBadge) {
                            SourceAvatar(
                                sourceId = item.sourceId,
                                label = sourceName(item.sourceId),
                                size = 24.dp,
                            )
                        }
                    }
                }
            }
            if (focused) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .border(2.5.dp, Palette.FocusRing, shape),
                )
            }
        }
    }
}

/** 16:9 continue-watching tile using the captured in-player frame when available. */
@Composable
fun ContinueCard(
    entry: ProgressEntry,
    onClick: () -> Unit,
    onFocus: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    focusRequester: FocusRequester? = null,
    width: Dp = 288.dp,
    height: Dp = 162.dp,
) {
    val currentOnFocus = rememberUpdatedState(onFocus)
    val focusHandler: (Boolean) -> Unit = remember {
        { focused: Boolean -> if (focused) currentOnFocus.value?.invoke() }
    }
    val density = LocalDensity.current
    val widthPx = remember(width, density) { with(density) { width.roundToPx() } }
    val heightPx = remember(height, density) { with(density) { height.roundToPx() } }
    TvClickable(
        onClick = onClick,
        modifier = Modifier.width(width).height(height),
        focusRequester = focusRequester,
        onFocusChanged = focusHandler,
        onLongClick = onLongClick,
    ) { focused ->
        val shape = CardShape
        val model: Any? = remember(entry.thumbnailPath, entry.banner, entry.poster) {
            entry.thumbnailPath?.let { File(it) } ?: entry.banner ?: entry.poster
        }
        val episodeLine = remember(entry, I18n.effectiveLanguage) {
            buildString {
                entry.season?.let { season ->
                    if (season > 0) append(t("media.season_dot", season)) else append(
                        t("common.movies")
                    )
                }
                entry.episode?.let { append(t("media.episode", it)) }
                if (entry.episode == null) append(kindName(entry.kind))
                val left = (entry.durationMs - entry.positionMs).coerceAtLeast(0)
                if (entry.durationMs > 0) append(
                    t("media.time_left", formatDuration(left))
                )
            }
        }
        val fraction = remember(entry.positionMs, entry.durationMs) {
            if (entry.durationMs > 0) {
                (entry.positionMs.toFloat() / entry.durationMs).coerceIn(0f, 1f)
            } else null
        }
        val continueScale = animateFloatAsState(
            targetValue = if (focused) 1.05f else 1f,
            animationSpec = tween(durationMillis = 140),
            label = "continueFocusScale",
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val s = continueScale.value
                    scaleX = s
                    scaleY = s
                },
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(CardFocusInsetDp.dp)
                    .clip(CardInnerShape)
                    .background(Palette.Card)
                    .border(1.dp, Palette.Hairline, CardInnerShape),
            ) {
                if (model != null) {
                    CardImage(
                        model = model,
                        contentDescription = entry.title,
                        widthPx = widthPx,
                        heightPx = heightPx,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(ContinueScrimBrush)
                )
                Column(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                ) {
                    Text(
                        text = entry.title,
                        color = Palette.Text,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = episodeLine,
                        color = Palette.Secondary,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (fraction != null) {
                    Box(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(4.dp)
                            .background(Palette.Track),
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth(fraction)
                                .height(4.dp)
                                .background(Palette.AccentHigh),
                        )
                    }
                }
                Box(modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)) {
                    SourceAvatar(
                        sourceId = entry.sourceId,
                        label = sourceName(entry.sourceId),
                        size = 24.dp,
                    )
                }
            }
            if (focused) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .border(2.5.dp, Palette.FocusRing, shape),
                )
            }
        }
    }
}

@Composable
fun ProfileAvatar(
    name: String,
    colorIndex: Int,
    seed: String,
    size: Dp,
    modifier: Modifier = Modifier,
    active: Boolean = false,
) {
    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        ProfileAvatarCircle(
            name = name,
            colorIndex = colorIndex,
            seed = seed,
            active = active,
        )
    }
}

/** Square avatar circle that fills its parent's smaller dimension without subcomposition. */
@Composable
internal fun ProfileAvatarCircle(
    name: String,
    colorIndex: Int,
    seed: String,
    active: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val brush = profileBackdropBrush(colorIndex)
    val effectiveSeed = remember(seed, name) { seed.ifBlank { name.ifBlank { "kawa" } } }
    val mascot = remember(effectiveSeed) { MascotAvatars.fromSeed(effectiveSeed) }
    Box(
        modifier = modifier
            .layout { measurable, constraints ->
                // Always draw a true circle, even if the incoming constraints are not square.
                val side = minOf(constraints.maxWidth, constraints.maxHeight).coerceAtLeast(1)
                val placeable = measurable.measure(Constraints.fixed(side, side))
                layout(side, side) { placeable.place(0, 0) }
            }
            .clip(CircleShape)
            .background(brush)
            .then(if (active) Modifier.border(3.dp, Palette.AccentHigh, CircleShape) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        if (mascot != null) {
            Image(
                painter = painterResource(mascot.resId),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            BeamAvatar(
                seed = effectiveSeed,
                modifier = Modifier.fillMaxSize(0.8f),
            )
        }
    }
}

internal fun Modifier.messageBackdrop(horizontal: Dp = 14.dp, vertical: Dp = 8.dp): Modifier =
    background(Palette.Deep.copy(alpha = 0.92f), RoundedCornerShape(10.dp))
        .padding(horizontal = horizontal, vertical = vertical)

@Composable
fun LoadingBox(
    modifier: Modifier = Modifier,
    label: String = t("common.loading"),
    showBackdrop: Boolean = false,
) {
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            modifier = if (showBackdrop) Modifier.messageBackdrop(22.dp, 16.dp) else Modifier,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            CircularProgressIndicator(
                color = Palette.AccentHigh,
                strokeWidth = 2.dp,
                modifier = Modifier.size(30.dp),
            )
            Spacer(Modifier.height(16.dp))
            Text(
                text = label,
                color = Palette.Text,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
fun ErrorBox(
    message: String,
    modifier: Modifier = Modifier,
    onRetry: (() -> Unit)? = null,
    onBack: (() -> Unit)? = null,
    retryLabel: String = t("common.try_again"),
    showBackdrop: Boolean = false,
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        requestFocusNow(focus, attempts = 24)
    }
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = if (showBackdrop) Modifier.padding(12.dp).messageBackdrop(20.dp, 20.dp)
            else Modifier.padding(32.dp),
        ) {
            Text(
                text = t("common.load_failed"),
                color = Palette.Text,
                style = MaterialTheme.typography.titleLarge,
            )
            Text(
                text = message.ifBlank { t("common.unknown_error") },
                color = Palette.Secondary,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (onRetry != null) {
                    PrimaryButton(text = retryLabel, onClick = onRetry, focusRequester = focus)
                }
                if (onBack != null) {
                    SecondaryButton(
                        text = t("common.back"),
                        onClick = onBack,
                        focusRequester = if (onRetry == null) focus else null,
                    )
                }
            }
        }
    }
}

@Composable
fun NoSourcesState(
    onOpenSourcesSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val buttonFocus = remember { FocusRequester() }
    val navFocus = LocalFocusActiveNavTab.current
    val contentReturn = LocalContentFocusReturn.current
    LaunchedEffect(Unit) {
        requestFocusNow(buttonFocus, attempts = 24)
    }
    SideEffect {
        contentReturn?.onReturnFocus = {
            runCatching { buttonFocus.requestFocus() }.getOrDefault(false)
        }
    }
    KawaBackground {
        Box(
            modifier = modifier
                .fillMaxSize()
                .directionKeyHandler { key ->
                    when (key) {
                        Key.DirectionLeft -> {
                            navFocus()
                            true
                        }

                        Key.DirectionRight, Key.DirectionUp, Key.DirectionDown -> true
                        else -> false
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier.widthIn(max = 640.dp).padding(horizontal = 32.dp),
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
                        imageVector = KawaIcons.BrandBilibili,
                        contentDescription = null,
                        tint = Palette.AccentHigh,
                        modifier = Modifier.size(38.dp),
                    )
                }
                Spacer(Modifier.height(22.dp))
                Text(
                    text = t("common.almost_ready"),
                    color = Palette.Text,
                    style = MaterialTheme.typography.headlineMedium,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = t("common.enable_a_source_or_add_a_source_repository_so_kawa_can_load_cont"),
                    color = Palette.Secondary,
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(26.dp))
                PrimaryButton(
                    text = t("common.set_up_sources"),
                    onClick = onOpenSourcesSettings,
                    icon = KawaIcons.ArrowRight,
                    focusRequester = buttonFocus,
                )
            }
        }
    }
}

@Composable
fun HomeErrorState(
    sourceName: String,
    message: String?,
    onRetry: () -> Unit,
    onClearCache: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val retryFocus = remember { FocusRequester() }
    val navFocus = LocalFocusActiveNavTab.current
    val contentReturn = LocalContentFocusReturn.current
    LaunchedEffect(Unit) {
        requestFocusNow(retryFocus, attempts = 24)
    }
    SideEffect {
        contentReturn?.onReturnFocus = {
            runCatching { retryFocus.requestFocus() }.getOrDefault(false)
        }
    }
    KawaBackground {
        Box(
            modifier = modifier
                .fillMaxSize()
                .directionKeyHandler { key ->
                    when (key) {
                        Key.DirectionUp, Key.DirectionDown -> true
                        else -> false
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier.widthIn(max = 640.dp).padding(horizontal = 32.dp),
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
                        imageVector = KawaIcons.AlertTriangle,
                        contentDescription = null,
                        tint = Palette.AccentHigh,
                        modifier = Modifier.size(36.dp),
                    )
                }
                Spacer(Modifier.height(22.dp))
                Text(
                    text = t("home.hoster_down_title"),
                    color = Palette.Text,
                    style = MaterialTheme.typography.headlineMedium,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = t("home.hoster_down_message", sourceName),
                    color = Palette.Secondary,
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                )
                if (!message.isNullOrBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = message,
                        color = Palette.Muted,
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(26.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PrimaryButton(
                        text = t("common.try_again"),
                        onClick = onRetry,
                        focusRequester = retryFocus,
                    )
                    SecondaryButton(
                        text = t("settings.clear_cache"),
                        onClick = onClearCache,
                    )
                }
            }
        }
    }
}

@Composable
fun EmptyBox(message: String, modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(
            text = message,
            color = Palette.Text,
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(32.dp),
        )
    }
}

@Composable
fun MediaActionMenu(
    title: String,
    isMovie: Boolean,
    canRemoveFromContinue: Boolean,
    isFavorite: Boolean,
    onOpenOverview: () -> Unit,
    onToggleFavorite: () -> Unit,
    onRemoveFromContinue: () -> Unit,
    onDismiss: () -> Unit,
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        if (!requestFocusNow(focus, attempts = 24)) {
            requestFocusRetry(focus, attempts = 4, delayMs = 40)
        }
    }
    val dialogShape = RoundedCornerShape(16.dp)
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
                        .clip(dialogShape)
                        .background(Palette.Deep.copy(alpha = 0.97f))
                        .border(1.dp, Palette.HairlineStrong, dialogShape)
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
                    MediaMenuRow(
                        label = if (isMovie) t("detail.movie_overview") else t("detail.series_overview"),
                        icon = KawaIcons.ArrowRight,
                        focusRequester = focus,
                        onClick = onOpenOverview,
                    )
                    MediaMenuRow(
                        label = if (isFavorite) t("favorites.remove") else t("favorites.add"),
                        icon = if (isFavorite) KawaIcons.HeartFilled else KawaIcons.Heart,
                        onClick = onToggleFavorite,
                    )
                    if (canRemoveFromContinue) {
                        MediaMenuRow(
                            label = t("common.remove_from_continue"),
                            icon = KawaIcons.Trash,
                            onClick = onRemoveFromContinue,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MediaMenuRow(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    focusRequester: FocusRequester? = null,
) {
    val shape = RoundedCornerShape(8.dp)
    TvClickable(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        focusRequester = focusRequester,
    ) { focused ->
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
            val trailingIcon = isTrailingArrowIcon(icon)
            if (!trailingIcon) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (focused) Color.White else Palette.Secondary,
                    modifier = Modifier.size(18.dp),
                )
            }
            Text(
                text = label,
                color = if (focused) Palette.Text else Palette.Secondary,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = if (trailingIcon) Modifier.weight(1f) else Modifier,
            )
            if (trailingIcon) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (focused) Color.White else Palette.Secondary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

fun formatTime(ms: Long): String {
    val totalSeconds = (ms / 1000).coerceAtLeast(0)
    val h = totalSeconds / 3600
    val m = (totalSeconds % 3600) / 60
    val s = totalSeconds % 60
    val sec = if (s < 10) "0$s" else s.toString()
    val min = if (m < 10) "0$m" else m.toString()
    return if (h > 0) "$h:$min:$sec" else "$min:$sec"
}

fun formatDuration(durationMs: Long): String = when {
    durationMs <= 0 -> ""
    else -> {
        val totalMinutes = durationMs / 60000
        val h = totalMinutes / 60
        val m = totalMinutes % 60
        if (h > 0) "${h}h ${m}m" else "${m}m"
    }
}
