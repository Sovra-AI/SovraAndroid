package ai.sovra.remote.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When the two buttons over the conversation go and come back. Reading on moves the words up: below zero. */
class ReadingScrollTest {
    private val scroll = ReadingScroll(step = 12f)

    @Test
    fun readingOnSendsThemAwayAndALittleWayBackReturnsThem() {
        assertFalse(scroll.away)
        repeat(4) { scroll.moved(-5f) }
        assertTrue(scroll.away)
        scroll.moved(-500f)
        assertTrue(scroll.away)
        // Not all the way back: just enough to mean it.
        repeat(3) { scroll.moved(4f) }
        assertFalse(scroll.away)
    }

    @Test
    fun aTremblingFingerChangesNothing() {
        repeat(40) {
            scroll.moved(-8f)
            scroll.moved(8f)
        }
        assertFalse(scroll.away)
        scroll.moved(-20f)
        assertTrue(scroll.away)
        repeat(40) {
            scroll.moved(8f)
            scroll.moved(-8f)
        }
        assertTrue(scroll.away)
    }

    @Test
    fun standingStillKeepsWhatWasBegun() {
        scroll.moved(-6f)
        scroll.moved(0f)
        scroll.moved(-6f)
        assertTrue(scroll.away)
    }
}
