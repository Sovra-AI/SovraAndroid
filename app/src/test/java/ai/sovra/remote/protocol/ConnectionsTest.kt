package ai.sovra.remote.protocol

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun connectionFixtureJson(name: String): String =
    checkNotNull(ConnectionsTest::class.java.getResource("/fixtures/$name")) { "Missing fixture: $name" }.readText()

private fun connectionFixture(name: String): JsonObject =
    Json.parseToJsonElement(connectionFixtureJson(name)).jsonObject

class ConnectionsTest {
    private val generation = "01".repeat(32)
    private val session = "03".repeat(32)

    @Test
    fun allFiveRequestFixturesMatchWireStructureAndFieldNames() {
        val homeReq = connectionFixture("connections-home-request.json")
        assertEquals(
            homeReq,
            Json.parseToJsonElement(encodeRequest(RemoteOperation.Data(generation, session, 1, connectionsHomeQuery()))),
        )
        assertEquals("""{"kind":"connections"}""", connectionsHomeQuery().toString())

        val searchReq = connectionFixture("connections-search-request.json")
        assertEquals(
            searchReq,
            Json.parseToJsonElement(encodeRequest(RemoteOperation.Data(generation, session, 2, connectionsSearchQuery("gmail")))),
        )
        assertEquals("""{"kind":"connections_search","query":"gmail"}""", connectionsSearchQuery("gmail").toString())

        val detailReq = connectionFixture("connections-detail-request.json")
        assertEquals(
            detailReq,
            Json.parseToJsonElement(encodeRequest(RemoteOperation.Data(generation, session, 3, connectionDetailQuery("google")))),
        )
        // Field must be "connection", never a second "kind".
        assertEquals("""{"connection":"google","kind":"connection_detail"}""", connectionDetailQuery("google").toString())

        val checkReq = connectionFixture("connections-change-check-request.json")
        assertEquals(
            checkReq,
            Json.parseToJsonElement(
                encodeRequest(RemoteOperation.Data(generation, session, 4, connectionChangeQuery(ConnectionChange.CheckLinks))),
            ),
        )
        assertEquals(
            """{"change":{"do":"check_links"},"kind":"connection_change"}""",
            connectionChangeQuery(ConnectionChange.CheckLinks).toString(),
        )

        val toggleReq = connectionFixture("connections-change-toggle-request.json")
        assertEquals(
            toggleReq,
            Json.parseToJsonElement(
                encodeRequest(
                    RemoteOperation.Data(
                        generation,
                        session,
                        5,
                        connectionChangeQuery(ConnectionChange.SetGoogleService("mail", on = false)),
                    ),
                ),
            ),
        )
        assertEquals(
            """{"change":{"do":"set_google_service","on":false,"service":"mail"},"kind":"connection_change"}""",
            connectionChangeQuery(ConnectionChange.SetGoogleService("mail", on = false)).toString(),
        )
    }

