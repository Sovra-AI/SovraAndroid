package ai.sovra.remote.protocol

import ai.sovra.remote.protocol.CodeWindow.Page
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
        // Something else was asked while the first was on its way.
        assertEquals(CodeAsk.Came, came.came(1_100).answered(CodeAsk.Came, came.asks).due(1_500))
    }

    @Test
    fun testH1AnOpenKeepsItsPlace() {
        val opened = CodeVisit().opened("session-8", 1_000)
        val then = opened.came(1_200)
        assertEquals(CodeAsk.Opened("session-8"), then.due(1_300))
        assertTrue(then.asks > opened.asks)
        // The way to the session is done, and then the part that was opened meanwhile.
        assertEquals(CodeAsk.Came, then.answered(CodeAsk.Opened("session-8"), opened.asks).due(1_300))
        assertEquals(CodeAsk.Opened("session-9"), opened.opened("session-9", 1_300).answered(CodeAsk.Opened("session-8"), opened.asks).due(1_400))
        // Long after it is over.
        assertEquals(CodeAsk.Came, opened.came(30_000).due(30_000))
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
        assertNotNull(none.look(CodeWindow(Page.Sessions, session = null).screen(), null).left)
        assertNull(none.look(CodeWindow(Page.Sessions).screen(), WINDOW_SESSION).left)
    }

    @Test
    fun testG4HeldBackEndsAfterAChoiceOnTheGitPage() {
        val desk = CodeWindow(Page.Git)
        val chose = CodeVisit().chose(garden, WINDOW_SESSION).look(desk.screen(), WINDOW_SESSION)
        assertNotNull(chose.left)
        desk.openedHere(WINDOW_SESSION)
        assertNull("Somebody there went back to it", chose.look(desk.screen(), WINDOW_SESSION).left)
    }

    @Test
    fun openOnASessionEndsItOnceTheComputerNamesTheSession() {
        val chose = CodeVisit().chose(garden, WINDOW_SESSION).look(CodeWindow(Page.Sessions).screen(), WINDOW_SESSION)
        val opened = chose.opened("session-8", 3_000)
        assertNotNull("It did not arrive there yet, and the old one is still not the one to go to", opened.look(CodeWindow(Page.Sessions).screen(), WINDOW_SESSION).left)
        assertNull(opened.look(CodeWindow(Page.Sessions).screen(), "session-8").left)
        // The same session as before is what the person wants now.
        assertNull(chose.opened(WINDOW_SESSION, 3_000).left)
    }

    @Test
    fun testI1TheStartPageThatAWayLeftBehindIsNobodys() {
        val cut = CodeVisit(startedFor = WINDOW_SESSION)
        val start = CodeWindow(Page.Start).screen()
        assertTrue(cut.look(start, WINDOW_SESSION).leftBehind(start, WINDOW_SESSION))
        assertTrue(comesBack(start, WINDOW_SESSION, cut))
        assertFalse(CodeVisit().leftBehind(start, WINDOW_SESSION))
        assertEquals(WINDOW_SESSION, cut.look(CodeWindow(Page.Git).screen(), WINDOW_SESSION).startedFor)
        // Until the conversation shows, something waits there, another session is open, or another project was chosen.
        assertNull(cut.look(CodeWindow(Page.Session).screen(), WINDOW_SESSION).startedFor)
        for (words in listOf("A shop", "")) {
            val waits = CodeWindow(Page.Start, carried = CodeWindow.Carried(words)).screen()
            assertFalse(cut.leftBehind(waits, WINDOW_SESSION))
            assertNull(cut.look(waits, WINDOW_SESSION).startedFor)
        }
        assertNull(cut.look(start, "session-8").startedFor)
        assertNull(cut.chose(garden, WINDOW_SESSION).startedFor)

        assertEquals(CodeInstead(NOT_BACK, CodeInsteadButton.Again), codeInstead(start, cut, null, false, WINDOW_SESSION))
        assertNull("Somebody opened it there", codeInstead(start, CodeVisit(), null, false, WINDOW_SESSION))
    }

    @Test
    fun saysWhatStandsInTheConversationsPlace() {
        fun says(desk: CodeWindow, visit: CodeVisit = CodeVisit(), walking: CodeAsk? = null, failed: Boolean = false, session: String? = WINDOW_SESSION) =
            codeInstead(desk.screen(), visit, walking, failed, session)?.let { it.words to it.button }

        assertNull(says(CodeWindow(Page.Session)))
        assertEquals("Your computer is showing Git history." to CodeInsteadButton.Back, says(CodeWindow()))
        assertEquals("Your computer is showing your sessions." to CodeInsteadButton.Start, says(CodeWindow(Page.Sessions), session = null))
        assertEquals(NOT_BACK to CodeInsteadButton.Again, says(CodeWindow(), failed = true))
        assertEquals("Going back to the conversation on your computer…" to null, says(CodeWindow(Page.Start), walking = CodeAsk.Came))
        // The conversation that shows is still the one before.
        assertEquals("Opening the session on your computer…" to null, says(CodeWindow(Page.Session), walking = CodeAsk.Opened("session-8")))
        assertNull(says(CodeWindow(Page.Session), walking = CodeAsk.Opened(WINDOW_SESSION)))

        val chosen = CodeVisit().chose(garden, WINDOW_SESSION)
        assertEquals("Your computer is showing the sessions of Garden." to CodeInsteadButton.Sessions, says(CodeWindow(Page.Sessions), chosen, session = null))
        assertEquals("Your computer is showing the Git history of Garden." to CodeInsteadButton.Sessions, says(CodeWindow(Page.Git), chosen, session = null))
        val strayed = CodeVisit().strayed(WINDOW_SESSION, null)
        assertEquals("Your computer is showing the sessions of another project." to CodeInsteadButton.Sessions, says(CodeWindow(Page.Sessions), strayed, session = null))
        assertEquals("What was chosen has its name already", "Garden", chosen.strayed(WINDOW_SESSION, null).left?.project)
    }
}
