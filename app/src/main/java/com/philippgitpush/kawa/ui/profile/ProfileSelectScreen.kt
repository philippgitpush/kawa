package com.philippgitpush.kawa.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.philippgitpush.kawa.R
import com.philippgitpush.kawa.data.Profile
import com.philippgitpush.kawa.data.t

private val ProfileTileScaleSpec = tween<Float>(130)

private class ProfileFocusHolder(var id: Long)

private const val AddProfileFocusId = -1L

@Composable
fun ProfileSelectScreen(
    profiles: List<Profile>,
    activeProfileId: Long,
    onSelect: (Profile) -> Unit,
    onCreate: (String, String, Int) -> Unit,
    onBack: (() -> Unit)? = null,
) {
    var creating by remember { mutableStateOf(false) }
    val tileFocus = remember { mutableMapOf<Long, FocusRequester>() }
    val addFocus = remember { FocusRequester() }
    fun requesterFor(id: Long): FocusRequester = tileFocus.getOrPut(id) { FocusRequester() }
    val focusTarget = remember { ProfileFocusHolder(activeProfileId) }
    val rowScroll = rememberScrollState()

    BackHandler(enabled = creating) {
        creating = false
    }

    // Only focus on entry/restore (not on profile list changes) so adding/removing a profile
    // never steals focus from the user while they are navigating the row.
    LaunchedEffect(creating) {
        if (!creating) {
            val desired = focusTarget.id.takeIf { id ->
                id == AddProfileFocusId || profiles.any { it.id == id }
            }
                ?: profiles.firstOrNull { it.id == activeProfileId }?.id
                ?: profiles.firstOrNull()?.id
                ?: AddProfileFocusId
            focusTarget.id = desired
            val requester = if (desired == AddProfileFocusId) addFocus else requesterFor(desired)
            requestFocusNow(requester)
        }
    }

    KawaBackground {
        Box(Modifier.fillMaxSize()) {
            if (!creating) {
                Image(
                    painter = painterResource(R.drawable.kawa_logo),
                    contentDescription = "Kawa",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(36.dp)
                        .height(34.dp)
                        .width(101.dp),
                )
            }
            if (creating) {
                ProfileEditorScreen(
                    title = t("profile.new"),
                    initialName = "",
                    initialSeed = "",
                    initialColor = profiles.size % ProfileBackdrops.size,
                    saveLabel = t("profile.create"),
                    onSave = { name, seed, color -> onCreate(name, seed, color) },
                )
            } else {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = t("profile.who_is_watching"),
                        color = Palette.Text,
                        style = MaterialTheme.typography.headlineLarge.copy(fontSize = 42.sp),
                        modifier = Modifier.padding(horizontal = 48.dp),
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(56.dp))
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .horizontalScroll(rowScroll)
                                .widthIn(min = maxWidth),
                            horizontalArrangement = Arrangement.spacedBy(36.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.Top,
                        ) {
                            // 12dp + 36dp spacing = the row's 48dp resting inset, while scrolled
                            // content runs edge to edge and clips at the screen boundary.
                            Spacer(Modifier.width(12.dp))
                            profiles.forEach { profile ->
                                ProfileTile(
                                    profile = profile,
                                    active = profile.id == activeProfileId,
                                    focusRequester = requesterFor(profile.id),
                                    onClick = { onSelect(profile) },
                                    onFocus = { focusTarget.id = profile.id },
                                )
                            }
                            AddProfileTile(
                                onClick = { creating = true },
                                onFocus = { focusTarget.id = AddProfileFocusId },
                                focusRequester = addFocus,
                            )
                            Spacer(Modifier.width(12.dp))
                        }
                    }
                    if (onBack != null) {
                        Spacer(Modifier.height(56.dp))
                        SecondaryButton(text = t("common.back"), onClick = onBack)
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfileTile(
    profile: Profile,
    active: Boolean,
    focusRequester: FocusRequester?,
    onClick: () -> Unit,
    onFocus: () -> Unit,
) {
    TvClickable(
        onClick = onClick,
        focusRequester = focusRequester,
        onFocusChanged = { if (it) onFocus() },
    ) { focused ->
        val scale = animateFloatAsState(if (focused) 1.07f else 1f, ProfileTileScaleSpec, label = "profileScale")
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.width(160.dp),
        ) {
            Box(
                modifier = Modifier
                    .graphicsLayer {
                        scaleX = scale.value
                        scaleY = scale.value
                    }
                    .clip(CircleShape)
                    .then(
                        if (focused) Modifier.border(4.dp, Palette.FocusRing, CircleShape)
                        else if (active) Modifier.border(3.dp, Palette.AccentHigh, CircleShape)
                        else Modifier.border(2.dp, Color.Transparent, CircleShape)
                    )
                    .padding(6.dp),
            ) {
                ProfileAvatar(
                    name = profile.name,
                    colorIndex = profile.color,
                    seed = profile.avatarSeed,
                    size = 132.dp,
                )
            }
            Spacer(Modifier.height(14.dp))
            Text(
                text = profile.name,
                color = if (focused || active) Palette.Text else Palette.Secondary,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun AddProfileTile(
    onClick: () -> Unit,
    onFocus: () -> Unit,
    focusRequester: FocusRequester? = null,
) {
    TvClickable(
        onClick = onClick,
        focusRequester = focusRequester,
        onFocusChanged = { if (it) onFocus() },
    ) { focused ->
        val scale = animateFloatAsState(if (focused) 1.07f else 1f, ProfileTileScaleSpec, label = "addProfileScale")
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.width(160.dp),
        ) {
            Box(
                modifier = Modifier
                    .graphicsLayer {
                        scaleX = scale.value
                        scaleY = scale.value
                    }
                    .size(144.dp)
                    .clip(CircleShape)
                    .background(if (focused) Palette.RaisedHigh else Palette.Raised.copy(alpha = 0.6f))
                    .border(
                        width = if (focused) 3.dp else 2.dp,
                        color = if (focused) Palette.FocusRing else Palette.HairlineStrong,
                        shape = CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = KawaIcons.Plus,
                    contentDescription = null,
                    tint = if (focused) Palette.Text else Palette.Secondary,
                    modifier = Modifier.size(44.dp),
                )
            }
            Spacer(Modifier.height(14.dp))
            Text(
                text = t("profile.add"),
                color = if (focused) Palette.Text else Palette.Secondary,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
            )
        }
    }
}
