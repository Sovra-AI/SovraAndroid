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
import ai.sovra.remote.protocol.BoardSummary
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

/** What a project's page and its boards say, and how the page leads to a board, to a task and back. */
class TaskLinesTest {
    private val now = LocalDateTime.of(2030, 5, 14, 8, 0)

    private fun card(id: Long, title: String, column: BoardColumn = ToDo, reminder: String? = null, details: String = "", archived: Boolean = false) =
        BoardCard(id, title, details, column, archived, reminder)

    private fun board(id: String, name: String, vararg cards: BoardCard) = ProjectBoard(id, name, 0, 1, cards.toList())

    private fun book(vararg boards: ProjectBoard, task: TaskDraft? = null) =
        TaskBookState(boards.toList(), loaded = true, offered = true, task = task)

    private fun lines(boards: BoardsOnPage) = projectLines(
        ChatList(emptyList(), 0, null, true), chatsFailed = false, openChat = null, items = ProjectItems(emptyList(), emptyList()), itemsFailed = false,
        meetings = emptyList(), meetingsFailed = false, boards = boards,
    )

    private fun List<PageLine>.under(section: ProjectSection): List<PageLine> =
        dropWhile { !(it is PageLine.Title && it.section == section) }.drop(1).takeWhile { it !is PageLine.Title }

    private fun List<PageLine>.title(section: ProjectSection) = filterIsInstance<PageLine.Title>().single { it.section == section }

    private val paid = card(3, "Paid", Done)
    private val main = board("main", "Main board", card(1, "Call Malik"), card(2, "Buy tiles", InProgress), paid, card(4, "Old", archived = true))

    // ---- On the project's page ----

    @Test fun thePageListsTheBoardsWithWhatIsLeftOnEach() {
        val page = lines(boardsOnPage(book(
            main, board("design", "Design", card(5, "Pick colours")), board("shed", "Shed", card(6, "Paint", Done)),
            board("garden", "Garden", card(7, "Dig", archived = true)), board("party", "Party"),
        )))
        val rows = page.under(ProjectSection.Boards)
        assertEquals(
            listOf("Main board" to "2 tasks left", "Design" to "1 task left", "Shed" to "All done", "Garden" to "No tasks yet", "Party" to "No tasks yet"),
            rows.filterIsInstance<PageLine.Board>().map { it.board.name to it.board.left },
        )
        assertEquals("Open the board Main board · 2 tasks left", (rows.first() as PageLine.Board).board.says)
        // No task stands there by itself, and the way to another board is the last line.
        assertEquals(listOf("board-main", "board-design", "board-shed", "board-garden", "board-party", "new-board"), rows.map { it.key })
        assertEquals(PageLine.Title(ProjectSection.Boards), page.title(ProjectSection.Boards))
    }

    @Test fun oneBoardIsShownLikeAnyOther() {
        val page = lines(boardsOnPage(book(main)))
        assertEquals(listOf("board-main", "new-board"), page.under(ProjectSection.Boards).map { it.key })
        assertEquals(ProjectSection.Boards, (page.first() as PageLine.Title).section)
    }

    @Test fun ofManyBoardsTheOnesWithSomethingLeftComeFirst() {
        val many = (1..12).map { n ->
            // 1, 5 and 9 are done, 2 has nothing on it.
            board("b$n", "Board $n", *if (n == 2) emptyArray() else arrayOf(card(n.toLong(), "Task $n", if (n % 4 == 1) Done else ToDo)))
        }
        fun names(shown: BoardsOnPage) = shown.rows.map { it.id }
        val state = book(*many.toTypedArray())
        val few = boardsOnPage(state)
        assertEquals(listOf("b3", "b4", "b6", "b7", "b8"), names(few))
        assertEquals("See all 12" to "See all 12 boards", lines(few).title(ProjectSection.Boards).let { it.all to it.says })
        val all = boardsOnPage(state, all = true)
        assertEquals("in the order they were made", many.map { it.id }, names(all))
        assertEquals("Show fewer" to "Show fewer boards", lines(all).title(ProjectSection.Boards).let { it.all to it.says })
        // Where little is left, the others follow.
        assertEquals(listOf("b2", "b4", "b1", "b3", "b5"), names(boardsOnPage(book(
            *(1..6).map { n -> board("b$n", "Board $n", card(n.toLong(), "Task", if (n == 2 || n == 4) ToDo else Done)) }.toTypedArray(),
        ))))
        // Five of them need no button.
        assertNull(lines(boardsOnPage(book(*many.take(5).toTypedArray()))).title(ProjectSection.Boards).all)
        assertEquals(many.take(5).map { it.id }, names(boardsOnPage(book(*many.take(5).toTypedArray()))))
    }

