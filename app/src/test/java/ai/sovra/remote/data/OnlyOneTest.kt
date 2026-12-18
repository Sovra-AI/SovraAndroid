package ai.sovra.remote.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class OnlyOneTest {
    @Test
    fun `two that ask while it opens share one`() = runBlocking {
        var opened = 0
        val ready = CompletableDeferred<Unit>()
        val one = OnlyOne { opened++; ready.await(); Any() }
        val screen = async { one.get() }
        val service = async { one.get() }
        yield()
        ready.complete(Unit)
        assertSame(screen.await(), service.await())
        assertEquals(1, opened)
    }

    @Test
    fun `letting go while it opens still closes it`() = runBlocking {
        val ready = CompletableDeferred<Unit>()
        val one = OnlyOne { ready.await(); Any() }
        val asked = async { one.get() }
        yield()
        var taken: Any? = null
        val leaving = launch { taken = one.take() }
        yield()
        assertFalse(leaving.isCompleted)
        ready.complete(Unit)
        leaving.join()
        assertSame(asked.await(), taken)
        assertNull(one.current)
    }

    @Test
    fun `a failed opening can be tried again`() = runBlocking {
        var tries = 0
        val one = OnlyOne { if (++tries == 1) error("no network") else Any() }
        assertTrue(runCatching { one.get() }.isFailure)
        assertSame(one.get(), one.current)
        assertEquals(2, tries)
    }
}
