package ai.sovra.remote.ui

import ai.sovra.remote.MainActivity
import ai.sovra.remote.data.PressState
import ai.sovra.remote.notify.NoticeLink
import ai.sovra.remote.protocol.UPDATE_FOR_WORKFLOWS
import ai.sovra.remote.protocol.WorkflowFixtures
import ai.sovra.remote.protocol.WorkflowRun
import ai.sovra.remote.protocol.WorkflowsComputer
import ai.sovra.remote.protocol.textField
import android.os.Looper
import android.view.KeyEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The app's screen, laid out as on a phone this many dp wide and with text this much larger. */
@Composable
internal fun AsWideAs(dp: Int, text: Float = 1f, content: @Composable () -> Unit) {
    val pixels = LocalResources.current.displayMetrics.widthPixels
    CompositionLocalProvider(LocalDensity provides Density(pixels / dp.toFloat(), text), content = content)
}

/** Workflows through the app's real screen, with the desktop's own fixtures behind it. */
@RunWith(AndroidJUnit4::class)
class WorkflowsScreenTest {
    /** The rule that queues what the app starts, as Android does. The older one ran it at once, even in the middle of a layout. */
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private lateinit var host: WorkflowsHost
    private val computer get() = host.computer

    @Before
    fun setUp() {
        host = WorkflowsHost(compose.activity)
    }

    @After
    fun tearDown() = host.close()

    private fun shown(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    private fun appears(text: String) = compose.waitUntil("“$text” appears", 15_000) { shown(text) }
    private fun leaves(text: String) = compose.waitUntil("“$text” goes away", 15_000) { !shown(text) }
    private fun pressBack() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    /** Scroll the page that is on screen to this text. */
    private fun reach(text: String): SemanticsNodeInteraction {
        compose.waitUntil("“$text” can be scrolled to", 15_000) {
            runCatching { compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText(text)) }.isSuccess
        }
        return compose.onAllNodesWithText(text)[0]
    }

    private fun open(name: String) {
        host.show()
        reach(name).performClick()
        appears("Workflow")
    }

