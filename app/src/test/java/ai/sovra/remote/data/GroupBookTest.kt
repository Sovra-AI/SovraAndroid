package ai.sovra.remote.data

import ai.sovra.remote.protocol.DesktopConnection
import ai.sovra.remote.protocol.FakeDesktop
import ai.sovra.remote.protocol.MAX_GROUP_UPLOAD_CHUNK_BASE64_BYTES
import ai.sovra.remote.protocol.MAX_GROUP_UPLOAD_RAW_BYTES
import ai.sovra.remote.protocol.Outcome
import ai.sovra.remote.protocol.PeerAddress
import ai.sovra.remote.protocol.PhoneTransport
import ai.sovra.remote.protocol.RemoteClient
import ai.sovra.remote.protocol.desktopAddress
import ai.sovra.remote.protocol.numberField
import ai.sovra.remote.protocol.textField
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

private fun loadFixtureResponse(name: String): JsonObject =
    Json.parseToJsonElement(
        checkNotNull(GroupBookTest::class.java.getResource("/fixtures/$name")).readText(),
    ).jsonObject["response"]!!.jsonObject

class GroupBookTest {
    private val groupHex = "aa".repeat(32)
    private val opHex = "ee".repeat(32)

    @Test
    fun opensSelectsGroupAndNeverReplaysUnknownMutation() = runTest {
        val desktop = FakeDesktop()
        val mutations = mutableListOf<JsonObject>()
        desktop.onRead = { query ->
            when (query.textField("kind")) {
                "groups_overview" -> loadFixtureResponse("groups-overview.json")
                "group_detail" -> loadFixtureResponse("group-detail.json")
                "group_mutate" -> {
                    val action = query["action"]!!.jsonObject
                    mutations += action
                    loadFixtureResponse("group-mutate.json")
                }
                else -> null
            }
        }
        val client = desktop.client()
        val book = GroupBook(this) { client }

        book.open()
        book.state.first { !it.busy }
        assertEquals(1, book.state.value.overview!!.groups.size)
        assertEquals(1, book.state.value.totalUnread)

        book.selectGroup(groupHex)
        book.state.first { !it.busy }
        assertEquals("Family", book.state.value.detail!!.name)

        desktop.dropReplyFor = "group_mutate"
        book.shareNote(groupHex, "Check the boiler")
        book.state.first { !it.busy }
        assertTrue(book.state.value.checking)
        assertNotNull(book.state.value.error)
        assertEquals(1, mutations.size)
    }

    @Test
    fun uploadsLargeFileInChunksUnderEnvelopeLimitAndDownloadsCleanly() = runTest {
        val desktop = FakeDesktop()
        val uploadedChunks = mutableListOf<JsonObject>()
        val sourceBytes = ByteArray(MAX_GROUP_UPLOAD_RAW_BYTES + 1024) { (it % 251).toByte() }
        val encodedAll = Base64.getEncoder().encodeToString(sourceBytes)

        desktop.onRead = { query ->
            when (query.textField("kind")) {
                "groups_overview" -> loadFixtureResponse("groups-overview.json")
                "group_detail" -> loadFixtureResponse("group-detail.json")
                "group_mutate" -> {
                    val action = query["action"]!!.jsonObject
                    uploadedChunks += action
                    loadFixtureResponse("group-mutate.json")
                }
                "group_file_chunk" -> {
                    val offset = query.numberField("offset")!!.toInt()
                    val chunkSize = 80_000
                    val end = minOf(sourceBytes.size, offset + chunkSize)
                    val part = Base64.getEncoder().encodeToString(sourceBytes.copyOfRange(offset, end))
                    buildJsonObject {
                        put("op", opHex)
                        put("name", "boiler.bin")
                        put("offset", offset)
                        put("next", if (end < sourceBytes.size) JsonPrimitive(end) else JsonNull)
                        put("data", part)
                    }
                }
                else -> null
            }
        }
        val client = desktop.client()
        val book = GroupBook(this) { client }
        book.open()
        book.state.first { !it.busy }

        val ok = book.uploadFile(groupHex, "boiler.bin", "application/octet-stream", sourceBytes, caption = "Manual")
        assertTrue(ok)
        assertEquals(2, uploadedChunks.size)
        assertTrue(uploadedChunks.all { it.textField("data_base64")!!.length <= MAX_GROUP_UPLOAD_CHUNK_BASE64_BYTES })
        assertEquals("false", uploadedChunks[0]["final_chunk"].toString())
        assertEquals("true", uploadedChunks[1]["final_chunk"].toString())
        assertEquals(
            encodedAll,
            Base64.getEncoder().encodeToString(
                Base64.getDecoder().decode(uploadedChunks[0].textField("data_base64")) +
                    Base64.getDecoder().decode(uploadedChunks[1].textField("data_base64")),
            ),
        )

        val downloaded = book.downloadFile(groupHex, opHex)
        val (name, bytes) = (downloaded as Outcome.Ok).value
        assertEquals("boiler.bin", name)
        assertArrayEquals(sourceBytes, bytes)
    }

