package ai.sovra.remote.ui

import ai.sovra.remote.MainActivity
import ai.sovra.remote.data.PressState
import ai.sovra.remote.notify.NoticeLink
import ai.sovra.remote.protocol.UPDATE_FOR_WORKFLOWS
import ai.sovra.remote.protocol.WorkflowFixtures
import ai.sovra.remote.protocol.WorkflowsComputer
import ai.sovra.remote.protocol.WorkflowsComputer.Companion.ASK_NOT_KNOWN
import ai.sovra.remote.protocol.WorkflowsComputer.Companion.NOT_READ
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
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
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
        for (reason in workflow.tryIt.reasons.map { it.text } + workflow.tryIt.toFix + workflow.turnOn.reasons.map { it.text } + workflow.run.reasons.map { it.text }) reach(reason)
        for (button in listOf("Try it", "Run", "Turn on")) {
            reach(button)
            compose.onNode(hasText(button) and hasClickAction()).assertIsNotEnabled()
        }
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
    fun whatLetsTheWorkflowGoOnWaitsForTheEndOfTheDescription() {
        // Picked before it was read: only sending it waits.
        openLong(questionAt(0))
        button("Paid").performSemanticsAction(SemanticsActions.OnClick)
        readToTheEnd(listOf("Send this answer"))
        button("Send this answer").performSemanticsAction(SemanticsActions.OnClick)
        appears("Your answer was sent")
        assertEquals("choice", request()["answer"]!!.jsonObject.textField("kind"))
    }

    @Test
    fun aDecisionThatGoesOnWaitsForTheEndOfTheDescription() {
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
        heard("Simulated", "It finished")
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
        reach(NOT_READ)
        reach(CANNOT_TELL_WHAT_IS_NEW)
        reach("Turn on").performClick()
        appears(ASK_NOT_KNOWN)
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

    @Test
    fun aTryIsHeadedSimulatedFromItsFirstStepToItsLast() {
        val run = WorkflowFixtures.runs().runs.items.first { it.simulated }.run
        computer.onPress = { WorkflowsComputer.done(it, run = run) }
        open("Morning summary")
        enabled("Try it")
        reach("Try it").performClick()
        appears("A try")
        compose.waitUntil(15_000) { host.workflows.state.value.run[run]?.value != null }
        val seen = WorkflowFixtures.run("workflow-try-response")
        for (step in seen.steps.items) {
            reach(step.text)
            compose.onNodeWithText(SIMULATED).assertIsDisplayed()
        }
        for (line in seen.tryResult!!.notChecked.items) reach(line.text)
        compose.onNodeWithText(SIMULATED).assertIsDisplayed()
        assertEquals("a try is watched, not started again", 1, computer.presses.size)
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
        appears("Choose a workflow to see its steps and what it did.")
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
        assertFalse("there is nothing to choose", shown("Choose a workflow to see its steps and what it did."))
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
        compose.onNodeWithText("Carry on").performScrollTo().performClick()
        compose.waitUntil(15_000) { host.desktop.delivered.isNotEmpty() }
        assertEquals(listOf("Build it"), host.desktop.delivered.mapNotNull { it.text })
        assertTrue("approving again is not what it does", computer.presses.isEmpty())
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
        // The try and a real run ended with the same words: the mark tells them apart.
        reach("Simulated").performClick()
        appears("A try")
        nothingIsCut("a try")
    }
}
