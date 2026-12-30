package com.philippgitpush.kawa.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.philippgitpush.kawa.data.MediaSummary

@Composable
internal fun FavoriteTile(
    item: MediaSummary,
    modifier: Modifier,
    cardWidth: Dp,
    cardHeight: Dp,
    focusRequester: FocusRequester,
    itemClick: () -> Unit,
    itemLongClick: () -> Unit,
    itemFocus: (Boolean) -> Unit,
) {
    Box(modifier) {
        PosterTile(
            item = item,
            cardWidth = cardWidth,
            cardHeight = cardHeight,
            focusRequester = focusRequester,
            itemClick = itemClick,
            itemLongClick = itemLongClick,
            itemFocus = itemFocus,
            showSourceBadge = true,
            showFavoriteBadge = false,
            fitWithBackdrop = isLandscapeCover(item.sourceId),
        )
    }
}
