package com.philippgitpush.kawa.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.content.IntentFilter
import android.os.Build
import android.os.PowerManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import com.philippgitpush.kawa.data.EpisodeItem
import com.philippgitpush.kawa.data.GenreRef
import com.philippgitpush.kawa.data.HomeFeed
import com.philippgitpush.kawa.data.MediaDetails
import com.philippgitpush.kawa.data.MediaKind
import com.philippgitpush.kawa.data.MediaPage
import com.philippgitpush.kawa.data.MediaSummary
import com.philippgitpush.kawa.data.DebugEntry
import com.philippgitpush.kawa.data.Profile
import com.philippgitpush.kawa.data.Sources
import com.philippgitpush.kawa.data.Store
import com.philippgitpush.kawa.data.StreamServer
import com.philippgitpush.kawa.data.t

enum class Tab(val title: String) {
    HOME("Startseite"),
    FAVORITES("Favoriten"),
    SEARCH("Suche"),
    SETTINGS("Einstellungen");

    val displayTitle: String
        get() = when (this) {
            HOME -> t("nav.home")
            FAVORITES -> t("nav.favorites")
            SEARCH -> t("nav.search")
            SETTINGS -> t("nav.settings")
        }
}

/** Collapsed width of the left navigation rail (icons only). */
internal val NavRailCollapsedWidth = 84.dp

/** Width the navigation rail animates to while it holds focus (icons + labels). */
internal val NavRailExpandedWidth = 252.dp

sealed interface Route {
    data class Detail(
        val item: MediaSummary,
        val stage: DetailStage = DetailStage.OVERVIEW,
    ) : Route

    data class Player(
        val media: MediaSummary,
        val details: MediaDetails?,
        val episode: EpisodeItem?,
        val seasonId: String?,
        val seasonNumber: Int?,
        val servers: List<StreamServer>,
        val server: StreamServer,
        val startPositionMs: Long,
    ) : Route
}

data class HomeFocus(val rowKey: String, val itemIndex: Int)

class SearchMemory {
    val queryState = mutableStateOf("")
    val activeGenreState = mutableStateOf<GenreRef?>(null)
    val resultsState = mutableStateOf<List<MediaSummary>>(emptyList())
    val hasSearchedState = mutableStateOf(false)
    val errorState = mutableStateOf<String?>(null)
    val yearState = mutableStateOf<Int?>(null)
    val pageState = mutableIntStateOf(1)
    val hasMoreState = mutableStateOf(false)
    var focusKey: String? = null
    var lastRequestKey: String? = null
    val genreGrid = GridFocusController(LazyGridState(), columns = 3)
    val resultGrid = GridFocusController(LazyGridState(), columns = MinGridColumns)
}

object UiCache {
    data class CachedFeed(val fetchedAt: Long, val feed: HomeFeed)

    val feeds = HashMap<String, CachedFeed>()

    /** Short-lived search/category results keyed by sourceId + requestKey. */
    val searchResults = HashMap<String, Pair<Long, MediaPage>>()
    val genres = HashMap<String, List<GenreRef>>()
    val episodes = HashMap<String, List<EpisodeItem>>()
    val episodeThumbs = HashMap<String, Map<Int, String>>()
    val details = HashMap<String, MediaDetails>()
    val homeListStates = HashMap<String, LazyListState>()
    val homeRowStates = HashMap<String, LazyListState>()
    val homeFocus = HashMap<String, HomeFocus>()

    /** Last focused item index per home row, keyed by "sourceId|rowKey". */
    val homeRowFocus = HashMap<String, Int>()
    val searchMemories = HashMap<String, SearchMemory>()
    val favoritesMemories = HashMap<Long, FavoritesMemory>()

    fun clear() {
        feeds.clear()
        genres.clear()
        episodes.clear()
        episodeThumbs.clear()
        details.clear()
        searchResults.clear()
    }
}

private fun encodeRouteStack(stack: List<Route>): String {
    val arr = JSONArray()
    for (route in stack) {
        if (route !is Route.Detail) continue
        val item = route.item
        arr.put(JSONObject().apply {
            put("type", "detail")
            put("sourceId", item.sourceId)
            put("kind", item.kind.name)
            put("id", item.id)
            put("title", item.title)
            put("poster", item.poster ?: "")
            put("banner", item.banner ?: "")
            put("stage", route.stage.name)
        })
    }
    return arr.toString()
}

