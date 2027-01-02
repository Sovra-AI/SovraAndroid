package ai.sovra.remote.ui

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When a bar floats over an Artifacts page, and where it is when it goes with the words instead. */
class ArtifactBarsTest {
    private var toEdge = Int.MAX_VALUE
    private fun bar(page: Int, atBottom: Boolean = false) = BarOverPage(atBottom) { toEdge }.apply { measured(100, page, 50.dp) }

    @Test fun aBarFloatsOverATallPageOnly() {
        assertTrue(barFloats(100, 300))
        assertFalse(barFloats(100, 299))
        assertTrue("no bar covers nothing", barFloats(0, 0))
    }

    @Test fun aFloatingBarStaysWhereItIs() {
        val bar = bar(page = 600)
        bar.moved(-500f)
        assertEquals(0, bar.hidden())
        // The keyboard comes up: the search box that is being typed in is still there.
        bar.measured(100, 200, 50.dp)
        assertEquals(0, bar.hidden())
    }

    @Test fun inALowWindowItGoesWithTheWordsAndComesBackWithThem() {
        val bar = bar(page = 200)
        bar.moved(-30f)
        assertEquals(30, bar.hidden())
        assertEquals(35f, bar.fade().value, 0.01f)
        bar.moved(-500f)
        assertEquals(100, bar.hidden())
        assertEquals(0f, bar.fade().value, 0.01f)
        bar.moved(40f)
        assertEquals(60, bar.hidden())
        bar.show()
        assertEquals(0, bar.hidden())
        // A taller window has room for it again.
        bar.moved(-500f)
        bar.measured(100, 600, 50.dp)
        assertEquals(0, bar.hidden())
    }

    /** A new search, a screen reader or a key can bring the page to its end without a finger. */
    @Test fun atItsEndOfThePageItIsAlwaysThere() {
        for (atBottom in listOf(false, true)) {
            toEdge = Int.MAX_VALUE
            val bar = bar(page = 200, atBottom)
            bar.moved(-500f)
            toEdge = 25
            assertEquals(25, bar.hidden())
            toEdge = 0
            assertEquals(0, bar.hidden())
            toEdge = -5
            assertEquals(0, bar.hidden())
        }
    }

    @Test fun thePageKeepsRoomForTheBarAtItsEnd() {
        assertEquals(50.dp + Layout.glassGap, bar(600).room.calculateTopPadding())
        assertEquals(Space.medium, bar(600).room.calculateBottomPadding())
        assertEquals(0.dp, bar(600, atBottom = true).room.calculateTopPadding())
        assertEquals(50.dp + Layout.glassGap, bar(600, atBottom = true).room.calculateBottomPadding())
        val none = BarOverPage(atBottom = true) { 0 }.apply { measured(0, 600, 0.dp) }
        assertEquals(Space.medium, none.room.calculateBottomPadding())
        assertEquals(0.dp, none.fade())
    }

    /** Eyes on what a key moved to: not behind the bar. */
    @Test fun whatAKeyboardMovesToComesClearOfTheBar() {
        assertEquals(-60f, bar(600).clear.calculateScrollDistance(40f, 50f, 600f), 0.01f)
        assertEquals(0f, bar(600).clear.calculateScrollDistance(100f, 50f, 600f), 0.01f)
        assertEquals(50f, bar(600, atBottom = true).clear.calculateScrollDistance(500f, 50f, 600f), 0.01f)
    }
}
