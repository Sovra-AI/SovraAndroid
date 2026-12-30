package ai.sovra.remote.ui

import ai.sovra.remote.data.Appearance
import ai.sovra.remote.data.Phase
import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.data.SavedDesktop
import ai.sovra.remote.data.Starter
import ai.sovra.remote.data.Storage
import ai.sovra.remote.data.hintsFor
import ai.sovra.remote.protocol.FakeDesktop
import ai.sovra.remote.protocol.desktopAddress
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.UUID

/** A new chat and the bird on it: hints that only fill the message box, and the way to everything else. */
class EmptyChatTest {
    @get:Rule val compose = createComposeRule()

    private val base = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs = "empty-chat-${UUID.randomUUID()}"
    private val desktop = FakeDesktop().apply {
        paired = true
        chatSession = "new"
        element("composer", "Message Sovra", "MultilineTextInput")
    }
    private lateinit var store: RemoteStore
    private var width by mutableStateOf(360)
    private val opened = mutableListOf<String>()

    @Before
    fun pair() {
        val storage = Storage(object : ContextWrapper(base) {
            override fun getSharedPreferences(ignored: String, mode: Int) = super.getSharedPreferences(prefs, mode)
        })
        assertTrue(storage.saveDesktop(SavedDesktop(desktopAddress, "Home desktop", 1)))
        store = runBlocking(Dispatchers.Main) { RemoteStore(storage) { desktop.transport() } }
    }

    @After
    fun forget() {
        compose.runOnUiThread { store.stopLive() }
        base.getSharedPreferences(prefs, Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun open(text: Float = 1f) {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = text)) {
                SovraTheme(Appearance.Light) {
                    Box(Modifier.requiredWidth(width.dp).fillMaxHeight()) {
                        RemoteScreen(store, onSettings = { opened += "settings" }, onUnpaired = {}, onAdd = { opened += "add" })
                    }
                }
            }
        }
        compose.waitUntil(15_000) { shown("Something else") }
    }

    private fun shown(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()

    private fun hints() = hintsFor(checkNotNull(store.state.value.snapshot).photoInput, skillsOn = null)

    @Test
    fun aHintAndAStarterFillTheMessageBoxAndSendNothing() {
        open()
        val box = compose.onNode(hasSetTextAction())
        compose.onNodeWithText(hints().first().says).assertExists()
        compose.onNodeWithText("Something else").performClick()
        compose.onNodeWithText(hints()[1].says).assertExists()
        compose.onNodeWithText("Try it").performClick()
        box.assertTextEquals(hints()[1].draft)
        // Nothing was typed yet: another beginning may take its place.
        compose.onNodeWithText(Starter.Week.label).performScrollTo().performClick()
        box.assertTextEquals(Starter.Week.draft)
        assertTrue(desktop.delivered.isEmpty())
    }

    @Test
    fun whatIsTypedIsNotReplacedWithoutAsking() {
        open()
        val box = compose.onNode(hasSetTextAction())
        box.performTextInput("Water the plants")
        compose.onNodeWithText("Try it").performClick()
        compose.onNodeWithText("Replace your draft?").assertIsDisplayed()
        compose.onNodeWithText("Keep my draft").performClick()
        box.assertTextEquals("Water the plants")
        assertTrue(desktop.delivered.isEmpty())
    }

    /** A short blip moves nothing. After it no hint is shown that cannot be followed, and the same one comes back. */
    @Test
    fun aLostConnectionTakesTheHintAwayAndGivesItBack() {
        open()
        compose.onNodeWithText("Something else").performClick()
        val hint = hints()[1]
        compose.onNodeWithText(hint.says).assertExists()
        desktop.unreachable = true
        desktop.closeConnections()
        compose.waitUntil(15_000) { store.state.value.phase != Phase.Connected }
        compose.onNodeWithText(hint.says).assertExists()
        compose.onNodeWithText("Try it").assertIsNotEnabled()
        compose.waitUntil(15_000) { !shown(hint.says) }
        assertFalse(shown("Try it") || shown("Something else"))
        for (starter in Starter.entries) compose.onNodeWithText(starter.label).assertIsNotEnabled()
        desktop.unreachable = false
        compose.runOnUiThread { store.retryNow() }
        compose.waitUntil(15_000) { shown(hint.says) }
        compose.onNodeWithText("Try it").assertIsEnabled()
        assertTrue(desktop.delivered.isEmpty())
    }

    @Test
    fun settingsAndAnotherComputerAreTwoTapsAwayAtEveryWidth() {
        open()
        for (each in listOf(320, 800, 1200)) {
            compose.runOnUiThread { width = each }
            for ((row, went) in listOf("Settings" to "settings", "Add a computer" to "add")) {
                opened.clear()
                compose.onNodeWithContentDescription("Home desktop, connected", substring = true).assertHeightIsAtLeast(Layout.control).performClick()
                compose.waitUntil(15_000) { shown(row) }
                compose.onNodeWithText(row).assertHeightIsAtLeast(Layout.control).performClick()
                compose.waitUntil(15_000) { !shown("Add a computer") }
                assertEquals(listOf(went), opened)
            }
            compose.onNodeWithContentDescription("New chat").assertHeightIsAtLeast(Layout.control)
        }
    }

    /** Line by line: `hasVisualOverflow` compares with the width that was offered, not with the one the words took. */
    private fun assertReadsToItsEnd(words: String, layout: TextLayoutResult) = repeat(layout.lineCount) {
        assertFalse("$words is shortened", layout.isLineEllipsized(it))
        assertTrue("$words is cut at the side", layout.getLineRight(it) - layout.getLineLeft(it) <= layout.size.width + 1f)
        assertTrue("$words is cut below", layout.getLineBottom(it) <= layout.size.height + 1f)
    }

    @Test
    fun nothingIsCutAtTheLargestTextOnTheNarrowestPhone() {
        width = 320
        open(text = 2f)
        for (words in listOf(hints().first().says, "Try it", "Something else") + Starter.entries.map { it.label }) {
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(words, useUnmergedTree = true).performScrollTo()
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            assertReadsToItsEnd(words, layouts.single())
        }
        compose.onNode(hasSetTextAction()).assertIsDisplayed()
    }

    /** What needs the person is said to its end over a conversation too, and both buttons stay within reach. */
    @Test
    fun whatNeedsThePersonIsReadToItsEndAtTheLargestText() {
        val words = "Garden website needs your OK"
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 2f)) {
                SovraTheme(Appearance.Light) { Box(Modifier.requiredWidth(296.dp)) { TopPill(words, "Answer", {}, onHide = {}) } }
            }
        }
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(words).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertReadsToItsEnd(words, layouts.single())
        for (button in listOf("Answer, $words", "Hide this")) {
            compose.onNodeWithContentDescription(button).assertIsDisplayed().assertHeightIsAtLeast(Layout.control)
        }
    }
}
