package ai.sovra.remote.ui

import ai.sovra.remote.protocol.InspectResult
import ai.sovra.remote.protocol.QUEUED_HELD_PREFIX
import ai.sovra.remote.protocol.QUEUED_NEXT_STEP_PREFIX
import ai.sovra.remote.protocol.QUEUED_WHEN_DONE_PREFIX
import ai.sovra.remote.protocol.SessionPage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** What stands over the message box and behind its +: the goal, messages that wait, files, and what can be put back or started. */
class CodeMessageBoxTest {
    @get:Rule val compose = createComposeRule()

    private lateinit var code: CodeHost

    @After
    fun forget() = code.close()

    private fun open(page: InspectResult) = CodeHost(compose, page).also {
        code = it
        it.show()
    }

    private fun page() = SessionPage("Bakery").asked("Add our opening hours")

    @Test
    fun aGoalSaysWhereItStandsAndHasTheButtonsForThat() {
        open(page().goal("Goal active: Open our page", "Pause goal", "Clear goal").box().view())
        for (look in listOf(PHONE, SMALL)) {
            code.turnTo(look)
            code.reach(hasText("Goal active: Open our page"))
            for (name in listOf("Pause goal", "Show goal details", "Clear goal")) code.reach(button(name))
            assertFalse("It works on it already", code.shows(button("Resume goal")))
            assertEquals(listOf("Pause goal"), code.pressedBy(button("Pause goal")))
            assertEquals(listOf("goal-details"), code.pressedBy(button("Show goal details")))
            assertEquals(listOf("Clear goal"), code.pressedBy(button("Clear goal")))
        }
        code.turnsTo(page().goal("Goal paused: Open our page", "Resume goal", "Clear goal").box().view())
        code.look()
        code.wait(hasText("Goal paused: Open our page"))
        assertFalse(code.shows(button("Pause goal")))
        assertEquals(listOf("Resume goal"), code.pressedBy(button("Resume goal")))
        code.turnsTo(page().goal("Goal met: Open our page", "Clear goal").box().view())
        code.look()
        code.wait(hasText("Goal met: Open our page"))
        assertFalse(code.shows(button("Pause goal")) || code.shows(button("Resume goal")))
    }

    @Test
    fun aMessageThatWaitsSaysWhenItGoesIn() {
        val kinds = listOf(QUEUED_NEXT_STEP_PREFIX to "Next step", QUEUED_WHEN_DONE_PREFIX to "When done", QUEUED_HELD_PREFIX to "Held")
        open(page().waiting(kinds.first().first + "And the menu").box(works = true).view())
        for ((prefix, says) in kinds) {
            code.turnsTo(page().waiting(prefix + "And the menu").box(works = true).view())
            code.look()
            for (look in listOf(PHONE, SMALL)) {
                code.turnTo(look)
                code.reach(hasText(says))
                code.reach(hasText("And the menu"))
                assertEquals(kinds.map { it.second }.filter { it == says }, kinds.map { it.second }.filter { code.shows(hasText(it)) })
                // What goes in at the next step needs no push.
                assertEquals(says != "Next step", code.shows(button("Send now: And the menu")))
            }
        }
    }

    @Test
    fun eachMessageThatWaitsIsSentOrRemovedByItself() {
        open(page().waiting(QUEUED_WHEN_DONE_PREFIX + "And the menu", QUEUED_HELD_PREFIX + "And the prices").box(works = true).view())
        for (look in listOf(PHONE, SMALL)) {
            code.turnTo(look)
            for (name in listOf("Send now: And the prices", "Remove queued message: And the menu")) code.reach(button(name))
            assertEquals(listOf("send-1"), code.pressedBy(button("Send now: And the prices")))
            assertEquals(listOf("remove-0"), code.pressedBy(button("Remove queued message: And the menu")))
        }
    }

    @Test
    fun filesAreAttachedFromBehindThePlus() {
        open(page().box().view())
        code.tap(button(PLUS_SAYS))
        val attach = does("Attach pictures or files") and hasText("From your computer")
        code.reach(attach)
        assertEquals(listOf("attach"), code.pressedBy(attach))
        code.waitGone(attach)
    }

    @Test
    fun anAttachedFileIsNamedOverTheBoxAndTakenAwayThere() {
        open(page().box(attached = listOf("menu.jpg", "prices.pdf")).view())
        for (look in listOf(PHONE, SMALL)) {
            code.turnTo(look)
            for (name in listOf("menu.jpg", "prices.pdf")) code.reach(says("Attached: $name. Tap to remove") and hasText(name))
            assertEquals(listOf("attached-1"), code.pressedBy(does("Remove prices.pdf")))
        }
        code.turnsTo(page().box(attached = listOf("menu.jpg")).view())
        code.look()
        code.waitGone(hasText("prices.pdf"))
        assertTrue(code.shows(hasText("menu.jpg")))
    }

    @Test
    fun whatGoBackTookAwayIsPutBack() {
        open(page().box(redo = true).view())
        val pill = says("Bring back what Go back took away") and does("Redo") and hasText("Redo")
        for (look in listOf(PHONE, SMALL)) {
            code.turnTo(look)
            code.reach(pill)
            assertEquals(listOf("redo"), code.pressedBy(pill))
        }
        code.tap(button(PLUS_SAYS))
        assertEquals("Also behind the +", listOf("redo"), code.pressedBy(does("Bring back what Go back took away")))
        code.turnsTo(page().box().view())
        code.look()
        code.waitGone(pill)
    }

    @Test
    fun theProjectIsStartedFromBehindThePlus() {
        open(page().box().view())
        code.tap(button(PLUS_SAYS))
        val run = does("Run the project") and hasText("On your computer")
        code.reach(run)
        assertEquals(listOf("run"), code.pressedBy(run))
    }
}
