package com.philippgitpush.kawa.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.philippgitpush.kawa.data.t

@Composable
fun Hairline(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(KawaTheme.colors.outline))
}

internal fun Modifier.messageBackdrop(horizontal: Dp = 14.dp, vertical: Dp = 8.dp): Modifier =
    background(Palette.Deep.copy(alpha = 0.92f), RoundedCornerShape(10.dp))
        .padding(horizontal = horizontal, vertical = vertical)

@Composable
fun LoadingBox(
    modifier: Modifier = Modifier,
    label: String = t("common.loading"),
    showBackdrop: Boolean = false,
) {
    Box(
        modifier = modifier.fillMaxSize().padding(bottom = LocalBottomNavigationInset.current),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = if (showBackdrop) Modifier.messageBackdrop(22.dp, 16.dp) else Modifier,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            CircularProgressIndicator(
                color = Palette.AccentHigh,
                strokeWidth = 2.dp,
                modifier = Modifier.size(30.dp),
            )
            Spacer(Modifier.height(16.dp))
            Text(
                text = label,
                color = Palette.Text,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
fun ErrorBox(
    message: String,
    modifier: Modifier = Modifier,
    onRetry: (() -> Unit)? = null,
    onBack: (() -> Unit)? = null,
    retryLabel: String = t("common.try_again"),
    showBackdrop: Boolean = false,
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        requestFocusNow(focus, attempts = 24)
    }
    Box(
        modifier = modifier.fillMaxSize().padding(bottom = LocalBottomNavigationInset.current),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = if (showBackdrop) Modifier.padding(12.dp).messageBackdrop(20.dp, 20.dp)
            else Modifier.padding(32.dp),
        ) {
            Text(
                text = t("common.load_failed"),
                color = Palette.Text,
                style = MaterialTheme.typography.titleLarge,
            )
            Text(
                text = message.ifBlank { t("common.unknown_error") },
                color = Palette.Secondary,
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (onRetry != null) {
                    PrimaryButton(text = retryLabel, onClick = onRetry, focusRequester = focus)
                }
                if (onBack != null) {
                    SecondaryButton(
                        text = t("common.back"),
                        onClick = onBack,
                        focusRequester = if (onRetry == null) focus else null,
                    )
                }
            }
        }
    }
}

@Composable
fun NoSourcesState(
    onOpenSourcesSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val buttonFocus = remember { FocusRequester() }
    val navFocus = LocalFocusActiveNavTab.current
    val contentReturn = LocalContentFocusReturn.current
    LaunchedEffect(Unit) {
        requestFocusNow(buttonFocus, attempts = 24)
    }
    SideEffect {
        contentReturn?.onReturnFocus = {
            runCatching { buttonFocus.requestFocus() }.getOrDefault(false)
        }
    }
    KawaBackground {
        Box(
            modifier = modifier
                .fillMaxSize()
                .padding(bottom = LocalBottomNavigationInset.current)
                .directionKeyHandler { key ->
                    when (key) {
                        Key.DirectionLeft -> {
                            navFocus()
                            true
                        }

                        Key.DirectionRight, Key.DirectionUp, Key.DirectionDown -> true
                        else -> false
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier.widthIn(max = 640.dp).padding(horizontal = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .size(84.dp)
                        .clip(CircleShape)
                        .background(Palette.Raised)
                        .border(1.dp, Palette.HairlineStrong, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = KawaIcons.BrandBilibili,
                        contentDescription = null,
                        tint = Palette.AccentHigh,
                        modifier = Modifier.size(38.dp),
                    )
                }
                Spacer(Modifier.height(22.dp))
                Text(
                    text = t("common.almost_ready"),
                    color = Palette.Text,
                    style = MaterialTheme.typography.headlineMedium,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = t("common.enable_a_source_or_add_a_source_repository_so_kawa_can_load_cont"),
                    color = Palette.Secondary,
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(26.dp))
                PrimaryButton(
                    text = t("common.set_up_sources"),
                    onClick = onOpenSourcesSettings,
                    icon = KawaIcons.ArrowRight,
                    focusRequester = buttonFocus,
                )
            }
        }
    }
}

@Composable
fun HomeErrorState(
    sourceName: String,
    message: String?,
    onRetry: () -> Unit,
    onClearCache: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val retryFocus = remember { FocusRequester() }
    val navFocus = LocalFocusActiveNavTab.current
    val contentReturn = LocalContentFocusReturn.current
    LaunchedEffect(Unit) {
        requestFocusNow(retryFocus, attempts = 24)
    }
    SideEffect {
        contentReturn?.onReturnFocus = {
            runCatching { retryFocus.requestFocus() }.getOrDefault(false)
        }
    }
    KawaBackground {
        Box(
            modifier = modifier
                .fillMaxSize()
                .padding(bottom = LocalBottomNavigationInset.current)
                .directionKeyHandler { key ->
                    when (key) {
                        Key.DirectionUp, Key.DirectionDown -> true
                        else -> false
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier.widthIn(max = 640.dp).padding(horizontal = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .size(84.dp)
                        .clip(CircleShape)
                        .background(Palette.Raised)
                        .border(1.dp, Palette.HairlineStrong, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = KawaIcons.AlertTriangle,
                        contentDescription = null,
                        tint = Palette.AccentHigh,
                        modifier = Modifier.size(36.dp),
                    )
                }
                Spacer(Modifier.height(22.dp))
                Text(
                    text = t("home.hoster_down_title"),
                    color = Palette.Text,
                    style = MaterialTheme.typography.headlineMedium,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = t("home.hoster_down_message", sourceName),
                    color = Palette.Secondary,
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                )
                if (!message.isNullOrBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = message,
                        color = Palette.Muted,
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(26.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PrimaryButton(
                        text = t("common.try_again"),
                        onClick = onRetry,
                        focusRequester = retryFocus,
                    )
                    SecondaryButton(
                        text = t("settings.clear_cache"),
                        onClick = onClearCache,
                    )
                }
            }
        }
    }
}

@Composable
fun EmptyBox(message: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.fillMaxSize().padding(bottom = LocalBottomNavigationInset.current),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = message,
            color = Palette.Text,
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(32.dp),
        )
    }
}
