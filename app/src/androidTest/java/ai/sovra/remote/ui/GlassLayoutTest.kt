package ai.sovra.remote.ui

import ai.sovra.remote.data.Appearance
import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.data.SavedDesktop
import ai.sovra.remote.data.Storage
import ai.sovra.remote.protocol.FakeDesktop
import ai.sovra.remote.protocol.desktopAddress
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Glass over a page that moves, and a conversation that is never hidden behind its message box. */
class GlassLayoutTest {
    @get:Rule val compose = createComposeRule()

    private val base = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs = "glass-${UUID.randomUUID()}"
    private var store: RemoteStore? = null

    @After
    fun forget() {
        compose.runOnUiThread { store?.stopLive() }
        base.getSharedPreferences(prefs, Context.MODE_PRIVATE).edit().clear().commit()
    }

    // ---- the glass itself -------------------------------------------------------------------

    private lateinit var list: LazyListState
    private var composed = 0
    private var taps = 0

    /** A page of one colour after another, with a round glass over its middle. It is soft over what [floats] at its end. */
    private fun page(blurs: Boolean, floats: Dp = 0.dp) = compose.setContent {
        SovraTheme(Appearance.Light) {
            CompositionLocalProvider(LocalGlassPages provides GlassPages(blurs)) {
                Box(Modifier.size(200.dp).testTag("page")) {
                    list = rememberLazyListState()
                    LazyColumn(Modifier.fillMaxSize().underGlass(fadeBottom = { floats }), state = list) {
                        items(4) { index ->
                            SideEffect { composed++ }
                            Box(Modifier.fillMaxWidth().height(400.dp).background(if (index % 2 == 0) Color.Red else Color.Blue).clickable { taps++ })
                        }
                    }
                    Box(Modifier.align(Alignment.Center).glass(CircleShape).size(80.dp).testTag("glass"))
                }
            }
        }
    }

    private fun middle() = compose.onNodeWithTag("glass").captureToImage().toPixelMap().let { it[it.width / 2, it.height / 2] }

    private fun assertLooks(wanted: Color, found: Color) = assertTrue(
        "Expected $wanted, found $found",
        abs(wanted.red - found.red) < 0.03f && abs(wanted.green - found.green) < 0.03f && abs(wanted.blue - found.blue) < 0.03f,
    )

