package ai.sovra.remote.ui

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

/** How large Sovra speaks in an empty chat. What a size needs is measured on a device; the choice is made here. */
class EmptyChatSizeTest {
    private val needed = listOf(600.dp, 480.dp, 400.dp)

    @Test
    fun theLargestSizeThatFitsIsUsed() {
        fun chosen(room: Int) = largestThatFits(needed.size, room.dp) { needed[it] }
        assertEquals(0, chosen(700))
        assertEquals("just enough is enough", 0, chosen(600))
        assertEquals(1, chosen(599))
        assertEquals(2, chosen(479))
        assertEquals("nothing fits: the smallest, which scrolls", 2, chosen(120))
    }

    /** Measuring all the hints is slow, so a smaller size is measured only when it is needed. */
    @Test
    fun aSmallerSizeIsOnlyAskedForWhenALargerOneIsTooTall() {
        val asked = mutableListOf<Int>()
        largestThatFits(needed.size, 500.dp) { asked += it; needed[it] }
        assertEquals(listOf(0, 1), asked)
    }
}
