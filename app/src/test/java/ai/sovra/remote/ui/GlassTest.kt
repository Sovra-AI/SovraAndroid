package ai.sovra.remote.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Glass stays readable whatever runs under it, and is only see-through where the phone and the person allow it. */
class GlassTest {
    private val themes = listOf(DarkPalette, LightPalette)

    private fun contrast(one: Color, other: Color): Float {
        val (light, dark) = listOf(one.luminance(), other.luminance()).sortedDescending()
        return (light + 0.05f) / (dark + 0.05f)
    }

    /**
     * What can be behind the glass. A white and a black photo are the two ends: blurring only mixes
     * colours, and the tint moves every colour the same way, so all others give a ground between
     * these two. The rest is what Chat really puts there.
     */
    private fun behind(p: Palette) = mapOf(
        "a white photo" to Color.White, "a black photo" to Color.Black, "a red photo" to Color.Red, "a yellow photo" to Color.Yellow,
        "the page" to p.canvas, "a card" to p.surface, "the person's bubble" to p.userBubble, "Sovra's bubble" to p.speech,
        "the violet end of the main button" to p.primary, "its blue end" to Color(0xFF5566E6), "large words" to p.text, "coloured words" to p.link,
    )

    private fun grounds(p: Palette, tint: Color = p.glass) = behind(p).mapValues { tint.compositeOver(it.value) }

    @Test
    fun wordsOnGlassReadOverEverythingThatCanBeBehindIt() {
        for (p in themes) for ((what, glass) in grounds(p)) {
            for ((ink, colour) in mapOf("words" to p.text, "quiet words" to p.glassQuiet, "what to press" to p.glassLink)) {
                atLeast(4.5f, "$ink over $what", p, colour, glass)
            }
            // A quiet button on the glass, such as Help, and the chosen skill or tab.
            atLeast(4.5f, "a button's words over $what", p, p.text, p.buttonGround.compositeOver(glass))
            val chosen = p.selection.compositeOver(glass)
            atLeast(4.5f, "chosen words over $what", p, p.text, chosen)
            atLeast(3f, "the sign of the chosen tab over $what", p, p.glassLink, chosen)
            atLeast(3f, "a quiet sign in it over $what", p, p.glassQuiet, chosen)
        }
    }

    /** Its darkest or lightest violet, whichever is further from the ground. All of it is as clear as on a solid button. */
    @Test
    fun theBirdIsSeenOnGlass() {
        for (p in themes) for ((what, glass) in grounds(p)) {
            val halo = p.surface.copy(alpha = 0.8f).compositeOver(glass)
            assertTrue("the bird over $what, dark ${p.dark}", p.bird.maxOf { contrast(it, halo) } >= 3f)
            for (violet in p.bird) {
                assertTrue("the bird over $what, dark ${p.dark}", contrast(violet, halo) >= contrast(violet, p.surface) * 0.75f)
            }
        }
    }

    /** No more tint than the words need: a little less, and some of them can no longer be read. */
    @Test
    fun glassIsAsSeeThroughAsItsWordsAllow() {
        for (p in themes) {
            val less = grounds(p, p.glass.copy(alpha = p.glass.alpha - 0.05f))
            val worst = less.values.minOf { ground ->
                minOf(contrast(p.glassQuiet, ground), contrast(p.glassLink, ground), contrast(p.text, p.buttonGround.compositeOver(ground)))
            }
            assertTrue("dark ${p.dark}: $worst", worst < 4.5f)
        }
    }

    /** So a button that floats does not change its look where nothing is behind it, nor when battery saver starts. */
    @Test
    fun overTheBarePageGlassIsTheSolidSurface() {
        for (p in themes) {
            val glass = p.glass.compositeOver(p.canvas)
            for ((one, other) in listOf(glass.red to p.surface.red, glass.green to p.surface.green, glass.blue to p.surface.blue)) {
                assertTrue("dark ${p.dark}: $glass", abs(one - other) <= 1.5f / 255f)
            }
        }
    }

    @Test
    fun theSolidVersionReadsToo() {
        for (p in themes) for (colour in listOf(p.text, p.glassQuiet, p.glassLink)) atLeast(4.5f, "words on solid", p, colour, p.surface)
    }

    @Test
    fun onlySeeThroughWhereThePhoneCanAndThePersonDoesNotMind() {
        fun blurs(android: Int = 36, blurs: Boolean = true, littleMemory: Boolean = false, moreContrast: Boolean = false) =
            glassMayBlur(android, blurs, littleMemory, moreContrast)
        assertTrue(blurs(android = 31))
        assertTrue(blurs(android = 37))
        assertFalse("Android 11 and older cannot", blurs(android = 30))
        assertFalse("battery saver, a slow graphics chip or the person's own setting", blurs(blurs = false))
        assertFalse("a phone with little memory", blurs(littleMemory = true))
        assertFalse("text of high contrast", blurs(moreContrast = true))
    }

    @Test
    fun withoutAWordFromThePhoneGlassIsSolid() = assertEquals(false, GlassPages().blurs)

    private fun atLeast(ratio: Float, what: String, p: Palette, ink: Color, ground: Color) {
        val found = contrast(ink, ground)
        assertTrue("$what, dark ${p.dark}: $found", found >= ratio)
    }
}
