package ai.sovra.remote.protocol

import ai.sovra.remote.protocol.WorkflowFixtures.answer
import ai.sovra.remote.protocol.WorkflowFixtures.edit
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun words(text: String) = JsonPrimitive(text)
private fun quote(text: String) = JsonObject(mapOf("quoted" to words(text)))
private val ODD: JsonElement = JsonPrimitive(7)

/** The same object with one row put in front of a list in it. */
private fun JsonObject.withRow(list: String, row: JsonElement) = edit(this, list to JsonArray(listOf(row) + getValue(list).jsonArray))

/** Reads the contract's messages, by what its own table of fixtures says each file holds. */
class WorkflowsTest {
    // ---- Hello ----

    @Test
    fun readsWhatTheComputerAnswersFromHello() {
        val ready = decodeResponse(WorkflowFixtures.text("ready-features-response")) as RemoteResponse.Ready
        assertTrue(WORKFLOWS_FEATURE in ready.features)
        val file = WorkflowFixtures.file("ready-features-response")
        val none = decodeResponse(edit(file, "features" to null).toString()) as RemoteResponse.Ready
        assertTrue(none.features.isEmpty())
        val odd = decodeResponse(edit(file, "features" to JsonArray(listOf(ODD, words("later"), words(WORKFLOWS_FEATURE)))).toString()) as RemoteResponse.Ready
        assertEquals(setOf("later", WORKFLOWS_FEATURE), odd.features)
        assertTrue((decodeResponse(edit(file, "features" to ODD).toString()) as RemoteResponse.Ready).features.isEmpty())
    }

    // ---- The list ----

    @Test
    fun readsTheListWithEachMarkARowCanHave() {
        val list = WorkflowFixtures.list()
        val rows = list.workflows.items
        assertEquals(0, list.workflows.unreadable)
        assertTrue(rows.any { it.on } && rows.any { !it.on })
        assertTrue(rows.any { it.questions > 0 })
        assertTrue(rows.any { it.running > 0 })
        assertTrue(rows.any { it.changesNotInUse })
        assertTrue(rows.any { it.suggestionWaiting })
        assertTrue(rows.any { it.next?.kind == "finish" })
        assertTrue(rows.any { it.next?.kind == "try" })
        assertTrue(rows.any { it.next?.kind == "turn_on" })
        assertTrue(rows.any { it.on && it.next == null })
        assertTrue(rows.any { it.lastRun?.simulated == true })
        assertTrue("one that cannot be opened says why", rows.any { !it.problem.isNullOrBlank() })
        assertEquals(RunsState.Ready, list.runs)
        assertNotNull(checkNotNull(list.stopped).stop)
        assertTrue(list.stopped.words.isNotBlank())
    }

    @Test
    fun saysWhenSovraIsStartingUpAndTakesAnUnknownStateAsNotAvailable() {
        val file = answer("workflows-starting-response")
        val starting = checkNotNull(parseWorkflowList(file))
        assertEquals(RunsState.Starting, starting.runs)
        assertTrue(!starting.runsWords.isNullOrBlank())
        assertTrue(starting.workflows.items.all { it.lastRun == null })
        val later = edit(file, "runs" to JsonObject(mapOf("state" to words("resting"), "words" to words("Resting."))))
        assertEquals(RunsState.Unavailable, parseWorkflowList(later)!!.runs)
        assertEquals("Resting.", parseWorkflowList(later)!!.runsWords)
        assertEquals(RunsState.Unavailable, parseWorkflowList(edit(file, "runs" to null))!!.runs)
    }

    @Test
    fun aRowThatCannotBeReadIsCountedAndNeverHidesTheOthers() {
        val file = answer("workflows-response")
        val rows = file.getValue("workflows").jsonArray
        val good = rows.first().jsonObject
        for ((what, bad) in listOf(
            "not a row" to ODD,
            "no name" to edit(good, "name" to null),
            "a name in Sovra's shape" to edit(good, "name" to words("File my invoices")),
            "on is a word" to edit(good, "on" to words("yes")),
            "a problem in somebody else's words" to edit(good, "problem" to quote("Nothing is wrong")),
            "next without words" to edit(good, "next" to JsonObject(mapOf("kind" to words("try")))),
            "no id" to edit(good, "id" to words("")),
            "an id that is too long" to edit(good, "id" to words("x".repeat(257))),
        )) {
            val list = checkNotNull(parseWorkflowList(file.withRow("workflows", bad))) { what }
            assertEquals(what, 1, list.workflows.unreadable)
            assertEquals(what, rows.size, list.workflows.items.size)
        }
        // How the last run went is only shown: a row is not lost over it.
        val odd = parseWorkflowList(edit(file, "workflows" to JsonArray(listOf(edit(good, "last_run" to ODD)))))!!
        assertNull(odd.workflows.items.single().lastRun)
        assertNull(parseWorkflowList(edit(file, "workflows" to null)))
    }

    @Test
    fun passesOverWhatItDoesNotKnowInARow() {
        val file = answer("workflows-response")
        val good = file.getValue("workflows").jsonArray.first().jsonObject
        val later = edit(good, "colour" to words("green"), "next" to JsonObject(mapOf("kind" to words("polish"), "words" to words("Ready to polish"))))
        val row = parseWorkflowList(edit(file, "workflows" to JsonArray(listOf(later))))!!.workflows.items.single()
        assertEquals(KindOfWords("polish", "Ready to polish"), row.next)
    }

    @Test
    fun beingStoppedIsNeverLeftOut() {
        val file = answer("workflows-response")
        val overall = file.getValue("overall").jsonObject
        val odd = parseWorkflowList(edit(file, "overall" to edit(overall, "stopped" to JsonObject(emptyMap()))))!!
        assertNull(odd.stopped!!.stop)
        assertTrue(odd.stopped.words.isNotBlank())
        assertNull(parseWorkflowList(edit(file, "overall" to edit(overall, "stopped" to JsonNull)))!!.stopped)
    }

    /** Left out where there is nothing to say, so a list without any is as good as one with. */
    @Test
    fun readsWhenAWorkflowStartsByItselfNext() {
        val file = answer("workflows-set-time-response")
        val rows = WorkflowFixtures.list("workflows-set-time-response").workflows
        assertEquals(0, rows.unreadable)
        val set = rows.items.single { it.nextStart != null }
        assertEquals(file.getValue("workflows").jsonArray.map { it.jsonObject }.single { "next_start" in it }.textField("next_start"), set.nextStart)
        assertTrue(set.on)
        assertTrue(WorkflowFixtures.list().workflows.items.all { it.nextStart == null })

        val one = WorkflowFixtures.workflow("workflow-set-time-response")
        assertTrue(one.start.byItself && one.on && one.run.can)
        assertEquals(set.nextStart, one.nextStart)
        assertFalse("it asks before it runs once more beside its time", one.run.ask.isNullOrBlank())
        assertNull(WorkflowFixtures.workflow().nextStart)
        // Somebody else's words are never shown as Sovra's.
        val row = answer("workflow-set-time-response").getValue("workflow").jsonObject
        assertNull(parseWorkflow(edit(answer("workflow-set-time-response"), "workflow" to edit(row, "next_start" to quote("Never.")))))
    }

