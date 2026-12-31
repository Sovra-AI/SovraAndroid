package ai.sovra.remote.ui

import ai.sovra.remote.data.BoardNameDraft
import ai.sovra.remote.data.TaskBookState
import ai.sovra.remote.data.TaskDraft
import ai.sovra.remote.data.Tone
import ai.sovra.remote.protocol.BOARD_COLOR_COUNT
import ai.sovra.remote.protocol.BoardCard
import ai.sovra.remote.protocol.BoardColumn
import ai.sovra.remote.protocol.BoardColumn.Done
import ai.sovra.remote.protocol.BoardColumn.InProgress
import ai.sovra.remote.protocol.BoardColumn.ToDo
import ai.sovra.remote.protocol.ChatList
import ai.sovra.remote.protocol.ProjectBoard
import androidx.compose.ui.unit.dp
import java.time.LocalDateTime
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What a project's page and its board of tasks say, and how the page leads to a task and back. */
class TaskLinesTest {
    private val now = LocalDateTime.of(2030, 5, 14, 8, 0)

    private fun card(id: Long, title: String, column: BoardColumn = ToDo, reminder: String? = null, details: String = "", archived: Boolean = false) =
        BoardCard(id, title, details, column, archived, reminder)

    private fun board(id: String, name: String, vararg cards: BoardCard) = ProjectBoard(id, name, 0, 1, cards.toList())

    private fun book(vararg boards: ProjectBoard, task: TaskDraft? = null) =
        TaskBookState(boards.toList(), loaded = true, offered = true, task = task)

    private fun onPage(state: TaskBookState, ticked: Set<TaskKey> = emptySet()) = tasksOnPage(state, ticked, now, Locale.UK)

    private fun lines(tasks: TasksOnPage) = projectLines(
        ChatList(emptyList(), 0, null, true), chatsFailed = false, openChat = null, items = ProjectItems(emptyList(), emptyList()), itemsFailed = false,
        meetings = emptyList(), meetingsFailed = false, tasks = tasks,
    )

    private fun List<PageLine>.under(section: ProjectSection): List<PageLine> =
        dropWhile { !(it is PageLine.Title && it.section == section) }.drop(1).takeWhile { it !is PageLine.Title }

    private fun List<PageLine>.title(section: ProjectSection) = filterIsInstance<PageLine.Title>().single { it.section == section }

    // ---- On the project's page ----

    @Test fun thePageListsWhatIsLeftToDoOnAllBoardsTheEarliestFirst() {
        val state = book(
            board("main", "Main board", card(1, "Call Malik"), card(2, "Buy tiles", InProgress), card(3, "Paid", Done), card(4, "Old", archived = true)),
            board("design", "Design", card(5, "Pick colours", reminder = "2030-05-15T09:00"), card(6, "Order lamp", reminder = "2030-05-14T18:30")),
        )
        val shown = onPage(state)
        assertEquals(listOf("Order lamp", "Pick colours", "Call Malik"), shown.rows.map { it.card.title })
        assertEquals(listOf("Today, 18:30 · Design", "Tomorrow, 09:00 · Design", "Main board"), shown.rows.map { it.detail })
        assertEquals(listOf("design", "design", "main"), shown.rows.map { it.board })
        assertEquals(4, shown.left)
        val page = lines(shown)
        assertEquals(listOf("task-design-6", "task-design-5", "task-main-1"), page.under(ProjectSection.Tasks).map { it.key })
        assertEquals("Open board (4)", page.title(ProjectSection.Tasks).all)
        assertEquals("Open the task board. 4 still to do", page.title(ProjectSection.Tasks).says)
    }

    @Test fun withOneBoardNothingSpeaksOfBoards() {
        val shown = onPage(book(board("main", "Main board", card(1, "Call Malik"), card(2, "Buy tiles", InProgress))))
        assertEquals(listOf("", "In progress"), shown.rows.map { it.detail })
    }

    @Test fun aBoardWithNothingLeftToDoSaysSo() {
        val done = lines(onPage(book(board("main", "Main board", card(1, "Paid", Done)))))
        assertEquals(listOf(PageLine.NoTasks(allDone = true)), done.under(ProjectSection.Tasks))
        assertEquals("Open board", done.title(ProjectSection.Tasks).all)
        val empty = lines(onPage(book(board("main", "Main board", card(1, "Old", archived = true)))))
        assertEquals(listOf(PageLine.NoTasks(allDone = false)), empty.under(ProjectSection.Tasks))
    }

