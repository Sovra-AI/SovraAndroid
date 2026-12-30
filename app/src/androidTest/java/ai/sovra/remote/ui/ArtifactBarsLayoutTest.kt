package ai.sovra.remote.ui

import ai.sovra.remote.data.Appearance
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** The bars over an Artifacts page: nothing stays behind them, and they make way in a low window. */
class ArtifactBarsLayoutTest {
    @get:Rule val compose = createComposeRule()

    private val scroll = ScrollState(0)
    private var high by mutableStateOf(600.dp)

    private fun show(atBottom: Boolean) = compose.setContent {
        SovraTheme(Appearance.Light) {
            Box(Modifier.size(300.dp, high)) {
                PageUnderBar(
                    scroll,
                    toEdge = { if (atBottom) scroll.maxValue - scroll.value else scroll.value },
                    bar = { Box(Modifier.testTag("bar")) { FloatingBar { SearchBox("", {}, "Search") } } },
                    atBottom = atBottom,
                ) { room ->
                    Column(Modifier.fillMaxSize().verticalScroll(scroll).testTag("page").padding(room)) {
                        Box(Modifier.fillMaxWidth().height(40.dp).testTag("first"))
                        Box(Modifier.fillMaxWidth().height(2000.dp))
                        Box(Modifier.fillMaxWidth().height(40.dp).testTag("last"))
                    }
                }
            }
        }
    }

    private fun bounds(tag: String) = compose.onNodeWithTag(tag).getUnclippedBoundsInRoot()

    @Test
    fun theFirstLineRestsBelowTheBar() {
        show(atBottom = false)
        assertTrue(bounds("first").top >= bounds("bar").bottom)
    }

    @Test
    fun theLastLineScrollsClearOfABarAtTheBottomAlsoInALowWindow() {
        show(atBottom = true)
        for (height in listOf(600.dp, 120.dp)) {
            high = height
            compose.waitForIdle()
            compose.runOnIdle { runBlocking { scroll.scrollTo(scroll.maxValue) } }
            compose.waitForIdle()
            assertTrue("$height", bounds("last").bottom <= bounds("bar").top)
        }
    }

    @Test
    fun aLowWindowKeepsTheSearchBeingTypedInUntilThePersonReadsOn() {
        show(atBottom = false)
        compose.onNode(hasSetTextAction()).performClick()
        high = 120.dp
        compose.waitForIdle()
        compose.onNode(hasSetTextAction()).assertIsFocused().assertIsDisplayed()
        compose.onNodeWithTag("page").performTouchInput { swipeUp(bottom - 5f, top + 5f) }
        compose.onNodeWithTag("bar").assertIsNotDisplayed()
        compose.onNodeWithTag("page").performTouchInput { swipeDown(top + 5f, bottom - 5f) }
        compose.onNodeWithTag("bar").assertIsDisplayed()
    }
}
