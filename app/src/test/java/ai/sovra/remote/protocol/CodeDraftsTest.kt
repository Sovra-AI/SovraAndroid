package ai.sovra.remote.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun button(target: String, label: String) = UiElement(target, label, "Button", true, false, null, null, null, Bounds(0.0, 0.0, 100.0, 20.0))

private fun step(target: String, vararg options: String, asks: String = "Which colour?") = CodeEntry.Step(
    button(target, "Asking you · Waiting for you"), "Asking you", "Waiting for you", open = null, hint = null, note = null, output = null,
    changes = emptyList(), answers = emptyList(), question = CodeQuestion(null, asks, options.map { CodeAnswer(it, button("$target-$it", it)) }, skip = null),
)

class CodeDraftsTest {
    private val kept = mutableMapOf<String, String>()

    @Test
    fun wordsBelongToTheirSessionAndOutliveThePage() {
        CodeDrafts(kept, "one").message = "Make the logo larger"
        CodeDrafts(kept, "two").message = "Fix the login"
        // Another page was open meanwhile, and Code is drawn anew.
        assertEquals("Make the logo larger", CodeDrafts(kept, "one").message)
        assertEquals("Fix the login", CodeDrafts(kept, "two").message)
        assertEquals("", CodeDrafts(kept, null).message)
        CodeDrafts(kept, "one").message = ""
        assertEquals(setOf("code:two"), kept.keys)
    }

    @Test
    fun anAnswerStaysWithItsStepAndItsQuestion() {
        val drafts = CodeDrafts(kept, "one")
        val colour = drafts.nameOf(step("ask", "Red", "Blue"), 1)
        assertNull(drafts.answer(colour))
        drafts.answer(colour, "")
        assertEquals("The box is open, and nothing is in it yet", "", drafts.answer(colour))
        drafts.answer(colour, "Green")
        assertEquals("Green", with(CodeDrafts(kept, "one")) { answer(nameOf(step("ask", "Red", "Blue"), 1)) })
        assertNull(with(CodeDrafts(kept, "two")) { answer(nameOf(step("ask", "Red", "Blue"), 1)) })
        assertFalse(drafts.settle(colour))
        assertEquals("Green", drafts.answer(colour))
        assertEquals("", drafts.message)
        assertNull(drafts.answer(drafts.nameOf(step("other", "Red", "Blue"), 1)))
        // One step asks several questions in turn.
        assertNull(drafts.answer(drafts.nameOf(step("ask", "Small", "Large", asks = "Which size?"), 1)))
    }

    /** What [CodeDrafts] does each time the page of a session was looked at. */
    private fun CodeDrafts.look(waits: CodeEntry.Step?, connection: Long): String? {
        val name = waits?.let { nameOf(it, connection) }
        settle(name)
        return name?.let(::answer)
    }

    @Test
    fun theSameStepAfterANewConnectionKeepsItsAnswer() {
        val drafts = CodeDrafts(kept, "one")
        drafts.answer(drafts.nameOf(step("1:ask", "Red", "Blue"), 1), "Green")
        assertEquals("Green", drafts.look(step("2:ask", "Red", "Blue"), 2))
        // Also when the next connection comes at once, and when nothing was typed yet.
        assertEquals("Green", drafts.look(step("3:ask", "Red", "Blue"), 3))
        drafts.answer(drafts.nameOf(step("3:ask", "Red", "Blue"), 3), "")
        assertEquals("", drafts.look(step("4:ask", "Red", "Blue"), 4))
        assertEquals("", drafts.message)
    }

    @Test
    fun anotherStepAfterANewConnectionDoesNotGetTheAnswer() {
        val others = listOf(
            step("2:ask", "Red", "Blue", asks = "Which size?"), step("2:ask", "Red", "Green"),
            step("2:ask", "Red", "Blue").let { it.copy(element = it.element.copy(label = "Edit index.html · Waiting for you")) },
            step("2:ask", "Red", "Blue").let { it.copy(question = it.question?.copy(heading = "Colours")) },
        )
        for (other in others) {
            kept.clear()
            val drafts = CodeDrafts(kept, "one")
            drafts.answer(drafts.nameOf(step("1:ask", "Red", "Blue"), 1), "Green")
            assertNull("$other", drafts.look(other, 2))
            assertEquals("Green", drafts.message)
        }
    }