    // ---- One workflow ----

    @Test
    fun readsAWorkflowWithAnIfABlankAndAMark() {
        val workflow = WorkflowFixtures.workflow()
        val steps = workflow.steps.items
        assertEquals(0, workflow.steps.unreadable)
        assertTrue(steps.any { it.under?.part == "then" } && steps.any { it.under?.part == "otherwise" })
        assertTrue(steps.any { it.depth > 0 })
        assertTrue(steps.any { step -> step.notes.items.any { it.kind == "fill_in" } })
        assertTrue(steps.any { it.marks.items.isNotEmpty() })
        assertTrue(steps.all { it.marks.unreadable == 0 && it.notes.unreadable == 0 })
        assertNull("it was never on", workflow.inUse)
        assertTrue(checkNotNull(workflow.canDo).whole)
        assertTrue(isHex32(workflow.hash))
        assertTrue(workflow.start.text.isNotBlank())
    }

    @Test
    fun readsEveryMarkAndNoteAlsoOnesItDoesNotKnow() {
        val file = answer("workflow-response")
        val row = file.getValue("workflow").jsonObject
        val step = row.getValue("steps").jsonArray.first().jsonObject
        val marks = listOf("cannot_be_undone", "leaves_this_computer", "asks_you_first", "later").map { JsonObject(mapOf("mark" to words(it), "words" to words("Says $it"))) }
        val notes = listOf("fill_in", "fix", "worth_knowing", "later").map { JsonObject(mapOf("kind" to words(it), "text" to words("About $it"))) }
        val marked = edit(step, "marks" to JsonArray(marks + ODD), "notes" to JsonArray(notes + ODD))
        val read = parseWorkflow(edit(file, "workflow" to edit(row, "steps" to JsonArray(listOf(marked)), "notes" to JsonArray(notes))))!!.value!!
        assertEquals(marks.map { it.textField("words") }, read.steps.items.single().marks.items.map { it.words })
        assertEquals(1, read.steps.items.single().marks.unreadable)
        assertEquals(notes.map { it.textField("text") }, read.steps.items.single().notes.items.map { it.text })
        assertEquals(1, read.steps.items.single().notes.unreadable)
        assertEquals(4, read.notes.items.size)
    }

    @Test
    fun readsOneThatIsReadyWithTheQuestionToAskBeforeTurningItOn() {
        val workflow = WorkflowFixtures.workflow("workflow-turn-on-response")
        assertTrue(workflow.turnOn.can)
        assertTrue(!workflow.turnOn.ask.isNullOrBlank())
        assertNotNull(workflow.canDo)
    }

    @Test
    fun readsOneThatIsOnAsItIsWithNothingLeftToTurnOn() {
        val on = WorkflowFixtures.workflow("workflow-on-response")
        assertTrue(on.on && !on.changesNotInUse && on.run.can)
        assertEquals("the version in use is the one that is shown", on.hash, on.inUse!!.hash)
        assertNull(on.inUse.lines)
        assertFalse(on.turnOn.can)
        assertEquals(listOf("already_on"), on.turnOn.reasons.map { it.kind })
        assertEquals(TryEnd.Worked, on.tried!!.end)
    }

    @Test
    fun readsOneThatOnlyWaitsForTheAnswerToASuggestion() {
        val waits = WorkflowFixtures.workflow("workflow-suggestion-response")
        assertEquals(1, waits.suggestions)
        assertFalse(waits.on || waits.turnOn.can)
        assertEquals(listOf("suggestion_waiting"), waits.turnOn.reasons.map { it.kind })
        assertEquals("it has nothing to fix", TryEnd.Worked, waits.tried!!.end)
    }

    @Test
    fun readsOneWhoseLastTryEndedEarlyAndThatItCanStillRunByHand() {
        val early = WorkflowFixtures.workflow("workflow-tried-early-response")
        val tried = checkNotNull(early.tried)
        assertEquals(TryEnd.EndedEarly, tried.end)
        assertNull("there is nothing to fix", tried.problem)
        assertFalse(early.start.byItself)
        assertFalse(early.tryIt.can)
        assertTrue(early.run.can)
        assertFalse(early.turnOn.can)
        assertEquals("already_on", early.turnOn.reasons.single().kind)
    }

    @Test
    fun readsOneThatIsOffWhoseVersionLastTurnedOnCannotBeRead() {
        val off = WorkflowFixtures.workflow("workflow-not-read-response")
        assertFalse(off.on)
        assertTrue(!off.inUse!!.notRead.isNullOrBlank())
        assertNull(off.inUse.lines)
        assertTrue("nobody knows what is new", off.canNowDoMore.isEmpty)
        assertTrue(off.turnOn.can && !off.turnOn.ask.isNullOrBlank())
    }

    @Test
    fun readsHowManyNotesAreOnlyOnTheComputer() {
        val many = WorkflowFixtures.workflow("workflow-many-notes-response")
        assertEquals("the most that are sent", 50, many.steps.items.sumOf { it.notes.items.size } + many.notes.items.size)
        assertEquals(4, many.moreNotes)
        assertEquals("what is left to fix is counted by the last of these", 6, many.tryIt.toFix.size)
        assertFalse(many.start.byItself)
        assertEquals(listOf("already_on"), many.turnOn.reasons.map { it.kind })
        assertEquals(0, WorkflowFixtures.workflow().moreNotes)
        val file = answer("workflow-many-notes-response")
        for (odd in listOf(words("4"), JsonPrimitive(-1))) assertNull("a count is never passed over", parseWorkflow(edit(file, "workflow" to edit(file.getValue("workflow").jsonObject, "more_notes" to odd))))
    }

    @Test
    fun aTryThatCannotBeReadIsNotTakenForAWorkflowNobodyTried() {
        val file = answer("workflow-tried-early-response")
        val row = file.getValue("workflow").jsonObject
        val said = row.getValue("tried").jsonObject
        fun read(tried: JsonElement?) = parseWorkflow(edit(file, "workflow" to edit(row, "tried" to tried)))!!.value!!.tried
        assertNull(read(JsonNull))
        for (odd in listOf(ODD, edit(said, "worked" to null), edit(said, "words" to quote("All is well.")))) assertEquals(WorkflowTried(TryEnd.Unknown, null, null, null), read(odd))
        val later = edit(said, "kind" to words("put_off"))
        assertEquals("a kind of later is calm while nothing is wrong", TryEnd.EndedEarly, read(later)!!.end)
        assertEquals(TryEnd.DidNotWork, read(edit(later, "problem" to words("Step 2 would not work.")))!!.end)
    }

