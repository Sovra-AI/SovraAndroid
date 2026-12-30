package ai.sovra.remote.data

import ai.sovra.remote.protocol.FakeDesktop
import ai.sovra.remote.protocol.MeetingCard
import ai.sovra.remote.protocol.MeetingComputer
import ai.sovra.remote.protocol.MeetingDraft
import ai.sovra.remote.protocol.meetingActions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test

class MeetingNotebookTest {
    private val computer = MeetingComputer()
    private val desktop = FakeDesktop().apply { onRead = computer::answer }
    private val client = desktop.client()

    private suspend fun CoroutineScope.setup(): MeetingNotebook {
        val page = MeetingNotebook(this) { client }
        page.open()
        page.state.first { !it.busy }
        assertEquals("Kitchen", page.state.value.projects.single().name)
        page.choose("kitchen")
        page.state.first { !it.busy }
        page.create()
        page.edit("Site visit", "Measurements agreed.\nAction: Call Malik")
        return page
    }

    @Test fun recognisesOnlyNewTasks() {
        val cards = listOf(MeetingCard("file notes", 1, "Filed", "Done", true))
        val notes = """
            Action: Call Malik
            - [ ] Arrange visit
            * Task: CALL malik
            • ACTION ITEM: file notes
            [x] Read budget
            - [X] Ash will already have booked
            Alex will send quotes
            I will not be there
            Dani will never approve this
            They will call?
            How many people here will come
            Todo: Visit at 2027-05-21 16:00
            Follow-up: Order tiles
            TO DO: Book room
        """.trimIndent()
        assertEquals(listOf("Call Malik", "Arrange visit", "Alex will send quotes", "Visit at 2027-05-21 16:00", "Order tiles", "Book room"), meetingActions(notes, cards))
    }

    @Test fun limitsUseCharactersForTitlesAndBytesForNotes() {
        val draft = MeetingDraft("kitchen", "visit", 0, "🌷".repeat(120), "🌷".repeat(8000))
        assertNull(draft.problem())
        assertNotNull(draft.copy(title = " ").problem())
        assertNotNull(draft.copy(title = draft.title + "a").problem())
        assertNotNull(draft.copy(notes = draft.notes + "x").problem())
        assertNotNull(draft.copy(project = "old/other").problem())
    }

    @Test fun writeNotesFirstThenAddCardsOnce() = runTest {
        val page = setup()
        page.edit(addActions = false)
        page.save()
        page.save()
        page.state.first { !it.busy }
        assertTrue(computer.actions.isEmpty())
        assertEquals(1, computer.writes.size)
        page.back()
        page.state.first { !it.busy }
        assertEquals("Site visit", page.state.value.list!!.meetings.single().title)
        page.read(computer.id)
        page.state.first { !it.busy }
        assertEquals(listOf("Call Malik"), page.state.value.preview)
        assertFalse(page.state.value.draft!!.addActions)
        page.edit(addActions = true)
        page.save()
        page.state.first { !it.busy }
        assertEquals(listOf("Call Malik"), computer.actions)
        assertFalse(page.state.value.canSave)
        assertTrue(page.state.value.preview.isEmpty())
        page.edit(notes = "Changed")
        page.save()
        page.state.first { !it.busy }
        assertEquals(1, page.state.value.saved!!.cards.size)
        assertTrue(desktop.delivered.isEmpty())
    }

    @Test fun unknownReplyIsReadBackNotReplayed() = runTest {
        val page = setup()
        desktop.dropReplyFor = "save_meeting"
        page.save()
        page.state.first { !it.busy }
        assertTrue(page.state.value.checking)
        assertTrue(page.state.value.dirty)
        page.save()
        page.check()
        page.state.first { !it.busy }
        assertEquals(1, computer.writes.size)
        assertFalse(page.state.value.dirty)
        assertFalse(page.state.value.checking)
        assertEquals("Call Malik", page.state.value.saved!!.cards.single().title)
    }

    @Test fun newerVersionRequiresReviewAndAnotherTap() = runTest {
        val page = setup()
        page.save()
        page.state.first { !it.busy }
        page.edit(notes = "My edits")
        computer.notes = "Edited elsewhere"
        computer.revision++
        page.save()
        page.state.first { !it.busy }
        assertEquals("Edited elsewhere", page.state.value.newer!!.notes)
        assertEquals("My edits", page.state.value.draft!!.notes)
        assertFalse(page.state.value.canSave)
        page.resolve(true)
        assertEquals(1, computer.writes.size)
        page.save()
        page.state.first { !it.busy }
        assertEquals("My edits", computer.notes)
        page.edit(notes = "Old proposal")
        computer.notes = "Final version"
        computer.revision++
        page.save()
        page.state.first { !it.busy }
        page.resolve(false)
        assertEquals("Final version", page.state.value.draft!!.notes)
        assertEquals(2, computer.writes.size)
    }

    @Test fun failedReadKeepsDraftAndComputerChangeClearsIt() = runTest {
        val page = setup()
        desktop.unreachable = true
        client.close()
        page.save()
        page.state.first { !it.busy }
        assertNotNull(page.state.value.error)
        assertTrue(page.state.value.dirty)
        assertTrue(computer.writes.isEmpty())
        page.reset()
        assertNull(page.state.value.draft)
        assertFalse(page.state.value.open)
    }

    @Test fun olderDesktopNamesTheRequiredUpdate() = runTest {
        desktop.onRead = null
        val book = MeetingNotebook(this) { client }
        book.open()
        book.state.first { !it.busy }
        assertTrue(book.state.value.error!!.contains("Update Sovra"))
        assertTrue(computer.writes.isEmpty())
    }

    @Test fun draftTracksSelectedBoardWhenMultipleBoardsExist() = runTest {
        val multiBoardComputer = MeetingComputer()
        val multiDesktop = FakeDesktop().apply {
            onRead = { query ->
                val base = multiBoardComputer.answer(query)
                if (base != null && query["kind"]?.toString()?.trim('"') == "meetings") {
                    kotlinx.serialization.json.buildJsonObject {
                        for ((k, v) in base) put(k, v)
                        put(
                            "boards",
                            kotlinx.serialization.json.buildJsonArray {
                                add(kotlinx.serialization.json.buildJsonObject {
                                    put("id", kotlinx.serialization.json.JsonPrimitive("main"))
                                    put("name", kotlinx.serialization.json.JsonPrimitive("Main board"))
                                    put("color_index", kotlinx.serialization.json.JsonPrimitive(0))
                                })
                                add(kotlinx.serialization.json.buildJsonObject {
                                    put("id", kotlinx.serialization.json.JsonPrimitive("design"))
                                    put("name", kotlinx.serialization.json.JsonPrimitive("Design"))
                                    put("color_index", kotlinx.serialization.json.JsonPrimitive(1))
                                })
                            },
                        )
                    }
                } else base
            }
        }
        val multiClient = multiDesktop.client()
        val book = MeetingNotebook(this) { multiClient }
        book.open()
        book.state.first { !it.busy }
        book.choose("kitchen")
        book.state.first { !it.busy }
        book.create()
        assertEquals(2, book.state.value.boards.size)
        assertEquals("main", book.state.value.draft!!.boardId)
        book.chooseBoard("design")
        assertEquals("design", book.state.value.draft!!.boardId)
        book.chooseBoard("nonexistent")
        assertEquals("design", book.state.value.draft!!.boardId)
        book.edit(title = "Design review", notes = "Action: Call Malik")
        book.save()
        book.state.first { !it.busy }
        val sent = multiBoardComputer.writes.single()
        assertEquals("design", sent["board_id"]?.toString()?.trim('"'))
    }
}
