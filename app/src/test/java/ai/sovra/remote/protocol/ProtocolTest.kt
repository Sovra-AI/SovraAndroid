package ai.sovra.remote.protocol

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun fixture(name: String) = checkNotNull(ProtocolTest::class.java.getResource("/fixtures/$name")).readText().trim()

/** Fixtures are pretty-printed JSON; compare compact forms, which keep key order. */
private fun compact(text: String) = Json.parseToJsonElement(text).toString()

class ProtocolTest {
    @Test
    fun recognizesOnlyProjectPrefixesAndWholeShortcuts() {
        for (text in listOf(" @test", " /NOTE @test", "/project-note", "/todo\tCall", "/project-task",
            "/project-todo", "/project-meeting", "/new-meeting", "/project-help", "/project-commands",
            "/record screen", "/project-record")) {
            assertTrue(text, isProjectChatRequest(text))
        }
        for (text in listOf("", "mail@test", "Explain /note", "/notebook", "/recording", "/table")) {
            assertFalse(text, isProjectChatRequest(text))
        }
    }

    @Test
    fun sendsProjectCommandsOnceThroughTheRegularChatBox() = runTest {
        for (prompt in listOf(
            "@test add new note Budget: Allow €500",
            "/note @test Budget: Include delivery",
            "@project Kitchen refit: Link note Budget to meeting Weekly",
            "@test Add actions from meeting Weekly",
            "@test add todo to call Malik tomorrow at 9am",
            "@project Kitchen refit: Add todo to order tiles at 2027-05-14 09:00",
        )) {
            val desktop = FakeDesktop().apply { supportsAtomicSend = false }
            desktop.element("composer", "Message Sovra", "MultilineTextInput", 500.0)
            assertTrue(sendChatMessage(desktop.client(), prompt).first is Outcome.Ok)
            assertEquals(listOf(prompt), desktop.delivered.mapNotNull { it.text })
            assertEquals(1, desktop.delivered.count { it.key == "enter" })
        }
    }

    @Test
    fun rejectedProjectMessagesReturnTheDesktopExplanationWithoutRepeatingEnter() = runTest {
        for ((prompt, explanation) in listOf(
            "/note @missing Budget: Keep the quote" to "I couldn’t find that project. Type @ and choose a project.",
            "/project-meeting @test Weekly" to "This chat belongs to another project.",
            "/todo @test Call Malik" to "Send or remove your attachments before using a project shortcut.",
            "  @missing add todo to order tiles" to "I couldn’t find that project. Type @ and choose a project.",
            "@project Kitchen: read the file" to "Open the project before adding files, or remove these attachments first.",
            "@Kitchen read the notes" to "I couldn’t open that project. Your message hasn’t been sent. Open Projects and choose it there.",
            "@Kitchen check measurements" to "This project already had a draft. Review both parts before sending.",
        )) {
            val desktop = FakeDesktop().apply { supportsAtomicSend = false }
            desktop.chatSession = "home"
            desktop.element("composer", "Message Sovra", "MultilineTextInput", 500.0)
            desktop.element("old", "Already showing", "Alert")
            val attachment = prompt.contains("file")
            if (attachment) {
                val button = desktop.element("remove", "Remove file", "Button")
                desktop.replace(button, button.copy(composerAction = "remove"))
            }
            desktop.onDeliver = { input ->
                if (input.key == "enter") {
                    if (prompt.contains("measurements")) desktop.chatSession = "project"
                    desktop.element("alert", explanation, "Alert")
                }
            }
            val (sent, partial) = sendChatMessage(desktop.client(), prompt, if (attachment) "home" else null)
            assertEquals(explanation, (sent as? Outcome.Failed)?.message)
            assertTrue(partial)
            assertEquals(1, desktop.delivered.count { it.key == "enter" })
        }
    }

    @Test
    fun pageShortcutNeverSendsAnUnexpectedFileEvenIfItArrivesAfterTyping() = runTest {
        for (late in listOf(false, true)) {
            val desktop = FakeDesktop().apply { supportsAtomicSend = false }
            desktop.chatSession = "home"
            desktop.element("composer", "Message Sovra", "MultilineTextInput", 500.0)
            fun attach() {
                val button = desktop.element("remove", "Remove file", "Button")
                desktop.replace(button, button.copy(composerAction = "remove"))
            }
            if (late) desktop.onDeliver = { if (it.text != null) attach() } else attach()
            val (result, partial) = sendChatMessage(desktop.client(), "/groups")
            assertEquals(ErrorCode.InvalidRequest, (result as? Outcome.Failed)?.code)
            assertEquals(late, partial)
            assertFalse(desktop.delivered.any { it.key == "enter" })
            if (!late) assertTrue(desktop.delivered.isEmpty())
        }
    }

    @Test
    fun lateAttachmentRefusalAlsoKeepsTheDraft() = runTest {
        val desktop = FakeDesktop().apply { supportsAtomicSend = false }
        desktop.element("composer", "Message Sovra", "MultilineTextInput", 500.0)
        desktop.onDeliver = { if (it.key == "enter") desktop.attachmentNotice = "The photo is still loading." }
        val result = sendChatMessage(desktop.client(), "@Kitchen what’s in this photo?").first
        assertEquals("The photo is still loading.", (result as? Outcome.Failed)?.message)
        assertEquals(1, desktop.delivered.count { it.key == "enter" })
    }