    @Test fun aFullProjectSaysHowManyBoardsItCanHave() {
        val state = book(main, board("design", "Design"))
        assertEquals(PageLine.NewBoard(null), lines(boardsOnPage(state)).under(ProjectSection.Boards).last())
        // The computer's own number, whatever it is.
        assertEquals(PageLine.NewBoard(2), lines(boardsOnPage(state.copy(maxBoards = 2))).under(ProjectSection.Boards).last())
        assertEquals("New board", newBoardAloud(null))
        assertEquals("New board. A project can have up to 2", newBoardAloud(2))
    }

    @Test fun whatIsNotSavedStandsOnTop() {
        val saved = card(1, "Call Malik")
        fun keys(task: TaskDraft? = null, naming: BoardNameDraft? = null) =
            lines(boardsOnPage(book(board("main", "Main board", saved), task = task).copy(naming = naming))).under(ProjectSection.Boards).map { it.key }
        assertEquals(listOf("own-task", "board-main", "new-board"), keys(TaskDraft("main", ToDo, details = "Ask for a price")))
        assertEquals(listOf("own-task", "own-board", "board-main", "new-board"), keys(TaskDraft("main", ToDo, "Lamp"), BoardNameDraft(name = "Garden")))
        // Looking at something changes nothing.
        assertEquals(listOf("board-main", "new-board"), keys(TaskDraft(saved, "main"), BoardNameDraft(BoardSummary("main", "Main board", 0))))
        assertEquals("New task", unsavedTaskTitle(TaskDraft("main", ToDo, details = "Ask for a price")))
        assertEquals("Call Malik today", unsavedTaskTitle(TaskDraft(saved, "main").copy(title = " Call Malik today ")))
        assertEquals("Garden", unsavedBoardName(BoardNameDraft(name = " Garden ")))
        assertEquals("Main board", unsavedBoardName(BoardNameDraft(BoardSummary("main", "Main board", 0), name = "")))
    }

    @Test fun whoHasNoTaskYetReadsWhatABoardIs() {
        fun keys(state: TaskBookState) = lines(boardsOnPage(state)).under(ProjectSection.Boards).map { it.key }
        val empty = board("main", "Main board")
        assertEquals("under the heading, before the board", listOf("first-board", "board-main", "new-board"), keys(book(empty)))
        assertEquals("A board is a list of tasks. Open it to add the first one.", WHAT_A_BOARD_IS)
        // What nobody saved yet stays on top.
        assertEquals(listOf("own-task", "first-board", "board-main", "new-board"), keys(book(empty, task = TaskDraft("main", ToDo, "Lamp"))))
        // Whoever has had a task, or made a second board, knows.
        assertEquals(listOf("board-main", "new-board"), keys(book(main)))
        assertEquals("all done", listOf("board-main", "new-board"), keys(book(board("main", "Main board", paid))))
        assertEquals("archived", listOf("board-main", "new-board"), keys(book(board("main", "Main board", card(4, "Old", archived = true)))))
        assertEquals(listOf("board-main", "board-design", "new-board"), keys(book(empty, board("design", "Design"))))
        // Nor is it said before the boards were read, or on a computer that does not send them.
        for (state in listOf(TaskBookState(), TaskBookState(offered = false), TaskBookState(offered = true, listProblem = "Offline"))) {
            assertFalse("first-board" in keys(state))
        }
    }