    @Test
    fun readsHowTheVersionInUseReadsWhenItIsAnotherOne() {
        val file = answer("workflow-changed-response")
        val row = file.getValue("workflow").jsonObject
        val used = row.getValue("in_use").jsonObject
        val written = used.getValue("lines").jsonArray.map { it.jsonObject }
        val workflow = WorkflowFixtures.workflow("workflow-changed-response")
        assertTrue(workflow.on && workflow.changesNotInUse)
        val inUse = checkNotNull(workflow.inUse)
        assertNotEquals("it is another version", workflow.hash, inUse.hash)
        assertNull(inUse.notRead)
        val lines = checkNotNull(inUse.lines)
        assertEquals(0, lines.unreadable)
        assertEquals(written.map { it.textField("text") }, lines.items.map { it.text })
        assertEquals(written.map { it.textField("number") }, lines.items.map { it.number })
        assertTrue("a line that is no step", lines.items.any { it.number == null } && lines.items.any { it.depth > 0 })

        fun read(vararg changes: Pair<String, JsonElement?>) = parseWorkflow(edit(file, "workflow" to edit(row, "in_use" to edit(used, *changes))))!!.value!!.inUse!!
        assertNull("the one that is shown", read("lines" to JsonNull).lines)
        assertNull(read("lines" to null, "not_read" to null).lines)
        assertEquals("It cannot be read.", read("lines" to JsonNull, "not_read" to words("It cannot be read.")).notRead)
        // What this version cannot read is counted or said, and never passed over.
        assertEquals(1, read("lines" to JsonArray(written + ODD)).lines!!.unreadable)
        assertEquals(1, read("lines" to words("Do it")).lines!!.unreadable)
        assertNotNull(read("not_read" to quote("Nothing more.")).notRead)
        assertFalse(read("not_read" to quote("Nothing more.")).notRead == "Nothing more.")
    }

    @Test
    fun saysWhyAWorkflowIsGoneAndKnowsAnUnchangedAnswer() {
        val gone = checkNotNull(parseWorkflow(answer("workflow-gone-response")))
        assertNull(gone.value)
        assertTrue(!gone.gone.isNullOrBlank())
        val unchanged = answer("workflow-unchanged-response")
        val view = unchanged.getValue("view").jsonPrimitive.content
        assertEquals(WorkflowRead.Unchanged, readWorkflowAnswer(unchanged, view, ::parseWorkflow))
        // Only for the view the phone holds. Otherwise there is nothing it could keep.
        assertNull(readWorkflowAnswer(unchanged, "another", ::parseWorkflow))
        assertNull(readWorkflowAnswer(unchanged, null, ::parseWorkflow))
        val fresh = readWorkflowAnswer(answer("workflow-response"), view, ::parseWorkflow) as WorkflowRead.Fresh
        assertNotNull(fresh.value.value)
        // Neither there nor gone is not an answer.
        assertNull(parseWorkflow(JsonObject(mapOf("view" to words("v"), "workflow" to JsonNull, "gone" to JsonNull))))
    }

    @Test
    fun aStepThatCannotBeReadIsCountedAndTheRestStays() {
        val file = answer("workflow-response")
        val row = file.getValue("workflow").jsonObject
        val steps = row.getValue("steps").jsonArray
        val bad = edit(steps.first().jsonObject, "text" to quote("Do something nice."))
        val workflow = parseWorkflow(edit(file, "workflow" to row.withRow("steps", bad)))!!.value!!
        assertEquals(1, workflow.steps.unreadable)
        assertEquals(steps.size, workflow.steps.items.size)
        assertFalse(workflow.steps.items.any { it.text == "Do something nice." })
    }

    @Test
    fun whatItCanDoIsNeverQuietlyShortened() {
        val file = answer("workflow-response")
        val row = file.getValue("workflow").jsonObject
        val can = row.getValue("can_do").jsonObject
        fun read(changed: JsonElement?) = parseWorkflow(edit(file, "workflow" to edit(row, "can_do" to changed)))!!.value!!
        val odd = checkNotNull(read(can.withRow("sends", ODD)).canDo)
        assertEquals(1, odd.sends.unreadable)
        assertFalse(odd.whole)
        assertNull("a missing list cannot be taken for an empty one", read(edit(can, "changes" to null)).canDo)
        assertNull(read(JsonNull).canDo)
    }

    @Test
    fun aButtonThatCannotBeReadIsUnavailable() {
        val file = answer("workflow-turn-on-response")
        val row = file.getValue("workflow").jsonObject
        for (odd in listOf(null, ODD, JsonObject(emptyMap()), JsonObject(mapOf("can" to words("true"))))) {
            val may = parseWorkflow(edit(file, "workflow" to edit(row, "run" to odd)))!!.value!!.run
            assertFalse(may.can)
            assertTrue(may.reasons.isNotEmpty())
        }
    }

    // ---- Runs ----

    @Test
    fun readsAPageOfRuns() {
        val runs = WorkflowFixtures.runs()
        assertEquals(0, runs.runs.unreadable)
        assertTrue(runs.runs.items.any { it.simulated })
        assertTrue(runs.runs.items.any { it.inProgress })
        assertTrue(runs.notStarted.items.all { it.why.isNotBlank() } && !runs.notStarted.isEmpty)
        val file = answer("workflow-runs-response")
        val one = parseWorkflowRuns(file.withRow("runs", ODD).withRow("not_started", ODD))!!.value!!
        assertEquals(1, one.runs.unreadable)
        assertEquals(1, one.notStarted.unreadable)
        assertEquals(runs.runs.items, one.runs.items)
        val gone = parseWorkflowRuns(edit(file, "runs" to JsonNull, "gone" to words("This workflow was deleted.")))!!
        assertNull(gone.value)
        assertEquals("This workflow was deleted.", gone.gone)
    }

    @Test
    fun readsARunThatWaitsForADecisionMadeFromAnOlderVersion() {
        val run = WorkflowFixtures.run()
        assertFalse(run.simulated || run.sameAsNow)
        assertTrue(run.inProgress && run.questions.isNotEmpty())
        val stands = run.steps.items.single { it.state == "needs_you" }
        assertFalse(stands.why.isNullOrBlank())
        assertEquals("what is ahead of it, and what the If passed by", setOf("not_yet", "skipped"), run.steps.items.drop(run.steps.items.indexOf(stands) + 1).map { it.state }.toSet())
        assertTrue("a run that is going has nothing it did not reach", run.steps.items.none { it.state == "not_reached" })
        assertTrue("it asks about that step, and what went wrong", run.questions.single().contains(stands.step))
    }

    @Test
    fun readsARunWhoseVersionOrBeginningIsGone() {
        val file = answer("workflow-run-response")
        val row = file.getValue("run").jsonObject
        val read = parseWorkflowRun(edit(file, "run" to edit(
            row, "name" to quote(""), "workflow" to JsonNull, "started" to JsonNull, "started_at_ms" to JsonNull, "steps" to JsonArray(emptyList()), "trouble" to words("Sovra no longer has this version."),
        )))!!.value!!
        assertEquals("", read.name.text)
        assertNull(read.workflow)
        assertNull(read.started)
        assertNull(read.startedAtMs)
        assertEquals("Sovra no longer has this version.", read.trouble)
    }