    @Test
    fun staleAndNonComposerNoticesDoNotRejectProjectQuestions() = runTest {
        val desktop = FakeDesktop().apply { supportsAtomicSend = false }
        desktop.element("composer", "Message Sovra", "MultilineTextInput", 500.0)
        desktop.element("alert", "An unrelated desktop alert", "Alert")
        val client = desktop.client()
        assertTrue(sendChatMessage(client, "@Kitchen check the notes").first is Outcome.Ok)
        desktop.onDeliver = {
            if (it.key == "enter") {
                desktop.elements.clear()
                desktop.element("other", "Review the changes in Code", "Alert")
            }
        }
        assertTrue(sendChatMessage(client, "@Kitchen open code").first is Outcome.Ok)
    }

    @Test
    fun unconfirmedProjectSendAsksForVerificationAndNeverRepeatsEnter() = runTest {
        val desktop = FakeDesktop().apply { supportsAtomicSend = false }
        desktop.element("composer", "Message Sovra", "MultilineTextInput", 500.0)
        desktop.onDeliver = { if (it.key == "enter") desktop.windowClosed = true }
        val (sent, partial) = sendChatMessage(desktop.client(), "@Kitchen add todo to order tiles")
        assertEquals(ErrorCode.OutcomeUnknown, (sent as? Outcome.Failed)?.code)
        assertTrue(partial)
        assertEquals(1, desktop.delivered.count { it.key == "enter" })
    }

    @Test
    fun suggestionsSkipAmbiguousNamesAndNeverChangeAnExistingPrompt() {
        val projects = listOf("Kitchen refit", "Kitchen", "Kitchen", "Part: two").mapIndexed { i, s -> MeetingProject("p$i", s, 0) }
        assertEquals(listOf("Kitchen refit"), projectSuggestions("@kit", projects))
        assertEquals(listOf("Kitchen refit"), projectSuggestions("@project kitchen r", projects))
        assertTrue(projectSuggestions("@Kitchen add todo to send quotes", projects).isEmpty())
        assertTrue(projectSuggestions("@project Kitchen: ", projects).isEmpty())
    }

    @Test
    fun libraryWireMatchesDesktop() = runTest {
        fun request(name: String, query: JsonObject) {
            val operation = RemoteOperation.Data("01".repeat(32), "03".repeat(32), 3, query)
            assertEquals(compact(fixture("$name-request.json")), encodeRequest(operation))
        }
        val library = LibraryQuery()
        val raw = Json.parseToJsonElement(fixture("library-response.json"))
        val page = checkNotNull(libraryPage(raw, library))
        val saved = page.items.first()
        val project = page.projects.last()
        request("library", library.json())
        request("library-item", checkNotNull(saved.reader(0)))
        request("library-link", checkNotNull(saved.link(project, true)))
        request("project-chats", projectChatsQuery("kitchen"))
        assertEquals("kitchen", page.items[1].reader(0)?.textField("project"))
        assertNull(page.items.last().reader(0))
        val desktop = FakeDesktop().apply {
            records = mapOf("library" to raw,
                "library_item" to Json.parseToJsonElement(fixture("library-item-response.json")),
                "library_link" to Json.parseToJsonElement(fixture("library-link-response.json")),
                "project_chats" to Json.parseToJsonElement(fixture("project-chats-response.json")))
        }
        val client = desktop.client()
        assertEquals(ok(LibraryText("Delivery is on Monday.", null)), client.libraryItem(saved, 0))
        assertEquals("chat-1", (client.projectChats("kitchen") as Outcome.Ok).value.chats.single().id)
        assertEquals(ok(Unit), client.linkWork(library, saved, project, true))
        assertEquals(2164260864L, libraryText(Json.parseToJsonElement("""{"text":"x","next_offset":2164260864}"""), 0)?.next)
    }

    @Test
    fun meetingWireMatchesDesktop() {
        val request = MeetingDraft("kitchen", "visit-1", 0, "Site visit", "Measurements agreed.\nAction: Call Malik")
        val operation = RemoteOperation.Data("01".repeat(32), "03".repeat(32), 7, request.query())
        assertEquals(compact(fixture("save-meeting-request.json")), encodeRequest(operation))
        val value = Json.parseToJsonElement(fixture("meeting-response.json"))
        val result = checkNotNull(meetingDetail(value, request.project, request.id))
        assertEquals(request.notes, result.notes)
        assertEquals(1, result.added)
        assertEquals(
            MeetingCard("Call Malik", 1, "Call Malik", "To do", false, boardId = "main", boardName = "Main board"),
            result.cards.single(),
        )
        assertEquals(listOf(BoardSummary("main", "Main board", 0)), result.boards)
        val timed = Json.parseToJsonElement(value.toString().replace("\"archived\"", "\"reminder\":\"2028-04-01T09:00\",\"archived\""))
        assertEquals("2028-04-01T09:00", meetingDetail(timed, request.project, request.id)?.cards?.single()?.reminder)
        assertNull(meetingDetail(value, "other", request.id))
        assertNull(meetingDetail(value, request.project, "other"))
        for ((old, new) in listOf("to_do" to "not_a_column", "card_id" to "other", "action_count" to "total")) {
            assertNull(meetingDetail(Json.parseToJsonElement(value.toString().replace(old, new)), request.project, request.id))
        }
    }