    @Test
    fun allElevenChangeVariantsEncodeExactSerdeSnakeCaseNames() {
        assertEquals("""{"do":"check_links"}""", ConnectionChange.CheckLinks.toJson().toString())
        assertEquals(
            """{"channel":"whatsapp","do":"reconnect_channel"}""",
            ConnectionChange.ReconnectChannel("whatsapp").toJson().toString(),
        )
        assertEquals(
            """{"do":"set_whats_app_setting","on":true,"setting":"only_self_chat"}""",
            ConnectionChange.SetWhatsAppSetting("only_self_chat", on = true).toJson().toString(),
        )
        assertEquals(
            """{"do":"set_telegram_setting","on":false,"setting":"only_owner"}""",
            ConnectionChange.SetTelegramSetting("only_owner", on = false).toJson().toString(),
        )
        assertEquals(
            """{"do":"set_google_service","on":false,"service":"mail"}""",
            ConnectionChange.SetGoogleService("mail", on = false).toJson().toString(),
        )
        assertEquals(
            """{"do":"set_microsoft_service","on":true,"service":"share_point"}""",
            ConnectionChange.SetMicrosoftService("share_point", on = true).toJson().toString(),
        )
        assertEquals(
            """{"do":"set_notebook_lm_paused","paused":true}""",
            ConnectionChange.SetNotebookLmPaused(paused = true).toJson().toString(),
        )
        assertEquals(
            """{"do":"set_notebook_lm_paused","paused":false}""",
            ConnectionChange.SetNotebookLmPaused(paused = false).toJson().toString(),
        )
        assertEquals(
            """{"do":"check_storage_place","id":"place-1"}""",
            ConnectionChange.CheckStoragePlace("place-1").toJson().toString(),
        )
        assertEquals(
            """{"do":"set_mcp_enabled","enabled":false,"id":"notion-1"}""",
            ConnectionChange.SetMcpEnabled("notion-1", enabled = false).toJson().toString(),
        )
        assertEquals(
            """{"do":"reconnect_mcp","id":"notion-1"}""",
            ConnectionChange.ReconnectMcp("notion-1").toJson().toString(),
        )
        assertEquals(
            """{"do":"set_mcp_tool_enabled","enabled":true,"id":"notion-1","tool":"search_pages"}""",
            ConnectionChange.SetMcpToolEnabled("notion-1", "search_pages", enabled = true).toJson().toString(),
        )
    }

    @Test
    fun parsesAllEightResponseFixtures() {
        val home = checkNotNull(parseConnectionsHome(connectionFixture("connections-home-response.json")))
        assertEquals(ConnectionsSummary(linked = 6, needsYou = 1, working = 0, available = 4), home.summary)
        assertEquals(listOf("online-ai"), home.needsYou.map { it.kind })
        assertEquals(listOf("whatsapp", "google", "microsoft", "notebooklm", "storage", "web-address"), home.linked.map { it.kind })
        assertEquals(listOf("ai", "chat", "accounts"), home.groups.map { it.slug })
        assertEquals("microsoft-foundry", home.groups.first().upcoming.single().slug)
        assertEquals("Coming soon", home.groups.first().upcoming.single().status)

        val search = checkNotNull(parseConnectionsSearch(connectionFixture("connections-search-response.json")))
        assertEquals("gmail", search.query)
        assertEquals(1, search.matches.size)
        assertEquals("google", search.matches.single().card.kind)
        assertNull(search.matches.single().becauseOf)
        assertNull(search.matches.single().app)
        assertTrue(search.upcoming.isEmpty())

        val google = checkNotNull(parseConnectionDetail(connectionFixture("connections-detail-google-response.json")))
        assertEquals("google", google.kind)
        val googlePayload = google.detail as ConnectionDetailPayload.Google
        assertEquals("sam@example.com", googlePayload.accountEmail)
        assertEquals("Sam Lee", googlePayload.accountName)
        assertFalse(googlePayload.identityOnly)
        assertEquals(6, googlePayload.services.size)
        assertTrue(googlePayload.services[0].canToggle)
        assertTrue(googlePayload.services[0].on)
        assertEquals("Gmail", googlePayload.services[0].product)
        assertFalse(googlePayload.services[2].granted)
        assertFalse(googlePayload.services[2].canToggle)

        val whatsapp = checkNotNull(parseConnectionDetail(connectionFixture("connections-detail-whatsapp-response.json")))
        assertEquals("whatsapp", whatsapp.kind)
        val whatsappPayload = whatsapp.detail as ConnectionDetailPayload.WhatsApp
        assertEquals("+1 555-0142", whatsappPayload.deviceName)
        assertTrue(whatsappPayload.online)
        assertFalse(whatsappPayload.canReconnect)
        assertTrue(whatsappPayload.canToggleSettings)
        assertTrue(whatsappPayload.onlySelfChat)
        assertTrue(whatsappPayload.autoReplyEnabled)

        val storage = checkNotNull(parseConnectionDetail(connectionFixture("connections-detail-storage-response.json")))
        assertEquals("storage", storage.kind)
        val storagePayload = storage.detail as ConnectionDetailPayload.Storage
        assertTrue(storagePayload.loaded)
        assertEquals(listOf("sqlite", "mysql"), storagePayload.localDatabases.map { it.slug })
        assertTrue(storagePayload.localDatabases.none { it.canToggle })
        assertEquals("place-1", storagePayload.places.single().id)
        assertTrue(storagePayload.places.single().canCheck)
        assertEquals("works", storagePayload.places.single().status)

        val mcp = checkNotNull(parseConnectionDetail(connectionFixture("connections-detail-mcp-response.json")))
        assertEquals("web-address", mcp.kind)
        val mcpPayload = mcp.detail as ConnectionDetailPayload.Mcp
        assertEquals(McpSummary(working = 1, needsYou = 0, paused = 0, total = 1), mcpPayload.summary)
        val service = mcpPayload.services.single()
        assertEquals("notion-1", service.id)
        assertTrue(service.canReconnect)
        assertTrue(service.canToggle)
        assertEquals(listOf("Morning digest"), service.usedByActiveWorkflows)
        assertEquals("search_pages", service.tools.single().name)

        val notebookLm = checkNotNull(parseConnectionDetail(connectionFixture("connections-detail-notebooklm-response.json")))
        assertEquals("notebooklm", notebookLm.kind)
        assertEquals("linked", notebookLm.phase)
        assertEquals("NotebookLM", notebookLm.title)
        assertTrue(notebookLm.computerOnlyNote.contains("Enterprise"))
        val notebookPayload = notebookLm.detail as ConnectionDetailPayload.NotebookLmDetail
        assertEquals("connected", notebookPayload.status)
        assertEquals("Connected", notebookPayload.statusLabel)
        assertEquals("enterprise", notebookPayload.mode)
        assertEquals("Enterprise (Business)", notebookPayload.modeLabel)
        assertEquals("global", notebookPayload.location)
        assertEquals("Global", notebookPayload.locationLabel)
        assertFalse(notebookPayload.readOnly)
        assertFalse(notebookPayload.includeDrive)
        assertFalse(notebookPayload.paused)
        assertTrue(notebookPayload.canTogglePause)
        assertEquals("Sam Lee", notebookPayload.accountName)
        assertEquals("sam@example.com", notebookPayload.accountEmail)
        assertEquals(5, notebookPayload.capabilities.size)
        assertTrue(notebookPayload.capabilities.first().contains("notebooks"))

        val changed = checkNotNull(parseConnectionChangeResult(connectionFixture("connections-change-response.json")))
        assertTrue(changed.ok)
        assertEquals("Updated Google service.", changed.message)
    }

