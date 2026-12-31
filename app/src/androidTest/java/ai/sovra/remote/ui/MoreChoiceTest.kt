package ai.sovra.remote.ui

import ai.sovra.remote.protocol.FakeDesktop
import ai.sovra.remote.protocol.InspectResult
import ai.sovra.remote.protocol.PICKER_SEARCH_LABEL
import ai.sovra.remote.protocol.parseInspect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

private const val PICKER = "Chat AI thinking: AI decides"
private const val NO_SUCH = "Your computer has no choice with that name. Check the spelling, or choose it on your computer."

private fun row(name: String) = hasText(name, substring = true) and SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick)

/** The box for the name of a choice, with exactly these words in it. Its hint is what it is called by. */
private fun holds(words: String) = SemanticsMatcher("holds “$words”") {
    SemanticsActions.SetText in it.config && it.config.getOrNull(SemanticsProperties.EditableText)?.text == words
}

/**
 * Choosing by name in **More**, from a list that is open on the computer and names no choices to the phone.
 * As on the computer, Enter takes the first name with the typed words in it, and does nothing without one.
 */
class MoreChoiceTest {
    @get:Rule val compose = createComposeRule()

    private val names = listOf("AI decides", "No thinking", "Think a little", "Think", "Think hard", "Think deeply")
    private val many = listOf("Gemini Flash", "Gemini Pro", "Gemma")
    /** Whether the computer names the choices to the phone. */
    private var named = false
    private var typed = ""
    private var all = false
    private var chosen: String? = null
    private val desktop = FakeDesktop().apply {
        onRead = { null }
        turnTo(observed("my-ais"))
        onDeliver = { input ->
            val open = elements.firstOrNull { it.label == PICKER_SEARCH_LABEL }
            when {
                input.action == "click" && open == null && elements.firstOrNull { it.target == input.target }?.label == PICKER -> turnTo(listOpen())
                input.text != null -> { typed += input.text; if (named) turnTo(listOpen()) }
                input.key == "secondary-a" -> all = true
                input.key == "backspace" && all -> { typed = ""; all = false; if (named) turnTo(listOpen()) }
                input.key == "enter" && open != null -> (names + many).firstOrNull { it.contains(typed, ignoreCase = true) }?.let { chosen = it; turnTo(observed("my-ais")) }
            }
        }
    }
    private val app = CodeHost(compose, desktop)

    private fun observed(name: String): InspectResult {
        val text = checkNotNull(FakeDesktop::class.java.getResource("/fixtures/my-ais/$name.json")) { "$name.json is missing" }.readText()
        return checkNotNull(parseInspect(Json.parseToJsonElement(text)))
    }

    /** With the choices that still match, when it names them. */
    private fun listOpen() = observed("my-ais-picker-open").let { view ->
        val one = view.elements.first { it.role == "ListBoxOption" }
        val shown = if (named) (names + many).filter { it.contains(typed, ignoreCase = true) } else emptyList()
        view.copy(elements = view.elements.filter { it.role != "ListBoxOption" } + shown.map { one.copy(target = "choice:$it", label = it) })
    }

    /** Models in More, with the list for how long the AI thinks open on the computer. */
    private fun open(ready: String) {
        app.showApp(Tab.More)
        app.reach(row("Models"))
        app.tap(row("Models"))
        app.reach(row("Chat AI thinking"))
        app.tap(row("Chat AI thinking"))
        app.look()
        app.wait(hasText(ready, substring = true))
        desktop.delivered.clear()
    }

    @After
    fun forget() = app.close()

    @Test
    fun aNameThatIsNotThereStaysInTheBoxToBePutRight() {
        open("Type the choice you want")
        app.write(hasSetTextAction(), "Think harder")
        app.tap(button("Choose"))
        app.look()
        app.wait(hasText(NO_SUCH))
        app.wait(holds("Think harder"))
        assertNull(chosen)
        assertTrue("the list is still open there", desktop.elements.any { it.label == PICKER_SEARCH_LABEL })

        app.write(hasSetTextAction(), "Think hard")
        app.tap(button("Choose"))
        app.look()
        app.waitGone(hasText("Type the choice you want", substring = true))
        assertEquals("Think hard", chosen)
        app.waitGone(hasText(NO_SUCH))
    }

    @Test
    fun theSearchKeyPressedTwiceTypesOnce() {
        open("Type the choice you want")
        app.write(hasSetTextAction(), "Think hard")
        // The second one comes while the first is still on its way.
        desktop.replyDelayMs = { 200 }
        app.search(hasSetTextAction())
        app.search(hasSetTextAction())
        desktop.replyDelayMs = { 0 }
        app.idle()
        app.look()
        assertEquals("Think hard", chosen)
        assertEquals(1, desktop.delivered.count { it.key == "enter" })
        assertEquals(listOf("Think hard"), desktop.delivered.mapNotNull { it.text })
    }

    /** A slip narrows a long list to nothing. The next name must not choose something that nobody has seen. */
    @Test
    fun aListThatIsNarrowedToNothingIsStillOnlyLookedThrough() {
        named = true
        open("Too many to show at once?")
        val box = says("Find a choice") and hasSetTextAction()
        app.write(box, "Gemni")
        app.search(box)
        app.look()
        app.wait(hasText("No choice matches that. Try another part of the name."))
        app.wait(box)
        assertFalse(app.shows(button("Choose")))

        app.write(box, "Gemini")
        app.search(box)
        app.look()
        app.wait(row("Gemini Flash"))
        assertTrue(app.shows(row("Gemini Pro")))
        assertFalse(app.shows(row("Gemma")))
        app.wait(box)
        assertNull(chosen)
        assertEquals(0, desktop.delivered.count { it.key == "enter" })
    }
}
