package ai.sovra.remote.protocol

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun researchFixture(name: String): String =
    checkNotNull(ResearchTest::class.java.getResource("/fixtures/$name")).readText().trim()

class ResearchTest {
    @Test
    fun reviewTimerPreservesAlwaysPauseAndDistinguishesMissingCountdown() {
        assertEquals(10, null.reviewSeconds())
        assertNull(ResearchCountdown(0, 0, paused = true).reviewSeconds())
        assertEquals(20, ResearchCountdown(6, 20, paused = true).reviewSeconds())
    }

    @Test
    fun parsesEnrichedReviewFixtureAndPreservesLiveTeamDock() {
        val snapshot = checkNotNull(parseInspect(Json.parseToJsonElement(researchFixture("research-review-inspect.json"))))
        assertEquals("research-chat", snapshot.chatSession)
        val board = checkNotNull(snapshot.liveTeam)
        assertEquals("research-review-1-research", board.id)

        val card = board.activityCards.single()
        assertTrue(card.isResearch)
        assertEquals("research", card.kind)
        assertEquals("reviewing", card.phase)
        assertFalse(card.finished)
        assertEquals("research-review-1", card.runId)
        assertEquals("Compare solar vs grid batteries", card.title)
        assertEquals("Plan ready · starting in 8s…", card.status)
        assertEquals("detailed", card.depth)
        assertEquals("2", card.teamSize)
        assertEquals("auto", card.helperMode)
        assertEquals(ResearchCountdown(remainingSecs = 8, totalSecs = 10, paused = false), card.countdown)
        assertEquals(listOf("energy.gov"), card.activeSites)
        assertEquals(listOf(ResearchDomain("energy.gov", read = true)), card.domains)
        assertEquals(
            ResearchTelemetry(sitesFound = 1, pagesRead = 1, domainsCount = 1, searchesRun = 2, factsCount = 4),
            card.telemetry,
        )
        assertEquals(
            listOf(
                ResearchHelperBadge("angle:fact_checker", "Fact-checker", "🔎", "Primary sources & numbers", "research_angle"),
                ResearchHelperBadge("priya", "Priya", "🔬", "Researcher", "team_helper"),
            ),
            card.availableHelpers,
        )

        val row = card.rows.single()
        assertEquals("goal-0", row.id)
        assertEquals("research", row.kind)
        assertEquals("Check payback times", row.title)
        assertEquals("Working", row.state)
        assertEquals("energy.gov", row.activeSite)
        assertEquals(2, row.searchesRun)
        assertEquals(4, row.factsNoted)
        assertEquals("angle:fact_checker", row.helper?.id)
        assertEquals(listOf(ResearchSource("DOE Solar", "https://www.energy.gov/solar", "www.energy.gov", read = true)), row.sources)

        // When scrolled out of view, transcript appends liveTeam so the card remains accessible.
        assertEquals(board, transcript(snapshot).messages.single())
    }

    @Test
    fun parsesLegacyResearchFixtureBackwardsCompatibly() {
        val snapshot = checkNotNull(parseInspect(Json.parseToJsonElement(researchFixture("research-inspect.json"))))
        val card = checkNotNull(snapshot.liveTeam).activityCards.single()
        assertTrue(card.isResearch)
        assertEquals("researching", card.phase)
        assertFalse(card.finished)
        assertNull(card.runId)
        assertNull(card.depth)
        assertNull(card.teamSize)
        assertNull(card.helperMode)
        assertNull(card.countdown)
        assertNull(card.telemetry)
        assertTrue(card.availableHelpers.isEmpty())
        assertTrue(card.activeSites.isEmpty())
        assertTrue(card.domains.isEmpty())
        assertEquals(2, card.rows.size)
        assertEquals(
            listOf(
                ResearchSource("Lab study", "https://example.test/study", "example.test", read = true),
                ResearchSource("Field trials", "https://example.test/trials", "example.test", read = false),
            ),
            card.rows[0].sources,
        )
        assertNull(card.rows[0].id)
        assertNull(card.rows[0].helper)
    }