    @Test fun withoutBoardsThePartIsTheTwoQuestions() {
        assertEquals(BoardPart.Loading, boardPart(TaskBookState()))
        assertEquals(BoardPart.Questions, boardPart(TaskBookState(offered = false)))
        assertEquals("nobody knows yet, and the chat may still answer", BoardPart.Questions, boardPart(TaskBookState(listProblem = "Offline")))
        assertEquals(BoardPart.Unread, boardPart(TaskBookState(offered = true, listProblem = "Offline")))
        assertEquals(BoardPart.Loading, boardPart(TaskBookState(offered = true, listProblem = "Offline", reading = true)))
        assertEquals("what was read stays", BoardPart.Boards, boardPart(book(main).copy(listProblem = "Offline")))

        val asked = lines(boardsOnPage(TaskBookState(offered = false)))
        val answers = PageLine.Answers(ProjectSection.Boards)
        assertEquals(listOf(answers) + BOARD_QUESTIONS.map { PageLine.Question(ProjectSection.Boards, it) }, asked.under(ProjectSection.Boards))
        assertEquals(listOf("Show the boards", "Show reminders"), BOARD_QUESTIONS.map { it.label })
        assertNull(asked.title(ProjectSection.Boards).all)
        assertEquals("said once, above the questions", PageLine.Answers(ProjectSection.Ask), asked.under(ProjectSection.Ask).first())
        assertEquals(PROJECT_QUESTIONS, asked.under(ProjectSection.Ask).drop(1).map { (it as PageLine.Question).question })
        assertEquals(listOf(PageLine.Loading(ProjectSection.Boards)), lines(boardsOnPage(TaskBookState())).under(ProjectSection.Boards))
        // With its boards on the page, the reminders are asked for with the other questions.
        val listed = lines(boardsOnPage(book(main)))
        assertEquals("Show reminders", (listed.under(ProjectSection.Ask).last() as PageLine.Question).question.label)
        assertEquals(1, listed.count { it is PageLine.Question && it.question.label == "Show reminders" })
        // Words that were written before the computer was switched off are still led to.
        val held = lines(boardsOnPage(TaskBookState(offered = false, task = TaskDraft("main", ToDo, "Order lamp"))))
        assertEquals(PageLine.OwnTask("Order lamp"), held.under(ProjectSection.Boards).first())
    }

    // ---- The way there and back ----

    @Test fun backFromATaskLeadsToWhereItWasOpened() {
        val page = ProjectPageState("kitchen")
        val reading = TaskBookState(task = TaskDraft(card(1, "Call Malik"), "main"))
        page.openTask(overBoard = false)
        assertEquals(ProjectDetail.Task, page.showing(null, reading))
        page.close(ProjectDetail.Task)
        assertEquals(ProjectDetail.Page, page.showing(null, reading))

        page.openList(ProjectDetail.Boards)
        assertEquals(ProjectDetail.Boards, page.showing(null, reading))
        page.openTask(overBoard = true)
        assertEquals(ProjectDetail.Task, page.showing(null, reading))
        assertTrue(page.overBoard)
        // Saved, and so not open any more: the board is under it.
        assertEquals(ProjectDetail.Boards, page.showing(null, TaskBookState()))
        page.close(ProjectDetail.Task)
        page.openBoardName(overBoard = true)
        assertEquals(ProjectDetail.BoardName, page.showing(null, TaskBookState(naming = BoardNameDraft())))
        assertEquals(ProjectDetail.Boards, page.showing(null, TaskBookState()))
        page.close(ProjectDetail.BoardName)
        page.close(ProjectDetail.Boards)
        assertEquals(ProjectDetail.Page, page.showing(null, reading))
    }

