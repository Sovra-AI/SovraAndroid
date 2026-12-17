package ai.sovra.remote.ui

import ai.sovra.remote.data.Appearance
import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.data.SavedDesktop
import ai.sovra.remote.data.Storage
import ai.sovra.remote.protocol.Bounds
import ai.sovra.remote.protocol.FakeDesktop
import ai.sovra.remote.protocol.desktopAddress
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The external MCP driver operates the phone; only its paired computer is fake. */
@RunWith(AndroidJUnit4::class)
class HistoryNavigationMcpTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun opensRememberedHistoryAndShowsFailures() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("history-mcp") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val folder = File(context.filesDir, "history-mcp").apply { mkdirs() }
        val storage = Storage(context)
        storage.saveDesktop(SavedDesktop(desktopAddress, "History test computer", 1))
        val desktop = FakeDesktop().apply { paired = true }
        fun showRows(reply: String = "The current conversation.") {
            desktop.elements.clear()
            desktop.element("search", "Search chats", "TextInput", 100.0)
            desktop.element("c1", "Open conversation Plan the launch", "Button", 300.0)
            val log = desktop.element("log", "Conversation", "Log", 80.0)
            desktop.replace(log, log.copy(bounds = Bounds(200.0, 80.0, 800.0, 600.0)))
            val answer = desktop.element("reply", reply, "Article", 400.0)
            desktop.replace(answer, answer.copy(bounds = Bounds(250.0, 400.0, 600.0, 60.0)))
            desktop.element("composer", "Message Sovra", "MultilineTextInput", 700.0)
        }
        runBlocking(Dispatchers.Main) {
            showRows()
            desktop.onDeliver = { input ->
                if (input.action == "type" && input.text == "/" && desktop.elements.none { it.target == "find" }) {
                    repeat(8) { desktop.element("match$it", "/match-$it. Find a matching item.", "Button") }
                    desktop.element("find", "/find-and-open. Read a connected file. <filename>", "Button")
                }
                if (input.target == "expand") showRows()
                if (input.target == "c1") showRows("A reply from the older chat.")
            }
        }
        val store = runBlocking(Dispatchers.Main) { RemoteStore(storage) { desktop.transport() } }
        fun signal(name: String) { File(folder, name).writeText("") }
        fun waitFor(name: String) { compose.waitUntil(90_000) { File(folder, name).exists() } }
        try {
            compose.runOnUiThread {
                val activity = compose.activity
                val root = activity.findViewById<ViewGroup>(android.R.id.content)
                // Development mode already added its badge. Keep it above the test content.
                val overlays = (0 until root.childCount).map(root::getChildAt)
                val view = ComposeView(activity).apply {
                    setContent {
                        SovraTheme(Appearance.Light) {
                            RemoteScreen(store, onSettings = {}, onUnpaired = {}, startTab = Tab.Chats)
                        }
                    }
                }
                activity.addContentView(view, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                overlays.forEach { it.bringToFront() }
            }
            compose.waitUntil(15_000) { store.state.value.snapshot != null }
            compose.onNodeWithText("Plan the launch").assertIsDisplayed()
            runBlocking(Dispatchers.Main) {
                desktop.elements.clear()
                desktop.element("expand", "Expand sidebar and chat history", "Button", 10.0)
                desktop.element("composer", "Message Sovra", "MultilineTextInput", 700.0)
                store.refresh()
            }
            signal("ready")
            waitFor("opened")
            compose.onNodeWithText("A reply from the older chat.").assertIsDisplayed()
            assertEquals(1, desktop.delivered.count { it.target == "expand" })
            runBlocking(Dispatchers.Main) { showRows("A reply from the older chat."); store.refresh() }
            signal("browse-ready")
            waitFor("list-ready")
            runBlocking(Dispatchers.Main) {
                desktop.elements.clear()
                desktop.element("composer", "Message Sovra", "MultilineTextInput", 700.0)
                desktop.onDeliver = null
                store.refresh()
            }
            signal("error-ready")
            waitFor("finished")
            compose.onNodeWithText("Plan the launch").assertIsDisplayed()
            compose.onNodeWithText("Could not open that chat from your computer’s current screen. Show its chat history and try again.").assertIsDisplayed()
        } finally {
            compose.runOnUiThread { store.stopLive() }
            folder.deleteRecursively()
        }
    }
}
