package ai.sovra.remote.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** A conversation stays on its newest content, and leaves a reader who scrolled up alone. */
class FollowEndLayoutTest {
    @get:Rule val compose = createComposeRule()

    private var messages by mutableStateOf(List(40) { "Message $it" })
    private var chat by mutableStateOf("first")
    private var height by mutableStateOf(320)
    private lateinit var list: LazyListState
    private lateinit var follow: FollowEnd

    private fun show() {
        compose.setContent {
            list = rememberLazyListState()
            follow = rememberFollowEnd(list, chat)
            LazyColumn(Modifier.fillMaxWidth().requiredHeight(height.dp).nestedScroll(follow).testTag("talk"), state = list) {
                items(messages.size, key = { it }) { BasicText(messages[it], Modifier.fillMaxWidth().padding(12.dp)) }
            }
        }
        compose.waitForIdle()
    }

    private fun growLast() {
        messages = messages.dropLast(1) + (messages.last() + "\nanother line".repeat(30))
        compose.waitForIdle()
    }

    private fun atEnd() = compose.runOnIdle { !list.canScrollForward }

    private fun place() = compose.runOnIdle { list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset }

    private fun swipeToEnd() {
        repeat(40) {
            if (atEnd()) return
            compose.onNodeWithTag("talk").performTouchInput { swipeUp() }
            compose.waitForIdle()
        }
    }

    @Test fun opensOnTheNewestMessage() {
        show()
        assertTrue("A conversation must open at its end", atEnd())
    }

    @Test fun followsWhenTheLastMessageGrowsAndWhenOneArrives() {
        show()
        growLast()
        assertTrue("The end of a growing answer must stay in view", atEnd())
        growLast()
        assertTrue("Even once the answer is taller than the screen", atEnd())
        messages = messages + "A new message"
        compose.waitForIdle()
        assertTrue("A new message must be shown", atEnd())
    }

    @Test fun followsWhenTheKeyboardOrACardTakesRoom() {
        show()
        height = 140
        compose.waitForIdle()
        assertTrue("With less room the newest message must still be in view", atEnd())
    }

    @Test fun leavesAReaderWhoScrolledUpWhereTheyAreThenFollowsAgainAtTheEnd() {
        show()
        compose.onNodeWithTag("talk").performTouchInput { swipeDown() }
        compose.waitForIdle()
        assertFalse("The swipe must have moved the list up", atEnd())
        assertFalse(compose.runOnIdle { follow.following })
        val reading = place()
        growLast()
        messages = messages + "A new message"
        compose.waitForIdle()
        assertEquals("New content must not move a reader who scrolled up", reading, place())

        swipeToEnd()
        assertTrue("The reader must be able to get back to the end", atEnd())
        assertTrue(compose.runOnIdle { follow.following })
        growLast()
        assertTrue("Back at the end, the conversation is followed again", atEnd())
    }

    @Test fun leavesAScreenReaderUserWhoScrolledUpWhereTheyAre() {
        show()
        // TalkBack scrolls through this action, not through touch.
        compose.onNodeWithTag("talk").performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, -600f) }
        compose.waitForIdle()
        assertFalse("The action must have moved the list up", atEnd())
        val reading = place()
        growLast()
        assertEquals("New content must not move a screen reader user who scrolled up", reading, place())
    }

    @Test fun sendingAMessageAndOpeningAnotherConversationGoToTheEnd() {
        show()
        compose.onNodeWithTag("talk").performTouchInput { swipeDown() }
        compose.waitForIdle()
        assertFalse(atEnd())
        compose.runOnIdle { follow.resume() }
        compose.waitForIdle()
        assertTrue("Your own message must be shown wherever you were reading", atEnd())

        compose.onNodeWithTag("talk").performTouchInput { swipeDown() }
        compose.waitForIdle()
        assertFalse(atEnd())
        chat = "second"
        compose.waitForIdle()
        assertTrue("Another conversation must open at its end", atEnd())
    }

    @Test fun textWhoseNewestLinesAreLastOpensAndStaysAtItsEnd() {
        var lines by mutableStateOf(List(60) { "line $it" })
        lateinit var scroll: ScrollState
        compose.setContent {
            scroll = rememberEndScroll()
            Column(Modifier.fillMaxWidth().requiredHeight(120.dp).verticalScroll(scroll).testTag("log")) {
                lines.forEach { BasicText(it) }
            }
        }
        compose.waitForIdle()
        assertTrue("A log must open on its newest lines", compose.runOnIdle { scroll.maxValue > 0 && scroll.value == scroll.maxValue })
        lines = lines + List(20) { "newer line $it" }
        compose.waitForIdle()
        assertTrue("New lines must stay in view", compose.runOnIdle { scroll.value == scroll.maxValue })

        compose.onNodeWithTag("log").performTouchInput { swipeDown() }
        compose.waitForIdle()
        val reading = compose.runOnIdle { scroll.value }
        assertTrue("The swipe must have moved the log up", reading < compose.runOnIdle { scroll.maxValue })
        lines = lines + List(20) { "newest line $it" }
        compose.waitForIdle()
        assertEquals("New lines must not move a reader who scrolled up", reading, compose.runOnIdle { scroll.value })
    }
}
