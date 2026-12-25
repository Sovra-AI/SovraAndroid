package ai.sovra.remote.ui

import ai.sovra.remote.data.PressState
import ai.sovra.remote.data.WorkflowPlace
import ai.sovra.remote.protocol.AnswerShape
import ai.sovra.remote.protocol.AssumptionAs
import ai.sovra.remote.protocol.ErrorCode
import ai.sovra.remote.protocol.FieldType
import ai.sovra.remote.protocol.FieldValue
import ai.sovra.remote.protocol.KindOfWords
import ai.sovra.remote.protocol.MayPress
import ai.sovra.remote.protocol.QuestionField
import ai.sovra.remote.protocol.Quoted
import ai.sovra.remote.protocol.Rows
import ai.sovra.remote.protocol.StepUnder
import ai.sovra.remote.protocol.WorkflowFixtures
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkflowWordsTest {
    @Test
    fun everyStateOfAWorkflowIsAWord() {
        val rows = WorkflowFixtures.list().workflows.items
        for (row in rows) {
            val words = rowWords(row).map { it.words }
            assertTrue(words.contains(if (row.on) "On" else "Off"))
            assertEquals(row.questions > 0, words.first() == NEEDS_YOU)
            assertEquals(row.running > 0, "Running" in words)
            assertEquals(row.changesNotInUse, "Changes not in use yet" in words)
            row.next?.let { assertTrue(it.text in words) }
            assertEquals(row.suggestionWaiting, "A change is waiting for you on your computer" in words)
        }
        // "Ready to try" must not read as if something were wrong.
        val next = rows.first { it.next?.kind == "try" }
        assertTrue(rowWords(next).first { it.words == next.next!!.text }.tone !in listOf(TextTone.Warning, TextTone.Danger))
    }

    @Test
    fun aWaitingChangeIsAnsweredBeforeAnythingIsTurnedOn() {
        val row = WorkflowFixtures.list().workflows.items.first { it.next?.kind == "turn_on" }
        assertTrue(row.next!!.text in rowWords(row).map { it.words })
        val waiting = rowWords(row.copy(suggestionWaiting = true)).map { it.words }
        assertFalse(row.next!!.text in waiting)
        assertTrue("A change is waiting for you on your computer" in waiting)
        // The other two may stand beside a waiting change.
        for (kind in listOf("finish", "try")) {
            val next = WorkflowFixtures.list().workflows.items.first { it.next?.kind == kind }
            assertTrue(kind, next.next!!.text in rowWords(next.copy(suggestionWaiting = true)).map { it.words })
        }
        val none = row.copy(next = null, suggestionWaiting = true)
        assertEquals(listOf("On", "Changes not in use yet", "A change is waiting for you on your computer"), rowWords(none).map { it.words })
        val ready = WorkflowFixtures.workflow("workflow-turn-on-response").copy(suggestions = 0)
        assertTrue(turnOnButton(ready).can)
        assertEquals(WorkflowButton(false, listOf("A change is waiting for you on your computer.")), turnOnButton(ready.copy(suggestions = 1)))
    }

    @Test
    fun aStepsStateIsSaidInSovrasWordsWithASignBesideIt() {
        for (step in WorkflowFixtures.run("workflow-run-states-response").steps.items) {
            val word = stepWord(step.state, step.words)
            assertEquals(step.words, word.words)
            assertTrue(step.state, word.sign != WorkflowSign.None)
        }
        assertEquals(StateWord("Resting", TextTone.Secondary), stepWord("resting", "Resting"))
    }

    @Test
    fun thenAndOtherwiseAreEachSaidOnceAlsoAroundANestedIf() {
        fun under(step: String, part: String) = StepUnder(step, part, if (part == "then") "Then" else "Otherwise")
        assertEquals(
            listOf(null, "Then", null, "Then", "Otherwise", null, "Otherwise", null),
            listHeadings(listOf(null, under("s2", "then"), under("s2", "then"), under("s4", "then"), under("s4", "otherwise"), under("s2", "then"), under("s2", "otherwise"), null)),
        )
        assertEquals(listOf("Meanwhile"), listHeadings(listOf(StepUnder("s2", "meanwhile", "Meanwhile"))))
    }

    @Test
    fun allFourListsOfWhatItCanDoAreSaidAlsoWhenEmpty() {
        val lists = canDoLists(checkNotNull(WorkflowFixtures.workflow().canDo))
        assertEquals(listOf("It reads" to "Nothing", "It can change" to "Nothing", "It can send to" to "Nowhere", "It will ask" to "Never"), lists.map { it.title to it.none })
    }

    @Test
    fun aNoteSaysWhatItIsAndAnUnknownOneIsItsTextAlone() {
        assertEquals("To fill in: Which folder?", noteWords(KindOfWords("fill_in", "Which folder?")))
        assertEquals("To fix: Too long.", noteWords(KindOfWords("fix", "Too long.")))
        assertEquals("Worth knowing: It is slow.", noteWords(KindOfWords("worth_knowing", "It is slow.")))
        assertEquals("It is new.", noteWords(KindOfWords("news", "It is new.")))
    }

    @Test
    fun anUnavailableButtonGivesEveryReason() {
        val workflow = WorkflowFixtures.workflow()
        val turnOn = turnOnButton(workflow)
        assertFalse(turnOn.can)
        assertTrue(turnOn.reasons.containsAll(workflow.turnOn.reasons.map { it.text }))
        assertEquals(ON_YOUR_COMPUTER, turnOn.reasons.last())
        val tried = tryButton(workflow)
        assertTrue(tried.reasons.containsAll(workflow.tryIt.toFix))
        val ready = WorkflowFixtures.workflow("workflow-turn-on-response")
        assertEquals(WorkflowButton(true, emptyList()), turnOnButton(ready))
        assertFalse("an unavailable button always says something", runButton(ready.copy(run = MayPress(false, emptyList(), emptyList(), null))).reasons.isEmpty())
    }

    @Test
    fun nothingIsTurnedOnOrRunWhoseEffectsCannotAllBeShown() {
        val ready = WorkflowFixtures.workflow("workflow-turn-on-response").copy(run = MayPress(true, emptyList(), emptyList(), null))
        assertTrue(turnOnButton(ready).can && runButton(ready).can)
        for (odd in listOf(ready.copy(canDo = null), ready.copy(canDo = ready.canDo!!.copy(sends = Rows(emptyList(), 1))), ready.copy(canNowDoMore = Rows(emptyList(), 1)))) {
            assertFalse(turnOnButton(odd).can)
            assertFalse(runButton(odd).can)
            assertTrue("a try changes nothing", tryButton(odd).can)
        }
    }

    @Test
    fun theVersionInUseIsShownWhileItIsAnotherOneOrCannotBeRead() {
        val changed = WorkflowFixtures.workflow("workflow-changed-response")
        assertEquals(changed.inUse, otherVersion(changed))
        assertNull("nothing runs", otherVersion(changed.copy(on = false)))
        assertNull("what is shown is what runs", otherVersion(changed.copy(changesNotInUse = false, inUse = changed.inUse!!.copy(lines = null))))
        val notRead = changed.inUse.copy(lines = null, notRead = "It cannot be read.")
        for (workflow in listOf(changed, changed.copy(on = false), changed.copy(changesNotInUse = false))) assertEquals(notRead, otherVersion(workflow.copy(inUse = notRead)))
        assertNull(otherVersion(WorkflowFixtures.workflow()))
    }

    @Test
    fun eachRefusalLeadsSomewhereOrSaysItsReasonAlone() {
        assertEquals(AfterRefusal.OnTheComputer, afterRefusal("not_ready"))
        assertEquals(AfterRefusal.OnTheComputer, afterRefusal("suggestion_waiting"))
        assertEquals(AfterRefusal.TryIt, afterRefusal("not_tried"))
        assertEquals(AfterRefusal.TurnOn, afterRefusal("off"))
        assertEquals(AfterRefusal.Ask, afterRefusal("confirm"))
        assertEquals(AfterRefusal.LetRunAgain, afterRefusal("stopped"))
        assertEquals(AfterRefusal.BackToTheList, afterRefusal("gone"))
        for (alone in listOf("changed", "already_on", "limit", "not_yours", "not_fitting", "press_used", "not_now", "something_later")) assertEquals(alone, AfterRefusal.Nothing, afterRefusal(alone))
    }

    @Test
    fun aPressOfWhichNothingWasDoneSaysSo() {
        for (code in listOf(ErrorCode.StaleSession, ErrorCode.Busy, ErrorCode.Unreachable, ErrorCode.InvalidRequest)) {
            assertTrue(nothingDoneWords(PressState.NothingDone(code, "It is too long.", false)).contains("Nothing was done."))
        }
        assertEquals(OPEN_SOVRA_TO_BUILD, nothingDoneWords(PressState.NothingDone(ErrorCode.Disabled, "x", windowClosed = true)))
    }

    @Test
    fun aStepThatWentWrongIsNeverHeadedAsAYes() {
        for (question in WorkflowFixtures.questions().questions.items) {
            assertEquals(if (question.trouble != null) "What this step does" else "If you say yes", aboutHeading(question))
        }
    }

    @Test
    fun buttonsAreShownOnlyForAWholeQuestionToWhomeverMayAnswer() {
        val questions = WorkflowFixtures.questions().questions.items
        assertTrue(questions.any { answering(it) == Answering.SomeoneElse })
        assertTrue(questions.any { answering(it) == Answering.ReadItAll })
        for (question in questions.filter { answering(it) == Answering.Buttons }) assertTrue(question.whole && question.youMayAnswer && question.content != null)
        val one = WorkflowFixtures.question()
        assertEquals(Answering.Buttons, answering(one))
        assertEquals(Answering.OnTheComputer, answering(one.copy(answer = AnswerShape.OnTheComputer)))
        assertEquals(Answering.OnTheComputer, answering(one.copy(aboutUnreadable = true)))
        assertEquals(Answering.SomeoneElse, answering(one.copy(youMayAnswer = false)))
        assertTrue(offersNo(one.answer))
        assertFalse("leaving a step is one of its own choices", offersNo(questions.first { it.answer is AnswerShape.Decision }.answer))
    }

    @Test
    fun aFormIsSentWithEveryBoxFilledIn() {
        val fields = listOf(QuestionField(1, Quoted("Invoice number"), FieldType.Text), QuestionField(2, Quoted("Total"), FieldType.Number), QuestionField(3, Quoted("Paid?"), FieldType.YesNo))
        assertNotNull(formProblem(formValues(fields, mapOf(1L to "INV-204", 2L to "12.50"), emptyMap())))
        assertNotNull(formProblem(formValues(fields, mapOf(1L to " ", 2L to "12.50"), mapOf(3L to true))))
        assertNotNull(formProblem(formValues(fields, mapOf(1L to "INV-204", 2L to "12,50"), mapOf(3L to true))))
        val whole = formValues(fields, mapOf(1L to "INV-204", 2L to " 12.50 "), mapOf(3L to false))
        assertNull(formProblem(whole))
        assertEquals(listOf(FieldValue.Text(1, "INV-204"), FieldValue.Number(2, "12.50"), FieldValue.YesNo(3, false)), whole)
    }

    @Test
    fun anAssumptionIsSentAsItWasUnlessThePersonChangedIt() {
        val was = Quoted("Paid invoices go into the folder Paid")
        assertEquals(AssumptionAs.ItWas, assumptionAs(was, AssumptionEdit()))
        assertEquals(AssumptionAs.ItWas, assumptionAs(was, AssumptionEdit(text = was.text + " ")))
        assertEquals(AssumptionAs.Changed("Into the folder Done"), assumptionAs(was, AssumptionEdit(text = " Into the folder Done")))
        assertEquals(AssumptionAs.TakenOut, assumptionAs(was, AssumptionEdit(text = "Into the folder Done", out = true)))
        assertNull(assumptionsProblem(listOf(AssumptionAs.ItWas, AssumptionAs.TakenOut, AssumptionAs.Changed("x"))))
        assertNotNull(assumptionsProblem(listOf(assumptionAs(was, AssumptionEdit(text = "")))))
    }

    @Test
    fun saysHowLongAgoAndHowLongItTook() {
        assertEquals("just now", agoWords(1_000, 2_000))
        assertEquals("5 min ago", agoWords(0, 300_000))
        assertEquals("1 day ago · took 4 s", runTimeWords(0, 4_000, 86_400_000))
        assertEquals("2 h ago", runTimeWords(0, null, 7_200_000))
        assertEquals("a run that waits its turn has not begun", "Asked for 2 h ago", runTimeWords(0, null, 7_200_000, waitingItsTurn = true))
        assertNull("its beginning can no longer be read", runTimeWords(null, null, 7_200_000))
    }

    @Test
    fun aPlanThatStoppedOnItsWayAlwaysHasAWayOn() {
        val plans = WorkflowFixtures.answer("messages-plan-response").getValue("messages").jsonArray
            .mapNotNull { ai.sovra.remote.protocol.parseMessagePlans(it.jsonObject) }.flatMap { it.plans.items }.associateBy { it.standing.kind }
        assertEquals("Carry on" to "Build it", planMessage(plans.getValue("approved"), writing = false))
        assertNull("the helper is still writing", planMessage(plans.getValue("approved"), writing = true))
        assertEquals("Ask for it again" to "Show me the plan for this again.", planMessage(plans.getValue("forgotten"), writing = false))
        for (kind in listOf("waiting", "built", "declined", "replaced")) assertNull(kind, planMessage(plans.getValue(kind), writing = false))
    }

    @Test
    fun saysTheDayAndTheTimeToAnswerByAndCountsNothingDown() {
        val at = java.util.GregorianCalendar(2026, 11, 25, 14, 30).timeInMillis
        val words = answerBy(at)
        assertTrue(words, words.startsWith("Answer by ") && words.contains("25") && words.contains("30"))
        assertFalse(words.contains("left"))
    }

    @Test
    fun backGoesToThePageBeforeAndNeverToTheSameOneTwice() {
        val all = listOf(WorkflowPlace.All)
        val one = placesAfter(all, WorkflowPlace.One("a"))
        assertEquals(listOf(WorkflowPlace.All, WorkflowPlace.One("a")), one)
        val run = placesAfter(one, WorkflowPlace.Run("r"))
        assertEquals("a page that is open is gone back to", one, placesAfter(run, WorkflowPlace.One("a")))
        assertEquals(all, placesAfter(run, WorkflowPlace.All))
        assertEquals(run, restorePlaces(savePlaces(run)))
        assertEquals(all, restorePlaces(listOf("elsewhere:1")))
    }
}