    @Test
    fun parsesRemainingFiveConnectionDetailTypes() {
        fun envelope(kind: String, detail: JsonObject): JsonObject = buildJsonObject {
            put("kind", kind)
            put("title", kind)
            put("sentence", "desc")
            put("phase", "linked")
            put("phase_label", "Linked")
            put("notice", kotlinx.serialization.json.JsonNull)
            put("computer_only_note", "On computer.")
            put("detail", detail)
        }

        val providers = buildJsonObject {
            put("type", "ai_providers")
            put("providers", buildJsonArray {
                add(buildJsonObject {
                    put("id", "or-1"); put("name", "OpenRouter"); put("ready", true)
                    put("model_count", 42); put("loading", false); put("error", kotlinx.serialization.json.JsonNull)
                })
            })
        }
        val ai = checkNotNull(parseConnectionDetail(envelope("online-ai", providers)))
        assertEquals(42, (ai.detail as ConnectionDetailPayload.AiProviders).providers.single().modelCount)

        val local = buildJsonObject {
            put("type", "local_ai")
            put("providers", buildJsonArray {
                add(buildJsonObject {
                    put("id", "ol-1"); put("name", "Ollama"); put("ready", false)
                    put("model_count", 0); put("loading", true); put("error", "Starting")
                })
            })
        }
        val localDetail = checkNotNull(parseConnectionDetail(envelope("local-ai", local)))
        assertTrue((localDetail.detail as ConnectionDetailPayload.LocalAi).providers.single().loading)

        val telegram = buildJsonObject {
            put("type", "telegram"); put("status", "connected"); put("status_label", "Linked")
            put("online", false); put("waiting_for_reconnect", true); put("can_reconnect", true)
            put("bot_username", "sovra_bot"); put("owner_name", "Sam")
            put("only_owner", true); put("auto_reply_enabled", false)
            put("can_toggle_settings", true); put("error", kotlinx.serialization.json.JsonNull)
        }
        val tgDetail = checkNotNull(parseConnectionDetail(envelope("telegram", telegram)))
        assertTrue((tgDetail.detail as ConnectionDetailPayload.Telegram).canReconnect)
        assertEquals("sovra_bot", (tgDetail.detail as ConnectionDetailPayload.Telegram).botUsername)

        val ms = buildJsonObject {
            put("type", "microsoft"); put("status", "connected"); put("status_label", "Connected")
            put("account_name", "Sam"); put("account_email", "sam@work.example")
            put("services", buildJsonArray {
                add(buildJsonObject {
                    put("id", "share_point"); put("label", "SharePoint"); put("explanation", "Read sites")
                    put("organization_only", true); put("admin_consent", true)
                    put("granted", false); put("on", false); put("can_toggle", false)
                })
            })
        }
        val msDetail = checkNotNull(parseConnectionDetail(envelope("microsoft", ms)))
        val sp = (msDetail.detail as ConnectionDetailPayload.Microsoft).services.single()
        assertTrue(sp.organizationOnly)
        assertTrue(sp.adminConsent)

        val gh = buildJsonObject {
            put("type", "github"); put("status", "connected"); put("status_label", "Connected")
            put("account_name", "Sam Lee"); put("account_login", "samlee")
        }
        val ghDetail = checkNotNull(parseConnectionDetail(envelope("github", gh)))
        assertEquals("samlee", (ghDetail.detail as ConnectionDetailPayload.GitHub).accountLogin)
    }

