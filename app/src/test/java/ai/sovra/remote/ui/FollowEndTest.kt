package ai.sovra.remote.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FollowEndTest {
    @Test fun newContentUnderAReaderWhoHasNotMovedKeepsFollowing() {
        // The answer grew, so the view is no longer at its end, but the reader did nothing.
        assertTrue(followsAfter(following = true, moved = false, atEnd = false))
    }

    @Test fun aReaderWhoScrolledUpIsLeftWhereTheyAre() {
        assertFalse(followsAfter(following = true, moved = true, atEnd = false))
        // More content arriving later does not pull them back down.
        assertFalse(followsAfter(following = false, moved = false, atEnd = false))
    }

    @Test fun comingBackToTheEndFollowsAgain() {
        assertTrue(followsAfter(following = false, moved = true, atEnd = true))
    }

    @Test fun aViewAtItsEndFollowsHoweverItGotThere() {
        // The content shrank until the reader's place became the end.
        assertTrue(followsAfter(following = false, moved = false, atEnd = true))
        assertTrue(followsAfter(following = true, moved = false, atEnd = true))
    }
}
