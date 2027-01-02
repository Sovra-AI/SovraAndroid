package ai.sovra.remote.ui

import ai.sovra.remote.data.Appearance
import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.data.SavedDesktop
import ai.sovra.remote.data.Storage
import ai.sovra.remote.protocol.CodeFixtures
import ai.sovra.remote.protocol.FakeDesktop
import ai.sovra.remote.protocol.codeScreen
import ai.sovra.remote.protocol.desktopAddress
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Code runs on under the message box and the tabs on a phone, and its last line still comes clear of them. */
class CodeEndsTest {
    @get:Rule val compose = createComposeRule()

    private val base = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs = "code-ends-${UUID.randomUUID()}"
    private var store: RemoteStore? = null
    private var height by mutableStateOf(640)
    private var text by mutableStateOf(1f)

    @After
    fun forget() {
        compose.runOnUiThread { store?.stopLive() }
        base.getSharedPreferences(prefs, Context.MODE_PRIVATE).edit().clear().commit()
    }

    private fun openCode(fixture: String) {
        val desktop = FakeDesktop().apply {
            paired = true
            show(CodeFixtures.observed(fixture))
        }
        val storage = Storage(object : ContextWrapper(base) {
            override fun getSharedPreferences(ignored: String, mode: Int) = super.getSharedPreferences(prefs, mode)
        })
        assertTrue(storage.saveDesktop(SavedDesktop(desktopAddress, "Home desktop", 1)))
        val store = runBlocking(Dispatchers.Main) { RemoteStore(storage) { desktop.transport() } }.also { this.store = it }
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = text)) {
                SovraTheme(Appearance.Light) {
                    Box(Modifier.requiredWidth(360.dp).requiredHeight(height.dp)) { RemoteScreen(store, onSettings = {}, onUnpaired = {}, startTab = Tab.Code) }
                }
            }
        }
        compose.waitUntil(15_000) { compose.onAllNodesWithContentDescription(EVERYTHING).fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
    }

    private fun assertAboveTheTabs(what: String, node: SemanticsNodeInteraction) {
        val tabs = compose.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))
        val end = node.getUnclippedBoundsInRoot().bottom
        for (index in 0 until tabs.fetchSemanticsNodes().size) {
            assertTrue("$what is behind the tabs", end <= tabs[index].getUnclippedBoundsInRoot().top)
        }
    }

    @Test
    fun theFinishCardStandsClearOfTheMessageBoxAndTheTabs() {
        openCode(CodeFixtures.DONE)
        for (size in listOf(1f, 2f)) for (tall in listOf(640, 480)) {
            compose.runOnUiThread { text = size; height = tall }
            compose.waitForIdle()
            val where = "text $size, $tall dp high"
            val undo = compose.onNodeWithContentDescription("Undo changes").assertIsDisplayed().getUnclippedBoundsInRoot()
            val box = compose.onNodeWithContentDescription("Request for the coding helper")
            assertTrue("$where: the finish card is behind the message box", undo.bottom <= box.getUnclippedBoundsInRoot().top)
            assertAboveTheTabs("$where: the message box", box)
        }
    }

    @Test
    fun theLastFileComesClearOfTheTabs() {
        openCode(CodeFixtures.FILES)
        compose.onNodeWithContentDescription(EVERYTHING).performClick()
        val files = SemanticsMatcher("opens Files") { it.config.getOrNull(SemanticsActions.OnClick)?.label == "Open Files" }
        compose.waitUntil(5_000) { compose.onAllNodes(files).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(files).performScrollTo().performClick()
        val last = checkNotNull(codeScreen(CodeFixtures.observed(CodeFixtures.FILES))?.files?.rows?.lastOrNull()).name
        compose.waitUntil(5_000) { compose.onAllNodes(hasScrollToIndexAction()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(hasScrollToIndexAction()).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 100_000f) }
        compose.waitForIdle()
        assertAboveTheTabs("The last file", compose.onNodeWithText(last).assertIsDisplayed())
    }

    private companion object {
        const val EVERYTHING = "Everything in this project"
    }
}
