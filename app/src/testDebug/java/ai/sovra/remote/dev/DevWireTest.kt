package ai.sovra.remote.dev

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class DevWireTest {
    private val token = "a-launch-token-of-enough-length-1234"

    private fun refused(line: String): String = try {
        DevWire.parse(line, token)
        fail("Expected $line to be refused")
        ""
    } catch (error: DevError) {
        error.code
    }

    @Test
    fun readsEachOperation() {
        assertEquals(DevRequest.Hello, DevWire.parse("""{"token":"$token","op":"hello"}""", token))
        assertEquals(DevRequest.Inspect, DevWire.parse("""{"token":"$token","op":"inspect"}""", token))
        assertEquals(DevRequest.Screenshot, DevWire.parse("""{"token":"$token","op":"screenshot"}""", token))
        assertEquals(DevRequest.Click("g3-12"), DevWire.parse("""{"token":"$token","op":"click","target":"g3-12"}""", token))
        assertEquals(DevRequest.Type("hello"), DevWire.parse("""{"token":"$token","op":"type","text":"hello"}""", token))
        assertEquals(DevRequest.Scroll(null, -3), DevWire.parse("""{"token":"$token","op":"scroll","lines":-3}""", token))
        assertEquals(DevRequest.Scroll("g1-0", 2), DevWire.parse("""{"token":"$token","op":"scroll","lines":2,"target":"g1-0"}""", token))
    }

    @Test
    fun refusesAWrongOrMissingToken() {
        assertEquals("unauthorized", refused("""{"op":"inspect"}"""))
        assertEquals("unauthorized", refused("""{"token":"${token}x","op":"inspect"}"""))
        assertEquals("unauthorized", refused("""{"token":"${token.dropLast(1)}","op":"inspect"}"""))
        assertEquals("unauthorized", refused("""{"token":"","op":"inspect"}"""))
    }

    @Test
    fun aShortTokenNeverMatchesEvenItself() {
        assertFalse(DevWire.sameToken("short", "short"))
        assertTrue(DevWire.sameToken(token, token))
    }

    @Test
    fun refusesRequestsThatAreNotOurs() {
        assertEquals("bad_request", refused("not json"))
        assertEquals("bad_request", refused("[1,2]"))
        assertEquals("bad_request", refused("""{"token":"$token","op":"shell"}"""))
        assertEquals("bad_request", refused("""{"token":"$token","op":"click"}"""))
        assertEquals("bad_request", refused("""{"token":"$token","op":"click","target":"12"}"""))
        assertEquals("bad_request", refused("""{"token":"$token","op":"type","text":""}"""))
        assertEquals("bad_request", refused("""{"token":"$token","op":"type","text":"${"x".repeat(DevWire.MAX_TEXT_LENGTH + 1)}"}"""))
        assertEquals("bad_request", refused("""{"token":"$token","op":"scroll","lines":0}"""))
        assertEquals("bad_request", refused("""{"token":"$token","op":"scroll","lines":"3"}"""))
        assertEquals("bad_request", refused("""{"token":"$token","op":"scroll","lines":${DevWire.MAX_SCROLL_LINES + 1}}"""))
        assertEquals("too_large", refused("""{"token":"$token","op":"type","text":"${"x".repeat(DevWire.MAX_REQUEST_BYTES)}"}"""))
    }

    @Test
    fun targetsRoundTrip() {
        assertEquals(4 to 17, DevWire.targetParts(DevWire.targetId(4, 17)))
        assertNull(DevWire.targetParts("g0-1"))
        assertNull(DevWire.targetParts("g2"))
        assertNull(DevWire.targetParts("x2-1"))
        assertNull(DevWire.targetParts("g2-1-3"))
        assertNull(DevWire.targetParts("g2--1"))
    }

    @Test
    fun repliesAreOneLineEach() {
        val refusal = DevWire.reply(DevError("disabled", "That control is disabled."))
        assertTrue(refusal.endsWith("\n"))
        assertEquals(1, refusal.count { it == '\n' })
        assertTrue(refusal.contains("\"ok\":false"))
        assertTrue(refusal.contains("\"error\":\"disabled\""))
    }
}
