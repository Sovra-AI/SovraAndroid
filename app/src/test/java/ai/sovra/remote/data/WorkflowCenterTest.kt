package ai.sovra.remote.data

import ai.sovra.remote.protocol.FakeDesktop
import ai.sovra.remote.protocol.QuestionAnswer
import ai.sovra.remote.protocol.RemoteClient
import ai.sovra.remote.protocol.Rows
import ai.sovra.remote.protocol.WorkflowFixtures
import ai.sovra.remote.protocol.WorkflowFixtures.edit
import ai.sovra.remote.protocol.WorkflowRequest
import ai.sovra.remote.protocol.WorkflowRunRow
import ai.sovra.remote.protocol.WorkflowRuns
import ai.sovra.remote.protocol.WorkflowsComputer
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The press rules, how often what is on screen is read, and what is left after losing the connection. */
class WorkflowCenterTest {
    private var now = 1_000_000L
    private var names = 0
    private val center = WorkflowCenter(now = { now }, name = { (++names).toString().padStart(32, '0') })
    private val desktop = FakeDesktop()
    private val computer = WorkflowsComputer(desktop).also { desktop.onRead = it::answer }
    private val client: RemoteClient by lazy { desktop.client() }

    private val row = WorkflowFixtures.list().workflows.items.first()
    private val workflow = WorkflowFixtures.workflow()
    private val question = WorkflowFixtures.question()
    private val run = WorkflowRequest.Run(workflow.id, workflow.hash)
    private fun press(subject: String) = center.state.value.presses[subject]
    private suspend fun send(request: WorkflowRequest) = center.send(client, checkNotNull(center.begin(request)))

    // ---- Reading ----

    @Test
    fun readsWhatIsOnScreenAndOnlyWhenItIsDue() = runTest {
        val wait = center.tick(client, listOf(WorkflowPlace.All))
        assertEquals(1, computer.reads.size)
        assertNotNull(center.state.value.list.value)
        assertEquals("something in it is going on", WorkflowCenter.GOING_MS, wait)
        center.tick(client, listOf(WorkflowPlace.All))
        assertEquals("not due yet", 1, computer.reads.size)
        now += WorkflowCenter.GOING_MS
        center.tick(client, listOf(WorkflowPlace.All))
        assertEquals(listOf("workflows" to false, "workflows" to true), computer.reads)
    }

    @Test
    fun readsSlowlyWhenNothingIsGoingOn() = runTest {
        computer.change("workflows") {
            edit(it, "workflows" to JsonArray(emptyList()), "overall" to JsonObject(mapOf("running" to JsonPrimitive(0), "questions" to JsonPrimitive(0), "stopped" to JsonNull)))
        }
        assertEquals(WorkflowCenter.STILL_MS, center.tick(client, listOf(WorkflowPlace.All)))
        now += WorkflowCenter.GOING_MS
        center.tick(client, listOf(WorkflowPlace.All))
        assertEquals(1, computer.reads.size)
        now += WorkflowCenter.STILL_MS
        center.tick(client, listOf(WorkflowPlace.All))
        assertEquals(2, computer.reads.size)
    }

    @Test
    fun aWorkflowTheHelperIsStillFillingInIsReadAsOftenAsOneThatRuns() = runTest {
        val quiet = "a"
        computer.change("workflow_runs", quiet) { edit(it, "runs" to JsonArray(emptyList())) }
        center.tick(client, listOf(WorkflowPlace.One(quiet)))
        fun reads() = computer.reads.count { it.first == "workflow:$quiet" }
        now += WorkflowCenter.GOING_MS
        center.tick(client, listOf(WorkflowPlace.One(quiet)))
        assertEquals(1, reads())
        center.fillingIn(setOf(quiet))
        center.tick(client, listOf(WorkflowPlace.One(quiet)))
        assertEquals(2, reads())
        center.fillingIn(emptySet())
        now += WorkflowCenter.GOING_MS
        center.tick(client, listOf(WorkflowPlace.One(quiet)))
        assertEquals(2, reads())
    }

    @Test
    fun aQuestionAlsoReadsTheRunThatHasTheNumberOfItsStep() = runTest {
        val place = listOf(WorkflowPlace.Question(question.question))
        center.tick(client, place)
        center.tick(client, place)
        assertEquals(listOf("workflow_question:${question.question}", "workflow_run:${question.run}"), computer.reads.map { it.first })
        val steps = center.state.value.run[question.run]!!.value!!.steps.items
        assertTrue(steps.any { it.step == question.step })
    }

