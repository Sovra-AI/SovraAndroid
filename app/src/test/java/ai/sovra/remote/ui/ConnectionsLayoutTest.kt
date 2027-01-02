package ai.sovra.remote.ui

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectionsLayoutTest {
    @Test
    fun compactAndNarrowWidthsUseSinglePane() {
        val phone = connectionsPaneLayout(availableWidth = 320.dp, foldStart = null, foldEnd = null, fontScale = 1f)
        assertFalse(phone.twoPane)
        assertEquals(0.dp, phone.gutterWidth)
        assertEquals(0.dp, phone.singleInsetStart)
        assertEquals(0.dp, phone.singleInsetEnd)

        val narrow = connectionsPaneLayout(availableWidth = 540.dp, foldStart = null, foldEnd = null, fontScale = 1f)
        assertFalse(narrow.twoPane)

        val largeText = connectionsPaneLayout(availableWidth = 640.dp, foldStart = null, foldEnd = null, fontScale = 1.25f)
        assertFalse(largeText.twoPane)
    }

    @Test
    fun expandedWidthsWithoutFoldUseBalancedTwoPane() {
        val medium = connectionsPaneLayout(availableWidth = 720.dp, foldStart = null, foldEnd = null, fontScale = 1f)
        assertTrue(medium.twoPane)
        assertEquals(288.dp, medium.listWidth)
        assertEquals(18.dp, medium.gutterWidth)

        val tablet = connectionsPaneLayout(availableWidth = 1024.dp, foldStart = null, foldEnd = null, fontScale = 1f)
        assertTrue(tablet.twoPane)
        assertEquals(340.dp, tablet.listWidth)
        assertEquals(Space.large, tablet.gutterWidth)
    }

    @Test
    fun verticalFoldUsesHingeSafeGapOrLargerSide() {
        val unfolded = connectionsPaneLayout(availableWidth = 840.dp, foldStart = 410.dp, foldEnd = 430.dp, fontScale = 1f)
        assertTrue(unfolded.twoPane)
        assertEquals(410.dp, unfolded.listWidth)
        assertEquals(20.dp, unfolded.gutterWidth)

        val thinFold = connectionsPaneLayout(availableWidth = 720.dp, foldStart = 359.dp, foldEnd = 361.dp, fontScale = 1f)
        assertTrue(thinFold.twoPane)
        assertEquals(359.dp, thinFold.listWidth)
        assertEquals(18.dp, thinFold.gutterWidth)

        val offCenterNarrow = connectionsPaneLayout(availableWidth = 600.dp, foldStart = 180.dp, foldEnd = 200.dp, fontScale = 1f)
        assertFalse(offCenterNarrow.twoPane)
        assertEquals(200.dp, offCenterNarrow.singleInsetStart)
        assertEquals(0.dp, offCenterNarrow.singleInsetEnd)
    }
}
