package ai.sovra.remote.protocol

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

private fun workspaceFixture(name: String) = checkNotNull(WorkspaceTest::class.java.getResource("/fixtures/$name")).readText()

class WorkspaceTest {
    @Test fun workspaceShortcutMatchesDesktopBytes() {
        val request = RemoteOperation.Workspace("01".repeat(32), "03".repeat(32), 3, WorkspaceOperation.Open("org.sovra.example.stock-chart"))
        assertEquals(Json.parseToJsonElement(workspaceFixture("workspace-request.json")).toString(), encodeRequest(request))
    }

    @Test fun changedAssetsAndForeignPathsAreRefused() {
        val valid = Json.parseToJsonElement(workspaceFixture("workspace-package.json")).jsonObject
        assertNotNull(parseWorkspace(valid))
        val pack = valid.getValue("package").jsonObject
        val changed = JsonObject(valid + ("package" to JsonObject(pack + ("assets" to buildJsonObject { put("workspace/index.html", "tampered") }))))
        assertNull(parseWorkspace(changed))
        for (path in listOf("../private.txt", "workspace/../secret.js", "workspace/%2e%2e/test.js", "workspace/a.js?token=x", "workspace/CON.txt", "https://example.com/a.js")) assertNull(path, workspaceMime(path))
        assertNotNull(workspaceMime("workspace/module.mjs"))
        assertNotNull(workspaceMime("workspace/readme.txt"))
        assertNull(parseWorkspace(JsonObject(valid + ("bridge" to JsonPrimitive("x".repeat(32769))))))
        assertNull(parseWorkspace(JsonObject(valid + ("workspace" to JsonPrimitive(0)))))
    }

    @Test fun lostSaveReplyIsNeverReplayedOrReconnectedImplicitly() = runTest {
        val network = WorkspaceNetwork()
        val client = RemoteClient(network, desktopAddress)
        val workspace = (client.openWorkspace("org.sovra.example.stock-chart") as Outcome.Ok).value
        val message = """{"version":1,"request_id":1,"action":{"type":"save_state","expected_revision":0,"value":{"notes":"Keep this draft"}}}"""
        val saved = client.workspaceMessage(workspace, message) as Outcome.Failed
        assertEquals(ErrorCode.OutcomeUnknown, saved.code)
        assertEquals(1, network.requests.count { it == "message" })
        val again = client.workspaceMessage(workspace, message) as Outcome.Failed
        assertEquals(ErrorCode.StaleSession, again.code)
        assertEquals(listOf("hello", "open", "inspect", "message"), network.requests)
        assertEquals(listOf(1, 2, 3), network.sequences)
    }
}

private class WorkspaceNetwork: PhoneTransport {
    val requests = mutableListOf<String>()
    val sequences = mutableListOf<Int>()
    override fun deviceId() = "ab".repeat(32)
    override suspend fun close() = Unit
    override suspend fun connect(address: PeerAddress): DesktopConnection = object: DesktopConnection {
        private var stopped = false
        override fun peer() = DESKTOP
        override fun isClosed() = stopped
        override fun close() { stopped = true }
        override suspend fun request(json: String, replyWaitSeconds: UInt): String {
            val operation = Json.parseToJsonElement(json).jsonObject.getValue("operation").jsonObject
            val action = (operation["request"] as? JsonObject)?.get("action")?.jsonPrimitive?.content ?: operation.getValue("op").jsonPrimitive.content
            assertEquals(if (action == "hello") 8u else 70u, replyWaitSeconds)
            requests += action
            (operation["sequence"] as? JsonPrimitive)?.intOrNull?.let { sequences += it }
            return when (action) {
                "hello" -> workspaceFixture("ready-response.json")
                "open" -> buildJsonObject { put("status", "result"); put("value", Json.parseToJsonElement(workspaceFixture("workspace-package.json"))) }.toString()
                "inspect" -> """{"status":"result","value":{"workspace":7,"revision":"7-1","package_sha256":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"}}"""
                "message" -> throw TransportFailure(TransportFailureKind.Timeout, "Reply lost after save")
                else -> error("Unexpected request")
            }
        }
    }
}