    @Test
    fun theOpenQuestionsOfAnEarlierVisitAreForgottenAndReadAnewAtOnce() = runTest {
        center.tick(client, listOf(WorkflowPlace.Questions))
        assertEquals(6, center.state.value.questions.value!!.questions.items.size)
        computer.change("workflow_questions") { edit(it, "questions" to JsonArray((it["questions"] as JsonArray).take(1))) }
        center.forgetQuestions()
        assertNull(center.state.value.questions.value)
        center.tick(client, listOf(WorkflowPlace.Questions))
        assertEquals(1, center.state.value.questions.value!!.questions.items.size)
        assertEquals("all of them are asked for, not only what changed", listOf("workflow_questions" to false, "workflow_questions" to false), computer.reads)
    }

    @Test
    fun keepsWhatItHasWhenTheComputerIsBusyOrTheConnectionDrops() = runTest {
        center.tick(client, listOf(WorkflowPlace.All))
        val list = center.state.value.list.value
        computer.readError = "busy"
        now += WorkflowCenter.STILL_MS
        assertTrue("asked again shortly", center.tick(client, listOf(WorkflowPlace.All)) <= WorkflowCenter.GOING_MS)
        assertEquals(list, center.state.value.list.value)
        assertTrue(center.state.value.list.busy)
        computer.readError = null
        desktop.closeConnections()
        desktop.unreachable = true
        now += WorkflowCenter.STILL_MS
        assertTrue(center.tick(client, listOf(WorkflowPlace.All)) <= WorkflowCenter.GOING_MS)
        assertEquals("what was read stays", list, center.state.value.list.value)
        desktop.unreachable = false
        now += WorkflowCenter.STILL_MS
        center.tick(client, listOf(WorkflowPlace.All))
        assertEquals(list, center.state.value.list.value)
        assertTrue(!center.state.value.list.busy && center.state.value.list.problem == null)
    }

    @Test
    fun saysWhenSomethingIsGoneAndDropsWhatItWas() = runTest {
        center.tick(client, listOf(WorkflowPlace.One(workflow.id)))
        assertEquals(workflow.hash, center.state.value.workflows[workflow.id]!!.value!!.hash)
        computer.put("workflow", WorkflowFixtures.answer("workflow-gone-response"), workflow.id)
        center.lookAgain()
        center.tick(client, listOf(WorkflowPlace.One(workflow.id)))
        val seen = center.state.value.workflows[workflow.id]!!
        assertNull(seen.value)
        assertTrue(!seen.gone.isNullOrBlank())
    }

    private fun page(vararg runs: String, next: String? = null, older: Long = 0, going: Set<String> = emptySet()) = WorkflowRuns(
        "w", null, Rows(runs.map { WorkflowRunRow(it, "", "", 1, null, it in going, false, 0, false) }), next, older, Rows(emptyList()),
    )

    @Test
    fun aFreshPageOfRunsDoesNotCutTheListTheOldOnesWereReadInto() {
        val held = page("c", "b", "a", next = "after-a", older = 5)
        assertEquals(listOf("d", "c", "b", "a"), mergeRuns(held, page("d", "c", next = "after-c", older = 7)).runs.items.map { it.run })
        assertEquals("after-a", mergeRuns(held, page("d", "c", next = "after-c")).next)
        assertEquals("nothing connects the two", listOf("z", "y"), mergeRuns(held, page("z", "y")).runs.items.map { it.run })
        val going = page("c", "b", "a", going = setOf("a"))
        assertEquals("what was going on would now be out of date", listOf("d", "c"), mergeRuns(going, page("d", "c")).runs.items.map { it.run })
    }

    @Test
    fun readsTheNextPageOfRunsAfterTheOnesShown() = runTest {
        center.tick(client, listOf(WorkflowPlace.Runs(workflow.id)))
        val first = center.state.value.runs[workflow.id]!!.value!!
        val older = JsonObject(first.runs.items.first().let {
            mapOf("run" to JsonPrimitive("run-old"), "words" to JsonPrimitive("Done."), "started" to JsonPrimitive("You started it."), "started_at_ms" to JsonPrimitive(1),
                "ended_at_ms" to JsonPrimitive(2), "in_progress" to JsonPrimitive(false), "waiting_its_turn" to JsonPrimitive(false), "questions" to JsonPrimitive(0), "simulated" to JsonPrimitive(false))
        })
        computer.change("workflow_runs", workflow.id) { edit(it, "runs" to JsonArray(listOf(older)), "next" to JsonNull, "older" to JsonPrimitive(0), "not_started" to JsonArray(emptyList())) }
        center.older(client, workflow.id)
        val both = center.state.value.runs[workflow.id]!!.value!!
        assertEquals(first.runs.items.map { it.run } + "run-old", both.runs.items.map { it.run })
        assertNull(both.next)
        assertEquals("the starts that did not happen are on the first page", first.notStarted, both.notStarted)
        assertTrue(center.state.value.readingOlder.isEmpty())
    }