    @Test
    fun rejectsInvalidChangeInputsAndQueries() {
        assertNull(ConnectionChange.CheckLinks.validate())
        assertNull(ConnectionChange.SetMicrosoftService("share_point", true).validate())
        assertNull(ConnectionChange.SetNotebookLmPaused(true).validate())
        assertNotNull(ConnectionChange.ReconnectChannel("slack").validate())
        assertNotNull(ConnectionChange.SetWhatsAppSetting("disconnect", true).validate())
        assertNotNull(ConnectionChange.SetTelegramSetting("only_self_chat", true).validate())
        assertNotNull(ConnectionChange.SetGoogleService("youtube", true).validate())
        assertNotNull(ConnectionChange.CheckStoragePlace(" ").validate())
        assertNotNull(ConnectionChange.SetMcpToolEnabled("notion-1", "bad\u0000tool", true).validate())
        assertNotNull(validateConnectionSearchQuery("bad\nline"))
        assertNotNull(validateConnectionSearchQuery("a".repeat(MAX_CONNECTION_QUERY_CHARS + 1)))
        assertNull(parseConnectionDetail(buildJsonObject { put("kind", "google") }))
    }

    @Test
    fun clientNeverReplaysConnectionChangeOnDroppedReply() = runTest {
        val desktop = FakeDesktop().apply { paired = true }
        var mutations = 0
        desktop.onRead = { query ->
            when (query.textField("kind")) {
                "connections" -> connectionFixture("connections-home-response.json")
                "connection_change" -> {
                    mutations += 1
                    connectionFixture("connections-change-response.json")
                }
                else -> null
            }
        }
        val client = desktop.client()
        assertTrue(client.connections() is Outcome.Ok)
        desktop.dropReplyFor = "connection_change"
        val result = client.connectionChange(ConnectionChange.SetGoogleService("mail", on = false))
        assertTrue(result is Outcome.Failed)
        assertEquals(ErrorCode.OutcomeUnknown, (result as Outcome.Failed).code)
        assertEquals(1, mutations)
    }
}
