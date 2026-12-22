package ai.sovra.remote.ui

import ai.sovra.remote.MainActivity
import ai.sovra.remote.data.Phase
import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.data.SavedDesktop
import ai.sovra.remote.data.Storage
import ai.sovra.remote.protocol.FakeDesktop
import ai.sovra.remote.protocol.GitFixtures
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.util.concurrent.CopyOnWriteArrayList
import ai.sovra.remote.protocol.desktopAddress
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.setContent
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.assertIsSelected
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestName
import org.junit.runner.RunWith

/**
 * Sovra's window is closed on the computer and the person is starting an agent from the
 * phone. Leaving the app and coming back, and the window opening or closing meanwhile,
 * must leave them on the form they were filling in.
 */
@RunWith(AndroidJUnit4::class)
class WindowClosedAgentsTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @get:Rule val testName = TestName()
    private val sentBring = AtomicReference<kotlinx.serialization.json.JsonObject?>()

    private val prefs = "window-closed-" + UUID.randomUUID()
    private lateinit var context: Context
    private lateinit var store: RemoteStore

    private val gitReport = AtomicReference<JsonObject?>()
    private val desktop = FakeDesktop().apply {
        paired = true
        windowClosed = true
        element("w", "Workspace", "Group")
        onRead = { query ->
            when (query["kind"]?.jsonPrimitive?.content) {
                "agents" -> if (testName.methodName == "reviewsGitBeforeMergingAndPulling") {
                    GitFixtures.board(gitReport.get())
                } else if (testName.methodName == "switchesProjectsWithoutMovingAgents") {
                    Json.parseToJsonElement("""{"agents":[
                        {"id":"search","title":"Search box","state":"needs_you","label":"Needs you","since_ms":1,
                        "project":"shop","project_folder":"/code/shop","own_copy":true,"worktree":"/trees/search",
                        "feature":{"id":"find","goal":"Find a product"},"branch":"feature/search","files_changed":2},
                        {"id":"cover","title":"Cover page","state":"working","label":"Working","since_ms":1,
                        "project":"books","project_folder":"/code/books","branch":"main"}
                    ],"total":2,"needs_you":1,"working":1,"projects":[
                        {"folder":"/code/shop","name":"shop","busy":true},{"folder":"/code/books","name":"books","busy":true}
                    ],"helpers":[{"id":null,"name":"Sovra"}],"loading":false}""").jsonObject
                } else if (testName.methodName == "bringsTheFinishedCopyIntoTheProject") {
                    val pending = sentBring.get() == null
                    val note = if (pending) "null" else """{"ok":true,"text":"Brought in the search box"}"""
                    Json.parseToJsonElement("""{"agents":[{
                        "id":"search","title":"Search box","state":"finished","label":"Finished","since_ms":1,
                        "own_copy":true,"to_bring_in":$pending,"copy_note":$note
                    }],"total":1,"needs_you":0,"working":0,"projects":[],"helpers":[],"loading":false}""").jsonObject
                } else Json.parseToJsonElement("""{"agents":[{
                    "id":"search","title":"Search box","state":"working","label":"Working","since_ms":1,
                    "waiting":1,"held":1,"next":{"id":7,"held":true,"text":"From **agent 1**"}
                }],"total":1,"needs_you":0,"working":1,"projects":[{"folder":"/home/me/code","name":"code","busy":false}],"helpers":[{"id":null,"name":"Sovra"}],"loading":false}""").jsonObject
                "notifications" -> Json.parseToJsonElement("""{"notifications":[],"unread":0,"total":0,"update":null}""").jsonObject
                else -> null
            }
        }
        onAgent = { null }
    }

    @Before
    fun setUp() {
        context = object : ContextWrapper(compose.activity) {
            override fun getSharedPreferences(ignored: String, mode: Int) = super.getSharedPreferences(prefs, mode)
        }
        val storage = Storage(context)
        assertTrue(storage.saveDesktop(SavedDesktop(desktopAddress, "Studio", 1)))
        store = runBlocking(Dispatchers.Main) { RemoteStore(storage) { desktop.transport() } }
        compose.runOnUiThread {
            compose.activity.setContent { SovraTheme(ai.sovra.remote.data.Appearance.Light) { RemoteScreen(store, onSettings = {}, onUnpaired = {}, startOver = Over.Agents) } }
        }
    }

    @After
    fun tearDown() {
        compose.runOnUiThread { compose.activity.setContent {}; store.stopLive() }
        context.getSharedPreferences(prefs, Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun shown(text: String) = compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    private fun appears(text: String) = compose.waitUntil(15_000) { shown(text) }

    /** The app looked at the computer once more, and the screen has caught up. */
    private fun looksAgain(then: Phase) {
        val before = desktop.requests.size
        compose.waitUntil(15_000) { desktop.requests.drop(before).count { it == "control:inspect" } >= 2 && store.state.value.phase == then }
        compose.waitForIdle()
    }

    @Test
    fun reviewsGitBeforeMergingAndPulling() {
        val sent = CopyOnWriteArrayList<JsonObject>()
        desktop.onAgent = { request ->
            sent.add(request)
            val action = request.getValue("action").jsonPrimitive.content
            val id = request.getValue("request").jsonPrimitive.content
            val snapshot = when (action) {
                "merge" -> GitFixtures.report("done", id)
                "pull" -> JsonObject(GitFixtures.report("updating", id) + mapOf(
                    "phase" to JsonPrimitive("done"), "message" to JsonPrimitive("Updates downloaded.")
                ))
                else -> GitFixtures.report(action, id)
            }
            gitReport.set(snapshot)
            null
        }
        appears("All projects")
        if (InstrumentationRegistry.getArguments().getString("git-mcp") == "true") {
            val folder = File(context.filesDir, "history-mcp").apply { mkdirs() }
            File(folder, "ready").writeText("")
            compose.waitUntil(180_000) { File(folder, "finished").exists() }
        } else {
            fun tap(label: String) {
                appears(label)
                val button = compose.onNodeWithText(label)
                if (label !in listOf("Cancel", "Merge now", "Pull now")) button.performScrollTo()
                button.performClick()
            }
            tap("All projects")
            tap("garden")
            tap("Git")
            tap("Review changes")
            tap("Review 2 files")
            appears("alerts.md")
            tap("Merge changes")
            tap("Cancel")
            assertEquals(2, sent.size)
            tap("Merge changes")
            tap("Merge now")
            appears("Merged feature/alerts into main.")
            tap("See branches")
            tap("Pull updates")
            tap("Pull now")
        }
        appears("Updates downloaded.")
        assertEquals(listOf("list", "preview", "merge", "list", "pull"), sent.map { it["action"]?.jsonPrimitive?.content })
        assertEquals(5, sent.map { it["request"] }.distinct().size)
        assertTrue(sent.all { it["project"] == JsonPrimitive(GitFixtures.PROJECT) })
        assertTrue(listOf(sent[2], sent[4]).all { it["confirmed"] == JsonPrimitive(true) })
    }

    @Test
    fun switchesProjectsWithoutMovingAgents() {
        val sent = AtomicReference<kotlinx.serialization.json.JsonObject>()
        desktop.onAgent = { sent.set(it); null }
        appears("All projects")
        val mcp = InstrumentationRegistry.getArguments().getString("projects-mcp") == "true"
        val folder = File(context.filesDir, "history-mcp")
        if (mcp) {
            folder.mkdirs()
            File(folder, "ready").writeText("")
            compose.waitUntil(120_000) { File(folder, "finished").exists() }
        } else {
            compose.onNodeWithText("All projects").performClick()
            compose.onNodeWithText("shop").performClick()
            appears("Goal: Find a product")
            assertFalse(shown("Cover page"))
            compose.onNodeWithText("shop · Own copy · Branch feature/search · 2 files changed").performClick()
            appears("Worktree · /trees/search")
            compose.onNodeWithText("shop").performClick()
            compose.onNodeWithText("books").performClick()
            appears("Cover page")
            assertFalse(shown("Search box"))
            appears("1 needs you elsewhere · See all")
            compose.onNodeWithText("New session").performClick()
        }
        appears("What should it do?")
        compose.onNodeWithText("books · a session is running here").assertIsSelected()
        assertEquals(null, sent.get())
    }

    @Test
    fun bringsTheFinishedCopyIntoTheProject() {
        desktop.onAgent = { sentBring.set(it); null }
        val button = compose.onNodeWithContentDescription("Bring into project,", substring = true)
        compose.waitUntil(15_000) { store.state.value.phase == Phase.WindowClosed }
        compose.waitUntil(15_000) { runCatching { button.fetchSemanticsNode() }.isSuccess }
        val mcp = InstrumentationRegistry.getArguments().getString("bring-mcp") == "true"
        val folder = File(context.filesDir, "history-mcp")
        if (mcp) {
            folder.mkdirs()
            File(folder, "ready").writeText("")
        } else {
            button.performScrollTo().performClick()
            appears("Bring these changes into the project?")
            compose.onNodeWithText("Cancel").performClick()
            compose.waitForIdle()
            assertEquals(null, sentBring.get())
            button.performClick()
            compose.onNodeWithText("Bring in changes").performClick()
        }
        compose.waitUntil(60_000) { sentBring.get() != null }
        assertEquals(Json.parseToJsonElement("""{"act":"bring_in","agent":"search"}"""), sentBring.get())
        appears("Brought in the search box")
        button.assertDoesNotExist()
        if (mcp) compose.waitUntil(60_000) { File(folder, "finished").exists() }
    }

    @Test
    fun sendsTheHeldMessageToItsAgent() {
        val sent = AtomicReference<kotlinx.serialization.json.JsonObject>()
        desktop.onAgent = { sent.set(it); null }
        appears(HELD_FOR_YOU)
        compose.onNodeWithContentDescription("Send now,", substring = true).performScrollTo().performClick()
        compose.waitUntil(15_000) { sent.get() != null }
        assertEquals(Json.parseToJsonElement("""{"act":"send_waiting","agent":"search","message":7}"""), sent.get())
    }

    @Test
    fun theNewAgentFormStaysOpen() {
        compose.waitUntil(15_000) { store.state.value.phase == Phase.WindowClosed }
        appears("New session")
        compose.onNodeWithText("New session").performClick()
        appears("What should it do?")

        // Another app, or the screen locked, and back.
        val phases = mutableListOf<Phase>()
        val watch = store.launch { store.state.collect { phases += it.phase } }
        compose.runOnUiThread { store.stopLive(); store.startLive() }
        looksAgain(Phase.WindowClosed)
        assertTrue(shown("What should it do?"))
        assertEquals(listOf(Phase.WindowClosed), phases.distinct())
        watch.cancel()

        // The window is opened on the computer, then closed again.
        desktop.windowClosed = false
        looksAgain(Phase.Connected)
        assertTrue(shown("What should it do?"))
        assertFalse(shown("Sovra’s window is closed on your computer. Your sessions are still running."))
        desktop.windowClosed = true
        looksAgain(Phase.WindowClosed)
        assertTrue(shown("What should it do?"))
    }
}