    // ---- Pressing ----

    @Test
    fun aSecondTapIsNotASecondPress() = runTest {
        val first = checkNotNull(center.begin(run))
        assertNull(center.begin(run))
        assertNull("nor another start of the same workflow", center.begin(WorkflowRequest.Try(workflow.id, workflow.hash)))
        assertNotNull("stopping is never held back by a start", center.begin(WorkflowRequest.TurnOff(workflow.id)))
        assertNotNull(center.begin(WorkflowRequest.StopEverything))
        center.send(client, first)
        assertEquals(1, computer.presses.size)
        assertTrue(press(run.subject)!!.state is PressState.Done)
    }

    @Test
    fun oneQuestionIsAnsweredOnce() {
        assertNotNull(center.begin(WorkflowRequest.Answer(question.question, question.content!!, QuestionAnswer.Yes)))
        assertNull(center.begin(WorkflowRequest.Answer(question.question, question.content, QuestionAnswer.No)))
        assertNull(center.begin(WorkflowRequest.MoveOn(question.question, question.content)))
    }

    @Test
    fun aNewPressHasANewName() = runTest {
        send(run)
        val first = press(run.subject)!!.press
        send(run)
        assertNotEquals(first, press(run.subject)!!.press)
    }

    @Test
    fun afterALostAnswerItReadsAgainAndOnlyThePersonTriesAgain() = runTest {
        center.tick(client, listOf(WorkflowPlace.One(workflow.id)))
        desktop.dropReplyFor = "run"
        send(run)
        val lost = press(run.subject)!!
        assertEquals(PressState.NoAnswer(lookedAgain = false), lost.state)
        assertNull("not before the workflow was read again", center.again(run.subject))
        val sent = computer.presses.size
        repeat(5) {
            now += WorkflowCenter.STILL_MS
            center.tick(client, listOf(WorkflowPlace.One(workflow.id)))
        }
        assertEquals("reading never sends a press", sent, computer.presses.size)
        assertEquals(PressState.NoAnswer(lookedAgain = true), press(run.subject)!!.state)

        computer.onPress = { WorkflowsComputer.done(it, again = true, run = "run-7c21") }
        center.send(client, checkNotNull(center.again(run.subject)))
        assertEquals(listOf(lost.press, lost.press), computer.presses.map { (it["press"] as JsonPrimitive).content })
        assertEquals(1, computer.presses.map { it["request"] }.toSet().size)
        assertEquals("run-7c21", (press(run.subject)!!.state as PressState.Done).outcome.run)
    }

    @Test
    fun theSameButtonAfterALostAnswerIsTheSamePressAndAnotherOneIsNot() = runTest {
        desktop.dropReplyFor = "run"
        send(run)
        val lost = press(run.subject)!!.press
        // The workflow is what it was, so pressing Run again cannot run it twice.
        assertEquals(lost, center.begin(run)!!.press)
        center.reset()
        desktop.dropReplyFor = "run"
        send(run)
        // Another request may not use its name: the computer would refuse it.
        assertNotEquals(press(run.subject)!!.press, center.begin(run.copy(seen = "b1".repeat(32)))!!.press)
    }

    @Test
    fun aRetryThatNeverLeftThePhoneIsStillUnanswered() = runTest {
        desktop.dropReplyFor = "run"
        send(run)
        center.looked("workflow:${workflow.id}")
        desktop.unreachable = true
        center.send(client, checkNotNull(center.again(run.subject)))
        assertTrue("the first one may have been done", press(run.subject)!!.state is PressState.NoAnswer)
        desktop.unreachable = false
        center.looked("workflow:${workflow.id}")
        computer.pressError = "busy" to "Busy."
        center.send(client, checkNotNull(center.again(run.subject)))
        assertTrue(press(run.subject)!!.state is PressState.NoAnswer)
    }

    @Test
    fun aPressThatNeverLeftSaysThatNothingWasDone() = runTest {
        desktop.unreachable = true
        send(run)
        assertTrue(press(run.subject)!!.state is PressState.NothingDone)
        center.send(null, checkNotNull(center.begin(run)))
        assertTrue(press(run.subject)!!.state is PressState.NothingDone)
        assertTrue(computer.presses.isEmpty())
    }