    @Test fun theUnsavedTaskHasARowOfItsOwn() {
        val saved = card(1, "Call Malik")
        val new = onPage(book(board("main", "Main board", saved), task = TaskDraft("main", ToDo, details = "Ask for a price")))
        assertEquals("New task", new.unsaved)
        assertEquals(listOf("task-main-1", "own-task"), lines(new).under(ProjectSection.Tasks).map { it.key })
        // One that is being changed is listed once, with the words that are written now.
        val changed = onPage(book(board("main", "Main board", saved), task = TaskDraft(saved, "main").copy(title = " Call Malik today ")))
        assertEquals(listOf(PageLine.OwnTask("Call Malik today")), lines(changed).under(ProjectSection.Tasks))
        assertEquals(1, changed.left)
        // Looking at one changes nothing.
        assertNull(onPage(book(board("main", "Main board", saved), task = TaskDraft(saved, "main"))).unsaved)
    }

    @Test fun withoutBoardsThePartIsTheTwoQuestions() {
        fun part(state: TaskBookState) = taskPart(state)
        assertEquals(TaskPart.Loading, part(TaskBookState()))
        assertEquals(TaskPart.Questions, part(TaskBookState(offered = false)))
        assertEquals("nobody knows yet, and the chat may still answer", TaskPart.Questions, part(TaskBookState(listProblem = "Offline")))
        assertEquals(TaskPart.Unread, part(TaskBookState(offered = true, listProblem = "Offline")))
        assertEquals(TaskPart.Loading, part(TaskBookState(offered = true, listProblem = "Offline", reading = true)))
        assertEquals("what was read stays", TaskPart.Tasks, part(book(board("main", "Main board")).copy(listProblem = "Offline")))

        val asked = lines(onPage(TaskBookState(offered = false)))
        assertEquals(TASK_QUESTIONS.map { PageLine.Question(ProjectSection.Tasks, it) }, asked.under(ProjectSection.Tasks))
        assertNull(asked.title(ProjectSection.Tasks).all)
        assertEquals(PROJECT_QUESTIONS.size, asked.under(ProjectSection.Ask).size)
        assertEquals(listOf(PageLine.Loading(ProjectSection.Tasks)), lines(onPage(TaskBookState())).under(ProjectSection.Tasks))
        // With its tasks on the page, the reminders are asked for with the other questions.
        val listed = lines(onPage(book(board("main", "Main board"))))
        assertEquals("Show reminders", (listed.under(ProjectSection.Ask).last() as PageLine.Question).question.label)
        assertEquals(1, listed.count { it is PageLine.Question && it.question.label == "Show reminders" })
        // Words that were written before the computer was switched off are still led to.
        val held = lines(onPage(TaskBookState(offered = false, task = TaskDraft("main", ToDo, "Order lamp"))))
        assertTrue(held.under(ProjectSection.Tasks).contains(PageLine.OwnTask("Order lamp")))
    }

    // ---- Ticking on the page ----

    @Test fun aTickCanBeTakenBackAndTheTaskGoesWhereItCameFrom() {
        val page = ProjectPageState("kitchen")
        val moves = mutableListOf<Pair<TaskKey, BoardColumn>>()
        fun tick(task: ListedTask) = page.tick(task) { key, column -> moves += key to column }
        val open = onPage(book(board("main", "Main board", card(2, "Buy tiles", InProgress)), board("design", "Design", card(3, "Pick colours")))).rows
        tick(open.first())
        assertEquals(TaskKey("main", 2) to Done, moves.last())
        // The computer has moved it. It stays in sight, crossed out.
        val after = book(board("main", "Main board", card(2, "Buy tiles", Done)), board("design", "Design", card(3, "Pick colours")))
        val shown = onPage(after, page.ticked.keys)
        assertEquals(listOf(true, false), shown.rows.map { it.done })
        assertEquals("Done · Main board", shown.rows.first().detail)
        assertEquals(1, shown.left)
        tick(shown.rows.first())
        assertEquals(TaskKey("main", 2) to InProgress, moves.last())
        // On the board it stands under Done. Back on the page it is not in the way any more.
        page.openList(ProjectDetail.Tasks)
        assertEquals(listOf("Pick colours"), onPage(after, page.ticked.keys).rows.map { it.card.title })
        // By its number alone another board's task would be taken for it.
        val other = book(board("new", "New", card(2, "Another one", Done)))
        assertTrue(onPage(other, setOf(TaskKey("main", 2))).rows.isEmpty())
    }

