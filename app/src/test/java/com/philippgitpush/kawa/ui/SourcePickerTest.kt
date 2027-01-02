package com.philippgitpush.kawa.ui

import com.philippgitpush.kawa.data.LanguageKind
import com.philippgitpush.kawa.data.StreamServer
import org.junit.Assert.assertEquals
import org.junit.Test

class SourcePickerTest {
    private val current = StreamServer("A", "de", LanguageKind.DUB, "Deutsch (Dub)", "1", "")

    @Test
    fun prefersCurrentTrackAndKeepsQualityAndSubtitleVariants() {
        val sub = current.copy(languageKind = LanguageKind.SUB, languageLabel = "Deutsch (Sub)", playUrl = "2")
        val dub = current.copy(provider = "B", playUrl = "3")
        val duplicate = dub.copy(provider = " b ", playUrl = "4")
        val hd = dub.copy(quality = "1080p", playUrl = "5")
        assertEquals(
            listOf(listOf(dub, hd), listOf(sub)),
            groupedAlternatives(listOf(sub, current, dub, duplicate, hd), current)
        )
    }

    @Test
    fun prePlaybackCountsDistinctChoicesNotLinks() {
        val backup = current.copy(playUrl = "2")
        val sub = current.copy(languageKind = LanguageKind.SUB, playUrl = "3")
        val hd = current.copy(quality = "1080p", playUrl = "4")
        assertEquals(listOf(current), playbackChoices(listOf(current, backup)))
        assertEquals(listOf(current, sub, hd), playbackChoices(listOf(current, backup, sub, hd)))
    }

    @Test
    fun hidesSwitchWhenNoAlternativeExists() {
        assertEquals(
            emptyList<List<StreamServer>>(),
            groupedAlternatives(listOf(current, current.copy(playUrl = "")), current)
        )
    }
}
