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
    fun backgroundImagePostersAreExtractedAndUpgraded() {
        val doc = org.jsoup.Jsoup.parse(
            "<a href='/item/x/'><div class='cover' style=\"background-image: url('https://example.test/a-120x68.webp');\"></div></a>"
        )
        val policy = com.philippgitpush.kawa.data.ImagePolicyConfig(
            rewrites = listOf(
                com.philippgitpush.kawa.data.ImageRewrite(
                    regex = Regex("-\\d+x\\d+(?=\\.(?:jpe?g|png|webp|gif)(?:\\?|$))"),
                    replace = "",
                )
            )
        )
        assertEquals(
            "https://example.test/a.webp",
            com.philippgitpush.kawa.data.imageUrl("https://example.test/", doc.selectFirst(".cover"), policy = policy),
        )
    }

    @Test
    fun landscapeThumbnailsAreDetectedByAspectRatio() {
        assertTrue(com.philippgitpush.kawa.ui.isLandscapeThumbnail(160, 90))
        assertFalse(com.philippgitpush.kawa.ui.isLandscapeThumbnail(100, 100))
        assertFalse(com.philippgitpush.kawa.ui.isLandscapeThumbnail(90, 160))
        assertFalse(com.philippgitpush.kawa.ui.isLandscapeThumbnail(110, 100))
        assertFalse(com.philippgitpush.kawa.ui.isLandscapeThumbnail(160, 0))
    }

    @Test
    fun scheduleRequiresAnExplicitOffsetAndValidDate() {
        val expected = java.time.Instant.parse("2027-01-06T13:00:00Z").toEpochMilli()
        assertEquals(expected, com.philippgitpush.kawa.data.parseReleaseTime("2027-01-06T20:00:00+07:00"))
        assertEquals(expected, com.philippgitpush.kawa.data.parseReleaseTime("2027-01-06T13:00:00.000Z"))
        assertEquals(null, com.philippgitpush.kawa.data.parseReleaseTime("2027-01-06T20:00:00"))
        assertEquals(null, com.philippgitpush.kawa.data.parseReleaseTime("2027-02-30T20:00:00Z"))
    }

    @Test
    fun sourceMinimumVersionIsInclusiveAndNumeric() {
        val updater = com.philippgitpush.kawa.data.AppUpdater
        assertTrue(updater.isNewerVersion("1.10.0", "1.9.9"))
        assertFalse(updater.isNewerVersion("1.7.0", "1.7.0"))
        assertFalse(updater.isNewerVersion("1.7", "1.7.1"))
    }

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
