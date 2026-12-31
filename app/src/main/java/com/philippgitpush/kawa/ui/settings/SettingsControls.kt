package com.philippgitpush.kawa.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.philippgitpush.kawa.data.Source
import com.philippgitpush.kawa.data.t

internal val SettingsCardShape = RoundedCornerShape(14.dp)
private val SettingsControlShape = RoundedCornerShape(12.dp)

@Composable
internal fun SettingsMenu(
    tabs: List<SettingsTab>,
    activeTab: SettingsTab,
    tabFocuses: Map<SettingsTab, FocusRequester>,
    onSelect: (SettingsTab) -> Unit,
    onTabKey: (SettingsTab, Key) -> Boolean,
    onTabFocusChanged: (SettingsTab, Boolean) -> Unit,
    horizontal: Boolean,
    modifier: Modifier = Modifier,
) {
    val item: @Composable (SettingsTab, Modifier) -> Unit = { tab, itemModifier ->
        val selected = tab == activeTab
        TvClickable(
            onClick = { onSelect(tab) },
            modifier = itemModifier
                .heightIn(min = if (horizontal) 48.dp else 0.dp)
                .directionKeyHandler { key -> onTabKey(tab, key) },
            focusRequester = tabFocuses[tab],
            onFocusChanged = { focused -> onTabFocusChanged(tab, focused) },
        ) { focused ->
            val colors = KawaTheme.colors
            val shape = SettingsControlShape
            val itemBackground = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(
                    when {
                        focused -> colors.surfaceFocused
                        selected -> colors.accent.copy(alpha = 0.16f)
                        else -> Color.Transparent
                    }
                )
                .then(if (focused) Modifier.border(2.dp, colors.focusRing, shape) else Modifier)
                .padding(
                    horizontal = if (horizontal) 4.dp else 16.dp,
                    vertical = if (horizontal) 6.dp else 13.dp,
                )
            val content: @Composable () -> Unit = {
                Icon(
                    imageVector = tab.icon,
                    contentDescription = null,
                    tint = when {
                        selected -> colors.accentBright
                        focused -> colors.text
                        else -> colors.textSecondary
                    },
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = tab.label,
                    color = colors.text,
                    style = if (horizontal) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleMedium,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = if (horizontal) 2 else 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = if (horizontal) TextAlign.Center else TextAlign.Start,
                )
            }
            if (horizontal) {
                Column(
                    modifier = itemBackground.heightIn(min = 36.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
                    content = { content() },
                )
            } else {
                Row(
                    modifier = itemBackground,
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(SettingsSpacing.rowGap),
                    content = { content() },
                )
            }
        }
    }
    if (horizontal) {
        Row(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            tabs.forEach { item(it, Modifier.weight(1f)) }
        }
    } else {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            tabs.forEach { item(it, Modifier.fillMaxWidth()) }
        }
    }
}

@Composable
internal fun ProfileSettingsAction(
    label: String,
    icon: ImageVector,
    iconOnly: Boolean,
    onClick: () -> Unit,
    focusRequester: FocusRequester,
    onFocusChanged: (Boolean) -> Unit,
    destructive: Boolean = false,
) {
    if (iconOnly) {
        IconActionButton(
            icon = icon,
            contentDescription = label,
            onClick = onClick,
            modifier = Modifier.size(48.dp),
            tint = if (destructive) KawaTheme.colors.negative else null,
            focusRequester = focusRequester,
            onFocusChanged = onFocusChanged,
        )
    } else {
        SecondaryButton(
            text = label,
            icon = icon,
            destructive = destructive,
            onClick = onClick,
            focusRequester = focusRequester,
            onFocusChanged = onFocusChanged,
        )
    }
}

@Composable
internal fun SettingsSectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        color = KawaTheme.colors.textMuted,
        style = MaterialTheme.typography.labelMedium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

@Composable
internal fun SettingsActionRow(
    title: String,
    subtitle: String?,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    value: String? = null,
    checked: Boolean? = null,
    selector: Boolean = false,
    focusRequester: FocusRequester? = null,
    onFocusChanged: (Boolean) -> Unit = {},
) {
    TvClickable(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        focusRequester = focusRequester,
        onFocusChanged = onFocusChanged,
    ) { focused ->
        val colors = KawaTheme.colors
        val background = if (focused) colors.surfaceFocused else colors.surface
        val borderColor = if (focused) colors.focusRing else colors.outline
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(SettingsCardShape)
                .background(background)
                .border(if (focused) 2.dp else 1.dp, borderColor, SettingsCardShape)
                .padding(SettingsSpacing.cardPadding),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier.width(20.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (focused) colors.textSecondary else colors.textMuted,
                    modifier = Modifier.size(18.dp),
                )
            }
            Spacer(Modifier.width(SettingsSpacing.rowGap))
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = colors.text,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        color = colors.textSecondary,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Clip,
                        modifier = Modifier.basicMarquee(
                            iterations = if (isHandheld() || focused) Int.MAX_VALUE else 0,
                            repeatDelayMillis = 1400,
                            initialDelayMillis = 600,
                            velocity = 32.dp,
                        ),
                    )
                }
            }
            if (!value.isNullOrBlank()) {
                Spacer(Modifier.width(SettingsSpacing.columnGap))
                Text(
                    text = value,
                    color = colors.textSecondary,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 220.dp),
                )
            }
            if (checked != null) {
                Spacer(Modifier.width(SettingsSpacing.columnGap))
                SettingsToggle(checked = checked, focused = focused)
            } else {
                Spacer(Modifier.width(SettingsSpacing.columnGap))
                Icon(
                    imageVector = if (selector) KawaIcons.Selector else KawaIcons.ArrowRight,
                    contentDescription = null,
                    tint = if (focused) colors.textSecondary else colors.textMuted,
                    modifier = Modifier.size(if (selector) 16.dp else 18.dp),
                )
            }
        }
    }
}

