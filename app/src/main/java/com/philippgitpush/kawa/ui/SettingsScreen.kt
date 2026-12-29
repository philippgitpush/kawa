package com.philippgitpush.kawa.ui

import android.content.Context
import android.content.res.Configuration
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.philippgitpush.kawa.KawaApp
import com.philippgitpush.kawa.R
import com.philippgitpush.kawa.data.AppLanguage
import com.philippgitpush.kawa.data.DnsSettings
import com.philippgitpush.kawa.data.I18n
import com.philippgitpush.kawa.data.Net
import com.philippgitpush.kawa.data.ErrorReports
import com.philippgitpush.kawa.data.PerfOverlayPrefs
import com.philippgitpush.kawa.data.RequestOverlayPrefs
import com.philippgitpush.kawa.data.ServerCache
import com.philippgitpush.kawa.data.AppUpdater
import com.philippgitpush.kawa.data.KawaUpdate
import com.philippgitpush.kawa.data.SkipIntroPrefs
import com.philippgitpush.kawa.data.Source
import com.philippgitpush.kawa.data.SourceRepositories
import com.philippgitpush.kawa.data.Sources
import com.philippgitpush.kawa.data.Store
import com.philippgitpush.kawa.data.UpdatePrefs
import com.philippgitpush.kawa.data.t
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class ConfirmAction { RESET_PROGRESS, CLEAR_CACHE, DELETE_PROFILE }

private val SettingsCardShape = RoundedCornerShape(14.dp)
private val SettingsControlShape = RoundedCornerShape(12.dp)

enum class SettingsTab(val icon: ImageVector) {
    GENERAL(KawaIcons.User),
    SOURCES(KawaIcons.Server),
    ADVANCED(KawaIcons.Terminal);

    val label: String
        get() = when (this) {
            GENERAL -> t("settings.tab.general")
            SOURCES -> t("settings.tab.sources")
            ADVANCED -> t("settings.tab.advanced")
        }
}

private enum class SettingsArea { PROFILE, TABS, CONTENT }

private enum class RestoreFocusTarget { CAPTCHA }

private data class GridCell(val row: Int, val col: Int)

/** Maps each grid item's layout index to its (row, column) cell; [fullWidth] items span a whole row. */
private fun computeGridCells(total: Int, fullWidth: Set<Int>, columns: Int): Map<Int, GridCell> {
    val out = HashMap<Int, GridCell>()
    var row = 0
    var col = 0
    for (i in 0 until total) {
        if (i in fullWidth) {
            if (col != 0) {
                row++
                col = 0
            }
            out[i] = GridCell(row, 0)
            row++
        } else {
            out[i] = GridCell(row, col)
            col++
            if (col >= columns) {
                col = 0
                row++
            }
        }
    }
    return out
}

private fun targetCells(
    controller: SettingsFocusController,
    layoutCells: Map<Int, GridCell>,
): Map<Int, GridCell> {
    val out = HashMap<Int, GridCell>()
    controller.itemIndices.forEachIndexed { target, item ->
        layoutCells[item]?.let { out[target] = it }
    }
    return out
}

private fun buildSourcesFocusLayout(repoCount: Int, sourceCount: Int): Pair<List<Int>, Map<Int, GridCell>> {
    val indices = ArrayList<Int>()
    val cells = HashMap<Int, GridCell>()
    fun add(itemIndex: Int, row: Int, col: Int) {
        val target = indices.size
        indices.add(itemIndex)
        cells[target] = GridCell(row, col)
    }
    // Lazy grid items: 0 add label, 1 input, 2 installed label, then repositories/empty text.
    add(1, row = 0, col = 0)
    for (i in 0 until repoCount) {
        add(3 + i, row = 1 + i, col = 0)
        add(3 + i, row = 1 + i, col = 1)
    }
    val repoListCount = if (repoCount > 0) repoCount else 1
    val sourcesStart = 3 + repoListCount + 1
    for (i in 0 until sourceCount) {
        add(sourcesStart + i, row = 1 + repoCount + i, col = 0)
    }
    return indices to cells
}

private class SettingsMemory {
    var activeTab: SettingsTab = SettingsTab.GENERAL
    var lastArea: SettingsArea = SettingsArea.PROFILE
    var profileButtonIndex: Int = 0
}

private val settingsMemories = HashMap<Long, SettingsMemory>()

internal fun resetSettingsNavigationMemory() {
    settingsMemories.clear()
}

private object SettingsDebugPrefs {
    private const val PREFS = "kawa_settings"
    private const val KEY_ADVANCED_UNLOCKED = "advanced_unlocked"
    private val prefs by lazy {
        KawaApp.instance.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    fun isUnlocked(): Boolean =
        runCatching { prefs.getBoolean(KEY_ADVANCED_UNLOCKED, false) }.getOrDefault(false)

    fun setUnlocked(value: Boolean) {
        runCatching { prefs.edit().putBoolean(KEY_ADVANCED_UNLOCKED, value).apply() }
    }
}

private class SettingsFocusController(val gridState: LazyGridState) {
    private val requesters = HashMap<Int, FocusRequester>()
    private var focusJob: Job? = null
    var itemIndices: List<Int> = emptyList()
    var currentIndex by mutableIntStateOf(0)
        private set

    val itemCount: Int get() = itemIndices.size

    fun requester(index: Int): FocusRequester = requesters.getOrPut(index) { FocusRequester() }

    fun onItemFocused(index: Int) {
        currentIndex = index
    }

    fun cancelFocus() {
        focusJob?.cancel()
        focusJob = null
    }

    suspend fun focusIndex(index: Int, attempts: Int = 12): Boolean {
        if (itemIndices.isEmpty()) return false
        val target = index.coerceIn(0, itemIndices.lastIndex)
        val listIndex = itemIndices.getOrNull(target) ?: return false
        val visible = gridState.layoutInfo.visibleItemsInfo.any { it.index == listIndex }
        if (!visible) {
            runCatching { gridState.scrollToItem(listIndex) }
            withFrameNanos { }
        }
        repeat(attempts) {
            val requester = requesters[target]
            if (requester != null) {
                val ok = runCatching { requester.requestFocus() }.getOrDefault(false)
                if (ok) {
                    currentIndex = target
                    return true
                }
            }
            withFrameNanos { }
        }
        return false
    }

