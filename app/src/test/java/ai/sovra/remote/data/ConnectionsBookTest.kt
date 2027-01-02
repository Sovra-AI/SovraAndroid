package ai.sovra.remote.data

import ai.sovra.remote.protocol.ConnectionDetailPayload
import ai.sovra.remote.protocol.DesktopConnection
import ai.sovra.remote.protocol.FakeDesktop
import ai.sovra.remote.protocol.PeerAddress
import ai.sovra.remote.protocol.PhoneTransport
import ai.sovra.remote.protocol.RemoteClient
import ai.sovra.remote.protocol.desktopAddress
import ai.sovra.remote.protocol.textField
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun loadConnectionFixture(name: String): JsonObject =
    Json.parseToJsonElement(
        checkNotNull(ConnectionsBookTest::class.java.getResource("/fixtures/$name")).readText(),
    ).jsonObject

@OptIn(ExperimentalCoroutinesApi::class)
class ConnectionsBookTest {

    @Test
    fun loadsHomeDebouncesSearchAndClearsBackToHome() = runTest {
        val desktop = FakeDesktop().apply { paired = true }
        val queries = mutableListOf<String>()
        desktop.onRead = { query ->
            when (query.textField("kind")) {
                "connections" -> loadConnectionFixture("connections-home-response.json")
                "connections_search" -> {
                    queries += query.textField("query").orEmpty()
                    loadConnectionFixture("connections-search-response.json")
                }
                else -> null
            }
        }
        val client = desktop.client()
        val book = ConnectionsBook(this, searchDebounceMs = 200L) { client }

        book.open()
        book.state.first { !it.loading && it.home != null }
        assertNotNull(book.state.value.home)
        assertEquals(1, book.state.value.needsYouCount)

        book.updateQuery("g")
        advanceTimeBy(100L)
        book.updateQuery("gmail")
        advanceTimeBy(250L)
        book.state.first { !it.searching && it.searchResults != null }
        assertEquals(listOf("gmail"), queries)
        assertEquals("google", book.state.value.searchResults!!.matches.single().card.kind)

        // A failed or invalid replacement must not leave Gmail matches under the new query.
        book.updateQuery("notebooklm")
        assertNull(book.state.value.searchResults)
        book.updateQuery("invalid\nquery")
        assertNotNull(book.state.value.error)
        assertNull(book.state.value.searchResults)
        advanceUntilIdle()
        assertEquals(listOf("gmail"), queries)

        book.clearSearch()
        book.state.first { !it.searching && it.searchResults == null }
        assertEquals("", book.state.value.query)
        assertNull(book.state.value.searchResults)
        assertNotNull(book.state.value.home)
    }

    @Test
    fun safeTogglesRespectServerFlags() = runTest {
        val desktop = FakeDesktop().apply { paired = true }
        val changes = mutableListOf<JsonObject>()
        desktop.onRead = { query ->
            when (query.textField("kind")) {
                "connections" -> loadConnectionFixture("connections-home-response.json")
                "connection_detail" -> when (query.textField("connection")) {
                    "google" -> loadConnectionFixture("connections-detail-google-response.json")
                    "whatsapp" -> loadConnectionFixture("connections-detail-whatsapp-response.json")
                    "storage" -> loadConnectionFixture("connections-detail-storage-response.json")
                    else -> null
                }
                "connection_change" -> {
                    changes += query["change"]!!.jsonObject
                    loadConnectionFixture("connections-change-response.json")
                }
                else -> null
            }
        }
        val client = desktop.client()
        val book = ConnectionsBook(this, searchDebounceMs = 0L) { client }

        book.open()
        book.state.first { !it.loading && it.home != null }
        book.selectConnection("google")
        book.state.first { !it.detailLoading && it.detail?.kind == "google" }
        // Ungranted service ("files") has can_toggle = false: must be refused locally.
        book.setGoogleService("files", on = true)
        advanceUntilIdle()
        assertTrue(changes.isEmpty())
        // Granted service ("mail") has can_toggle = true: allowed.
        book.setGoogleService("mail", on = false)
        book.state.first { !it.isBusy && !it.loading && !it.detailLoading && it.notice != null }
        assertEquals(1, changes.size)
        assertEquals("set_google_service", changes.single().textField("do"))

        book.selectConnection("whatsapp")
        book.state.first { !it.detailLoading && it.detail?.kind == "whatsapp" }
        // Sample WhatsApp is online so can_reconnect = false.
        book.reconnectChannel("whatsapp")
        advanceUntilIdle()
        assertEquals(1, changes.size)

        book.selectConnection("storage")
        book.state.first { !it.detailLoading && it.detail?.kind == "storage" }
        // Sample SQLite is not installed so can_toggle = false.
        book.requestSetMcpEnabled("prg-2ce5db683e30", enabled = true)
        advanceUntilIdle()
        assertEquals(1, changes.size)
        // Sample R2 place has can_check = true.
        book.checkStoragePlace("place-1")
        book.state.first { !it.isBusy && !it.loading && !it.detailLoading && it.notice != null }
        assertEquals(2, changes.size)
        assertEquals("check_storage_place", changes.last().textField("do"))
    }