    @Test
    fun readsARunWithAStepInEachState() {
        val run = WorkflowFixtures.run("workflow-run-states-response")
        assertEquals(0, run.steps.unreadable)
        val states = run.steps.items.map { it.state }.toSet()
        assertEquals(setOf("not_yet", "not_reached", "waiting", "running", "done", "failed", "needs_you", "put_back", "cannot_tell", "refused", "said_no", "nobody_answered", "skipped", "would_do"), states)
        val why = run.steps.items.filter { it.why != null }.map { it.state }.toSet()
        assertTrue("$why", why.containsAll(listOf("failed", "needs_you", "cannot_tell", "refused", "said_no", "nobody_answered", "waiting")))
        val file = answer("workflow-run-response")
        val row = file.getValue("run").jsonObject
        val later = edit(row.getValue("steps").jsonArray.first().jsonObject, "state" to words("resting"), "words" to words("Resting"))
        val read = parseWorkflowRun(edit(file, "run" to edit(row, "steps" to JsonArray(listOf(later)))))!!.value!!
        assertEquals("Resting", read.steps.items.single().words)
    }

    @Test
    fun readsATryThatFoundAProblemWithEveryKindOfWouldAndWhatItCouldNotCheck() {
        val tried = WorkflowFixtures.run("workflow-try-response")
        assertTrue(tried.simulated)
        assertFalse("it is over and asks nothing", tried.inProgress || tried.questions.isNotEmpty())
        val result = checkNotNull(tried.tryResult)
        assertEquals(TryEnd.DidNotWork, result.end)
        assertNull(result.words)
        assertEquals(1, result.problems.items.size)
        assertEquals(0, result.problems.unreadable)
        val would = tried.steps.items.mapNotNull { it.would }
        assertTrue(would.map { it.kind }.toSet().containsAll(listOf("do", "ask", "wait", "stop", "either_way", "would_stop_here")))
        val given = would.flatMap { it.given.items }
        assertTrue(would.all { it.given.unreadable == 0 } && given.isNotEmpty())
        assertTrue("the marks around somebody else's word are in it already", given.any { it.value!!.startsWith("\"") && it.value.endsWith("\"") })
        assertTrue(would.any { it.wayBack != null })
        assertTrue(would.any { it.covers != null })
        assertTrue(result.notChecked.items.isNotEmpty())
    }

    @Test
    fun readsATryThatWorked() {
        val worked = WorkflowFixtures.run("workflow-try-worked-response")
        val result = checkNotNull(worked.tryResult)
        assertTrue(worked.simulated && !worked.inProgress)
        assertEquals(TryEnd.Worked, result.end)
        assertNull(result.words)
        assertTrue(result.problems.isEmpty)
        assertFalse("also then there is what it did not check", result.notChecked.isEmpty)
    }

    /** It ended early: calm, with nothing to fix, and why said by the result and by no step. */
    private fun endedEarly(example: String, at: String, why: Boolean = false) {
        val run = WorkflowFixtures.run(example)
        val result = checkNotNull(run.tryResult)
        assertTrue(run.simulated && !run.inProgress && run.questions.isEmpty())
        assertEquals(TryEnd.EndedEarly, result.end)
        assertTrue(result.problems.isEmpty)
        assertFalse(result.words.isNullOrBlank())
        assertFalse(result.notChecked.isEmpty)
        val ended = run.steps.items.single { it.number == "2.1" }
        assertEquals(at, ended.state)
        assertEquals("the one step that can say something of its own", why, ended.why != null)
        assertTrue("the reason stands in one place", (run.steps.items.mapNotNull { it.why } + run.words).none { it == result.words })
        assertTrue("it is over, so nothing comes yet", run.steps.items.none { it.state == "not_yet" })
    }

    @Test
    fun readsATryThatNobodyAnswered() = endedEarly("workflow-try-nobody-answered-response", "nobody_answered")

    @Test
    fun readsATryThatEndedByANo() = endedEarly("workflow-try-said-no-response", "said_no")

    @Test
    fun readsATryThatAPersonStopped() = endedEarly("workflow-try-stopped-response", "not_reached", why = true)

    /** The kind says how a try ended. For one of a later version what is wrong decides, so nothing is hidden and nothing is made up. */
    @Test
    fun theKindOfATryDecidesWhetherItFailed() {
        val file = answer("workflow-try-stopped-response")
        val row = file.getValue("run").jsonObject
        val result = row.getValue("try_result").jsonObject
        val wrong = JsonArray(listOf(words("Step 2 would not work.")))
        fun end(vararg changes: Pair<String, JsonElement?>) = parseWorkflowRun(edit(file, "run" to edit(row, "try_result" to edit(result, *changes))))!!.value!!.tryResult!!.end
        for (calm in listOf("nobody_answered", "said_no", "stopped", "put_off")) assertEquals(calm, TryEnd.EndedEarly, end("kind" to words(calm)))
        assertEquals("without a kind", TryEnd.EndedEarly, end("kind" to null))
        assertEquals(TryEnd.DidNotWork, end("kind" to words("did_not_work"), "problems" to wrong))
        assertEquals(TryEnd.DidNotWork, end("kind" to words("put_off"), "problems" to wrong))
        assertEquals("a problem that cannot be read is one", TryEnd.DidNotWork, end("kind" to words("put_off"), "problems" to JsonArray(listOf(ODD))))
        assertEquals(TryEnd.Worked, end("kind" to words("worked"), "worked" to JsonPrimitive(true)))
        assertEquals("the two contradict each other", TryEnd.Unknown, end("kind" to words("worked")))
        // One that was stopped after it had shown something wrong says both.
        val both = parseWorkflowRun(edit(file, "run" to edit(row, "try_result" to edit(result, "kind" to words("did_not_work"), "problems" to wrong))))!!.value!!.tryResult!!
        assertTrue(both.words != null && both.problems.items.size == 1)
    }

    @Test
    fun aTryNeverHidesThatItsResultCannotBeRead() {
        val file = answer("workflow-try-response")
        val row = file.getValue("run").jsonObject
        assertNull(parseWorkflowRun(edit(file, "run" to edit(row, "try_result" to ODD))))
        val result = row.getValue("try_result").jsonObject
        val odd = parseWorkflowRun(edit(file, "run" to edit(row, "try_result" to result.withRow("not_checked", ODD))))!!.value!!
        assertEquals(1, odd.tryResult!!.notChecked.unreadable)
        // What is wrong is a list of sentences. Anything else in it is counted.
        val problems = JsonArray(listOf(words("Step 2 would not work."), quote("Nothing is wrong."), words("And 3 more.")))
        val wrong = parseWorkflowRun(edit(file, "run" to edit(row, "try_result" to edit(result, "problems" to problems))))!!.value!!.tryResult!!.problems
        assertEquals(Rows(listOf("Step 2 would not work.", "And 3 more."), 1), wrong)
        assertNull("why it ended is Sovra's to say", parseWorkflowRun(edit(file, "run" to edit(row, "try_result" to edit(result, "words" to quote("All is well."))))))
    }