    fun focus(index: Int, scope: CoroutineScope) {
        if (itemIndices.isEmpty()) return
        val target = index.coerceIn(0, itemIndices.lastIndex)
        currentIndex = target
        focusJob?.cancel()
        focusJob = scope.launch { focusIndex(target) }
    }
}

@Composable
fun SettingsScreen(
    onProfileRemoved: () -> Unit,
    onProfileChanged: () -> Unit = {},
    initialTab: SettingsTab? = null,
    onInitialTabConsumed: () -> Unit = {},
    pendingRepoUrl: String? = null,
    onPendingRepoUrlConsumed: () -> Unit = {},
) {
    var pendingConfirm by remember { mutableStateOf<ConfirmAction?>(null) }
    val colors = KawaTheme.colors
    val profiles = remember { Store.profiles() }
    var profile by remember { mutableStateOf(Store.activeProfile()) }
    var editingProfile by remember { mutableStateOf(false) }
    val memory = remember(profile.id) { settingsMemories.getOrPut(profile.id) { SettingsMemory() } }
    var advancedUnlocked by remember { mutableStateOf(SettingsDebugPrefs.isUnlocked()) }
    var generalTabTaps by remember { mutableIntStateOf(0) }
    var advancedTabTaps by remember { mutableIntStateOf(0) }
    var activeTab by remember(profile.id) {
        mutableStateOf(
            (initialTab ?: memory.activeTab).let {
                if (it == SettingsTab.ADVANCED && !advancedUnlocked) SettingsTab.GENERAL else it
            }
        )
    }
    val visibleTabs = remember(advancedUnlocked) {
        SettingsTab.values().filter { it != SettingsTab.ADVANCED || advancedUnlocked }
    }
    val configuration = LocalConfiguration.current
    val narrow = (configuration.uiMode and Configuration.UI_MODE_TYPE_MASK) !=
            Configuration.UI_MODE_TYPE_TELEVISION && configuration.screenWidthDp < 600
    val columns = if (narrow) 1 else 2
    val context = LocalContext.current
    val debuggable = remember {
        (context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
    }
    val navFocus = LocalFocusActiveNavTab.current
    val contentReturn = LocalContentFocusReturn.current
    val scope = rememberCoroutineScope()

    val generalListState = rememberLazyGridState()
    val sourceListState = rememberLazyGridState()
    val advancedListState = rememberLazyGridState()
    val generalController = remember(generalListState) { SettingsFocusController(generalListState) }
    val sourcesController = remember(sourceListState) { SettingsFocusController(sourceListState) }
    val advancedController = remember(advancedListState) { SettingsFocusController(advancedListState) }

    fun controllerFor(tab: SettingsTab): SettingsFocusController = when (tab) {
        SettingsTab.GENERAL -> generalController
        SettingsTab.SOURCES -> sourcesController
        SettingsTab.ADVANCED -> advancedController
    }

    val sourceRevision = Sources.revision
    val allSources = remember(sourceRevision) { Sources.all }
    val sourceCount = allSources.size
    val repoStatuses = SourceRepositories.repoState.value
    val repoCount = repoStatuses.size
    val (sourceItemIndices, sourceCells) = remember(repoCount, sourceCount) {
        buildSourcesFocusLayout(repoCount, sourceCount)
    }

    generalController.itemIndices = remember { listOf(3, 4, 5, 6, 8, 9) }
    sourcesController.itemIndices = sourceItemIndices
    advancedController.itemIndices = remember { listOf(1, 2, 3, 4, 5, 7) }
    val generalCells = remember(columns) {
        targetCells(generalController, computeGridCells(total = 10, fullWidth = setOf(0, 1, 2, 7), columns = columns))
    }
    val advancedCells = remember(columns) {
        targetCells(advancedController, computeGridCells(total = 8, fullWidth = setOf(0, 6), columns = columns))
    }

    var repoUrl by remember { mutableStateOf("") }
    var addingRepo by remember { mutableStateOf(false) }
    var refreshingRepoUrl by remember { mutableStateOf<String?>(null) }
    val repoBusy = addingRepo || refreshingRepoUrl != null
    var repoToast by remember { mutableStateOf<RepoToast?>(null) }
    var lastRepoToast by remember { mutableStateOf<RepoToast?>(null) }
    fun showRepoToast(text: String, error: Boolean = false) {
        val next = RepoToast(System.nanoTime(), text, error)
        repoToast = next
        lastRepoToast = next
    }
    LaunchedEffect(repoToast) {
        val current = repoToast ?: return@LaunchedEffect
        delay(if (current.error) 4200L else 2800L)
        if (repoToast == current) repoToast = null
    }
    fun onTabSelected(tab: SettingsTab) {
        activeTab = tab
        if (tab == SettingsTab.GENERAL) {
            advancedTabTaps = 0
            val taps = generalTabTaps + 1
            if (taps < 10) {
                generalTabTaps = taps
                return
            }
            generalTabTaps = 0
            val next = !advancedUnlocked
            advancedUnlocked = next
            SettingsDebugPrefs.setUnlocked(next)
            showRepoToast(t(if (next) "settings.debug_unlocked" else "settings.debug_hidden"))
            return
        }
        generalTabTaps = 0
        if (tab == SettingsTab.ADVANCED) {
            val taps = advancedTabTaps + 1
            if (taps < 10) {
                advancedTabTaps = taps
                return
            }
            advancedTabTaps = 0
            RepoUnlockRequest.pinPromptRequested = true
        }
    }

    fun addRepositoryUrl(rawUrl: String) {
        if (repoBusy || rawUrl.isBlank()) return
        scope.launch {
            addingRepo = true
            val result = SourceRepositories.addRepository(rawUrl)
            result.onSuccess {
                repoUrl = ""
                showRepoToast(
                    t("settings.repo_added", it.name, it.sources.size)
                )
            }.onFailure {
                showRepoToast(
                    t("common.error_with_message", it.message ?: t("settings.repo_load_failed")),
                    error = true
                )
            }
            addingRepo = false
        }
    }

    fun submitRepoUrl() {
        addRepositoryUrl(repoUrl)
    }
    LaunchedEffect(pendingRepoUrl) {
        val url = pendingRepoUrl ?: return@LaunchedEffect
        repoUrl = url
        addRepositoryUrl(url)
        onPendingRepoUrlConsumed()
    }

    val profileRow = remember(profile.id) { FocusRowMemory(memory.profileButtonIndex) }
    profileRow.itemCount = if (profiles.size > 1) 2 else 1
    val firstFocus = profileRow.requester(0)
    val tabFocuses = remember { SettingsTab.values().associateWith { FocusRequester() } }

    var lastArea by remember(profile.id) {
        mutableStateOf(if (initialTab != null) SettingsArea.TABS else memory.lastArea)
    }
    var restoreFocusTarget by remember { mutableStateOf<RestoreFocusTarget?>(null) }

    fun cancelPendingFocus() {
        generalController.cancelFocus()
        sourcesController.cancelFocus()
        advancedController.cancelFocus()
    }

    fun focusTab(tab: SettingsTab): Boolean {
        cancelPendingFocus()
        lastArea = SettingsArea.TABS
        return runCatching { tabFocuses.getValue(tab).requestFocus() }.getOrDefault(false)
    }

    fun focusTabContent(tab: SettingsTab) {
        val controller = controllerFor(tab)
        lastArea = SettingsArea.CONTENT
        controller.focus(controller.currentIndex, scope)
    }

    fun focusProfileCard(index: Int = profileRow.lastIndex) {
        cancelPendingFocus()
        lastArea = SettingsArea.PROFILE
        val target = index.coerceIn(0, (profileRow.itemCount - 1).coerceAtLeast(0))
        if (generalListState.firstVisibleItemIndex > 0) {
            scope.launch {
                runCatching { generalListState.scrollToItem(0) }
                withFrameNanos { }
                if (!profileRow.focus(target)) requestFocusNow(profileRow.requester(target))
            }
        } else if (!profileRow.focus(target)) {
            scope.launch { requestFocusNow(profileRow.requester(target)) }
        }
    }

    fun leaveToNav(area: SettingsArea) {
        cancelPendingFocus()
        lastArea = area
        navFocus()
    }

    val handleProfileKey: (Key) -> Boolean = { key ->
        when (key) {
            Key.DirectionLeft -> {
                cancelPendingFocus()
                if (profileRow.lastIndex > 0) {
                    profileRow.focus(profileRow.lastIndex - 1)
                } else {
                    focusTab(SettingsTab.GENERAL)
                }
                true
            }

            Key.DirectionRight -> {
                cancelPendingFocus()
                if (profileRow.lastIndex < profileRow.itemCount - 1) profileRow.focus(profileRow.lastIndex + 1)
                true
            }

            Key.DirectionUp -> true

            Key.DirectionDown -> {
                focusTabContent(SettingsTab.GENERAL)
                true
            }

            else -> false
        }
    }

    val handleTabKey: (SettingsTab, Key) -> Boolean = { tab, key ->
        val tabs = visibleTabs
        val idx = tabs.indexOf(tab)
        when (key) {
            Key.DirectionLeft -> {
                leaveToNav(SettingsArea.TABS)
                true
            }

            Key.DirectionRight -> {
                if (tab == SettingsTab.GENERAL) {
                    focusProfileCard(0)
                } else {
                    focusTabContent(tab)
                }
                true
            }

            Key.DirectionUp -> {
                if (idx > 0) {
                    focusTab(tabs[idx - 1])
                } else if (activeTab == SettingsTab.GENERAL) {
                    focusProfileCard()
                }
                true
            }

            Key.DirectionDown -> {
                if (idx < tabs.lastIndex) focusTab(tabs[idx + 1])
                true
            }

            else -> false
        }
    }

    LaunchedEffect(initialTab) {
        val requested = initialTab ?: return@LaunchedEffect
        activeTab = requested
        memory.activeTab = requested
        lastArea = SettingsArea.TABS
        focusTab(requested)
        onInitialTabConsumed()
    }

    fun moveContentFocus(
        controller: SettingsFocusController,
        index: Int,
        cells: Map<Int, GridCell>,
        direction: FocusDirection,
    ): Boolean {
        fun cellAt(i: Int): GridCell? = cells[i]

        fun horizontal(delta: Int): Int? {
            val cur = cellAt(index) ?: return null
            val next = index + delta
            val target = cellAt(next) ?: return null
            return if (target.row == cur.row) next else null
        }

        fun vertical(dir: Int): Int? {
            val cur = cellAt(index) ?: return null
            val candidates = cells.keys.mapNotNull { i ->
                val c = cellAt(i) ?: return@mapNotNull null
                if ((dir > 0 && c.row > cur.row) || (dir < 0 && c.row < cur.row)) i to c else null
            }
            if (candidates.isEmpty()) return null
            val nearestRow = if (dir > 0) candidates.minOf { it.second.row } else candidates.maxOf { it.second.row }
            val nearest = candidates.filter { it.second.row == nearestRow }
            return (nearest.firstOrNull { it.second.col == cur.col } ?: nearest.first()).first
        }

        when (direction) {
            FocusDirection.Left -> {
                val next = horizontal(-1)
                if (next != null) {
                    lastArea = SettingsArea.CONTENT
                    controller.focus(next, scope)
                } else {
                    focusTab(activeTab)
                }
                return true
            }

            FocusDirection.Right -> {
                horizontal(1)?.let { next ->
                    lastArea = SettingsArea.CONTENT
                    controller.focus(next, scope)
                }
                return true
            }

            FocusDirection.Up -> {
                val next = vertical(-1)
                if (next != null) {
                    lastArea = SettingsArea.CONTENT
                    controller.focus(next, scope)
                } else if (activeTab == SettingsTab.GENERAL) {
                    focusProfileCard()
                }
                return true
            }

            FocusDirection.Down -> {
                vertical(1)?.let { next ->
                    lastArea = SettingsArea.CONTENT
                    controller.focus(next, scope)
                }
                return true
            }

            else -> return false
        }
    }

    fun contentRowModifier(
        controller: SettingsFocusController,
        index: Int,
        cells: Map<Int, GridCell>,
    ): Modifier = Modifier.directionKeyHandler { key ->
        val direction = when (key) {
            Key.DirectionLeft -> FocusDirection.Left
            Key.DirectionRight -> FocusDirection.Right
            Key.DirectionUp -> FocusDirection.Up
            Key.DirectionDown -> FocusDirection.Down
            else -> return@directionKeyHandler false
        }
        moveContentFocus(controller, index, cells, direction)
    }

    val onRowFocusChanged: (SettingsFocusController, Int, Boolean) -> Unit = { controller, index, focused ->
        if (focused) {
            controller.onItemFocused(index)
            lastArea = SettingsArea.CONTENT
        }
    }

    LaunchedEffect(activeTab, lastArea, profileRow.lastIndex) {
        memory.activeTab = activeTab
        memory.lastArea = lastArea
        memory.profileButtonIndex = profileRow.lastIndex
    }

    val versionName = remember(context) { appVersionName(context) }
    var showCaptchaPreview by remember { mutableStateOf(false) }
    var showDnsPicker by remember { mutableStateOf(false) }
    var showLanguagePicker by remember { mutableStateOf(false) }
    var showSubtitlePicker by remember { mutableStateOf(false) }
    var subtitleLanguages by remember { mutableStateOf(Store.subtitleLanguages) }
    var forcedUpdate by remember { mutableStateOf<KawaUpdate?>(null) }
    val languageLabel = when (I18n.selected) {
        AppLanguage.SYSTEM -> "${t("settings.language.system")} (${systemLanguageName()})"
        AppLanguage.GERMAN -> t("settings.language.german")
        AppLanguage.ENGLISH -> t("settings.language.english")
    }
    PerfOverlayPrefs.load()
    val overlayEnabled = PerfOverlayPrefs.enabled.value
    RequestOverlayPrefs.load()
    val requestOverlayEnabled = RequestOverlayPrefs.enabled.value
    ErrorReports.load()
    val errorReportsEnabled = ErrorReports.enabled.value
    UpdatePrefs.load()
    val simulateUpdateEnabled = UpdatePrefs.simulateEnabled.value
    SkipIntroPrefs.load()
    val skipIntroEnabled = SkipIntroPrefs.enabled.value
    DnsSettings.load()
    val dnsSelectedId = DnsSettings.selectedId.value
    val dnsPreset = DnsSettings.presetById(dnsSelectedId)

    BackHandler(enabled = editingProfile) {
        editingProfile = false
    }
    BackHandler(enabled = showCaptchaPreview) {
        showCaptchaPreview = false
    }

    LaunchedEffect(editingProfile, showCaptchaPreview) {
        if (editingProfile || showCaptchaPreview) return@LaunchedEffect
        when (restoreFocusTarget) {
            RestoreFocusTarget.CAPTCHA -> {
                activeTab = SettingsTab.ADVANCED
                advancedController.focusIndex(5)
            }

            null -> when (lastArea) {
                SettingsArea.PROFILE -> {
                    if (activeTab != SettingsTab.GENERAL) activeTab = SettingsTab.GENERAL
                    focusProfileCard(memory.profileButtonIndex)
                }

                SettingsArea.TABS -> if (!focusTab(activeTab)) {
                    requestFocusNow(firstFocus)
                }

                SettingsArea.CONTENT -> {
                    val controller = controllerFor(activeTab)
                    if (!controller.focusIndex(controller.currentIndex)) {
                        requestFocusNow(firstFocus)
                    }
                }
            }
        }
        restoreFocusTarget = null
    }

    if (showCaptchaPreview) {
        CaptchaPreviewScreen(onClose = { showCaptchaPreview = false })
        return
    }


    if (editingProfile) {
        KawaBackground {
            ProfileEditorScreen(
                title = t("profile.edit"),
                initialName = profile.name,
                initialSeed = profile.avatarSeed,
                initialColor = profile.color,
                saveLabel = t("common.save"),
                onSave = { newName, newSeed, newColor ->
                    val updated = Store.updateProfile(profile.id, newName, avatarSeed = newSeed, color = newColor)
                    if (updated != null) {
                        profile = updated
                        onProfileChanged()
                    }
                    editingProfile = false
                },
            )
        }
        return
    }

    SideEffect {
        contentReturn?.onReturnFocus = {
            when (lastArea) {
                SettingsArea.PROFILE -> {
                    if (activeTab != SettingsTab.GENERAL) activeTab = SettingsTab.GENERAL
                    focusProfileCard(profileRow.lastIndex)
                    true
                }

                SettingsArea.TABS -> focusTab(activeTab)
                SettingsArea.CONTENT -> {
                    focusTabContent(activeTab)
                    true
                }
            }
        }
    }

    KawaBackground {
        Box(Modifier.fillMaxSize()) {
            Column(
                Modifier
                    .fillMaxSize()
                    .then(if (narrow) Modifier.imePadding() else Modifier)
                    .padding(horizontal = if (narrow) 16.dp else 40.dp)
                    .padding(top = 20.dp, bottom = 20.dp),
            ) {
                Text(
                    text = t("nav.settings"),
                    color = colors.text,
                    style = MaterialTheme.typography.titleLarge,
                )
                Spacer(Modifier.height(12.dp))

                val menu: @Composable () -> Unit = {
                    SettingsMenu(
                        tabs = visibleTabs,
                        activeTab = activeTab,
                        tabFocuses = tabFocuses,
                        onSelect = { onTabSelected(it) },
                        onTabKey = handleTabKey,
                        onTabFocusChanged = { tab, focused ->
                            if (focused) {
                                lastArea = SettingsArea.TABS
                                if (tab != SettingsTab.GENERAL) generalTabTaps = 0
                                if (tab != SettingsTab.ADVANCED) advancedTabTaps = 0
                                if (activeTab != tab) activeTab = tab
                            }
                        },
                        horizontal = narrow,
                        modifier = if (narrow) Modifier.fillMaxWidth() else Modifier.width(190.dp).fillMaxHeight(),
                    )
                }
                if (narrow) {
                    menu()
                    Spacer(Modifier.height(8.dp))
                }
                Row(Modifier.weight(1f).fillMaxWidth()) {
                    if (!narrow) {
                        menu()
                        Spacer(Modifier.width(20.dp))
                    }
                    Box(Modifier.weight(1f).fillMaxHeight()) {
                        when (activeTab) {
                            SettingsTab.GENERAL -> LazyVerticalGrid(
                                columns = GridCells.Fixed(columns),
                                state = generalListState,
                                modifier = Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                contentPadding = PaddingValues(bottom = 12.dp),
                            ) {
                                item(span = { GridItemSpan(maxLineSpan) }) {
                                    SettingsSectionLabel(t("settings.tab.profile"))
                                }
                                item(span = { GridItemSpan(maxLineSpan) }) {
                                    val cardModifier =
                                        Modifier
                                            .fillMaxWidth()
                                            .padding(bottom = 4.dp)
                                            .clip(SettingsCardShape)
                                            .background(colors.surface)
                                            .border(1.dp, colors.outline, SettingsCardShape)
                                            .directionKeyHandler { key -> handleProfileKey(key) }
                                            .padding(horizontal = 16.dp, vertical = 12.dp)
                                    val identity: @Composable (Modifier) -> Unit = { modifier ->
                                        Row(modifier, verticalAlignment = Alignment.CenterVertically) {
                                            ProfileAvatar(
                                                name = profile.name,
                                                colorIndex = profile.color,
                                                seed = profile.avatarSeed,
                                                size = 44.dp
                                            )
                                            Spacer(Modifier.width(14.dp))
                                            Column(Modifier.weight(1f)) {
                                                Text(
                                                    text = profile.name,
                                                    color = colors.text,
                                                    style = MaterialTheme.typography.titleMedium,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Text(
                                                    text = t("settings.active_profile"),
                                                    color = colors.textSecondary,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                    }
                                    val editAction: @Composable () -> Unit = {
                                        SecondaryButton(
                                            text = t("common.edit"),
                                            onClick = { editingProfile = true },
                                            icon = KawaIcons.Pencil,
                                            height = if (narrow) 48.dp else 46.dp,
                                            contentPaddingHorizontal = if (narrow) 10.dp else 22.dp,
                                            focusRequester = profileRow.requester(0),
                                            onFocusChanged = { focused ->
                                                if (focused) {
                                                    profileRow.onItemFocused(0)
                                                    lastArea = SettingsArea.PROFILE
                                                }
                                            },
                                        )
                                    }
                                    val deleteAction: @Composable () -> Unit = {
                                        if (profiles.size > 1) {
                                            SecondaryButton(
                                                text = t("profile.delete"),
                                                onClick = { pendingConfirm = ConfirmAction.DELETE_PROFILE },
                                                icon = KawaIcons.Trash,
                                                height = if (narrow) 48.dp else 46.dp,
                                                contentPaddingHorizontal = if (narrow) 10.dp else 22.dp,
                                                destructive = true,
                                                focusRequester = profileRow.requester(1),
                                                onFocusChanged = { focused ->
                                                    if (focused) {
                                                        profileRow.onItemFocused(1)
                                                        lastArea = SettingsArea.PROFILE
                                                    }
                                                },
                                            )
                                        }
                                    }
                                    if (narrow) {
                                        Column(
                                            cardModifier,
                                            verticalArrangement = Arrangement.spacedBy(10.dp),
                                            horizontalAlignment = Alignment.End,
                                        ) {
                                            Row(
                                                Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                identity(Modifier.weight(1f))
                                                editAction()
                                            }
                                            deleteAction()
                                        }
                                    } else {
                                        Row(cardModifier, verticalAlignment = Alignment.CenterVertically) {
                                            identity(Modifier.weight(1f))
                                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                                editAction()
                                                deleteAction()
                                            }
                                        }
                                    }
                                }
                                item(span = { GridItemSpan(maxLineSpan) }) {
                                    SettingsSectionLabel(
                                        t("settings.app_and_player"),
                                        Modifier.padding(top = 4.dp)
                                    )
                                }
                                item {
                                    SettingsActionRow(
                                        title = t("settings.show_skip_button"),
                                        subtitle = t("settings.show_skip_button_subtitle"),
                                        icon = KawaIcons.SkipNext,
                                        checked = skipIntroEnabled,
                                        onClick = { SkipIntroPrefs.setEnabled(!skipIntroEnabled) },
                                        modifier = contentRowModifier(generalController, 0, generalCells),
                                        focusRequester = generalController.requester(0),
                                        onFocusChanged = { focused ->
                                            onRowFocusChanged(generalController, 0, focused)
                                        },
                                    )
                                }
                                item {
                                    SettingsActionRow(
                                        title = t("settings.app_language"),
                                        subtitle = languageLabel,
                                        icon = KawaIcons.Language,
                                        selector = true,
                                        onClick = { showLanguagePicker = true },
                                        modifier = contentRowModifier(generalController, 1, generalCells),
                                        focusRequester = generalController.requester(1),
                                        onFocusChanged = { focused ->
                                            onRowFocusChanged(generalController, 1, focused)
                                        },
                                    )
                                }
                                item {
                                    SettingsActionRow(
                                        title = t("settings.dns_server"),
                                        subtitle = dnsPreset.name,
                                        icon = KawaIcons.World,
                                        selector = true,
                                        onClick = { showDnsPicker = true },
                                        modifier = contentRowModifier(generalController, 2, generalCells),
                                        focusRequester = generalController.requester(2),
                                        onFocusChanged = { focused ->
                                            onRowFocusChanged(generalController, 2, focused)
                                        },
                                    )
                                }
                                item {
                                    SettingsActionRow(
                                        title = t("settings.subtitles"),
                                        subtitle = subtitleLanguages.sorted().joinToString { code ->
                                            subtitleLanguageName(code, Locale.forLanguageTag(I18n.effectiveLanguage))
                                        }
                                            .ifEmpty { t("common.off") },
                                        icon = KawaIcons.Language,
                                        selector = true,
                                        onClick = { showSubtitlePicker = true },
                                        modifier = contentRowModifier(generalController, 3, generalCells)
                                            .semantics(mergeDescendants = true) {
                                                role = Role.Button
                                                onClick { showSubtitlePicker = true; true }
                                            },
                                        focusRequester = generalController.requester(3),
                                        onFocusChanged = { focused ->
                                            onRowFocusChanged(generalController, 3, focused)
                                        },
                                    )
                                }
                                item(span = { GridItemSpan(maxLineSpan) }) {
                                    SettingsSectionLabel(
                                        t("settings.data_section"),
                                        Modifier.padding(top = 8.dp)
                                    )
                                }
                                item {
                                    SettingsActionRow(
                                        title = t("settings.reset_continue"),
                                        subtitle = t("settings.reset_continue_subtitle"),
                                        icon = KawaIcons.RewindBackward10,
                                        onClick = { pendingConfirm = ConfirmAction.RESET_PROGRESS },
                                        modifier = contentRowModifier(generalController, 4, generalCells),
                                        focusRequester = generalController.requester(4),
                                        onFocusChanged = { focused ->
                                            onRowFocusChanged(generalController, 4, focused)
                                        },
                                    )
                                }
                                item {
                                    SettingsActionRow(
                                        title = t("settings.clear_cache"),
                                        subtitle = t("settings.clear_cache_subtitle"),
                                        icon = KawaIcons.Database,
                                        onClick = { pendingConfirm = ConfirmAction.CLEAR_CACHE },
                                        modifier = contentRowModifier(generalController, 5, generalCells),
                                        focusRequester = generalController.requester(5),
                                        onFocusChanged = { focused ->
                                            onRowFocusChanged(generalController, 5, focused)
                                        },
                                    )
                                }
                            }

                            SettingsTab.SOURCES -> LazyVerticalGrid(
                                columns = GridCells.Fixed(columns),
                                state = sourceListState,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .then(rememberSoftEdgeFade(sourceListState, top = 20.dp, bottom = 36.dp)),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                contentPadding = PaddingValues(bottom = 12.dp),
                            ) {
                                item(span = { GridItemSpan(maxLineSpan) }) {
                                    SettingsSectionLabel(t("settings.add_repository"))
                                }
                                item(span = { GridItemSpan(maxLineSpan) }) {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        TvTextField(
                                            value = repoUrl,
                                            keyboardType = KeyboardType.Uri,
                                            onValueChange = { repoUrl = it },
                                            placeholder = t("settings.https_github_com_user_repo"),
                                            modifier = Modifier.fillMaxWidth(),
                                            focusRequester = sourcesController.requester(0),
                                            imeAction = ImeAction.Done,
                                            onImeAction = { submitRepoUrl() },
                                            textStyle = MaterialTheme.typography.bodyLarge,
                                            maxLength = 400,
                                            onFocused = { focused ->
                                                onRowFocusChanged(sourcesController, 0, focused)
                                            },
                                            onDirectionKey = { direction ->
                                                moveContentFocus(sourcesController, 0, sourceCells, direction)
                                            },
                                        )
                                        if (narrow) {
                                            SecondaryButton(
                                                text = t("settings.add_repository"),
                                                onClick = { submitRepoUrl() },
                                                enabled = repoUrl.isNotBlank() && !repoBusy,
                                                loading = addingRepo,
                                                height = 48.dp,
                                                fillWidth = true,
                                            )
                                        }
                                    }
                                }
                                item(span = { GridItemSpan(maxLineSpan) }) {
                                    SettingsSectionLabel(
                                        t("settings.installed_repositories"),
                                        Modifier.padding(top = 8.dp)
                                    )
                                }
                                if (repoStatuses.isEmpty()) {
                                    item(span = { GridItemSpan(maxLineSpan) }) {
                                        Text(
                                            text = t("settings.no_repositories"),
                                            color = colors.textSecondary,
                                            style = MaterialTheme.typography.bodyMedium,
                                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                                        )
                                    }
                                } else {
                                    gridItemsIndexed(
                                        repoStatuses,
                                        key = { _, repo -> repo.url },
                                        span = { _, _ -> GridItemSpan(maxLineSpan) },
                                    ) { index, repo ->
                                        val refreshTarget = 1 + index * 2
                                        val removeTarget = refreshTarget + 1
                                        RepoCard(
                                            repo = repo,
                                            stacked = narrow,
                                            refreshing = refreshingRepoUrl == repo.url,
                                            onRefresh = {
                                                if (!repoBusy) {
                                                    scope.launch {
                                                        refreshingRepoUrl = repo.url
                                                        val result = SourceRepositories.refreshRepository(repo.url)
                                                        result.onSuccess {
                                                            showRepoToast(
                                                                t("settings.repo_updated", it.name, it.sources.size)
                                                            )
                                                        }.onFailure {
                                                            showRepoToast(
                                                                t(
                                                                    "common.error_with_message",
                                                                    it.message ?: t("repo.update_failed")
                                                                ),
                                                                error = true
                                                            )
                                                        }
                                                        refreshingRepoUrl = null
                                                    }
                                                }
                                            },
                                            onRemove = {
                                                if (!repoBusy && SourceRepositories.removeRepository(repo.url)) {
                                                    showRepoToast(
                                                        t("settings.repo_removed", repo.name)
                                                    )
                                                    scope.launch {
                                                        withFrameNanos { }
                                                        sourcesController.focusIndex(0)
                                                    }
                                                }
                                            },
                                            refreshModifier = contentRowModifier(
                                                sourcesController,
                                                refreshTarget,
                                                sourceCells
                                            ),
                                            removeModifier = contentRowModifier(
                                                sourcesController,
                                                removeTarget,
                                                sourceCells
                                            ),
                                            refreshFocusRequester = sourcesController.requester(refreshTarget),
                                            removeFocusRequester = sourcesController.requester(removeTarget),
                                            onRefreshFocusChanged = { focused ->
                                                onRowFocusChanged(sourcesController, refreshTarget, focused)
                                            },
                                            onRemoveFocusChanged = { focused ->
                                                onRowFocusChanged(sourcesController, removeTarget, focused)
                                            },
                                        )
                                    }
                                }
                                item(span = { GridItemSpan(maxLineSpan) }) {
                                    SettingsSectionLabel(
                                        t("settings.tab.sources"),
                                        Modifier.padding(top = 8.dp)
                                    )
                                }
                                if (allSources.isEmpty()) {
                                    item(span = { GridItemSpan(maxLineSpan) }) {
                                        Text(
                                            text = t("settings.no_sources_loaded"),
                                            color = colors.textSecondary,
                                            style = MaterialTheme.typography.bodyMedium,
                                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                                        )
                                    }
                                } else {
                                    gridItemsIndexed(
                                        allSources,
                                        key = { _, source -> source.id },
                                        span = { _, _ -> GridItemSpan(maxLineSpan) },
                                    ) { index, source ->
                                        val target = 1 + repoCount * 2 + index
                                        SourceSelectRow(
                                            source = source,
                                            enabled = Sources.isEnabled(source.id),
                                            onToggle = {
                                                val nextEnabled = !Sources.isEnabled(source.id)
                                                Sources.setEnabled(source.id, nextEnabled)
                                            },
                                            modifier = contentRowModifier(sourcesController, target, sourceCells),
                                            focusRequester = sourcesController.requester(target),
                                            onFocusChanged = { focused ->
                                                onRowFocusChanged(sourcesController, target, focused)
                                            },
                                        )
                                    }
                                }
                            }

                            SettingsTab.ADVANCED -> LazyVerticalGrid(
                                columns = GridCells.Fixed(columns),
                                state = advancedListState,
                                modifier = Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                contentPadding = PaddingValues(bottom = 12.dp),
                            ) {
                                item(span = { GridItemSpan(maxLineSpan) }) {
                                    SettingsSectionLabel(
                                        t("settings.overlays")
                                    )
                                }
                                item {
                                    SettingsActionRow(
                                        title = t("settings.performance_overlay"),
                                        subtitle = t("settings.performance_overlay_subtitle"),
                                        icon = KawaIcons.Settings,
                                        checked = overlayEnabled,
                                        onClick = { PerfOverlayPrefs.setEnabled(!overlayEnabled) },
                                        modifier = contentRowModifier(advancedController, 0, advancedCells),
                                        focusRequester = advancedController.requester(0),
                                        onFocusChanged = { focused ->
                                            onRowFocusChanged(advancedController, 0, focused)
                                        },
                                    )
                                }
                                item {
                                    SettingsActionRow(
                                        title = t("settings.request_overlay"),
                                        subtitle = t("settings.request_overlay_subtitle"),
                                        icon = KawaIcons.Server,
                                        checked = requestOverlayEnabled,
                                        onClick = { RequestOverlayPrefs.setEnabled(!requestOverlayEnabled) },
                                        modifier = contentRowModifier(advancedController, 1, advancedCells),
                                        focusRequester = advancedController.requester(1),
                                        onFocusChanged = { focused ->
                                            onRowFocusChanged(advancedController, 1, focused)
                                        },
                                    )
                                }
                                item {
                                    SettingsActionRow(
                                        title = t("settings.error_reports"),
                                        subtitle = t("settings.error_reports_subtitle"),
                                        icon = KawaIcons.AlertTriangle,
                                        checked = errorReportsEnabled,
                                        onClick = { ErrorReports.setEnabled(!errorReportsEnabled) },
                                        modifier = contentRowModifier(advancedController, 2, advancedCells),
                                        focusRequester = advancedController.requester(2),
                                        onFocusChanged = { focused ->
                                            onRowFocusChanged(advancedController, 2, focused)
                                        },
                                    )
                                }
                                item {
                                    SettingsActionRow(
                                        title = t("settings.simulate_update"),
                                        subtitle = t("settings.simulate_update_subtitle"),
                                        icon = KawaIcons.AlertTriangle,
                                        checked = simulateUpdateEnabled,
                                        onClick = {
                                            val next = !simulateUpdateEnabled
                                            UpdatePrefs.setSimulateEnabled(next)
                                            scope.launch { AppUpdater.checkNow(context, simulate = next) }
                                        },
                                        modifier = contentRowModifier(advancedController, 3, advancedCells),
                                        focusRequester = advancedController.requester(3),
                                        onFocusChanged = { focused ->
                                            onRowFocusChanged(advancedController, 3, focused)
                                        },
                                    )
                                }
                                item {
                                    SettingsActionRow(
                                        title = t("settings.force_update"),
                                        subtitle = t("settings.force_update_subtitle"),
                                        icon = KawaIcons.AlertTriangle,
                                        onClick = {
                                            scope.launch {
                                                AppUpdater.checkNow(context, simulate = true)
                                                val available = AppUpdater.available.value
                                                if (available != null) {
                                                    forcedUpdate = available
                                                } else {
                                                    showRepoToast(
                                                        t("update.check_failed"),
                                                        error = true
                                                    )
                                                }
                                            }
                                        },
                                        modifier = contentRowModifier(advancedController, 4, advancedCells),
                                        focusRequester = advancedController.requester(4),
                                        onFocusChanged = { focused ->
                                            onRowFocusChanged(advancedController, 4, focused)
                                        },
                                    )
                                }
                                item(span = { GridItemSpan(maxLineSpan) }) {
                                    SettingsSectionLabel(
                                        t("settings.development"),
                                        Modifier.padding(top = 8.dp)
                                    )
                                }
                                item {
                                    SettingsActionRow(
                                        title = t("settings.captcha_preview"),
                                        subtitle = t("settings.captcha_preview_subtitle"),
                                        icon = KawaIcons.AlertTriangle,
                                        onClick = {
                                            restoreFocusTarget = RestoreFocusTarget.CAPTCHA
                                            showCaptchaPreview = true
                                        },
                                        modifier = contentRowModifier(advancedController, 5, advancedCells),
                                        focusRequester = advancedController.requester(5),
                                        onFocusChanged = { focused ->
                                            onRowFocusChanged(advancedController, 5, focused)
                                        },
                                    )
                                }
                            }
                        }
                    }
                }

                if (!narrow || activeTab == SettingsTab.GENERAL) {
                    Spacer(Modifier.height(12.dp))
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.Start,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Image(
                            painter = painterResource(R.drawable.kawa_logo),
                            contentDescription = "Kawa",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.height(20.dp),
                        )
                        Text(
                            text = t("settings.version", versionName, if (debuggable) "Debug" else "Production"),
                            color = colors.textMuted,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                        )
                    }
                }
            }

            if (showDnsPicker) {
                DnsPickerDialog(
                    selectedId = dnsSelectedId,
                    onSelect = { id ->
                        DnsSettings.select(id)
                        showDnsPicker = false
                    },
                    onDismiss = { showDnsPicker = false },
                )
            }

            if (showSubtitlePicker) {
                SubtitleLanguageDialog(
                    selected = subtitleLanguages,
                    onChange = {
                        Store.subtitleLanguages = it
                        subtitleLanguages = it
                    },
                    onDismiss = { showSubtitlePicker = false },
                )
            }
            if (showLanguagePicker) {
                LanguagePickerDialog(
                    selected = I18n.selected,
                    onSelect = { language ->
                        I18n.selectLanguage(language)
                        showLanguagePicker = false
                    },
                    onDismiss = { showLanguagePicker = false },
                )
            }

            forcedUpdate?.let { update ->
                UpdateDialog(
                    update = update,
                    onDismiss = { forcedUpdate = null },
                )
            }

            val action = pendingConfirm
            if (action != null) {
                val dialogTitle: String
                val dialogMessage: String
                val confirmLabel: String
                when (action) {
                    ConfirmAction.RESET_PROGRESS -> {
                        dialogTitle = t("settings.reset_continue_confirm_title")
                        dialogMessage = t("settings.do_you_really_want_to_reset_your_progress_this_profile_s_continu")
                        confirmLabel = t("common.reset")
                    }

                    ConfirmAction.CLEAR_CACHE -> {
                        dialogTitle = t("settings.clear_cache_confirm_title")
                        dialogMessage = t("settings.do_you_really_want_to_clear_the_cache_images_and_feeds_will_be_r")
                        confirmLabel = t("settings.clear_cache")
                    }

                    ConfirmAction.DELETE_PROFILE -> {
                        dialogTitle = t("profile.delete_confirm_title")
                        dialogMessage = t("settings.delete_profile_message", profile.name)
                        confirmLabel = t("profile.delete")
                    }
                }
                DestructiveConfirmDialog(
                    title = dialogTitle,
                    message = dialogMessage,
                    confirmLabel = confirmLabel,
                    onDismiss = { pendingConfirm = null },
                    onConfirm = {
                        pendingConfirm = null
                        when (action) {
                            ConfirmAction.RESET_PROGRESS -> {
                                Store.clearProgress()
                                showRepoToast(t("settings.reset_continue_done"))
                            }

                            ConfirmAction.CLEAR_CACHE -> {
                                Net.clearCache()
                                Store.clearFeedCache()
                                Store.clearMetaCache()
                                ServerCache.clear()
                                UiCache.clear()
                                KawaApp.clearImageCaches()
                                showRepoToast(t("settings.clear_cache_done"))
                            }

                            ConfirmAction.DELETE_PROFILE -> {
                                Store.deleteProfile(profile.id)
                                onProfileRemoved()
                            }
                        }
                    },
                )
            }

            AnimatedVisibility(
                visible = repoToast != null,
                enter = fadeIn() + slideInVertically { it / 3 },
                exit = fadeOut() + slideOutVertically { it / 3 },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 40.dp, bottom = 20.dp),
            ) {
                val shown = repoToast ?: lastRepoToast
                if (shown != null) RepoToastPill(shown)
            }
        }
    }
}

@Composable
private fun SettingsMenu(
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
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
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
private fun SettingsSectionLabel(text: String, modifier: Modifier = Modifier) {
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
private fun SettingsActionRow(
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
                .padding(horizontal = 16.dp, vertical = 12.dp),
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
            Spacer(Modifier.width(8.dp))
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
                            iterations = if (focused) Int.MAX_VALUE else 0,
                            repeatDelayMillis = 1400,
                            initialDelayMillis = 600,
                            velocity = 32.dp,
                        ),
                    )
                }
            }
            if (!value.isNullOrBlank()) {
                Spacer(Modifier.width(12.dp))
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
                Spacer(Modifier.width(12.dp))
                SettingsToggle(checked = checked, focused = focused)
            } else {
                Spacer(Modifier.width(12.dp))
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
private fun SourceSelectRow(
    source: Source,
    enabled: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    onFocusChanged: (Boolean) -> Unit = {},
) {
    TvClickable(
        onClick = onToggle,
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
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SourceAvatar(
                sourceId = source.id,
                label = source.displayName,
                size = 40.dp,
                dimmed = !enabled,
            )
            Spacer(Modifier.width(12.dp))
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
            Spacer(Modifier.width(12.dp))
            SettingsToggle(checked = enabled, focused = focused)
        }
    }
}

@Composable
private fun systemLanguageName(): String =
    if (I18n.systemEffectiveLanguage == "de") t("settings.language.german") else t("settings.language.english")

@Composable
private fun SubtitleLanguageDialog(
    selected: Set<String>,
    onChange: (Set<String>) -> Unit,
    onDismiss: () -> Unit,
) {
    val options = remember {
        listOf(
            "de",
            "en",
            "fr",
            "es",
            "it",
            "pt",
            "nl",
            "pl",
            "tr",
            "ar",
            "hi",
            "ja",
            "ko",
            "zh",
            "ru",
            "uk",
            "sv",
            "da",
            "no",
            "fi"
        )
    }
    val locale = Locale.forLanguageTag(I18n.effectiveLanguage)
    val first = remember { FocusRequester() }
    val shape = RoundedCornerShape(16.dp)
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        ProvideKawaDensity {
            val colors = KawaTheme.colors
            ModalBackdrop(
                onDismiss = onDismiss,
                scrimColor = colors.window.copy(alpha = 0.72f),
                contentAlignment = Alignment.Center,
            ) { panel ->
                Column(
                    panel.width(420.dp).heightIn(max = 520.dp).clip(shape)
                        .background(colors.window.copy(alpha = 0.97f))
                        .border(1.dp, colors.outlineStrong, shape)
                        .padding(16.dp),
                ) {
                    Text(
                        t("settings.subtitles"), color = colors.textMuted, style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                    Text(
                        t("settings.subtitles_hint"), color = colors.textSecondary,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 12.dp).padding(bottom = 8.dp),
                    )
                    val listState = rememberLazyListState()
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.weight(1f, fill = false)
                            .then(rememberSoftEdgeFade(listState, top = 20.dp, bottom = 20.dp)),
                    ) {
                        itemsIndexed(options, key = { _, code -> code }) { index, code ->
                            val checked = code in selected
                            val toggle = { onChange(if (checked) selected - code else selected + code) }
                            LanguageOptionRow(
                                title = subtitleLanguageName(code, locale),
                                isSelected = checked,
                                requester = if (index == 0) first else null,
                                onSelect = toggle,
                                modifier = Modifier.semantics(mergeDescendants = true) {
                                    role = Role.Checkbox
                                    toggleableState = ToggleableState(checked)
                                    onClick { toggle(); true }
                                },
                            )
                        }
                    }
                    PrimaryButton(
                        text = t("common.done"),
                        onClick = onDismiss,
                        fillWidth = true,
                        modifier = Modifier.fillMaxWidth().padding(top = 12.dp).semantics(mergeDescendants = true) {
                            role = Role.Button
                            onClick { onDismiss(); true }
                        },
                    )
                }
                LaunchedEffect(Unit) { requestFocusNow(first, attempts = 24) }
            }
        }
    }
}

