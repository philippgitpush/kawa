package com.philippgitpush.kawa.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private val ButtonShape = RoundedCornerShape(8.dp)
private val ChipShape = RoundedCornerShape(6.dp)

private val DangerContentColor = Color(0xFFFFB3B3)

internal fun isTrailingArrowIcon(icon: ImageVector?): Boolean =
    icon === KawaIcons.ArrowRight || icon === KawaIcons.ChevronsRight || icon === KawaIcons.Selector

@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    focusRequester: FocusRequester? = null,
    enabled: Boolean = true,
    loading: Boolean = false,
    onFocusChanged: (Boolean) -> Unit = {},
    fillWidth: Boolean = false,
) {
    TvClickable(
        onClick = onClick,
        modifier = modifier.height(46.dp),
        focusRequester = focusRequester,
        onFocusChanged = onFocusChanged,
        enabled = enabled,
    ) { focused ->
        val colors = KawaTheme.colors
        val shape = ButtonShape
        val background = if (enabled) (if (focused) colors.accentBright else colors.accent) else colors.surface
        Row(
            modifier = Modifier
                .fillMaxHeight()
                .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier)
                .background(background, shape)
                .then(if (focused) Modifier.border(2.dp, colors.focusRing, shape) else Modifier)
                .padding(horizontal = 22.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val trailingIcon = isTrailingArrowIcon(icon)
                    if (icon != null && !trailingIcon) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = when {
                                !enabled -> colors.textMuted
                                loading -> Color.Transparent
                                else -> colors.onAccent
                            },
                            modifier = Modifier.size(17.dp),
                        )
                    }
                    Text(
                        text = text,
                        color = when {
                            !enabled -> colors.textMuted
                            loading -> Color.Transparent
                            else -> colors.onAccent
                        },
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                    )
                    if (icon != null && trailingIcon) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = when {
                                !enabled -> colors.textMuted
                                loading -> Color.Transparent
                                else -> colors.onAccent
                            },
                            modifier = Modifier.size(17.dp),
                        )
                    }
                }
                if (loading) {
                    CircularProgressIndicator(
                        color = if (enabled) colors.onAccent else colors.textMuted,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun SecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    focusRequester: FocusRequester? = null,
    enabled: Boolean = true,
    loading: Boolean = false,
    destructive: Boolean = false,
    fillWidth: Boolean = false,
    height: Dp = 46.dp,
    shape: RoundedCornerShape = ButtonShape,
    contentPaddingHorizontal: Dp = 22.dp,
    onFocusChanged: (Boolean) -> Unit = {},
) {
    TvClickable(
        onClick = onClick,
        modifier = modifier.height(height),
        focusRequester = focusRequester,
        onFocusChanged = onFocusChanged,
        enabled = enabled,
    ) { focused ->
        val colors = KawaTheme.colors
        val background = when {
            !enabled -> colors.surfaceRaised.copy(alpha = 0.88f)
            destructive && focused -> colors.negative.copy(alpha = 0.34f)
            destructive -> colors.negative.copy(alpha = 0.14f)
            focused -> colors.surfaceFocused
            else -> colors.surfaceRaised.copy(alpha = 0.88f)
        }
        val borderColor = when {
            focused -> colors.focusRing
            destructive -> colors.negative.copy(alpha = 0.6f)
            else -> colors.outlineStrong
        }
        val contentColor = when {
            !enabled -> colors.textMuted
            destructive && focused -> colors.onNegative
            destructive -> DangerContentColor
            else -> colors.text
        }
        Row(
            modifier = Modifier
                .fillMaxHeight()
                .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier)
                .background(background, shape)
                .border(
                    width = if (focused) 2.dp else 1.dp,
                    color = borderColor,
                    shape = shape,
                )
                .padding(horizontal = contentPaddingHorizontal),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val trailingIcon = isTrailingArrowIcon(icon)
                    if (icon != null && !trailingIcon) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = if (loading) Color.Transparent else contentColor,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                    Text(
                        text = text,
                        color = if (loading) Color.Transparent else contentColor,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                    )
                    if (icon != null && trailingIcon) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = if (loading) Color.Transparent else contentColor,
                            modifier = Modifier.size(17.dp),
                        )
                    }
                }
                if (loading) {
                    CircularProgressIndicator(
                        color = contentColor,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun IconActionButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    tint: Color? = null,
    onFocusChanged: (Boolean) -> Unit = {},
) {
    TvClickable(
        onClick = onClick,
        modifier = modifier.size(46.dp),
        focusRequester = focusRequester,
        onFocusChanged = onFocusChanged,
    ) { focused ->
        val colors = KawaTheme.colors
        val shape = ButtonShape
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    if (focused) colors.surfaceFocused else colors.surfaceRaised.copy(alpha = 0.88f),
                    shape,
                )
                .border(
                    width = if (focused) 2.dp else 1.dp,
                    color = if (focused) colors.focusRing else colors.outlineStrong,
                    shape = shape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = tint ?: colors.text,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

/** Tab / filter pill used for source switches and navigation-like choices. */
@Composable
fun ChoiceChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    compact: Boolean = false,
) {
    TvClickable(
        onClick = onClick,
        modifier = modifier,
        focusRequester = focusRequester,
    ) { focused ->
        val shape = ChipShape
        val background = when {
            focused -> Palette.RaisedHigh
            selected -> Palette.Accent.copy(alpha = 0.24f)
            else -> Palette.Raised.copy(alpha = 0.72f)
        }
        val borderColor = when {
            focused -> Palette.FocusRing
            selected -> Palette.Accent.copy(alpha = 0.8f)
            else -> Palette.Hairline
        }
        Box(
            modifier = Modifier
                .background(background, shape)
                .border(
                    width = if (focused) 2.dp else 1.dp,
                    color = borderColor,
                    shape = shape,
                )
                .padding(horizontal = if (compact) 12.dp else 16.dp, vertical = if (compact) 8.dp else 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (selected) {
                    Box(Modifier.size(6.dp).background(Palette.AccentHigh, CircleShape))
                }
                Text(
                    text = text,
                    color = if (selected || focused) Palette.Text else Palette.Secondary,
                    style = if (compact) MaterialTheme.typography.bodySmall else MaterialTheme.typography.titleSmall,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
