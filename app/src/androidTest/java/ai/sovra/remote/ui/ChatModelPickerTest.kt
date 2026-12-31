package ai.sovra.remote.ui

import ai.sovra.remote.MainActivity
import ai.sovra.remote.data.Appearance
import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.data.SavedDesktop
import ai.sovra.remote.data.Storage
import ai.sovra.remote.protocol.Bounds
import ai.sovra.remote.protocol.CHAT_MODELS
import ai.sovra.remote.protocol.FakeDesktop
import ai.sovra.remote.protocol.Outcome
import ai.sovra.remote.protocol.desktopAddress
import android.content.ContextWrapper
import java.util.UUID
import androidx.activity.compose.setContent
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Real Chat tab with a paired computer that has more models than fit on either screen. */
@RunWith(AndroidJUnit4::class)
class ChatModelPickerTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun searchAndSwitchPreservesDraft() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val mcp = InstrumentationRegistry.getArguments().getString("picker-mcp") == "true"
        val prefs = "chat-picker-${UUID.randomUUID()}"
        val storage = Storage(object : ContextWrapper(instrumentation.targetContext) {
            override fun getSharedPreferences(ignored: String, mode: Int) = super.getSharedPreferences(prefs, mode)
        })
        assertTrue(storage.saveDesktop(SavedDesktop(desktopAddress, "Test computer", 1)))
        val desktop = FakeDesktop().apply { paired = true; chatSession = "garden" }
        var current = "Writer 0"
        fun chat() {
            desktop.elements.clear()
            desktop.element("chip", "$current. Change the chat model", "Button", 630.0)
            desktop.element("composer", "Message Sovra", "MultilineTextInput", 700.0)
        }
        fun picker(filter: String = "") {
            desktop.elements.clear()
            desktop.element("current", "Current model: $current", "Status")
            desktop.element("cancel", "Cancel change", "Button", 25.0)
            desktop.element("search", "Search chat models", "TextInput", 60.0)
            val frame = desktop.element("view", "Chat model choices", "ScrollView", 100.0)
            desktop.replace(frame, frame.copy(bounds = Bounds(0.0, 100.0, 400.0, 100.0)))
            val group = desktop.element("group", CHAT_MODELS, "RadioGroup", 100.0)
            desktop.replace(group, group.copy(bounds = Bounds(0.0, 100.0, 400.0, 1400.0)))
            val matches = (0..64).filter { "Writer $it".contains(filter, ignoreCase = true) }
            if (matches.isEmpty()) desktop.element("none", "No matching models. Try another name.", "Note", 110.0)
            matches.take(30).forEachIndexed { row, n ->
                desktop.element("writer$n", "Writer $n", "Button", 110.0 + 44 * row, row < 2)
            }
        }
        chat()
        desktop.onDeliver = { input ->
            when {
                input.target == "chip" -> picker()
                input.target == "cancel" -> chat()
                input.key == "backspace" -> picker()
                input.action == "type" -> picker(input.text.orEmpty())
                input.target == "writer64" -> { current = "Writer 64"; chat() }
            }
        }
        val store = runBlocking(Dispatchers.Main) { RemoteStore(storage) { desktop.transport() } }
        val activity = compose.activity
        try {
            compose.runOnUiThread {
                activity.setContent {
                    SovraTheme(Appearance.Light) { RemoteScreen(store, onSettings = {}, onUnpaired = {}) }
                }
            }
            val draft = compose.onNodeWithContentDescription("Message to Sovra")
            if (!mcp) {
                compose.waitUntil(15_000) { store.state.value.snapshot != null }
                draft.performTextInput("Garden draft")
                // Two taps from the chat, on a window of any width: the bird, then the model in use.
                compose.onNodeWithContentDescription("Opens notifications, sessions and settings", substring = true).performClick()
                // While the phone waits for something else it asked for, the row waits as well and says why.
                val asked = CompletableDeferred<Unit>()
                val other = store.launch { store.perform { asked.await(); Outcome.Ok(Unit) } }
                try {
                    compose.waitUntil(15_000) { store.state.value.working }
                    compose.onNodeWithText("AI model").assertIsNotEnabled()
                    compose.onNodeWithText("Wait a moment. Sovra is working").assertExists()
                    compose.onNodeWithText("Working…", substring = true).assertExists()
                } finally {
                    asked.complete(Unit)
                }
                compose.waitUntil(15_000) { other.isCompleted }
                compose.onNodeWithText("AI model").assertIsEnabled().performClick()
                compose.waitUntil(15_000) { store.state.value.snapshot?.elements?.any { it.target == "search" } == true }
                val field = compose.onNodeWithContentDescription("Search by model or provider")
                field.performTextInput("writer 64")
                // Hold a request open so Clear cannot silently discard only the phone's filter.
                val release = CompletableDeferred<Unit>()
                val request = store.launch { store.perform { release.await(); Outcome.Ok(Unit) } }
                try {
                    compose.waitUntil(15_000) { store.state.value.working }
                    field.assertIsNotEnabled()
                    compose.onNodeWithContentDescription("Clear search").assertIsNotEnabled()
                } finally {
                    release.complete(Unit)
                }
                compose.waitUntil(15_000) { request.isCompleted }
                field.assertIsEnabled()
                compose.onNodeWithContentDescription("Clear search").assertIsEnabled()
                compose.onNodeWithContentDescription("Search chat models").performClick()
                compose.waitUntil(15_000) { store.state.value.snapshot?.elements?.any { it.target == "writer64" } == true }
                compose.onNodeWithText("Writer 64").performClick()
            }
            compose.waitUntil(if (mcp) 180_000 else 15_000) {
                store.state.value.snapshot?.elements?.any { it.label == "Writer 64. Change the chat model" } == true
            }
            draft.assertTextEquals("Garden draft")
            assertTrue(desktop.delivered.none { it.key == "enter" || it.target == "composer" })
        } finally {
            compose.runOnUiThread { activity.setContent {}; store.stopLive() }
            instrumentation.targetContext.deleteSharedPreferences(prefs)
        }
    }
}