    @Test
    fun anEqualStepWithinOneConnectionDoesNotGetTheAnswer() {
        val drafts = CodeDrafts(kept, "one")
        drafts.answer(drafts.nameOf(step("1:ask", "Red", "Blue"), 1), "Green")
        assertNull(drafts.look(step("1:next", "Red", "Blue"), 1))
        assertEquals("Green", drafts.message)
        // Nor when the one before was carried over a connection.
        drafts.message = ""
        drafts.answer(drafts.nameOf(step("2:next", "Red", "Blue"), 2), "Yellow")
        assertNull(drafts.look(step("2:third", "Red", "Blue"), 2))
        assertEquals("Yellow", drafts.message)
    }

    /** What was opened for a step stays open for all that it asks. */
    @Test
    fun aStepKeepsItsNameForItsNextQuestion() {
        val drafts = CodeDrafts(kept, "one")
        val first = step("1:ask", "Red", "Blue")
        val second = step("1:ask", "Small", "Large", asks = "Which size?")
        val name = drafts.stepOf(first, 1)
        assertEquals(name, drafts.stepOf(second, 1))
        assertEquals("Also over the next connection", name, drafts.stepOf(second.copy(element = second.element.copy(target = "2:ask")), 2))
        assertNotEquals(drafts.nameOf(first, 2), drafts.nameOf(second, 2))
        assertNotEquals("Another step", name, drafts.stepOf(step("2:next", "Small", "Large", asks = "Which size?"), 2))
        // It asks something else after a new connection, so nobody knows that it is the same.
        assertNotEquals(name, with(CodeDrafts(mutableMapOf(), "one")) { stepOf(first, 1); stepOf(step("2:ask", "Small", "Large", asks = "Which size?"), 2) })
    }

    /** The one before was answered while the phone still looked on, so this one is new. */
    @Test
    fun anEqualStepAfterNothingWaitedIsANewOne() {
        val drafts = CodeDrafts(kept, "one")
        val before = drafts.nameOf(step("1:ask", "Red", "Blue"), 1)
        drafts.look(null, 1)
        assertNotEquals(before, drafts.nameOf(step("2:ask", "Red", "Blue"), 2))
    }

    @Test
    fun anotherSessionAfterANewConnectionDoesNotGetTheAnswer() {
        val one = CodeDrafts(kept, "one")
        one.answer(one.nameOf(step("1:ask", "Red", "Blue"), 1), "Green")
        val two = CodeDrafts(kept, "two")
        assertNull(two.look(step("2:ask", "Red", "Blue"), 2))
        assertEquals("", two.message)
        assertEquals("Its own session still has it", "Green", one.look(step("3:ask", "Red", "Blue"), 3))
    }

    @Test
    fun anAnswerWithoutItsStepGoesUnderTheMessageThatIsThere() {
        val drafts = CodeDrafts(kept, "one")
        val other = CodeDrafts(kept, "two")
        val theirs = other.nameOf(step("ask"), 1).also { other.answer(it, "Of the other session") }
        drafts.answer(drafts.nameOf(step("ask"), 1), "Green")
        drafts.message = "Also make the logo larger "
        assertTrue(drafts.settle(null))
        assertEquals("Also make the logo larger\nGreen", drafts.message)
        assertNull(drafts.answer(drafts.nameOf(step("ask"), 1)))
        assertEquals("Of the other session", other.answer(theirs))
        assertFalse("Once", drafts.settle(null))

        // The next step waits already: it does not get them, and an empty box leaves nothing behind.
        drafts.message = ""
        drafts.answer(drafts.nameOf(step("ask"), 1), "Blue")
        drafts.answer(drafts.nameOf(step("third"), 1), " ")
        val next = drafts.nameOf(step("next"), 1)
        assertTrue(drafts.settle(next))
        assertEquals("Blue", drafts.message)
        assertNull(drafts.answer(next))
        assertEquals("Nothing typed is left elsewhere", setOf("Blue", "Of the other session"), kept.filterKeys { !it.startsWith("code-waits:") }.values.toSet())
    }

    @Test
    fun aMessageThatDidNotArriveGoesUnderWhatWasTypedMeanwhile() {
        val drafts = CodeDrafts(kept, "one")
        drafts.unsent("Fix the login")
        assertEquals("Fix the login", drafts.message)
        drafts.message = "And the logo"
        drafts.unsent("Fix the login")
        assertEquals("And the logo\nFix the login", drafts.message)
        assertEquals("Only this", underDraft("Only this", " "))
    }

    @Test
    fun aTypedFolderBelongsToItsRequest() {
        CodeFolderDraft(kept, "A shop").folder = "/new/shop"
        assertEquals("/new/shop", CodeFolderDraft(kept, "A shop").folder)
        assertNull(CodeFolderDraft(kept, "A game").folder)
        assertNull(CodeFolderDraft(kept, null).folder)
        CodeFolderDraft(kept, "A shop").folder = ""
        assertTrue(kept.isEmpty())
    }
}
