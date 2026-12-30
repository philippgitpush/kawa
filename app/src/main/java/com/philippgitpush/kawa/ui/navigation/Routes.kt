package com.philippgitpush.kawa.ui

import com.philippgitpush.kawa.data.EpisodeItem
import com.philippgitpush.kawa.data.MediaDetails
import com.philippgitpush.kawa.data.MediaSummary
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
