package ai.sovra.remote.ui

import ai.sovra.remote.protocol.CodeWindow
import ai.sovra.remote.protocol.FORK_LABEL
import ai.sovra.remote.protocol.InspectResult
import ai.sovra.remote.protocol.SessionPage
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performFirstLinkClick
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CompletableDeferred
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

private const val BOX = "Request for the coding helper"

/**
 * What stands in the conversation of Code: every kind of line in its words and in each of its states,
 * and what a tap on it has the computer press.
 */
class CodeConversationTest {
    @get:Rule val compose = createComposeRule()

    private lateinit var code: CodeHost

    @After
    fun forget() = code.close()

    private fun open(page: InspectResult, agent: String? = null) = CodeHost(compose, page).also {
        code = it
        it.show(agent = agent)
    }

    /** The bird says how the computer is reached and leads to all that is not about this page, whatever Code shows. */
    @Test
    fun theBirdIsOnEveryPageOfCode() {
        val window = CodeWindow(CodeWindow.Page.Session)
        code = CodeHost(compose, window)
        code.showApp()
        fun bird(says: String = "connected") {
            val bird = button("Home desktop, $says. Opens notifications, sessions and settings")
            // It says so with the next look, or with the next try to connect.
            code.wait(bird)
            code.reach(bird)
            code.tap(bird)
            code.wait(hasText("Notifications"))
            code.tap(button("Close sheet"))
            code.waitGone(hasText("Notifications"))
        }
        code.wait(says(BOX))
        bird()
        code.part("Files")
        bird()
        code.leavePart()
        window.show(CodeWindow.Page.Start)
        code.look()
        code.wait(hasText("What do you want to build?"))
        bird()
        window.show(CodeWindow.Page.Git)
        code.look()
        code.wait(hasText("Your computer is showing Git history."))
        bird()
        // Also while the computer does not answer: then it is the way to see why.
        window.fake.unreachable = true
        window.fake.closeConnections()
        code.look()
        bird("can’t reach your computer. Sovra keeps trying")
    }

    @Test
    fun theProjectAndItsSessionStandOnTop() {
        open(SessionPage("Bakery", "Opening hours").asked("Add our opening hours").box().view())
        val pill = button("Project Bakery, session Opening hours. Choose another project")
        code.wait(pill)
        code.turnTo(PHONE)
        assertTrue("Both names are to be read", code.shows(pill and hasText("Bakery") and hasText("Opening hours")))
        // With large words on a small phone only the project has the room. A screen reader still says both.
        code.turnTo(SMALL)
        assertTrue(code.shows(pill and hasText("Bakery")))
        assertFalse(code.shows(pill and hasText("Opening hours")))
    }

    /** That one has no name over its conversation. The list of sessions knows it. */
    @Test
    fun anOlderComputersSessionIsNamedFromTheListOfSessions() {
        val line = "Session 2 · Fix login · Claude"
        open(SessionPage("Bakery", session = null).asked("Add our opening hours").box().view(), agent = line)
        code.turnTo(PHONE)
        code.wait(button("Project Bakery, $line. Choose another project") and hasText(line))
    }

    @Test
    fun anEmptyConversationSaysWhatToDoWithIt() {
        open(SessionPage("Bakery").box().view())
        val asks = hasText("What should the helper do?") and isHeading()
        val explains = hasText("Say what to build or change in Bakery. The helper works on your computer and shows each step here.")
        code.wait(asks)
        for (look in listOf(PHONE, SMALL)) {
            code.turnTo(look)
            code.reach(asks)
            code.reach(explains)
        }
        code.turnsTo(SessionPage("Bakery").asked("Add our opening hours").box().view())
        code.look()
        code.wait(says("You: Add our opening hours"))
        assertFalse(code.shows(asks) || code.shows(explains))
    }

    @Test
    fun aRequestIsSentAndThenAsked() {
        open(SessionPage().asked("Add our opening hours").box().view())
        code.wait(says("You: Add our opening hours") and hasText("Add our opening hours"))
        code.write(says(BOX), "And the menu")
        // The computer has it, and its answer takes a while.
        val answered = CompletableDeferred<Unit>()
        code.desktop.onDeliver = { if (it.action == "send_code") code.turnsTo(SessionPage().asked("Add our opening hours").asked("And the menu").box(works = true).view()) }
        code.desktop.replyDelayMs = {
            if (code.desktop.delivered.any { input -> input.action == "send_code" }) answered.await()
            0
        }
        code.tap(button("Send"))
        code.wait(says("Sending: And the menu") and hasText("And the menu"))
        assertFalse("It is not asked yet", code.shows(says("You: And the menu")))
        answered.complete(Unit)
        code.wait(says("You: And the menu"))
        code.waitGone(says("Sending: And the menu"))
        code.look()
        assertEquals("Once is enough", 1, code.count(says("You: And the menu")))
        assertEquals("And the menu", code.desktop.delivered.single { it.action == "send_code" }.text)
        assertFalse("The box is free again", code.shows(says(BOX) and hasText("And the menu")))
    }