private fun decodeRouteStack(raw: String): List<Route> {
    val out = ArrayList<Route>()
    runCatching {
        val arr = JSONArray(raw)
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("type") != "detail") continue
            val item = MediaSummary(
                sourceId = o.optString("sourceId"),
                kind = runCatching { MediaKind.valueOf(o.optString("kind")) }.getOrDefault(MediaKind.SERIES),
                id = o.optString("id"),
                title = o.optString("title"),
                poster = o.optString("poster").takeIf { it.isNotBlank() },
                banner = o.optString("banner").takeIf { it.isNotBlank() },
            )
            val stage = runCatching { DetailStage.valueOf(o.optString("stage")) }
                .getOrDefault(DetailStage.OVERVIEW)
            out.add(Route.Detail(item, stage))
        }
    }
    return out
}

private val TabSaver = Saver<Tab, String>(
    save = { it.name },
    restore = { runCatching { Tab.valueOf(it) }.getOrDefault(Tab.HOME) },
)

private val RouteStackSaver = Saver<SnapshotStateList<Route>, String>(
    save = { encodeRouteStack(it) },
    restore = { raw -> mutableStateListOf<Route>().apply { addAll(decodeRouteStack(raw)) } },
)

private fun resetProfileNavigationState() {
    resetHomeFocusMemory()
    resetSearchNavigationMemory()
    resetDetailMemory()
    resetSettingsNavigationMemory()
    UiCache.favoritesMemories.clear()
}

@Composable
fun KawaRoot() {
    StoreGate {
        Box(Modifier.fillMaxSize().trackFocusInputMode()) {
            KawaRootContent()
            AppToastHost()
        }
    }
}