    @Test fun aNewBoardIsOpenOnceItIsMadeAndCancelLeadsBack() {
        val page = ProjectPageState("kitchen")
        val writing = TaskBookState(naming = BoardNameDraft(name = "Garden"))
        // From the page, also when a board was open before: Cancel leads back to the page.
        page.openList(ProjectDetail.Boards)
        page.openBoardName(overBoard = false)
        assertEquals(ProjectDetail.BoardName, page.showing(null, writing))
        assertFalse(page.overBoard)
        assertEquals(ProjectDetail.Page, page.showing(null, TaskBookState()))
        // Made: it is open.
        val made = TaskBookState(made = "garden")
        assertTrue(page.makesBoard(made))
        assertEquals(ProjectDetail.Boards, page.showing(null, made))
        page.openList(ProjectDetail.Boards)
        assertFalse("once", page.makesBoard(made))
        page.close(ProjectDetail.Boards)
        assertEquals(ProjectDetail.Page, page.showing(null, made))
        // Whoever went somewhere else while it was saved stays there.
        page.openBoardName(overBoard = false)
        page.openList(ProjectDetail.Chats)
        assertEquals(ProjectDetail.Chats, page.showing(null, made))
        // From a board Cancel leads back to that.
        page.openList(ProjectDetail.Boards)
        page.openBoardName(overBoard = true)
        page.close(ProjectDetail.BoardName)
        assertEquals(ProjectDetail.Boards, page.showing(null, TaskBookState()))
    }

    @Test fun allBoardsAreShownUntilTheProjectIsLeft() {
        val page = ProjectPageState("kitchen")
        page.allBoards = true
        page.askedName = AskedName(null, overBoard = false)
        page.openList(ProjectDetail.Boards)
        page.close(ProjectDetail.Boards)
        assertTrue(page.allBoards)
        page.leave()
        assertFalse(page.allBoards)
        assertNull(page.askedName)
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
        fun words(card: BoardCard) = boardTaskState(card, now, Locale.UK)
        assertEquals("", words(card(1, "Call Malik", details = "Ask for a price")))
        assertEquals("Today, 09:00", words(card(1, "Call", reminder = "2030-05-14T09:00")))
        assertEquals("a reminder of what is done says nothing", "", words(card(1, "Call", Done, "2030-05-14T09:00")))
        assertEquals("Archived · In progress", words(card(1, "Call", InProgress, "2030-05-14T09:00", archived = true)))
        // The lines of the details stay lines, and none is wasted on nothing.
        assertEquals("Ask for a price\nand a date\nand a van", detailLines(card(1, "Call", details = "\n Ask for a price \n\nand a date\n  \nand a van")))
        assertNull(boardProgress(board("main", "Main board", card(1, "Old", archived = true))))
        assertEquals("1 of 3 done", boardProgress(board("main", "Main board", card(1, "a", Done), card(2, "b"), card(3, "c"), card(4, "d", Done, archived = true))))
    }

    @Test fun aBoardIsReadAloudWithWhatIsLeftOnIt() {
        assertEquals("Main board, 2 tasks left", boardAloud(main))
        assertEquals("Design, 1 task left", boardAloud(board("design", "Design", card(5, "Pick colours"))))
        assertEquals("Party, All done", boardAloud(board("party", "Party", paid)))
        assertEquals("Garden, No tasks yet", boardAloud(board("garden", "Garden")))
    }

    @Test fun anEmptyBoardSaysHowToFillIt() {
        assertEquals("No tasks yet. Press Add task, or type “Add task to Design: Pick tiles” in the chat.", emptyBoard("Design"))
    }

    @Test fun nobodyDeletesTasksWithoutBeingToldHowToKeepThem() {
        assertEquals("It has no tasks. This can’t be undone.", deleteWords(board("party", "Party")))
        assertEquals("Its task goes with it and can’t be brought back. If you still need it, move it to another board first.", deleteWords(board("party", "Party", paid)))
        // Archived ones too.
        assertEquals(
            "Its 4 tasks go with it and can’t be brought back. Move the ones you still need to another board first.", deleteWords(main),
        )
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
