package com.philippgitpush.kawa.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.philippgitpush.kawa.data.t

private val CategoryShape = RoundedCornerShape(14.dp)

@Composable
internal fun LoadMoreRow(
    loading: Boolean,
    error: String?,
    onLoadMore: () -> Unit,
    focusRequester: FocusRequester? = null,
    onFocusChanged: (Boolean) -> Unit = {},
    onLeft: () -> Unit = {},
    onUp: () -> Unit = {},
) {
    val keyModifier = remember(onLeft, onUp) {
        Modifier.directionKeyHandlerWithRepeat { key, repeat ->
            when (key) {
                Key.DirectionLeft -> {
                    if (repeat == 0) onLeft()
                    true
                }

                Key.DirectionRight -> true
                Key.DirectionUp -> {
                    onUp()
                    true
                }

                Key.DirectionDown -> true
                else -> false
            }
        }
    }
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 8.dp).then(keyModifier),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (error != null) {
            Text(
                text = error,
                color = Palette.Negative,
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
            )
        }
        TvClickable(
            onClick = { if (!loading) onLoadMore() },
            modifier = Modifier.height(46.dp),
            focusRequester = focusRequester,
            onFocusChanged = onFocusChanged,
        ) { focused ->
            val shape = ResultShape
            Row(
                modifier = Modifier
                    .height(46.dp)
                    .clip(shape)
                    .background(if (focused) Palette.RaisedHigh else Palette.Raised.copy(alpha = 0.88f))
                    .border(
                        width = if (focused) 2.dp else 1.dp,
                        color = if (focused) Palette.FocusRing else Palette.HairlineStrong,
                        shape = shape,
                    )
                    .padding(horizontal = 22.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (loading) {
                    CircularProgressIndicator(
                        color = Palette.AccentHigh,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Text(
                    text = when {
                        loading -> t("search.loading_more")
                        error != null -> t("common.try_again")
                        else -> t("search.load_more")
                    },
                    color = Palette.Text,
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

@Composable
internal fun rememberGenreEdgeFade(
    state: LazyGridState,
    top: Dp = 24.dp,
    bottom: Dp = 36.dp,
): Modifier {
    val background = KawaTheme.colors.background
    val fadeTop = remember(state) {
        derivedStateOf { state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > 0 }
    }
    val fadeBottom = remember(state) {
        derivedStateOf { state.canScrollForward }
    }
    return remember(state, background, top, bottom) {
        Modifier.drawWithContent {
            drawContent()
            val h = size.height
            if (h <= 1f) return@drawWithContent
            val topPx = if (fadeTop.value) top.toPx().coerceAtMost(h) else 0f
            val bottomPx = if (fadeBottom.value) bottom.toPx().coerceAtMost(h) else 0f
            if (topPx > 0f) {
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(background, background.copy(alpha = 0f)),
                        startY = 0f,
                        endY = topPx,
                    ),
                    topLeft = Offset.Zero,
                    size = Size(size.width, topPx),
                )
            }
            if (bottomPx > 0f) {
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(background.copy(alpha = 0f), background),
                        startY = h - bottomPx,
                        endY = h,
                    ),
                    topLeft = Offset(0f, h - bottomPx),
                    size = Size(size.width, bottomPx),
                )
            }
        }
    }
}

@Composable
internal fun CategoryTile(
    name: String,
    compact: Boolean,
    onClick: () -> Unit,
    focusRequester: FocusRequester?,
    onFocus: (() -> Unit)? = null,
) {
    val brush = remember(name) {
        val color = tagColor(name)
        Brush.linearGradient(listOf(color, color.copy(alpha = 0.76f)))
    }
    val focusChanged: (Boolean) -> Unit = remember(onFocus) {
        { focused -> if (focused) onFocus?.invoke() }
    }
    TvClickable(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().height(if (compact) 64.dp else 84.dp),
        focusRequester = focusRequester,
        onFocusChanged = focusChanged,
    ) { focused ->
        val scale = animateFloatAsState(if (focused) 1.025f else 1f, tween(110), label = "genreScale")
        val shape = CategoryShape
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale.value
                    scaleY = scale.value
                }
                .clip(shape)
                .background(brush)
                .border(
                    width = if (focused) 3.dp else 1.dp,
                    color = if (focused) Palette.FocusRing else Color.White.copy(alpha = 0.14f),
                    shape = shape,
                )
                .padding(horizontal = if (compact) 8.dp else 18.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = name,
                color = Color.White,
                style = if (compact) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = if (compact) 2 else 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }
}
