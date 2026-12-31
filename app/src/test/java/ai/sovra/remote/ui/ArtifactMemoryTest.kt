package ai.sovra.remote.ui

import ai.sovra.remote.protocol.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ArtifactMemoryTest {
    private fun item(id: String, updated: Long = 1) =
        LibraryItem(id, "Title", LibraryKind.Saved, updated, listOf("p"), "p", "Document")
    private val hello = ok(LibraryText("Hello", null))

    @Test fun previewsAreReadTwoAtATimeAndOnce() = runTest {
        val previews = PreviewLoader()
        val gate = CompletableDeferred<Unit>()
        var asked = 0
        repeat(5) { n -> launch { previews.load(item("$n")) { asked++; gate.await(); hello } } }
        runCurrent()
        assertEquals(2, asked)
        gate.complete(Unit)
        runCurrent()
        assertEquals(5, asked)
        previews.load(item("0")) { fail("already read"); hello }
        assertEquals("Hello", previews.lines(item("0")).single().text)
        // A changed item is another text.
        assertTrue(previews.lines(item("0", updated = 2)).isEmpty())
    }

    @Test fun aTileThatLeavesDropsOnlyAReadStillWaiting() = runTest {
        val previews = PreviewLoader()
        val gate = CompletableDeferred<Unit>()
        val sent = List(2) { n -> launch { previews.load(item("$n")) { gate.await(); hello } } }
        var asked = false
        val queued = launch { previews.load(item("2")) { asked = true; hello } }
        runCurrent()
        queued.cancel()
        sent.first().cancel()
        gate.complete(Unit)
        runCurrent()
        assertFalse(asked)
        assertEquals("Hello", previews.lines(item("0")).single().text)
        previews.load(item("3")) { hello }
        assertEquals("both turns were given back", "Hello", previews.lines(item("3")).single().text)
    }

    @Test fun aFailedPreviewWaitsForThePersonToRefresh() = runTest {
        val previews = PreviewLoader()
        var asked = 0
        repeat(2) { previews.load(item("a")) { asked++; fail(ErrorCode.StaleObservation, "Changed") } }
        assertEquals(1, asked)
        previews.load(item("b")) { asked++; fail(ErrorCode.Unreachable, "Gone") }
        previews.load(item("c")) { asked++; hello }
        assertEquals("nothing more is asked of a computer that is gone", 2, asked)
        previews.reachable()
        previews.load(item("a")) { asked++; hello }
        assertEquals("another list does not retry what failed", 2, asked)
        previews.load(item("c")) { hello }
        assertEquals("Hello", previews.lines(item("c")).single().text)
        previews.allowAgain()
        previews.load(item("a")) { hello }
        assertEquals("Hello", previews.lines(item("a")).single().text)
    }

    @Test fun previewsGoOnOnceTheComputerIsThereAgain() = runTest {
        val previews = PreviewLoader()
        var asked = 0
        val gone = suspend { asked++; fail(ErrorCode.Unreachable, "Gone") }
        for (id in listOf("a", "b", "a")) previews.load(item(id), gone)
        assertEquals("one try finds out for all", 1, asked)
        val before = previews.round
        previews.reachable()
        assertTrue("the tiles on screen ask again", previews.round > before)
        previews.load(item("a"), gone)
        previews.load(item("b"), gone)
        assertEquals("one more for each time it came back", 2, asked)
        previews.reachable()
        previews.load(item("a")) { hello }
        assertEquals("being out of reach was no fault of the item", "Hello", previews.lines(item("a")).single().text)
        val settled = previews.round
        previews.reachable()
        assertEquals("nothing had stopped", settled, previews.round)
    }

    @Test fun theListCarriesOnOnlyWhileAnArtifactsPageIsOpen() {
        val memory = ArtifactMemory()
        val query = LibraryQuery()
        val first = memory.listing(query, 0)
        first.answered(query, ok(LibraryPage(emptyList(), listOf(item("a")), null)))
        memory.firstItem = 7
        memory.readers = 1
        assertSame(first, memory.listing(query, 0))
        assertEquals(7, memory.firstItem)
        assertNotSame(first, memory.listing(query, 1))
        assertEquals(0, memory.firstItem)
        val second = memory.listing(query, 1)
        memory.readers = 0
        assertNotSame(second, memory.listing(query, 1))
    }

    @Test fun theReaderCarriesOnWithTheSamePartOnly() {
        val memory = ArtifactMemory()
        val read = ReadPart(item("a"), "p", 0, LibraryText("Hello", 5)).also { it.progress = 0.5f }
        memory.keep(read)
        assertNull(memory.part(item("a"), "p", 0))
        memory.readers = 1
        assertSame(read, memory.part(item("a"), "p", 0))
        assertNull(memory.part(item("a"), "p", 5))
        assertNull(memory.part(item("a", updated = 2), "p", 0))
        assertNull(memory.part(item("a"), null, 0))
    }
}
