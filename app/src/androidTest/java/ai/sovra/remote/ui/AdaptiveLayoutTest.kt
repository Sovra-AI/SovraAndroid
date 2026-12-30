package ai.sovra.remote.ui

import ai.sovra.remote.data.Appearance
import ai.sovra.remote.data.ConnectionAction
import ai.sovra.remote.data.ConnectionProgress
import ai.sovra.remote.data.Link
import ai.sovra.remote.data.connectionBanner
import ai.sovra.remote.data.describeConnection
import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.data.SavedDesktop
import ai.sovra.remote.data.Storage
import ai.sovra.remote.protocol.FakeDesktop
import ai.sovra.remote.protocol.NavTabEntry
import ai.sovra.remote.protocol.CodeFixtures
import ai.sovra.remote.protocol.desktopAddress
import kotlinx.serialization.json.Json
import android.content.Context
import android.graphics.Bitmap
import java.io.File
import android.content.ContextWrapper
import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.util.UUID

class AdaptiveLayoutTest {
    @get:Rule val compose = createComposeRule()

    private fun assertTextFits(layout: TextLayoutResult, message: String) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val folder = File(instrumentation.targetContext.getExternalFilesDir(null), "adaptive-layout").apply { mkdirs() }
        val name = message.substringBefore(" must").replace(' ', '-')
        instrumentation.uiAutomation.takeScreenshot()?.let { bitmap ->
            File(folder, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }
        File(folder, "$name.txt").writeText("size=${layout.size}, constraints=${layout.layoutInput.constraints}, density=${layout.layoutInput.density}\n" +
            (0 until layout.lineCount).joinToString("\n") { "line=$it left=${layout.getLineLeft(it)} right=${layout.getLineRight(it)} bottom=${layout.getLineBottom(it)} ellipsis=${layout.isLineEllipsized(it)}" })
        for (line in 0 until layout.lineCount) {
            assertFalse("$message must not be ellipsized", layout.isLineEllipsized(line))
            // Text uses fractional glyph metrics, while its reported pixel size is integral.
            assertTrue("$message must fit horizontally", layout.getLineRight(line) - layout.getLineLeft(line) <= layout.size.width + 1f)
            assertTrue("$message must fit vertically", layout.getLineBottom(line) <= layout.size.height + 1f)
        }
    }

