package com.philippgitpush.kawa.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.key
import com.philippgitpush.kawa.data.LanguageKind

internal data class LangOption(val kind: LanguageKind, val label: String)

enum class DetailStage { OVERVIEW, EPISODES }

/**
 * Per-title detail state that survives the route being unmounted while the player is open.
 * Mirrors the LazyListState retention pattern used by UiCache for home rows.
 */
internal class DetailMemoryState {
    var seasonId: String? = null
    var focusedSeasonId: String? = null
    var focusedEpisodeId: String? = null
    val focusedEpisodeBySeason = HashMap<String, String>()
    val episodeListState = LazyListState()
    val seasonListState = LazyListState()
}

internal object DetailMemory {
    private val entries = HashMap<String, DetailMemoryState>()
    fun forKey(key: String): DetailMemoryState = entries.getOrPut(key) { DetailMemoryState() }
    fun clear() = entries.clear()
}

internal fun resetDetailMemory() {
    DetailMemory.clear()
}
