package com.philippgitpush.kawa.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.State
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.philippgitpush.kawa.data.Profile
import com.philippgitpush.kawa.data.Sources
import com.philippgitpush.kawa.data.t

/** Collapsed width of the left navigation rail (icons only). */
internal val NavRailCollapsedWidth = 84.dp

/** Width the navigation rail animates to while it holds focus (icons + labels). */
internal val NavRailExpandedWidth = 252.dp

@Composable
internal fun NavRail(
    activeTab: Tab,
    profile: Profile,
    activeSourceId: String,
    expanded: Boolean,
    width: State<Dp>,
    homeTabFocus: FocusRequester,
    favoritesTabFocus: FocusRequester,
    searchTabFocus: FocusRequester,
    settingsTabFocus: FocusRequester,
    onExpandedChange: (Boolean) -> Unit,
    onTab: (Tab) -> Unit,
    onSourceClick: () -> Unit,
    onProfileClick: () -> Unit,
    onFocusContent: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val labelAlpha = animateFloatAsState(
        targetValue = if (expanded) 1f else 0f,
        animationSpec = tween(durationMillis = 160),
        label = "navLabelAlpha",
    )
    Box(
        modifier = modifier
            .fillMaxHeight()
            .clipToBounds()
            .background(KawaTheme.colors.window)
            // Measure the rail content once at its expanded width so the open/close animation
            // only changes the clip bounds instead of re-measuring every label each frame.
            .layout { measurable, constraints ->
                val w = width.value.roundToPx()
                    .coerceIn(constraints.minWidth, constraints.maxWidth)
                val maxW = if (constraints.hasBoundedWidth) constraints.maxWidth else w
                val innerW = NavRailExpandedWidth.roundToPx()
                    .coerceAtMost(maxW)
                    .coerceAtLeast(w)
                val placeable = measurable.measure(
                    Constraints(
                        minWidth = innerW,
                        maxWidth = innerW,
                        minHeight = constraints.minHeight,
                        maxHeight = constraints.maxHeight,
                    )
                )
                layout(w, placeable.height) { placeable.place(0, 0) }
            }
            .onFocusChanged { onExpandedChange(it.hasFocus) }
            .directionKeyHandler { key ->
                when (key) {
                    // Stay inside the rail on left; move back to the active screen on right.
                    Key.DirectionLeft -> true
                    Key.DirectionRight -> {
                        onFocusContent()
                        true
                    }

                    else -> false
                }
            },
    ) {
        NavRailContent(
            activeTab = activeTab,
            profile = profile,
            activeSourceId = activeSourceId,
            expanded = expanded,
            onExpandedChange = onExpandedChange,
            labelAlpha = labelAlpha,
            railWidth = width,
            homeTabFocus = homeTabFocus,
            favoritesTabFocus = favoritesTabFocus,
            searchTabFocus = searchTabFocus,
            settingsTabFocus = settingsTabFocus,
            onTab = onTab,
            onSourceClick = onSourceClick,
            onProfileClick = onProfileClick,
        )
    }
}