@Composable
private fun SettingsToggle(checked: Boolean, focused: Boolean) {
    val colors = KawaTheme.colors
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 20.dp else 0.dp,
        animationSpec = tween(durationMillis = 160, easing = FastOutSlowInEasing),
        label = "settingsToggleThumb",
    )
    val shape = RoundedCornerShape(13.dp)
    Box(
        modifier = Modifier
            .size(width = 46.dp, height = 26.dp)
            .clip(shape)
            .background(if (checked) colors.accent else colors.surfaceRaised)
            .border(
                width = 1.dp,
                color = if (focused) colors.focusRing else colors.outlineStrong,
                shape = shape,
            )
            .padding(3.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .offset(x = thumbOffset)
                .size(20.dp)
                .clip(CircleShape)
                .background(if (checked) colors.onAccent else colors.textSecondary)
        )
    }
}

@Composable
internal fun SourceSelectRow(
    source: Source,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    onFocusChanged: (Boolean) -> Unit = {},
) {
    TvClickable(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        focusRequester = focusRequester,
        onFocusChanged = onFocusChanged,
    ) { focused ->
        val colors = KawaTheme.colors
        val background = if (focused) colors.surfaceFocused else colors.surface
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(SettingsCardShape)
                .background(background)
                .border(
                    if (focused) 2.dp else 1.dp,
                    if (focused) colors.focusRing else colors.outline,
                    SettingsCardShape,
                )
                .padding(SettingsSpacing.cardPadding),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SettingsSourceAvatar(source, dimmed = !enabled)
            Spacer(Modifier.width(SettingsSpacing.columnGap))
            Column(Modifier.weight(1f)) {
                Text(
                    text = source.displayName,
                    color = if (enabled) colors.text else colors.textSecondary,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${kindName(source.defaultKind)} · v${source.version}",
                    color = colors.textSecondary,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(SettingsSpacing.columnGap))
            val minimum = source.requiredUpdate
            if (minimum != null) {
                Text(
                    text = t("settings.source_update_required", minimum),
                    color = colors.accent,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier
                        .background(colors.accent.copy(alpha = 0.12f), RoundedCornerShape(50))
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                )
            } else {
                SettingsToggle(checked = enabled, focused = focused)
            }
        }
    }
}

@Composable
private fun SettingsSourceAvatar(source: Source, dimmed: Boolean) {
    // Locked sources may be absent from the ID lookup used by SourceAvatar.
    val icon = source.icon.takeIf { source.requiredUpdate != null }
    val context = LocalContext.current
    val model = remember(icon, context) {
        when {
            icon == null -> null
            icon.contains("://") || icon.startsWith("data:") -> icon
            else -> context.resources.getIdentifier(
                icon.removePrefix("drawable:"), "drawable", context.packageName,
            ).takeIf { it != 0 }
        }
    }
    if (model == null) {
        SourceAvatar(source.id, source.displayName, 40.dp, dimmed = dimmed)
    } else {
        AsyncImage(
            model = model,
            contentDescription = source.displayName,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(40.dp).clip(RoundedCornerShape(26)).alpha(0.4f),
        )
    }
}

@Composable
internal fun LanguageOptionRow(
    title: String,
    isSelected: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
    detail: String? = null,
    requester: FocusRequester? = null,
) {
    val colors = KawaTheme.colors
    TvClickable(
        onClick = onSelect,
        modifier = modifier.fillMaxWidth(),
        focusRequester = requester,
    ) { focused ->
        val itemShape = RoundedCornerShape(10.dp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(itemShape)
                .background(if (focused) colors.surfaceFocused else Color.Transparent)
                .then(
                    if (focused) Modifier.border(2.dp, colors.focusRing, itemShape)
                    else Modifier
                )
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = if (focused || isSelected) colors.text else colors.textSecondary,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                )
                if (detail != null) {
                    Text(
                        text = detail,
                        color = colors.textMuted,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (isSelected) {
                Icon(
                    imageVector = KawaIcons.Check,
                    contentDescription = t("common.selected"),
                    tint = colors.accent,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}
