package ai.sovra.remote.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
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

    /** Every colour of words on every ground they are put on: at least 4.5:1, in both themes. */
    @Test
    fun wordsReadOnEverySurface() {
        for (theme in themes) {
            val words = mapOf("text" to theme.text, "secondary" to theme.secondaryText, "muted" to theme.mutedText, "link" to theme.link,
                "danger" to theme.danger, "success" to theme.success, "warning" to theme.warning)
            val grounds = mapOf("canvas" to theme.canvas, "surface" to theme.surface, "raised" to theme.hover, "side" to theme.side,
                "message box" to theme.composerBackground, "own message" to theme.userBubble)
            for ((ground, under) in grounds) for ((word, ink) in words) {
                reads("$word on $ground", theme, ink, under)
            }
            // A chosen row is tinted: what is on it still reads.
            for (under in listOf(theme.canvas, theme.surface)) {
                val chosen = theme.selection.compositeOver(under)
                reads("text on a chosen row", theme, theme.text, chosen)
                reads("link on a chosen row", theme, theme.link, chosen)
                reads("secondary on a chosen row", theme, theme.secondaryText, chosen)
            }
            reads("code", theme, theme.text, theme.codeBackground)
        }
    }

    @Test
    fun whatSovraSaysAndEveryFilledButtonReads() {
        for (theme in themes) {
            reads("what Sovra says", theme, theme.speechText, theme.speech)
            // Try it is the bubble's two colours the other way round.
            reads("Try it", theme, theme.speech, theme.speechText)
            reads("Send", theme, theme.sendReadyForeground, theme.sendReadyBackground)
            reads("Stop", theme, Color.White, theme.stopBackground)
            reads("a count", theme, theme.primaryForeground, theme.primary)
            for (under in listOf(theme.canvas, theme.surface)) {
                reads("a dangerous button", theme, theme.danger, theme.removedBackground.compositeOver(under))
                reads("an added line", theme, theme.addedText, theme.addedBackground.compositeOver(under))
                reads("a removed line", theme, theme.removedText, theme.removedBackground.compositeOver(under))
            }
        }
    }

    /** A thing with a ground is told from what is behind it by that ground alone. */
    @Test
    fun surfacesDifferInTone() {
        for (theme in themes) {
            val steps = listOf(theme.canvas, theme.surface, theme.hover).map { it.luminance() }
            assertEquals("each step goes the same way, dark ${theme.dark}", if (theme.dark) steps.sorted() else steps.sortedDescending(), steps)
            assertEquals(3, steps.distinct().size)
            assertEquals("no line is drawn round a surface", 0f, theme.hairline.alpha, 0f)
        }
    }

    /** What a box to type in and a button can stand on: the page, a card, a card in a card, a wide window's side, a notice. */
    private fun grounds(theme: Palette) = mapOf(
        "page" to theme.canvas, "card" to theme.surface, "raised card" to theme.hover, "side" to theme.side, "code" to theme.codeBackground,
        "notice" to theme.warning.copy(alpha = if (theme.dark) 0.14f else 0.10f).compositeOver(theme.canvas),
    )

    /** In a card of its own tone a box to type in would be plain words without its edge. */
    @Test
    fun theEdgeOfABoxToTypeInIsSeenOnEveryGround() {
        for (theme in themes) for ((name, under) in grounds(theme) + ("inside of the box" to theme.surface)) {
            val ratio = contrast(theme.controlBorder, under)
            assertTrue("edge on $name, dark ${theme.dark}: $ratio", ratio >= 3f)
        }
    }

    /** A button that is not the main one differs from whatever is behind it, by as much as a card does from the page. */
    @Test
    fun aQuietButtonDiffersFromWhatIsBehindIt() {
        for (theme in themes) for ((name, under) in grounds(theme)) {
            val button = theme.buttonGround.compositeOver(under)
            val step = contrast(button, under)
            assertTrue("button on $name, dark ${theme.dark}: $step", step >= contrast(theme.surface, theme.canvas) && step >= 1.1f)
            reads("a quiet button on $name", theme, theme.text, button)
            reads("a choice that is not taken on $name", theme, theme.secondaryText, button)
        }
    }

    private fun reads(what: String, theme: Palette, ink: Color, ground: Color) {
        val ratio = contrast(ink, ground)
        assertTrue("$what, dark ${theme.dark}: $ratio", ratio >= 4.5f)
    }
}
