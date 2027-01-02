package ai.sovra.remote.ui

import ai.sovra.remote.MainActivity
import ai.sovra.remote.data.Appearance
import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.data.SavedDesktop
import ai.sovra.remote.data.Storage
import ai.sovra.remote.protocol.BoardComputer
import ai.sovra.remote.protocol.BoardComputer.Board
import ai.sovra.remote.protocol.BoardComputer.Task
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
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.TextLayoutResult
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** One project's page and its boards: where Back leads, where a notice stands, and what is asked before words are lost. */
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

    private fun appears(text: String) = appears(hasText(text))
    private fun appears(what: SemanticsMatcher) = compose.waitUntil(15_000) { compose.onAllNodes(what).fetchSemanticsNodes().isNotEmpty() }
    private fun says(words: String) = hasContentDescription(words)
    private fun tap(what: SemanticsMatcher) {
        appears(what)
        compose.onAllNodes(what).onFirst().performClick()
        compose.waitForIdle()
    }

    private val computer = BoardComputer().apply {
        put(
            "kitchen",
            Board("main", "Main board", tasks = listOf(Task(1, "Call Malik", "Ask for a price\nand a date\nand a van"), Task(2, "Old one", archived = true))),
            Board("design", "Design", 1, tasks = listOf(Task(3, "Pick colours"))),
        )
    }

    /** The page of a project with nothing in it but boards. */
    private fun boards(store: RemoteStore, page: ProjectPageState, width: Dp = 400.dp, height: Dp = 760.dp, text: Float = 1f) {
        val split = width >= PROJECT_SPLIT_WIDTH
        show(text) {
            // A tablet's width on a phone too: only the places of things are looked at, not their looks.
            CompositionLocalProvider(LocalDensity provides Density(if (split) 1f else LocalDensity.current.density, text)) {
                Box(Modifier.size(width, height)) {
                    ProjectWorkspace(
                        store, LibraryProject("kitchen", "Kitchen", 1), page, split, listWidth = 360.dp,
                        currentChatId = null, disabled = false, back = {}, backLabel = "Back to projects", allChats = null,
                        chat = {}, computer = {}, run = {}, stage = {}, toDraft = {},
                    )
                }
            }
        }
        appears(says("Open the board Main board · 1 task left"))
    }

    private fun kitchen(): RemoteStore {
        desktop.onRead = { query ->
            when (query.textField("kind")) {
                "library" -> """{"projects":[{"id":"kitchen","name":"Kitchen","revision":1}],"items":[],"next_offset":null}"""
                "project_chats" -> """{"chats":[],"total":0,"open":null}"""
                "meetings" -> """{"project":"kitchen","name":"Kitchen","meetings":[]}"""
                else -> null
            }?.let { Json.parseToJsonElement(it).jsonObject } ?: computer.answer(query)
        }
        return store().also { store -> runBlocking(Dispatchers.Main) { store.pullConnection() } }
    }

    @Test fun aBoardIsOneLineOfThePageAndOpens() {
        boards(kitchen(), ProjectPageState("kitchen"))
        val heading = compose.onNodeWithText("Boards").getUnclippedBoundsInRoot()
        val line = compose.onNode(says("Open the board Design · 1 task left")).assertHeightIsAtLeast(Layout.control).getUnclippedBoundsInRoot()
        assertTrue("one line", line.bottom - line.top <= Layout.control + Space.small)
        assertTrue(heading.bottom <= line.top)
        assertTrue("the first part of the page", line.bottom <= compose.onNodeWithText("Chats").getUnclippedBoundsInRoot().top)
        compose.onNodeWithText("Pick colours").assertDoesNotExist()

        tap(says("Open the board Design · 1 task left"))
        appears("Pick colours")
        compose.onNode(says("Design, 1 task left")).assertIsSelected()
        compose.onNode(says("Main board, 1 task left")).assertIsNotSelected()
        compose.onNode(says("More for the board Design")).assertIsDisplayed()
        tap(says("Main board, 1 task left"))
        appears("#1")
        compose.onNodeWithText("Ask for a price\nand a date\nand a van").assertIsDisplayed()
        pressBack()
        compose.onNode(says("Back to projects")).assertIsDisplayed()
    }

    @Test fun aNewBoardIsOpenOnceItIsMadeAndBackLeadsToWhereItWasAskedFor() {
        boards(kitchen(), ProjectPageState("kitchen"))
        tap(hasText("New board"))
        appears(says("Board name"))
        pressBack()
        compose.onNode(says("Back to projects")).assertIsDisplayed()

        tap(says("Open the board Design · 1 task left"))
        tap(says("New board"))
        appears(says("Board name"))
        pressBack()
        compose.onNode(says("Design, 1 task left")).assertIsSelected()
        pressBack()

        tap(hasText("New board"))
        compose.onNode(says("Board name")).performTextInput("Garden")
        tap(hasText("Create board"))
        appears(says("Garden, No tasks yet"))
        compose.onNode(says("Garden, No tasks yet")).assertIsSelected()
        compose.onNodeWithText(emptyBoard("Garden")).assertIsDisplayed()
        pressBack()
        compose.onNode(says("Open the board Garden · No tasks yet")).assertIsDisplayed()
    }

    @Test fun aNameThatIsNotSavedStaysInSightAndANoteIsSaidOnce() {
        val store = kitchen()
        val page = ProjectPageState("kitchen")
        boards(store, page, 1_000.dp, 700.dp)
        tap(says("Open the board Design · 1 task left"))
        tap(says("More for the board Design"))
        tap(hasText("Name and colour"))
        compose.onNode(says("Board name")).performTextReplacement("Looks")
        // Something else on the left takes its place, without a word lost.
        tap(says("Open the board Main board · 1 task left"))
        compose.onNode(says("Board name")).assertDoesNotExist()
        appears("Looks")
        // On the page and on the board beside it.
        compose.onAllNodes(hasText("Looks") and hasText("Not saved yet")).assertCountEquals(2)
        // Another name would replace it, so it is asked first.
        tap(hasText("New board"))
        appears("The name or colour of another board in this project is not saved yet.")
        tap(hasText("Keep writing"))
        compose.onNode(says("Board name")).assertTextContains("Looks")
        tap(hasText("Save changes"))
        appears("Updated board “Looks”.")
        // The next visit to the project.
        show {}
        boards(store, page, 1_000.dp, 700.dp)
        compose.onNodeWithText("Updated board “Looks”.").assertDoesNotExist()
        compose.onNodeWithText("Not saved yet").assertDoesNotExist()
    }

    @Test fun whereATaskIsArchivedItSaysThatItCanComeBack() {
        boards(kitchen(), ProjectPageState("kitchen"))
        tap(says("Open the board Main board · 1 task left"))
        tap(hasText("Call Malik"))
        appears("Archive task")
        compose.onNodeWithText(ARCHIVED_COME_BACK).performScrollTo().assertIsDisplayed()
        pressBack()
        // And in what holding it down offers.
        appears("Call Malik")
        compose.onNode(hasText("Call Malik")).performSemanticsAction(SemanticsActions.OnLongClick)
        appears(hasText("Archive") and hasText(ARCHIVED_COME_BACK))
    }

    @Test fun nothingOfAnArchivedTaskCanBePressedButRestore() {
        boards(kitchen(), ProjectPageState("kitchen"))
        tap(says("Open the board Main board · 1 task left"))
        compose.onNode(hasScrollToNodeAction() and hasAnyDescendant(hasText("#1"))).performScrollToNode(hasText("Show archived tasks (1)"))
        tap(hasText("Show archived tasks (1)"))
        compose.onNode(hasScrollToNodeAction() and hasAnyDescendant(hasText("Show archived tasks (1)"))).performScrollToNode(hasText("Old one"))
        tap(hasText("Old one"))
        for (locked in listOf(says("Title"), hasText("Remind me"), hasText("In progress"), says("Board: Main board"))) compose.onNode(locked).assertIsNotEnabled()
        compose.onNodeWithText("Restore task").performScrollTo().assertIsEnabled()
    }

    @Test fun anArchivedTaskWithUnsavedWordsSaysSo() {
        boards(kitchen(), ProjectPageState("kitchen"))
        tap(says("Open the board Main board · 1 task left"))
        tap(hasText("Call Malik"))
        appears(says("Title"))
        compose.onNode(says("Title")).performTextReplacement("Call Malik today")
        compose.waitForIdle()
        pressBack()
        tap(hasText("Keep for later"))
        computer.edit("kitchen", 1) { Task(it.id, it.title, archived = true) }
        tap(says("More for the board Main board"))
        tap(hasText("Refresh"))
        appears("This task was archived on your computer. Restore it to save your words.")
        tap(hasText("Show archived tasks (2)"))
        val row = hasText("Call Malik") and hasText("Not saved yet")
        compose.onNode(hasScrollToNodeAction() and hasAnyDescendant(hasText("Show archived tasks (2)"))).performScrollToNode(row)
        compose.onNode(row).assertIsDisplayed()
        compose.onNode(hasText("Old one") and hasText("Not saved yet")).assertDoesNotExist()
    }

    @Test fun aTaskThatWasOnlyLookedAtIsForgotten() {
        val store = kitchen()
        boards(store, ProjectPageState("kitchen"), 1_000.dp, 700.dp)
        tap(says("Open the board Main board · 1 task left"))
        tap(hasText("Call Malik"))
        appears(says("Title"))
        assertEquals(1L, store.tasks("kitchen").state.value.task?.saved?.id)
        tap(says("Open the board Design · 1 task left"))
        appears("Pick colours")
        compose.waitUntil(5_000) { store.tasks("kitchen").state.value.task == null }
    }

    @Test fun theNameOfTheOpenBoardIsNeverCutOff() {
        val long = "The kitchen, the hall and the stairs up to the first floor"
        computer.put("kitchen", Board("main", "Main board", tasks = listOf(Task(1, "Call Malik"))), Board("long", long))
        boards(kitchen(), ProjectPageState("kitchen"), width = 320.dp, text = 2f)
        tap(says("Open the board $long · No tasks yet"))
        appears(says("$long, No tasks yet"))
        val lines = mutableListOf<TextLayoutResult>()
        compose.onNode(hasText(long) and hasAnyAncestor(says("$long, No tasks yet")), useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(lines) }
        assertTrue(lines.single().lineCount > 2)
        assertFalse(lines.single().hasVisualOverflow)
    }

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

    @Test fun theGalleryIsAsItWasOnceTheItemBesideItIsClosed() {
        val items = (1..40).joinToString(",") {
            """{"id":"$it","title":"Plan $it","kind":"saved","updated_at_ms":1,"projects":["kitchen"],"origin":"kitchen","detail":"Document"}"""
        }
        desktop.onRead = { query ->
            when (query.textField("kind")) {
                "library" -> """{"projects":[{"id":"kitchen","name":"Kitchen","revision":1}],"items":[$items],"next_offset":null}"""
                "library_item" -> """{"text":"Words of a plan.","next_offset":null}"""
                else -> null
            }?.let { Json.parseToJsonElement(it).jsonObject }
        }
        val store = store()
        runBlocking(Dispatchers.Main) { store.pullConnection() }
        val state = StudioState().apply { open(StudioMode.Artifacts) }
        val made = mutableListOf<Make>()
        show {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                Box(Modifier.size(900.dp, 700.dp)) {
                    ProjectStudio(
                        store, state, disabled = false, back = {}, chat = {}, backToChat = {}, backToKnowledge = {}, computer = {},
                        onRunProjectCommand = { _, _ -> }, onStageProjectDraft = { _, _ -> }, make = { made += it },
                    )
                }
            }
        }
        val document = says(Make.Document.says)
        fun plan(number: Int) = hasText("Plan $number") and hasClickAction()
        appears(plan(1))
        val place = compose.onNode(document).assertIsDisplayed().getUnclippedBoundsInRoot()
        tap(plan(1))
        appears(says("Close"))
        compose.onNode(document).assertDoesNotExist()
        compose.onNode(plan(2)).assertIsDisplayed()
        tap(says("Close"))
        // Not under the search and the tabs, which float over the list.
        assertEquals(place, compose.onNode(document).getUnclippedBoundsInRoot())
        compose.onNode(document).performClick()
        assertEquals(listOf(Make.Document), made)

        compose.onNode(hasScrollToNodeAction()).performScrollToNode(plan(30))
        tap(plan(30))
        appears(says("Close"))
        tap(says("Close"))
        compose.onNode(plan(30)).assertIsDisplayed()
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

        // Its buttons stand in the order of the page, and the project's name leads to the top of that.
        val places = listOf("Boards in Kitchen", bar, "Artifacts in Kitchen").map { compose.onNodeWithContentDescription(it).getUnclippedBoundsInRoot().left }
        assertEquals(places.sorted(), places)
        tap(hasText("Kitchen") and hasClickAction())
        compose.onNodeWithContentDescription("Back to chat").assertIsDisplayed()
        compose.onNodeWithText("Boards").assertIsDisplayed()
        pressBack()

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
