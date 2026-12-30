package com.philippgitpush.kawa.ui

import android.content.Context
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import coil3.BitmapImage
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.philippgitpush.kawa.data.I18n
import com.philippgitpush.kawa.data.MediaSummary
import com.philippgitpush.kawa.data.ProgressEntry
import com.philippgitpush.kawa.data.Store
import com.philippgitpush.kawa.data.t
import java.io.File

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

private const val CardCornerRadiusDp = 10f
private const val CardFocusInsetDp = 4f

private val CardShape = RoundedCornerShape(CardCornerRadiusDp.dp)

// Concentric corners: inner radius = outer radius - inset, so the gap between the focus
// ring and the artwork stays visually even around the curve instead of ballooning at corners.
private val CardInnerShape = RoundedCornerShape((CardCornerRadiusDp - CardFocusInsetDp).dp)

internal val CoverPlaceholderBrush = Brush.linearGradient(listOf(KawaDarkColors.surfaceRaised, KawaDarkColors.surface))

private val ContinueScrimBrush = Brush.verticalGradient(
    0.45f to Color.Transparent,
    1f to KawaDarkColors.window.copy(alpha = 0.92f),
)

private val PlaceholderIconTint = Color.White.copy(alpha = 0.30f)
private val FocusChangedNoOp: (Boolean) -> Unit = {}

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
