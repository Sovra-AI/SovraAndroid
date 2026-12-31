package ai.sovra.remote.ui

import ai.sovra.remote.protocol.ADVANCED_HINT
import ai.sovra.remote.protocol.ARCHIVE_KEEPS
import ai.sovra.remote.protocol.ARCHIVE_SESSION
import ai.sovra.remote.protocol.CHECKPOINT_INPUT
import ai.sovra.remote.protocol.CodeFixtures
import ai.sovra.remote.protocol.EARLIER_OUTPUT_STATUS
import ai.sovra.remote.protocol.InspectResult
import ai.sovra.remote.protocol.MORE_ADVANCED
import ai.sovra.remote.protocol.MORE_SAVING
import ai.sovra.remote.protocol.SAVE_CHECKPOINT
import ai.sovra.remote.protocol.SAVE_CHECKPOINT_SUBMIT
import ai.sovra.remote.protocol.SERVICES_GROUP
import ai.sovra.remote.protocol.START_THIS_TRY
import ai.sovra.remote.protocol.SessionPage
import ai.sovra.remote.protocol.TRY_NAME_INPUT
import ai.sovra.remote.protocol.TRY_SEPARATELY
import ai.sovra.remote.protocol.placed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.isSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** The parts of a project beside its conversation: the result, an open file, the terminal and More. What each says, and what a tap has the computer press. */
class CodePartsTest {
    @get:Rule val compose = createComposeRule()

    private lateinit var code: CodeHost

    @After
    fun forget() = code.close()

    private fun open(page: InspectResult, pane: CodePane) = CodeHost(compose, page).also {
        code = it
        it.show(pane = pane)
    }

    private fun page() = SessionPage("Bakery").asked("Add our opening hours").box()

    @Test
    fun theResultStandsBesideTheConversation() {
        code = CodeHost(compose, page().view())
        code.desktop.onRead = { query ->
            when (query["kind"]?.jsonPrimitive?.content) {
                "outputs" -> Json.parseToJsonElement(
                    """{"outputs":[{"id":"hours","title":"Opening hours","kind":"document","file_name":"hours.md","updated_at_ms":12},{"id":"menu","title":"The menu","kind":"document","file_name":"menu.md","updated_at_ms":11}]}""",
                ).jsonObject
                "output" -> buildJsonObject {
                    put("id", query["id"]?.jsonPrimitive?.content); put("updated_at_ms", 12); put("offset", 0); put("next", JsonNull); put("text", "We are open from 7 to 4.")
                }
                else -> null
            }
        }
        code.show(DpSize(1000.dp, 700.dp) to 1f)
        code.wait(hasText("Result") and isHeading())
        for (words in listOf("Opening hours", "We are open from 7 to 4.")) code.wait(hasText(words))
        assertTrue("The conversation is still there", code.shows(says("You: Add our opening hours")))
        code.tap(button(MORE_RESULTS))
        for (title in listOf("Opening hours", "The menu")) code.wait(button(title))
        code.tap(button("Close"))
        code.waitGone(button("The menu"))
        code.tap(button("Open Opening hours"))
        code.wait(hasContentDescription("Close", substring = true) and !hasText("Result"))
        // On a phone there is no such place, and the conversation has the button.
        code.turnTo(PHONE)
        assertFalse(code.shows(hasText("Result") and isHeading()))
    }

    @Test
    fun aFileShowsWholeOrAsWhatChanged() {
        open(CodeFixtures.observed(CodeFixtures.VIEWER_CHANGE), CodePane.File)
        code.wait(button("Show the whole file"))
        for (look in listOf(PHONE, SMALL)) {
            code.turnTo(look)
            for (words in listOf("src/app.js", "− const title = 'Hello';", "+ const title = 'Garden club';")) assertTrue("$look: $words", code.shows(hasText(words), inside = true))
        }
        assertEquals(1, code.pressedBy(button("Show the whole file")).size)
        code.turnsTo(CodeFixtures.observed(CodeFixtures.VIEWER_FILE))
        code.look()
        code.wait(button("Show what changed"))
        assertTrue(code.shows(hasText("const title = 'Garden club';\nexport function greet() {", substring = true), inside = true))
        assertFalse(code.shows(button("Show the whole file")) || code.shows(hasText("− const title = 'Hello';"), inside = true))
        assertEquals(1, code.pressedBy(button("Show what changed")).size)
    }