    @Test
    fun deepResearchShowsProgressAndSourcesBeforeTheAnswer() {
        val snapshot = checkNotNull(parseInspect(Json.parseToJsonElement(fixture("research-inspect.json"))))
        val card = transcript(snapshot).messages.single().activityCards.single()
        assertEquals("researching", card.phase)
        assertFalse(card.finished)
        assertEquals("Working", card.rows.last().state)
        val sources = card.sources
        assertEquals(listOf("Lab study", "Field trials"), sources.map { it.title })
        assertEquals(listOf(true, false), sources.map { it.read })
        assertEquals("example.test", sources.first().host)
        assertEquals("https://example.test/study", sources.first().url)
        assertTrue(card.rows.last().sources.isEmpty())
    }

    @Test
    fun partialReportsDoNotClaimAllStepsFinished() {
        for (status in listOf("Partial report ready in chat", "Partial report saved. Review the gaps in the report.")) {
            val card = ActivityCard("Study", status, emptyList(), phase = "done", finished = true)
            assertTrue(card.partial)
            assertFalse(card.interrupted)
            assertFalse(card.copy(status = "Your research report is saved").partial)
        }
    }

    @Test
    fun clippedReportsReadTheMatchingStepsAndEarlierDocumentAnswersTogether() {
        val desktop = FakeDesktop()
        val article = desktop.element("article", "Excerpt…", "Article")
        val report = article.copy(messageId = "research-7-closing", chatMessageIndex = 19)
        val view = desktop.snapshot().copy(chatSession = "chat", elements = listOf(report))
        assertEquals(DataQuery.Messages("chat", before = 20, limit = 2), chatUpdateQuery("chat", view))
        val mixed = view.copy(elements = listOf(article.copy(messageId = "document", chatMessageIndex = 16), report))
        assertEquals(DataQuery.Messages("chat", before = 20, limit = 4), chatUpdateQuery("chat", mixed))
    }

    @Test
    fun onlyExplicitResearchSourcesOpenAndReadingTakesPrecedence() {
        val bad = listOf("file:///tmp/f", "javascript:alert(1)", "sovra://remote-control", "https://localhost",
            "http://192.168.0.1", "http://[::1]", "http://0x7f.0x1", "http://127.1", "https://host.lan",
            "https://dev.local.", "http://secret@example.com", "https://example.com:99999",
            "https://example.com/a b", "https://abc.localhost", "https://example.com%2f@local", "https://example.com\\@localhost")
        for (url in bad) assertNull(url, researchHost(url))
        val card = chatActivityCards(Json.parseToJsonElement("""
            [{"kind":"research","phase":"done","finished":true,"status":"Stopped","title":"Study","rows":[
              {"title":"First","state":"Done","sources":[{"url":"https://example.com/a","read":"true"},{"url":"http://localhost"}]},
              {"title":"Next","state":"Couldn’t finish","sources":[{"title":"Paper","url":"https://example.com/a","read":true}]}]}]
        """)).single()
        assertTrue(card.finished)
        assertTrue(card.interrupted)
        assertFalse(card.rows.first().sources.single().read)
        assertEquals("Paper", card.sources.single().title)
    }

    @Test
    fun aSavedInterruptionWinsOverAStaleMatchingBoard() {
        val page = Json.parseToJsonElement("""
          {"chat":"one","messages":[
           {"from":"sovra","id":"research-6-research","activity_cards":[{"title":"Question","kind":"research",
            "phase":"done","finished":true,"status":"Stopped","rows":[{"title":"Study","state":"Done",
            "sources":[{"title":"Source","url":"https://example.test/study","read":true}]}]}]}]}
        """)
        val update = requireNotNull(parseChatUpdate("one", page))
        val active = ActivityCard("Question", "Reviewing sources", emptyList(), phase = "researching")
        val seen = Transcript(listOf(Message("research-6-research", false, "", activityCards = listOf(active))), false, active.status)
        val done = update.complete(seen)
        assertNull(done.working)
        val stopped = done.messages.single().activityCards.single()
        assertTrue(stopped.finished)
        assertTrue(stopped.interrupted)
        assertEquals("https://example.test/study", stopped.sources.single().url)
        val other = seen.copy(messages = listOf(seen.messages.single().copy(id = "research-7-research")))
        assertEquals(other, update.complete(other))
    }

    @Test
    fun offscreenResearchIsPairedOnlyWithItsOwnReport() {
        val page = Json.parseToJsonElement("""
          {"chat":"one","messages":[
           {"from":"sovra","id":"research-3-research","activity_cards":[{"title":"Question","kind":"research","phase":"done","finished":true}]},
           {"from":"sovra","id":"research-3-closing","text":"Full report"}]}
        """)
        val update = requireNotNull(parseChatUpdate("one", page))
        val seen = Transcript(listOf(Message("research-3-closing", false, "Short")), false, null)
        val complete = update.complete(seen)
        assertEquals(listOf("research-3-research", "research-3-closing"), complete.messages.map { it.id })
        assertEquals("Full report", complete.messages.last().text)
        assertEquals(complete, update.complete(complete))
        val unrelated = Transcript(listOf(Message("user", true, "next question")), false, null)
        assertEquals(unrelated, update.complete(unrelated))
        val mismatch = Json.parseToJsonElement(page.toString().replace("3-research", "2-research"))
        assertEquals("Full report", requireNotNull(parseChatUpdate("one", mismatch)).complete(seen).messages.single().text)
    }

