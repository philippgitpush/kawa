package com.philippgitpush.kawa.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.philippgitpush.kawa.data.I18n
import com.philippgitpush.kawa.data.MediaDetails
import com.philippgitpush.kawa.data.MediaSummary
import com.philippgitpush.kawa.data.Trailers
import com.philippgitpush.kawa.data.localizeMediaStatus
import com.philippgitpush.kawa.data.t
import java.util.Locale

private val DetailHorizontalScrim = Brush.horizontalGradient(
    0f to Palette.Bg.copy(alpha = 0.97f),
    0.42f to Palette.Bg.copy(alpha = 0.86f),
    0.76f to Palette.Bg.copy(alpha = 0.42f),
    1f to Palette.Bg.copy(alpha = 0.20f),
)

private val DetailVerticalScrim = Brush.verticalGradient(
    0f to Palette.Deep.copy(alpha = 0.50f),
    0.22f to Palette.Bg.copy(alpha = 0.58f),
    0.56f to Palette.Bg.copy(alpha = 0.94f),
    1f to Palette.Deep.copy(alpha = 0.99f),
)

private val MetaChipShape = RoundedCornerShape(6.dp)
private val PosterArtShape = RoundedCornerShape(14.dp)

private data class MetaFact(val text: String, val accent: Boolean = false)

/**
 * Static backdrop and scrims live in their own retained graphics layer so animating the hero
 * content (expand/collapse overview) only redraws the moving content, not the full-screen
 * image + two full-screen gradients every frame.
 */
@Composable
internal fun DetailBackdrop(backdrop: String?) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer(),
    ) {
        if (!backdrop.isNullOrBlank()) {
            AsyncImage(
                model = ImageRequest.Builder(LocalContext.current)
                    .data(backdrop)
                    .crossfade(220)
                    .build(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(DetailHorizontalScrim)
                .background(DetailVerticalScrim)
        )
    }
}

@Composable
internal fun DetailHero(
    details: MediaDetails,
    item: MediaSummary,
    posterModel: String?,
    expanded: Boolean,
    portrait: Boolean,
    handheld: Boolean,
    landscapeCover: Boolean,
) {
    val d = details
    val seasonCount = remember(d.seasons) {
        d.seasons.map { it.number }.filter { it > 0 }.distinct().size
    }
    val metaParts = remember(
        d.isMovie,
        d.year,
        d.rating,
        d.status,
        d.episodeCount,
        d.runtimeMinutes,
        seasonCount,
        I18n.effectiveLanguage,
    ) {
        buildList {
            d.year?.takeIf { it.isNotBlank() }?.let { add(MetaFact(it)) }
            d.rating?.let {
                add(
                    MetaFact(
                        String.format(if (I18n.isEnglish) Locale.US else Locale.GERMANY, "%.1f / 10", it),
                        accent = true
                    )
                )
            }
            d.status?.takeIf { it.isNotBlank() }?.let { add(MetaFact(localizeMediaStatus(it) ?: it)) }
            if (d.isMovie) {
                d.runtimeMinutes?.let { add(MetaFact(t("detail.minutes_short", it))) }
            } else {
                d.episodeCount?.let { add(MetaFact(t("detail.episode_count", it))) }
                if (seasonCount > 1) add(MetaFact(t("detail.season_count", seasonCount)))
                d.runtimeMinutes?.let { add(MetaFact(t("detail.minutes_per_episode", it))) }
            }
        }
    }

    Column(Modifier.fillMaxWidth()) {
        AnimatedVisibility(
            visible = portrait || !expanded,
            enter = fadeIn(tween(180)) + expandVertically(
                animationSpec = tween(260, easing = FastOutSlowInEasing),
                expandFrom = Alignment.Top,
            ),
            exit = fadeOut(tween(140)) + shrinkVertically(
                animationSpec = tween(220, easing = FastOutSlowInEasing),
                shrinkTowards = Alignment.Top,
            ),
        ) {
            Box(
                modifier = Modifier
                    .padding(bottom = 10.dp)
                    .width(if (landscapeCover) 220.dp else 120.dp)
                    .height(if (landscapeCover) 124.dp else 180.dp)
                    .clip(PosterArtShape)
                    .background(Palette.Card)
                    .border(1.dp, Palette.HairlineStrong, PosterArtShape),
            ) {
                CoverImage(
                    model = posterModel,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    iconSize = 32.dp,
                )
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0.62f to Color.Transparent,
                                1f to Palette.Deep.copy(alpha = 0.38f),
                            )
                        ),
                )
            }
        }
        Text(
            text = d.summary.title.ifBlank { item.title },
            color = Palette.Text,
            style = MaterialTheme.typography.headlineLarge.copy(
                fontSize = 32.sp,
                lineHeight = 36.sp,
            ),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
        if (metaParts.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = if (portrait) Modifier.horizontalScroll(rememberScrollState()) else Modifier,
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                metaParts.forEachIndexed { index, part ->
                    if (index > 0) {
                        Box(
                            Modifier
                                .size(3.dp)
                                .clip(CircleShape)
                                .background(Palette.Muted.copy(alpha = 0.75f)),
                        )
                    }
                    Text(
                        text = part.text,
                        color = if (part.accent) Palette.AccentHigh else Palette.Secondary,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontSize = 14.sp,
                            lineHeight = 19.sp,
                            fontWeight = if (part.accent) FontWeight.SemiBold else FontWeight.Medium,
                        ),
                        maxLines = 1,
                    )
                }
            }
        }
        if (d.genres.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            if (portrait || expanded) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    d.genres.forEach { InfoChip(it) }
                }
            } else {
                val genres = remember(d.genres) { d.genres.take(6) }
                val extraGenres = d.genres.size - genres.size
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    genres.forEach { InfoChip(it) }
                    if (extraGenres > 0) InfoChip("+$extraGenres")
                }
            }
        }
        if (!d.overview.isNullOrBlank()) {
            Spacer(Modifier.height(8.dp))
            if (handheld) {
                ExpandableSynopsis(d.overview)
            } else {
                Text(
                    text = d.overview,
                    color = Palette.Secondary,
                    style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 21.sp),
                    maxLines = if (expanded) 12 else 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.fillMaxWidth().animateContentSize(tween(240, easing = FastOutSlowInEasing)),
                )
            }
        }
        AnimatedVisibility(
            visible = portrait || expanded,
            enter = fadeIn(tween(200)) + expandVertically(
                animationSpec = tween(240, easing = FastOutSlowInEasing),
                expandFrom = Alignment.Top,
            ),
            exit = fadeOut(tween(140)) + shrinkVertically(
                animationSpec = tween(200, easing = FastOutSlowInEasing),
                shrinkTowards = Alignment.Top,
            ),
        ) {
            DetailCredits(
                details = d,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}

@Composable
private fun ExpandableSynopsis(text: String) {
    var expanded by remember(text) { mutableStateOf(false) }
    var truncated by remember(text) { mutableStateOf(false) }
    val canToggle = expanded || truncated
    val action = t(if (expanded) "detail.show_less" else "detail.read_more")
    Column(
        Modifier.fillMaxWidth()
            .animateContentSize(tween(240, easing = FastOutSlowInEasing))
            .then(if (canToggle) Modifier.clickable(role = Role.Button, onClickLabel = action) {
                expanded = !expanded
            } else Modifier),
    ) {
        Text(
            text = text,
            color = Palette.Secondary,
            style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 21.sp),
            maxLines = if (expanded) Int.MAX_VALUE else 3,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { if (!expanded) truncated = it.hasVisualOverflow },
        )

    }
}