    @Test
    fun aRequestThatWasNotSentIsBackInTheBox() {
        open(SessionPage().asked("Add our opening hours").box().view())
        code.write(says(BOX), "And the menu")
        code.desktop.atomicSendError = "busy"
        code.tap(button("Send"))
        code.wait(says(BOX) and hasText("And the menu"))
        assertFalse(code.shows(says("Sending: And the menu")) || code.shows(says("You: And the menu")))
    }

    @Test
    fun aNewSessionCanStartFromBeforeARequest() {
        val said = "Add our opening hours\nand the menu"
        open(SessionPage().asked(said, canUndo = true).replied("They are on the front page.").box().view())
        val more = button("More for “Add our opening hours”")
        for (look in listOf(PHONE, SMALL)) {
            code.turnTo(look)
            code.reach(more)
            code.tap(more)
            code.wait(button("Go back to before this request"))
            assertEquals(listOf("fork"), code.pressedBy(button(FORK_LABEL)))
            code.waitGone(button(FORK_LABEL))
        }
        // Going back is asked first, as the files are put back too.
        code.tap(more)
        assertTrue("Nothing yet", code.pressedBy(button("Go back to before this request"), waits = false).isEmpty())
        code.wait(hasText("The files and the conversation are put back as they were before “$said”."))
        assertEquals(listOf("rewind"), code.pressedBy(button("Go back")))
        // Neither can be done while the helper works on it.
        code.turnsTo(SessionPage().asked(said, canUndo = true).works("Thinking it through", "2s").box(works = true).view())
        code.look()
        code.wait(hasText("Thinking it through"))
        assertFalse(code.shows(more))
    }

    @Test
    fun aReplyIsReadAsItIsMeantAndItsCodeAndLinksWork() {
        val clipboard = Clipboard()
        val opened = mutableListOf<String>()
        code = CodeHost(
            compose,
            SessionPage().asked("Add our opening hours").replied("## Done\nThe **hours** are in, see [the page](https://example.org/hours).\n```js\nconst open = 7\n```").box().view(),
        )
        code.show { page ->
            CompositionLocalProvider(LocalClipboardManager provides clipboard, LocalUriHandler provides object : UriHandler {
                override fun openUri(uri: String) { opened += uri }
            }, content = page)
        }
        val sentence = hasText("The hours are in, see the page.")
        code.wait(hasText("Done", substring = true))
        assertTrue("The words, and not the signs round them", code.shows(sentence, inside = true))
        assertTrue("The whole of it is read as the helper's", code.shows(hasContentDescription("The helper: ", substring = true)))
        compose.onNode(sentence, useUnmergedTree = true).performFirstLinkClick()
        assertEquals(listOf("https://example.org/hours"), opened)
        assertTrue(code.shows(hasText("const open = 7"), inside = true))
        code.tap(button("Copy code"))
        assertEquals("const open = 7", clipboard.held)
        code.wait(button("Copied code"))
    }

    /** What can be read of a step: what was done, how it ended, and a word about it. */
    @Test
    fun aStepSaysWhatItDidAndHowItEnded() {
        open(
            SessionPage().asked("Add our opening hours")
                .step("Read hours.txt", "Done", hint = "12 lines").replied("I know the hours.")
                .step("Run: npm test", "Didn't work", open = false, hint = "exit 1")
                .step("Run: npm install frames", "Declined").under("You said no to this step.", "Note")
                .step("Run: rm -rf /", "Blocked").under("Not allowed: this could wipe the computer.", "Note")
                .step("Run in the background npm start", "Running in background")
                .box().view(),
        )
        val steps = listOf(
            says("Read hours.txt. Done, 12 lines") and hasText("Read hours.txt") and hasText("12 lines"),
            says("Run: npm test. Didn't work, exit 1") and hasText("Run: npm test") and hasText("exit 1"),
            says("Run: npm install frames. Declined") and hasText("Declined"),
            hasText("You said no to this step."),
            says("Run: rm -rf /. Blocked") and hasText("Blocked"),
            hasText("Not allowed: this could wipe the computer."),
            says("Run in the background npm start. Running in background") and hasText("Running npm start"),
        )
        for (look in listOf(PHONE, SMALL)) {
            code.turnTo(look)
            steps.forEach(code::reach)
        }
        assertFalse("There is nothing to open on it", code.shows(button("Read hours.txt. Done, 12 lines")))
    }

