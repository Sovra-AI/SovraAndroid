package ai.sovra.remote.ui

import ai.sovra.remote.data.Appearance
import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.data.SavedDesktop
import ai.sovra.remote.data.Storage
import ai.sovra.remote.protocol.CodeWindow
import ai.sovra.remote.protocol.CodeWindow.Page
import ai.sovra.remote.protocol.desktopAddress
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

private const val BOX = "Request for the coding helper"

/** When Code turns the page on the computer, and when it only says what the computer shows. */
class CodeWayBackTest {
    @get:Rule val compose = createComposeRule()

    private val base = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs = "code-way-back-${UUID.randomUUID()}"
    private var store: RemoteStore? = null

    @After
    fun forget() {
        compose.runOnUiThread { store?.stopLive() }
        base.getSharedPreferences(prefs, Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun open(window: CodeWindow, tab: Tab = Tab.Code): CodeWindow {
        window.fake.paired = true
        window.fake.onRead = { query ->
            if (query["kind"]?.jsonPrimitive?.content != "agents") null
            else Json.parseToJsonElement(
                """{"agents":[{"id":"session-7","title":"Opening hours","project":"Shop","project_folder":"/shop","helper":"Claude","state":"quiet","label":"Quiet","since_ms":1,"doing":"","asks":[]}],
                "total":1,"needs_you":0,"working":0,"projects":[{"folder":"/shop","name":"Shop","busy":false}],"helpers":[],"loading":false,"git_available":true}""",
            ).jsonObject
        }
        val storage = Storage(object : ContextWrapper(base) {
            override fun getSharedPreferences(ignored: String, mode: Int) = super.getSharedPreferences(prefs, mode)
        })
        assertTrue(storage.saveDesktop(SavedDesktop(desktopAddress, "Home desktop", 1)))
        val store = runBlocking(Dispatchers.Main) { RemoteStore(storage) { window.fake.transport() } }.also { this.store = it }
        compose.setContent { SovraTheme(Appearance.Light) { RemoteScreen(store, onSettings = {}, onUnpaired = {}, startTab = tab) } }
        return window
    }

    private fun shows(matcher: SemanticsMatcher) = compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()
    private fun wait(what: String, matcher: SemanticsMatcher) = compose.waitUntil(what, 20_000) { shows(matcher) }
    private fun tap(matcher: SemanticsMatcher) {
        wait("something to tap", matcher)
        compose.onAllNodes(matcher).onFirst().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }
    private fun tab(name: String) = tap(SemanticsMatcher("the tab $name") {
        it.config.getOrNull(SemanticsProperties.Role) == Role.Tab &&
            (it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() + it.config.getOrNull(SemanticsProperties.Text).orEmpty().map { text -> text.text }).any { said -> said.startsWith(name) }
    })

    /** The next look at the computer, and what comes of it. */
    private fun look() {
        val store = checkNotNull(store)
        compose.waitUntil("the phone to be done", 20_000) { !store.state.value.working }
        // Not blocking: what the page itself reads just now goes on only while the page does.
        val looked = AtomicBoolean()
        store.launch {
            store.refresh()
            looked.set(true)
        }
        compose.waitUntil("a look at the computer", 20_000) { looked.get() && !store.state.value.working }
        compose.waitForIdle()
    }

    @Test
    fun codeComesBackOnceForEachTimeThePersonGoesThere() {
        val window = open(CodeWindow(Page.Git, small = true), Tab.Chat)
        look()
        assertTrue("Nothing is pressed for a page that nobody opened: ${window.pressed}", window.pressed.isEmpty())
        tab("Code")
        wait("the conversation", hasText("The opening hours are on the page now."))
        assertEquals(listOf("projects", "new", "projects", "new"), window.pressed)

        // Somebody at the computer opens Git: that is said, and not taken away.
        window.fake.delivered.clear()
        window.show(Page.Git)
        look()
        wait("what the computer shows", hasText("Your computer is showing Git history."))
        look()
        assertTrue("${window.pressed}", window.pressed.isEmpty())
        tap(hasText("Show the conversation"))
        wait("the conversation again", hasText("The opening hours are on the page now."))
        assertEquals(listOf("projects", "new", "projects", "new"), window.pressed)

        // The person comes back to Code.
        window.show(Page.Sessions)
        look()
        tab("Chat")
        window.fake.delivered.clear()
        tab("Code")
        wait("the conversation once more", hasText("The opening hours are on the page now."))
        assertEquals(listOf("projects", "new", "projects", "new"), window.pressed)
    }

    @Test
    fun aProjectThatWasChosenIsNotTakenAwayAgain() {
        val window = open(CodeWindow(Page.Session))
        tap(hasContentDescription("Choose another project", substring = true))
        tap(SemanticsMatcher("Garden") { it.config.getOrNull(SemanticsActions.OnClick)?.label == "Open Garden" })
        wait("whose sessions show", hasText("Your computer is showing the sessions of Garden."))
        assertEquals(listOf("projects", "garden"), window.pressed)
        look()
        tab("Chat")
        tab("Code")
        look()
        wait("the same after a visit to Chat", hasText("Your computer is showing the sessions of Garden."))
        assertEquals(listOf("projects", "garden"), window.pressed)
        assertTrue(shows(hasText("See its sessions")))
        assertEquals(0, window.asked)
    }

    @Test
    fun aRequestThatWaitsIsNotDroppedByNewProject() {
        val window = open(CodeWindow(Page.Start, small = true, request = "A shop for bulbs"))
        tap(hasText("Choose one of your projects"))
        wait("the projects", hasText(REQUEST_WAITS_ON))
        window.fake.delivered.clear()
        tap(hasText("New project"))
        assertEquals("A shop for bulbs", window.request)
        assertTrue("${window.pressed}", "new" !in window.pressed)
        wait("the request", hasText("A shop for bulbs", substring = true))
    }

    @Test
    fun aFolderThatWasOpenedIsNotLeftForTheOldSession() {
        val window = open(CodeWindow(Page.Start))
        val folder = SemanticsMatcher("the box for the folder") { it.config.contains(SemanticsActions.SetText) }
        wait("the box for the folder", folder)
        compose.onAllNodes(folder).onFirst().performTextReplacement("~/Projects/pottery")
        tap(hasText("Open this folder"))
        wait("whose sessions show", hasText("Your computer is showing the sessions of pottery."))
        window.fake.delivered.clear()
        tab("Chat")
        tab("Code")
        look()
        wait("the same after a visit to Chat", hasText("Your computer is showing the sessions of pottery."))
        assertTrue("${window.pressed}", window.pressed.isEmpty())
    }

    @Test
    fun wordsThatWereNotSentAreThereAfterAVisitToChat() {
        val window = open(CodeWindow(Page.Session).apply {
            asks = "Edit index.html"
            draw()
        })
        tap(hasContentDescription("Tell it what to do instead") or hasText("Tell it what to do instead"))
        val answer = SemanticsMatcher("the box for the answer") { it.config.contains(SemanticsActions.SetText) && it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(BOX) != true }
        wait("the box", answer)
        compose.onAllNodes(answer).onFirst().performTextReplacement("Keep the old hours too")
        compose.onNodeWithContentDescription(BOX).performTextReplacement("And make the logo larger")
        tab("Chat")
        tab("Code")
        wait("the answer again", hasText("Keep the old hours too"))
        compose.onNodeWithContentDescription(BOX).assertTextContains("And make the logo larger")

        // Somebody answers it at the computer: the words go under the message, on a line of their own.
        window.asks = null
        window.draw()
        look()
        compose.waitUntil("the words under the message", 20_000) { shows(hasText("And make the logo larger\nKeep the old hours too")) }
        assertTrue(window.pressed.isEmpty())
    }

    @Test
    fun aPrivatePageIsLeftAtTheComputer() {
        val window = open(CodeWindow(Page.Session))
        wait("the conversation", hasText("The opening hours are on the page now."))
        window.private = true
        look()
        wait("who can leave it", hasText("Leave that page there", substring = true))
        tap(hasText("Look again"))
        look()
        assertTrue(window.pressed.isEmpty())
        // It is left there on the page Git, and that is what the phone says then.
        window.private = false
        window.show(Page.Git)
        look()
        wait("what the computer shows", hasText("Your computer is showing Git history."))
        assertTrue("${window.pressed}", window.pressed.isEmpty())
    }
}