    @Test
    fun groupsReturnsNamesWithoutSendingAnythingToChat() = runTest {
        val desktop = FakeDesktop()
        desktop.onRead = { query ->
            assertEquals(compact(fixture("groups-request.json")), encodeRequest(
                RemoteOperation.Data("01".repeat(32), "03".repeat(32), 7, query)))
            Json.parseToJsonElement(fixture("groups-response.json")).jsonObject
        }
        val client = desktop.client()
        assertEquals("Sovra groups on this computer\n• Family\n• Garden club", client.groupSummary())
        desktop.onRead = { Json.parseToJsonElement("""{"summary":42}""").jsonObject }
        assertNull(client.groupSummary())
        assertTrue(desktop.delivered.isEmpty())
    }

    @Test
    fun rejectsSetupForAnotherSkillOrConnector() = runTest {
        val base = fixture("connector-status-response.json")
        val available = Json.parseToJsonElement(base.replace("installing", "not_connected")).jsonObject
        for (wrong in listOf(base.replace("browse-the-web", "voice"), base.replace("chrome", "github"))) {
            val mismatch = Json.parseToJsonElement(wrong).jsonObject
            val desktop = FakeDesktop()
            val client = desktop.client()
            desktop.onRead = { mismatch }
            assertTrue(client.connectorStatus("chrome", "browse-the-web") is Outcome.Failed)
            assertTrue(client.installConnector("chrome", "browse-the-web") is Outcome.Failed)
            assertFalse(desktop.requests.contains("data:install_connector"))
            desktop.onRead = { if (it.textField("kind") == "connector_status") available else mismatch }
            assertTrue(client.installConnector("chrome", "browse-the-web") is Outcome.Failed)
            assertEquals(1, desktop.requests.count { it == "data:install_connector" })
        }
        val connector = Json.parseToJsonElement(base).jsonObject["connector"]
        val row = """{"name":"voice","title":"Voice","description":"","argument_hint":"","connector":$connector}"""
        assertNull(parseWorkspaceSkills(Json.parseToJsonElement("""{"skills":[$row]}"""))!!.single().connector)
    }

    @Test
    fun setupAlreadyRunningReadyOrDesktopOnlyNeverStartsAgain() = runTest {
        val base = fixture("connector-status-response.json")
        val desktop = FakeDesktop()
        val client = desktop.client()
        for (reply in listOf(base, base.replace("installing", "connected"),
            base.replace("installing", "needs_setup").replace("true", "false"))) {
            desktop.onRead = { Json.parseToJsonElement(reply).jsonObject }
            assertTrue(client.installConnector("chrome", "browse-the-web") is Outcome.Ok)
        }
        assertEquals(List(3) { "data:connector_status" }, desktop.requests.filter { it.startsWith("data:") })
    }

    @Test
    fun connectorSetupRequiresAnInspectionInTheSessionThatCheckedStatus() = runTest {
        val available = Json.parseToJsonElement(
            fixture("connector-status-response.json").replace("installing", "not_connected")
        ).jsonObject
        for (closed in listOf(true, false)) {
            val desktop = FakeDesktop()
            desktop.onRead = { available }
            desktop.windowClosed = closed
            if (!closed) desktop.dropReplyFor = "inspect"
            val result = desktop.client().installConnector("chrome", "browse-the-web")
            assertTrue(result is Outcome.Failed)
            assertFalse("data:install_connector" in desktop.requests)
        }
    }

    @Test
    fun lostSetupReplyRecoversByStatusOnly() = runTest {
        val base = fixture("connector-status-response.json")
        val desktop = FakeDesktop()
        var started = false
        desktop.onRead = {
            if (it.textField("kind") == "install_connector") started = true
            Json.parseToJsonElement(base.replace("installing", if (started) "connected" else "not_connected")).jsonObject
        }
        desktop.dropReplyFor = "install_connector"
        val result = desktop.client().startConnectorSetup("chrome", "browse-the-web")
        assertEquals(ConnectorPhase.Connected, (result as Outcome.Ok).value.phase)
        assertEquals(listOf("data:connector_status", "data:install_connector", "data:connector_status"),
            desktop.requests.filter { it.startsWith("data:") })
    }

    @Test
    fun pollingStopsAndCanBeRestartedAfterTimeoutOrLostConnection() = runTest {
        val setup = parseConnectorResponse(Json.parseToJsonElement(fixture("connector-status-response.json")))!!
        var calls = 0
        val timeout = watchConnector({ calls++; ok(setup) }) {}
        assertTrue(timeout != null)
        assertEquals(90, calls)
        calls = 0
        assertEquals("Offline", watchConnector({ calls++; fail(ErrorCode.Unreachable, "Offline") }) {})
        assertEquals(5, calls)
        val updates = mutableListOf<ConnectorSetup>()
        val ready = setup.copy(phase = ConnectorPhase.Connected, ready = true)
        assertNull(watchConnector({ ok(ready) }) { updates.add(it) })
        assertEquals(listOf(ready), updates)
    }