    @Test
    fun aStepOpensAndClosesOnTheComputer() {
        fun page(open: Boolean) = SessionPage().asked("Add our opening hours").step("Edit menu.html", "Done", target = "edit", open = open).run {
            if (open) under("Changes to menu.html\n  <h1>Menu</h1>\n− <p>Open daily</p>\n+ <p>Open 7 to 4</p>\n+ <p>Not on Monday</p>\nMore lines changed than are shown here.", "Figure") else this
        }.replied("The hours are in.").box().view()
        open(page(open = false))
        val step = says("Edit menu.html. Done")
        val line = hasText("+ <p>Open 7 to 4</p>")
        code.wait(step and hasText("Changed menu.html"))
        assertFalse(code.shows(line, inside = true))
        code.desktop.onDeliver = { code.turnsTo(page(open = true)) }
        assertEquals(listOf("edit"), code.pressedBy(step and does("Show what changed")))
        code.wait(step and does("Hide the details"))
        // The change itself: its file, how much, and every line with its sign.
        for (look in listOf(PHONE, SMALL)) {
            code.turnTo(look)
            for (words in listOf("menu.html", "+2", "−1", "− <p>Open daily</p>", "+ <p>Open 7 to 4</p>", "+ <p>Not on Monday</p>", "  <h1>Menu</h1>")) {
                assertTrue("$look: $words", code.shows(hasText(words), inside = true))
            }
            code.reach(hasText("More lines changed than are shown. The rest is on your computer."))
        }
        code.desktop.onDeliver = { code.turnsTo(page(open = false)) }
        assertEquals(listOf("edit"), code.pressedBy(does("Hide the details")))
        code.waitGone(hasText("+2"))
    }

    @Test
    fun whatACommandPrintsStandsUnderItAlsoWhileItRuns() {
        fun page(state: String, printed: String) = SessionPage().asked("Test it").step("Run: npm test", state, target = "test", open = true).under(printed, "Terminal").run {
            if (state == "Running") works("Now: Run: npm test", "4s").box(works = true) else box()
        }.view()
        open(page("Running", "PASS menu\nRUNS hours"))
        code.wait(says("Run: npm test. Running"))
        assertTrue(code.shows(hasText("PASS menu\nRUNS hours"), inside = true))
        code.turnsTo(page("Done", "PASS menu\nPASS hours\n2 passed"))
        code.look()
        code.wait(says("Run: npm test. Done") and hasText("Ran npm test"))
        assertTrue(code.shows(hasText("PASS menu\nPASS hours\n2 passed"), inside = true))
        code.turnTo(SMALL)
        code.reach(hasText("PASS menu\nPASS hours\n2 passed"))
    }

    @Test
    fun thePlanIsOneLineThatOpensHere() {
        open(
            SessionPage().asked("Add our opening hours")
                .plan("Read the page · Done", "Add the panels · Doing now", "Check the links · To do", "Ask for photos · Dropped")
                .box().view(),
        )
        val parts = listOf("Read the page. Done", "Add the panels. Doing now", "Check the links. To do", "Ask for photos. Dropped")
        for (look in listOf(PHONE, SMALL)) {
            code.turnTo(look)
            code.reach(hasText("Plan: 1 of 4 done") and isOpen(false))
            assertTrue(parts.none { code.shows(says(it)) })
            code.tap(does("Show the plan"))
            code.wait(hasText("Plan: 1 of 4 done") and isOpen(true))
            parts.forEach { code.reach(says(it) and hasText(it.substringBefore(". "))) }
            code.tap(does("Hide the plan"))
            code.wait(hasText("Plan: 1 of 4 done") and isOpen(false))
        }
        assertTrue("Only here: ${code.pressed}", code.pressed.isEmpty())
    }

    @Test
    fun whatItDoesNowIsSaidWithTheTimeAndMoreOnATap() {
        open(
            SessionPage().asked("Add our opening hours")
                .plan("Read the page · Done", "Make it fit phones · Doing now")
                .works("Now: Run: npm run build", "0:42", "24 modules transformed", "Built in 812ms")
                .box(works = true).view(),
        )
        code.turnTo(PHONE)
        code.wait(hasText("Running npm run build"))
        assertTrue("How long", code.shows(hasText("0:42")))
        assertTrue("Which part of the plan", code.shows(hasText("Step 2 of 2: Make it fit phones")))
        assertFalse(code.shows(hasText("Built in 812ms")))
        code.tap(does("Show what it is doing"))
        code.wait(hasText("24 modules transformed"))
        assertTrue(code.shows(hasText("Built in 812ms")))
        code.tap(does("Hide what it is doing"))
        code.waitGone(hasText("24 modules transformed"))
        assertTrue("Only here: ${code.pressed}", code.pressed.isEmpty())

        // In a low window one line is left, with nothing to open.
        code.turnTo(DpSize(360.dp, 380.dp) to 1f)
        code.reach(hasText("Running npm run build"))
        assertTrue(code.shows(hasText("0:42")))
        assertFalse(code.shows(does("Show what it is doing")) || code.shows(hasText("Step 2 of 2: Make it fit phones")))
        code.turnTo(SMALL)
        code.reach(hasText("Running npm run build"))
    }
}

/** What was copied, without the phone's own clipboard, which only an app in front may read. */
@Suppress("DEPRECATION")
private class Clipboard : androidx.compose.ui.platform.ClipboardManager {
    var held: String? = null
    override fun setText(annotatedString: AnnotatedString) { held = annotatedString.text }
    override fun getText() = held?.let(::AnnotatedString)
    override fun getClip(): ClipEntry? = null
    override fun setClip(clipEntry: ClipEntry?) = Unit
}