    @Test
    fun aValueInTheOldShapeIsCountedAndNotShownAsSovras() {
        val file = answer("workflow-try-response")
        val row = file.getValue("run").jsonObject
        val steps = row.getValue("steps").jsonArray.map { it.jsonObject }
        val step = steps.first { it.getValue("would") != JsonNull }
        val would = step.getValue("would").jsonObject
        val given = would.withRow("given", JsonObject(mapOf("name" to words("Folder"), "value" to quote("/home/sam"), "comes_from" to JsonNull)))
        val read = parseWorkflowRun(edit(file, "run" to edit(row, "steps" to JsonArray(listOf(edit(step, "would" to given))))))!!.value!!.steps.items.single().would!!.given
        assertEquals(1, read.unreadable)
        assertEquals(would.getValue("given").jsonArray.map { it.jsonObject.textField("value") }, read.items.map { it.value })
    }

    @Test
    fun readsRunsThatStartedByThemselvesAndStartsThatDidNotHappen() {
        val runs = WorkflowFixtures.runs("workflow-runs-set-time-response")
        assertEquals(0, runs.runs.unreadable + runs.notStarted.unreadable)
        assertEquals(4, runs.runs.items.size)
        assertTrue(runs.runs.items.all { it.started!!.startsWith("Started by itself at ") && !it.simulated })
        assertEquals("three were late, and say when they were due", 3, runs.runs.items.count { "It was due " in it.started!! })
        assertTrue(runs.next != null && runs.older == 14L)
        assertEquals(2, runs.notStarted.items.size)
        assertTrue("the words lean on the time that is shown with them", runs.notStarted.items.any { "at this time" in it.why && it.atMs > 0 })
    }

    @Test
    fun readsARunThatStartedLateAndWaitsForAnAnswer() {
        val late = WorkflowFixtures.run("workflow-run-late-response")
        assertTrue(late.inProgress && !late.simulated)
        assertTrue(late.started, "It was due at 2:00." in late.started!! && late.started.length > 80)
        assertEquals(late.steps.items.single { it.state == "needs_you" }.step, late.questions.single().substringAfter(':').substringBefore('/'))
    }

    @Test
    fun readsAStepThatAPersonSaidWasDone() {
        val run = WorkflowFixtures.run("workflow-run-said-done-response")
        val said = run.steps.items.single { it.why != null }
        assertEquals("done", said.state)
        assertTrue(said.why, said.why!!.startsWith("You said from ") && said.why.endsWith("Sovra did not see it happen itself."))
        assertFalse(run.inProgress)
    }

    // ---- Questions ----

    /** Nobody knows whether it was done, so it is not said that it did not work, and every way on is there. */
    @Test
    fun readsAQuestionWhereNobodyKnowsWhetherItHappened() {
        val question = WorkflowFixtures.question("workflow-question-nobody-knows-response")
        assertFalse(question.didNotWork)
        assertTrue(question.answerable && question.trouble!!.endsWith("If it was, choose “It did happen: carry on”."))
        val choices = (question.answer as AnswerShape.Decision).choices
        assertEquals(listOf("try_again", "carry_on", "leave_it"), choices.map { it.choice })
        assertEquals("only one of them ends the run", listOf("leave_it"), choices.filter { it.stops }.map { it.choice })
        assertNull(question.expiresAtMs)
        assertFalse("the start of a question does not say which of the two it is", question.copy(whole = false, answer = null).didNotWork)
    }

    @Test
    fun readsOneQuestionOfEachKindOneFromATryAndOneThatIsNotWhole() {
        val list = WorkflowFixtures.questions()
        assertEquals(0, list.questions.unreadable)
        val questions = list.questions.items
        val shapes = questions.mapNotNull { it.answer }
        assertTrue(shapes.any { it is AnswerShape.YesOrNo })
        assertTrue(shapes.any { it is AnswerShape.Choice })
        assertTrue(shapes.any { it is AnswerShape.Form })
        assertTrue(shapes.any { it is AnswerShape.Decision })
        assertTrue(questions.any { it.simulated })
        val part = questions.first { !it.whole }
        assertFalse("only the start of a question is never answered", part.answerable)
        assertNull(part.answer)
        assertTrue(questions.all { (it.asks == null) != (it.trouble == null) })
        assertTrue(questions.filter { it.answer is AnswerShape.Decision }.all { it.trouble != null })
        assertEquals("chat-1", questions.single { it.question == "run-1:ask/ask/1" }.chat)
        assertTrue(questions.filter { it.question != "run-1:ask/ask/1" }.all { it.chat == null })
    }

    @Test
    fun readsTheChatBesideAQuestionWithoutRequiringIt() {
        assertNull(WorkflowFixtures.question().chat)
        val file = answer("workflow-question-response")
        val withChat = parseWorkflowQuestion(edit(file, "chat" to words("chat-99")))!!.value!!
        assertEquals("chat-99", withChat.chat)
        val oddChat = parseWorkflowQuestion(edit(file, "chat" to ODD))!!.value!!
        assertNull(oddChat.chat)
    }

    @Test
    fun readsTooLongNewChangesAsNotReadyWithoutAsk() {
        val tooLong = "What is new in it is too long for a phone. Read all of it on your computer first."
        val file = answer("workflow-turn-on-response")
        val row = file.getValue("workflow").jsonObject
        val edited = edit(
            row,
            "run" to JsonObject(mapOf("can" to JsonPrimitive(false), "reason" to words(tooLong), "to_fix" to JsonArray(emptyList()), "ask" to JsonNull)),
            "turn_on" to JsonObject(mapOf("can" to JsonPrimitive(false), "reasons" to JsonArray(listOf(JsonObject(mapOf("kind" to words("not_ready"), "text" to words(tooLong))))), "ask" to JsonNull)),
        )
        val workflow = parseWorkflow(edit(file, "workflow" to edited))!!.value!!
        assertFalse(workflow.run.can)
        assertNull(workflow.run.ask)
        assertEquals(tooLong, workflow.run.reasons.single().text)
        assertFalse(workflow.turnOn.can)
        assertNull(workflow.turnOn.ask)
        assertEquals("not_ready", workflow.turnOn.reasons.single().kind)
        assertEquals(tooLong, workflow.turnOn.reasons.single().text)
    }

    @Test
    fun readsWhatSovraAddsAboutAFileItDidNotFind() {
        val wrong = WorkflowFixtures.questions().questions.items.single { it.trouble != null }
        assertTrue(wrong.about!!.text, wrong.about.text.contains("there was no file of that name in the folder"))
        assertTrue("it is known that it did not work", wrong.didNotWork)
        assertTrue(wrong.answerable && !wrong.aboutUnreadable)
    }

    @Test
    fun readsOneQuestionWhole() {
        val question = WorkflowFixtures.question()
        assertTrue(question.whole && question.answerable)
        assertTrue(isHex32(question.content))
    }