    @Test
    fun mcpPauseWithActiveWorkflowsRequiresConfirmation() = runTest {
        val desktop = FakeDesktop().apply { paired = true }
        val changes = mutableListOf<JsonObject>()
        desktop.onRead = { query ->
            when (query.textField("kind")) {
                "connections" -> loadConnectionFixture("connections-home-response.json")
                "connection_detail" -> loadConnectionFixture("connections-detail-mcp-response.json")
                "connection_change" -> {
                    changes += query["change"]!!.jsonObject
                    loadConnectionFixture("connections-change-response.json")
                }
                else -> null
            }
        }
        val client = desktop.client()
        val book = ConnectionsBook(this, searchDebounceMs = 0L) { client }

        book.selectConnection("web-address")
        book.state.first { !it.detailLoading && it.detail?.kind == "web-address" }
        assertTrue((book.state.value.detail!!.detail as ConnectionDetailPayload.Mcp).services.single().usedByActiveWorkflows.isNotEmpty())

        book.requestSetMcpEnabled("notion-1", enabled = false)
        assertTrue("Must wait for confirmation", changes.isEmpty())
        assertEquals(listOf("Morning digest"), book.state.value.confirmPauseMcp!!.workflowNames)

        book.dismissPauseConfirmation()
        assertNull(book.state.value.confirmPauseMcp)
        assertTrue(changes.isEmpty())

        book.requestSetMcpEnabled("notion-1", enabled = false)
        book.confirmPauseMcp()
        book.state.first { !it.isBusy && !it.loading && !it.detailLoading && it.notice != null }
        assertEquals(1, changes.size)
        assertEquals("set_mcp_enabled", changes.single().textField("do"))
        assertEquals("false", changes.single()["enabled"].toString())
    }

    @Test
    fun unknownOutcomeRefreshesWithoutReplayingMutation() = runTest {
        val desktop = FakeDesktop().apply { paired = true }
        var changeCalls = 0
        var homeReads = 0
        var detailReads = 0
        desktop.onRead = { query ->
            when (query.textField("kind")) {
                "connections" -> {
                    homeReads += 1
                    loadConnectionFixture("connections-home-response.json")
                }
                "connection_detail" -> {
                    detailReads += 1
                    loadConnectionFixture("connections-detail-google-response.json")
                }
                "connection_change" -> {
                    changeCalls += 1
                    loadConnectionFixture("connections-change-response.json")
                }
                else -> null
            }
        }
        val client = desktop.client()
        val book = ConnectionsBook(this, searchDebounceMs = 0L) { client }

        book.open()
        book.state.first { !it.loading && it.home != null }
        book.selectConnection("google")
        book.state.first { !it.detailLoading && it.detail?.kind == "google" }
        val readsBefore = homeReads to detailReads

        desktop.dropReplyFor = "connection_change"
        book.setGoogleService("mail", on = false)
        book.state.first { !it.isBusy && it.outcomeUnknown && !it.loading && !it.detailLoading }

        assertEquals(1, changeCalls)
        assertTrue(book.state.value.outcomeUnknown)
        assertNotNull(book.state.value.error)
        assertTrue("Home should refresh after unknown outcome", homeReads > readsBefore.first)
        assertTrue("Detail should refresh after unknown outcome", detailReads > readsBefore.second)
    }