    @Test
    fun openFilesHaveTabsAndLeadBackToTheFiles() {
        open(page().viewer(listOf("hours.txt", "menu.txt"), "hours.txt\nOpen from 7 to 4", "Code").view(), CodePane.File)
        for (look in listOf(PHONE, SMALL)) {
            code.turnTo(look)
            code.reach(does("Show hours.txt") and isSelected())
            code.reach(does("Show menu.txt") and !isSelected())
            assertEquals(listOf("menu.txt"), code.pressedBy(does("Show menu.txt")))
        }
        assertTrue("Nothing for the open one", code.pressedBy(does("Show hours.txt"), waits = false).isEmpty())
        code.tap(does("Back to the files"))
        code.waitGone(does("Show menu.txt"))
        code.wait(does(BACK_TO_TALK))
    }

    @Test
    fun aPageIsReadAsItIsMeantOrAsItsText() {
        open(page().viewer(listOf("notes.md"), "notes.md\n# Our hours\nOpen from **7** to 4", "Code", "Source").view(), CodePane.File)
        code.wait(hasText("Our hours", substring = true))
        assertTrue("Without its signs", code.shows(hasText("Open from 7 to 4"), inside = true))
        assertEquals(listOf("Source"), code.pressedBy(button("Show as source")))

        code.turnsTo(page().viewer(listOf("page.html"), "page.html\n<h1>Our hours</h1>", "Code").view())
        code.look()
        code.wait(button("Open website"))
        assertTrue(code.shows(hasText("<h1>Our hours</h1>"), inside = true))

        code.turnsTo(page().viewer(listOf("logo.svg"), "logo.svg, a drawing", "Image", "Source").view())
        code.look()
        code.wait(hasText("logo.svg, a drawing. Pictures show on your computer; choose “Show as source” to read the text behind it."))
    }

    @Test
    fun theStartOfALongFileSaysThatThereIsMore() {
        val note = hasText("This is the start of a long file. The rest is on your computer.")
        open(page().viewer(listOf("page.html"), "page.html\n<h1>Our hours</h1>", "Code").view(), CodePane.File)
        code.wait(button("Open website"))
        assertFalse(code.shows(note))
        code.turnsTo(page().viewer(listOf("page.html"), "page.html\n<h1>Our hours</h1>…", "Code").view())
        code.look()
        for (look in listOf(PHONE, SMALL)) {
            code.turnTo(look)
            code.reach(note)
        }
        assertFalse("Half a page is no website", code.shows(button("Open website")))
    }

    @Test
    fun aTerminalIsReadHereAndTypedInThere() {
        open(page().terminal("$ npm test\n3 passed").view(), CodePane.Terminal)
        for (look in listOf(PHONE, SMALL)) {
            code.turnTo(look)
            code.reach(hasText("You can read here. Type commands on your computer."))
            code.reach(hasText("Terminal 1") and isSelected())
            assertTrue(code.shows(hasText("$ npm test\n3 passed"), inside = true))
            assertEquals(listOf("terminal-2"), code.pressedBy(does("Show terminal 2")))
            assertEquals(listOf("terminal-new"), code.pressedBy(button("Open another terminal")))
        }
        assertFalse("It is not to be typed in here", code.shows(hasSetTextAction()))
        assertFalse(code.shows(button("Back to newest")))
        code.turnsTo(page().terminal("$ npm install", earlier = true).view())
        code.look()
        for (look in listOf(PHONE, SMALL)) {
            code.turnTo(look)
            code.reach(hasText(EARLIER_OUTPUT_STATUS))
            assertEquals(listOf("newest"), code.pressedBy(button("Back to newest")))
        }
        code.turnsTo(page().terminal(null).view())
        code.look()
        code.wait(hasText("No terminal output yet."))
        code.turnsTo(page().view())
        code.look()
        code.wait(hasText("Terminal isn’t open on your computer"))
    }

    @Test
    fun moreHasTheGoalAndItsButtons() {
        open(
            page().group("Goal", "Goal active: Open our page. Show goal details" to "Button", "Goal active: Open our page" to "Status", "Pause goal" to "Button", "Clear goal" to "Button").view(),
            CodePane.More,
        )
        code.wait(hasText("Goal") and isHeading())
        for (look in listOf(PHONE, SMALL)) {
            code.turnTo(look)
            code.reach(hasText("Goal active: Open our page"))
            for (name in listOf("Pause goal", "Clear goal")) assertEquals(listOf(name), code.pressedBy(button(name)))
            assertEquals(listOf("Goal active: Open our page. Show goal details"), code.pressedBy(button("Show goal details")))
        }
    }

