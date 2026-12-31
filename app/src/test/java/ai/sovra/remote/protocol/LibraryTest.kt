package ai.sovra.remote.protocol

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class LibraryTest {
    private val query = LibraryQuery()
    private val response = """{
        "projects":[{"id":"p","name":"Kitchen","revision":3},{"id":"q","name":"Garden","revision":9}],
        "items":[{"id":"a","title":"Estimate","kind":"saved","updated_at_ms":12,
                  "projects":["p"],"origin":"p","detail":"Document"}],
        "next_offset":null
    }"""
    private val raw = Json.parseToJsonElement(response)
    private val page = checkNotNull(libraryPage(raw, query))
    private val work = page.items.single()
    private val target = page.projects.last()

    @Test fun requestsAndReadsAreScopedToTheSelection() {
        val scoped = LibraryQuery("p", LibraryKind.Saved, " Estimate ", 40)
        assertEquals(Json.parseToJsonElement("""{"kind":"library","project":"p","filter":"saved","query":"Estimate","offset":40}"""), scoped.json())
        assertEquals(page, libraryPage(raw, scoped))
        assertNull(libraryPage(raw, scoped.copy(project = "q")))
        assertNull(libraryPage(raw, scoped.copy(filter = LibraryKind.Note)))
        assertNull(libraryPage(Json.parseToJsonElement(response.replace("null", "40")), scoped))
        assertNull(libraryPage(Json.parseToJsonElement(response.replace("null", "-1")), scoped))
        assertNull(libraryPage(Json.parseToJsonElement(response.replace("\"q\"", "\"p\"")), scoped))
        assertNull(work.link(page.projects.first(), false))
        assertNull(work.copy(kind = LibraryKind.File).link(target, true))
        assertNull(work.copy(kind = LibraryKind.Recording).reader(0))
        assertEquals(Json.parseToJsonElement("""{"kind":"library_item","item_kind":"note","id":"a","updated_at_ms":12,"project":"p","offset":777}"""),
            work.copy(kind = LibraryKind.Note).reader(777))
        assertFalse(checkNotNull(work.reader(0)).containsKey("project"))
        assertEquals("p", checkNotNull(work.reader(0, scope = "p")).textField("project"))
        assertNull(libraryText(Json.parseToJsonElement("""{"text":"hello","next_offset":7}"""), 7))
        assertEquals(LibraryText("hello", 9), libraryText(Json.parseToJsonElement("""{"text":"hello","next_offset":9}"""), 4))
        assertEquals(LibraryText("", 9), libraryText(Json.parseToJsonElement("""{"text":"","next_offset":9}"""), 0))
        assertEquals(LibraryText("ok", null), libraryText(Json.parseToJsonElement("""{"text":"ok"}"""), 0))
        assertEquals("Some recordings unavailable.", libraryPage(Json.parseToJsonElement(response.replace("\"next_offset\":null", "\"next_offset\":null,\"notice\":\"Some recordings unavailable.\"")), query)?.notice)
    }

    @Test fun staleLinkAndLostAcknowledgementNeverReplay() = runTest {
        val desktop = FakeDesktop()
        val client = desktop.client()
        desktop.records = mapOf("library" to Json.parseToJsonElement(response.replace("Garden", "Moved")))
        assertEquals(ErrorCode.StaleObservation, (client.linkWork(query, work, target, true) as Outcome.Failed).code)
        assertFalse("data:library_link" in desktop.requests)
        desktop.records = mapOf("library" to raw, "library_link" to Json.parseToJsonElement(
            """{"project":"q","id":"a","linked":true,"revision":10}"""))
        desktop.dropReplyFor = "library_link"
        assertEquals(ErrorCode.OutcomeUnknown, (client.linkWork(query, work, target, true) as Outcome.Failed).code)
        assertEquals(listOf("data:library", "control:inspect", "data:library_link"), desktop.requests.takeLast(3))
        assertEquals(1, desktop.requests.count { it == "data:library_link" })
    }

    @Test fun linkRequiresTheReviewedVersionAndAnExactAcknowledgement() = runTest {
        val desktop = FakeDesktop()
        desktop.records = mapOf("library" to raw)
        desktop.onRead = { request ->
            if (request.textField("kind") == "library_link") {
                assertEquals(work.link(target, true), request)
                Json.parseToJsonElement("""{"project":"q","id":"a","linked":true,"revision":10}""").jsonObject
            } else null
        }
        assertEquals(ok(Unit), desktop.client().linkWork(query, work, target, true))
    }

    @Test fun openingByIdKeepsTheProjectAndNeverReplaysAnUnconfirmedNewChat() = runTest {
        val desktop = FakeDesktop()
        desktop.element("composer", "Message Sovra", "MultilineTextInput")
        val client = desktop.client()
        assertEquals(ok("chat-1"), client.openProjectChat("kitchen", "chat-1"))
        val view = (client.inspect() as Outcome.Ok).value
        assertEquals("kitchen", view.chatProject)
        assertEquals("Kitchen", view.chatProjectName)
        assertEquals("composer", findComposer(view)?.target)
        assertNull(findComposer(view.copy(chatProject = null)))
        desktop.dropReplyFor = "open_project_chat"
        assertEquals(ErrorCode.OutcomeUnknown, (client.openProjectChat("kitchen", null) as Outcome.Failed).code)
        assertEquals(2, desktop.delivered.size)
        assertEquals(listOf("control:inspect", "control:open_project_chat"), desktop.requests.takeLast(2))
        assertNotNull(validateUiRequest(UiRequest.OpenProjectChat("../p")))
    }

    @Test fun projectChatIsNeverSentAsAnUnscopedMessage() = runTest {
        val desktop = FakeDesktop().apply { chatSession = "one"; activeTab = "Projects" }
        val client = desktop.client()
        assertTrue(sendChatMessage(client, "My draft", projectChat = "one").first is Outcome.Ok)
        assertEquals("one", desktop.delivered.single().target)
        desktop.chatSession = "two"
        desktop.revision++
        assertTrue(sendChatMessage(client, "Private draft", projectChat = "one").first is Outcome.Failed)
        assertEquals(1, desktop.delivered.size)
        val legacy = FakeDesktop().apply { chatSession = "one"; supportsAtomicSend = false }
        assertTrue(sendChatMessage(legacy.client(), "Private draft", projectChat = "one").first is Outcome.Failed)
        assertTrue(legacy.delivered.isEmpty())
    }

    @Test fun regularAndProjectHistoryStaySeparate() = runTest {
        val result = Json.parseToJsonElement("""{"total":1,"chats":[{"project":"p","id":"one","kind":"chat",
            "title":"Plan","messages":2,"updated_at_ms":1,"preview":"Hello","pinned":false}]}""")
        val client = FakeDesktop().apply { records = mapOf("chats" to result, "project_chats" to result) }.client()
        assertTrue((client.chats() as Outcome.Ok).value.chats.isEmpty())
        assertTrue(client.projectChats("q") is Outcome.Failed)
        assertEquals("one", (client.projectChats("p") as Outcome.Ok).value.chats.single().id)
    }

    /** A glimpse for a tile waits behind what the person opened, though it was asked for first. */
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun aGlimpseWaitsBehindWhatThePersonOpened() = runTest {
        val asked = mutableListOf<String>()
        val desktop = FakeDesktop().apply {
            onRead = { query -> asked += query.getValue("id").jsonPrimitive.content; Json.parseToJsonElement("""{"text":"x","next_offset":null}""").jsonObject }
            replyDelayMs = { 100 }
        }
        val client = desktop.client()
        fun note(id: String) = LibraryItem(id, id, LibraryKind.Note, 1, listOf("p"), "p", "Note")
        client.libraryItem(note("first"), 0)
        asked.clear()
        val held = launch { client.libraryItem(note("held"), 0) }
        runCurrent()
        val glimpse = launch { client.libraryItem(note("glimpse"), 0, priority = Priority.Background) }
        runCurrent()
        val opened = launch { client.libraryItem(note("opened"), 0) }
        listOf(held, glimpse, opened).forEach { it.join() }
        assertEquals(listOf("held", "opened", "glimpse"), asked)
    }
}
