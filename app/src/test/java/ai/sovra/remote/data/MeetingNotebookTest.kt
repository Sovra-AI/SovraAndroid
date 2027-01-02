package ai.sovra.remote.data

import ai.sovra.remote.protocol.BoardSummary
import ai.sovra.remote.protocol.FakeDesktop
import ai.sovra.remote.protocol.MeetingCard
import ai.sovra.remote.protocol.MeetingComputer
import ai.sovra.remote.protocol.MeetingDraft
import ai.sovra.remote.protocol.ACTION_EXAMPLE
import ai.sovra.remote.protocol.meetingActions
import ai.sovra.remote.protocol.textField
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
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
        assertEquals("the example does what it says", listOf("Call Malik tomorrow at 9am"), meetingActions(ACTION_EXAMPLE, emptyList()))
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

    // ---- Put away, with words that are not saved ----

    @Test fun puttingItAwayKeepsUnsavedWordsForTheNextTime() = runTest {
        val page = setup()
        val draft = page.state.value.draft
        page.putAway()
        assertFalse(page.state.value.open)
        assertEquals(draft, page.state.value.draft)
        assertTrue(page.state.value.unsaved)
        val asked = desktop.requests.size
        page.open()
        assertTrue(page.state.value.open)
        assertEquals(draft, page.state.value.draft)
        page.edit(notes = "Measured again.")
        assertEquals("Measured again.", page.state.value.draft!!.notes)
        assertEquals(asked, desktop.requests.size)
        assertTrue(computer.writes.isEmpty())
    }

    @Test fun nothingIsKeptOfAnEmptyOrASavedMeeting() = runTest {
        val empty = setup()
        empty.edit("", "")
        empty.putAway()
        assertEquals(NotebookState(), empty.state.value)
        val saved = setup()
        saved.save()
        saved.state.first { !it.busy }
        saved.putAway()
        assertEquals(NotebookState(), saved.state.value)
    }

    @Test fun aSaveThatSucceedsAfterItWasPutAwayLeavesNothingUnsaved() = runTest {
        val page = setup()
        page.save()
        page.putAway()
        assertFalse(page.state.value.open)
        assertEquals("Site visit", page.state.value.draft!!.title)
        page.state.first { !it.busy }
        assertEquals("Site visit", computer.title)
        assertFalse(page.state.value.open)
        assertFalse(page.state.value.unsaved)
        // Nothing waits there any more, so Meetings starts at the projects.
        page.open()
        page.state.first { !it.busy }
        assertTrue(page.state.value.open)
        assertNull(page.state.value.draft)
        assertEquals("Kitchen", page.state.value.projects.single().name)
        assertEquals(1, computer.writes.size)
    }

    @Test fun aSaveThatFailsAfterItWasPutAwayKeepsTheWordsAndTheReason() = runTest {
        for (answer in listOf("refused", "lost", "changed on the computer")) {
            computer.revision = 0
            computer.actions.clear()
            desktop.onRead = computer::answer
            val page = setup()
            page.save()
            page.state.first { !it.busy }
            page.edit(notes = "My edits")
            when (answer) {
                "refused" -> desktop.onRead = null
                "lost" -> desktop.dropReplyFor = "save_meeting"
                else -> {
                    computer.notes = "Edited elsewhere"
                    computer.revision++
                }
            }
            page.save()
            page.putAway()
            page.state.first { !it.busy }
            assertFalse(answer, page.state.value.open)
            assertTrue(answer, page.state.value.unsaved)
            assertEquals(answer, "My edits", page.state.value.draft!!.notes)
            assertTrue(answer, page.state.value.error != null || page.state.value.newer != null)
            val left = page.state.value
            page.open()
            assertEquals(answer, left.copy(open = true), page.state.value)
        }
    }

    @Test fun openedAgainBeforeTheAnswerItStaysOpen() = runTest {
        val page = setup()
        page.save()
        page.putAway()
        page.open()
        assertTrue(page.state.value.open)
        assertTrue(page.state.value.busy)
        page.state.first { !it.busy }
        assertTrue(page.state.value.open)
        assertEquals("Saved and added 1 task to the board.", page.state.value.confirmation)
    }

    @Test fun tasksThatWereNotAddedAreNotForgotten() = runTest {
        val page = setup()
        page.edit(addActions = false)
        page.save()
        page.state.first { !it.busy }
        page.edit(addActions = true)
        // Every word is on the computer. The person asked for the tasks, and leaves before the answer.
        assertFalse(page.state.value.unsaved)
        desktop.onRead = null
        page.save()
        page.putAway()
        page.state.first { !it.busy }
        assertFalse(page.state.value.open)
        assertTrue(page.state.value.unsaved)
        page.open()
        assertNotNull(page.state.value.error)
        desktop.onRead = computer::answer
        page.save()
        page.state.first { !it.busy }
        assertEquals(listOf("Call Malik"), computer.actions)
        assertFalse(page.state.value.unsaved)
    }

    // ---- Open in More, or used by a project's own page ----

    @Test fun aProjectsPageNeverOpensItInMore() = runTest {
        val page = MeetingNotebook(this) { client }
        page.openProject("kitchen", "Kitchen")
        page.state.first { !it.busy }
        assertFalse(page.state.value.open)
        page.create()
        page.edit("Site visit", "Measured.")
        page.save()
        page.state.first { !it.busy }
        assertFalse(page.state.value.open)
        page.back()
        page.state.first { !it.busy }
        assertFalse(page.state.value.open)
        assertEquals("Site visit", page.state.value.list!!.meetings.single().title)
    }

    @Test fun aProjectsPageTakesItOverFromMore() = runTest {
        val page = MeetingNotebook(this) { client }
        page.open()
        page.state.first { !it.busy }
        page.choose("kitchen")
        page.state.first { !it.busy }
        assertTrue(page.state.value.open)
        page.openProject("kitchen", "Kitchen")
        assertFalse(page.state.value.open)
        assertEquals("Kitchen", page.state.value.list!!.name)
        // And More takes it back, also while that page still waits for an answer.
        page.refresh()
        page.open()
        assertTrue(page.state.value.open)
        page.state.first { !it.busy }
        assertNull(page.state.value.list)
        assertEquals("Kitchen", page.state.value.projects.single().name)
    }

    @Test fun backInMoreStaysInMore() = runTest {
        val page = setup()
        page.back()
        page.state.first { !it.busy }
        assertTrue(page.state.value.open)
        assertNotNull(page.state.value.list)
        page.back()
        page.state.first { !it.busy }
        assertTrue(page.state.value.open)
        assertNull(page.state.value.list)
        page.back()
        assertEquals(NotebookState(), page.state.value)
    }

    // ---- Which board its tasks go to ----

    /** The names of the boards, as a computer with several sends them with every meeting. */
    private var boards = listOf("main" to "Main board", "design" to "Design")

    private fun JsonObject.withBoards() = JsonObject(
        this + ("boards" to buildJsonArray {
            boards.forEachIndexed { index, (id, name) ->
                add(buildJsonObject { put("id", id); put("name", name); put("color_index", index) })
            }
        }),
    )

    /** Refuses a board that is gone, as the computer does. */
    private fun severalBoards(query: JsonObject): JsonObject? {
        val board = query.textField("board_id")
        if (board != null && boards.none { it.first == board }) throw FakeDesktop.Refusal("invalid_request", "That board is no longer here.")
        return computer.answer(query)?.withBoards()
    }

    @Test fun theTasksOfAMeetingGoToTheChosenBoard() = runTest {
        desktop.onRead = ::severalBoards
        val book = setup()
        assertEquals("Main board", book.state.value.targetBoard!!.name)
        book.chooseBoard("design")
        assertEquals("Design", book.state.value.targetBoard!!.name)
        book.chooseBoard("nonexistent")
        assertEquals("design", book.state.value.draft!!.boardId)
        book.save()
        book.state.first { !it.busy }
        assertEquals("design", computer.writes.single().textField("board_id"))
    }

    @Test fun withOneBoardThereIsNothingToChoose() = runTest {
        val book = setup()
        assertNull(book.state.value.targetBoard)
        book.save()
        book.state.first { !it.busy }
        assertNull(computer.writes.single().textField("board_id"))
    }

    @Test fun aChosenBoardThatIsGoneMakesWayForTheFirst() = runTest {
        desktop.onRead = ::severalBoards
        val book = setup()
        book.chooseBoard("design")
        // It was deleted on this phone: the notebook hears of it at once.
        boards = listOf("main" to "Main board", "garden" to "Garden")
        book.boardsAre("kitchen", listOf(BoardSummary("main", "Main board", 0), BoardSummary("garden", "Garden", 1)))
        assertEquals("main", book.state.value.targetBoard!!.id)
        book.save()
        book.state.first { !it.busy }
        assertEquals("main", computer.writes.single().textField("board_id"))
        assertEquals("Saved and added 1 task to the board.", book.state.value.confirmation)
    }

    @Test fun aBoardDeletedOnTheComputerIsSaidAndNothingIsSentAgain() = runTest {
        desktop.onRead = ::severalBoards
        val book = setup()
        book.chooseBoard("design")
        boards = listOf("main" to "Main board", "garden" to "Garden")
        val before = desktop.requests.count { it == "data:save_meeting" }
        book.save()
        val refused = book.state.first { !it.busy }
        assertEquals("The board you chose is gone. The tasks now go to “Main board”. Save again.", refused.error)
        assertEquals("Site visit", refused.draft!!.title)
        assertEquals("main", refused.targetBoard!!.id)
        assertEquals(before + 1, desktop.requests.count { it == "data:save_meeting" })
        assertTrue(computer.writes.isEmpty())
        book.save()
        assertNull(book.state.first { !it.busy }.error)
        assertEquals("main", computer.writes.single().textField("board_id"))
    }

    @Test fun theProjectsTasksAreReadAgainOnlyWhenAMeetingAddedSome() = runTest {
        val told = mutableListOf<String>()
        val book = MeetingNotebook(this, tasksAdded = { told += it }) { client }
        book.openProject("kitchen", "Kitchen")
        book.state.first { !it.busy }
        book.create()
        book.edit("Site visit", "Action: Call Malik", addActions = false)
        book.save()
        book.state.first { !it.busy }
        assertTrue(told.isEmpty())
        book.edit(addActions = true)
        book.save()
        book.state.first { !it.busy }
        assertEquals(listOf("kitchen"), told)
    }
}
