package ai.sovra.remote.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When the words of a heading row stand under its buttons and the bird instead of between them. */
class HeadingTest {
    @Test
    fun aWordThatDoesNotFitBesideTheButtonsGoesUnderThem() {
        assertFalse(goesUnder(word = 120, whole = 120, beside = 120, lines = Int.MAX_VALUE))
        assertTrue(goesUnder(word = 121, whole = 121, beside = 120, lines = Int.MAX_VALUE))
        assertFalse(goesUnder(word = 120, whole = 120, beside = 120, lines = 2))
        assertTrue(goesUnder(word = 121, whole = 121, beside = 120, lines = 2))
    }

    @Test
    fun aTitleOfTheAppMayTakeAsManyLinesAsItNeeds() {
        assertFalse(goesUnder(word = 80, whole = 2_000, beside = 120, lines = Int.MAX_VALUE))
    }

    @Test
    fun aLongNameGoesUnderBeforeItIsCutShort() {
        assertFalse(goesUnder(word = 60, whole = 180, beside = 120, lines = 2))
        assertTrue(goesUnder(word = 60, whole = 181, beside = 120, lines = 2))
    }

    /** Lays [words] out as text does, and counts the lines. */
    private fun linesOf(words: List<Int>, width: Int): Int {
        var lines = 1
        var used = 0
        for (word in words) {
            if (used > 0 && used + SPACE + word > width) {
                lines++
                used = 0
            }
            used += if (used == 0) word else SPACE + word
        }
        return lines
    }

    @Test
    fun aNameThatStaysBesideTheButtonsIsAlwaysWhole() {
        val names = listOf(listOf(70), listOf(20, 60, 30), listOf(60, 60, 60), listOf(10, 90, 10, 40), listOf(33, 33, 33, 33, 33), listOf(100, 5, 100, 5))
        for (words in names) for (beside in 20..500) {
            val whole = words.sum() + SPACE * (words.size - 1)
            if (!goesUnder(words.max(), whole, beside, 2)) assertTrue("$words in $beside", linesOf(words, beside) <= 2)
        }
    }

    private companion object {
        const val SPACE = 6
    }
}
