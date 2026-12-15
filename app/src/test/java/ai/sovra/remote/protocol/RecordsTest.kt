package ai.sovra.remote.protocol

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.*
import org.junit.Test

private const val CHAT_ROW = """{"id":"chat-42","title":"Café plans","kind":"chat","pinned":true,"updated_at_ms":123,"preview":"Book a quiet table","messages":4}"""
private fun chatReply(row: String = CHAT_ROW) = Json.parseToJsonElement("""{"chats":[$row],"total":1,"open":"chat-42"}""")

class RecordsTest {
    @Test fun readsChatsEvenWhenNoSidebarRowsAreDrawn() = runTest {
        val desktop = FakeDesktop().apply { records = mapOf("chats" to chatReply()) }
        val client = desktop.client()
        assertTrue((client.inspect() as Outcome.Ok).value.elements.isEmpty())
        val list = (client.chats() as Outcome.Ok).value
        assertEquals("Café plans", list.chats.single().title)
        assertEquals("chat-42", list.open)
        assertTrue(list.saysWhichIsOpen)
        assertEquals(true, client.readsRecords)
        assertTrue(desktop.delivered.isEmpty())
        assertTrue(client.act(Intent.Key("escape")) is Outcome.Ok)
        assertEquals(listOf(Input("key", key = "escape")), desktop.delivered)
    }

    @Test fun oldDesktopFallbackRenewsTheSessionWithoutRepeatingUnknownReads() = runTest {
        val desktop = FakeDesktop()
        val client = desktop.client()
        assertTrue(client.chats() is Outcome.Failed)
        assertEquals(false, client.readsRecords)
        val reads = desktop.requests.count { it == "data:chats" }
        assertTrue(client.chats() is Outcome.Failed)
        assertEquals(reads, desktop.requests.count { it == "data:chats" })
        // Old servers reject unknown operations before consuming their sequence.
        assertTrue(client.act(Intent.Key("escape")) is Outcome.Ok)
        assertEquals(2, desktop.requests.count { it == "hello" })
        assertEquals(listOf(Input("key", key = "escape")), desktop.delivered)
        desktop.generation = "ef".repeat(32)
        desktop.records = mapOf("chats" to chatReply())
        desktop.closeConnections()
        assertTrue(client.inspect() is Outcome.Ok)
        assertTrue(client.chats() is Outcome.Ok)
        assertEquals(true, client.readsRecords)
    }

    @Test fun aLostReadRetriesButNeverSendsInput() = runTest {
        val desktop = FakeDesktop().apply { records = mapOf("chats" to chatReply()); dropReplyFor = "chats" }
        assertTrue(desktop.client().chats() is Outcome.Ok)
        assertEquals(2, desktop.requests.count { it == "data:chats" })
        assertTrue(desktop.delivered.isEmpty())
    }

    @Test fun malformedReplyDoesNotMisidentifyANewDesktopAsUnsupported() = runTest {
        val desktop = FakeDesktop().apply { records = mapOf("chats" to JsonObject(emptyMap())) }
        val client = desktop.client()
        assertTrue(client.chats() is Outcome.Failed)
        assertEquals(true, client.readsRecords)
        desktop.records = mapOf("chats" to chatReply())
        assertTrue(client.chats() is Outcome.Ok)
    }

    @Test fun invalidLimitsAreRefusedBeforeConnecting() = runTest {
        val desktop = FakeDesktop()
        val client = desktop.client()
        for (limit in listOf(0, -1, MAX_DATA_PAGE + 1)) assertTrue(client.chats(limit) is Outcome.Failed)
        assertTrue(desktop.requests.isEmpty())
        assertNotNull(validateDataQuery(DataQuery.Messages("", limit = 1)))
        assertNotNull(validateDataQuery(DataQuery.Messages("x\n")))
        assertNotNull(validateDataQuery(DataQuery.Messages("é".repeat(65))))
        assertNotNull(validateDataQuery(DataQuery.Messages("chat-42", before = -1)))
        assertNull(validateDataQuery(DataQuery.Messages("chat-42", before = 0, limit = MAX_DATA_PAGE)))
    }

    @Test fun strictShapesAndUnknownKindsCannotBecomeBrokenListRows() {
        val valid = checkNotNull(parseChats(chatReply()))
        assertTrue(valid.chats.single().pinned)
        assertEquals(4, valid.chats.single().messages)
        for (bad in listOf(
            CHAT_ROW.replace("\"id\":\"chat-42\"", "\"id\":\"\""),
            CHAT_ROW.replace("\"pinned\":true", "\"pinned\":\"true\""),
            CHAT_ROW.replace("\"messages\":4", "\"messages\":\"4\""),
            CHAT_ROW.replace("\"messages\":4", "\"messages\":-1"),
        )) assertNull(parseChats(chatReply(bad)))
        assertNull(parseChats(chatReply("$CHAT_ROW,$CHAT_ROW")))
        assertTrue(checkNotNull(parseChats(chatReply(CHAT_ROW.replace("\"kind\":\"chat\"", "\"kind\":\"future\"")))).chats.isEmpty())
        val objectValue = chatReply() as JsonObject
        assertNull(parseChats(JsonObject(objectValue + ("open" to JsonPrimitive(12)))))
        assertFalse(checkNotNull(parseChats(JsonObject(objectValue - "open"))).saysWhichIsOpen)
    }

    @Test fun searchMatchesAllWordsAcrossTitleAndPreviewIgnoringCaseAndAccents() {
        val chats = checkNotNull(parseChats(chatReply())).chats
        assertEquals(chats, matchChats(chats, " CAFE  quiet "))
        assertEquals(chats, matchChats(chats, ""))
        assertTrue(matchChats(chats, "cafe garden").isEmpty())
    }
}
