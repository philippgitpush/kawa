package com.philippgitpush.kawa.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerPersistenceTest {
    @Test
    fun previewTargetsProgressThresholdAndResumesQuickly() {
        val schedule = PreviewSchedule()
        assertEquals(3_000L, schedule.initialDelay(0L))
        assertEquals(1_000L, schedule.initialDelay(2_000L))
        assertEquals(350L, schedule.initialDelay(90_000L))
    }

    @Test
    fun failedCopiesRetryWithBoundedBackoffAndSuccessResetsIt() {
        val schedule = PreviewSchedule()
        assertEquals(listOf(1_000L, 2_000L, 4_000L, 8_000L, 8_000L), List(5) { schedule.afterAttempt(false) })
        assertEquals(12_000L, schedule.afterAttempt(true))
        assertEquals(1_000L, schedule.afterAttempt(false))
    }

    private val owner = PlaybackOwner(7L, "show|1|episode-a")
    private val sample = ProgressSample(owner, 12_000L, 3_600_000L, null, null)

    @Test
    fun requiresBothLoadedAndExpectedEpisodeAndOriginalProfile() {
        assertTrue(owner.matches(7L, owner.mediaId, owner.mediaId))
        assertFalse(owner.matches(8L, owner.mediaId, owner.mediaId))
        assertFalse(owner.matches(7L, "episode-b", owner.mediaId))
        assertFalse(owner.matches(7L, owner.mediaId, "episode-b"))
        assertFalse(owner.matches(7L, owner.mediaId, null))
    }

    @Test
    fun periodicDuplicatesAreSkippedButFinalSavesAlwaysRun() {
        assertTrue(sample.needsWrite(null, false))
        assertFalse(sample.needsWrite(sample.copy(), false))
        assertTrue(sample.needsWrite(sample, true))
        assertTrue(sample.copy(position = 8_000L).needsWrite(sample, false))
        assertTrue(sample.copy(duration = 0L).needsWrite(sample, false))
        assertTrue(sample.copy(thumbnail = "frame.jpg").needsWrite(sample, false))
        assertTrue(sample.copy(owner = owner.copy(mediaId = "episode-b")).needsWrite(sample, false))
    }

    @Test
    fun watchedTicksCoalesceWithoutLosingLateNextEpisodeOrReplay() {
        val watched = sample.copy(position = sample.duration - 1000L)
        val end = watched.copy(position = sample.duration)
        assertTrue(watched.needsWrite(sample, false))
        assertFalse(end.needsWrite(watched, false))
        assertTrue(end.copy(nextId = "episode-b").needsWrite(watched, false))
        assertTrue(end.needsWrite(watched, true))
        assertTrue(sample.needsWrite(end, false))
    }
}