@Composable
private fun DetailCredits(details: MediaDetails, modifier: Modifier = Modifier) {
    val d = details
    val studio = d.studio?.trim().orEmpty().takeIf { it.isNotEmpty() }
    val originalTitle = d.originalTitle?.trim().orEmpty().takeIf {
        it.isNotEmpty() && !it.equals(d.summary.title, ignoreCase = true)
    }
    val cast = d.cast.take(6)
    if (studio == null && originalTitle == null && cast.isEmpty()) return
    val hasOther = studio != null || originalTitle != null
    Column(modifier.fillMaxWidth()) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(Palette.Hairline),
        )
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
            verticalAlignment = Alignment.Top,
        ) {
            if (studio != null) {
                CreditField(
                    label = "Studio",
                    value = studio,
                    modifier = Modifier.weight(if (hasOther) 0.9f else 1f),
                )
            }
            if (originalTitle != null) {
                CreditField(
                    label = t("detail.original_title"),
                    value = originalTitle,
                    modifier = Modifier.weight(1.1f),
                )
            }
            if (cast.isNotEmpty()) {
                CreditField(
                    label = t("detail.cast"),
                    value = cast.joinToString(", "),
                    modifier = Modifier.weight(if (hasOther) 1.8f else 1f),
                    maxLines = 2,
                )
            }
        }
    }
}

@Composable
private fun CreditField(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    maxLines: Int = 1,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label.uppercase(),
            color = Palette.Muted,
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 10.sp,
                lineHeight = 12.sp,
                letterSpacing = 0.9.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            maxLines = 1,
        )
        Text(
            text = value,
            color = Palette.Text,
            style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp),
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

internal fun openTrailer(context: Context, trailerUrl: String) {
    val videoId = Trailers.youtubeId(trailerUrl)
    if (videoId != null) {
        val watchIntent = Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://www.youtube.com/watch?v=$videoId"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { context.startActivity(watchIntent) }.isSuccess) return
        val appIntent = Intent(Intent.ACTION_VIEW, Uri.parse("vnd.youtube:$videoId"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { context.startActivity(appIntent) }.isSuccess) return
    }
    val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse(trailerUrl))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(webIntent) }
}

@Composable
private fun InfoChip(text: String) {
    Box(
        modifier = Modifier
            .clip(MetaChipShape)
            .background(Palette.Raised.copy(alpha = 0.55f))
            .border(1.dp, Palette.Hairline, MetaChipShape)
            .padding(horizontal = 9.dp, vertical = 4.dp),
    ) {
        Text(
            text = text,
            color = Palette.Secondary,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, lineHeight = 14.sp),
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}