@Composable
private fun KawaRootContent() {
    var profiles by remember { mutableStateOf(Store.profiles()) }
    var profileRevision by remember { mutableStateOf(0) }
    var activeProfileId by remember { mutableStateOf(Store.activeProfileId) }
    var pickingProfile by rememberSaveable { mutableStateOf(true) }
    var profilePickerLocked by rememberSaveable { mutableStateOf(false) }
    var hasEntered by rememberSaveable { mutableStateOf(false) }
    var tab by rememberSaveable(stateSaver = TabSaver) { mutableStateOf(Tab.HOME) }
    var activeSourceId by remember { mutableStateOf(Store.activeSourceId) }
    var sourcePickerOpen by remember { mutableStateOf(false) }
    var settingsRequestedTab by remember { mutableStateOf<SettingsTab?>(null) }
    val sourceRevision = Sources.revision
    val enabledSources = remember(sourceRevision) { Sources.enabled }
    val effectiveSourceId = remember(activeSourceId, sourceRevision) {
        if (enabledSources.any { it.id == activeSourceId }) activeSourceId
        else enabledSources.firstOrNull()?.id ?: ""
    }
    LaunchedEffect(effectiveSourceId) {
        if (effectiveSourceId != activeSourceId) {
            activeSourceId = effectiveSourceId
            if (effectiveSourceId.isNotEmpty()) Store.activeSourceId = effectiveSourceId
        }
    }
    val stack = rememberSaveable(saver = RouteStackSaver) { mutableStateListOf<Route>() }
    var directCaptcha by remember { mutableStateOf(DebugEntry.openCaptchaPreview) }
    val appContext = LocalContext.current.applicationContext
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(appContext, lifecycleOwner) {
        val prefs = appContext.getSharedPreferences("kawa", Context.MODE_PRIVATE)
        val sleepKey = "profile_picker_after_sleep"
        val power = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
        fun markAsleep() {
            runCatching { prefs.edit().putBoolean(sleepKey, true).apply() }
        }

        fun showPickerAfterSleep() {
            val pending = runCatching { prefs.getBoolean(sleepKey, false) }.getOrDefault(false)
            if (!pending || power?.isInteractive == false) return
            runCatching { prefs.edit().putBoolean(sleepKey, false).apply() }
            if (hasEntered) {
                pickingProfile = true
                profilePickerLocked = true
            }
        }

        if (runCatching { prefs.getBoolean(sleepKey, false) }.getOrDefault(false)) {
            showPickerAfterSleep()
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                when (intent?.action) {
                    Intent.ACTION_SCREEN_OFF,
                    "android.intent.action.DREAMING_STARTED" -> markAsleep()

                    Intent.ACTION_SCREEN_ON,
                    "android.intent.action.DREAMING_STOPPED" -> showPickerAfterSleep()
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction("android.intent.action.DREAMING_STARTED")
            addAction("android.intent.action.DREAMING_STOPPED")
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= 33) {
                appContext.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                appContext.registerReceiver(receiver, filter)
            }
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> if (power?.isInteractive == false) markAsleep()
                Lifecycle.Event.ON_START, Lifecycle.Event.ON_RESUME -> showPickerAfterSleep()
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            runCatching { appContext.unregisterReceiver(receiver) }
        }
    }
    val pendingRepoUrl = RepoUnlockRequest.pendingUrl
    LaunchedEffect(pendingRepoUrl) {
        if (pendingRepoUrl != null) {
            directCaptcha = false
            pickingProfile = false
            hasEntered = true
            stack.clear()
            tab = Tab.SETTINGS
            settingsRequestedTab = SettingsTab.SOURCES
        }
    }

    // Stable callbacks keep the scaffold and screens skippable when unrelated root state changes.
    val openDetail: (MediaSummary) -> Unit = remember(stack) {
        { item: MediaSummary ->
            if (stack.isEmpty()) stack.add(Route.Detail(item))
        }
    }
    val openPlayer: (Route.Player) -> Unit = remember(stack) {
        { route: Route.Player ->
            if (stack.lastOrNull() !is Route.Player) stack.add(route)
        }
    }
    val popRoute: () -> Unit = remember(stack) {
        { if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex) }
    }
    val onTab: (Tab) -> Unit = remember { { newTab: Tab -> tab = newTab } }
    val onSourceClick: () -> Unit = remember { { sourcePickerOpen = true } }
    val onSourceSelected: (String) -> Unit = remember {
        { id: String ->
            activeSourceId = id
            Store.activeSourceId = id
            sourcePickerOpen = false
        }
    }
    val onProfileClick: () -> Unit = remember {
        {
            profilePickerLocked = false
            pickingProfile = true
        }
    }
    val onProfileChanged: () -> Unit = remember {
        {
            profiles = Store.profiles()
            profileRevision++
        }
    }
    val onProfileRemoved: () -> Unit = remember {
        {
            resetProfileNavigationState()
            profiles = Store.profiles()
            activeProfileId = Store.activeProfileId
            stack.clear()
            tab = Tab.HOME
            profilePickerLocked = false
            pickingProfile = true
        }
    }
    val onSourcePickerDismiss: () -> Unit = remember { { sourcePickerOpen = false } }
    val openSourcesSettings: () -> Unit = remember {
        {
            settingsRequestedTab = SettingsTab.SOURCES
            tab = Tab.SETTINGS
        }
    }
    val onSettingsTabConsumed: () -> Unit = remember { { settingsRequestedTab = null } }

    if (directCaptcha) {
        CaptchaPreviewScreen(
            onClose = {
                directCaptcha = false
                DebugEntry.openCaptchaPreview = false
            },
        )
        return
    }

    fun enterProfile(profile: Profile) {
        if (profile.id != activeProfileId) {
            resetProfileNavigationState()
            Store.switchProfile(profile.id)
        }
        activeProfileId = profile.id
        profiles = Store.profiles()
        stack.clear()
        tab = Tab.HOME
        hasEntered = true
        profilePickerLocked = false
        pickingProfile = false
    }

    BackHandler(enabled = pickingProfile && profilePickerLocked) {}
    BackHandler(enabled = pickingProfile && hasEntered && !profilePickerLocked) {
        pickingProfile = false
    }
    BackHandler(enabled = !pickingProfile && stack.isNotEmpty()) {
        val last = stack.lastOrNull()
        if (last is Route.Detail && last.stage == DetailStage.EPISODES) {
            stack[stack.lastIndex] = last.copy(stage = DetailStage.OVERVIEW)
        } else if (stack.isNotEmpty()) {
            stack.removeAt(stack.lastIndex)
        }
    }
    BackHandler(enabled = !pickingProfile && stack.isEmpty() && tab != Tab.HOME) {
        tab = Tab.HOME
    }

    if (pickingProfile) {
        ProfileSelectScreen(
            profiles = profiles,
            activeProfileId = activeProfileId,
            onSelect = { enterProfile(it) },
            onCreate = { name, seed, color ->
                val p = Store.addProfile(name, color, avatarSeed = seed)
                profiles = Store.profiles()
                enterProfile(p)
            },
            onBack = if (hasEntered && !profilePickerLocked) ({ pickingProfile = false }) else null,
        )
        return
    }

    val current = stack.lastOrNull()
    if (current == null) {
        val activeProfile = remember(profileRevision, activeProfileId) { Store.activeProfile() }
        key(activeProfileId) {
            Box(Modifier.fillMaxSize().background(KawaTheme.colors.window)) {
                KawaScaffold(
                    tab = tab,
                    activeSourceId = effectiveSourceId,
                    profile = activeProfile,
                    onTab = onTab,
                    onSourceClick = onSourceClick,
                    onProfileClick = onProfileClick,
                    onProfileChanged = onProfileChanged,
                    onProfileRemoved = onProfileRemoved,
                    onOpenSourcesSettings = openSourcesSettings,
                    settingsRequestedTab = settingsRequestedTab,
                    onSettingsTabConsumed = onSettingsTabConsumed,
                    pendingRepoUrl = pendingRepoUrl,
                    onPendingRepoUrlConsumed = { RepoUnlockRequest.pendingUrl = null },
                    onOpenDetail = openDetail,
                    onOpenPlayer = openPlayer,
                )
                if (sourcePickerOpen) {
                    SourcePickerDialog(
                        activeSourceId = effectiveSourceId,
                        onSelect = onSourceSelected,
                        onDismiss = onSourcePickerDismiss,
                    )
                }
            }
        }
    } else {
        val routeSourceId = when (current) {
            is Route.Detail -> current.item.sourceId
            is Route.Player -> current.media.sourceId
        }
        val routeSource = remember(routeSourceId, sourceRevision) { Sources.byId(routeSourceId) }
        if (routeSource == null) {
            LaunchedEffect(current) {
                if (stack.lastOrNull() === current) {
                    stack.clear()
                    tab = Tab.HOME
                }
            }
            return
        }
        when (current) {
            is Route.Detail -> key(current.item.sourceId, current.item.id) {
                DetailScreen(
                    source = routeSource,
                    item = current.item,
                    stage = current.stage,
                    onStageChange = { newStage ->
                        val index = stack.lastIndex
                        val route = stack.getOrNull(index)
                        if (route is Route.Detail &&
                            route.item.sourceId == current.item.sourceId &&
                            route.item.id == current.item.id
                        ) {
                            stack[index] = route.copy(stage = newStage)
                        }
                    },
                    onBack = popRoute,
                    onPlay = openPlayer,
                )
            }

            is Route.Player -> key(
                current.media.sourceId,
                current.media.id,
                current.episode?.id,
                current.server.playUrl
            ) {
                PlayerScreen(
                    source = routeSource,
                    route = current,
                    onBack = popRoute,
                    onBackToOverview = {
                        if (stack.isNotEmpty() && stack.last() is Route.Player) stack.removeAt(stack.lastIndex)
                        val below = stack.lastOrNull()
                        val hasDetail = below is Route.Detail &&
                                below.item.sourceId == current.media.sourceId &&
                                below.item.id == current.media.id
                        if (!hasDetail) stack.add(Route.Detail(current.media))
                    },
                )
            }
        }
    }
}