    /** From the list to the questions, and into the one at this place. */
    private fun openQuestion(at: Int) {
        appears("See the question")
        compose.onNodeWithText("See the question").performClick()
        appears("Questions for you")
        val file = WorkflowFixtures.questions().questions.items[at]
        compose.waitUntil(15_000) { host.workflows.state.value.questions.value != null }
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("question:${file.question}"))
        compose.onNodeWithTag("question:${file.question}").performClick()
        compose.waitUntil(15_000) { host.workflows.state.value.question[file.question]?.value != null }
        compose.waitForIdle()
    }

    private fun pressed(count: Int) = compose.waitUntil("$count presses arrive", 15_000) { computer.presses.size >= count }
    private fun request(at: Int = 0): JsonObject = computer.presses[at]["request"]!!.jsonObject
    private fun enabled(text: String) = compose.waitUntil("“$text” can be pressed", 15_000) { compose.onAllNodes(hasText(text) and hasClickAction() and isEnabled()).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun moreOpensTheNativePagesAndBackReturns() {
        host.show(over = null, tab = Tab.More)
        appears("Workflows")
        compose.onNodeWithText("Workflows").performScrollTo().performClick()
        appears("File my invoices")
        assertTrue("the computer's own page stays as it is", host.desktop.delivered.isEmpty())
        reach("Water the plants").performClick()
        appears("Try it")
        compose.onNodeWithContentDescription("Back").performClick()
        appears("File my invoices")
        pressBack()
        appears("Projects")
        assertTrue(computer.presses.isEmpty())
    }

    @Test
    fun anOlderComputerIsToldToUpdateAndAskedNothing() {
        host.desktop.features = null
        host.show()
        appears(UPDATE_FOR_WORKFLOWS)
        assertTrue(computer.reads.isEmpty())
        assertFalse(host.desktop.requests.any { it.startsWith("workflow") })
    }

    @Test
    fun aStepOpensInASheetThatClosesByItsButtonAndByBack() {
        open("Water the plants")
        val step = WorkflowFixtures.workflow("workflow-turn-on-response").steps.items.first { it.number == "2.2" }
        reach(step.text).performClick()
        appears("Step 2.2")
        compose.onNodeWithContentDescription("Close").assertIsDisplayed().performClick()
        leaves("Step 2.2")
        reach(step.text).performClick()
        appears("Step 2.2")
        // The sheet has a window of its own, so this is the key itself and not the page's way back.
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        leaves("Step 2.2")
        assertTrue("the workflow is still open", shown(step.text))
    }

    @Test
    fun aButtonThatWaitsSaysEveryReasonAndNothingItCanDoIsLeftOut() {
        open("Tell me about the washing")
        val workflow = WorkflowFixtures.workflow()
        for (reason in workflow.tryIt.reasons.map { it.text } + workflow.tryIt.toFix + workflow.run.reasons.map { it.text }) reach(reason)
        for (button in listOf("Try it", "Run")) {
            reach(button)
            compose.onNode(hasText(button) and hasClickAction()).assertIsNotEnabled()
        }
        if (!workflow.start.byItself) compose.onNode(hasText("Turn on") and hasClickAction()).assertDoesNotExist()
        reach("What this can do")
        val can = workflow.canDo!!
        for (sentence in can.reads.items + can.changes.items + can.sends.items + can.asks.items) reach(sentence)
        for (title in listOf("It reads", "It can change", "It can send to", "It will ask", "Nowhere")) reach(title)
    }

    @Test
    fun yesIsOnePressAndOnlyAfterEverythingItDoesWasShown() {
        // So narrow and so large that what a yes does cannot all be on screen at once.
        host.show { AsWideAs(320, 2f, it) }
        val question = WorkflowFixtures.question()
        reach("File my invoices").performClick()
        reach("See the question").performClick()
        appears("If you say yes")
        val yes = compose.onNode(hasText("Yes") and hasClickAction())
        yes.assertIsNotEnabled()
        assertTrue(shown("$READ_FIRST."))
        for (line in listOf(question.about!!.text) + question.about.places) compose.onNodeWithText(line).performScrollTo().assertIsDisplayed()
        // By when to answer, and what happens then, are a part of it too.
        compose.onNodeWithText(question.then!!.text).performScrollTo().assertIsDisplayed()
        enabled("Yes")
        intoView(yes)
        val (first, second) = listOf(yes, compose.onNode(hasText("No") and hasClickAction())).map { it.fetchSemanticsNode().size }
        // An odd width leaves one of them a pixel more.
        assertTrue("neither answer is put forward: $first and $second", first.height == second.height && kotlin.math.abs(first.width - second.width) <= 1)
        yes.performClick()
        runCatching { yes.performClick() } // an impatient second tap
        appears("Your answer was sent")
        assertEquals(1, computer.presses.size)
        assertEquals(question.content, request().textField("content"))
        assertEquals("yes", request()["answer"]!!.jsonObject.textField("kind"))
    }

    /** A button is under the question, or at its end where little of it would stay in view. */
    private fun intoView(node: SemanticsNodeInteraction) {
        runCatching { node.performScrollTo() }
    }

    private fun button(label: String) = compose.onNode(hasText(label) and hasClickAction())

    private fun press(label: String) {
        intoView(button(label))
        button(label).performClick()
    }

    /** One question as a notification opens it, so long and so large that it does not fit on the screen. */
    private fun openLong(question: String) {
        computer.describesAtLength(question)
        host.show(over = null, notice = NoticeLink("workflow-question:$question", null, question)) { AsWideAs(320, 2f, it) }
        compose.waitUntil("the question is there", 15_000) { host.workflows.state.value.question[question]?.value != null }
        appears("$READ_FIRST.")
    }

    private fun waitsForReading(label: String) =
        button(label).assertIsNotEnabled().assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, READ_FIRST))

    /**
     * What only ends the run goes at once, from the top of a question that nobody has read yet;
     * what lets the workflow go on waits for the end of it and says so. Pressed as TalkBack presses.
     */
    private fun refusingNeverWaits(question: String, refuse: String, agree: List<String>, sent: JsonObject) {
        openLong(question)
        enabled(refuse)
        agree.forEach(::waitsForReading)
        button(refuse).performSemanticsAction(SemanticsActions.OnClick)
        appears("Your answer was sent")
        assertEquals(1, computer.presses.size)
        assertEquals(sent, request()["answer"])
    }

    /** Reads to the end, and nothing that was waiting for it waits any more. */
    private fun readToTheEnd(agree: List<String>) {
        agree.forEach(::waitsForReading)
        compose.onNodeWithText("Folder 30 to move from", substring = true).performScrollTo()
        // At this size the last place alone can be taller than what is left of the screen.
        compose.onNode(hasScrollAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 10_000f) }
        agree.forEach(::enabled)
        assertFalse(shown("$READ_FIRST."))
    }

    private fun kind(name: String) = JsonObject(mapOf("kind" to JsonPrimitive(name)))
    private fun questionAt(at: Int) = WorkflowFixtures.questions().questions.items[at].question

    @Test
    fun noToAQuestionNeverWaitsForReading() = refusingNeverWaits(WorkflowFixtures.question().question, "No", listOf("Yes"), kind("no"))

    @Test
    fun noInPlaceOfAChoiceNeverWaitsForReading() = refusingNeverWaits(questionAt(0), "No", listOf("Send this answer"), kind("no"))

    @Test
    fun noInPlaceOfAFormNeverWaitsForReading() {
        val question = questionAt(1)
        openLong(question)
        // A form has a Yes and a No of its own to pick, so its answer is the last of them.
        waitsForReading("Send these answers")
        compose.waitUntil(15_000) { runCatching { compose.onAllNodes(hasText("No") and hasClickAction()).onLast().assertIsEnabled() }.isSuccess }
        compose.onAllNodes(hasText("No") and hasClickAction()).onLast().performSemanticsAction(SemanticsActions.OnClick)
        appears("Your answer was sent")
        assertEquals(listOf<Any?>(kind("no")), computer.presses.map { it["request"]!!.jsonObject["answer"] })
    }

    @Test
    fun aDecisionThatOnlyEndsTheRunNeverWaitsForReading() {
        computer.offersToCarryOn(questionAt(5))
        refusingNeverWaits(questionAt(5), "Leave it", listOf("Try again from here", WorkflowsComputer.CARRY_ON), JsonObject(mapOf("kind" to JsonPrimitive("decision"), "choice" to JsonPrimitive("leave_it"))))
    }

    @Test
    fun whatLetsTheWorkflowGoOnWaitsForTheEndOfTheQuestion() {
        // Picked before it was read: only sending it waits.
        openLong(questionAt(0))
        button("Paid").performSemanticsAction(SemanticsActions.OnClick)
        readToTheEnd(listOf("Send this answer"))
        button("Send this answer").performSemanticsAction(SemanticsActions.OnClick)
        appears("Your answer was sent")
        assertEquals("choice", request()["answer"]!!.jsonObject.textField("kind"))
    }

    @Test
    fun aDecisionThatGoesOnWaitsForTheEndOfTheQuestion() {
        computer.offersToCarryOn(questionAt(5))
        openLong(questionAt(5))
        readToTheEnd(listOf("Try again from here", WorkflowsComputer.CARRY_ON))
        button(WorkflowsComputer.CARRY_ON).performSemanticsAction(SemanticsActions.OnClick)
        pressed(1)
        assertEquals("carry_on", request()["answer"]!!.jsonObject.textField("choice"))
    }

    /** Seeing why a no was turned away is not reading what a yes does. */
    @Test
    fun aRefusedNoIsSeenWithoutMovingOnInTheQuestion() {
        computer.onPress = { WorkflowsComputer.refused(it, "not_now", "Sovra is busy with something else.") }
        openLong(WorkflowFixtures.question().question)
        enabled("No")
        button("No").performSemanticsAction(SemanticsActions.OnClick)
        appears("Sovra is busy with something else.")
        compose.onNodeWithText("Sovra is busy with something else.").assertIsDisplayed()
        waitsForReading("Yes")
        enabled("No")
        assertEquals(1, computer.presses.size)
    }

    /** On a phone at its usual text size the answers stay under a long question, a finger away. */
    @Test
    fun theAnswersStayUnderALongQuestion() {
        val question = WorkflowFixtures.question().question
        computer.describesAtLength(question)
        host.show(over = null, notice = NoticeLink("workflow-question:$question", null, question)) { AsWideAs(360, content = it) }
        appears("If you say yes")
        enabled("No")
        button("Yes").assertIsDisplayed().assertIsNotEnabled()
        button("No").assertIsDisplayed().performClick()
        appears("Your answer was sent")
        assertEquals(kind("no"), request()["answer"])
    }

    @Test
    fun aNotificationOpensItsQuestionAndAnswersNothing() {
        val question = WorkflowFixtures.question()
        host.show(over = null, notice = NoticeLink("workflow-question:${question.question}", null, question.question))
        appears("If you say yes")
        compose.waitForIdle()
        assertTrue(computer.presses.isEmpty())
        // Back leads to the list, not out of the app.
        pressBack()
        reach("Water the plants")
    }

    @Test
    fun theOnlyQuestionOpensWithoutAListOfOne() {
        val file = WorkflowFixtures.answer("workflow-questions-response")
        computer.put("workflow_questions", WorkflowFixtures.edit(file, "questions" to JsonArray((file["questions"] as JsonArray).take(1)), "more" to JsonPrimitive(0)))
        host.show()
        appears("See the question")
        compose.onNodeWithText("See the question").performClick()
        appears("Send this answer")
        pressBack()
        reach("Water the plants")
        // Another one is the only one now. It opens by itself as well, and never the earlier one.
        val next = WorkflowFixtures.questions().questions.items[1]
        computer.put("workflow_questions", WorkflowFixtures.edit(file, "questions" to JsonArray((file["questions"] as JsonArray).drop(1).take(1)), "more" to JsonPrimitive(0)))
        reach("See the question").performClick()
        compose.waitUntil("the other question opens", 15_000) { host.workflows.state.value.question[next.question]?.value != null }
        appears("Send these answers")
        assertTrue(computer.presses.isEmpty())
    }

    /** The answer to a press can come when the person has gone elsewhere. */
    @Test
    fun whatStartedAfterThePersonLeftDoesNotPullThemAwayLater() {
        val run = WorkflowFixtures.runs().runs.items.first { it.simulated }.run
        val answer = CompletableDeferred<Unit>()
        computer.onPress = { WorkflowsComputer.done(it, "The try has started.", run = run) }
        host.desktop.replyDelayMs = { op -> if (op == "workflow") answer.await(); 0 }
        open("Morning summary")
        val id = WorkflowFixtures.list().workflows.items.first { it.name.text == "Morning summary" }.id
        enabled("Try it")
        reach("Try it").performClick()
        pressed(1)
        pressBack()
        reach("Water the plants")
        assertEquals(PressState.Sending, host.workflows.state.value.presses["workflow:$id"]?.state)
        answer.complete(Unit)
        compose.waitUntil("the answer has come", 15_000) { host.workflows.state.value.presses["workflow:$id"]?.state is PressState.Done }
        reach("Morning summary").performClick()
        appears("The try has started.")
        compose.waitForIdle()
        assertTrue(shown("Workflow"))
        assertFalse(shown("A try"))
        assertEquals(1, computer.presses.size)
    }

    @Test
    fun movingATryOnIsNotCalledAnAnswer() {
        val question = WorkflowFixtures.questions().questions.items.first { it.simulated && it.whole }.question
        computer.onPress = { WorkflowsComputer.done(it, "It went on as if nobody had answered.") }
        host.show(over = null, notice = NoticeLink("workflow-question:$question", null, question))
        val moveOn = "See what happens if nobody answers"
        appears(moveOn)
        intoView(button(moveOn))
        enabled(moveOn)
        button(moveOn).performClick()
        appears("The try goes on")
        assertFalse(shown("Your answer was sent"))
        assertEquals("move_on", request().textField("act"))
        assertEquals(1, computer.presses.size)
    }

    /**
     * Compose is drawn on one thread, so what it reads may change on that one only. A page asks
     * for its reads itself, and an answer comes back on a thread of its own: it has to be taken
     * in on the main one all the same.
     */
    @Test
    fun everythingAPageReadsChangesOnTheMainThread() {
        val elsewhere = CopyOnWriteArrayList<String>()
        val watching = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        fun <T> watch(name: String, state: StateFlow<T>) = watching.launch {
            // Unconfined goes on wherever the change was made.
            state.drop(1).collect { if (Looper.myLooper() != Looper.getMainLooper()) elsewhere += "$name on ${Thread.currentThread().name}" }
        }
        watch("the workflows", host.workflows.state)
        watch("the computer", host.store.state)
        watch("the agents", host.store.agents.state)
        open("File my invoices")
        reach("Run").performClick()
        pressed(1)
        pressBack()
        openQuestion(0)
        watching.cancel()
        assertEquals(emptyList<String>(), elsewhere.distinct())
    }

    /** What TalkBack reads for a card or a choice is what is under it, so its name has to be part of it. */
    @Test
    fun whatCanBePressedHasItsNameAlsoWhenTheNameIsSomebodyElses() {
        host.show()
        reach("File my invoices")
        compose.onNode(hasText("File my invoices") and hasText("Running") and hasClickAction()).assertIsDisplayed()
        openQuestion(0)
        compose.onNode(hasText("Paid") and hasClickAction()).assertExists()
    }

    private val AccessibilityNodeInfoCompat.children get() = (0 until childCount).mapNotNull { getChild(it) }
    private val AccessibilityNodeInfoCompat.own get() = (contentDescription ?: text)?.toString().orEmpty()
    private val AccessibilityNodeInfoCompat.stopsHere get() = isClickable || isScreenReaderFocusable

    /** What a screen reader says at one stop: its own name, or else what is inside it up to the next stop. */
    private fun AccessibilityNodeInfoCompat.says(): String = own.ifBlank { children.filter { !it.stopsHere }.map { it.says() }.filter { it.isNotBlank() }.joinToString(". ") }
    private fun AccessibilityNodeInfoCompat.written(): List<String> = listOfNotNull(text?.toString()) + children.filter { !it.stopsHere }.flatMap { it.written() }

    /** Every place in the app where a screen reader stops, from the tree that Android hands to it. */
    private fun stops(): List<AccessibilityNodeInfoCompat> {
        fun all(node: AccessibilityNodeInfoCompat): List<AccessibilityNodeInfoCompat> = listOf(node) + node.children.flatMap(::all)
        val root = InstrumentationRegistry.getInstrumentation().uiAutomation.rootInActiveWindow ?: return emptyList()
        return runCatching { all(AccessibilityNodeInfoCompat.wrap(root)).filter { it.stopsHere } }.getOrDefault(emptyList())
    }

    @Test
    fun aScreenReaderSaysEverythingThatIsWrittenOnWhatCanBePressed() {
        fun heard(vararg words: String) = compose.waitUntil("one stop says ${words.toList()}: ${stops().map { it.says() }}", 15_000) { stops().any { stop -> words.all { it in stop.says() } } }
        fun nothingIsLeftOut(page: String) = stops().forEach { stop ->
            assertNotEquals("$page: a stop without a name", "", stop.says())
            stop.written().forEach { assertTrue("$page: “$it” is written but not said in “${stop.says()}”", it in stop.says()) }
        }
        host.show()
        heard("File my invoices", "Needs you", "Running", "On")
        nothingIsLeftOut("the list")
        reach("Water the plants")
        heard("Water the plants", "On", "Changes not in use yet")
        nothingIsLeftOut("the end of the list")
        reach("Questions for you".takeIf { shown(it) } ?: "See the question").performClick()
        heard("Is this invoice paid?", "Answer by")
        nothingIsLeftOut("the questions")
        pressBack()
        open("File my invoices")
        heard("Watch")
        nothingIsLeftOut("a workflow")
        reach("Runs and tries").performClick()
        heard("Simulated", "Finished. Nothing was changed.")
        nothingIsLeftOut("the runs")
    }

    @Test
    fun aChoiceIsAnsweredWhileSovrasWindowIsClosed() {
        host.desktop.windowClosed = true
        host.show(over = null)
        appears("See your workflows")
        compose.onNodeWithText("See your workflows").performScrollTo().performClick()
        openQuestion(0)
        button("Send this answer").assertIsDisplayed().assertIsNotEnabled()
        compose.onNode(hasText("Paid") and hasClickAction()).performScrollTo().performClick()
        enabled("Send this answer")
        button("Send this answer").performClick()
        pressed(1)
        assertEquals(JsonObject(mapOf("kind" to JsonPrimitive("choice"), "option" to JsonPrimitive(1))), request()["answer"])
    }

    @Test
    fun aFormThatDoesNotFitKeepsWhatWasTypedAndTheNextTapIsANewPress() {
        computer.onPress = { WorkflowsComputer.refused(it, "not_fitting", "The total has to be more than nothing.") }
        host.show()
        openQuestion(1)
        compose.onNodeWithContentDescription("Invoice number. Text").performScrollTo().performTextInput("INV-204")
        compose.onNodeWithContentDescription("Total. A number").performScrollTo().performTextInput("0")
        compose.onAllNodesWithText("Yes")[0].performScrollTo().performClick()
        enabled("Send these answers")
        press("Send these answers")
        appears("The total has to be more than nothing.")
        compose.onNodeWithText("INV-204").performScrollTo().assertIsDisplayed()
        enabled("Send these answers")
        press("Send these answers")
        pressed(2)
        assertNotEquals(computer.presses[0].textField("press"), computer.presses[1].textField("press"))
    }

    @Test
    fun aStepThatWentWrongHasItsOwnButtonsAndNoYes() {
        host.show()
        openQuestion(5)
        appears("What this step does")
        assertFalse(shown("Yes") || shown("If you say yes"))
        button("Leave it").assertIsDisplayed()
        enabled("Try again from here")
        press("Try again from here")
        pressed(1)
        assertEquals("try_again", request()["answer"]!!.jsonObject.textField("choice"))
    }

    /** Nobody can say whether it was done, so nothing says that it did not work, and all of the advice is there. */
    @Test
    fun whereNobodyKnowsWhetherItHappenedThePersonDecides() {
        val question = WorkflowFixtures.question("workflow-question-nobody-knows-response")
        computer.put("workflow_question", WorkflowFixtures.answer("workflow-question-nobody-knows-response"))
        host.show(over = null, notice = NoticeLink("workflow-question:${question.question}", null, question.question))
        appears(question.trouble!!)
        compose.onNodeWithText(question.trouble).performScrollTo().assertIsDisplayed()
        appears("A question for you")
        assertTrue("in the computer's own words", shown("Sovra cannot tell whether a step happened"))
        assertFalse(compose.onAllNodes(hasText("did not work", substring = true)).fetchSemanticsNodes().isNotEmpty())
        assertFalse(shown("Yes") || shown("No"))
        for (label in listOf("Try again. If it did happen, it may happen twice", "It did happen: carry on", "Leave it")) button(label).assertExists()
        scrollBy(100_000f)
        enabled("It did happen: carry on")
        press("It did happen: carry on")
        pressed(1)
        assertEquals("carry_on", request()["answer"]!!.jsonObject.textField("choice"))
        assertEquals(question.content, request().textField("content"))
    }

    @Test
    fun whereNobodyKnowsLeavingItNeverWaitsForReading() {
        val question = WorkflowFixtures.question("workflow-question-nobody-knows-response").question
        computer.put("workflow_question", WorkflowFixtures.answer("workflow-question-nobody-knows-response"))
        refusingNeverWaits(
            question, "Leave it", listOf("Try again. If it did happen, it may happen twice", "It did happen: carry on"),
            JsonObject(mapOf("kind" to JsonPrimitive("decision"), "choice" to JsonPrimitive("leave_it"))),
        )
    }

    /** From its run the app knows which step it was, and says so beside the computer's words. */
    @Test
    fun whichStepNobodyKnowsAboutStandsBesideTheWords() {
        val question = WorkflowFixtures.question("workflow-question-nobody-knows-response")
        computer.put("workflow_question", WorkflowFixtures.answer("workflow-question-nobody-knows-response"))
        open("File my invoices")
        reach("Watch").performClick()
        appears("A run")
        val step = WorkflowFixtures.run().steps.items.first { it.step == question.step }
        reach("See the question").performClick()
        appears(question.trouble!!)
        assertTrue(shown("Sovra cannot tell whether a step happened"))
        compose.onNodeWithText("Step ${step.number}").performScrollTo().assertIsDisplayed()
    }

    private fun scrollBy(pixels: Float) =
        compose.onNode(hasScrollAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, pixels) }

    /** What was in sight stays read, wherever the person goes. Another question under the same name starts anew. */
    @Test
    fun whatWasReadStaysReadUntilTheQuestionChanges() {
        val question = questionAt(2)
        openLong(question)
        waitsForReading("Yes")
        scrollBy(100_000f)
        enabled("Yes")
        scrollBy(-100_000f)
        enabled("Yes")
        pressBack()
        appears("See the question")
        fun again() {
            compose.onNodeWithText("See the question").performScrollTo().performClick()
            appears("Questions for you")
            compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasTestTag("question:$question"))
            compose.onNodeWithTag("question:$question").performClick()
            appears("If you say yes")
        }
        again()
        enabled("Yes")
        pressBack()
        // It changes while nobody looks at it.
        computer.change("workflow_question", question) {
            WorkflowFixtures.edit(it, "question" to WorkflowFixtures.edit(it["question"]!!.jsonObject, "content" to JsonPrimitive("ab".repeat(32))))
        }
        pressBack()
        again()
        compose.waitUntil(15_000) { host.workflows.state.value.question[question]?.value?.content == "ab".repeat(32) }
        compose.waitForIdle()
        waitsForReading("Yes")
        scrollBy(100_000f)
        enabled("Yes")
    }

    /** Android puts the app away, and it is opened again with nothing but what was saved. */
    private fun readThenPutAway(changed: Boolean) {
        val question = questionAt(2)
        var kept: Map<String, List<Any?>> = emptyMap()
        lateinit var registry: SaveableStateRegistry
        fun openSaved() {
            computer.describesAtLength(question)
            host.show(over = null, notice = NoticeLink("workflow-question:$question", null, question).takeIf { kept.isEmpty() }) { content ->
                val outer = LocalSaveableStateRegistry.current
                val restored = remember { SaveableStateRegistry(kept) { outer?.canBeSaved(it) ?: true }.also { registry = it } }
                CompositionLocalProvider(LocalSaveableStateRegistry provides restored) { AsWideAs(320, 2f, content) }
            }
            compose.waitUntil("the question is there", 15_000) { host.workflows.state.value.question[question]?.value != null }
            compose.waitForIdle()
        }
        openSaved()
        waitsForReading("Yes")
        scrollBy(100_000f)
        enabled("Yes")
        compose.runOnIdle { kept = registry.performSave() }
        host.close()
        compose.waitForIdle()
        host = WorkflowsHost(compose.activity)
        if (changed) computer.change("workflow_question", question) {
            WorkflowFixtures.edit(it, "question" to WorkflowFixtures.edit(it["question"]!!.jsonObject, "content" to JsonPrimitive("ab".repeat(32))))
        }
        openSaved()
    }

    @Test
    fun whatWasReadStaysReadWhenAndroidPutsTheAppAway() {
        readThenPutAway(changed = false)
        enabled("Yes")
    }

    @Test
    fun aQuestionThatChangedWhileTheAppWasAwayIsReadAgain() {
        readThenPutAway(changed = true)
        waitsForReading("Yes")
        scrollBy(-100_000f)
        scrollBy(100_000f)
        enabled("Yes")
    }

    /** Without a description of an action it is the question itself that has to be read. */
    @Test
    fun aQuestionWithoutADescriptionIsReadToItsEndToo() {
        val question = questionAt(0)
        computer.change("workflow_question", question) {
            val asked = WorkflowFixtures.edit(it["question"]!!.jsonObject, "asks" to JsonObject(mapOf("quoted" to JsonPrimitive("Is this invoice paid? ".repeat(60)))))
            WorkflowFixtures.edit(it, "question" to asked)
        }
        host.show(over = null, notice = NoticeLink("workflow-question:$question", null, question)) { AsWideAs(320, 2f, it) }
        appears("$READ_FIRST.")
        button("Paid").performSemanticsAction(SemanticsActions.OnClick)
        waitsForReading("Send this answer")
        scrollBy(100_000f)
        enabled("Send this answer")
        assertFalse(shown("$READ_FIRST."))
    }

    @Test
    fun aQuestionForSomeoneElseHasNoButtons() {
        host.show()
        openQuestion(3)
        compose.onNodeWithText(WorkflowFixtures.questions().questions.items[3].whoMayAnswer).performScrollTo().assertIsDisplayed()
        assertFalse(shown("Yes") || shown("No"))
    }

    @Test
    fun aLostAnswerIsTriedAgainOnlyByThePersonAndUnderTheSameName() {
        open("File my invoices")
        host.desktop.dropReplyFor = "run"
        enabled("Run")
        reach("Run").performClick()
        appears(NOT_HEARD)
        enabled("Try again")
        assertEquals("nothing is sent again by itself", 1, computer.presses.size)
        // Which press it was, and none beside it that could do the same a second time.
        compose.onNodeWithText("You pressed: Run").assertExists()
        reach(LAST_PRESS_OPEN)
        for (held in listOf("Try it", "Run", "Turn on")) {
            reach(held)
            button(held).assertIsNotEnabled()
        }
        enabled("Turn off")
        reach("Try again").performClick()
        pressed(2)
        leaves(NOT_HEARD)
        for (same in listOf("press", "request")) assertEquals(computer.presses[0][same], computer.presses[1][same])
    }

    @Test
    fun turningOnShowsEverythingItCanDoBeforeItIsConfirmed() {
        computer.asksBeforeTurningOn("c")
        open("Water the plants")
        enabled("Turn on")
        reach("Turn on").performClick()
        appears("Turn on this workflow?")
        val can = WorkflowFixtures.workflow("workflow-turn-on-response").canDo!!
        for (sentence in can.reads.items + can.changes.items + can.asks.items) compose.onNodeWithText(sentence).assertExists()
        compose.onNodeWithText("Not now").performScrollTo().performClick()
        assertTrue(computer.presses.isEmpty())
        reach("Turn on").performClick()
        appears("Turn on this workflow?")
        compose.onNode(hasText("Turn on") and hasClickAction()).performScrollTo().performClick()
        pressed(1)
        assertEquals(JsonPrimitive(true), request()["confirmed"])
    }

    @Test
    fun aChangedWorkflowShowsWhatRunsNowBesideItsNewSteps() {
        open("Water the plants")
        val changed = WorkflowFixtures.workflow("workflow-changed-response")
        reach("Changes not in use yet")
        reach(changed.steps.items.first { it.number == "2.1" }.text)
        reach("What runs now")
        for (line in changed.inUse!!.lines!!.items) {
            compose.onNode(hasText(line.text) and hasAnyAncestor(hasTestTag("what-runs-now"))).assertExists()
        }
        assertTrue("it is only to be read", compose.onAllNodes(hasClickAction() and hasAnyAncestor(hasTestTag("what-runs-now"))).fetchSemanticsNodes().isEmpty())
        // Nothing to ask about, so one press turns it on.
        reach("Turn on").performClick()
        pressed(1)
        assertEquals("turn_on", request().textField("act"))
    }

    @Test
    fun aVersionThatCannotBeReadIsNeverTakenForNothingMore() {
        computer.cannotReadTheVersionInUse("c")
        open("Water the plants")
        val example = WorkflowFixtures.workflow("workflow-not-read-response")
        reach("What runs now")
        reach(example.inUse!!.notRead!!)
        reach(CANNOT_TELL_WHAT_IS_NEW)
        reach("Turn on").performClick()
        appears(example.turnOn.ask!!)
        compose.onNodeWithText(CANNOT_TELL_WHAT_IS_NEW).assertExists()
        assertTrue(computer.presses.isEmpty())
    }

    @Test
    fun aWorkflowThatIsGoneLeadsBackToTheListWithTheReason() {
        computer.onPress = { WorkflowsComputer.refused(it, "gone", "This workflow is not there any more.") }
        open("Water the plants")
        enabled("Turn on")
        reach("Turn on").performClick()
        appears("Workflows")
        comesIntoView("This workflow is not there any more.")
        assertEquals(1, computer.presses.size)
    }

    /** It is seen without scrolling for it. */
    private fun comesIntoView(text: String) = compose.waitUntil("“$text” is in view", 15_000) { runCatching { compose.onNodeWithText(text).assertIsDisplayed() }.isSuccess }

    @Test
    fun whatCameOfAPressComesIntoViewAtTheLargestText() {
        computer.onPress = { WorkflowsComputer.done(it, "It is on now.") }
        host.show { AsWideAs(320, 2f, it) }
        reach("Water the plants").performClick()
        enabled("Turn on")
        button("Turn on").performScrollTo().performClick()
        comesIntoView("It is on now.")
        assertEquals(1, computer.presses.size)
    }

    @Test
    fun whatIsPressedAtTheEndOfTheListIsAnsweredInView() {
        computer.onPress = { WorkflowsComputer.done(it, "Everything has stopped.") }
        computer.change("workflows") { list ->
            WorkflowFixtures.edit(list, "overall" to WorkflowFixtures.edit(list["overall"]!!.jsonObject, "running" to JsonPrimitive(0), "stopped" to JsonNull))
        }
        host.show { AsWideAs(320, 2f, it) }
        reach("Stop everything")
        button("Stop everything").performScrollTo().performClick()
        appears("Stop everything?")
        compose.onNode(hasText("Stop everything") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
        comesIntoView("Everything has stopped.")
        assertEquals(1, computer.presses.size)
    }

    /** From the workflow into a try that went as this example has it. */
    private fun tryOut(example: String): WorkflowRun {
        val seen = WorkflowFixtures.run(example)
        computer.put("workflow_run", WorkflowFixtures.answer(example))
        computer.onPress = { WorkflowsComputer.done(it, run = seen.run) }
        open("Morning summary")
        enabled("Try it")
        reach("Try it").performClick()
        appears("A try")
        compose.waitUntil(15_000) { host.workflows.state.value.run[seen.run]?.value != null }
        return seen
    }

    private fun headed(text: String) = compose.onNode(hasText(text) and isHeading()).assertIsDisplayed()

    @Test
    fun aTryIsHeadedSimulatedFromItsFirstStepToItsLast() {
        val seen = tryOut("workflow-try-response")
        headed("It did not work")
        for (problem in seen.tryResult!!.problems.items) reach(problem).assertIsDisplayed()
        assertFalse("it is over and asks nothing", shown("See the question") || shown("Stop"))
        for (step in seen.steps.items) {
            reach(step.text)
            compose.onNodeWithText(SIMULATED).assertIsDisplayed()
            // Sovra's text, with the marks around somebody else's words already in it.
            for (given in step.would?.given?.items.orEmpty()) reach(given.value!!)
        }
        for (line in seen.tryResult.notChecked.items) reach(line.text)
        compose.onNodeWithText(SIMULATED).assertIsDisplayed()
        assertEquals("a try is watched, not started again", 1, computer.presses.size)
    }

    @Test
    fun aTryThatWorkedSaysSoAndWhatItDidNotCheck() {
        val seen = tryOut("workflow-try-worked-response")
        headed("It worked")
        for (line in seen.tryResult!!.notChecked.items) reach(line.text)
    }

    /** Calm, with a heading and a state in words, and why it ended in one place only. */
    private fun endsEarly(example: String, stands: String) {
        val seen = tryOut(example)
        headed("It ended early")
        assertFalse(shown("It did not work"))
        val why = seen.tryResult!!.words!!
        compose.onNodeWithText(why).assertIsDisplayed()
        for (step in seen.steps.items) {
            reach(step.text)
            assertTrue("why it ended is said once", compose.onAllNodesWithText(why).fetchSemanticsNodes().size <= 1)
        }
        reach(seen.steps.items.first { it.number == "2.1" }.text)
        compose.onNode(hasText(seen.steps.items.first { it.number == "2.1" }.text) and hasText(stands) and hasClickAction()).assertExists()
    }

    @Test
    fun aTryThatNobodyAnsweredEndsEarlyAndCalmly() = endsEarly("workflow-try-nobody-answered-response", "Nobody answered")

    @Test
    fun aTryThatEndedByANoEndsEarlyAndCalmly() = endsEarly("workflow-try-said-no-response", "Said no")

    @Test
    fun aTryThatWasStoppedEndsEarlyAndCalmly() = endsEarly("workflow-try-stopped-response", "Not reached")

    /** Whoever wants to stop something has no time for a question. The computer asks nothing either. */
    @Test
    fun aRunIsStoppedAtOnce() {
        open("File my invoices")
        reach("Watch").performClick()
        appears("A run")
        enabled("Stop")
        reach("Stop").performClick()
        pressed(1)
        assertTrue("nothing is asked first", compose.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty())
        assertEquals("stop_run", request().textField("act"))
        assertEquals("run-7c21", request().textField("run"))
        appears("It has started.")
        assertEquals(1, computer.presses.size)
    }

    @Test
    fun aRunIsStoppedAtOnceFromItsWorkflowToo() {
        open("File my invoices")
        reach("Watch")
        compose.onNode(hasContentDescription("Stop this run") and hasClickAction()).performClick()
        pressed(1)
        assertEquals("stop_run", request().textField("act"))
        assertTrue(compose.onAllNodes(isDialog()).fetchSemanticsNodes().isEmpty())
    }

    /** One with a set time says when it starts next, under its name, also to a screen reader, and is run beside that. */
    @Test
    fun aWorkflowWithASetTimeSaysWhenItStartsNext() {
        val list = WorkflowFixtures.list("workflows-set-time-response")
        val row = list.workflows.items.single { it.nextStart != null }
        val seen = WorkflowFixtures.workflow("workflow-set-time-response")
        computer.put("workflows", WorkflowFixtures.answer("workflows-set-time-response"))
        computer.holds(row.id, "workflow-set-time-response")
        computer.onPress = { WorkflowsComputer.done(it) }
        host.show()
        reach(row.nextStart!!)
        compose.waitUntil(15_000) { stops().any { stop -> row.name.text in stop.says() && row.nextStart in stop.says() } }
        reach(row.name.text).performClick()
        appears("Workflow")
        reach(seen.nextStart!!).assertIsDisplayed()
        reach(seen.start.text)
        reach("Run now")
        enabled("Run now")
        button("Run now").performScrollTo().performClick()
        appears(seen.run.ask!!)
        assertTrue(computer.presses.isEmpty())
        compose.onNode(hasText("Run now") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
        pressed(1)
        assertEquals("run", request().textField("act"))
        assertEquals(JsonPrimitive(true), request()["confirmed"])
    }

    @Test
    fun aLostAnswerToRunNowNamesThatButton() {
        val row = WorkflowFixtures.list("workflows-set-time-response").workflows.items.first { it.nextStart != null }
        computer.put("workflows", WorkflowFixtures.answer("workflows-set-time-response"))
        computer.holds(row.id, "workflow-set-time-response")
        host.show()
        host.desktop.dropReplyFor = "run"
        reach(row.name.text).performClick()
        reach("Run now")
        enabled("Run now")
        button("Run now").performScrollTo().performClick()
        appears("Run this workflow now?")
        compose.onNode(hasText("Run now") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
        appears(NOT_HEARD)
        compose.onNodeWithText("You pressed: Run now").assertExists()
    }

    /**
     * For a workflow whose folder Sovra chose, the first try is made on the computer. No example
     * holds that sentence yet, so this one only stands for it.
     */
    @Test
    fun aTryThatBelongsToTheComputerSaysSoInFullAndIsNeverTakenForARun() {
        val why = "Sovra's helper chose a folder this reads: \"/home/sam/Invoices\". Try it on your computer first."
        val id = WorkflowFixtures.list().workflows.items.first { it.name.text == "Water the plants" }.id
        computer.onPress = {
            // It became so after this phone last read it.
            computer.cannotBeTried(id, why)
            WorkflowsComputer.refused(it, "confirm", why)
        }
        host.show { AsWideAs(320, 2f, it) }
        reach("Water the plants").performClick()
        reach("Try it")
        enabled("Try it")
        button("Try it").performScrollTo().performClick()
        pressed(1)
        // Once as what came of the press, and once under the button that cannot be pressed now.
        compose.waitUntil(15_000) { compose.onAllNodesWithText(why).fetchSemanticsNodes().size == 2 }
        button("Try it").assertIsNotEnabled()
        nothingIsCut("a try that belongs to the computer")
        assertFalse(shown("Answer Sovra’s question") || shown("Run this workflow now?"))
        assertEquals(listOf("try"), computer.presses.map { it["request"]!!.jsonObject.textField("act") })
    }

    @Test
    fun whatThereIsToFixIsListedOnceAndTheNextButtonPointsToIt() {
        val id = WorkflowFixtures.list().workflows.items.first { it.name.text == "Water the plants" }.id
        val workflow = WorkflowFixtures.workflow("workflow-many-notes-response")
        computer.holds(id, "workflow-many-notes-response")
        open("Water the plants")
        reach(HELD_BACK_TOO)
        for (fix in workflow.tryIt.toFix) assertEquals(fix, 1, compose.onAllNodesWithText(fix).fetchSemanticsNodes().size)
        button("Turn on").assertIsNotEnabled()
            .assert(SemanticsMatcher("says why") { node -> node.config.getOrNull(SemanticsProperties.StateDescription).orEmpty().contains(HELD_BACK_TOO) })
    }

    @Test
    fun runsThatStartedByThemselvesAndStartsThatDidNotHappenSayWhen() {
        val runs = WorkflowFixtures.runs("workflow-runs-set-time-response")
        computer.put("workflow_runs", WorkflowFixtures.answer("workflow-runs-set-time-response"))
        open(runs.name!!.text)
        reach("Runs and tries").performClick()
        for (run in runs.runs.items) reach(run.started!!)
        reach("Did not start")
        for (missed in runs.notStarted.items) {
            reach(missed.why).assertIsDisplayed()
            // Its words speak of "this time".
            reach(dueWords(missed.atMs)).assertIsDisplayed()
        }
    }

    @Test
    fun aRunThatStartedLateSaysWhenItWasDue() {
        val late = WorkflowFixtures.run("workflow-run-late-response")
        computer.put("workflow_run", WorkflowFixtures.answer("workflow-run-late-response"), "run-7c21")
        open("File my invoices")
        reach("Watch").performClick()
        appears(late.words)
        compose.onNode(hasText(late.started!!, substring = true)).assertIsDisplayed()
        reach("See the question")
    }

    @Test
    fun aStepThatAPersonSaidWasDoneSaysWhoSaidSo() {
        val run = WorkflowFixtures.run("workflow-run-said-done-response")
        computer.put("workflow_run", WorkflowFixtures.answer("workflow-run-said-done-response"))
        open("File my invoices")
        reach("Watch").performClick()
        appears(run.words)
        val step = run.steps.items.single { it.why != null }
        reach(step.why!!).assertIsDisplayed()
        compose.onNode(hasText(step.why) and hasText("Done") and hasClickAction()).performClick()
        appears("Step ${step.number}")
        assertTrue("also on the sheet of the step", compose.onAllNodesWithText(step.why).fetchSemanticsNodes().size > 1)
    }

    @Test
    fun aRunLeadsToTheQuestionOfTheStepThatDidNotWork() {
        val run = WorkflowFixtures.run()
        open("File my invoices")
        reach("Watch").performClick()
        appears("A run")
        reach(run.steps.items.last().text)
        compose.onNode(hasText(run.steps.items.last().text) and hasText("Not yet") and hasClickAction()).assertExists()
        reach("See the question").performClick()
        appears("What this step does")
        compose.onNodeWithText("there was no file of that name", substring = true).performScrollTo().assertIsDisplayed()
        enabled("Leave it")
        assertFalse(shown("Yes"))
    }

    @Test
    fun aWorkflowThatIsOnSaysThatThereIsNothingToTurnOn() {
        computer.holds("a", "workflow-on-response")
        open("Morning summary")
        reach(WorkflowFixtures.workflow("workflow-on-response").turnOn.reasons.single().text)
        button("Turn on").assertIsNotEnabled()
        enabled("Run")
        assertFalse("nothing is wrong and nothing is left to do", shown(ON_YOUR_COMPUTER) || shown("What runs now"))
    }

    @Test
    fun aSuggestionThatWaitsIsSaidAndTheWorkflowCanStillBeTried() {
        computer.holds("a", "workflow-suggestion-response")
        open("Morning summary")
        reach(changeWaiting.words)
        reach(WorkflowFixtures.workflow("workflow-suggestion-response").turnOn.reasons.single().text)
        button("Turn on").assertIsNotEnabled()
        enabled("Try it")
    }

    @Test
    fun aLastTryThatEndedEarlyIsExplainedOnceAndTriedAgain() {
        computer.holds("a", "workflow-tried-early-response")
        open("Morning summary")
        val why = WorkflowFixtures.workflow("workflow-tried-early-response").tried!!.words!!
        compose.onNodeWithText("The last try ended early.", substring = true).assertIsDisplayed()
        reach(why)
        assertEquals("under the button that waits for it, and nowhere else", 1, compose.onAllNodesWithText(why).fetchSemanticsNodes().size)
        button("Turn on").assertIsNotEnabled()
        enabled("Try it")
    }

    @Test
    fun aVersionLastTurnedOnThatCannotBeReadIsSaidWhileItIsOff() {
        computer.holds("a", "workflow-not-read-response")
        open("Morning summary")
        reach("The version last turned on")
        reach(WorkflowFixtures.workflow("workflow-not-read-response").inUse!!.notRead!!)
        assertFalse(shown("What runs now"))
        reach(CANNOT_TELL_WHAT_IS_NEW)
    }

    @Test
    fun notesThatWereLeftOutAreCountedUnderTheSteps() {
        computer.holds("a", "workflow-many-notes-response")
        open("Morning summary")
        reach(WorkflowFixtures.workflow("workflow-many-notes-response").steps.items.last().text)
        reach("Notes: 4 more on your computer")
    }

    @Test
    fun runsThatWereNotStoppedAreCountedAfterTheOnesThatAreNamed() {
        computer.onPress = {
            WorkflowFixtures.edit(
                WorkflowsComputer.done(it, "Everything else has stopped."), "more_not_stopped" to JsonPrimitive(3),
                "not_stopped" to JsonArray(listOf(JsonObject(mapOf("run" to JsonPrimitive("run-1"), "why" to JsonPrimitive("It is sending a message."))))),
            )
        }
        computer.change("workflows") { list -> WorkflowFixtures.edit(list, "overall" to WorkflowFixtures.edit(list["overall"]!!.jsonObject, "stopped" to JsonNull)) }
        host.show()
        reach("Stop everything").performClick()
        appears("Stop everything?")
        compose.onNode(hasText("Stop everything") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
        comesIntoView("Not stopped: It is sending a message.")
        comesIntoView("Not stopped: 3 more on your computer")
    }

    /** What a yes would do cannot be shown here. Whoever wants to say no still can. */
    @Test
    fun aQuestionWhoseActionCannotBeShownCanOnlyBeSaidNoTo() {
        val question = WorkflowFixtures.question().question
        computer.describesWhatCannotBeRead(question)
        host.show(over = null, notice = NoticeLink("workflow-question:$question", null, question))
        appears(CANNOT_SHOW_ABOUT)
        enabled("No")
        button("Yes").assertIsNotEnabled().assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, ON_THE_COMPUTER_ONLY.removeSuffix(".")))
        press("No")
        appears("Your answer was sent")
        assertEquals(kind("no"), request()["answer"])
    }

    @Test
    fun aStepWhoseActionCannotBeShownCanOnlyBeLeft() {
        computer.describesWhatCannotBeRead(questionAt(5))
        host.show(over = null, notice = NoticeLink("workflow-question:${questionAt(5)}", null, questionAt(5)))
        appears(CANNOT_SHOW_ABOUT)
        enabled("Leave it")
        button("Try again from here").assertIsNotEnabled()
    }

    @Test
    fun aScreenReaderSaysHowEveryStepStandsAndHowATryEnded() {
        computer.put("workflow_run", WorkflowFixtures.answer("workflow-run-states-response"), "run-7c21")
        open("File my invoices")
        reach("Watch").performClick()
        appears("A run")
        for (step in WorkflowFixtures.run("workflow-run-states-response").steps.items) {
            reach(step.text)
            val words = listOfNotNull(step.text, step.words, step.why)
            compose.waitUntil("one stop says $words: ${stops().map { it.says() }}", 15_000) { stops().any { stop -> words.all { it in stop.says() } } }
        }
    }

    @Test
    fun whatWasTypedAndOpenedOutlivesTheAppBeingPutAway() {
        var on by mutableStateOf(true)
        var kept by mutableStateOf<Map<String, List<Any?>>>(emptyMap())
        lateinit var registry: SaveableStateRegistry
        host.show { content ->
            if (on) {
                val outer = LocalSaveableStateRegistry.current
                val restored = remember { SaveableStateRegistry(kept) { outer?.canBeSaved(it) ?: true }.also { registry = it } }
                CompositionLocalProvider(LocalSaveableStateRegistry provides restored, content = content)
            }
        }
        openQuestion(1)
        compose.onNodeWithContentDescription("Invoice number. Text").performScrollTo().performTextInput("INV-204")
        compose.runOnIdle { kept = registry.performSave(); on = false }
        compose.waitForIdle()
        compose.runOnIdle { on = true }
        appears("INV-204")
        assertTrue(shown("A question for you"))
        pressBack()
        appears("Questions for you")
    }

    @Test
    fun aTabletKeepsTheListBesideTheWorkflowAndAPhoneDoesNot() {
        var wide by mutableStateOf(840)
        host.show { AsWideAs(wide, content = it) }
        appears(CHOOSE_A_WORKFLOW)
        compose.onAllNodesWithText("Water the plants")[0].performClick()
        appears("Try it")
        assertEquals("in the list and on its page", 2, compose.onAllNodesWithText("Water the plants").fetchSemanticsNodes().size)
        assertEquals("the list says it, and not the page as well", 1, compose.onAllNodesWithText("Workflows are stopped").fetchSemanticsNodes().size)
        compose.onAllNodesWithText("Morning summary")[0].performClick()
        compose.waitUntil(15_000) { compose.onAllNodesWithText("Morning summary").fetchSemanticsNodes().size == 2 }
        // Folding the phone keeps the open workflow, and Back then leads to the list.
        compose.runOnIdle { wide = 320 }
        compose.waitUntil(15_000) { !shown("Water the plants") }
        appears("Morning summary")
        pressBack()
        reach("Water the plants")
    }

    @Test
    fun aTabletWithNothingToChooseFromDoesNotAskForAChoice() {
        computer.change("workflows") {
            WorkflowFixtures.edit(it, "workflows" to JsonArray(emptyList()), "overall" to WorkflowFixtures.edit(it["overall"]!!.jsonObject, "stopped" to JsonNull))
        }
        host.show { AsWideAs(840, content = it) }
        appears(NO_WORKFLOWS)
        assertFalse("there is nothing to choose", shown(CHOOSE_A_WORKFLOW))
    }

    @Test
    fun aPlanIsBuiltWithoutTheAssumptionThatWasTakenOut() {
        host.showChat("plan-waiting")
        host.show(over = null)
        appears("Here is the plan")
        compose.onNodeWithContentDescription("Take out assumption 1").performScrollTo().performClick()
        appears("Taken out")
        compose.onNodeWithText("Build it").performScrollTo().performClick()
        pressed(1)
        assertEquals("approve_plan", request().textField("act"))
        assertEquals(WorkflowsHost.CHAT, request().textField("chat"))
        assertEquals(listOf("taken_out"), (request()["assumptions"] as JsonArray).map { it.jsonObject.textField("as") })
        host.showChat("plan-built")
        appears("Open the workflow")
        compose.onNodeWithText("Open the workflow").performScrollTo().performClick()
        appears("Try it")
        assertTrue("nothing was written in the chat", host.desktop.delivered.isEmpty())
    }

    @Test
    fun aPlanThatStoppedOnItsWayIsCarriedOnByOneMessage() {
        host.showChat("plan-approved")
        host.show(over = null)
        appears("Carry on")
        enabled("Carry on")
        host.startsAnswering()
        leaves("Carry on")
        // With another page open there the phone still shows this chat, and nobody can say whether it is answered.
        val chat = host.desktop.elements.toList()
        host.change { host.desktop.elements.clear(); host.desktop.element("heading", "Projects", "Heading", 40.0) }
        host.looks(3)
        assertFalse(shown("Carry on"))
        host.change { host.desktop.elements.clear(); host.desktop.elements += chat.filter { it.target != "stop" } }
        appears("Carry on")
        enabled("Carry on")
        compose.onNodeWithText("Carry on").performScrollTo().performClick()
        compose.waitUntil(15_000) { host.desktop.delivered.isNotEmpty() }
        assertEquals(listOf("Build it" to WorkflowsHost.CHAT), host.desktop.delivered.map { it.text to it.target })
        assertTrue("approving again is not what it does", computer.presses.isEmpty())
    }

    /** On the computer it would open a page there. The phone has its own. */
    @Test
    fun workflowsAloneInTheChatOpensThePhonesOwnList() {
        host.show(over = null)
        compose.waitUntil(15_000) { host.store.state.value.skills != null }
        compose.onNode(hasSetTextAction()).performTextInput("/workflows")
        compose.waitUntil(15_000) { compose.onAllNodes(hasContentDescription("Send") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Send").performClick()
        appears("File my invoices")
        assertTrue("nothing was sent", host.desktop.delivered.isEmpty() && computer.presses.isEmpty())
        pressBack()
        compose.waitUntil(15_000) { compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
        assertFalse("the message box is empty again", compose.onAllNodes(hasSetTextAction() and hasText("/workflows")).fetchSemanticsNodes().isNotEmpty())
    }

    /** An ordinary message, to a computer that answers as this example does. */
    private fun says(example: String): SemanticsNodeInteraction {
        host.showChat("plan-waiting")
        host.answersWhatIsSent(example)
        host.show(over = null)
        compose.waitUntil(15_000) { host.store.state.value.skills != null }
        compose.onNode(hasSetTextAction()).performTextInput("Water the plants")
        compose.waitUntil(15_000) { compose.onAllNodes(hasContentDescription("Send") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Send").performClick()
        appears(WorkflowFixtures.words(example))
        compose.waitUntil(15_000) { !host.store.state.value.working }
        compose.waitForIdle()
        assertEquals("it is not sent again by itself", 1, host.desktop.delivered.size)
        return compose.onNode(hasSetTextAction())
    }

    /** It would be answered twice, so nothing asks for it to be sent again. */
    @Test
    fun aMessageThatWaitsForTheReplyIsSaidAndNotLeftToSendAgain() {
        says(WorkflowFixtures.WAITS_FOR_THE_REPLY).assert(!hasText("Water the plants", substring = true))
        assertFalse(shown("Try again"))
        // It is nowhere in the chat yet: these words stay, and a screen reader says them by itself.
        compose.mainClock.advanceTimeBy(10_000)
        compose.onNodeWithText(WorkflowFixtures.words(WorkflowFixtures.WAITS_FOR_THE_REPLY))
            .assertIsDisplayed().assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion))
    }

    @Test
    fun aMessageThatWaitsForAnAiIsSaidAndNotLeftToSendAgain() {
        says(WorkflowFixtures.WAITS_FOR_AN_AI).assert(!hasText("Water the plants", substring = true))
        assertFalse(shown("Try again"))
    }

    @Test
    fun aMessageThatWasNotSentIsSaidAndItsWordsAreKept() {
        says(WorkflowFixtures.NOT_SENT).assert(hasText("Water the plants", substring = true))
    }

    /** The words are the person's again, and nothing takes the place of what they are writing. */
    @Test
    fun aMessageThatIsNotSentAnyMoreGivesItsWordsBack() {
        says(WorkflowFixtures.WAITS_FOR_THE_REPLY)
        assertFalse(shown(WORDS_LEFT))
        host.stopsAnswering()
        appears(WORDS_LEFT)
        assertFalse("it does not wait any more", shown(WorkflowFixtures.words(WorkflowFixtures.WAITS_FOR_THE_REPLY)))
        compose.onNodeWithText(WORDS_LEFT).assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion))
        val box = compose.onNode(hasSetTextAction())
        box.performTextInput("And the roses")
        appears("Send or delete what is in the message box first.")
        button("Put them back in the message box").assertIsNotEnabled()
        box.assert(hasText("And the roses", substring = true))
        box.performTextClearance()
        enabled("Put them back in the message box")
        button("Put them back in the message box").performScrollTo().performClick()
        leaves(WORDS_LEFT)
        box.assert(hasText("Water the plants", substring = true))
        assertEquals("putting them back sends nothing", 1, host.desktop.delivered.size)
    }

    @Test
    fun wordsThatAreNotNeededAnyMoreAreLeft() {
        says(WorkflowFixtures.WAITS_FOR_THE_REPLY)
        host.stopsAnswering()
        appears(WORDS_LEFT)
        button("I do not need them").performScrollTo().performClick()
        leaves(WORDS_LEFT)
        compose.onNode(hasSetTextAction()).assert(!hasText("Water the plants", substring = true))
        assertEquals(1, host.desktop.delivered.size)
    }

    /** The name of a workflow is not among the skills. The computer runs it, and the phone shows its own pages. */
    @Test
    fun aWorkflowIsRunByItsNameInTheChat() {
        host.desktop.onSendChat = {
            // The window opens the workflow in place of the chat.
            host.change { host.desktop.elements.clear(); host.desktop.activeTab = "Workflows" }
            null
        }
        host.show(over = null)
        compose.waitUntil(15_000) { host.store.state.value.skills != null }
        compose.onNode(hasSetTextAction()).performTextInput("/file-my-invoices")
        appears("No skill matches “/file-my-invoices”. If one of your workflows has this name, press Send to run it.")
        compose.waitUntil(15_000) { compose.onAllNodes(hasContentDescription("Send") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Send").performClick()
        appears("See the question")
        assertEquals(listOf("/file-my-invoices"), host.desktop.delivered.map { it.text })
        assertTrue("it was one press there, and none here", computer.presses.isEmpty())
    }

    /** Nothing is said of a message that simply went out, and it leaves the message box. */
    @Test
    fun aTaskThatWentOutLeavesTheMessageBox() {
        host.keepsWhatIsSent()
        host.show(over = null)
        compose.waitUntil(15_000) { host.store.state.value.skills != null }
        compose.onNode(hasSetTextAction()).performTextInput("/workflows File each invoice")
        compose.waitUntil(15_000) { compose.onAllNodes(hasContentDescription("Send") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Send").performClick()
        compose.waitUntil(15_000) { host.desktop.delivered.isNotEmpty() && !host.store.state.value.working }
        compose.waitUntil(15_000) { compose.onAllNodes(hasSetTextAction() and hasText("File each invoice", substring = true)).fetchSemanticsNodes().isEmpty() }
        assertEquals(null, host.store.state.value.notice)
        assertEquals(1, host.desktop.delivered.size)
    }

    @Test
    fun aStopThatOnlyThePersonThereCanEndIsNotOfferedAgain() {
        val reason = "Sovra can no longer read this stop. Let workflows run again at the computer."
        computer.onPress = { WorkflowsComputer.refused(it, "stopped", reason) }
        host.show()
        reach("Let workflows run again").performClick()
        appears(reason)
        leaves("Let workflows run again")
        compose.onNodeWithContentDescription("Hide this").performClick()
        leaves(reason)
        assertFalse(shown("Let workflows run again"))
        reach("Let them run again in Sovra on your computer.")
        assertEquals(1, computer.presses.size)
    }

    /** It names its chat, so the computer refuses it when another one was opened there meanwhile. */
    @Test
    fun whatIsToChangeAboutAPlanIsMeantForItsChatAlone() {
        host.showChat("plan-waiting")
        host.show(over = null)
        appears("Change the plan")
        enabled("Change the plan")
        compose.onNodeWithText("Change the plan").performScrollTo().performClick()
        val box = compose.onNode(hasSetTextAction() and hasText(CHANGE_THE_PLAN, substring = true))
        box.performTextInput("Ask me every time")
        compose.onNodeWithContentDescription("Send").performClick()
        compose.waitUntil(15_000) { host.desktop.delivered.isNotEmpty() }
        val sent = host.desktop.delivered.single()
        assertEquals(WorkflowsHost.CHAT, sent.target)
        assertTrue(sent.text!!, sent.text!!.startsWith(CHANGE_THE_PLAN) && "Ask me every time" in sent.text!!)
        assertTrue(computer.presses.isEmpty())
    }

    /** Every text of the page on screen, from the top to the end, at twice the size on the narrowest phone. */
    private fun nothingIsCut(name: String) {
        val list = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollBy)).fetchSemanticsNodes()
            .filter { it.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange) != null }.maxByOrNull { it.size.height }
        var before = -1f
        while (true) {
            compose.waitForIdle()
            val width = compose.activity.window.decorView.width
            val page = pageHeights()
            for (node in compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true).fetchSemanticsNodes()) {
                if (!node.inView(page)) continue
                val layouts = mutableListOf<TextLayoutResult>()
                compose.runOnUiThread { node.config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts) }
                val said = node.config.getOrNull(SemanticsProperties.Text)?.joinToString() ?: continue
                for (layout in layouts) for (line in 0 until layout.lineCount) {
                    // Text measures in fractions of a pixel, while its box has whole ones.
                    val fits = !layout.isLineEllipsized(line) && layout.getLineRight(line) - layout.getLineLeft(line) <= layout.size.width + 1f && layout.getLineBottom(line) <= layout.size.height + 1f
                    assertTrue("$name: “$said” is cut", fits)
                }
                val right = node.positionInWindow.x + node.size.width
                assertTrue("$name: “$said” leaves the screen ($right of $width)", right <= width + 1)
            }
            smallTargets(name, page)
            val at = list?.config?.getOrNull(SemanticsProperties.VerticalScrollAxisRange) ?: return
            val now = at.value()
            if (now == before || now >= at.maxValue()) return
            before = now
            compose.runOnUiThread { list.config[SemanticsActions.ScrollBy].action?.invoke(0f, list.size.height * 0.8f) }
        }
    }

    /** A list makes its next row ready before it is measured. Such a row is judged once it is on the page. */
    private fun SemanticsNode.inView(page: ClosedFloatingPointRange<Float>) = layoutInfo.isPlaced && positionInWindow.y in page

    /** From the title of the page down to the tabs. The bars around it are the app's own. */
    private fun pageHeights(): ClosedFloatingPointRange<Float> {
        val top = compose.onNode(hasContentDescription("Back") and hasClickAction()).fetchSemanticsNode().positionInWindow.y
        val tabs = compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)).fetchSemanticsNodes().minOf { it.positionInWindow.y }
        return top..tabs - 1
    }

    /** What can be pressed is at least 48 dp high. */
    private fun smallTargets(name: String, page: ClosedFloatingPointRange<Float>) {
        fun SemanticsNode.name() = (config.getOrNull(SemanticsProperties.ContentDescription) ?: config.getOrNull(SemanticsProperties.Text))?.joinToString().orEmpty()
        for (node in compose.onAllNodes(hasClickAction()).fetchSemanticsNodes()) {
            if (!node.inView(page)) continue
            val dp = node.size.height / node.layoutInfo.density.density
            assertTrue("$name: “${node.name()}” is $dp dp high", dp >= 47.5f)
        }
    }

    @Test
    fun atTheLargestTextOnTheNarrowestPhoneNothingIsCut() {
        host.show { AsWideAs(320, 2f, it) }
        appears("See the question")
        nothingIsCut("the list")
        reach("File my invoices").performClick()
        appears("Workflow")
        nothingIsCut("a workflow")
        reach("See the question").performClick()
        appears("If you say yes")
        nothingIsCut("a question")
        pressBack()
        reach("Runs and tries").performClick()
        appears("Runs and tries")
        compose.waitUntil(15_000) { host.workflows.state.value.runs["b"]?.value != null }
        nothingIsCut("the runs")
        reach("Simulated").performClick()
        appears("A try")
        nothingIsCut("a try that worked")
    }

    /** The narrowest phone at the largest text: everything of this example is on the page, whole. */
    @Test
    fun atTheLargestTextNothingIsCutOfHowATryEnds() {
        for (example in WorkflowFixtures.ENDED_EARLY + "workflow-try-response") {
            val seen = WorkflowFixtures.run(example)
            computer.put("workflow_run", WorkflowFixtures.answer(example), "run-7c21")
            host.show { AsWideAs(320, 2f, it) }
            reach("File my invoices").performClick()
            appears("Workflow")
            reach("Watch").performClick()
            appears("A try")
            // The page keeps where it was, and the example before it was read to its end.
            reach(seen.words)
            nothingIsCut(example)
            pressBack()
            pressBack()
            appears("Workflows")
        }
    }

    /** What the last round of examples brought, each from its first line to its last. */
    @Test
    fun atTheLargestTextNothingIsCutOfASetTimeAndWhatCameOfIt() {
        computer.put("workflows", WorkflowFixtures.answer("workflows-set-time-response"))
        computer.holds("c", "workflow-set-time-response")
        computer.put("workflow_runs", WorkflowFixtures.answer("workflow-runs-set-time-response"))
        for ((row, run) in WorkflowFixtures.runs("workflow-runs-set-time-response").runs.items.zip(listOf("workflow-run-late-response", "workflow-run-said-done-response"))) {
            computer.put("workflow_run", WorkflowFixtures.answer(run), row.run)
        }
        host.show { AsWideAs(320, 2f, it) }
        reach("Water the plants")
        compose.onNode(hasScrollToNodeAction()).performScrollToIndex(0)
        nothingIsCut("the list with a set time")
        reach("Water the plants").performClick()
        appears("Workflow")
        nothingIsCut("a workflow with a set time")
        reach("Runs and tries").performClick()
        compose.waitUntil(15_000) { host.workflows.state.value.runs["c"]?.value != null }
        nothingIsCut("the runs of a set time")
        for (run in listOf("workflow-run-late-response", "workflow-run-said-done-response")) {
            val at = WorkflowFixtures.runs("workflow-runs-set-time-response").runs.items[if ("late" in run) 0 else 1]
            reach(at.started!!).performClick()
            appears("A run")
            reach(WorkflowFixtures.run(run).words)
            nothingIsCut(run)
            pressBack()
        }
    }

    @Test
    fun atTheLargestTextNothingIsCutWhereNobodyKnows() {
        val question = WorkflowFixtures.question("workflow-question-nobody-knows-response")
        computer.put("workflow_question", WorkflowFixtures.answer("workflow-question-nobody-knows-response"))
        host.show(over = null, notice = NoticeLink("workflow-question:${question.question}", null, question.question)) { AsWideAs(320, 2f, it) }
        appears(question.trouble!!)
        nothingIsCut("nobody knows")
    }

    @Test
    fun atTheLargestTextNothingIsCutOfEveryKindOfWorkflow() {
        for (example in listOf("workflow-on-response", "workflow-suggestion-response", "workflow-tried-early-response", "workflow-not-read-response", "workflow-many-notes-response")) {
            computer.holds("a", example)
            host.show { AsWideAs(320, 2f, it) }
            reach("Morning summary").performClick()
            appears("Workflow")
            reach("Runs and tries")
            compose.onNode(hasScrollToNodeAction()).performScrollToIndex(0)
            nothingIsCut(example)
            pressBack()
            appears("Workflows")
        }
    }
}