    @Test
    fun chunkedUploadStopsOnDroppedChunkWithoutReplaying() = runTest {
        val desktop = FakeDesktop()
        var mutateCount = 0
        val sourceBytes = ByteArray(MAX_GROUP_UPLOAD_RAW_BYTES + 100) { 7 }
        desktop.onRead = { query ->
            when (query.textField("kind")) {
                "groups_overview" -> loadFixtureResponse("groups-overview.json")
                "group_mutate" -> {
                    mutateCount += 1
                    loadFixtureResponse("group-mutate.json")
                }
                else -> null
            }
        }
        val client = desktop.client()
        val book = GroupBook(this) { client }
        book.open()
        book.state.first { !it.busy }
        desktop.dropReplyFor = "group_mutate"
        val ok = book.uploadFile(groupHex, "big.bin", "application/octet-stream", sourceBytes)
        assertFalse(ok)
        assertEquals(1, mutateCount)
        assertTrue(book.state.value.checking)
        assertFalse(book.state.value.uploading)
    }

    @Test
    fun inviteLinkAndSasAreEphemeralAndClearedOnDismissAndReset() = runTest {
        val desktop = FakeDesktop()
        desktop.onRead = { query ->
            when (query.textField("kind")) {
                "groups_overview" -> loadFixtureResponse("groups-overview.json")
                "group_detail" -> loadFixtureResponse("group-detail.json")
                "group_mutate" -> {
                    val action = query["action"]!!.jsonObject
                    when (action.textField("action")) {
                        "create_invite" -> buildJsonObject {
                            put("ok", true)
                            put("group", groupHex)
                            put("message", "Invite ready.")
                            put("id", opHex)
                            put("invite_link", "sovra://join/secret-once")
                            put("short_code", "123 456")
                            put("expires_at_ms", 1765403600000L)
                        }
                        "join_code" -> buildJsonObject {
                            put("ok", true)
                            put("group", groupHex)
                            put("message", "Check pictures.")
                            put("id", JsonNull)
                            put("sas", "🦊🌲🔑🌙")
                        }
                        "confirm_sas" -> loadFixtureResponse("group-mutate.json")
                        else -> loadFixtureResponse("group-mutate.json")
                    }
                }
                else -> null
            }
        }
        val client = desktop.client()
        val book = GroupBook(this) { client }

        book.open(groupId = groupHex, joinLink = "sovra://join/from-qr")
        book.state.first { !it.busy }
        assertEquals("sovra://join/from-qr", book.state.value.prefilledJoinLink)

        book.createInvite(groupHex, kind = "person", name = "Alex", role = "member", shortCode = true)
        book.state.first { !it.busy }
        assertEquals("sovra://join/secret-once", book.state.value.pendingInviteLink)
        assertEquals("123 456", book.state.value.pendingInviteCode)

        book.dismissInvite()
        assertNull(book.state.value.pendingInviteLink)
        assertNull(book.state.value.pendingInviteCode)

        book.joinByCode("123 456", "Pixel")
        book.state.first { !it.busy }
        assertEquals("🦊🌲🔑🌙", book.state.value.pendingSas)

        book.confirmSas(true)
        book.state.first { !it.busy }
        assertNull(book.state.value.pendingSas)

        book.reset()
        assertFalse(book.state.value.open)
        assertNull(book.state.value.overview)
        assertNull(book.state.value.detail)
        assertNull(book.state.value.pendingInviteLink)
        assertNull(book.state.value.prefilledJoinLink)
        assertNull(book.state.value.pendingSas)
    }

    @Test
    fun staleObservationSetsCheckingAndDoesNotAutoReplay() = runTest {
        var attempts = 0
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
                    val req = Json.parseToJsonElement(json).jsonObject
                    val op = req["operation"]!!.jsonObject
                    if (op.textField("op") == "hello") {
                        return """{"status":"ready","version":1,"generation":"$gen","session":"$ses","max_request_bytes":262144,"max_response_bytes":8388608}"""
                    }
                    val query = op["query"]!!.jsonObject
                    return when (query.textField("kind")) {
                        "groups_overview" -> """{"status":"result","value":${loadFixtureResponse("groups-overview.json")}}"""
                        "group_detail" -> """{"status":"result","value":${loadFixtureResponse("group-detail.json")}}"""
                        "group_mutate" -> {
                            attempts += 1
                            """{"status":"error","code":"stale_observation","message":"Group changed elsewhere."}"""
                        }
                        else -> """{"status":"error","code":"invalid_request","message":"unexpected"}"""
                    }
                }
            }
        }
        val client = RemoteClient(transport, desktopAddress)
        val book = GroupBook(this) { client }
        book.open(groupHex)
        book.state.first { !it.busy }
        book.shareNote(groupHex, "Note")
        book.state.first { !it.busy }
        assertEquals(1, attempts)
        assertTrue(book.state.value.checking)
        assertEquals("Group changed elsewhere.", book.state.value.error)
    }
}