    @Test
    fun olderDesktopInvalidRequestMarksUnsupported() = runTest {
        val gen = "01".repeat(32)
        val ses = "03".repeat(32)
        val transport = object : PhoneTransport {
            override fun deviceId() = "ab".repeat(32)
            override suspend fun close() = Unit
            override suspend fun connect(address: PeerAddress): DesktopConnection = object : DesktopConnection {
                override fun peer() = address.device
                override fun isClosed() = false
                override fun close() = Unit
                override suspend fun request(json: String, replyWaitSeconds: UInt): String {
                    val op = Json.parseToJsonElement(json).jsonObject["operation"]!!.jsonObject
                    return if (op.textField("op") == "hello") {
                        """{"status":"ready","version":1,"generation":"$gen","session":"$ses","max_request_bytes":262144,"max_response_bytes":8388608}"""
                    } else {
                        """{"status":"error","code":"invalid_request","message":"Malformed remote request."}"""
                    }
                }
            }
        }
        val client = RemoteClient(transport, desktopAddress)
        val book = ConnectionsBook(this, searchDebounceMs = 0L) { client }

        book.open()
        book.state.first { !it.loading }
        assertTrue(book.state.value.unsupported)
        assertNull(book.state.value.home)

        book.reset()
        assertFalse(book.state.value.unsupported)
        assertNull(book.state.value.detail)
    }

    @Test
    fun setNotebookLmPausedRespectsServerFlagRefreshesAndSurfacesErrors() = runTest {
        val desktop = FakeDesktop().apply { paired = true }
        val changes = mutableListOf<JsonObject>()
        var detailReads = 0
        var canTogglePause = false
        var failChange = false
        desktop.onRead = { query ->
            when (query.textField("kind")) {
                "connections" -> loadConnectionFixture("connections-home-response.json")
                "connection_detail" -> {
                    detailReads += 1
                    val fixture = loadConnectionFixture("connections-detail-notebooklm-response.json")
                    val detailObj = fixture["detail"]!!.jsonObject
                    buildJsonObject {
                        fixture.forEach { (k, v) -> if (k != "detail") put(k, v) }
                        put("detail", buildJsonObject {
                            detailObj.forEach { (k, v) -> if (k != "can_toggle_pause") put(k, v) }
                            put("can_toggle_pause", canTogglePause)
                        })
                    }
                }
                "connection_change" -> {
                    changes += query["change"]!!.jsonObject
                    if (failChange) {
                        buildJsonObject {
                            put("ok", false)
                            put("message", "Could not pause NotebookLM right now.")
                        }
                    } else {
                        buildJsonObject {
                            put("ok", true)
                            put("message", "Paused NotebookLM.")
                        }
                    }
                }
                else -> null
            }
        }
        val client = desktop.client()
        val book = ConnectionsBook(this, searchDebounceMs = 0L) { client }

        book.open()
        book.state.first { !it.loading && it.home != null }
        book.selectConnection("notebooklm")
        book.state.first { !it.detailLoading && it.detail?.kind == "notebooklm" }

        // can_toggle_pause = false must be refused locally without sending a mutation.
        book.setNotebookLmPaused(true)
        advanceUntilIdle()
        assertTrue(changes.isEmpty())

        // Reload with can_toggle_pause = true and verify pause sends exact wire payload and refreshes.
        canTogglePause = true
        book.selectConnection("notebooklm")
        book.state.first {
            !it.detailLoading &&
                (it.detail?.detail as? ConnectionDetailPayload.NotebookLmDetail)?.canTogglePause == true
        }
        val readsBefore = detailReads
        book.setNotebookLmPaused(true)
        book.state.first { !it.isBusy && !it.loading && !it.detailLoading && it.notice != null }
        assertEquals(1, changes.size)
        assertEquals("set_notebook_lm_paused", changes.single().textField("do"))
        assertEquals("true", changes.single()["paused"].toString())
        assertEquals("Paused NotebookLM.", book.state.value.notice)
        assertTrue("Detail should refresh after pause", detailReads > readsBefore)

        // When the desktop replies ok = false, surface the plain error message.
        failChange = true
        book.setNotebookLmPaused(false)
        book.state.first { !it.isBusy && !it.loading && !it.detailLoading && it.error != null }
        assertEquals(2, changes.size)
        assertEquals("false", changes.last()["paused"].toString())
        assertEquals("Could not pause NotebookLM right now.", book.state.value.error)
        assertNull(book.state.value.notice)
    }
}
