package com.philippgitpush.kawa.ui

import android.content.res.Configuration
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.philippgitpush.kawa.data.MediaSummary
import com.philippgitpush.kawa.data.Profile

private val ContentAreaShape = RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp)

@Composable
internal fun KawaScaffold(
    tab: Tab,
    activeSourceId: String,
    profile: Profile,
    onTab: (Tab) -> Unit,
    onSourceClick: () -> Unit,
    onProfileClick: () -> Unit,
    onProfileChanged: () -> Unit,
    onProfileRemoved: () -> Unit,
    onOpenSourcesSettings: () -> Unit,
    settingsRequestedTab: SettingsTab?,
    onSettingsTabConsumed: () -> Unit,
    pendingRepoUrl: String?,
    onPendingRepoUrlConsumed: () -> Unit,
    onOpenDetail: (MediaSummary) -> Unit,
    onOpenPlayer: (Route.Player) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
        val mode = LocalConfiguration.current.uiMode and Configuration.UI_MODE_TYPE_MASK
        val useBottomNavigation = mode != Configuration.UI_MODE_TYPE_TELEVISION

        val contentWidth = maxWidth - NavRailCollapsedWidth
        var navExpanded by remember { mutableStateOf(false) }
        val railWidth = animateDpAsState(
            targetValue = if (navExpanded) NavRailExpandedWidth else NavRailCollapsedWidth,
            animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
            label = "navRailWidth",
        )
        val homeTabFocus = remember { FocusRequester() }
        val favoritesTabFocus = remember { FocusRequester() }
        val searchTabFocus = remember { FocusRequester() }
        val settingsTabFocus = remember { FocusRequester() }
        val currentTab = rememberUpdatedState(tab)
        val contentFocusReturn = remember { ContentFocusReturn() }
        val focusActiveTab: () -> Unit = remember(homeTabFocus, favoritesTabFocus, searchTabFocus, settingsTabFocus) {
            {
                val req = when (currentTab.value) {
                    Tab.HOME -> homeTabFocus
                    Tab.FAVORITES -> favoritesTabFocus
                    Tab.SEARCH -> searchTabFocus
                    Tab.SETTINGS -> settingsTabFocus
                }
                runCatching { req.requestFocus() }
            }
        }
        val onExpandedChange: (Boolean) -> Unit = remember {
            { expandedNow: Boolean -> navExpanded = expandedNow }
        }
        val onFocusContent: () -> Unit = remember(contentFocusReturn, focusActiveTab) {
            {
                if (contentFocusReturn.onReturnFocus?.invoke() != true) {
                    focusActiveTab()
                }
            }
        }
        var dockHeightPx by remember { mutableIntStateOf(0) }
        val dockHeight = with(LocalDensity.current) { dockHeightPx.toDp() }
        var showCaptchaPreview by remember(tab) { mutableStateOf(false) }
        val floatsOverContent = floatsOverDock(
            useBottomNavigation = useBottomNavigation,
            settings = tab == Tab.SETTINGS,
            preview = showCaptchaPreview,
        )
        val screen: @Composable () -> Unit = {
            CompositionLocalProvider(
                LocalFocusActiveNavTab provides focusActiveTab,
                LocalContentFocusReturn provides contentFocusReturn,
                LocalBottomNavigationInset provides if (floatsOverContent) dockHeight else 0.dp,

            ) {
                when (tab) {
                    Tab.HOME -> key(activeSourceId) {
                        HomeScreen(
                            activeSourceId = activeSourceId,
                            dockPadding = if (floatsOverContent) dockHeight else 0.dp,
                            onOpenDetail = onOpenDetail,
                            onOpenPlayer = onOpenPlayer,
                            onOpenSourcesSettings = onOpenSourcesSettings,
                        )
                    }

                    Tab.FAVORITES -> FavoritesScreen(
                        dockPadding = if (floatsOverContent) dockHeight else 0.dp,
                        onOpenDetail = onOpenDetail,
                        onOpenSourcesSettings = onOpenSourcesSettings,
                    )

                    Tab.SEARCH -> key(activeSourceId) {
                        SearchScreen(
                            sourceId = activeSourceId,
                            dockPadding = if (floatsOverContent) dockHeight else 0.dp,
                            onOpenDetail = onOpenDetail,
                            onOpenSourcesSettings = onOpenSourcesSettings,
                        )
                    }

                    Tab.SETTINGS -> SettingsScreen(
                        showCaptchaPreview = showCaptchaPreview,
                        onCaptchaPreviewChange = { showCaptchaPreview = it },
                        onProfileChanged = onProfileChanged,
                        onProfileRemoved = onProfileRemoved,
                        initialTab = settingsRequestedTab,
                        onInitialTabConsumed = onSettingsTabConsumed,
                        pendingRepoUrl = pendingRepoUrl,
                        onPendingRepoUrlConsumed = onPendingRepoUrlConsumed,
                    )
                }
            }
        }
        if (useBottomNavigation) {
            Box(Modifier.fillMaxSize().background(KawaTheme.colors.background).statusBarsPadding()) {
                Box(
                    Modifier.fillMaxSize().padding(bottom = if (floatsOverContent) 0.dp else dockHeight).clipToBounds()
                ) {
                    screen()
                }
                MobileBottomNavigation(
                    modifier = Modifier.align(Alignment.BottomCenter).onSizeChanged { dockHeightPx = it.height },
                    floating = floatsOverContent,
                    activeTab = tab,
                    profile = profile,
                    activeSourceId = activeSourceId,
                    onTab = onTab,
                    onSourceClick = onSourceClick,
                    onProfileClick = onProfileClick,
                )
            }
        } else {
            Box(
                Modifier.width(contentWidth).fillMaxHeight()
                    .offset { IntOffset(railWidth.value.roundToPx(), 0) }
                    .clip(ContentAreaShape),
            ) { screen() }
            NavRail(
                activeTab = tab,
                profile = profile,
                activeSourceId = activeSourceId,
                expanded = navExpanded,
                width = railWidth,
                homeTabFocus = homeTabFocus,
                favoritesTabFocus = favoritesTabFocus,
                searchTabFocus = searchTabFocus,
                settingsTabFocus = settingsTabFocus,
                onExpandedChange = onExpandedChange,
                onTab = onTab,
                onSourceClick = onSourceClick,
                onProfileClick = onProfileClick,
                onFocusContent = onFocusContent,
            )
        }
    }
}
