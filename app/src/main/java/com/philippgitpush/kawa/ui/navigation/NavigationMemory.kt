package com.philippgitpush.kawa.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import com.philippgitpush.kawa.data.EpisodeItem
import com.philippgitpush.kawa.data.GenreRef
import com.philippgitpush.kawa.data.HomeFeed
import com.philippgitpush.kawa.data.MediaDetails
import com.philippgitpush.kawa.data.MediaPage
import com.philippgitpush.kawa.data.MediaSummary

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

    fun cachedEpisodes(key: String): List<EpisodeItem>? {
        val cached = episodes[key] ?: return null
        val now = System.currentTimeMillis()
        if (cached.any { ep -> ep.releaseAtMs?.let { it <= now } == true }) {
            episodes.remove(key)
            return null
        }
        return cached
    }

    fun clear() {
        feeds.clear()
        genres.clear()
        episodes.clear()
        episodeThumbs.clear()
        details.clear()
        searchResults.clear()
    }
}

internal object NavigationMemory {
    val homeListStates = HashMap<String, LazyListState>()
    val homeRowStates = HashMap<String, LazyListState>()
    val homeFocus = HashMap<String, HomeFocus>()

    /** Last focused item index per home row, keyed by "sourceId|rowKey". */
    val homeRowFocus = HashMap<String, Int>()
    val searchMemories = HashMap<String, SearchMemory>()
    val favoritesMemories = HashMap<Long, FavoritesMemory>()
}

internal fun resetProfileNavigationState() {
    resetHomeFocusMemory()
    resetSearchNavigationMemory()
    resetDetailMemory()
    resetSettingsNavigationMemory()
    NavigationMemory.favoritesMemories.clear()
}