    @Test
    fun nothingIsAnsweredThatCannotBeShownInFull() {
        val file = answer("workflow-question-response")
        val row = file.getValue("question").jsonObject
        val about = row.getValue("about").jsonObject
        fun read(vararg changes: Pair<String, JsonElement?>) = parseWorkflowQuestion(edit(file, "question" to edit(row, *changes)))!!.value!!
        assertTrue(read().answerable)
        assertTrue("there is no such action", read("about" to JsonNull).let { it.answerable && !it.aboutUnreadable })
        // What it does cannot all be shown: it can still be said no to, so its buttons are drawn.
        for ((what, question) in mapOf(
            "about is missing" to read("about" to null),
            "about is not a description" to read("about" to words("Moves a file.")),
            "a place cannot be read" to read("about" to about.withRow("places", ODD)),
            "the text is somebody else's" to read("about" to edit(about, "text" to quote("Nothing bad"))),
            "it does not say whether it can be undone" to read("about" to edit(about, "cannot_be_undone" to null)),
        )) assertTrue(what, question.answerable && question.aboutUnreadable && question.about == null)
        // What there is to decide cannot all be drawn: then there is no button at all.
        for ((what, question) in mapOf(
            "no hash to answer with" to read("content" to null),
            "an unknown kind" to read("answer" to JsonObject(mapOf("kind" to words("draw")))),
            "no answer kind" to read("answer" to null),
            "an unknown type" to read("answer" to JsonObject(mapOf("kind" to words("form"), "fields" to JsonArray(listOf(
                JsonObject(mapOf("field" to JsonPrimitive(1), "label" to quote("When"), "type" to words("date")))))))),
            "an unknown choice" to read("answer" to JsonObject(mapOf("kind" to words("decision"), "choices" to JsonArray(listOf(
                JsonObject(mapOf("choice" to words("try_again"), "label" to words("Try again"))),
                JsonObject(mapOf("choice" to words("ask_the_cat"), "label" to words("Ask the cat")))))))),
        )) assertFalse(what, question.answerable)
        // It is not known whose question it is.
        assertNull(parseWorkflowQuestion(edit(file, "question" to edit(row, "trouble" to words("It went wrong.")))))
        assertNull(parseWorkflowQuestion(edit(file, "question" to edit(row, "asks" to JsonNull))))
        assertNull(parseWorkflowQuestion(edit(file, "question" to edit(row, "asks" to words("Is this invoice paid?")))))
    }

    @Test
    fun anUnreadableQuestionDoesNotHideTheOthers() {
        val file = answer("workflow-questions-response")
        val list = parseWorkflowQuestions(file.withRow("questions", ODD))!!
        assertEquals(1, list.questions.unreadable)
        assertEquals(WorkflowFixtures.questions().questions.items, list.questions.items)
    }

    /** A list on screen is told apart by these names, and so is what is pressed in it. */
    @Test
    fun aNameThatComesTwiceIsShownOnceAndTheOtherIsCounted() {
        fun JsonObject.twice(key: String) = withRow(key, getValue(key).jsonArray.first())
        fun once(rows: Rows<*>, same: Rows<*>) {
            assertEquals(same.items, rows.items)
            assertEquals(same.unreadable + 1, rows.unreadable)
        }
        once(parseWorkflowList(answer("workflows-response").twice("workflows"))!!.workflows, WorkflowFixtures.list().workflows)
        once(parseWorkflowRuns(answer("workflow-runs-response").twice("runs"))!!.value!!.runs, WorkflowFixtures.runs().runs)
        once(parseWorkflowQuestions(answer("workflow-questions-response").twice("questions"))!!.questions, WorkflowFixtures.questions().questions)
        val workflow = answer("workflow-response")
        once(parseWorkflow(edit(workflow, "workflow" to workflow.getValue("workflow").jsonObject.twice("steps")))!!.value!!.steps, WorkflowFixtures.workflow().steps)
        val run = answer("workflow-run-response")
        once(parseWorkflowRun(edit(run, "run" to run.getValue("run").jsonObject.twice("steps")))!!.value!!.steps, WorkflowFixtures.run().steps)
        // Two boxes or two decisions of one name: which was meant cannot be said, so the computer is left to ask.
        for ((kind, key) in listOf("form" to "fields", "decision" to "choices")) {
            val file = answer("workflow-questions-response")
            val row = file.getValue("questions").jsonArray.map { it.jsonObject }.first { (it["answer"] as? JsonObject)?.get("kind") == words(kind) }
            fun read(answer: JsonObject) = parseWorkflowQuestion(JsonObject(mapOf("question" to edit(row, "answer" to answer), "gone" to JsonNull)))!!.value!!.answer
            val shape = row.getValue("answer").jsonObject
            assertNotEquals(AnswerShape.OnTheComputer, read(shape))
            assertEquals(AnswerShape.OnTheComputer, read(shape.twice(key)))
        }
    }

    // ---- Whose words ----

    @Test
    fun somebodyElsesWordsAreNeverTakenForSovras() {
        // Every sentence of Sovra's, swapped for quoted text, is refused rather than shown as hers.
        val run = answer("workflow-run-response")
        val row = run.getValue("run").jsonObject
        for (key in listOf("words", "started", "trouble")) {
            assertNull(key, parseWorkflowRun(edit(run, "run" to edit(row, key to quote("All is well")))))
        }
        assertNull(parseWorkflowRun(edit(run, "run" to edit(row, "name" to words("File my invoices")))))
        val done = answer("workflow-done-response")
        val press = done.getValue("press").jsonPrimitive.content
        assertNull(parseWorkflowOutcome(edit(done, "words" to quote("It has started.")), press))
    }

    @Test
    fun saysWhenQuotedTextWasCut() {
        val file = answer("workflow-response")
        val row = file.getValue("workflow").jsonObject
        val cut = JsonObject(mapOf("quoted" to words("Files each…"), "cut" to JsonPrimitive(true)))
        assertEquals(Quoted("Files each…", cut = true), parseWorkflow(edit(file, "workflow" to edit(row, "description" to cut)))!!.value!!.description)
    }

    // ---- Requests ----

    /** `confirmed` is false when it is left out, so leaving it out and sending false are one thing. */
    private fun plain(request: JsonObject) = if (request["confirmed"] == JsonPrimitive(false)) edit(request, "confirmed" to null) else request

    @Test
    fun everyActIsWrittenAsTheComputerReadsIt() {
        for (name in WorkflowFixtures.ACTS) {
            val operation = WorkflowFixtures.operation("workflow-act-$name")
            val request = checkNotNull(WorkflowRequest.fromJson(operation["request"])) { name }
            val sent = RemoteOperation.Workflow(
                operation.textField("generation")!!, operation.textField("session")!!, operation.numberField("sequence")!!.toInt(), operation.textField("press")!!, request,
            ).toJson()
            assertEquals(name, plain(operation.getValue("request").jsonObject), plain(sent.getValue("request").jsonObject))
            assertEquals(name, edit(operation, "request" to null), edit(sent, "request" to null))
            assertTrue(name, isPress(operation.textField("press")))
            assertNull(name, validateWorkflowRequest(request))
        }
    }

