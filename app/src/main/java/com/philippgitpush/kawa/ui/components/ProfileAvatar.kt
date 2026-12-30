package com.philippgitpush.kawa.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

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