@Composable
private fun NavRailContent(
    activeTab: Tab,
    profile: Profile,
    activeSourceId: String,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    labelAlpha: State<Float>,
    railWidth: State<Dp>,
    homeTabFocus: FocusRequester,
    favoritesTabFocus: FocusRequester,
    searchTabFocus: FocusRequester,
    settingsTabFocus: FocusRequester,
    onTab: (Tab) -> Unit,
    onSourceClick: () -> Unit,
    onProfileClick: () -> Unit,
) {
    val profileFocus = remember { FocusRequester() }
    val sourceFocus = remember { FocusRequester() }
    val sourceRevision = Sources.revision
    val touchAction: (() -> Unit) -> () -> Unit = { action ->
        {
            if (expanded) action() else onExpandedChange(true)
        }
    }
    val activeSource = remember(activeSourceId, sourceRevision) {
        Sources.byId(activeSourceId)?.takeIf { Sources.isEnabled(it.id) } ?: Sources.enabled.firstOrNull()
    }
    val sourceAvailable = activeSource != null
    fun focus(req: FocusRequester): Boolean =
        runCatching { req.requestFocus() }.getOrDefault(false)

    fun handleNavKey(item: Int, key: Key): Boolean {
        // 0 profile, 1 home, 2 favorites, 3 search, 4 settings, 5 source.
        // Walk the rail strictly in visual order; stop at both ends.
        val target = when (key) {
            Key.DirectionUp -> when (item) {
                0 -> null
                1 -> profileFocus
                2 -> homeTabFocus
                3 -> favoritesTabFocus
                4 -> searchTabFocus
                else -> settingsTabFocus
            }

            Key.DirectionDown -> when (item) {
                0 -> homeTabFocus
                1 -> favoritesTabFocus
                2 -> searchTabFocus
                3 -> settingsTabFocus
                4 -> if (sourceAvailable) sourceFocus else null
                else -> null
            }

            else -> return false
        }
        if (target != null) focus(target)
        return true
    }
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(22.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .directionKeyHandler { key -> handleNavKey(0, key) }
        ) {
            ProfileNavItem(
                profile = profile,
                labelAlpha = labelAlpha,
                railWidth = railWidth,
                focusRequester = profileFocus,
                onClick = onProfileClick,
                touchClick = touchAction(onProfileClick),
            )
        }
        Spacer(Modifier.weight(1f))
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .directionKeyHandler { key -> handleNavKey(1, key) }
            ) {
                NavItem(
                    KawaIcons.Home, t("nav.home"), activeTab == Tab.HOME, labelAlpha, railWidth,
                    focusRequester = homeTabFocus,
                    touchClick = touchAction({ onTab(Tab.HOME) }),
                ) { onTab(Tab.HOME) }
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .directionKeyHandler { key -> handleNavKey(2, key) }
            ) {
                NavItem(
                    KawaIcons.Heart, t("nav.favorites"), activeTab == Tab.FAVORITES, labelAlpha, railWidth,
                    focusRequester = favoritesTabFocus,
                    touchClick = touchAction({ onTab(Tab.FAVORITES) }),
                ) { onTab(Tab.FAVORITES) }
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .directionKeyHandler { key -> handleNavKey(3, key) }
            ) {
                NavItem(
                    KawaIcons.Search, t("nav.search"), activeTab == Tab.SEARCH, labelAlpha, railWidth,
                    focusRequester = searchTabFocus,
                    touchClick = touchAction({ onTab(Tab.SEARCH) }),
                ) { onTab(Tab.SEARCH) }
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .directionKeyHandler { key -> handleNavKey(4, key) }
            ) {
                NavItem(
                    KawaIcons.Settings, t("nav.settings"), activeTab == Tab.SETTINGS, labelAlpha, railWidth,
                    focusRequester = settingsTabFocus,
                    touchClick = touchAction({ onTab(Tab.SETTINGS) }),
                ) { onTab(Tab.SETTINGS) }
            }
        }
        Spacer(Modifier.weight(1f))
        if (activeSource != null) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .directionKeyHandler { key -> handleNavKey(5, key) }
            ) {
                SourceBadge(
                    sourceId = activeSource.id,
                    label = activeSource.displayName,
                    labelAlpha = labelAlpha,
                    railWidth = railWidth,
                    focusRequester = sourceFocus,
                    onClick = onSourceClick,
                    touchClick = touchAction(onSourceClick),
                )
            }
        } else {
            Spacer(Modifier.height(52.dp))
        }
        Spacer(Modifier.height(23.dp))
    }
}

/** Animated label shown next to a nav icon when the rail is expanded. */
@Composable
private fun NavLabel(text: String, alpha: State<Float>, modifier: Modifier = Modifier) {
    Box(modifier = modifier.clipToBounds()) {
        Text(
            text = text,
            color = KawaTheme.colors.text,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Clip,
            modifier = Modifier.graphicsLayer {
                val value = alpha.value
                this.alpha = value
                translationX = (1f - value) * -12.dp.toPx()
            },
        )
    }
}

/** Trailing affordance shown with the expanded label for selectable nav entries. */
@Composable
private fun NavSelectorIcon(alpha: State<Float>, modifier: Modifier = Modifier) {
    Box(modifier = modifier.clipToBounds()) {
        Icon(
            imageVector = KawaIcons.Selector,
            contentDescription = null,
            tint = KawaTheme.colors.textSecondary,
            modifier = Modifier
                .size(16.dp)
                .graphicsLayer {
                    val value = alpha.value
                    this.alpha = value
                    translationX = (1f - value) * -8.dp.toPx()
                },
        )
    }
}

/**
 * Draws the nav item's pill at the rail's current width so the background and focus ring always
 * keep their rounded ends while the rail animates; the content is clipped to the pill so labels
 * reveal cleanly instead of bleeding past its edge.
 */
