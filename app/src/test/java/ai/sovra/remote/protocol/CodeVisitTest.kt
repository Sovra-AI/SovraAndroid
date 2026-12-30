package ai.sovra.remote.protocol

import ai.sovra.remote.protocol.CodeWindow.Page
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeVisitTest {
    private val garden = CodeOpenProject("Garden", "/garden")

    @Test
    fun everyTimeIsAnsweredOnceAndNotLongAfter() {
        val came = CodeVisit().came(1_000)
        assertEquals(CodeAsk.Came, came.due(1_500))
        assertNull(came.answered().due(1_500))
        assertEquals("The same once more counts", came.asks + 1, came.answered().came(2_000).asks)
        // The connection came back after a while: nobody waits for it any more.
        assertEquals(CodeAsk.Came, came.due(21_000))
        assertNull(came.due(21_001))
        assertNull(CodeVisit().due(0))
    }

    @Test
    fun aProjectThatWasChosenHoldsBackAsLongAsTheComputerNamesTheOldSession() {
        val chose = CodeVisit().came(1_000).chose(garden, WINDOW_SESSION)
        assertNull("What was asked before is over", chose.due(1_000))
        // The conversation can still show for a moment, and it is the old one.
        val at = chose.look(CodeWindow(Page.Session).screen(), WINDOW_SESSION).look(CodeWindow(Page.Sessions).screen(), WINDOW_SESSION)
        assertEquals(CodeLeft(WINDOW_SESSION, "Garden", "/garden", seen = true), at.left)
        for (page in listOf(Page.Git, Page.Sessions, Page.NewSession, Page.Start)) assertEquals(at, at.look(CodeWindow(page).screen(), WINDOW_SESSION))
        assertEquals("Visits do not end it", at.left, at.came(5_000).answered().left)
        // Another session is open there, or somebody went back to the old one.
        assertNull(at.look(CodeWindow(Page.Sessions).screen(), "session-8").left)
        assertNull(at.look(CodeWindow(Page.Session).screen(), WINDOW_SESSION).left)
        // No session was open: that is the same as long as none is.
        val none = CodeVisit().chose(garden, null)
        assertTrue(none.look(CodeWindow(Page.Sessions, session = null).screen(), null).left != null)
        assertNull(none.look(CodeWindow(Page.Sessions).screen(), WINDOW_SESSION).left)
    }

    @Test
    fun openOnASessionEndsItAndKnowsWhatWasLeft() {
        val opened = CodeVisit().chose(garden, WINDOW_SESSION).opened(3_000)
        assertNull(opened.left)
        assertEquals(CodeAsk.Opened(CodeLeft(WINDOW_SESSION, "Garden", "/garden")), opened.due(3_000))
        assertEquals(CodeAsk.Opened(null), CodeVisit().opened(3_000).due(3_000))
    }
}