    // ---- The way there and back ----

    @Test fun backFromATaskLeadsToWhereItWasOpened() {
        val page = ProjectPageState("kitchen")
        val reading = TaskBookState(task = TaskDraft(card(1, "Call Malik"), "main"))
        page.openTask(overBoard = false)
        assertEquals(ProjectDetail.Task, page.showing(null, reading))
        page.close(ProjectDetail.Task)
        assertEquals(ProjectDetail.Page, page.showing(null, reading))

        page.openList(ProjectDetail.Tasks)
        assertEquals(ProjectDetail.Tasks, page.showing(null, reading))
        page.openTask(overBoard = true)
        assertEquals(ProjectDetail.Task, page.showing(null, reading))
        assertTrue(page.overBoard)
        // Saved, and so not open any more: the board is under it.
        assertEquals(ProjectDetail.Tasks, page.showing(null, TaskBookState()))
        page.close(ProjectDetail.Task)
        page.openBoardName()
        assertEquals(ProjectDetail.BoardName, page.showing(null, TaskBookState(naming = BoardNameDraft())))
        assertEquals(ProjectDetail.Tasks, page.showing(null, TaskBookState()))
        page.close(ProjectDetail.BoardName)
        page.close(ProjectDetail.Tasks)
        assertEquals(ProjectDetail.Page, page.showing(null, reading))
    }

    // ---- The words ----

    @Test fun aReminderIsSaidInAFewWords() {
        fun words(reminder: String?) = taskWhen(reminder, now, Locale.UK)
        assertEquals("Today, 09:00", words("2030-05-14T09:00"))
        assertEquals("Tomorrow, 00:00", words("2030-05-15T00:00"))
        assertEquals("Yesterday, 23:59", words("2030-05-13T23:59"))
        assertEquals("Fri, 09:00", words("2030-05-17T09:00"))
        assertEquals("21 May, 09:00", words("2030-05-21T09:00"))
        assertEquals("1 May, 09:00", words("2030-05-01T09:00"))
        assertEquals("14 May 2031, 09:00", words("2031-05-14T09:00"))
        assertNull(words(null))
        assertNull(words("soon"))
    }

    @Test fun aTaskOnItsBoardSaysOnlyWhatTheHeadingDoesNot() {
        fun words(card: BoardCard) = boardTaskDetail(card, now, Locale.UK)
        assertEquals("", words(card(1, "Call Malik")))
        assertEquals("Today, 09:00 · Ask for a price", words(card(1, "Call", reminder = "2030-05-14T09:00", details = "\n Ask for a price \nand a date")))
        assertEquals("a reminder of what is done says nothing", "Paid", words(card(1, "Call", Done, "2030-05-14T09:00", "Paid")))
        assertEquals("Archived · In progress", words(card(1, "Call", InProgress, "2030-05-14T09:00", "Ask", archived = true)))
        assertNull(boardProgress(board("main", "Main board", card(1, "Old", archived = true))))
        assertEquals("1 of 3 done", boardProgress(board("main", "Main board", card(1, "a", Done), card(2, "b"), card(3, "c"), card(4, "d", Done, archived = true))))
    }

    @Test fun whatCannotBeChangedYetOffersARefresh() {
        assertNull(taskWords(TaskBookState()))
        assertEquals(TaskWords(Tone.Success, "Board deleted.", false), taskWords(TaskBookState(notice = "Board deleted.")))
        assertEquals(TaskWords(Tone.Danger, "No.", false), taskWords(TaskBookState(notice = "Before", problem = "No.")))
        assertEquals(TaskWords(Tone.Warning, "It changed.", true), taskWords(TaskBookState(problem = "It changed.", needsRefresh = true)))
    }

    @Test fun columnsStandSideBySideOnlyWithRoomForAllThree() {
        assertFalse(columnsFit(412.dp, 1f))
        assertFalse(columnsFit(743.dp, 1f))
        assertTrue(columnsFit(744.dp, 1f))
        assertFalse(columnsFit(1200.dp, 2f))
    }

    @Test fun everyColourOfABoardHasAName() {
        assertEquals(BOARD_COLOR_COUNT, BOARD_COLOURS.toSet().size)
        for (palette in listOf(DarkPalette, LightPalette)) {
            assertEquals(BOARD_COLOR_COUNT, List(BOARD_COLOR_COUNT) { palette.boardTone(it) }.toSet().size)
        }
    }
}