    @Test fun appearanceChoicesRemainReadableAndTouchableAtLargeTextSizes() {
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 2f)) {
                SovraTheme(Appearance.Light) {
                    Box(Modifier.width(256.dp)) { Segmented(listOf("System", "Dark", "Light"), 0, {}) }
                }
            }
        }
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText("System", useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertTextFits(layouts.single(), "The system appearance option")
        val tab = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
        compose.onNode(tab and hasText("System")).assertHeightIsAtLeast(Layout.control)
    }

    @Test fun reconnectingAtLargeTextKeepsTheMessageReadableAndRetryReachable() {
        val view = describeConnection(ConnectionProgress(ConnectionProgress.Step.Waiting, 2, 0, 27_000), "Studio Mac", 19_000, "Your computer took too long to answer.")
        var action: ConnectionAction? = null
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 2f)) {
                SovraTheme(Appearance.Light) {
                    Box(Modifier.width(280.dp)) { ConnectionBanner(view, "Studio Mac") { action = it } }
                }
            }
        }
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(connectionBanner(view, "Studio Mac"), useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertTrue("The retry message must have a real layout", layouts.isNotEmpty())
        assertTrue("A short retry message must not become a column of single words", layouts.single().lineCount <= 4)
        compose.onNodeWithText("Try now").assertIsDisplayed().assertHeightIsAtLeast(Layout.control).performClick()
        assertEquals(ConnectionAction.TryNow, action)
    }

    @Test fun aPendingApprovalKeepsStopReachableInAVeryShortPane() {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "adaptive-code-${UUID.randomUUID()}"
        val context = object : ContextWrapper(base) {
            override fun getSharedPreferences(ignored: String, mode: Int) = super.getSharedPreferences(name, mode)
        }
        val desktop = FakeDesktop().apply {
            paired = true
            show(CodeFixtures.observed(CodeFixtures.APPROVAL_MORE))
        }
        val storage = Storage(context)
        assertTrue(storage.saveDesktop(SavedDesktop(desktopAddress, "Layout test", 1)))
        val store = runBlocking(Dispatchers.Main) { RemoteStore(storage) { desktop.transport() } }
        try {
            runBlocking(Dispatchers.Main) { store.pullConnection() }
            val snapshot = checkNotNull(store.state.value.snapshot)
            compose.setContent {
                SovraTheme(Appearance.Light) {
                    Box(Modifier.width(640.dp).requiredHeight(180.dp)) {
                        CodePanel(store, snapshot, live = true, onScroll = { _, _ -> })
                    }
                }
            }
            compose.onNodeWithContentDescription("Request for the coding helper").assertIsDisplayed()
            compose.onNodeWithContentDescription("Stop the helper")
                .assertIsDisplayed().assertHeightIsAtLeast(Layout.control)
            // There is no room for the card beside the box: it takes the place of the box, and gives it back.
            compose.onNodeWithText("Review request").assertIsDisplayed().performClick()
            compose.onNodeWithText("Tell it what to do instead")
                .performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(Layout.control)
            // Whatever scrolls in the card, these two stay.
            compose.onNodeWithContentDescription("Stop the helper").assertIsDisplayed()
            compose.onNodeWithContentDescription("Answer later").assertIsDisplayed().performClick()
            compose.onNodeWithContentDescription("Stop the helper").assertIsDisplayed()
        } finally {
            compose.runOnUiThread { store.stopLive() }
            base.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
    }

    /** Opening a fold, and closing it: the part, the words, an unfolded line and the place stay, and nothing is pressed for it. */
    @Test fun codeKeepsWhatIsOpenWhenTheWindowGrowsAndShrinks() {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "adaptive-fold-${UUID.randomUUID()}"
        val context = object : ContextWrapper(base) {
            override fun getSharedPreferences(ignored: String, mode: Int) = super.getSharedPreferences(name, mode)
        }
        val desktop = FakeDesktop().apply {
            paired = true
            // With its change closed again, so that two finished steps in a row make a line that unfolds.
            val done = CodeFixtures.observed(CodeFixtures.DONE)
            show(done.copy(elements = done.elements.filter { it.role != "Figure" }.map { if (it.expanded == true && it.role == "ListItem") it.copy(expanded = false) else it }))
        }
        val storage = Storage(context)
        assertTrue(storage.saveDesktop(SavedDesktop(desktopAddress, "Layout test", 1)))
        val store = runBlocking(Dispatchers.Main) { RemoteStore(storage) { desktop.transport() } }
        var paneWidth by mutableStateOf(360)
        fun does(label: String) = SemanticsMatcher("does $label") { it.config.getOrNull(SemanticsActions.OnClick)?.label == label }
        fun there(matcher: SemanticsMatcher) = compose.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty()
        try {
            runBlocking(Dispatchers.Main) { store.pullConnection() }
            val snapshot = checkNotNull(store.state.value.snapshot)
            compose.setContent {
                SovraTheme(Appearance.Light) {
                    Box(Modifier.requiredWidth(paneWidth.dp).fillMaxHeight()) {
                        CodePanel(store, snapshot, live = true, onScroll = { _, _ -> })
                    }
                }
            }
            // Without the keyboard, which would take the row on top away in a low window.
            compose.onNodeWithContentDescription("Request for the coding helper").performSemanticsAction(SemanticsActions.SetText) { it(AnnotatedString("Keep this request")) }
            val shut = does("Show these steps")
            val open = does("Hide these steps")
            // By hand first: the conversation follows its end until somebody reads further up.
            compose.onNode(hasScrollToNodeAction()).performTouchInput { swipeDown() }
            compose.onNode(hasScrollToNodeAction()).performScrollToNode(shut)
            compose.onAllNodes(shut).onFirst().performClick()
            compose.waitUntil(5_000) { there(open) }

            // The row on top left while the page was read, and a little way back brings it.
            compose.onNode(hasScrollToNodeAction()).performTouchInput { swipeDown(startY = centerY, endY = centerY + height / 8) }
            compose.waitUntil(5_000) { there(hasContentDescription("Everything in this project")) }
            compose.onNodeWithContentDescription("Everything in this project").performClick()
            compose.waitUntil(5_000) { there(does("Open Terminal")) }
            compose.onNode(does("Open Terminal")).performScrollTo().performClick()
            val terminal = hasText("Terminal isn’t open on your computer")
            compose.waitUntil(5_000) { there(terminal) }

            compose.runOnUiThread { paneWidth = 800 }
            compose.waitUntil(5_000) { there(terminal) && there(open) }
            compose.onNodeWithContentDescription("Request for the coding helper").assertTextEquals("Keep this request")

            compose.runOnUiThread { paneWidth = 360 }
            compose.waitUntil(5_000) { there(terminal) && !there(open) }
            compose.onNodeWithContentDescription("Terminal. Read-only output. Back to the conversation").performClick()
            compose.waitUntil(5_000) { there(open) }
            compose.onNodeWithContentDescription("Request for the coding helper").assertTextEquals("Keep this request")
            assertTrue("Only the phone's own page changed", desktop.delivered.isEmpty())
        } finally {
            compose.runOnUiThread { store.stopLive() }
            base.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
    }

    /** More on a small phone at 200% text, in both themes: grouped, nothing cut, Advanced folded. */
    @Test fun theMoreSheetIsGroupedAndReadableOnASmallPhoneAtLargeTextInLight() = moreSheetOnASmallPhone(Appearance.Light)

    @Test fun theMoreSheetIsGroupedAndReadableOnASmallPhoneAtLargeTextInDark() = moreSheetOnASmallPhone(Appearance.Dark)

    private fun moreSheetOnASmallPhone(appearance: Appearance) {
        run {
            val base = InstrumentationRegistry.getInstrumentation().targetContext
            val name = "adaptive-more-${UUID.randomUUID()}"
            val context = object : ContextWrapper(base) {
                override fun getSharedPreferences(ignored: String, mode: Int) = super.getSharedPreferences(name, mode)
            }
            val desktop = FakeDesktop().apply {
                paired = true
                show(CodeFixtures.observed(CodeFixtures.MORE))
                // The computer owns Advanced. Supply its real expanded observation after the click.
                onDeliver = { input ->
                    if (input.action == "click" && elements.any { it.target == input.target && it.label == "Advanced" }) {
                        show(CodeFixtures.observed(CodeFixtures.MORE_ADVANCED))
                    }
                }
            }
            val storage = Storage(context)
            assertTrue(storage.saveDesktop(SavedDesktop(desktopAddress, "Layout test", 1)))
            val store = runBlocking(Dispatchers.Main) { RemoteStore(storage) { desktop.transport() } }
            try {
                runBlocking(Dispatchers.Main) { store.pullConnection() }
                compose.setContent {
                    val state by store.state.collectAsState()
                    val snapshot = checkNotNull(state.snapshot)
                    CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 2f)) {
                        SovraTheme(appearance) {
                            Box(Modifier.width(320.dp).requiredHeight(560.dp)) {
                                CodePanel(store, snapshot, live = true, onScroll = { _, _ -> }, startPane = CodePane.More, agentTitle = "Garden site")
                            }
                        }
                    }
                }
                // The pill on top is the way back: More has no second one on a phone.
                compose.onNodeWithContentDescription("More. Garden site. Back to the conversation").assertIsDisplayed().assertHeightIsAtLeast(Layout.control)
                assertTrue(compose.onAllNodesWithContentDescription("Close More").fetchSemanticsNodes().isEmpty())
                compose.onNodeWithText("Project folder\n/Users/sam/Projects/garden-site").assertIsDisplayed()
                compose.onNodeWithText("How it works").assertIsDisplayed()
                for (row in listOf("Who does the coding", "Model", "How much it thinks", "How much it asks")) {
                    val layouts = mutableListOf<TextLayoutResult>()
                    compose.onNodeWithText(row, useUnmergedTree = true).performScrollTo()
                        .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
                    assertTextFits(layouts.single(), "The $row row in $appearance")
                }
                // Advanced starts folded; one tap opens it.
                assertTrue(compose.onAllNodesWithText("Helper style").fetchSemanticsNodes().isEmpty())
                compose.onNodeWithText("Advanced").performScrollTo().performClick()
                compose.waitUntil(15_000) { compose.onAllNodesWithText("Helper style").fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithText("Helper style").performScrollTo().assertIsDisplayed()
                compose.onNodeWithText("Archive this session").performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(Layout.control)
            } finally {
                compose.runOnUiThread { store.stopLive() }
                base.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
            }
        }
    }

    @Test fun changingBetweenRailAndBottomTabsPreservesTheUnsentChatDraft() {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "adaptive-draft-${UUID.randomUUID()}"
        val context = object : ContextWrapper(base) {
            override fun getSharedPreferences(ignored: String, mode: Int) = super.getSharedPreferences(name, mode)
        }
        val desktop = FakeDesktop().apply {
            paired = true
            element("composer", "Message Sovra", "MultilineTextInput")
            records = mapOf("chats" to Json.parseToJsonElement("""{"chats":[{"id":"cafe","title":"Quiet café","kind":"chat","pinned":false,"updated_at_ms":1,"preview":"Book a quiet table","messages":2}],"total":1,"open":"cafe"}"""))
        }
        val storage = Storage(context)
        assertTrue(storage.saveDesktop(SavedDesktop(desktopAddress, "Layout test", 1)))
        val store = runBlocking(Dispatchers.Main) { RemoteStore(storage) { desktop.transport() } }
        var paneWidth by mutableStateOf(320)
        try {
            compose.setContent {
                SovraTheme(Appearance.Light) {
                    // Force both constraint classes even on a small test device.
                    Box(Modifier.requiredWidth(paneWidth.dp).fillMaxHeight()) {
                        RemoteScreen(store, onSettings = {}, onUnpaired = {})
                    }
                }
            }
            compose.waitUntil(10_000) { store.state.value.snapshot != null }
            val draft = "Keep this unfinished message while I resize"
            val wideHistoryFits = base.resources.configuration.screenWidthDp >= 900 &&
                base.resources.configuration.fontScale <= 1.1f
            compose.onNodeWithContentDescription("Message to Sovra").performTextInput(draft)
            for (width in listOf(800, 1200, 320, 1200, 320)) {
                compose.runOnUiThread { paneWidth = width }
                compose.onNodeWithContentDescription("Message to Sovra").assertTextEquals(draft)
                if (width == 1200) {
                    if (wideHistoryFits) {
                        compose.waitUntil(10_000) { store.state.value.chats != null }
                        compose.onNodeWithText("Quiet café").assertExists()
                        compose.onNodeWithContentDescription("Search your chats").performTextInput("CAFE quiet")
                        compose.onNodeWithText("Quiet café").assertExists()
                    }
                } else compose.onNodeWithText("Your chats").assertDoesNotExist()
            }
            assertTrue("Resizing and local history search must not send the draft or mutate the computer", desktop.delivered.isEmpty())
        } finally {
            compose.runOnUiThread { store.stopLive() }
            base.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
    }

    @Test fun longActionsRemainReadableAtLargeTextSizes() {
        val label = "Tell the helper what you would like it to do instead"
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 2f)) {
                SovraTheme(Appearance.Light) {
                    Box(Modifier.width(240.dp)) { SButton(label, {}) }
                }
            }
        }
        val layouts = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(label, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertTrue("The actual label must be laid out", layouts.isNotEmpty())
        assertFalse("The action must not be ellipsized", layouts.single().hasVisualOverflow)
        assertTrue("A long label must wrap within its pane", layouts.single().lineCount > 1)
    }

    @Test fun onlyTheCurrentMoreDestinationStaysHighlighted() {
        val pages = listOf("Training", "Models", "Knowledge", "Settings")
        val snapshot = FakeDesktop().snapshot().copy(navTabs = pages.map { NavTabEntry(it, it) })
        var current by mutableStateOf(pages.first())
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                SovraTheme(Appearance.Light) {
                    MoreDirectory(
                        snapshot.copy(activeTab = current), disabled = false, meetingsSelected = false,
                        meetings = {}, onOpen = { current = it.id }, tightKeyboard = true,
                    )
                }
            }
        }
        // Sample the inset before the icon. Semantics alone can pass with an old highlight still painted.
        fun background(label: String) = compose.onNodeWithText(label).captureToImage().toPixelMap().let {
            it[8, it.height / 2]
        }
        val active = background("Training")
        val inactive = background("Models")
        assertTrue(active != inactive)
        for (next in pages.drop(1)) {
            compose.onNodeWithText(next).performClick()
            for (page in pages) assertEquals(page, if (page == next) active else inactive, background(page))
        }
    }

    private val everyPage = listOf(
        "Chat", "Code", "Team", "Plugins", "Schedules", "Workflows", "Models", "Training", "Knowledge", "Connections", "Skills", "Settings",
    ).map { NavTabEntry(it, it) }

    private fun assertStandsOverTheList(title: String) {
        compose.onNodeWithText(title).assertIsDisplayed()
        compose.onNodeWithContentDescription("bird").assertIsDisplayed()
    }

    /** More, and beside an open page on a narrow unfolded phone, has the only bird there is. */
    @Test fun theTitleAndTheBirdStayWhileTheListOfPagesMoves() {
        var height by mutableStateOf(520)
        var text by mutableStateOf(1f)
        val snapshot = FakeDesktop().snapshot().copy(navTabs = everyPage)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, text), LocalBird provides { BirdButton("bird", Link.Connected, 0, false) {} }) {
                SovraTheme(Appearance.Light) {
                    Box(Modifier.requiredWidth(320.dp).requiredHeight(height.dp)) {
                        MoreDirectory(snapshot, disabled = false, meetingsSelected = false, meetings = {}, onOpen = {})
                    }
                }
            }
        }
        for (size in listOf(1f, 2f)) {
            compose.runOnUiThread { text = size }
            assertStandsOverTheList("Everything in Sovra")
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Settings"))
            compose.onNodeWithText("Settings").assertIsDisplayed()
            assertStandsOverTheList("Everything in Sovra")
        }
        // A window this low has more use for the room.
        compose.runOnUiThread { text = 1f; height = 300 }
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Settings"))
        compose.onNodeWithText("Everything in Sovra").assertDoesNotExist()
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(0)
        assertStandsOverTheList("Everything in Sovra")
    }

    /** 560 and 580 dp are what is left of a window 592 and 700 dp wide. */
    @Test fun theListOfPagesBesideAnOpenOneSplitsNoWord() {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "adaptive-words-${UUID.randomUUID()}"
        val context = object : ContextWrapper(base) {
            override fun getSharedPreferences(ignored: String, mode: Int) = super.getSharedPreferences(name, mode)
        }
        var width by mutableStateOf(560)
        var text by mutableStateOf(1f)
        val desktop = FakeDesktop().apply { element("composer", "Message Sovra", "MultilineTextInput") }
        val store = runBlocking(Dispatchers.Main) { RemoteStore(Storage(context)) { desktop.transport() } }
        val snapshot = desktop.snapshot().copy(navTabs = everyPage, activeTab = "Chat")
        try {
            compose.setContent {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, text)) {
                    SovraTheme(Appearance.Light) {
                        Box(Modifier.requiredWidth(width.dp).requiredHeight(700.dp)) {
                            MorePanel(store, snapshot, disabled = false, onChat = {}, onScroll = { _, _ -> }, twoPane = true, directoryWidth = 296.dp)
                        }
                    }
                }
            }
            for (each in listOf(560, 580)) for (size in listOf(1f, 1.15f, 1.3f, 1.5f, 2f)) {
                compose.runOnUiThread { width = each; text = size }
                for (page in listOf("Connections", "Knowledge", "Workflows")) {
                    compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(page))
                    val layouts = mutableListOf<TextLayoutResult>()
                    compose.onNodeWithText(page, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
                    assertEquals("$page is one word, at $each dp and text $size", 1, layouts.single().lineCount)
                }
            }
        } finally {
            compose.runOnUiThread { store.stopLive() }
            base.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
    }

    /** A field of one line says that it needs the width of all that is typed. The page under it must not jump for that. */
    @Test fun theSearchStaysInItsPlaceWhateverIsTyped() {
        compose.setContent {
            CompositionLocalProvider(LocalBird provides { BirdButton("bird", Link.Connected, 0, false) {} }) {
                SovraTheme(Appearance.Light) {
                    Box(Modifier.requiredWidth(328.dp).requiredHeight(600.dp)) {
                        ChatsView(
                            FakeDesktop().snapshot(), disabled = false, onOpen = {}, onSearch = {}, onMore = {}, onRefresh = {},
                            newChat = { IconAction(SovraIcons.Compose, "New chat", {}) },
                        )
                    }
                }
            }
        }
        val box = compose.onNode(hasSetTextAction())
        val before = box.getUnclippedBoundsInRoot()
        val typed = "The letter about the garden fence that we wrote together in spring"
        box.performTextInput(typed)
        compose.waitForIdle()
        val after = box.assertTextEquals(typed).getUnclippedBoundsInRoot()
        assertEquals(before.top, after.top)
        assertEquals(before.left, after.left)
        assertEquals("It stands between the two buttons", compose.onNodeWithContentDescription("bird").getUnclippedBoundsInRoot().top, compose.onNodeWithContentDescription("New chat").getUnclippedBoundsInRoot().top)
        assertTrue(after.left >= compose.onNodeWithContentDescription("bird").getUnclippedBoundsInRoot().right)
    }

    @Test fun moreKeepsTheScrollPositionOnRefreshButStartsANewPageAtTheTop() {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "adaptive-more-${UUID.randomUUID()}"
        val context = object : ContextWrapper(base) {
            override fun getSharedPreferences(ignored: String, mode: Int) = super.getSharedPreferences(name, mode)
        }
        val desktop = FakeDesktop().apply {
            repeat(30) { element("row-$it", "Row $it", "Button", y = 100.0 + it * 40.0) }
        }
        val store = runBlocking(Dispatchers.Main) { RemoteStore(Storage(context)) { desktop.transport() } }
        var snapshot by mutableStateOf(desktop.snapshot().copy(activeTab = "Training", activeTabTitle = "Training"))
        try {
            compose.setContent {
                SovraTheme(Appearance.Light) {
                    Box(Modifier.requiredWidth(600.dp).requiredHeight(320.dp)) {
                        MorePanel(store, snapshot, disabled = false, onChat = {}, onScroll = { _, _ -> }, twoPane = true)
                    }
                }
            }
            compose.onNode(hasScrollToIndexAction() and hasAnyDescendant(hasText("Row 0"))).performScrollToIndex(12)
            compose.runOnIdle { snapshot = snapshot.copy(revision = "refresh") }
            compose.onNodeWithText("Row 12").assertExists()
            compose.onNodeWithText("Row 0").assertDoesNotExist()
            compose.runOnIdle { snapshot = snapshot.copy(activeTab = "Models", activeTabTitle = "Models") }
            compose.onNodeWithText("Row 0").assertExists()
        } finally {
            compose.runOnUiThread { store.stopLive() }
            base.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
    }

    @Test fun moreUsesTheAvailableWidthForBothTheDirectoryAndNavigation() {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "adaptive-${UUID.randomUUID()}"
        val context = object : ContextWrapper(base) {
            override fun getSharedPreferences(ignored: String, mode: Int) = super.getSharedPreferences(name, mode)
        }
        val desktop = FakeDesktop().apply {
            paired = true
            element("composer", "Message Sovra", "MultilineTextInput")
        }
        var paneWidth by mutableStateOf(320)
        val storage = Storage(context)
        assertTrue(storage.saveDesktop(SavedDesktop(desktopAddress, "Layout test", 1)))
        val store = runBlocking(Dispatchers.Main) { RemoteStore(storage) { desktop.transport() } }
        try {
            compose.setContent {
                val configuration = Configuration(LocalConfiguration.current).apply { screenWidthDp = 1200 }
                CompositionLocalProvider(LocalConfiguration provides configuration) {
                    SovraTheme(Appearance.Light) {
                        Box(Modifier.requiredWidth(paneWidth.dp).fillMaxHeight()) {
                            RemoteScreen(store, onSettings = {}, onUnpaired = {}, startTab = Tab.More)
                        }
                    }
                }
            }
            compose.waitUntil(10_000) { store.state.value.snapshot != null }
            val tab = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
            val chat = compose.onNode(tab and hasText("Chat")).fetchSemanticsNode().boundsInRoot
            val code = compose.onNode(tab and hasText("Code")).fetchSemanticsNode().boundsInRoot
            assertEquals("The actual pane width must determine navigation", chat.center.y, code.center.y, 1f)
            assertTrue("Both tabs remain reachable side by side", code.center.x > chat.center.x)
            val labels = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText("Chats", useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(labels) }
            assertTextFits(labels.single(), "Chats must remain distinguishable from Chat")
            // Moving the tabs to the side at 600 dp must not hide the second pane again.
            for (width in listOf(559, 560, 600, 840, 320)) {
                compose.runOnUiThread { paneWidth = width }
                compose.onNodeWithText("Everything in Sovra").assertExists()
                val detail = compose.onNodeWithText("Choose an option")
                if (width >= 560) detail.assertExists() else detail.assertDoesNotExist()
            }
            compose.onNode(tab and hasText("Chats")).performClick()
            labels.clear()
            compose.onNodeWithText("Chats", useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(labels) }
            assertTextFits(labels.single(), "Selected Chats")
        } finally {
            compose.runOnUiThread { store.stopLive() }
            base.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
        }
    }
}
