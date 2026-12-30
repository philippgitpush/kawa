package com.philippgitpush.kawa.ui

import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
internal fun rememberSoftEdgeFade(
    state: LazyListState,
    top: Dp = 30.dp,
    bottom: Dp = 40.dp,
): Modifier {
    val fadeTop = remember(state) {
        derivedStateOf { state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > 0 }
    }
    val fadeBottom = remember(state) {
        derivedStateOf { state.canScrollForward }
    }
    return remember(state, top, bottom) {
        Modifier.scrollSoftEdgeFade(
            top = top,
            bottom = bottom,
            topActive = { fadeTop.value },
            bottomActive = { fadeBottom.value },
        )
    }
}

@Composable
internal fun rememberSoftEdgeFade(
    state: LazyGridState,
    top: Dp = 30.dp,
    bottom: Dp = 40.dp,
): Modifier {
    val fadeTop = remember(state) {
        derivedStateOf { state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > 0 }
    }
    val fadeBottom = remember(state) {
        derivedStateOf { state.canScrollForward }
    }
    return remember(state, top, bottom) {
        Modifier.scrollSoftEdgeFade(
            top = top,
            bottom = bottom,
            topActive = { fadeTop.value },
            bottomActive = { fadeBottom.value },
        )
    }
}

internal fun Modifier.scrollSoftEdgeFade(
    top: Dp,
    bottom: Dp,
    topActive: () -> Boolean,
    bottomActive: () -> Boolean,
): Modifier {
    if (top <= 0.dp && bottom <= 0.dp) return this
    return this
        .graphicsLayer {
            val fade = (top > 0.dp && topActive()) || (bottom > 0.dp && bottomActive())
            compositingStrategy = if (fade) CompositingStrategy.Offscreen else CompositingStrategy.Auto
        }
        .drawWithCache {
            val h = size.height
            val topFull = top.toPx().coerceAtLeast(0f)
            val bottomFull = bottom.toPx().coerceAtLeast(0f)
            val transparent = Color.Black.copy(alpha = 0f)
            val topPx = if (topFull > 0f && topActive()) topFull else 0f
            val bottomPx = if (bottomFull > 0f && bottomActive()) bottomFull else 0f
            val scale = if (topPx + bottomPx > h) h / (topPx + bottomPx) else 1f
            val topHeight = topPx * scale
            val bottomHeight = bottomPx * scale
            val bottomY = h - bottomHeight
            val topBrush = if (topHeight > 0f) Brush.verticalGradient(
                listOf(transparent, Color.Black), endY = topHeight,
            ) else null
            val bottomBrush = if (bottomHeight > 0f) Brush.verticalGradient(
                listOf(Color.Black, transparent), startY = bottomY, endY = h,
            ) else null
            onDrawWithContent {
                drawContent()
                if (h <= 1f) return@onDrawWithContent
                // The center is fully opaque, so only the edge strips need blending.
                if (topBrush != null) drawRect(
                    brush = topBrush, size = size.copy(height = topHeight), blendMode = BlendMode.DstIn,
                )
                if (bottomBrush != null) drawRect(
                    brush = bottomBrush, topLeft = androidx.compose.ui.geometry.Offset(0f, bottomY),
                    size = size.copy(height = bottomHeight), blendMode = BlendMode.DstIn,
                )
            }
        }
}