    @Test
    fun connectorStatusAndInstallMatchDesktopFixturesByteForByte() = runTest {
        assertEquals(
            compact(fixture("connector-status-request.json")),
            encodeRequest(
                RemoteOperation.Data("01".repeat(32), "03".repeat(32), 8, connectorStatusQuery("chrome", "browse-the-web")),
            ),
        )
        assertEquals(
            compact(fixture("connector-install-request.json")),
            encodeRequest(
                RemoteOperation.Data("01".repeat(32), "03".repeat(32), 9, installConnectorQuery("chrome", "browse-the-web")),
            ),
        )

        val expected = ConnectorSetup(
            id = "chrome",
            skill = "browse-the-web",
            title = "Chrome helper",
            kind = "helper",
            phase = ConnectorPhase.Installing,
            ready = false,
            canInstallInChat = true,
            summary = "Install the Chrome helper so Sovra can open websites in a visible browser window.",
            actionLabel = "Install Chrome helper",
            fallbackTab = "plugins",
            fallbackLabel = "Open Plugins",
            percent = 55,
            error = null,
            steps = listOf(
                ConnectorStep("Check Google Chrome", ConnectorStepState.Completed, "Checking browser installation."),
                ConnectorStep("Install the Sovra Chrome helper", ConnectorStepState.InProgress, "Preparing the helper on this computer…"),
                ConnectorStep("Connect Chrome to Sovra", ConnectorStepState.Pending, ""),
            ),
        )

        val desktop = FakeDesktop()
        var installationAllowed = false
        desktop.onRead = { query ->
            when (query.textField("kind")) {
                "connector_status" -> {
                    assertEquals("chrome", query.textField("connector"))
                    assertEquals("browse-the-web", query.textField("skill"))
                    val reply = fixture("connector-status-response.json")
                    Json.parseToJsonElement(if (installationAllowed) reply.replace("installing", "not_connected") else reply).jsonObject
                }
                "install_connector" -> {
                    assertEquals("chrome", query.textField("connector"))
                    assertEquals("browse-the-web", query.textField("skill"))
                    Json.parseToJsonElement(fixture("connector-install-response.json")).jsonObject
                }
                else -> null
            }
        }
        val client = desktop.client()
        assertEquals(expected, (client.connectorStatus("chrome", "browse-the-web") as Outcome.Ok).value)
        // A fresh status in the same session must allow the action.
        installationAllowed = true
        assertEquals(expected, (client.installConnector("chrome", "browse-the-web") as Outcome.Ok).value)
        assertTrue(desktop.delivered.isEmpty())
        assertEquals(listOf("data:connector_status", "control:inspect", "data:install_connector"),
            desktop.requests.takeLast(3))

        // install_connector is a mutation: a dropped reply returns OutcomeUnknown and is never replayed.
        desktop.requests.clear()
        desktop.dropReplyFor = "install_connector"
        val lost = client.installConnector("chrome", "browse-the-web")
        assertEquals(ErrorCode.OutcomeUnknown, (lost as Outcome.Failed).code)
        assertEquals(1, desktop.requests.count { it == "data:install_connector" })
    }

    @Test
    fun teamProgressIsVisibleBeforeAnyHelperHasWritten() {
        val snapshot = checkNotNull(parseInspect(Json.parseToJsonElement(fixture("chat-activity-inspect.json"))))
        val (board, reply) = transcript(snapshot).messages
        assertEquals("team-board", board.id)
        assertEquals("", board.text)
        assertEquals(ActivityRow("Priya", "Working", "Researcher"), board.activityCards.single().rows.single())
        assertEquals(ChatSpeaker("Priya", "Researcher"), reply.speaker)
        val scrolled = snapshot.copy(elements = snapshot.elements.filter { it.messageId != board.id })
        assertEquals(board, transcript(scrolled).messages.last())
        val older = snapshot.copy(
            elements = snapshot.elements.map { it.copy(activityCards = emptyList()) },
            liveTeam = null,
        )
        assertEquals(listOf("priya-reply"), transcript(older).messages.map { it.id })
    }

    @Test
    fun placesFixtureParsesThroughInspectAndTranscript() {
        val snapshot = checkNotNull(parseInspect(Json.parseToJsonElement(fixture("chat-places-inspect.json"))))
        val message = transcript(snapshot).messages.single()
        assertEquals("places-msg-1", message.id)
        assertEquals(3, message.places.size)
        assertEquals("The Warehouse Gym – Jumeirah Park", message.places[0].name)
        assertTrue(message.places[0].hasCoordinates)
        assertTrue(message.places[1].hasCoordinates)
        assertFalse(message.places[2].hasCoordinates)
    }

    @Test
    fun onlyTheNewFileInThisChatOpens() {
        val file = ChatAttachment("found-file-2", "Notes.odt", "application/octet-stream")
        val messages = listOf(Message("1", true, "Open Notes.odt", listOf(file)))
        val request = FileRequest("a", "Open Notes.odt", emptySet())
        assertEquals(file, request.result(messages, "a"))
        assertNull(request.result(messages, "b"))
        assertNull(request.copy(previous = setOf(file.id)).result(messages, "a"))
        assertNull(request.result(messages + Message("2", true, "Next"), "a"))
    }

