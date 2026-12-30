package ai.sovra.remote.ui

import ai.sovra.remote.MainActivity
import ai.sovra.remote.data.Appearance
import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.data.SavedDesktop
import ai.sovra.remote.data.Storage
import ai.sovra.remote.protocol.FakeDesktop
import ai.sovra.remote.protocol.LibraryProject
import ai.sovra.remote.protocol.desktopAddress
import ai.sovra.remote.protocol.textField
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** One project's page: where Back leads, where a notice stands, and the question on leaving notes. */
@RunWith(AndroidJUnit4::class)
class ProjectPageLayoutTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private val name = "project-page-${UUID.randomUUID()}"
    private val desktop = FakeDesktop().apply { paired = true }
    private var store: RemoteStore? = null

    private fun store(): RemoteStore {
        val context = object : ContextWrapper(compose.activity) {
            override fun getSharedPreferences(ignored: String, mode: Int) = super.getSharedPreferences(name, mode)
        }
        val storage = Storage(context)
        assertTrue(storage.saveDesktop(SavedDesktop(desktopAddress, "Project test", 1)))
        return runBlocking(Dispatchers.Main) { RemoteStore(storage) { desktop.transport() } }.also { store = it }
    }

    @After fun tearDown() {
        compose.runOnUiThread { compose.activity.setContent {}; store?.stopLive() }
        compose.activity.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun show(text: Float = 1f, content: @Composable () -> Unit) {
        compose.runOnUiThread {
            compose.activity.setContent {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, text)) { SovraTheme(Appearance.Light, content) }
            }
        }
        compose.waitForIdle()
    }

    private fun pressBack() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    private fun appears(text: String) = compose.waitUntil(15_000) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }

    private val answers = listOf("Keep writing", "Keep for later", "Discard changes")

    private fun question(width: Dp, text: Float) {
        show(text) {
            Box(Modifier.width(width)) {
                Choices { answers.forEach { SButton(it, {}) } }
            }
        }
    }

    @Test fun theAnswersStandUnderOneAnotherWhereTheyDoNotFitInARow() {
        for (text in listOf(1f, 2f)) {
            question(256.dp, text)
            val all = answers.map { compose.onNodeWithText(it).assertIsDisplayed().assertHeightIsAtLeast(Layout.control).assertWidthIsEqualTo(256.dp).getUnclippedBoundsInRoot() }
            for ((above, below) in all.zipWithNext()) assertEquals(8f, (below.top - above.bottom).value, 0.6f)
        }
        question(600.dp, 1f)
        val row = answers.map { compose.onNodeWithText(it).assertIsDisplayed().getUnclippedBoundsInRoot() }
        for ((before, after) in row.zipWithNext()) {
            assertEquals(before.top, after.top)
            assertEquals(8f, (after.left - before.right).value, 0.6f)
        }
    }

    @Test fun aNoticeStandsUnderTheWayBackAndItsButtonCanBeReached() {
        // Nothing can be read: the page says so, with one button.
        val store = store()
        show(2f) {
            Box(Modifier.size(320.dp, 420.dp)) {
                ProjectWorkspace(
                    store, LibraryProject("kitchen", "Kitchen", 1), ProjectPageState("kitchen"), split = false, listWidth = 0.dp,
                    currentChatId = null, disabled = false, back = {}, backLabel = "Back to projects", allChats = null,
                    chat = {}, computer = {}, run = {}, stage = {}, toDraft = {},
                )
            }
        }
        appears("Try again")
        val back = compose.onNodeWithContentDescription("Back to projects").assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue(back.bottom <= compose.onAllNodes(hasText("Try again")).onFirst().getUnclippedBoundsInRoot().top)
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Try again"))
        compose.onAllNodes(hasText("Try again")).onFirst().assertIsDisplayed()
    }

    @Test fun backLeadsToThePageAChatWasOpenedFromAndToTheChatAPageWasOpenedFrom() {
        desktop.records = mapOf(
            "chats" to Json.parseToJsonElement("""{"chats":[],"total":0,"open":null}"""),
            "skills" to Json.parseToJsonElement("""{"skills":[]}"""),
        )
        desktop.element("composer", "Message Sovra", "MultilineTextInput", 700.0)
        desktop.onRead = { query ->
            when (query.textField("kind")) {
                "library" -> """{"projects":[{"id":"kitchen","name":"Kitchen","revision":1}],"items":[],"next_offset":null}"""
                "project_chats" -> """{"chats":[{"id":"tiles","title":"Which tiles?","kind":"chat","project":"kitchen","pinned":false,"updated_at_ms":1,"preview":"","messages":2}],"total":1,"open":null}"""
                "meetings" -> """{"project":"kitchen","name":"Kitchen","meetings":[]}"""
                else -> null
            }?.let { Json.parseToJsonElement(it).jsonObject }
        }
        val store = store()
        runBlocking(Dispatchers.Main) { store.pullConnection() }
        show { AsWideAs(400) { RemoteScreen(store, onSettings = {}, onUnpaired = {}, startTab = Tab.More) } }
        appears("Projects")
        compose.onNodeWithText("Projects").performClick()
        appears("Kitchen")
        compose.onNodeWithText("Kitchen").performClick()
        appears("Which tiles?")
        compose.onNodeWithText("Which tiles?").performClick()
        val bar = "Meetings in Kitchen"
        compose.waitUntil(15_000) { compose.onAllNodesWithContentDescription(bar).fetchSemanticsNodes().isNotEmpty() }

        // From the chat to one of its pages, back to the chat, and back to the page the chat came from.
        compose.onNodeWithContentDescription(bar).performClick()
        compose.onNodeWithContentDescription("Back to chat").assertIsDisplayed()
        pressBack()
        compose.onNodeWithContentDescription(bar).assertIsDisplayed()
        pressBack()
        appears("Which tiles?")
        compose.onNodeWithContentDescription("Back to projects").assertIsDisplayed()
    }
}