    @Test
    fun decodesReadyFeaturesFlagStrictly() {
        val gen = "01".repeat(32)
        val ses = "03".repeat(32)
        val base = """{"status":"ready","version":1,"generation":"$gen","session":"$ses","max_request_bytes":1024,"max_response_bytes":2048"""
        val withResearch = decodeResponse("""$base,"features":["workflows","research"]}""") as RemoteResponse.Ready
        assertEquals(setOf("workflows", "research"), withResearch.features)
        val withoutFeatures = decodeResponse("$base}") as RemoteResponse.Ready
        assertTrue(withoutFeatures.features.isEmpty())
        val malformed = decodeResponse("""$base,"features":["research",42,""]}""") as RemoteResponse.Ready
        assertEquals(setOf("research"), malformed.features)
    }

    @Test
    fun encodesResearchOperationsWithExactDesktopContract() {
        val gen = "01".repeat(32)
        val ses = "03".repeat(32)

        val pauseJson = encodeRequest(
            RemoteOperation.Research(gen, ses, 1, ResearchRequest.Pause("research-chat", "research-review-1")),
        )
        assertEquals(
            buildJsonObject {
                put("version", 1)
                put("operation", buildJsonObject {
                    put("op", "research")
                    put("generation", gen)
                    put("session", ses)
                    put("sequence", 1)
                    put("request", buildJsonObject {
                        put("act", "pause")
                        put("session_id", "research-chat")
                        put("run_id", "research-review-1")
                    })
                })
            }.toString(),
            pauseJson,
        )

        val autoConfig = ResearchLaunchConfig(
            depth = ResearchDepth.Short,
            teamSize = ResearchTeamSize.Auto,
            helperMode = ResearchHelperMode.Auto,
            selectedHelpers = emptyList(),
            enabledGoalIds = emptyList(),
            focusNote = "",
            countdownSecs = null,
            saveAsDefault = true,
        )
        val startAutoJson = encodeRequest(
            RemoteOperation.Research(gen, ses, 2, ResearchRequest.Start("research-chat", "research-review-1", autoConfig)),
        )
        val startAutoConfig = Json.parseToJsonElement(startAutoJson).jsonObject["operation"]!!
            .jsonObject["request"]!!.jsonObject["config"]!!.jsonObject
        assertEquals(JsonPrimitive("short"), startAutoConfig["depth"])
        assertEquals(JsonPrimitive("auto"), startAutoConfig["team_size"])
        assertEquals(JsonPrimitive("auto"), startAutoConfig["helper_mode"])
        assertEquals(JsonNull, startAutoConfig["countdown_secs"])
        assertEquals(JsonPrimitive(true), startAutoConfig["save_as_default"])

        val fixedConfig = ResearchLaunchConfig(
            depth = ResearchDepth.VeryDetailed,
            teamSize = ResearchTeamSize.Fixed(2),
            helperMode = ResearchHelperMode.Selected,
            selectedHelpers = listOf("angle:fact_checker", "priya", "priya"),
            enabledGoalIds = listOf("goal-0", "goal-1"),
            focusNote = "  Focus on residential payback  ",
            countdownSecs = 0,
            saveAsDefault = false,
        )
        val regenJson = encodeRequest(
            RemoteOperation.Research(gen, ses, 3, ResearchRequest.Regenerate("research-chat", "research-review-1", fixedConfig)),
        )
        val regenReq = Json.parseToJsonElement(regenJson).jsonObject["operation"]!!.jsonObject["request"]!!.jsonObject
        assertEquals("regenerate", regenReq["act"]!!.jsonPrimitive.content)
        val regenCfg = regenReq["config"]!!.jsonObject
        assertEquals(JsonPrimitive("very_detailed"), regenCfg["depth"])
        assertEquals(buildJsonObject { put("fixed", 2) }, regenCfg["team_size"])
        assertEquals(JsonPrimitive("selected"), regenCfg["helper_mode"])
        assertEquals(JsonArray(listOf(JsonPrimitive("angle:fact_checker"), JsonPrimitive("priya"))), regenCfg["selected_helpers"])
        assertEquals(JsonArray(listOf(JsonPrimitive("goal-0"), JsonPrimitive("goal-1"))), regenCfg["enabled_goal_ids"])
        assertEquals(JsonPrimitive("Focus on residential payback"), regenCfg["focus_note"])
        assertEquals(JsonPrimitive(0), regenCfg["countdown_secs"])
        assertEquals(JsonPrimitive(false), regenCfg["save_as_default"])

        val cancelJson = encodeRequest(
            RemoteOperation.Research(gen, ses, 4, ResearchRequest.Cancel("research-chat", "research-review-1")),
        )
        val cancelReq = Json.parseToJsonElement(cancelJson).jsonObject["operation"]!!.jsonObject["request"]!!.jsonObject
        assertEquals("cancel", cancelReq["act"]!!.jsonPrimitive.content)
    }