    @Test
    fun transfersSentFileAsBinaryAcrossChunks() = runTest {
        val desktop = FakeDesktop()
        desktop.onRead = { query ->
            val offset = query.numberField("offset")!!.toInt()
            assertEquals("attachment", query.textField("kind"))
            assertEquals("chat-42", query.textField("chat"))
            if (offset == 0) {
                assertEquals(compact(fixture("attachment-request.json")), encodeRequest(RemoteOperation.Data("01".repeat(32), "03".repeat(32), 2, query)))
            }
            buildJsonObject {
                put("id", "file-1"); put("name", "test.bin"); put("offset",offset)
                put("data", if (offset == 0) "/wA=" else "AQ==")
                put("next", if (offset == 0) JsonPrimitive(2) else JsonNull)
            }
        }
        val result = desktop.client().fetchAttachment("chat-42", ChatAttachment("file-1", "test.bin","application/octet-stream"))
        val (name, contents) = (result as Outcome.Ok).value
        assertEquals("test.bin",name)
        org.junit.Assert.assertArrayEquals(byteArrayOf(-1,0,1),contents)
    }

    @Test
    fun transfersAnInteractiveWebsiteWithoutLosingUtf8Bytes() = runTest {
        val first = " ".repeat(65532) + "🌱"
        val last = "<button onclick='this.textContent=1'>Count</button>"
        val desktop = FakeDesktop()
        val offsets = mutableListOf<Int>()
        desktop.onRead = { query ->
            assertEquals("code-session", query.textField("chat"))
            when (query.textField("kind")) {
                "outputs" -> Json.parseToJsonElement(fixture("outputs-response.json")).jsonObject
                "output" -> buildJsonObject {
                    val at = query.numberField("offset")!!.toInt()
                    offsets += at
                    put("id", "result"); put("updated_at_ms", 12); put("offset", at)
                    put("text", if (at == 0) first else last)
                    put("next", if (at == 0) JsonPrimitive(65536) else JsonNull)
                }
                else -> null
            }
        }
        val client = desktop.client()
        val item = (client.outputs("code-session") as Outcome.Ok).value.single()
        val received = (client.fetchOutput("code-session", item) as Outcome.Ok).value
        assertEquals(first + last, received.toString(Charsets.UTF_8))
        assertEquals(listOf(0, 65536), offsets)
        assertTrue(desktop.delivered.isEmpty())
    }

    @Test
    fun readsTheDesktopProgressPicture() {
        val item = parseOutputs(Json.parseToJsonElement(fixture("preview-outputs-response.json")))!!.single()
        assertTrue(item.isProgressPreview)
        assertEquals("preview.png", item.fileName)
        assertEquals(false, item.isWebsite)
    }

    @Test
    fun aScreenFromTheComputerOpensAsWordsNeverAsAPage() {
        // A screen built with /build-ui runs only in Sovra on the computer. The phone gets a
        // plain-words document about it, so it must never be treated as a website here.
        val item = parseOutputs(Json.parseToJsonElement(fixture("screen-outputs-response.json")))!!.single()
        assertEquals("document", item.kind)
        assertEquals("screen.md", item.fileName)
        assertEquals(false, item.isWebsite)
        assertEquals(false, item.isProgressPreview)
    }

    @Test
    fun readsTheDesktopWebsiteResult() {
        val outputs = parseOutputs(Json.parseToJsonElement(fixture("outputs-response.json")))
        assertEquals(listOf(SavedOutput("result", "Counter", "webpage", "Counter.html", 12)), outputs)
    }

    @Test
    fun requestsMatchTheDesktopFixturesByteForByte() {
        assertEquals(compact(fixture("attach-photo-request.json")), encodeRequest(
            RemoteOperation.Control("01".repeat(32), "03".repeat(32), 1, "observed", UiRequest.AttachPhoto("chat-1", "/9j/"))))
        assertEquals(compact(fixture("hello-request.json")), encodeRequest(RemoteOperation.Hello))
        assertEquals(compact(fixture("disconnect-request.json")), encodeRequest(RemoteOperation.Disconnect))
        assertEquals(compact(fixture("pair-request.json")), encodeRequest(RemoteOperation.Pair("02".repeat(32), "My phone")))
        assertEquals(
            compact(fixture("inspect-request.json")),
            encodeRequest(RemoteOperation.Control("01".repeat(32), "03".repeat(32), 1, null, UiRequest.Inspect)),
        )
        assertEquals(
            compact(fixture("open-project-chat-request.json")),
            encodeRequest(RemoteOperation.Control("00".repeat(31) + "01", "00".repeat(31) + "02",
                1, "0123456789abcdef", UiRequest.OpenProjectChat("project-1", "chat-1"))),
        )
        assertEquals(
            compact(fixture("send-chat-request.json")),
            encodeRequest(
                RemoteOperation.Control(
                    "00".repeat(31) + "01",
                    "00".repeat(31) + "02",
                    1,
                    "0123456789abcdef",
                    UiRequest.SendChat(chat = "chat-1", text = "Summarise today's notes", expectAttachments = false),
                ),
            ),
        )
        assertEquals(
            compact(fixture("send-code-request.json")),
            encodeRequest(
                RemoteOperation.Control(
                    "00".repeat(31) + "01",
                    "00".repeat(31) + "02",
                    1,
                    "0123456789abcdef",
                    UiRequest.SendCode(session = "code-1", text = "Run the test suite"),
                ),
            ),
        )
        assertEquals(
            compact(fixture("data-request.json")),
            encodeRequest(RemoteOperation.Data("01".repeat(32), "03".repeat(32), 2, DataQuery.Messages("chat-42", 150, 50).toJson())),
        )
    }