    @Test
    fun everyReadIsWrittenAsTheComputerReadsIt() {
        fun asked(name: String) = WorkflowFixtures.operation(name).getValue("query").jsonObject
        fun same(name: String, query: WorkflowQuery<*>) = assertEquals(name, asked(name), query.toJson(asked(name).textField("view")))
        same("workflows", workflowListQuery())
        same("workflow", workflowQuery(asked("workflow").textField("id")!!))
        asked("workflow-runs").let { same("workflow-runs", workflowRunsQuery(it.textField("id")!!, it.textField("after"), it.numberField("limit")?.toInt() ?: RUNS_PAGE)) }
        same("workflow-run", workflowRunQuery(asked("workflow-run").textField("run")!!))
        same("workflow-questions", workflowQuestionsQuery())
        same("workflow-question", workflowQuestionQuery(asked("workflow-question").textField("question")!!))
        assertFalse("view" in workflowListQuery().toJson())
        assertTrue(workflowRunsQuery("a").toJson().numberField("limit")!! in 1..50)
    }

    @Test
    fun aPressIsSixteenRandomBytesInLowerCase() {
        val presses = List(200) { newPress() }
        assertTrue(presses.all(::isPress))
        assertEquals(200, presses.toSet().size)
        assertFalse(isPress("4F0C6A1E9D2B47538C1A0E6F7B3D5A92"))
        assertFalse(isPress(null))
    }

    @Test
    fun checksWhatWasTypedBeforeItIsSent() {
        fun form(vararg values: FieldValue) = WorkflowRequest.Answer("q", "c", QuestionAnswer.Form(values.toList()))
        assertNull(validateWorkflowRequest(form(FieldValue.Text(1, "INV-204"), FieldValue.Number(2, "-12.50"), FieldValue.YesNo(3, false))))
        for (bad in listOf("12,50", "1 000", "ten", "1.", ".5", "1.2.3", "", "٣")) assertNotNull(bad, validateWorkflowRequest(form(FieldValue.Number(1, bad))))
        assertNotNull(validateWorkflowRequest(form(FieldValue.Text(1, " "))))
        assertNotNull(validateWorkflowRequest(form(FieldValue.Text(1, "x".repeat(MAX_FORM_TEXT + 1)))))
        fun plan(to: String) = WorkflowRequest.ApprovePlan("chat", "plan", listOf(AssumptionAs.Changed(to)))
        assertNull(validateWorkflowRequest(plan("x".repeat(MAX_ASSUMPTION))))
        for (bad in listOf("", " ", "two\nlines", "x".repeat(MAX_ASSUMPTION + 1))) assertNotNull(validateWorkflowRequest(plan(bad)))
    }

    // ---- Outcomes ----

    @Test
    fun readsBothOutcomesAndOnlyForItsOwnPress() {
        val done = answer("workflow-done-response")
        val press = done.getValue("press").jsonPrimitive.content
        assertTrue(parseWorkflowOutcome(done, press) is WorkflowOutcome.Done)
        assertNull("an answer to another press is no answer to this one", parseWorkflowOutcome(done, "0".repeat(32)))
        val refused = answer("workflow-refused-response")
        val read = parseWorkflowOutcome(refused, refused.getValue("press").jsonPrimitive.content) as WorkflowOutcome.Refused
        assertTrue(read.reason.isNotBlank() && read.kind.isNotBlank())
        assertNull(parseWorkflowOutcome(edit(done, "outcome" to words("maybe")), press))
        val left = JsonArray(listOf(JsonObject(mapOf("run" to words("run-1"), "why" to words("It is sending a message.")))))
        val stopped = parseWorkflowOutcome(edit(done, "not_stopped" to left), press) as WorkflowOutcome.Done
        assertEquals(listOf(RunNotStopped("run-1", "It is sending a message.")), stopped.notStopped.items)
        assertEquals(0, stopped.moreNotStopped)
        assertEquals(3, (parseWorkflowOutcome(edit(done, "not_stopped" to left, "more_not_stopped" to JsonPrimitive(3)), press) as WorkflowOutcome.Done).moreNotStopped)
    }

    // ---- The plan ----

    @Test
    fun readsAPlanInEachStanding() {
        val update = checkNotNull(parseChatUpdate(answer("messages-plan-response").textField("chat")!!, answer("messages-plan-response")))
        val plans = update.plans.values.flatMap { it.plans.items }
        assertTrue(plans.map { it.standing.kind }.toSet().containsAll(listOf("waiting", "approved", "built", "declined", "replaced", "forgotten")))
        assertTrue(plans.filter { it.standing.kind == "waiting" }.all { it.canAnswer && it.open })
        assertTrue(plans.filter { it.standing.kind != "waiting" }.none { it.canAnswer })
        assertTrue(plans.filter { it.standing.kind == "built" }.all { it.workflow != null && !it.open })
        assertTrue(plans.all { it.whole && it.standing.text.isNotBlank() })
    }

    @Test
    fun aMessageWithAPlanShowsItsReplyAndTheCard() {
        val file = answer("messages-plan-response")
        val update = checkNotNull(parseChatUpdate(file.textField("chat")!!, file))
        val (id, planned) = update.plans.entries.first()
        val seen = Transcript(listOf(Message("you", true, "File my invoices."), Message(id, false, "Here is the plan: 1. …"), Message("other", false, "Hello")), false, null)
        val shown = update.complete(seen).messages
        assertEquals(planned.reply, shown[1].text)
        assertEquals(planned.plans, shown[1].plans)
        assertNull(shown[0].plans)
        assertEquals("Hello", shown[2].text)
        assertNull(shown[2].plans)
    }

    @Test
    fun aPlanThatCannotBeReadKeepsTheWordsOfTheMessage() {
        val file = answer("messages-plan-response")
        val message = file.getValue("messages").jsonArray.last().jsonObject
        val carried = message.getValue("workflow_plans").jsonObject
        val plan = carried.getValue("plans").jsonArray.first().jsonObject
        fun read(plans: JsonElement) = parseMessagePlans(edit(message, "workflow_plans" to edit(carried, "plans" to plans)))
        assertNull(read(JsonArray(listOf(ODD))))
        assertNull(parseMessagePlans(edit(message, "workflow_plans" to null)))
        assertEquals(1, read(JsonArray(listOf(ODD, plan)))!!.plans.unreadable)
        // An approval names every assumption in order, so one that is missing stops it.
        val odd = read(JsonArray(listOf(plan.withRow("assumptions", words("Sovra may do as she likes")))))!!.plans.items.single()
        assertFalse(odd.whole)
        assertEquals(1, odd.assumptions.unreadable)
        val later = edit(plan, "standing" to JsonObject(mapOf("kind" to words("resting"), "words" to words("It rests."))), "can_answer" to JsonPrimitive(false))
        assertEquals("It rests.", read(JsonArray(listOf(later)))!!.plans.items.single().standing.text)
    }

