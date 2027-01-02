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
        }
    }

    /** A row that waits for the computer can still be read. */
    @Test
    fun whatWaitsForTheComputerIsStillRead() {
        for (theme in themes) for ((ground, under) in mapOf("canvas" to theme.canvas, "the open row" to theme.selection.compositeOver(theme.canvas))) {
            val inks = mapOf("a name" to theme.text, "a quiet line" to theme.secondaryText, "a warning" to theme.warning)
            for ((word, ink) in inks) {
                val least = if (ink == theme.text) 4.5f else 3f
                val ratio = contrast(ink.copy(alpha = WAITING).compositeOver(under), under)
                assertTrue("$word on $ground, dark ${theme.dark}: $ratio", ratio >= least)
            }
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
            // The other end of the main button's gradient.
            reads("the main button", theme, theme.primaryForeground, Color(0xFF5566E6))
            reads("a send button that waits", theme, theme.mutedText, theme.hover)
            // Dialogs and sheets are cards. On the raised tone the red would be too faint, so no red button stands there.
            for (under in listOf(theme.canvas, theme.surface)) reads("a dangerous button", theme, theme.danger, theme.removedBackground.compositeOver(under))
        }
    }

    /**
     * Small coloured words on a tint of a colour, and everything on a chosen row. Each pair here is
     * one that the app draws: on a stronger tone, or on a tint over a raised card, some colours are
     * under 4.5:1. A new place for them belongs in this list first.
     */
    @Test
    fun wordsReadOnEveryTintTheyArePutOn() {
        for (theme in themes) {
            fun tint(ink: Color, dark: Float, light: Float, under: Color) = ink.copy(alpha = if (theme.dark) dark else light).compositeOver(under)
            val tones = mapOf("text" to theme.text, "secondary" to theme.secondaryText, "muted" to theme.mutedText, "link" to theme.link,
                "danger" to theme.danger, "success" to theme.success, "warning" to theme.warning)
            fun all(what: String, ground: Color, vararg inks: String) = inks.forEach { reads("$it on $what", theme, tones.getValue(it), ground) }

            for (under in listOf(theme.canvas, theme.surface)) {
                val chosen = theme.selection.compositeOver(under)
                all("a chosen row", chosen, *tones.keys.toTypedArray())
                all("a badge in a chosen row", theme.selection.compositeOver(chosen), "link")
            }
            // The answers of a question and the lists in More in Code are raised.
            all("a chosen answer", theme.selection.compositeOver(theme.hover), "text", "secondary", "link")

            for (ink in listOf(theme.link, theme.success, theme.warning, theme.danger)) {
                all("a notice", tint(ink, 0.14f, 0.09f, theme.canvas), "text", "secondary")
            }
            // On a project's page, and beside its list in the pane where an item is read.
            for (ink in listOf(theme.link, theme.success, theme.warning, theme.danger)) for (under in listOf(theme.canvas, theme.surface)) {
                all("a project's note with its way out", tint(ink, 0.14f, 0.09f, under), "text", "link")
            }
            all("a step that asks", tint(theme.warning, 0.14f, 0.10f, theme.canvas), "text", "secondary", "link", "warning", "danger")
            all("a message that is held", tint(theme.warning, 0.14f, 0.09f, theme.surface), "text", "secondary", "link", "warning")
            all("the sign that you are needed", tint(theme.warning, 0.16f, 0.10f, theme.surface), "warning")
            all("the state of a skill that is ready", tint(theme.success, 0.14f, 0.14f, theme.surface), "success")
            all("the state of a skill to set up", tint(theme.warning, 0.14f, 0.14f, theme.surface), "warning")
            all("the state of a skill that failed", theme.removedBackground.compositeOver(theme.surface), "danger")
            for (ink in listOf("link", "secondary", "warning")) {
                all("the state of a message in line", tint(tones.getValue(ink), 0.22f, 0.14f, theme.surface), ink)
            }
            all("a place", theme.hover.copy(alpha = 0.55f).compositeOver(theme.surface), "text", "secondary", "link")
            all("a quote", theme.surface.copy(alpha = 0.65f).compositeOver(theme.canvas), "secondary")
        }
    }

    /** A veil of the warning colour is a dusty pink in the light theme. What waits for an OK stands on amber in both. */
    @Test
    fun whatWaitsForAnOkStandsOnAmber() {
        for (theme in themes) {
            val ground = theme.warningGround
            assertEquals(1f, ground.alpha, 0f)
            val hue = 60f * (ground.green - ground.blue) / (ground.red - ground.blue)
            assertTrue("hue $hue, dark ${theme.dark}", ground.red > ground.green && hue in 33f..45f)
            for (ink in listOf(theme.text, theme.secondaryText, theme.mutedText, theme.link, theme.success, theme.warning, theme.danger)) {
                reads("words on what waits", theme, ink, ground)
            }
        }
    }

    @Test
    fun codeAndItsChangesRead() {
        for (theme in themes) {
            val code = theme.codeBackground
            reads("code", theme, theme.text, code)
            reads("what a command printed", theme, theme.secondaryText, code)
            reads("an added line", theme, theme.addedText, theme.addedBackground.compositeOver(code))
            reads("a removed line", theme, theme.removedText, theme.removedBackground.compositeOver(code))
            for (share in listOf(0.5f, 0.55f, 0.7f)) {
                val head = theme.hover.copy(alpha = share).compositeOver(code)
                for (ink in listOf(theme.secondaryText, theme.mutedText, theme.success, theme.addedText, theme.removedText)) reads("the line above code", theme, ink, head)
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
        }
    }

    /** What a box to type in and a button can stand on: the page, a card, a card in a card, a wide window's side, a notice. */
    private fun grounds(theme: Palette) = mapOf(
        "page" to theme.canvas, "card" to theme.surface, "raised card" to theme.hover, "side" to theme.side, "code" to theme.codeBackground,
        "notice" to theme.warning.copy(alpha = if (theme.dark) 0.14f else 0.10f).compositeOver(theme.canvas), "what waits" to theme.warningGround,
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