    @Test
    fun decodesDesktopRepliesStrictly() {
        // The computer says where it is now; the phone saves it for the next dial.
        assertEquals(
            PeerAddress("02".repeat(32), "https://use1-1.relay.n0.iroh.link./", listOf("203.0.113.10:49152", "192.168.1.20:49152")),
            (decodeResponse(fixture("ready-response.json")) as RemoteResponse.Ready).address,
        )
        val named = decodeResponse(fixture("named-ready-response.json")) as RemoteResponse.Ready
        assertEquals("Work & travel", named.computerName)
        assertEquals((decodeResponse(fixture("ready-response.json")) as RemoteResponse.Ready).address, named.address)
        // An older computer sends none, and a damaged one is dropped, not a failed Hello.
        val ready = """{"status":"ready","version":1,"generation":"${"01".repeat(32)}","session":"${"03".repeat(32)}","max_request_bytes":1,"max_response_bytes":1"""
        assertNull((decodeResponse("$ready}") as RemoteResponse.Ready).address)
        fun name(json: String) = (decodeResponse("""$ready,"computer_name":$json}""") as RemoteResponse.Ready).computerName
        assertNull((decodeResponse("$ready}") as RemoteResponse.Ready).computerName)
        assertEquals("Work", name("\" Work \""))
        assertEquals("", name("\"\""))
        assertNull(name("123"))
        assertNull(name("\"  \""))
        assertNull(name("\"Work\\nHome\""))
        assertNull(name("\"" + "é".repeat(41) + "\""))
        assertNull((decodeResponse("""$ready,"address":{"device":"zz","relay":null,"addrs":[]}}""") as RemoteResponse.Ready).address)
        assertTrue(decodeResponse(fixture("error-response.json")) is RemoteResponse.Error)
        assertFalse((decodeResponse(fixture("error-response.json")) as RemoteResponse.Error).windowClosed)
        // "The window is closed" keeps the `disabled` code and adds a flag.
        val closed = decodeResponse(fixture("error-window-closed-response.json")) as RemoteResponse.Error
        assertEquals(ErrorCode.Disabled, closed.code)
        assertTrue(closed.windowClosed)
        // Without the flag `disabled` still means access was switched off, as from an older computer.
        fun error(code: String, detail: String) = decodeResponse("""{"status":"error","code":"$code","message":"x"$detail}""") as RemoteResponse.Error
        assertFalse(error("disabled", "").windowClosed)
        assertFalse(error("disabled", ""","detail":{}""").windowClosed)
        assertFalse(error("disabled", ""","detail":{"window_closed":false}""").windowClosed)
        assertFalse(error("disabled", ""","detail":{"window_closed":"true"}""").windowClosed)
        assertFalse(error("disabled", ""","detail":null""").windowClosed)
        // Fields added to `detail` later are ignored, and the flag means nothing beside another code.
        assertTrue(error("disabled", ""","detail":{"window_closed":true,"later":1}""").windowClosed)
        assertFalse(error("busy", ""","detail":{"window_closed":true}""").windowClosed)
        assertEquals(RemoteResponse.Paired, decodeResponse("""{"status":"paired"}"""))
        assertNull(decodeResponse("""{"status":"error","code":"made_up","message":"x"}"""))
        assertNull(decodeResponse("""{"status":"ready","version":1}"""))
        assertNull(decodeResponse("not json"))
    }

    @Test
    fun validatesInputLikeTheDesktop() {
        assertNotNull(validateUiRequest(UiRequest.Click("")))
        assertNotNull(validateUiRequest(UiRequest.Scroll("x", 101)))
        assertNotNull(validateUiRequest(UiRequest.Type("a".repeat(4097))))
        assertNotNull(validateUiRequest(UiRequest.Type("é".repeat(2049))))
        assertNull(validateUiRequest(UiRequest.Type("hello world")))
        assertNotNull(validateUiRequest(UiRequest.SendChat(chat = null, text = "   ")))
        assertNotNull(validateUiRequest(UiRequest.SendChat(chat = null, text = "hi\u0000")))
        assertNotNull(validateUiRequest(UiRequest.SendChat(chat = null, text = "a".repeat(MAX_SEND_TEXT_BYTES + 1))))
        assertNotNull(validateUiRequest(UiRequest.SendChat(chat = null, text = "look", expectAttachments = true)))
        assertNotNull(validateUiRequest(UiRequest.SendChat(chat = "bad\nid", text = "hi")))
        assertNull(validateUiRequest(UiRequest.SendChat(chat = "chat-1", text = "a".repeat(MAX_SEND_TEXT_BYTES), expectAttachments = true)))
        assertNotNull(validateUiRequest(UiRequest.SendCode(session = null, text = " ")))
        assertNotNull(validateUiRequest(UiRequest.SendCode(session = "bad\tid", text = "fix")))
        assertNull(validateUiRequest(UiRequest.SendCode(session = "code-1", text = "Run tests")))
    }

