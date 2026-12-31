package com.philippgitpush.kawa.ui

import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

class BrowseLayoutTest {
    @Test
    fun rowsAlignWithScreenGuttersInBothDirections() {
        for (portrait in listOf(true, false)) {
            val layout = BrowseLayout.forScreen(portrait)
            assertEquals(if (portrait) 16.dp else 40.dp, layout.gutter)
            assertEquals(if (portrait) 12.dp else 16.dp, layout.cardGap)
            for (direction in LayoutDirection.values()) {
                assertEquals(layout.gutter, layout.rowPadding.calculateLeftPadding(direction))
                assertEquals(layout.gutter, layout.rowPadding.calculateRightPadding(direction))
            }
        }
    }

    @Test
    fun coverOrientationIsIndependentOfScreenLayout() {
        val portrait = BrowseLayout.forScreen(true)
        val wide = BrowseLayout.forScreen(false)
        assertEquals(128.dp, portrait.coverWidth(false))
        assertEquals(200.dp, portrait.coverWidth(true))
        assertEquals(148.dp, wide.coverWidth(false))
        assertEquals(220.dp, wide.coverWidth(true))
        assertEquals(135.dp, portrait.continueHeight)
        assertEquals(162.dp, wide.continueHeight)
    }

    @Test
    fun coversScaleUpOnWideScreensAndClampForVeryLargeDisplays() {
        val phone = BrowseLayout.forScreen(false, 360.dp)
        val tablet = BrowseLayout.forScreen(false, 1280.dp)
        val fourK = BrowseLayout.forScreen(false, 1920.dp)
        val eightK = BrowseLayout.forScreen(false, 3840.dp)
        assertEquals(148.dp, phone.coverWidth(false))
        assertEquals(148.dp * 1.28f, tablet.coverWidth(false))
        assertEquals(148.dp * 1.92f, fourK.coverWidth(false))
        assertEquals(148.dp * 2f, eightK.coverWidth(false))
        assertEquals(148.dp * 2f, BrowseLayout.forScreen(false, 7680.dp).coverWidth(false))
        assertEquals(128.dp, BrowseLayout.forScreen(true, 360.dp).coverWidth(false))
        assertEquals(128.dp * 1.28f, tablet.gridMinCardWidth(false))
        assertEquals(220.dp * 1.92f, fourK.gridMinCardWidth(true))
    }

    @Test
    fun portraitRotationUsesTheSameLongestEdgeScale() {
        val portraitTablet = BrowseLayout.forScreen(true, 1280.dp)
        val landscapeTablet = BrowseLayout.forScreen(false, 1280.dp)
        assertEquals(128.dp * 1.28f, portraitTablet.coverWidth(false))
        assertEquals(200.dp * 1.28f, portraitTablet.coverWidth(true))
        assertEquals(16.dp * 1.28f, portraitTablet.gutter)
        assertEquals(12.dp * 1.28f, portraitTablet.cardGap)
        assertEquals(148.dp * 1.28f, landscapeTablet.coverWidth(false))
    }

    @Test
    fun focusClearanceIncludesScaleAndOutlineOnEachAxis() {
        assertEquals(6.dp, BrowseLayout.focusInset(160.dp))
        assertEquals(8.dp, BrowseLayout.focusInset(240.dp))
    }
}
