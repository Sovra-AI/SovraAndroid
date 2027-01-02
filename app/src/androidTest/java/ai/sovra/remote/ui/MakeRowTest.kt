package ai.sovra.remote.ui

import ai.sovra.remote.data.Appearance
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test

class MakeRowTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun everythingToMakeIsReachedAndReadsToItsEnd() {
        val made = mutableListOf<Make>()
        var enabled by mutableStateOf(true)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 2f)) {
                SovraTheme(Appearance.Light) { Box(Modifier.width(320.dp)) { MakeRow(enabled) { made += it } } }
            }
        }
        for (make in Make.entries) {
            compose.onNodeWithContentDescription(make.says).performScrollTo()
                .assertHeightIsAtLeast(Layout.control).assertWidthIsAtLeast(Layout.control).performClick()
            val layouts = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(make.label, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            assertFalse("${make.label} is shortened", layouts.single().isLineEllipsized(0))
        }
        assertEquals(Make.entries.toList(), made)
        compose.runOnUiThread { enabled = false }
        compose.onNodeWithContentDescription(Make.Other.says).assertIsNotEnabled()
    }
}
