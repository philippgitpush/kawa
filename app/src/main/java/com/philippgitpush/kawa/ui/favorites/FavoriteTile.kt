package com.philippgitpush.kawa.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.style.TextOverflow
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
        Column(Modifier.width(cardWidth)) {
            PosterCard(
                item = item,
                onClick = itemClick,
                modifier = Modifier,
                focusRequester = focusRequester,
                onFocus = itemFocus,
                onLongClick = itemLongClick,
                width = cardWidth,
                height = cardHeight,
                showSourceBadge = true,
                showFavoriteBadge = false,
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = item.title,
                color = Palette.Secondary,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp),
            )
        }
    }
}
