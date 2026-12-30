package com.philippgitpush.kawa.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import coil3.compose.AsyncImage
import com.philippgitpush.kawa.data.Sources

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