    @Test
    fun validatesIdsAndConvertsCardTeamSize() {
        assertNull(validateResearchRequest(ResearchRequest.Pause("chat-1", "run-1")))
        assertNotNull(validateResearchRequest(ResearchRequest.Pause("", "run-1")))
        assertNotNull(validateResearchRequest(ResearchRequest.Pause("chat-1", "   ")))
        assertNotNull(validateResearchRequest(ResearchRequest.Cancel("chat\n1", "run-1")))
        assertNotNull(validateResearchRequest(ResearchRequest.Cancel("a".repeat(161), "run-1")))

        assertEquals(ResearchTeamSize.Auto, ResearchTeamSize.fromCardLabel("auto"))
        assertEquals(ResearchTeamSize.Auto, ResearchTeamSize.fromCardLabel(null))
        assertEquals(ResearchTeamSize.Fixed(2), ResearchTeamSize.fromCardLabel("2"))
        assertEquals(ResearchTeamSize.Fixed(6), ResearchTeamSize.fromCardLabel("9"))
        assertEquals(ResearchTeamSize.Fixed(1), ResearchTeamSize.fromCardLabel("0"))
    }

    @Test
    fun clientTracksResearchFeatureAndNeverReplaysOnLostReply() = runTest {
        val desktop = FakeDesktop().apply {
            features = setOf("research")
            onResearch = { null }
        }
        val client = desktop.client()
        assertFalse(client.supportsResearch)
        assertTrue(client.research(ResearchRequest.Pause("chat-1", "run-1")) is Outcome.Ok)
        assertTrue(client.supportsResearch)

        desktop.dropReplyFor = "research"
        val lost = client.research(ResearchRequest.Cancel("chat-1", "run-1"))
        assertEquals(ErrorCode.OutcomeUnknown, (lost as Outcome.Failed).code)
        // Sent exactly once per call; never replayed after a lost reply.
        assertEquals(2, desktop.requests.count { it == "research" })

        val olderDesktop = FakeDesktop()
        val olderClient = olderDesktop.client()
        assertTrue(olderClient.inspect() is Outcome.Ok)
        assertFalse(olderClient.supportsResearch)
    }

    @Test
    fun sourceUrlFilterAllowsOnlySafePublicWebLinks() {
        assertTrue(safeResearchSourceUrl("https://www.energy.gov/solar"))
        assertTrue(safeResearchSourceUrl("http://example.org/report?page=2"))
        assertTrue(safeResearchSourceUrl("https://example.test/study"))

        val unsafe = listOf(
            "javascript:alert(1)",
            "file:///etc/passwd",
            "data:text/html,<script>alert(1)</script>",
            "https://user:pass@example.com/",
            "http://localhost:8080/",
            "http://127.0.0.1/admin",
            "https://printer.local/status",
            "https://internal.lan/doc",
            "https://example.com/bad path",
            "https://example.com/<script>",
            "https://example.com/" + "a".repeat(2000),
            "ftp://example.com/file",
        )
        for (url in unsafe) {
            assertFalse("Expected unsafe URL to be rejected: $url", safeResearchSourceUrl(url))
        }

        // Unsafe URLs inside JSON payloads are dropped during parsing.
        val raw = Json.parseToJsonElement(
            """
            [{
              "kind":"research",
              "phase":"researching",
              "title":"Safety test",
              "status":"Working",
              "rows":[{
                "title":"Check",
                "state":"Done",
                "detail":"",
                "sources":[
                  {"title":"Evil","url":"javascript:alert(1)","read":true},
                  {"title":"Good","url":"https://energy.gov/ok","read":true}
                ]
              }]
            }]
            """.trimIndent(),
        )
        val parsed = chatActivityCards(raw).single()
        assertEquals(listOf(ResearchSource("Good", "https://energy.gov/ok", "energy.gov", true)), parsed.rows.single().sources)
    }
}
