package ai.sovra.remote.data

import ai.sovra.remote.protocol.Skill
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HintsTest {
    private val kept = mutableListOf<SaidHint>()
    private fun turns(last: SaidHint? = null) = HintTurns(last) { kept += it }

    @Test
    fun theHintsAreTheOnesTheIPhoneSaysInTheSameOrder() {
        assertEquals(
            listOf("Letter", "Quotes", "Research", "Remember", "Write", "Schedule", "Message", "Budget", "Order", "Website", "Differences", "Explain"),
            Hint.entries.map { it.name },
        )
        assertEquals("Take a photo of a letter and I’ll tell you what it says in plain words.", Hint.Letter.says)
        assertEquals(listOf("Plan my week", "Write an email", "Sum up a document"), Starter.entries.map { it.label })
    }

    @Test
    fun aDraftEndsWhereThePersonGoesOnTyping() {
        // The one that is a whole message already is the only one with nothing after it.
        for (hint in Hint.entries) {
            assertEquals(hint.name, hint != Hint.Message, hint.draft.endsWith(" "))
            assertFalse(hint.name, hint.draft.endsWith("  "))
        }
        assertTrue(Starter.entries.all { it.draft.endsWith(" ") && !it.draft.endsWith("  ") })
    }

    /** The computer begins its research team for these words and for no others: `research_words` in the desktop's `skills.rs`. */
    @Test
    fun theHintThatPromisesAReportAsksForOne() {
        assertEquals("Do deep research on ", Hint.Research.draft)
        assertEquals("Ask a hard question. I’ll look into it and bring back a report with its sources.", Hint.Research.says)
    }

    @Test
    fun aHintIsShortAndShowsNoShortcut() {
        for (hint in Hint.entries) {
            assertTrue("${hint.name} is too long to say large", hint.says.length <= 90)
            assertFalse(hint.says.contains('/'))
        }
        assertEquals(Hint.entries.size, Hint.entries.map { it.says }.toSet().size)
    }

    @Test
    fun noneIsSaidTwiceBeforeAllWereSaid() {
        val turns = turns()
        val said = List(Hint.entries.size) { turns.next("chat", Hint.entries) }
        assertEquals(Hint.entries.toList(), said)
        assertEquals(Hint.Letter, turns.next("chat", Hint.entries))
    }

    @Test
    fun everyNewEmptyChatStartsOnTheNextOne() {
        val turns = turns()
        assertEquals(Hint.Letter, turns.inChat("one", Hint.entries))
        assertEquals("The same chat keeps its hint", Hint.Letter, turns.inChat("one", Hint.entries))
        assertEquals(Hint.Quotes, turns.inChat("two", Hint.entries))
        assertEquals(Hint.Research, turns.next("two", Hint.entries))
        assertEquals("Asking for another counts as said", Hint.Research, turns.inChat("two", Hint.entries))
        assertEquals(Hint.Remember, turns.inChat("three", Hint.entries))
    }

    @Test
    fun itGoesOnWhereItWasAfterTheAppWasClosed() {
        turns().inChat("one", Hint.entries)
        val again = turns(SaidHint.decode(kept.last().encode()))
        assertEquals(Hint.Letter, again.inChat("one", Hint.entries))
        assertEquals(Hint.Quotes, again.inChat("two", Hint.entries))
    }

    @Test
    fun whatCannotBeReadStartsAtTheBeginning() {
        assertNull(SaidHint.decode(null))
        assertNull(SaidHint.decode("Letter"))
        assertNull(SaidHint.decode("SomethingNewer chat"))
        assertEquals(SaidHint(Hint.Order, "a chat with spaces"), SaidHint.decode("Order a chat with spaces"))
    }

    @Test
    fun aHintAboutPhotosIsNotSaidWhenTheComputerTakesNone() {
        val offered = hintsFor(takesPhotos = false, skillsOn = null)
        assertFalse(Hint.Letter in offered)
        assertEquals(Hint.Quotes, hintAfter(null, offered))
        assertEquals("Round again, still without it", Hint.Quotes, hintAfter(Hint.Explain, offered))
        // Said before on another computer: this chat moves on instead of keeping it.
        assertEquals(Hint.Quotes, turns(SaidHint(Hint.Letter, "one")).inChat("one", offered))
        assertEquals(Hint.entries.toList(), hintsFor(takesPhotos = true, skillsOn = null))
    }

    private fun on(vararg names: String) = names.map { Skill(name = it, title = it, description = "", hint = "") }

    @Test
    fun eachHintNamesTheSkillTheDesktopNames() {
        assertEquals(
            listOf(
                "read-files", "table", "deep-research", "knowledge", "document-author", "scheduler",
                "communications", "spreadsheet", "todos", "coding", "document-reader", null,
            ),
            Hint.entries.map { it.skill },
        )
    }

    @Test
    fun aHintAboutASkillThatIsOffIsNotSaid() {
        val names = Hint.entries.mapNotNull { it.skill }
        assertEquals(Hint.entries.toList(), hintsFor(takesPhotos = true, skillsOn = on(*names.toTypedArray())))
        val offered = hintsFor(takesPhotos = true, skillsOn = on(*(names - "table" - "deep-research").toTypedArray()))
        assertEquals(Hint.entries - setOf(Hint.Quotes, Hint.Research), offered)
        assertEquals(Hint.Remember, hintAfter(Hint.Letter, offered))
        // It was said before the list was here, or before the skill was switched off.
        assertEquals(Hint.Remember, turns(SaidHint(Hint.Quotes, "one")).inChat("one", offered))
        // What any chat can do needs no skill.
        assertEquals(listOf(Hint.Explain), hintsFor(takesPhotos = true, skillsOn = emptyList()))
        // The desktop finds a skill by its other names as well.
        assertTrue(Hint.Quotes in hintsFor(takesPhotos = true, skillsOn = on("compare").map { it.copy(aliases = listOf("table")) }))
    }

    @Test
    fun everyHintIsSaidWhileNobodyKnowsWhatIsOff() {
        assertEquals(Hint.entries.toList(), hintsFor(takesPhotos = true, skillsOn = null))
    }

    @Test
    fun withNothingToSayNothingIsSaidOrKept() {
        assertNull(hintAfter(null, emptyList()))
        assertNull(hintAfter(Hint.Quotes, emptyList()))
        assertNull(turns(SaidHint(Hint.Quotes, "one")).inChat("one", emptyList()))
        assertNull(turns().next("one", emptyList()))
        assertTrue(kept.isEmpty())
    }

    @Test
    fun theGreetingFollowsThePhonesClock() {
        assertEquals("Good evening", greeting(0))
        assertEquals("Good evening", greeting(4))
        assertEquals("Good morning", greeting(5))
        assertEquals("Good morning", greeting(11))
        assertEquals("Good afternoon", greeting(12))
        assertEquals("Good afternoon", greeting(17))
        assertEquals("Good evening", greeting(18))
        assertEquals("Good evening", greeting(23))
    }
}
