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
import ai.sovra.remote.protocol.TryEnd
import ai.sovra.remote.protocol.WorkflowFixtures
import ai.sovra.remote.protocol.WorkflowRequest
import ai.sovra.remote.protocol.WorkflowTried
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
        assertEquals(WorkflowButton(false, listOf("A change is waiting for your answer. Look at it before you turn this on.", ON_YOUR_COMPUTER)), turnOnButton(ready.copy(suggestions = 1)))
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
    fun onlyWhatDidNotWorkOrWasNotAllowedLooksLikeAFault() {
        val words = WorkflowFixtures.run("workflow-run-states-response").steps.items.associate { it.state to stepWord(it.state, it.words) }
        assertEquals(setOf("failed", "refused"), words.filterValues { it.tone == TextTone.Danger || it.sign == WorkflowSign.Wrong }.keys)
        assertEquals("a person's no is their choice", StateWord("Said no", TextTone.Secondary, WorkflowSign.SaidNo), words["said_no"])
        assertEquals(StateWord("Nobody answered", TextTone.Warning, WorkflowSign.NoReply), words["nobody_answered"])
        assertEquals(StateWord("Not yet", TextTone.Secondary, WorkflowSign.Ahead), words["not_yet"])
    }

    @Test
    fun aTryThatEndedEarlyIsCalmAndOnlyOneThatDidNotWorkIsAFailure() {
        assertEquals("It worked" to WorkflowSign.Done, tryEndWord(TryEnd.Worked).let { it.words to it.sign })
        assertEquals("It did not work" to WorkflowSign.Wrong, tryEndWord(TryEnd.DidNotWork).let { it.words to it.sign })
        assertEquals("It ended early" to WorkflowSign.Waiting, tryEndWord(TryEnd.EndedEarly).let { it.words to it.sign })
        for (end in TryEnd.entries) {
            assertEquals(end.name, end == TryEnd.DidNotWork, tryEndWord(end).tone == TextTone.Danger)
            assertTrue("never a colour alone", tryEndWord(end).sign != WorkflowSign.None)
            // The page of the workflow says it with the same sign.
            val tried = triedWord(WorkflowTried(end, null, null, null))
            assertEquals(tryEndWord(end).let { it.tone to it.sign }, tried.tone to tried.sign)
        }
        assertEquals("It has not been tried as it is now.", triedWord(null).words)
        // As Sovra says it on the computer.
        assertEquals("The last try worked.", triedWord(WorkflowTried(TryEnd.Worked, null, null, null)).words)
        assertEquals("The last try did not work.", triedWord(WorkflowTried(TryEnd.DidNotWork, null, null, null)).words)
        assertEquals("The last try ended early.", triedWord(WorkflowTried(TryEnd.EndedEarly, null, null, null)).words)
        for (example in WorkflowFixtures.ENDED_EARLY) assertEquals(TryEnd.EndedEarly, WorkflowFixtures.run(example).tryResult!!.end)
    }

    @Test
    fun whyATryEndedIsSaidOnceOnThePageOfItsWorkflow() {
        val early = WorkflowFixtures.workflow("workflow-tried-early-response")
        val why = early.tried!!.words!!
        // Manual workflow: Turn on says there is nothing to turn on, so triedWhy keeps the early-end reason.
        assertEquals(listOf("This workflow runs when you press Run. There is nothing to turn on."), turnOnButton(early).reasons)
        assertEquals(listOf(why), triedWhy(early))
        // When Turn on already gives the same reason, it is not repeated beside the try.
        assertEquals(
            emptyList<String>(),
            triedWhy(early.copy(turnOn = MayPress(false, listOf(KindOfWords("not_tried", why)), emptyList(), null))),
        )
        assertEquals(emptyList<String>(), triedWhy(WorkflowFixtures.workflow("workflow-on-response")))
    }

    @Test
    fun whatIsLeftOutIsCountedAndNamedWhereItWouldNotBeClear() {
        assertEquals("4 more on your computer", moreOnComputer(4))
        assertEquals("Notes: 4 more on your computer", moreOnComputer(WorkflowFixtures.workflow("workflow-many-notes-response").moreNotes, "Notes"))
    }

    @Test
    fun beingOnAlreadyAndAWaitingSuggestionAreReasonsAndNoFaults() {
        val on = WorkflowFixtures.workflow("workflow-on-response")
        assertEquals(WorkflowButton(false, on.turnOn.reasons.map { it.text }), turnOnButton(on))
        assertTrue(runButton(on).can)
        val waits = WorkflowFixtures.workflow("workflow-suggestion-response")
        assertEquals(WorkflowButton(false, waits.turnOn.reasons.map { it.text } + ON_YOUR_COMPUTER), turnOnButton(waits))
        assertTrue(tryButton(waits).can)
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
        assertEquals(workflow.turnOn.reasons.map { it.text }, turnOn.reasons)
        val tried = tryButton(workflow)
        assertTrue(tried.reasons.containsAll(workflow.tryIt.toFix))
        assertEquals(ON_YOUR_COMPUTER, tried.reasons.last())
        val ready = WorkflowFixtures.workflow("workflow-turn-on-response")
        assertEquals(WorkflowButton(true, emptyList()), turnOnButton(ready))
        assertFalse("an unavailable button always says something", runButton(ready.copy(run = MayPress(false, emptyList(), emptyList(), null))).reasons.isEmpty())
    }

    @Test
    fun aReasonThatStandsAboveIsNotRepeatedUnderTheNextButton() {
        fun no(vararg reasons: String) = WorkflowButton(false, reasons.toList())
        val can = WorkflowButton(true, emptyList())
        assertEquals("the same, and no more", listOf(no("A", "B", ON_YOUR_COMPUTER), no(HELD_BACK_TOO)), eachReasonOnce(listOf(no("A", "B", ON_YOUR_COMPUTER), no("B", "A", ON_YOUR_COMPUTER))))
        assertEquals("then what is its own", listOf(no("A"), can, no(HELD_BACK_TOO, "C", ON_YOUR_COMPUTER)), eachReasonOnce(listOf(no("A"), can, no("A", "C", ON_YOUR_COMPUTER))))
        // Only where to do it is the same, and that is no reason.
        val apart = listOf(no("A", ON_YOUR_COMPUTER), no("C", ON_YOUR_COMPUTER))
        assertEquals(apart, eachReasonOnce(apart))
        assertEquals(listOf(can, can), eachReasonOnce(listOf(can, can)))
        // Nothing is to fix where this phone cannot show all of it, so that is said under both.
        val unseen = WorkflowFixtures.workflow("workflow-turn-on-response").copy(run = MayPress(true, emptyList(), emptyList(), null), canDo = null)
        val both = listOf(runButton(unseen), turnOnButton(unseen))
        assertEquals(both[0], both[1])
        assertEquals(both, eachReasonOnce(both))
    }

    /** Six things to fix stand under **Try it**, and the same six hold back **Run**. */
    @Test
    fun whatThereIsToFixIsListedOnceOnThePage() {
        val workflow = WorkflowFixtures.workflow("workflow-many-notes-response")
        val each = listOf(tryButton(workflow), runButton(workflow), turnOnButton(workflow))
        val (trying, running, turning) = eachReasonOnce(each)
        assertEquals(each[0], trying)
        assertTrue(trying.reasons.containsAll(workflow.tryIt.toFix))
        assertEquals(HELD_BACK_TOO, running.reasons.first())
        assertEquals(ON_YOUR_COMPUTER, running.reasons.last())
        assertEquals(each[2], turning)
    }

    @Test
    fun thePressIsNamedAsItsButtonIs() {
        val daily = WorkflowFixtures.workflow("workflow-set-time-response")
        assertEquals("You pressed: Run now", pressedWords(WorkflowRequest.Run(daily.id, daily.hash), daily))
        val on = WorkflowFixtures.workflow("workflow-on-response")
        assertEquals("You pressed: Run now", pressedWords(WorkflowRequest.Run(on.id, on.hash), on))
        val manual = WorkflowFixtures.workflow("workflow-response")
        assertEquals("You pressed: Run", pressedWords(WorkflowRequest.Run(manual.id, manual.hash), manual))
        assertEquals("You pressed: Try it", pressedWords(WorkflowRequest.Try(daily.id, daily.hash), daily))
    }

    /** A yes to that question would run the workflow, which nobody asked for. */
    @Test
    fun aTryThatIsTurnedAwayIsNeverAskedAboutAsARun() {
        assertEquals(AfterRefusal.Ask, afterRefusal("confirm", WorkflowRequest.Run("w", "h")))
        assertEquals(AfterRefusal.Ask, afterRefusal("confirm", WorkflowRequest.TurnOn("w", "h")))
        assertEquals(AfterRefusal.Nothing, afterRefusal("confirm", WorkflowRequest.Try("w", "h")))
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
    fun theVersionLastTurnedOnIsShownWhileItIsAnotherOneOrCannotBeRead() {
        val changed = WorkflowFixtures.workflow("workflow-changed-response")
        assertEquals(changed.inUse, otherVersion(changed))
        assertEquals("also while it is off", changed.inUse, otherVersion(changed.copy(on = false, changesNotInUse = false)))
        assertNull("what is shown is what runs", otherVersion(changed.copy(changesNotInUse = false, inUse = changed.inUse!!.copy(lines = null))))
        val notRead = changed.inUse.copy(lines = null, notRead = "It cannot be read.")
        for (workflow in listOf(changed, changed.copy(on = false), changed.copy(changesNotInUse = false))) assertEquals(notRead, otherVersion(workflow.copy(inUse = notRead)))
        assertNull(otherVersion(WorkflowFixtures.workflow()))
        assertNull(otherVersion(WorkflowFixtures.workflow("workflow-on-response")))
        val off = WorkflowFixtures.workflow("workflow-not-read-response")
        assertEquals(off.inUse, otherVersion(off))
    }

    @Test
    fun eachRefusalLeadsSomewhereOrSaysItsReasonAlone() {
        assertEquals(AfterRefusal.TryIt, afterRefusal("not_tried", WorkflowRequest.Run("w", "h")))
        assertEquals(AfterRefusal.TurnOn, afterRefusal("off", WorkflowRequest.Run("w", "h")))
        assertEquals(AfterRefusal.Ask, afterRefusal("confirm", WorkflowRequest.Run("w", "h")))
        assertEquals(AfterRefusal.LetRunAgain, afterRefusal("stopped", WorkflowRequest.Run("w", "h")))
        assertEquals(AfterRefusal.BackToTheList, afterRefusal("gone", WorkflowRequest.Run("w", "h")))
        for (kind in listOf("not_ready", "suggestion_waiting")) assertEquals(ON_YOUR_COMPUTER, refusalHelp(kind))
        for (kind in listOf("changed", "already_on")) assertEquals("This is how it is now. Look at it before you decide.", refusalHelp(kind))
        assertEquals("What you wrote is kept. Put it right and send it again.", refusalHelp("not_fitting"))
        assertEquals("Press it again in a moment.", refusalHelp("not_now"))
        for (kind in listOf("not_tried", "off", "confirm", "stopped", "gone", "limit", "not_yours", "press_used", "something_later")) assertNull(kind, refusalHelp(kind))
        for (alone in listOf("not_ready", "suggestion_waiting", "changed", "already_on", "limit", "not_yours", "not_fitting", "press_used", "not_now", "something_later")) assertEquals(alone, AfterRefusal.Nothing, afterRefusal(alone, WorkflowRequest.Run("w", "h")))
    }

    @Test
    fun aPressOfWhichNothingWasDoneSaysSo() {
        for (code in listOf(ErrorCode.StaleSession, ErrorCode.Busy, ErrorCode.InvalidRequest, ErrorCode.StorageUnavailable, ErrorCode.Disabled, ErrorCode.NotPaired)) {
            assertTrue(code.name, nothingDoneWords(PressState.NothingDone(code, "It is too long.", false)).startsWith("Nothing was done. "))
        }
        assertEquals("Nothing was done. It is too long.", nothingDoneWords(PressState.NothingDone(ErrorCode.InvalidRequest, "It is too long.", false)))
        assertTrue(nothingDoneWords(PressState.NothingDone(ErrorCode.Unreachable, "x", false)).startsWith("Nothing was sent. "))
        assertEquals(OPEN_SOVRA_TO_BUILD, nothingDoneWords(PressState.NothingDone(ErrorCode.Disabled, "x", windowClosed = true)))
    }

    @Test
    fun aStepThatCannotBeReadHoldsBackWhatWouldRunItAndNeverTheTry() {
        val ready = WorkflowFixtures.workflow("workflow-turn-on-response")
        assertTrue(turnOnButton(ready).can)
        val part = ready.copy(steps = Rows(ready.steps.items.drop(1), 1), run = MayPress(true, emptyList(), emptyList(), null))
        for (button in listOf(turnOnButton(part), runButton(part))) assertEquals(WorkflowButton(false, listOf("This phone cannot show all of it. Use Sovra on your computer for this.")), button)
        assertEquals(tryButton(ready), tryButton(part))
    }

    @Test
    fun aTryShowsWhatSilenceDoesOnlyWhereItDoesSomething() {
        val asked = WorkflowFixtures.question().copy(simulated = true, then = KindOfWords("refuse", "The workflow ends."))
        assertTrue(showsSilence(asked))
        assertFalse(showsSilence(asked.copy(then = null)))
        assertFalse("silence is never tried out in a real run", showsSilence(asked.copy(simulated = false)))
    }

    @Test
    fun aStepThatWentWrongIsNeverHeadedAsAYes() {
        for (question in WorkflowFixtures.questions().questions.items) {
            assertEquals(if (question.trouble != null) "What this step does" else "If you say yes", aboutHeading(question))
        }
    }

    @Test
    fun aStepIsSaidNotToHaveWorkedOnlyWhereThatIsKnown() {
        val wrong = WorkflowFixtures.questions().questions.items.single { it.trouble != null }
        assertEquals("Step 2.1 did not work", troubleHeading(wrong, "2.1"))
        assertEquals("A step did not work", troubleHeading(wrong, null))
        val nobodyKnows = WorkflowFixtures.question("workflow-question-nobody-knows-response")
        // In the computer's own words. The number stands beside them where it is known.
        for (number in listOf("2.2", null)) assertEquals("Sovra cannot tell whether a step happened", troubleHeading(nobodyKnows, number))
        assertEquals("Step 2.2", troubleStep(nobodyKnows, "2.2"))
        assertNull(troubleStep(nobodyKnows, null))
        assertNull("its heading names the step", troubleStep(wrong, "2.1"))
        assertEquals("What this step does", aboutHeading(nobodyKnows))
    }

    /** The start and the end, each once, and nothing that was in sight is taken away again. */
    @Test
    fun aQuestionIsReadWhenItsStartAndItsEndHaveBeenInSight() {
        fun InSight.at(from: Float, page: Float = 500f) = and(from, page, first = 100f, line = 40f, last = 1_000f)
        val top = InSight().at(0f)
        assertEquals(InSight(start = true), top)
        assertEquals(READ_FIRST, readHint(top))
        assertEquals("in the middle nothing is added and nothing is lost", top, top.at(300f))
        assertNull("the two need not be there together", readHint(top.at(500f)))
        assertTrue(top.at(500f).at(0f).whole)

        val end = InSight().at(500f)
        assertEquals(InSight(end = true), end)
        assertEquals("only its end was", READ_FROM_THE_START, readHint(end))
        assertNull(readHint(end.at(100f)))

        assertEquals("a first line that is cut at either edge was not in sight", InSight(), InSight().at(110f))
        assertEquals(InSight(), InSight().at(0f, page = 120f))
        assertNull("what fits on the screen is read at once", readHint(InSight().at(0f, page = 1_000f)))
        assertEquals(READ_FIRST, readHint(InSight()))
        assertEquals("before it is laid out nothing is in sight", InSight(), InSight().and(0f, 500f, Float.MAX_VALUE, 40f, Float.MAX_VALUE))
    }

    @Test
    fun oneThatStartsByItselfIsRunBesideItsTime() {
        assertEquals("Run now", runLabel(WorkflowFixtures.workflow("workflow-set-time-response")))
        assertEquals("Run", runLabel(WorkflowFixtures.workflow()))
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
        assertEquals("it can still be said no to", Answering.Buttons, answering(one.copy(about = null, aboutUnreadable = true)))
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
        assertEquals("Carry on" to "Build it", planMessage(plans.getValue("approved"), quiet = true))
        assertNull("the helper is still writing", planMessage(plans.getValue("approved"), quiet = false))
        assertEquals("Ask for it again" to "Show me the plan for this again.", planMessage(plans.getValue("forgotten"), quiet = true))
        for (kind in listOf("waiting", "built", "declined", "replaced")) assertNull(kind, planMessage(plans.getValue(kind), quiet = true))
    }

    @Test
    fun saysTheDayAndTheTimeToAnswerByAndCountsNothingDown() {
        val at = java.util.GregorianCalendar(2026, 11, 25, 14, 30).timeInMillis
        val words = answerBy(at)
        assertTrue(words, words.startsWith("Answer by ") && words.contains("25") && words.contains("30"))
        assertFalse(words.contains("left"))
        val due = dueWords(at)
        assertTrue(due, due.contains("25") && due.contains("30") && due.contains("2026"))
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