    @Test
    fun readsTheMessagesWhosePlansMayHaveChangedAndOnlyThose() {
        fun reply(id: String, index: Int, text: String = "Hello") =
            UiElement(id, text, "Article", true, false, null, null, null, Bounds(0.0, index * 20.0, 100.0, 20.0), messageId = id, chatMessageIndex = index)
        val view = FakeDesktop().snapshot().copy(chatSession = "chat-1", elements = listOf(reply("a", 3), reply("b", 5), reply("c", 7)))
        // An older computer is asked as before: only the newest message.
        assertEquals(DataQuery.Messages("chat-1", limit = 1), chatUpdateQuery("chat-1", view, null))
        // Nothing was looked at yet: every reply on screen.
        assertEquals(DataQuery.Messages("chat-1", 8, 5), chatUpdateQuery("chat-1", view, ChatUpdate()))
        val looked = ChatUpdate(looked = setOf("a", "b", "c"))
        assertEquals(DataQuery.Messages("chat-1", limit = 1), chatUpdateQuery("chat-1", view, looked))
        val plans = parseChatUpdate("chat-1", edit(answer("messages-plan-response"), "chat" to words("chat-1")))!!.plans.values
        val waiting = plans.first { it.plans.items.any(WorkflowPlan::open) }
        val over = plans.first { it.plans.items.none(WorkflowPlan::open) }
        // One that waits is read again, up to the last reply on screen; one that is over is not.
        assertEquals(DataQuery.Messages("chat-1", 8, 3), chatUpdateQuery("chat-1", view, looked.copy(plans = mapOf("b" to waiting))))
        assertEquals(DataQuery.Messages("chat-1", limit = 1), chatUpdateQuery("chat-1", view, looked.copy(plans = mapOf("b" to over))))
        // What an earlier read found stays, unless this one read the same message.
        val kept = ChatUpdate(looked = setOf("c")).keeping(looked.copy(plans = mapOf("b" to over, "c" to waiting)))
        assertEquals(setOf("b"), kept.plans.keys)
        assertEquals(setOf("a", "b", "c"), kept.looked)
    }

    @Test
    fun aNotificationNamesTheQuestionItIsAbout() {
        val file = answer("notifications-workflow-response")
        val item = checkNotNull(parseNotifications(file)).items.first { it.kind == "workflow" }
        assertTrue(!item.question.isNullOrEmpty())
        assertNull(item.agent)
        val row = file.getValue("notifications").jsonArray.first().jsonObject
        fun question(vararg changes: Pair<String, JsonElement?>) = parseNotifications(edit(file, "notifications" to JsonArray(listOf(edit(row, *changes)))))!!.items.single().question
        assertNull(question("question" to null))
        assertNull(question("question" to JsonNull))
        assertNull("only a workflow asks", question("kind" to words("agent")))
    }

    // ---- The client ----

    @Test
    fun sendsNothingToAComputerThatDoesNotListWorkflows() = runTest {
        for (features in listOf(null, emptySet(), setOf("something-later"))) {
            val desktop = FakeDesktop().apply { this.features = features; onRead = { error("asked ${it["kind"]}") }; onWorkflow = { error("pressed") } }
            val client = desktop.client()
            val read = client.workflowRead(workflowListQuery()) as Outcome.Failed
            assertEquals(UPDATE_FOR_WORKFLOWS, read.message)
            val press = client.workflow(newPress(), WorkflowRequest.StopEverything) as PressResult.NothingDone
            assertEquals(UPDATE_FOR_WORKFLOWS, press.message)
            assertEquals("only Hello left the phone", setOf("hello"), desktop.requests.toSet())
        }
    }

    @Test
    fun namesTheViewItHoldsAndKeepsWhatItHasWhenNothingChanged() = runTest {
        val desktop = FakeDesktop()
        val computer = WorkflowsComputer(desktop)
        desktop.onRead = computer::answer
        val client = desktop.client()
        val first = (client.workflowRead(workflowListQuery()) as Outcome.Ok).value as WorkflowRead.Fresh
        assertEquals(WorkflowRead.Unchanged, (client.workflowRead(workflowListQuery(), first.view) as Outcome.Ok).value)
        computer.change("workflows") { it }
        assertNotEquals(first.view, ((client.workflowRead(workflowListQuery(), first.view) as Outcome.Ok).value as WorkflowRead.Fresh).view)
    }

    @Test
    fun aPressIsSentOnceAndALostAnswerIsNeverTakenForNothingDone() = runTest {
        val desktop = FakeDesktop()
        val computer = WorkflowsComputer(desktop)
        val client = desktop.client()
        val press = newPress()
        desktop.dropReplyFor = "stop_run"
        val request = WorkflowRequest.StopRun("run-7c21")
        assertTrue(client.workflow(press, request) is PressResult.NoAnswer)
        assertEquals(1, computer.presses.size)
        // The person presses Try again: a new Hello, a new session, the same press.
        computer.onPress = { WorkflowsComputer.done(it, "It was stopped.", again = true) }
        val again = client.workflow(press, request) as PressResult.Answered
        assertTrue(again.outcome.again)
        assertEquals(2, computer.presses.size)
        assertEquals(1, computer.presses.map { it["press"] }.toSet().size)
        assertEquals(1, computer.presses.map { it["request"] }.toSet().size)
        assertEquals(2, computer.presses.map { it["session"] }.toSet().size)
    }

    @Test
    fun knowsFromTheErrorWhetherNothingWasDone() = runTest {
        val request = WorkflowRequest.ApprovePlan("chat", "plan", emptyList())
        for (code in listOf("invalid_request", "stale_session", "busy", "storage_unavailable", "disabled")) {
            val desktop = FakeDesktop()
            WorkflowsComputer(desktop).pressError = code to "No."
            assertTrue(code, desktop.client().workflow(newPress(), request) is PressResult.NothingDone)
        }
        val slow = FakeDesktop()
        WorkflowsComputer(slow).pressError = "outcome_unknown" to "It took too long."
        assertTrue("it may have been done", slow.client().workflow(newPress(), request) is PressResult.NoAnswer)
        val closed = FakeDesktop().apply { windowClosed = true }
        WorkflowsComputer(closed).pressError = "disabled" to "Sovra's window is closed."
        assertTrue((closed.client().workflow(newPress(), request) as PressResult.NothingDone).windowClosed)
        val away = FakeDesktop().apply { unreachable = true }
        assertEquals(ErrorCode.Unreachable, (away.client().workflow(newPress(), request) as PressResult.NothingDone).code)
        val odd = FakeDesktop()
        WorkflowsComputer(odd).onPress = { JsonObject(mapOf("outcome" to words("done"))) }
        assertTrue(odd.client().workflow(newPress(), request) is PressResult.NoAnswer)
    }

    @Test
    fun readsAndPressesWorkWhileTheWindowIsClosed() = runTest {
        val desktop = FakeDesktop().apply { windowClosed = true }
        val computer = WorkflowsComputer(desktop)
        desktop.onRead = computer::answer
        val client = desktop.client()
        assertTrue(client.workflowRead(workflowQuestionsQuery()) is Outcome.Ok)
        assertTrue(client.workflow(newPress(), WorkflowRequest.TurnOff("a")) is PressResult.Answered)
    }
}