    /** The page moves in its own layers, so the glass is not drawn again by itself: it has to follow all the same. */
    @Test
    fun glassShowsWhatIsUnderItNowAlsoAfterScrolling() {
        assumeTrue("Android can blur from version 12 on", Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
        page(blurs = true)
        assertLooks(LightPalette.glass.compositeOver(Color.Red), middle())
        compose.runOnUiThread { list.dispatchRawDelta(with(compose.density) { 400.dp.toPx() }) }
        compose.waitForIdle()
        assertLooks(LightPalette.glass.compositeOver(Color.Blue), middle())
    }

    /** So no line of words is cut by the edge of the glass, and the glass still shows what passes under it. */
    @Test
    fun besideTheGlassThePageIsGoneAndWhereItRestsItIsUntouched() {
        assumeTrue("Android can blur from version 12 on", Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
        page(blurs = true, floats = 140.dp) // The glass covers 60 to 140 dp of 200.
        val beside = compose.onNodeWithTag("page").captureToImage().toPixelMap()
        fun at(y: Dp) = beside[2, with(compose.density) { y.roundToPx() }]
        assertLooks(LightPalette.canvas, at(198.dp))
        assertLooks(LightPalette.canvas, at(102.dp))
        assertLooks(Color.Red, at(60.dp - Layout.glassGap - 1.dp))
        assertLooks(LightPalette.glass.compositeOver(Color.Red), middle())
    }

    @Test
    fun withoutBlurItIsASolidSurface() {
        page(blurs = false)
        assertLooks(LightPalette.surface, middle())
    }

    @Test
    fun scrollingUnderTheGlassComposesNothing() {
        page(blurs = true)
        compose.waitForIdle()
        val before = composed
        repeat(20) {
            compose.runOnUiThread { list.dispatchRawDelta(4f) }
            compose.waitForIdle()
        }
        assertEquals(before, composed)
    }

    @Test
    fun aTapOnGlassNeverReachesWhatIsUnderIt() {
        page(blurs = true)
        compose.onNodeWithTag("glass").performClick()
        compose.runOnIdle { assertEquals(0, taps) }
    }

    // ---- Chat -------------------------------------------------------------------------------

    private var height by mutableStateOf(640)
    private var text by mutableStateOf(1f)
    private var direction by mutableStateOf(LayoutDirection.Ltr)

    private fun openChat(more: FakeDesktop.() -> Unit = {}) {
        val desktop = FakeDesktop().apply {
            paired = true
            chatSession = "cafe"
            repeat(14) { element("m$it", if (it == 13) LAST else "Answer number $it, which is a little longer than one line on a small phone.", "Article", 10.0 + it * 20) }
            element("composer", "Message Sovra", "MultilineTextInput", 600.0)
            val file = element("remove-file", "Remove menu.pdf", "Button", 590.0)
            replace(file, file.copy(composerAction = "remove"))
            more()
        }
        val storage = Storage(object : ContextWrapper(base) {
            override fun getSharedPreferences(ignored: String, mode: Int) = super.getSharedPreferences(prefs, mode)
        })
        assertTrue(storage.saveDesktop(SavedDesktop(desktopAddress, "Home desktop", 1)))
        val store = runBlocking(Dispatchers.Main) { RemoteStore(storage) { desktop.transport() } }.also { this.store = it }
        compose.setContent {
            CompositionLocalProvider(
                LocalDensity provides Density(LocalDensity.current.density, fontScale = text),
                LocalLayoutDirection provides direction,
            ) {
                SovraTheme(Appearance.Light) {
                    Box(Modifier.requiredWidth(320.dp).requiredHeight(height.dp)) { RemoteScreen(store, onSettings = {}, onUnpaired = {}) }
                }
            }
        }
        compose.waitUntil(15_000) { compose.onAllNodesWithText(LAST).fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
    }

    private val tab = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)

    /** At rest at the end of the conversation: the last message, then what is attached, the message box, the tabs. */
    private fun assertLastMessageIsClear(where: String) {
        val last = compose.onNodeWithText(LAST).assertIsDisplayed().getUnclippedBoundsInRoot()
        val attached = compose.onNodeWithText("Remove menu.pdf").getUnclippedBoundsInRoot()
        val box = compose.onNode(hasSetTextAction()).getUnclippedBoundsInRoot()
        val tabs = compose.onAllNodes(tab)
        // With a gap, or its last line would stand in the soft edge.
        assertTrue("$where: the last message is behind the message box", last.bottom + Layout.glassGap <= attached.top)
        assertTrue("$where: what is attached stands above the words", attached.bottom <= box.top)
        for (index in 0 until tabs.fetchSemanticsNodes().size) {
            assertTrue("$where: the message box is behind the tabs", box.bottom <= tabs[index].getUnclippedBoundsInRoot().top)
        }
    }

    @Test
    fun theLastMessageIsNeverBehindTheMessageBox() {
        openChat()
        for (way in LayoutDirection.entries) for (size in listOf(1f, 2f)) for (tall in listOf(640, 420)) {
            compose.runOnUiThread { direction = way; text = size; height = tall }
            compose.waitForIdle()
            assertLastMessageIsClear("$way, text $size, $tall dp high")
        }
    }

    @Test
    fun theConversationStaysClearWhileTheMessageBoxGrows() {
        openChat()
        val box = compose.onNode(hasSetTextAction())
        val before = box.getUnclippedBoundsInRoot().height
        box.performTextInput("One line\nand another\nand a third\nand a fourth")
        compose.waitForIdle()
        assertTrue("The box must have grown", box.getUnclippedBoundsInRoot().height > before)
        assertLastMessageIsClear("with a long draft")
        box.assertTextEquals("One line\nand another\nand a third\nand a fourth")
    }

    /** In a window as low as a small phone with its keyboard open. */
    private fun assertSkillsEndBelow(project: String?, floats: String) {
        val skills = (1..12).joinToString(",") { """{"name":"skill$it","title":"Skill number $it","description":"What this one does","argument_hint":""}""" }
        openChat {
            chatProject = project
            onRead = { query -> if (query["kind"]?.jsonPrimitive?.content == "skills") Json.parseToJsonElement("""{"skills":[$skills]}""").jsonObject else null }
        }
        compose.runOnUiThread { height = 420 }
        val box = compose.onNode(hasSetTextAction())
        val before = box.getUnclippedBoundsInRoot().height
        box.performTextInput("/")
        compose.waitUntil(15_000) { compose.onAllNodesWithText("/skill1 · Skill number 1").fetchSemanticsNodes().isNotEmpty() }
        val list = compose.onNodeWithText("/skill1 · Skill number 1").assertIsDisplayed().getUnclippedBoundsInRoot()
        val above = compose.onNodeWithContentDescription(floats).assertIsDisplayed().getUnclippedBoundsInRoot()
        assertTrue("$floats at ${above.bottom}, the list from ${list.top}", list.top >= above.bottom)
        assertEquals("The message box keeps its height", before, box.getUnclippedBoundsInRoot().height)
    }

    @Test
    fun theListOfSkillsEndsBelowTheButtons() = assertSkillsEndBelow(null, "New chat")

    @Test
    fun theListOfSkillsEndsBelowTheBarOfAProject() = assertSkillsEndBelow("kitchen", "Tools in Kitchen")

    @Test
    fun whatFloatsKeepsItsSizeAndItsPlace() {
        openChat()
        for (label in listOf("New chat", "Chat options", "Dictate message")) {
            compose.onNodeWithContentDescription(label).assertHeightIsAtLeast(Layout.control).assertWidthIsAtLeast(Layout.control)
        }
        compose.onNodeWithContentDescription("Home desktop", substring = true).assertHeightIsAtLeast(Layout.control)
        val tabs = compose.onAllNodes(tab)
        assertEquals(5, tabs.fetchSemanticsNodes().size)
        for (index in 0 until 5) tabs[index].assertHeightIsAtLeast(Layout.control).assertWidthIsAtLeast(Layout.control)
    }

    private companion object {
        const val LAST = "See you there."
    }
}
