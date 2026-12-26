package ai.sovra.remote.ui

import ai.sovra.remote.MainActivity
import ai.sovra.remote.data.Appearance
import ai.sovra.remote.data.WorkflowPlace
import ai.sovra.remote.notify.NoticeLink
import ai.sovra.remote.protocol.WorkflowFixtures
import ai.sovra.remote.protocol.WorkflowsComputer
import android.graphics.Bitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Every workflow page and each of its states, saved as pictures of the whole screen from top to
 * end, so they can be looked at without a computer. The size and the text size are the
 * device's own: set them first (`scripts/pr-screen small`, `settings put system font_scale 2.0`).
 * Runs only when asked: `-e gallery workflows`, with `-e look dark` for the dark look and
 * `-e name small` to begin the file names with. `-e hold true` instead leaves the app open on the
 * test computer, for Development MCP to use, until `files/workflows-mcp/finished` is made.
 */
@RunWith(AndroidJUnit4::class)
class WorkflowsGalleryTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val arguments = InstrumentationRegistry.getArguments()
    private val look = if (arguments.getString("look") == "dark") Appearance.Dark else Appearance.Light
    private val prefix = listOfNotNull("workflows", arguments.getString("name"), look.name.lowercase()).joinToString("-")
    private lateinit var host: WorkflowsHost

    private fun shown(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    private fun appears(text: String) = compose.waitUntil("“$text” appears", 20_000) { shown(text) }

    private fun picture(name: String) {
        compose.waitForIdle()
        Thread.sleep(400) // until the last frame is on the screen
        val out = File(compose.activity.getExternalFilesDir(null), "gallery").apply { mkdirs() }
        val image = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        File(out, "$prefix-$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        image.recycle()
    }

    /** One picture for every screenful of the widest page, which on a tablet is the open one. */
    private fun pages(name: String, most: Int = 8) {
        for (at in 1..most) {
            picture("$name-$at")
            val list = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.ScrollBy)).fetchSemanticsNodes()
                .filter { it.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange) != null }.maxByOrNull { it.size.width.toLong() * it.size.height } ?: return
            val range = list.config[SemanticsProperties.VerticalScrollAxisRange]
            if (range.value() >= range.maxValue()) return
            compose.runOnUiThread { list.config[SemanticsActions.ScrollBy].action?.invoke(0f, list.size.height * 0.85f) }
        }
    }

    private fun with(setUp: (WorkflowsHost) -> Unit = {}, open: (WorkflowsHost) -> Unit = { it.show(look) }, then: () -> Unit) {
        host = WorkflowsHost(compose.activity, System.currentTimeMillis())
        try {
            setUp(host)
            open(host)
            then()
        } finally {
            host.close()
            compose.waitForIdle()
        }
    }

    private fun at(question: String): (WorkflowsHost) -> Unit = { it.show(look, over = null, notice = NoticeLink("workflow-question:$question", null, question)) }
    private fun reach(text: String) = compose.waitUntil("“$text” can be scrolled to", 20_000) {
        // On a tablet the list and the open page scroll apart.
        val panes = compose.onAllNodes(hasScrollToNodeAction())
        shown(text) || panes.fetchSemanticsNodes().indices.any { runCatching { panes[it].performScrollToNode(hasText(text)) }.isSuccess }
    }

    private fun tap(text: String) {
        reach(text)
        // The open page comes after the list, which can have a button of the same name.
        val node = compose.onAllNodes(hasText(text) and hasClickAction()).onLast()
        runCatching { node.performScrollTo() }
        node.performClick()
    }

    private fun workflow(name: String) {
        appears("See the question")
        tap(name)
        appears("Try it")
    }

    private fun assumeWanted() = assumeTrue(arguments.getString("gallery") in setOf("true", "workflows") && arguments.getString("hold") != "true")

    @Test
    fun capturesTheVersionThatRunsNow() {
        assumeWanted()
        with({ it.computer.asksBeforeTurningOn("c") }) { workflow("Water the plants"); pages("changed"); tap("Turn on"); appears("Turn on this workflow?"); pages("turn-on") }
        with({ it.computer.holds("a", "workflow-not-read-response") }) { workflow("Morning summary"); pages("not-read-off") }
        with({ it.computer.cannotReadTheVersionInUse("c") }) { workflow("Water the plants"); pages("not-read"); tap("Turn on"); appears("Turn on this workflow?"); pages("turn-on-not-read") }
    }

    @Test
    fun capturesEveryQuestion() {
        assumeWanted()
        with { appears("See the question"); tap("See the question"); appears("Questions for you"); Thread.sleep(500); pages("questions") }
        val questions = WorkflowFixtures.questions().questions.items
        for ((name, id) in listOf(
            "yes" to WorkflowFixtures.question().question, "choice" to questions[0].question, "form" to questions[1].question,
            "someone-else" to questions[3].question, "decision" to questions[5].question,
            "long" to WorkflowFixtures.question().question, "long-choice" to questions[0].question, "long-form" to questions[1].question, "long-decision" to questions[5].question,
        )) with({ if (name.startsWith("long")) { it.computer.describesAtLength(id, 9); if (name == "long-decision") it.computer.offersToCarryOn(id) } }, at(id)) { compose.waitUntil(20_000) { host.workflows.state.value.question[id]?.value != null }; compose.waitForIdle(); pages("question-$name") }
    }

    /** How a try can end, and what each end says on the page of its workflow. */
    @Test
    fun capturesHowATryEnds() {
        assumeWanted()
        for (name in listOf("did-not-work", "worked", "nobody-answered", "said-no", "stopped")) {
            val example = if (name == "did-not-work") "workflow-try-response" else "workflow-try-$name-response"
            val seen = WorkflowFixtures.run(example)
            // The try in the list of runs has another name, so each example is held under its own.
            with({ it.computer.put("workflow_run", WorkflowFixtures.answer(example)); it.computer.onPress = { press -> WorkflowsComputer.done(press, run = seen.run) } }) {
                workflow("Morning summary"); tap("Try it"); appears("A try"); Thread.sleep(500); pages("try-$name")
                if (name == "did-not-work") { tap(seen.steps.items.first { it.number == "3.2" }.text); appears("Step 3.2"); picture("try-step-half") }
            }
        }
        // A run with one step in each state there is, in place of the one that is going on.
        with({ it.computer.put("workflow_run", WorkflowFixtures.answer("workflow-run-states-response"), "run-7c21") }) {
            workflow("File my invoices"); tap("Watch"); appears("A run"); Thread.sleep(500); pages("states")
        }
        for (name in listOf("on", "suggestion", "tried-early", "many-notes")) with({ it.computer.holds("a", "workflow-$name-response") }) {
            workflow("Morning summary"); pages("is-$name", most = 5)
            if (name == "many-notes") { reach("Notes: 4 more on your computer"); picture("is-$name-end") }
        }
        val question = WorkflowFixtures.question().question
        with({ it.computer.describesWhatCannotBeRead(question) }, at(question)) { appears(CANNOT_SHOW_ABOUT); pages("question-not-shown") }
    }

    /** A set time, the runs and the missed starts that came of it, and a step whose end nobody saw. */
    @Test
    fun capturesASetTimeAndWhatNobodySaw() {
        assumeWanted()
        with({
            it.computer.put("workflows", WorkflowFixtures.answer("workflows-set-time-response"))
            it.computer.holds("c", "workflow-set-time-response")
            it.computer.put("workflow_runs", WorkflowFixtures.answer("workflow-runs-set-time-response"))
        }) {
            reach("Water the plants"); pages("set-time-list")
            tap("Water the plants"); appears("Workflow"); pages("set-time", most = 2)
            tap("Run now"); appears("Run this workflow now?"); picture("set-time-run"); tap("Not now")
            tap("Runs and tries"); appears("Runs and tries"); Thread.sleep(500); pages("set-time-runs")
        }
        for (name in listOf("late", "said-done")) with({ it.computer.put("workflow_run", WorkflowFixtures.answer("workflow-run-$name-response"), "run-7c21") }) {
            workflow("File my invoices"); tap("Watch"); appears("A run"); Thread.sleep(500); pages("run-$name")
        }
        val question = WorkflowFixtures.question("workflow-question-nobody-knows-response")
        with({ it.computer.put("workflow_question", WorkflowFixtures.answer("workflow-question-nobody-knows-response")) }, at(question.question)) {
            appears(question.trouble!!); pages("nobody-knows")
        }
        for (example in listOf(WorkflowFixtures.WAITS_FOR_THE_REPLY, WorkflowFixtures.WAITS_FOR_AN_AI, WorkflowFixtures.NOT_SENT)) {
            with({ it.showChat("plan-waiting"); it.answersWhatIsSent(example) }, { it.show(look, over = null) }) {
                compose.waitUntil(20_000) { host.store.state.value.skills != null }
                compose.onNode(hasSetTextAction()).performTextInput("Water the plants")
                compose.waitUntil(20_000) { compose.onAllNodes(hasContentDescription("Send") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
                compose.onNode(hasContentDescription("Send")).performClick()
                appears(WorkflowFixtures.words(example)); compose.waitForIdle(); picture(example)
            }
        }
    }

    /** Words that come back, a step nobody knows about with its number, and a try that is left to the computer. */
    @Test
    fun capturesWhatIsLeftToThePerson() {
        assumeWanted()
        with({ it.showChat("plan-waiting"); it.answersWhatIsSent(WorkflowFixtures.WAITS_FOR_THE_REPLY) }, { it.show(look, over = null) }) {
            compose.waitUntil(20_000) { host.store.state.value.skills != null }
            compose.onNode(hasSetTextAction()).performTextInput("Water the plants")
            compose.waitUntil(20_000) { compose.onAllNodes(hasContentDescription("Send") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
            compose.onNode(hasContentDescription("Send")).performClick()
            appears(WorkflowFixtures.words(WorkflowFixtures.WAITS_FOR_THE_REPLY))
            host.stopsAnswering()
            appears(WORDS_LEFT); pages("words-left")
            compose.onNode(hasSetTextAction()).performTextInput("And the roses")
            appears("Send or delete what is in the message box first."); pages("words-left-full-box")
        }
        with({ it.computer.put("workflow_question", WorkflowFixtures.answer("workflow-question-nobody-knows-response")) }) {
            workflow("File my invoices"); tap("Watch"); appears("A run"); tap("See the question"); appears(CANNOT_TELL_WHETHER); pages("nobody-knows-step", most = 2)
        }
        val why = "Sovra's helper chose a folder this reads: \"/home/sam/Invoices\". Try it on your computer first."
        with({ it.computer.onPress = { press -> it.computer.cannotBeTried("c", why); WorkflowsComputer.refused(press, "confirm", why) } }) {
            workflow("Water the plants"); tap("Try it"); appears(why); pages("try-on-the-computer", most = 3)
        }
        with({ it.computer.holds("a", "workflow-many-notes-response") }) { workflow("Morning summary"); reach(HELD_BACK_TOO); compose.onAllNodes(hasText(HELD_BACK_TOO)).onFirst().performScrollTo(); picture("held-back-too") }
        with({ it.computer.put("workflows", WorkflowFixtures.answer("workflows-set-time-response")); it.computer.holds("c", "workflow-set-time-response") }) {
            workflow("Water the plants"); host.desktop.dropReplyFor = "run"; tap("Run now"); appears("Run this workflow now?")
            compose.onAllNodes(hasText("Run now") and hasClickAction()).onLast().performClick(); appears(NOT_HEARD); picture("not-heard-run-now")
        }
    }

    @Test
    fun capturesEveryWorkflowPage() {
        assumeWanted()

        with { appears("See the question"); pages("list") }
        with({ it.computer.put("workflows", WorkflowFixtures.answer("workflows-starting-response")) }) { compose.waitForIdle(); Thread.sleep(1500); pages("list-starting") }
        with({
            it.computer.change("workflows") { list ->
                WorkflowFixtures.edit(list, "workflows" to JsonArray(emptyList()), "overall" to WorkflowFixtures.edit(list["overall"]!!.jsonObject, "running" to JsonPrimitive(0), "questions" to JsonPrimitive(0), "stopped" to JsonNull))
            }
        }) { appears(NO_WORKFLOWS); picture("list-empty") }
        with({ it.desktop.features = null }) { compose.waitForIdle(); Thread.sleep(1500); picture("older-computer") }

        with { workflow("Tell me about the washing"); pages("unfinished"); tap(WorkflowFixtures.workflow().steps.items.first { it.number == "2.3" }.text); appears("Step 2.3"); picture("step-half") }
        with { workflow("File my invoices"); picture("on"); host.desktop.dropReplyFor = "run"; tap("Run"); appears(NOT_HEARD); picture("not-heard") }
        with({ it.computer.onPress = { press -> WorkflowsComputer.refused(press, "limit", "The workflow had reached its limit on runs for that day.") } }) {
            workflow("File my invoices"); tap("Run"); appears("The workflow had reached its limit on runs for that day."); picture("refused")
        }
        with { workflow("File my invoices"); tap("Runs and tries"); appears("Did not start".takeIf { shown(it) } ?: "Runs and tries"); Thread.sleep(500); pages("runs") }
        with { workflow("File my invoices"); tap("Watch"); appears("A run"); Thread.sleep(500); pages("run") }
        with { workflow("File my invoices"); compose.runOnIdle { }; tap("Turn off"); appears("Turn off this workflow?"); picture("turn-off") }

        for (plan in listOf("waiting", "approved", "built", "before")) with({ it.showChat("plan-$plan") }, { it.show(look, over = null) }) { appears("Here is the plan"); picture("plan-$plan") }
        with({ it.showChat("plan-waiting") }, { it.show(look, over = null) }) {
            appears("Here is the plan")
            compose.onNode(hasContentDescription("Change assumption 1")).performScrollTo().performClick()
            compose.onNodeWithText("Build it").performScrollTo()
            picture("plan-changing")
        }
        with({ it.desktop.windowClosed = true }, { it.show(look, over = null) }) { appears("See your workflows"); picture("window-closed") }
    }

    /** A try that is started ends by a no, as the example has it. Everything else is only done. */
    private fun answersATry(press: JsonObject): JsonObject {
        val tries = press["request"]!!.jsonObject["act"] == JsonPrimitive("try")
        return WorkflowsComputer.done(press, run = WorkflowFixtures.run("workflow-try-said-no-response").run.takeIf { tries })
    }

    /** The external Development MCP driver works the phone; only its paired computer is made up. */
    @Test
    fun waitsForDevelopmentMcp() {
        assumeTrue(arguments.getString("gallery") == "workflows" && arguments.getString("hold") == "true")
        val folder = File(compose.activity.filesDir, "workflows-mcp").apply { deleteRecursively(); mkdirs() }
        with({ it.showChat("plan-waiting"); it.computer.onPress = ::answersATry }, { it.show(look, over = null, tab = Tab.More) }) {
            appears("Everything in Sovra") // Workflows itself can be below what is in view at large text.
            File(folder, "ready").writeText("")
            compose.waitUntil("the driver is finished", 900_000) { File(folder, "finished").exists() }
            File(compose.activity.getExternalFilesDir(null), "workflows-mcp.txt").writeText(host.computer.presses.joinToString("\n") + "\n" + host.desktop.delivered.joinToString("\n"))
        }
        folder.deleteRecursively()
    }
}