    @Test
    fun everyKindOfRefusalIsKeptWithItsReason() = runTest {
        for (kind in listOf("changed", "not_ready", "not_tried", "suggestion_waiting", "off", "already_on", "confirm", "stopped", "limit", "gone", "not_yours",
            "not_fitting", "press_used", "not_now", "something_later")) {
            computer.onPress = { WorkflowsComputer.refused(it, kind, "Because of $kind.") }
            send(run)
            val refused = press(run.subject)!!.state as PressState.Refused
            assertEquals(kind, refused.outcome.kind)
            assertEquals("Because of $kind.", refused.outcome.reason)
        }
        assertEquals("a refused press is over, so each one had a name of its own", 15, computer.presses.map { it["press"] }.toSet().size)
    }

    @Test
    fun aStopThatOnlyThePersonThereCanEndStaysKnownAfterItsReasonIsPutAway() = runTest {
        computer.onPress = { WorkflowsComputer.refused(it, "stopped", "Let them run again at the computer.") }
        send(run)
        assertTrue("a start that was refused says nothing about the stop", center.state.value.endedThere.isEmpty())
        val end = WorkflowRequest.LetRunAgain("run-stop-1")
        send(end)
        center.dismiss(end.subject)
        assertEquals(setOf("run-stop-1"), center.state.value.endedThere)
        // Another reason leaves the way open.
        computer.onPress = { WorkflowsComputer.refused(it, "not_now", "Sovra is starting up.") }
        send(WorkflowRequest.LetRunAgain("run-stop-2"))
        assertEquals(setOf("run-stop-1"), center.state.value.endedThere)
    }

    @Test
    fun aPressIsFollowedByAFreshLookAtWhatIsOnScreen() = runTest {
        center.tick(client, listOf(WorkflowPlace.One(workflow.id)))
        val before = computer.reads.size
        send(run)
        center.tick(client, listOf(WorkflowPlace.One(workflow.id)))
        assertEquals(before + 3, computer.reads.size)
    }

    @Test
    fun whatNobodyAnsweredForOutlivesTheApp() = runTest {
        desktop.dropReplyFor = "run"
        send(run)
        val lost = press(run.subject)!!
        val answer = checkNotNull(center.begin(WorkflowRequest.Answer(question.question, question.content!!, QuestionAnswer.Yes)))
        send(WorkflowRequest.StopEverything) // answered: nothing to keep
        val kept = center.unanswered()

        val fresh = WorkflowCenter(now = { now })
        fresh.restoreUnanswered(kept)
        assertEquals(setOf(lost.request.subject, answer.request.subject), fresh.state.value.presses.keys)
        assertEquals(lost.press, fresh.state.value.presses[lost.request.subject]!!.press)
        assertTrue(fresh.state.value.presses.values.all { it.state == PressState.NoAnswer(false) && it.unanswered })
        assertNull("nothing is sent by coming back", fresh.again(lost.request.subject))
        fresh.restoreUnanswered("not what was kept")
        assertEquals(2, fresh.state.value.presses.size)
        fresh.restoreUnanswered("")
        assertEquals(2, fresh.state.value.presses.size)
    }

    @Test
    fun leavingANoticeDoesNotForgetAPressOnItsWay() = runTest {
        val pressed = checkNotNull(center.begin(run))
        center.dismiss(run.subject)
        assertNotNull(press(run.subject))
        center.send(client, pressed)
        center.dismiss(run.subject)
        assertNull(press(run.subject))
    }

    @Test
    fun anotherComputerStartsWithNothing() = runTest {
        center.tick(client, listOf(WorkflowPlace.All, WorkflowPlace.One(row.id)))
        send(run)
        center.reset()
        assertEquals(WorkflowsState(), center.state.value)
    }

    @Test
    fun placesAreKeptAsText() {
        for (place in listOf(WorkflowPlace.All, WorkflowPlace.Questions, WorkflowPlace.One("art:1"), WorkflowPlace.Runs("a"), WorkflowPlace.Run("r"), WorkflowPlace.Question("run-7c21:s2/ask/1"))) {
            assertEquals(place, WorkflowPlace.restore(place.save()))
        }
        assertNull(WorkflowPlace.restore("one:"))
        assertNull(WorkflowPlace.restore("elsewhere:1"))
    }

    @Test
    fun fixtureQuestionsAreHeldWholeByTheTestComputer() {
        // Guards the scripted computer itself: a question read by itself is always whole.
        val asked = computer.answer(JsonObject(mapOf("kind" to JsonPrimitive("workflow_question"), "question" to JsonPrimitive(question.question))))!!
        assertEquals(JsonPrimitive(true), asked.getValue("question").jsonObject["whole"])
    }
}
