package com.philippgitpush.kawa.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.philippgitpush.kawa.data.I18n
import com.philippgitpush.kawa.data.SourceRepoStatus
import com.philippgitpush.kawa.data.t
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal data class RepoToast(val id: Long, val message: String, val error: Boolean)

@Composable
internal fun RepoToastPill(toast: RepoToast) {
    val shape = RoundedCornerShape(10.dp)
    val accent = if (toast.error) Palette.Negative else Palette.Positive
    Row(
        modifier = Modifier
            .widthIn(max = 460.dp)
            .clip(shape)
            .background(Palette.Deep.copy(alpha = 0.97f))
            .border(
                width = 1.dp,
                color = if (toast.error) Palette.Negative.copy(alpha = 0.55f) else Palette.HairlineStrong,
                shape = shape,
            )
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = if (toast.error) KawaIcons.AlertTriangle else KawaIcons.Check,
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = toast.message,
            color = Palette.Text,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun RepoCard(
    repo: SourceRepoStatus,
    refreshing: Boolean,
    onRefresh: () -> Unit,
    onRemove: () -> Unit,
    stacked: Boolean = false,
    modifier: Modifier = Modifier,
    refreshModifier: Modifier = Modifier,
    removeModifier: Modifier = Modifier,
    refreshFocusRequester: FocusRequester? = null,
    removeFocusRequester: FocusRequester? = null,
    onRefreshFocusChanged: (Boolean) -> Unit = {},
    onRemoveFocusChanged: (Boolean) -> Unit = {},
) {
    val shape = RoundedCornerShape(10.dp)
    var cardFocused by remember { mutableStateOf(false) }
    val marquee = Modifier.basicMarquee(
        iterations = if (isHandheld() || cardFocused) Int.MAX_VALUE else 0,
        repeatDelayMillis = 1400,
        initialDelayMillis = 600,
        velocity = 32.dp,
    )
    val cardModifier = modifier
        .fillMaxWidth()
        .clip(shape)
        .background(Palette.Card)
        .border(1.dp, Palette.Hairline, shape)
        .onFocusChanged { cardFocused = it.hasFocus }
        .padding(horizontal = 16.dp, vertical = 12.dp)
    val details: @Composable (Modifier) -> Unit = { detailsModifier ->
        Column(detailsModifier) {
            Text(
                text = if (repo.version != null) t("repo.name_version", repo.name, repo.version) else repo.name,
                color = Palette.Text,
                style = MaterialTheme.typography.titleMedium,
                maxLines = if (stacked) 2 else 1,
                softWrap = stacked,
                overflow = if (stacked) TextOverflow.Ellipsis else TextOverflow.Clip,
                modifier = if (stacked) Modifier else marquee,
            )
            Text(
                text = repo.url,
                color = Palette.Muted,
                style = MaterialTheme.typography.bodySmall,
                maxLines = if (stacked) 2 else 1,
                softWrap = stacked,
                overflow = if (stacked) TextOverflow.Ellipsis else TextOverflow.Clip,
                modifier = if (stacked) Modifier else marquee,
            )
            if (repo.fetchedAt != null) {
                Text(
                    text = t("repo.last_loaded", formatFetchedAt(repo.fetchedAt)),
                    color = Palette.Muted,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (repo.error != null) {
                Text(
                    text = repo.error,
                    color = Palette.Negative,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
    val actions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {
        // Stay focusable while busy so focus is not dropped; callbacks ignore activation.
        SecondaryButton(
            text = t("repo.refresh"),
            enabled = true,
            loading = refreshing,
            onClick = onRefresh,
            modifier = if (stacked) refreshModifier.weight(1f) else refreshModifier,
            contentPaddingHorizontal = if (stacked) 8.dp else 22.dp,
            height = if (stacked) 48.dp else 46.dp,
            fillWidth = stacked,
            focusRequester = refreshFocusRequester,
            onFocusChanged = onRefreshFocusChanged,
        )
        SecondaryButton(
            text = t("repo.delete_repo"),
            icon = KawaIcons.Trash,
            enabled = true,
            destructive = true,
            onClick = onRemove,
            modifier = if (stacked) removeModifier.weight(1f) else removeModifier,
            contentPaddingHorizontal = if (stacked) 8.dp else 22.dp,
            height = if (stacked) 48.dp else 46.dp,
            fillWidth = stacked,
            focusRequester = removeFocusRequester,
            onFocusChanged = onRemoveFocusChanged,
        )
    }
    if (stacked) {
        Column(cardModifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            details(Modifier.fillMaxWidth())
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), content = actions)
        }
    } else {
        Row(
            cardModifier,
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            details(Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), content = actions)
        }
    }
}

private fun formatFetchedAt(timestamp: Long): String {
    val diff = (System.currentTimeMillis() - timestamp).coerceAtLeast(0L)
    return when {
        diff < 60_000L -> t("repo.just_now")
        diff < 3_600_000L -> t("repo.minutes_ago", diff / 60_000L)
        diff < 86_400_000L -> t("repo.hours_ago", diff / 3_600_000L)
        diff < 7 * 86_400_000L -> {
            val days = diff / 86_400_000L
            if (days == 1L) t("repo.days_ago_one") else t("repo.days_ago", days)
        }

        else -> SimpleDateFormat(
            if (I18n.isEnglish) "MM/dd/yyyy" else "dd.MM.yyyy",
            if (I18n.isEnglish) Locale.US else Locale.GERMANY
        ).format(Date(timestamp))
    }
}