@Composable
private fun KawaScaffold(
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
        val floatsOverContent = useBottomNavigation && tab != Tab.SETTINGS
        val screen: @Composable () -> Unit = {
            CompositionLocalProvider(
                LocalFocusActiveNavTab provides focusActiveTab,
                LocalContentFocusReturn provides contentFocusReturn,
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

private val NavItemShape = RoundedCornerShape(12.dp)
private val ContentAreaShape = RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp)

@Composable
private fun MobileBottomNavigation(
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

@Composable
private fun NavRail(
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
private fun SourcePickerDialog(
    activeSourceId: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val sourceRevision = Sources.revision
    val allSources = remember(sourceRevision) { Sources.enabled }
    val active = allSources.firstOrNull { it.id == activeSourceId } ?: allSources.firstOrNull()
    val activeFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        delay(80)
        runCatching { activeFocus.requestFocus() }
    }
    Dialog(
        onDismissRequest = {
            onDismiss()
        },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        ProvideKawaDensity {
            val colors = KawaTheme.colors
            ModalBackdrop(
                onDismiss = onDismiss,
                scrimColor = colors.window.copy(alpha = 0.72f),
            ) { panelModifier ->
                Column(
                    modifier = panelModifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 16.dp, vertical = 34.dp)
                        .widthIn(max = 420.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(colors.window.copy(alpha = 0.97f))
                        .border(1.dp, colors.outlineStrong, RoundedCornerShape(16.dp))
                        .padding(14.dp),
                ) {
                    Text(
                        text = t("nav.source"),
                        color = colors.textMuted,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                    allSources.forEach { source ->
                        val selected = source.id == active?.id
                        TvClickable(
                            onClick = { onSelect(source.id) },
                            modifier = Modifier.fillMaxWidth(),
                            focusRequester = if (selected) activeFocus else null,
                        ) { focused ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(NavItemShape)
                                    .background(if (focused) colors.surfaceFocused else Color.Transparent)
                                    .then(
                                        if (focused) Modifier.border(
                                            2.dp,
                                            colors.focusRing,
                                            NavItemShape
                                        ) else Modifier
                                    )
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                SourceAvatar(sourceId = source.id, label = source.displayName, size = 34.dp)
                                Spacer(Modifier.width(14.dp))
                                Text(
                                    text = source.displayName,
                                    color = if (focused) colors.text else colors.textSecondary,
                                    style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            }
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
