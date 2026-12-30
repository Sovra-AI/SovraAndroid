package ai.sovra.remote.protocol

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
        val colour = step("ask", "Red", "Blue")
        assertNull(drafts.answer(colour))
        drafts.answer(colour, "")
        assertEquals("The box is open, and nothing is in it yet", "", drafts.answer(colour))
        drafts.answer(colour, "Green")
        assertEquals("Green", CodeDrafts(kept, "one").answer(colour))
        assertNull(CodeDrafts(kept, "two").answer(colour))
        assertNull(drafts.answer(step("other", "Red", "Blue")))
        // One step asks several questions in turn.
        assertNull(drafts.answer(step("ask", "Small", "Large", asks = "Which size?")))
        assertFalse(drafts.settle(colour))
        assertEquals("Green", drafts.answer(colour))
        assertEquals("", drafts.message)
    }

    @Test
    fun anAnswerWithoutItsStepGoesUnderTheMessageThatIsThere() {
        val drafts = CodeDrafts(kept, "one")
        val other = CodeDrafts(kept, "two").apply { answer(step("ask"), "Of the other session") }
        drafts.answer(step("ask"), "Green")
        drafts.message = "Also make the logo larger "
        assertTrue(drafts.settle(null))
        assertEquals("Also make the logo larger\nGreen", drafts.message)
        assertNull(drafts.answer(step("ask")))
        assertEquals("Of the other session", other.answer(step("ask")))
        assertFalse("Once", drafts.settle(null))

        // The next step waits already: it does not get them, and an empty box leaves nothing behind.
        drafts.message = ""
        drafts.answer(step("ask"), "Blue")
        drafts.answer(step("third"), " ")
        assertTrue(drafts.settle(step("next")))
        assertEquals("Blue", drafts.message)
        assertNull(drafts.answer(step("next")))
        assertEquals(setOf("code:one", other.keyOf(step("ask"))), kept.keys)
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
