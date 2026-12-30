package com.philippgitpush.kawa.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.philippgitpush.kawa.data.Profile
import com.philippgitpush.kawa.data.Sources
import com.philippgitpush.kawa.data.t

internal fun floatsOverDock(
    useBottomNavigation: Boolean,
    settings: Boolean,
    preview: Boolean,
): Boolean = useBottomNavigation && (!settings || preview)

@Composable
internal fun MobileBottomNavigation(
    modifier: Modifier,
    floating: Boolean,
    activeTab: Tab,
    profile: Profile,
    activeSourceId: String,
    onTab: (Tab) -> Unit,
    onSourceClick: () -> Unit,
    onProfileClick: () -> Unit,
) {
    val colors = KawaTheme.colors
    val sourceRevision = Sources.revision
    val source = remember(activeSourceId, sourceRevision) {
        Sources.byId(activeSourceId)?.takeIf { Sources.isEnabled(it.id) } ?: Sources.enabled.firstOrNull()
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    0f to colors.window.copy(alpha = 0f),
                    0.35f to colors.window.copy(alpha = 0.18f),
                    0.68f to colors.window.copy(alpha = 0.82f),
                    0.86f to colors.window,
                ),
            )
            .navigationBarsPadding()
            .padding(start = 16.dp, end = 16.dp, top = if (floating) 48.dp else 8.dp, bottom = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.widthIn(max = 360.dp).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        ) {
            MobileSwitcher(
                label = t("settings.tab.profile"),
                value = profile.name,
                onClick = onProfileClick,
                modifier = if (source != null) Modifier.weight(1f) else Modifier.widthIn(max = 216.dp),
            ) {
                ProfileAvatar(profile.name, profile.color, profile.avatarSeed, size = 28.dp)
            }
            if (source != null) {
                MobileSwitcher(
                    label = t("nav.source"),
                    value = source.displayName,
                    onClick = onSourceClick,
                    modifier = Modifier.weight(1f),
                ) {
                    SourceAvatar(source.id, source.displayName, size = 28.dp)
                }
            }
        }
        val dockShape = RoundedCornerShape(24.dp)
        Row(
            modifier = Modifier.widthIn(max = 600.dp).fillMaxWidth()
                .clip(dockShape)
                .background(colors.surface.copy(alpha = 0.88f))
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Tab.entries.forEach { tab ->
                val isSelected = tab == activeTab
                val icon = when (tab) {
                    Tab.HOME -> KawaIcons.Home
                    Tab.FAVORITES -> KawaIcons.Heart
                    Tab.SEARCH -> KawaIcons.Search
                    Tab.SETTINGS -> KawaIcons.Settings
                }
                val indicator by animateColorAsState(
                    if (isSelected) colors.accent.copy(alpha = 0.22f) else Color.Transparent,
                    label = "mobileTabIndicator",
                )
                TvClickable(
                    onClick = { onTab(tab) },
                    modifier = Modifier.weight(1f).semantics { selected = isSelected },
                ) { focused ->
                    Column(
                        modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp)
                            .clip(RoundedCornerShape(17.dp))
                            .then(
                                if (focused) Modifier.border(
                                    2.dp,
                                    colors.focusRing,
                                    RoundedCornerShape(17.dp)
                                ) else Modifier
                            )
                            .padding(horizontal = 2.dp, vertical = 5.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
                    ) {
                        Box(
                            Modifier.width(48.dp).height(28.dp)
                                .clip(RoundedCornerShape(14.dp)).background(indicator),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                icon, contentDescription = null,
                                tint = if (isSelected) colors.accentBright else colors.textSecondary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Text(
                            tab.displayTitle,
                            color = if (isSelected) colors.text else colors.textSecondary,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MobileSwitcher(
    label: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    avatar: @Composable () -> Unit,
) {
    val colors = KawaTheme.colors
    val shape = RoundedCornerShape(18.dp)
    TvClickable(onClick = onClick, modifier = modifier) { focused ->
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp).clip(shape)
                .background(if (focused) colors.surfaceFocused else colors.surface.copy(alpha = 0.88f))
                .then(if (focused) Modifier.border(2.dp, colors.focusRing, shape) else Modifier)
                .padding(horizontal = 9.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            avatar()
            Column(Modifier.weight(1f)) {
                Text(
                    label, style = MaterialTheme.typography.labelSmall, color = colors.textMuted,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Text(
                    value, style = MaterialTheme.typography.labelMedium, color = colors.text,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                KawaIcons.Selector, contentDescription = null,
                tint = colors.textSecondary, modifier = Modifier.size(14.dp)
            )
        }
    }
}