    @Test
    fun decodesAPairingLinkFromTheDesktopEncoder() {
        val named = fixture("named-pairing-link.txt")
        assertEquals("Work & travel", decodeTicket(named)?.computerName)
        assertNull(decodeTicket(named.replace("Work", "w".repeat(81))))
        assertNull(decodeTicket(named.replace("computer_name", "extra")))
        val ticket = decodeTicket(fixture("pairing-link.txt"))!!
        assertNull(ticket.computerName)
        assertEquals("01".repeat(32), ticket.address.device)
        assertEquals("https://euw1-1.relay.n0.iroh.link./", ticket.address.relay)
        assertEquals(listOf("192.168.1.20:51234", "[fe80::1]:51234"), ticket.address.addrs)
        assertEquals("02".repeat(32), ticket.secret)
        val link = fixture("pairing-link.txt")
        for (bad in listOf("$link&extra=x", "$link#fragment", link.replace("sovra:", "https:"), link.replace("ticket=", "tickets="), "x".repeat(2049))) {
            assertNull(bad, decodeTicket(bad))
        }
        assertTrue(isSocketAddress("10.0.0.1:443"))
        assertTrue(isSocketAddress("[2001:db8::1]:443"))
        assertTrue(!isSocketAddress("256.0.0.1:443"))
    }

    @Test
    fun pairsThenControlsWithFreshRevisions() = runTest {
        val desktop = FakeDesktop()
        val client = RemoteClient(desktop.transport(), null)
        val paired = client.pair(decodeTicket(fixture("pairing-link.txt").replace("01".repeat(32), DESKTOP))!!, "Phone")
        assertTrue(paired.toString(), paired is Outcome.Ok)
        val button = desktop.element("send", "Send", "Button")
        assertTrue(client.act(Intent.Click(button.ref())) is Outcome.Ok)
        assertEquals(listOf(Input("click", "send")), desktop.delivered)
    }

    @Test
    fun neverReplaysInputWhoseReplyWasLost() = runTest {
        val desktop = FakeDesktop()
        val client = desktop.client()
        desktop.dropReplyFor = "type"
        val result = client.act(Intent.Type("hello"))
        assertEquals(ErrorCode.OutcomeUnknown, (result as Outcome.Failed).code)
        assertEquals(1, desktop.delivered.size)
    }

    @Test
    fun reportsADisabledComputer() = runTest {
        val desktop = FakeDesktop()
        val client = desktop.client()
        desktop.enabled = false
        assertEquals(ErrorCode.Disabled, (client.inspect() as Outcome.Failed).code)
    }

    @Test
    fun matchesMediaFixturesByteForByteAndParsesResponses() {
        val req = RemoteOperation.Data(
            generation = "01".repeat(32),
            session = "03".repeat(32),
            sequence = 2,
            query = DataQuery.Media(
                source = ChatMediaSource.Recording(
                    projectId = "kitchen",
                    name = "2026-12-25T17-59-58.000 UTC - Computer audio.wav",
                    recordedAtMs = 1798219998000L,
                ),
                offset = 0,
                thumbnail = false,
            ).toJson(),
        )
        assertEquals(compact(fixture("media-request.json")), encodeRequest(req))

        val chunk = parseMediaChunk(Json.parseToJsonElement(fixture("media-response.json")))
        assertNotNull(chunk)
        assertEquals("recording", chunk!!.sourceKind)
        assertEquals("audio/wav", chunk.mime)
        assertEquals(ChatMediaKind.Audio, chunk.mediaKind)
        assertEquals(12L, chunk.totalBytes)
        assertEquals(42000L, chunk.durationMs)
        assertNull(chunk.next)

        val inspectJson = Json.parseToJsonElement(fixture("chat-media-inspect.json")).jsonObject
        val parsedView = parseInspect(inspectJson)
        assertNotNull(parsedView)
        val inspectItems = parsedView!!.elements[0].mediaItems
        assertEquals(2, inspectItems.size)
        assertEquals("rec-1", inspectItems[0].id)
        assertEquals(ChatMediaKind.Audio, inspectItems[0].mediaKind)
        assertEquals(ChatMediaSource.Recording("kitchen", "2026-12-25T17-59-58.000 UTC - Computer audio.wav", 1798219998000L), inspectItems[0].source)
        assertEquals("art-1", inspectItems[1].id)
        assertEquals(ChatMediaKind.Document, inspectItems[1].mediaKind)
        assertEquals("# Summary\nRevenue grew 12%.", inspectItems[1].previewText)
        assertEquals(2, transcript(parsedView).messages[0].mediaItems.size)

        val messagesUpdate = parseChatUpdate("chat-42", Json.parseToJsonElement(fixture("messages-media-response.json")))
        assertNotNull(messagesUpdate)
        assertEquals(2, messagesUpdate!!.mediaItemsByMessage["msg-1"]?.size)
        val merged = messagesUpdate.complete(
            Transcript(listOf(Message("msg-1", fromYou = false, text = "Here is your recording and quarterly report.")), false, null),
        )
        assertEquals(2, merged.messages[0].mediaItems.size)
    }
}
