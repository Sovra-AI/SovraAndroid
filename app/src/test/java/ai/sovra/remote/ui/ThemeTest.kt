package ai.sovra.remote.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Colours that must stay readable, in both themes. */
class ThemeTest {
    private val themes = listOf(DarkPalette, LightPalette)

    /** WCAG contrast of two opaque colours. */
    private fun contrast(one: Color, other: Color): Float {
        val (light, dark) = listOf(one.luminance(), other.luminance()).sortedDescending()
        return (light + 0.05f) / (dark + 0.05f)
    }

    @Test
    fun everyTileInkReadsOnItsOwnFill() {
        for (theme in themes) {
            assertEquals(7, theme.tiles.size)
            theme.tiles.forEachIndexed { index, tile ->
                assertEquals("tile $index is opaque", 1f, tile.fill.alpha, 0f)
                val ratio = contrast(tile.ink, tile.fill)
                assertTrue("tile $index, dark ${theme.dark}: $ratio", ratio >= 4.5f)
            }
        }
    }

    @Test
    fun theFirstTileIsVioletAndTheLastIsNeutral() {
        // The order is shared with the desktop and the iPhone app.
        assertEquals(0xFF6D28D9.toInt(), LightPalette.tiles.first().ink.toArgb())
        assertEquals(0xFFCBD5E1.toInt(), DarkPalette.tiles.last().ink.toArgb())
        // 13% violet over white, and 20% over the dark canvas.
        assertEquals(0xFFEEE5FD.toInt(), LightPalette.tiles.first().fill.toArgb())
        assertEquals(0xFF281943.toInt(), DarkPalette.tiles.first().fill.toArgb())
    }
}
