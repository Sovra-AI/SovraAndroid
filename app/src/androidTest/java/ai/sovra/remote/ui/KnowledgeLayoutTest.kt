package ai.sovra.remote.ui

import ai.sovra.remote.MainActivity
import ai.sovra.remote.data.Appearance
import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.data.SavedDesktop
import ai.sovra.remote.data.Storage
import ai.sovra.remote.protocol.DetailChat
import ai.sovra.remote.protocol.FakeDesktop
import ai.sovra.remote.protocol.KNOWLEDGE_UNSUPPORTED
import ai.sovra.remote.protocol.KnowledgeComputer
import ai.sovra.remote.protocol.desktopAddress
import ai.sovra.remote.protocol.flag
import ai.sovra.remote.protocol.textField
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Knowledge on a screen: what stands where, where Back leads, and that no written word is lost. */
@RunWith(AndroidJUnit4::class)
class KnowledgeLayoutTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private val name = "knowledge-${UUID.randomUUID()}"
    private val computer = KnowledgeComputer.lived()
    private val desktop = FakeDesktop().apply { paired = true; onRead = computer::answer }
    private val places = KnowledgePlaces().apply { start() }
    private var store: RemoteStore? = null
    private var left = 0
    private var opened = 0
    private val chats = mutableListOf<DetailChat>()

    private fun store(): RemoteStore {
        val context = object : ContextWrapper(compose.activity) {
            override fun getSharedPreferences(ignored: String, mode: Int) = super.getSharedPreferences(name, mode)
        }
        val storage = Storage(context)
        assertTrue(storage.saveDesktop(SavedDesktop(desktopAddress, "Knowledge test", 1)))
        return runBlocking(Dispatchers.Main) { RemoteStore(storage) { desktop.transport() } }.also { store = it }
    }

    @After fun tearDown() {
        compose.runOnUiThread { compose.activity.setContent {}; store?.stopLive() }
        compose.activity.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear().commit()
    }

    /** A tablet's width on a phone too: only the places of things are looked at, not their looks. */
    private fun show(
        store: RemoteStore, width: Dp = 360.dp, height: Dp = 640.dp, text: Float = 1f, look: Appearance = Appearance.Light, whyNot: String? = null,
    ) {
        compose.runOnUiThread {
            compose.activity.setContent {
                val own = LocalDensity.current.density
                CompositionLocalProvider(LocalDensity provides Density(if (width >= PROJECT_SPLIT_WIDTH) 1f else own, text)) {
                    SovraTheme(look) {
                        Box(Modifier.size(width, height)) {
                            KnowledgePages(store, KnowledgeUse(store.knowledge, places, true, whyNot, { left++ }, { opened++ }, { chats += it }, {}))
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun appears(text: String) = appears(hasText(text))
    private fun appears(what: SemanticsMatcher) = compose.waitUntil(15_000) { compose.onAllNodes(what).fetchSemanticsNodes().isNotEmpty() }
    private fun gone(text: String) = compose.waitUntil(15_000) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isEmpty() }
    private fun tap(what: SemanticsMatcher) {
        appears(what)
        compose.onAllNodes(what).onFirst().performClick()
        compose.waitForIdle()
    }
    private fun tap(text: String) = tap(hasText(text) and hasClickAction())
    private fun scrollTo(text: String) = compose.onAllNodes(hasScrollToNodeAction()).onFirst().performScrollToNode(hasText(text))
    private fun pressBack() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }
    private val search get() = compose.onNodeWithContentDescription(SEARCH_EVERYTHING)

    @Test fun everyPartCanBeReachedOnASmallPhoneWithTheLargestText() {
        show(store(), width = 320.dp, height = 568.dp, text = 2f, look = Appearance.Dark)
        appears("2 things Sovra noticed")
        for (words in listOf("About you", "Folders", "Letters", "People", "Mia Ito", "Map", "How things connect")) {
            scrollTo(words)
            compose.onNodeWithText(words).assertIsDisplayed()
        }
        compose.onNode(hasText("How things connect") and hasClickAction()).assertHeightIsAtLeast(Layout.control)
    }

    @Test fun theSearchBoxStaysTheOneThatIsTypedInWhileResultsTakeThePlaceOfThePage() {
        show(store())
        appears("About you")
        search.performClick()
        search.performTextInput("mia")
        appears("Best match")
        search.assertIsFocused().assertTextContains("mia")
        compose.onNodeWithText("2 things Sovra noticed").assertDoesNotExist()
        // On a narrow phone this one is beyond the edge.
        compose.onNodeWithContentDescription("Saved work").performScrollTo()
        tap(hasContentDescription("Saved work"))
        appears("Birthday plan")
        gone("contacts.md")
        search.performTextReplacement("zzz")
        appears("No match for “zzz” in Saved work.")
        tap("Show everything")
        appears("No match for “zzz”. Try another word, or fewer of them.")
        tap(hasContentDescription("Clear search"))
        appears("2 things Sovra noticed")
    }

    @Test fun aCorrectionOutlivesAScreenMadeAnewAndCancelAsks() {
        val store = store()
        show(store)
        tap("The dentist is Dr Lowe")
        tap("Correct")
        compose.onNodeWithContentDescription("What this should say").performTextReplacement("The dentist is Dr Marsh")
        compose.activityRule.scenario.recreate()
        show(store, width = 400.dp, height = 700.dp)
        appears("The dentist is Dr Marsh")
        tap("Cancel")
        appears("Discard what you wrote?")
        tap("Keep writing")
        pressBack()
        // It waits on the first page, in plain sight.
        appears("Not saved yet")
        tap(hasText("The dentist is Dr Marsh") and hasClickAction())
        tap("Save correction")
        appears("Saved as a new version.")
        scrollTo("What it said before")
        assertEquals(listOf("correct"), computer.done)
    }

    @Test fun theChatADetailComesFromIsOpenedWithItsProject() {
        computer.chatProject = "kitchen"
        show(store())
        tap("The dentist is Dr Lowe")
        appears("Dinner on Friday")
        scrollTo("Dinner on Friday")
        tap("Dinner on Friday")
        assertEquals(listOf(DetailChat("chat-1", "Dinner on Friday", "kitchen")), chats)
        // The page moves only once the chat has opened.
        appears("Saved detail")
    }

    @Test fun anOldVersionIsShownAsItWasWithTheWayToWhatItSaysNow() {
        computer.correct("tea", "Drinks green tea")
        show(store())
        tap(hasContentDescription("See all 4, About you"))
        appears("Drinks green tea")
        tap(hasContentDescription("More choices"))
        tap("Also show what was corrected or removed")
        tap("Drinks tea without milk")
        // Before the answer is there nothing could be corrected either.
        appears("See what it says now")
        compose.onNodeWithText("Correct").assertDoesNotExist()
        tap("See what it says now")
        appears("Correct")
        pressBack()
        appears("See what it says now")
    }

    @Test fun wordsForADetailThatChangedStandUnderWhatItSaysNow() {
        show(store())
        tap("The dentist is Dr Lowe")
        tap("Correct")
        compose.onNodeWithContentDescription("What this should say").performTextReplacement("The dentist is Dr Marsh")
        computer.correct("dentist", "The dentist is Dr Hale")
        tap("Save correction")
        tap("Read it again")
        appears(SAYS_NOW)
        compose.onNodeWithText("The dentist is Dr Hale").assertIsDisplayed()
        appears("The dentist is Dr Marsh")
        tap("Save correction")
        appears("Saved as a new version.")
        assertEquals("The dentist is Dr Marsh", computer.details.last().text)
    }

    @Test fun removingAsksFirstAndSaysWhatStays() {
        show(store())
        tap("The dentist is Dr Lowe")
        tap("Remove")
        appears("Remove this detail?")
        compose.onNodeWithText(REMOVE_SAYS, substring = true).assertIsDisplayed()
        tap("Keep it")
        assertTrue(computer.changes.isEmpty())
        tap("Remove")
        compose.onAllNodes(hasText("Remove") and hasClickAction()).let { it[it.fetchSemanticsNodes().lastIndex] }.performClick()
        appears("Sovra no longer uses this. The words and the chat stay on your computer.")
        gone("The dentist is Dr Lowe")
        assertEquals(listOf("remove"), computer.done)
    }

    @Test fun withRoomTheListStandsBesideWhatIsOpen() {
        show(store(), width = 900.dp, height = 700.dp)
        tap("The dentist is Dr Lowe")
        appears(hasContentDescription("Close details"))
        compose.onNodeWithText("Folders").assertIsDisplayed()
        compose.onNodeWithText("Saved detail").assertIsDisplayed()
        // The two pages themselves, not the words on them. At this width one dp is one pixel.
        val pages = compose.onAllNodes(hasScrollToNodeAction()).fetchSemanticsNodes().map { it.boundsInRoot }.sortedBy { it.left }
        assertEquals(2, pages.size)
        assertTrue("$pages: beside, with the gap between them", pages[0].right + PROJECT_GUTTER.value <= pages[1].left)
        // Back closes the detail first. Folding in between changes nothing.
        show(checkNotNull(store), width = 360.dp, height = 640.dp)
        appears(hasContentDescription("Back to Knowledge"))
        pressBack()
        appears("2 things Sovra noticed")
        assertEquals(0, left)
        pressBack()
        assertEquals(1, left)
    }

    @Test fun aYesIsSavedOnceAndTheLineIsGone() {
        show(store())
        tap("Have a look")
        appears(YES_OR_NO)
        tap(hasContentDescription("Yes, save: Mia works at The Print Room"))
        gone("Mia works at The Print Room")
        tap(hasContentDescription("No, leave out: Sam moved to Leeds"))
        appears(nothingYet(ai.sovra.remote.protocol.KnowledgePart.Waiting))
        assertEquals(listOf("w1" to true, "w2" to false), computer.changes.map { it.textField("id") to it.flag("yes") })
    }

    @Test fun somethingNewCanBeWrittenAtOnce() {
        show(store())
        tap(hasContentDescription("Add"))
        tap(TELL_SOVRA)
        val box = compose.onNodeWithContentDescription(TELL_OR_CORRECT)
        box.assertIsFocused().performTextInput("Likes jazz")
        tap("Save")
        appears("Saved.")
        appears("Likes jazz")
        assertEquals(listOf("remember"), computer.done)
    }

    @Test fun wordsForWhatWasRemovedBecomeANewDetailThatIsShown() {
        show(store())
        tap("The dentist is Dr Lowe")
        tap("Correct")
        compose.onNodeWithContentDescription("What this should say").performTextReplacement("The dentist is Dr Marsh")
        computer.remove("dentist")
        tap("Save correction")
        tap("Read it again")
        tap("Save as something new")
        appears("Saved.")
        appears("The dentist is Dr Marsh")
        // It is the new one that is open: it can be corrected, and nothing on it is past.
        appears("Correct")
        compose.onNodeWithText("No longer used", substring = true).assertDoesNotExist()
    }

    @Test fun whoeverComesBackToTheAppSeesWhatIsSoNow() {
        show(store())
        appears("The dentist is Dr Lowe")
        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        computer.detail("jazz", "Likes jazz")
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        appears("Likes jazz")
    }

    @Test fun withoutSovrasWindowWhatNeedsItRestsAndSaysWhy() {
        show(store(), whyNot = WINDOW_NEEDED)
        tap("The dentist is Dr Lowe")
        appears("Dinner on Friday")
        scrollTo("Dinner on Friday")
        compose.onNode(hasText("Dinner on Friday")).assertIsNotEnabled()
        scrollTo(WINDOW_NEEDED)
        compose.onNodeWithText(WINDOW_NEEDED).assertIsDisplayed()
        // Everything that the phone does by itself goes on.
        scrollTo("Correct")
        tap("Correct")
        appears(hasContentDescription("What this should say"))
        assertTrue(chats.isEmpty())
    }

    @Test fun anOlderComputerLeadsToItsOwnPage() {
        desktop.onRead = { if (it.textField("kind")?.startsWith("knowledge") == true) throw FakeDesktop.Refusal("invalid_request", "Unknown") else null }
        show(store())
        appears(KNOWLEDGE_UNSUPPORTED)
        tap(OPEN_ON_COMPUTER)
        assertEquals(1, opened)
        pressBack()
        assertEquals(1, left)
    }

    @Test fun aSwitchThatCannotBeTurnedHereIsNotOffered() {
        computer.canSwitch = false
        show(store())
        appears("About you")
        tap(hasContentDescription("See all 4, About you"))
        appears(REMEMBER_SWITCH)
        compose.onNode(hasText(REMEMBER_SWITCH)).assertIsNotEnabled()
    }
}