    @Test
    fun moreSaysWhatIsSavedAndSavesIt() {
        val changed = "2 files changed since the last save"
        open(page().more(MORE_SAVING to "Heading", "$changed. Show which" to "Button", SAVE_CHECKPOINT to "Button", TRY_SEPARATELY to "Button").view(), CodePane.More)
        code.wait(hasText(MORE_SAVING) and isHeading())
        for (look in listOf(PHONE, SMALL)) {
            code.turnTo(look)
            code.reach(hasText(changed))
            assertEquals(listOf("$changed. Show which"), code.pressedBy(does("Show which files")))
            for (name in listOf(SAVE_CHECKPOINT, TRY_SEPARATELY)) assertEquals(listOf(name), code.pressedBy(button(name)))
        }
    }

    /** The words are typed here. They take the place of what is in the computer's box, and only then its button is pressed. */
    @Test
    fun whatChangedAndANewBranchAreNamedHere() {
        open(
            page().more(
                MORE_SAVING to "Heading", CHECKPOINT_INPUT to "TextInput", SAVE_CHECKPOINT_SUBMIT to "Button", TRY_NAME_INPUT to "TextInput", START_THIS_TRY to "Button",
            ).view(),
            CodePane.More,
        )
        for ((box, words, button) in listOf(Triple(CHECKPOINT_INPUT, "The hours are in", SAVE_CHECKPOINT_SUBMIT), Triple(TRY_NAME_INPUT, "bigger menu", START_THIS_TRY))) {
            code.wait(button(button))
            assertTrue("Nothing to save yet", code.shows(button(button) and cannotBePressed))
            code.write(says(box), words)
            assertEquals(listOf(box, button), code.pressedBy(button(button), until = button))
            assertEquals(words, code.desktop.delivered.single { it.action == "type" }.text)
            code.wait(button(button) and cannotBePressed)
        }
    }

    @Test
    fun aServiceIsAddedFromMore() {
        open(page().group(SERVICES_GROUP, "Add GitHub to Connections" to "Button", "Add Stripe to Connections" to "Button").view(), CodePane.More)
        code.wait(hasText(SERVICES_GROUP))
        for (look in listOf(PHONE, SMALL)) {
            code.turnTo(look)
            for (name in listOf("GitHub", "Stripe")) code.reach(hasText(name))
            assertEquals(listOf("Add Stripe to Connections"), code.pressedBy(button("Add Stripe to Connections")))
        }
    }

    @Test
    fun advancedIsFoldedUntilItIsOpenedThere() {
        fun page(open: Boolean) = page().more("Rename" to "Button").add(placed("advanced", MORE_ADVANCED, "Button", 830.0, 300.0, 350.0, 20.0).copy(expanded = open)).run {
            if (open) add(placed("thinking", "Show thinking", "Button", 830.0, 330.0, 350.0, 20.0).copy(checked = false)) else this
        }.view()
        open(page(open = false), CodePane.More)
        for (look in listOf(PHONE, SMALL)) {
            code.turnTo(look)
            code.reach(hasText(MORE_ADVANCED) and isOpen(false))
            code.reach(hasText(ADVANCED_HINT))
            assertEquals(listOf("advanced"), code.pressedBy(does("Show advanced choices")))
        }
        code.turnsTo(page(open = true))
        code.look()
        code.wait(does("Hide advanced choices") and isOpen(true))
        assertFalse(code.shows(hasText(ADVANCED_HINT)))
        code.reach(does("Show thinking"))
        assertEquals(listOf("thinking"), code.pressedBy(does("Show thinking")))
        assertEquals(listOf("advanced"), code.pressedBy(does("Hide advanced choices")))
    }

    @Test
    fun aSessionIsArchivedFromMore() {
        open(page().more(ARCHIVE_SESSION to "Button").view(), CodePane.More)
        for (look in listOf(PHONE, SMALL)) {
            code.turnTo(look)
            code.reach(hasText(ARCHIVE_KEEPS))
            code.reach(button(ARCHIVE_SESSION))
            assertEquals(listOf(ARCHIVE_SESSION), code.pressedBy(button(ARCHIVE_SESSION)))
        }
    }
}
