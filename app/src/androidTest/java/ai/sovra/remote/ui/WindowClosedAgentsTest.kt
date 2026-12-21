package ai.sovra.remote.ui

import ai.sovra.remote.MainActivity
import ai.sovra.remote.data.Phase
import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.data.SavedDesktop
import ai.sovra.remote.data.Storage
import ai.sovra.remote.protocol.FakeDesktop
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
import androidx.test.ext.junit.runners.AndroidJUnit4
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
import org.junit.runner.RunWith

/**
 * Sovra's window is closed on the computer and the person is starting an agent from the
 * phone. Leaving the app and coming back, and the window opening or closing meanwhile,
 * must leave them on the form they were filling in.
 */
@RunWith(AndroidJUnit4::class)
class WindowClosedAgentsTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private val prefs = "window-closed-" + UUID.randomUUID()
    private lateinit var context: Context
    private lateinit var store: RemoteStore

    private val desktop = FakeDesktop().apply {
        paired = true
        windowClosed = true
        element("w", "Workspace", "Group")
        onRead = { query ->
            when (query["kind"]?.jsonPrimitive?.content) {
                "agents" -> Json.parseToJsonElement("""{"agents":[{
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
        appears("New agent")
        compose.onNodeWithText("New agent").performClick()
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
        assertFalse(shown("Sovra’s window is closed on your computer. Your agents are still running."))
        desktop.windowClosed = true
        looksAgain(Phase.WindowClosed)
        assertTrue(shown("What should it do?"))
    }
}