private fun subtitleLanguageName(code: String, locale: Locale): String =
    Locale.forLanguageTag(code).getDisplayLanguage(locale)

@Composable
private fun LanguageOptionRow(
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

@Composable
private fun LanguagePickerDialog(
    selected: AppLanguage,
    onSelect: (AppLanguage) -> Unit,
    onDismiss: () -> Unit,
) {
    val options = remember {
        listOf(
            Triple(AppLanguage.SYSTEM, "settings.language.system", "settings.language.subtitle"),
            Triple(AppLanguage.GERMAN, "settings.language.german", null),
            Triple(AppLanguage.ENGLISH, "settings.language.english", null),
        )
    }
    val requesters = remember(options) {
        options.associate { it.first to FocusRequester() }
    }
    LaunchedEffect(selected) {
        val target = requesters[selected] ?: requesters[AppLanguage.SYSTEM]
        if (target != null) requestFocusNow(target, attempts = 24)
    }
    val shape = RoundedCornerShape(16.dp)
    Dialog(
        onDismissRequest = { onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        ProvideKawaDensity {
            val colors = KawaTheme.colors
            ModalBackdrop(
                onDismiss = onDismiss,
                scrimColor = colors.window.copy(alpha = 0.72f),
                contentAlignment = Alignment.Center,
            ) { panelModifier ->
                Column(
                    modifier = panelModifier
                        .width(420.dp)
                        .clip(shape)
                        .background(colors.window.copy(alpha = 0.97f))
                        .border(1.dp, colors.outlineStrong, shape)
                        .padding(16.dp),
                ) {
                    Text(
                        text = t("settings.app_language"),
                        color = colors.textMuted,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                    options.forEach { (option, titleKey, detailKey) ->
                        LanguageOptionRow(
                            title = if (option == AppLanguage.SYSTEM) {
                                "${t(titleKey)} (${systemLanguageName()})"
                            } else t(titleKey),
                            detail = detailKey?.let { t(it) },
                            isSelected = option == selected,
                            requester = requesters[option],
                            onSelect = { onSelect(option) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DnsPickerDialog(
    selectedId: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val presets = remember { DnsSettings.presets }
    val requesters = remember(presets) { presets.associate { it.id to FocusRequester() } }
    val selectedIndex = presets.indexOfFirst { it.id == selectedId }.takeIf { it >= 0 }
        ?: 0
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = (selectedIndex - 2).coerceAtLeast(0),
    )
    LaunchedEffect(selectedId) {
        val target = requesters[presets.getOrNull(selectedIndex)?.id] ?: requesters[presets.firstOrNull()?.id]
        if (target != null) requestFocusNow(target, attempts = 24)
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
                contentAlignment = Alignment.Center,
            ) { panelModifier ->
                Column(
                    modifier = panelModifier
                        .width(420.dp)
                        .heightIn(max = 480.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(colors.window.copy(alpha = 0.97f))
                        .border(1.dp, colors.outlineStrong, RoundedCornerShape(16.dp))
                        .padding(16.dp),
                ) {
                    Text(
                        text = t("settings.dns_server"),
                        color = colors.textMuted,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 400.dp),
                    ) {
                        itemsIndexed(presets, key = { _, preset -> preset.id }) { _, preset ->
                            val selected = preset.id == selectedId
                            TvClickable(
                                onClick = { onSelect(preset.id) },
                                modifier = Modifier.fillMaxWidth(),
                                focusRequester = requesters[preset.id],
                            ) { focused ->
                                val shape = RoundedCornerShape(10.dp)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(shape)
                                        .background(if (focused) colors.surfaceFocused else Color.Transparent)
                                        .then(
                                            if (focused) Modifier.border(
                                                2.dp,
                                                colors.focusRing,
                                                shape
                                            ) else Modifier
                                        )
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            text = preset.name,
                                            color = if (focused || selected) colors.text else colors.textSecondary,
                                            style = MaterialTheme.typography.titleMedium,
                                            maxLines = 1,
                                        )
                                        Text(
                                            text = preset.detail,
                                            color = colors.textMuted,
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    if (selected) {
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
                    }
                }
            }
        }
    }
}

@Suppress("DEPRECATION")
private fun appVersionName(context: Context): String {
    val pm = context.packageManager
    return runCatching {
        val info = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(context.packageName, android.content.pm.PackageManager.PackageInfoFlags.of(0))
        } else {
            pm.getPackageInfo(context.packageName, 0)
        }
        info.versionName
    }.getOrNull()?.takeIf { it.isNotBlank() } ?: "1.0.0"
}