private fun Modifier.navPill(
    railWidth: State<Dp>,
    background: Color,
    showFocusBorder: Boolean,
): Modifier = drawWithContent {
    val pillWidth = (railWidth.value.toPx() - 32.dp.toPx()).coerceIn(0f, size.width)
    val radius = 12.dp.toPx()
    if (background != Color.Transparent && pillWidth > 0f) {
        drawRoundRect(
            color = background,
            topLeft = Offset.Zero,
            size = Size(pillWidth, size.height),
            cornerRadius = CornerRadius(radius),
        )
    }
    if (pillWidth > 0f) {
        val path = Path().apply {
            addRoundRect(
                RoundRect(
                    rect = Rect(0f, 0f, pillWidth, size.height),
                    cornerRadius = CornerRadius(radius),
                )
            )
        }
        clipPath(path) { this@drawWithContent.drawContent() }
    }
    if (showFocusBorder && pillWidth > 0f) {
        val stroke = 2.dp.toPx()
        val inset = stroke / 2f
        drawRoundRect(
            color = KawaDarkColors.focusRing,
            topLeft = Offset(inset, inset),
            size = Size(
                (pillWidth - stroke).coerceAtLeast(0f),
                (size.height - stroke).coerceAtLeast(0f),
            ),
            cornerRadius = CornerRadius((radius - inset).coerceAtLeast(0f)),
            style = Stroke(width = stroke),
        )
    }
}

@Composable
private fun ProfileNavItem(
    profile: Profile,
    labelAlpha: State<Float>,
    railWidth: State<Dp>,
    focusRequester: FocusRequester? = null,
    touchClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    TvClickable(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(52.dp),
        focusRequester = focusRequester,
        touchClick = touchClick,
    ) { focused ->
        Row(
            modifier = Modifier
                .fillMaxSize()
                .navPill(
                    railWidth = railWidth,
                    background = if (focused) KawaTheme.colors.surfaceFocused else Color.Transparent,
                    showFocusBorder = focused,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.width(52.dp).fillMaxHeight(), contentAlignment = Alignment.Center) {
                ProfileAvatar(
                    name = profile.name,
                    colorIndex = profile.color,
                    seed = profile.avatarSeed,
                    size = 38.dp,
                )
            }
            NavLabel(profile.name, labelAlpha, Modifier.weight(1f))
            NavSelectorIcon(labelAlpha, Modifier.padding(end = 10.dp))
        }
    }
}

@Composable
private fun SourceBadge(
    sourceId: String,
    label: String,
    labelAlpha: State<Float>,
    railWidth: State<Dp>,
    focusRequester: FocusRequester? = null,
    touchClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    TvClickable(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(52.dp),
        focusRequester = focusRequester,
        touchClick = touchClick,
    ) { focused ->
        Row(
            modifier = Modifier
                .fillMaxSize()
                .navPill(
                    railWidth = railWidth,
                    background = if (focused) KawaTheme.colors.surfaceFocused else Color.Transparent,
                    showFocusBorder = focused,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.width(52.dp).fillMaxHeight(), contentAlignment = Alignment.Center) {
                SourceAvatar(sourceId = sourceId, label = label, size = 38.dp)
            }
            NavLabel(label, labelAlpha, Modifier.weight(1f))
            NavSelectorIcon(labelAlpha, Modifier.padding(end = 10.dp))
        }
    }
}

@Composable
private fun NavItem(
    icon: ImageVector,
    label: String,
    active: Boolean,
    labelAlpha: State<Float>,
    railWidth: State<Dp>,
    focusRequester: FocusRequester? = null,
    touchClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    TvClickable(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(52.dp),
        focusRequester = focusRequester,
        touchClick = touchClick,
    ) { focused ->
        val colors = KawaTheme.colors
        Row(
            modifier = Modifier
                .fillMaxSize()
                .navPill(
                    railWidth = railWidth,
                    background = when {
                        focused -> colors.surfaceFocused
                        active -> colors.accent.copy(alpha = 0.16f)
                        else -> Color.Transparent
                    },
                    showFocusBorder = focused,
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.width(52.dp).fillMaxHeight(), contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = when {
                        active -> colors.accentBright
                        focused -> colors.text
                        else -> colors.textSecondary
                    },
                    modifier = Modifier.size(24.dp),
                )
            }
            NavLabel(label, labelAlpha, Modifier.weight(1f))
        }
    }
}
