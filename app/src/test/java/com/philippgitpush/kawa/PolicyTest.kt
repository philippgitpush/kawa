package com.philippgitpush.kawa

import androidx.compose.ui.input.key.Key
import com.philippgitpush.kawa.data.isProgressComplete

import com.philippgitpush.kawa.ui.cueIndex
import com.philippgitpush.kawa.ui.floatsOverDock
import com.philippgitpush.kawa.ui.gridMoveTarget
import com.philippgitpush.kawa.ui.isRegularSeason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PolicyTest {
    @Test
    fun gridRejectsInvalidInputsAndNonDirectionalKeys() {
        assertEquals(-1, gridMoveTarget(0, 0, 3, Key.DirectionDown, 0))
        assertEquals(-1, gridMoveTarget(0, 5, 0, Key.DirectionRight))
        assertEquals(-1, gridMoveTarget(-1, 5, 3, Key.DirectionDown))
        assertEquals(-1, gridMoveTarget(1, 5, 3, Key.Enter))
    }

    @Test
    fun horizontalMovesNeverWrapOrEnterMissingCells() {
        assertEquals(0, gridMoveTarget(1, 5, 3, Key.DirectionLeft))
        assertEquals(2, gridMoveTarget(1, 5, 3, Key.DirectionRight))
        assertEquals(-1, gridMoveTarget(2, 5, 3, Key.DirectionRight))
        assertEquals(-1, gridMoveTarget(3, 5, 3, Key.DirectionLeft))
        assertEquals(-1, gridMoveTarget(4, 5, 3, Key.DirectionRight, 5))
    }

    @Test
    fun verticalMovesKeepColumnUntilLoadMoreRow() {
        assertEquals(-1, gridMoveTarget(2, 5, 3, Key.DirectionUp))
        assertEquals(0, gridMoveTarget(3, 5, 3, Key.DirectionUp))
        assertEquals(4, gridMoveTarget(1, 5, 3, Key.DirectionDown, 5))
        assertEquals(-1, gridMoveTarget(2, 5, 3, Key.DirectionDown))
        assertEquals(5, gridMoveTarget(2, 5, 3, Key.DirectionDown, 5))
        assertEquals(5, gridMoveTarget(4, 5, 3, Key.DirectionDown, 5))
        assertEquals(4, gridMoveTarget(5, 5, 3, Key.DirectionUp, 5))
        assertEquals(-1, gridMoveTarget(5, 5, 3, Key.DirectionDown, 5))
    }

    @Test
    fun cueIndexSelectsLatestStartAtOrBeforePlaybackTime() {
        val starts = listOf(10L, 20L, 40L)
        assertEquals(-1, cueIndex(emptyList(), 10L))
        assertEquals(-1, cueIndex(starts, 9L))
        assertEquals(0, cueIndex(starts, 10L))
        assertEquals(0, cueIndex(starts, 19L))
        assertEquals(1, cueIndex(starts, 20L))
        assertEquals(1, cueIndex(starts, 39L))
        assertEquals(2, cueIndex(starts, 40L))
        assertEquals(2, cueIndex(starts, 41L))
    }

    @Test
    fun completionRequiresPositivePositionAndDurationEvenForShortDurations() {
        assertFalse(isProgressComplete(-1L, 10L))
        assertFalse(isProgressComplete(0L, 10L))
        assertFalse(isProgressComplete(1L, 0L))
        assertFalse(isProgressComplete(1L, -1L))
        assertTrue(isProgressComplete(1L, 10L))
    }

    @Test
    fun completionIncludesExactlyOneMinuteRemainingAndOvershoot() {
        assertFalse(isProgressComplete(59_999L, 120_000L))
        assertTrue(isProgressComplete(60_000L, 120_000L))
        assertTrue(isProgressComplete(60_001L, 120_000L))
        assertTrue(isProgressComplete(120_000L, 120_000L))
        assertTrue(isProgressComplete(120_001L, 120_000L))
    }

    @Test
    fun nothingFloatsWithoutBottomNavigation() {
        for (settings in listOf(false, true)) {
            for (preview in listOf(false, true)) {
                assertFalse("settings=$settings, preview=$preview", floatsOverDock(false, settings, preview))
            }
        }
    }

    @Test
    fun bottomNavigationFloatsExceptInSettingsWithoutPreview() {
        assertTrue(floatsOverDock(true, settings = false, preview = false))
        assertTrue(floatsOverDock(true, settings = false, preview = true))
        assertFalse(floatsOverDock(true, settings = true, preview = false))
        assertTrue(floatsOverDock(true, settings = true, preview = true))
    }

    @Test
    fun onlyZeroIsSpecialUnlessExplicitlyExcluded() {
        assertFalse(isRegularSeason(0, excluded = false))
        for (number in listOf(null, -1, 1)) {
            assertTrue("number=$number", isRegularSeason(number, excluded = false))
            assertFalse("number=$number", isRegularSeason(number, excluded = true))
        }
        assertFalse(isRegularSeason(0, excluded = true))
    }

}
