package com.philippgitpush.kawa.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.PowerManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.philippgitpush.kawa.data.MediaSummary
import com.philippgitpush.kawa.data.DebugEntry
import com.philippgitpush.kawa.data.Profile
import com.philippgitpush.kawa.data.Sources
import com.philippgitpush.kawa.data.Store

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
