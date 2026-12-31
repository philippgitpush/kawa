package com.philippgitpush.kawa.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal val Typography.browseHeading get() = titleLarge

/**
 * Browse sizing scales with the display's longer edge in dp rather than raw pixels, so
 * portrait and landscape rotation keep the same scale and 1080p, tablet and 4K displays
 * keep a similar number of covers on screen. Small screens keep the original compact
 * baseline; very large displays clamp at [MaxDisplayScale].
 */
internal data class BrowseLayout(
    val portrait: Boolean,
    val longestEdgeDp: Dp = ReferenceWidth,
) {
    private val displayScale: Float =
        (longestEdgeDp.value / ReferenceWidth.value).coerceIn(1f, MaxDisplayScale)

    val gutter = (if (portrait) 16.dp else 40.dp) * displayScale
    val headingTop = if (portrait) 12.dp else 22.dp
    val headingGap = if (portrait) 12.dp else 16.dp
    val cardGap = (if (portrait) 12.dp else 16.dp) * displayScale
    val rowPadding = PaddingValues(horizontal = gutter, vertical = 4.dp)
    val rowArrangement = Arrangement.spacedBy(cardGap)
    val rowHeadingPadding = if (portrait) 8.dp else 10.dp
    val continueWidth = (if (portrait) 240.dp else 288.dp) * displayScale
    val continueHeight = continueWidth * (9f / 16f)

    fun coverWidth(landscape: Boolean): Dp = when {
        landscape && portrait -> 200.dp * displayScale
        landscape -> 220.dp * displayScale
        portrait -> 128.dp * displayScale
        else -> 148.dp * displayScale
    }

    /** Minimum card width used to derive grid columns for Search and Favorites. */
    fun gridMinCardWidth(landscape: Boolean): Dp =
        (if (landscape) 220.dp else 128.dp) * displayScale

    companion object {
        private val ReferenceWidth = 1000.dp
        private const val MaxDisplayScale = 2f

        fun forScreen(portrait: Boolean, longestEdgeDp: Dp = ReferenceWidth) =
            BrowseLayout(portrait, longestEdgeDp)

        val focusMargin = 16.dp
        val gridRowGap = 16.dp
        val gridBottom = 24.dp

        // A centered 1.05x card grows by 2.5% on each edge, plus the focus outline.
        fun focusInset(size: Dp) = size * 0.025f + 2.dp
    }
}

@Composable
internal fun rememberBrowseLayout(portrait: Boolean): BrowseLayout {
    val configuration = LocalConfiguration.current
    val longestEdgeDp = maxOf(configuration.screenWidthDp, configuration.screenHeightDp).dp
    return remember(portrait, longestEdgeDp) { BrowseLayout.forScreen(portrait, longestEdgeDp) }
}
