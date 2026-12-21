package ai.sovra.remote.data

import ai.sovra.remote.protocol.AgentRequest
import ai.sovra.remote.protocol.ErrorCode
import ai.sovra.remote.protocol.FakeDesktop
import ai.sovra.remote.protocol.Outcome
import ai.sovra.remote.protocol.textField
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun fixture(name: String) = Json.parseToJsonElement(checkNotNull(WindowClosedTest::class.java.getResource("/fixtures/$name")).readText()).jsonObject

/**
 * Sovra goes on running after its window is closed, and so do its agents. The phone must
 * tell that apart from phone access being switched off, which the computer answers with
 * the same code.
 */
class WindowClosedTest {
    private fun desktop() = FakeDesktop().also {
        it.onRead = { query ->
            when (query.textField("kind")) {
                "agents" -> fixture("agents-response.json")
                "notifications" -> fixture("notifications-response.json")
                else -> null
            }
        }
        it.onAgent = { null }
    }

    private fun refused(result: Outcome<*>) = result as Outcome.Failed

    @Test
    fun theComputerSaysItsWindowIsClosedAndTheSessionStays() = runTest {
        val desktop = desktop().apply { windowClosed = true }
        val client = desktop.client()
        val center = AgentCenter { 1_000_000 }
        val look = refused(client.inspect())
        assertEquals(ErrorCode.Disabled, look.code)
        assertTrue(look.windowClosed)
        // No question needs asking: the computer said so itself.
        assertTrue(onlyWindowClosed(look, client, center))
        assertEquals(listOf("hello", "control:inspect"), desktop.requests)
        // The agents, the bell and every request to an agent go over the same session.
        center.poll(client)
        assertEquals(2L, center.state.value.board?.needsYou)
        assertNotNull(center.state.value.inbox)
        assertTrue(client.agent(AgentRequest.Answer("login", "npm install", true)) is Outcome.Ok)
        assertTrue(client.agent(AgentRequest.Send("search", "Also add tests")) is Outcome.Ok)
        assertTrue(client.agent(AgentRequest.Stop("search")) is Outcome.Ok)
        assertTrue(client.agent(AgentRequest.Start("/home/me/shop", "Add a basket", null, false)) is Outcome.Ok)
        assertTrue(refused(client.inspect()).windowClosed)
        assertEquals(1, desktop.requests.count { it == "hello" })
        // The window opens again: the next look works, with nothing to do on the phone.
        desktop.windowClosed = false
        assertTrue(client.inspect() is Outcome.Ok)
        assertEquals(1, desktop.requests.count { it == "hello" })
    }

    @Test
    fun anOlderComputerIsAskedForItsAgentsOnce() = runTest {
        val desktop = desktop().apply { windowClosed = true; saysWindowClosed = false }
        val client = desktop.client()
        val center = AgentCenter { 1_000_000 }
        val look = refused(client.inspect())
        assertEquals(ErrorCode.Disabled, look.code)
        assertFalse(look.windowClosed)
        // It answers as it would with access switched off. Its agents answer, so it is only the window.
        assertTrue(onlyWindowClosed(look, client, center))
        assertEquals(listOf("hello", "control:inspect", "hello", "data:agents"), desktop.requests)
        assertEquals(8, center.state.value.board?.agents?.size)
        // From here a refused look keeps the session: no new connection for every look.
        val again = refused(client.inspect())
        assertTrue(onlyWindowClosed(again, client, center))
        assertTrue(client.agent(AgentRequest.Answer("login", "npm install", true)) is Outcome.Ok)
        assertEquals(2, desktop.requests.count { it == "hello" })
        assertEquals(listOf("control:inspect", "data:agents", "agent"), desktop.requests.takeLast(3))
        desktop.windowClosed = false
        assertTrue(client.inspect() is Outcome.Ok)
        assertEquals(2, desktop.requests.count { it == "hello" })
    }

    @Test
    fun accessSwitchedOffIsStillPhoneControlOff() = runTest {
        val desktop = desktop().apply { enabled = false }
        val client = desktop.client()
        val center = AgentCenter { 1_000_000 }
        val look = refused(client.inspect())
        assertEquals(ErrorCode.Disabled, look.code)
        assertFalse(look.windowClosed)
        assertFalse(onlyWindowClosed(look, client, center))
        assertNull(center.state.value.board)
        // Any other refusal is never taken for a closed window, and nothing is asked.
        val before = desktop.requests.size
        assertFalse(onlyWindowClosed(Outcome.Failed(ErrorCode.Busy, "busy"), client, center))
        assertFalse(onlyWindowClosed(Outcome.Failed(ErrorCode.Unreachable, "gone"), client, center))
        assertEquals(before, desktop.requests.size)
    }

    @Test
    fun accessSwitchedOffWhileTheWindowWasClosedIsNoticed() = runTest {
        for (says in listOf(true, false)) {
            val desktop = desktop().apply { windowClosed = true; saysWindowClosed = says }
            val client = desktop.client()
            val center = AgentCenter { 1_000_000 }
            assertTrue(onlyWindowClosed(refused(client.inspect()), client, center))
            desktop.enabled = false
            val look = refused(client.inspect())
            assertFalse(look.windowClosed)
            assertFalse("says=$says", onlyWindowClosed(look, client, center))
            // The session is dropped as before: the next try starts from Hello.
            desktop.enabled = true
            desktop.windowClosed = false
            assertTrue(client.inspect() is Outcome.Ok)
            assertEquals("hello", desktop.requests[desktop.requests.size - 2])
        }
    }

    @Test
    fun aComputerTooOldForAgentsShowsThePageItAlwaysDid() = runTest {
        val desktop = FakeDesktop().apply { windowClosed = true; saysWindowClosed = false }
        val client = desktop.client()
        val center = AgentCenter { 1_000_000 }
        assertFalse(onlyWindowClosed(refused(client.inspect()), client, center))
        // And it is not asked again on that connection.
        assertEquals(1, desktop.requests.count { it == "data:agents" })
        assertFalse(onlyWindowClosed(refused(client.inspect()), client, center))
        assertEquals(1, desktop.requests.count { it == "data:agents" })
    }
}
