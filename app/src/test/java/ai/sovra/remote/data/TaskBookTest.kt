package ai.sovra.remote.data

import ai.sovra.remote.protocol.BOARDS_UNSUPPORTED
import ai.sovra.remote.protocol.BoardColumn
import ai.sovra.remote.protocol.BoardComputer
import ai.sovra.remote.protocol.BoardComputer.Board
import ai.sovra.remote.protocol.BoardComputer.Task
import ai.sovra.remote.protocol.FakeDesktop
import ai.sovra.remote.protocol.RemoteClient
import ai.sovra.remote.protocol.numberField
import ai.sovra.remote.protocol.textField
import java.time.LocalDateTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** One project's boards and tasks, as every screen of the app reads and changes them. */
@OptIn(ExperimentalCoroutinesApi::class)
class TaskBookTest {
    private val computer = BoardComputer().apply {
        put(
            "kitchen",
            Board("main", "Main board", tasks = listOf(Task(1, "Call Malik", "Ask for a price"), Task(2, "Buy tiles", column = "in_progress"))),
            Board("design", "Design", 1, tasks = listOf(Task(3, "Pick colours"))),
        )
        put("garden", Board("main", "Main board", tasks = listOf(Task(1, "Dig the pond"))))
    }
    private val desktop = FakeDesktop().apply { onRead = computer::answer }
    private val client = desktop.client()

    private val kept = mutableMapOf<String, UnsavedTasks>()

    private fun CoroutineScope.book(project: String = "kitchen", remote: RemoteClient = client) = TaskBook(
        this, kept[project] ?: UnsavedTasks(), keep = { kept[project] = it }, known = { remote.readsBoards },
        read = { remote.projectBoards(project) }, send = { remote.mutateProjectBoard(project, it) },
    )

    private suspend fun TaskBook.answered() = state.first { !it.reading && !it.saving }

    private suspend fun CoroutineScope.open(project: String = "kitchen") = book(project).also {
        it.refresh()
        it.answered()
    }

    private suspend fun TaskBook.ticked(id: Long, column: BoardColumn, board: String = "main") {
        move(board, id, column)
        answered()
    }

    private suspend fun TaskBook.saved(): TaskBookState {
        saveTask()
        return answered()
    }

    private suspend fun TaskBook.named(): TaskBookState {
        saveName()
        return answered()
    }

    private fun titles(project: String, board: String) = computer.board(project, board).tasks.map { it.title }

    // ---- Every project has its own ----

    @Test fun aLateAnswerOfOneProjectNeverLandsInAnother() = runTest {
        desktop.replyDelayMs = { 200 }
        val kitchen = book()
        kitchen.refresh()
        // The person has opened the next project while the first one's tasks are still on their way.
        val garden = book("garden")
        garden.refresh()
        assertFalse("nothing can be added before a project's own boards are known", garden.begin(OpeningTask.New(BoardColumn.ToDo)))
        garden.answered()
        kitchen.answered()
        assertEquals(listOf("Dig the pond"), garden.state.value.boards.flatMap { it.cards }.map { it.title })
        assertEquals(2, kitchen.state.value.boards.size)

        assertTrue(garden.begin(OpeningTask.New(BoardColumn.ToDo)))
        garden.write { it.copy(title = "Buy a pump") }
        garden.saved()
        assertEquals("garden", computer.changes.single().first)
        assertEquals(listOf("Dig the pond", "Buy a pump"), titles("garden", "main"))
        assertEquals(listOf("Call Malik", "Buy tiles"), titles("kitchen", "main"))
        assertNull(kitchen.state.value.notice)
    }

    @Test fun anAnswerThatComesAfterTheComputerWasLeftChangesNothing() = runTest {
        var left: Pair<TaskBook, TaskBookState>? = null
        // Everything that was started in here has ended after it.
        coroutineScope {
            val book = open()
            computer.edit("kitchen", 1) { Task(1, "Write to Malik") }
            desktop.replyDelayMs = { 200 }
            book.refresh()
            left = book to book.state.first { it.reading }
            book.close()
            book.move("main", 1, BoardColumn.Done)
        }
        val (book, before) = checkNotNull(left)
        assertEquals(before, book.state.value)
        assertEquals("Call Malik", book.state.value.boards[0].cards[0].title)
        assertTrue(computer.changes.isEmpty())
    }

    // ---- Boards and their IDs ----

    @Test fun everyNewBoardGetsAnIdOfItsOwnThatNeverComesBack() = runTest {
        val book = open()
        val ids = mutableListOf<String>()
        repeat(3) { round ->
            book.beginName(null)
            book.writeName(name = "Summer party")
            book.named()
            val made = computer.projects.getValue("kitchen").last()
            assertEquals("Summer party", made.name)
            ids += made.id
            assertEquals("the new board is shown", made.id, book.state.value.board!!.id)
            if (round < 2) {
                book.deleteBoard(made.id)
                book.answered()
                assertEquals("Board deleted.", book.state.value.notice)
                assertFalse(computer.projects.getValue("kitchen").any { it.id == made.id })
            }
        }
        assertEquals(3, ids.toSet().size)
        assertEquals(listOf("create_board", "delete_board", "create_board", "delete_board", "create_board"), computer.words)
    }

    @Test fun aTaskIsNeverTakenForTheOneThatHadItsNumberBefore() = runTest {
        computer.put("kitchen", Board("main", "Main board"), Board("old", "Old", tasks = listOf(Task(1, "Call Malik"))))
        val book = open()
        // On the phone the deleted board's task is still in sight. Its number belongs to another task by then.
        computer.put("kitchen", Board("main", "Main board", revision = 2, tasks = listOf(Task(1, "Pay the plumber"))), Board("new", "New"))
        book.refresh()
        book.answered()
        book.move("old", 1, BoardColumn.Done)
        assertEquals("That task is no longer here. Look through the tasks and try again.", book.answered().problem)
        book.archive("old", 1, true)
        book.answered()
        assertTrue(computer.changes.isEmpty())
    }

    @Test fun aNameThatIsTakenStaysInItsBox() = runTest {
        val book = open()
        book.beginName(null)
        assertEquals("another colour than the ones before", 2, book.state.value.naming!!.colorIndex)
        book.writeName(name = "design", colorIndex = 5)
        val refused = book.named()
        assertEquals("A board named “design” already exists.", refused.problem)
        assertEquals("design", refused.naming!!.name)
        assertEquals(5, refused.naming.colorIndex)
        assertFalse(refused.needsRefresh)
        // It is not lost by leaving the project either, and the next try is a board of its own.
        assertEquals("design", kept.getValue("kitchen").naming!!.name)
        book.writeName(name = "Design for the garden")
        val made = book.named()
        assertNull(made.naming)
        assertNull(made.problem)
        assertEquals("Created board “Design for the garden”.", made.notice)
        assertEquals("Design for the garden", made.board!!.name)
        assertEquals(5, made.board!!.colorIndex)
        val sent = computer.changes.map { it.second.textField("board_id") }
        assertNotEquals(sent[0], sent[1])
    }

    @Test fun aBoardGetsAnotherNameAndColour() = runTest {
        val book = open()
        book.choose("design")
        book.beginName(book.state.value.board!!.summary())
        assertFalse("nothing is changed yet", book.state.value.canSaveName)
        book.writeName(colorIndex = 4)
        val done = book.named()
        assertEquals("Updated board “Design”.", done.notice)
        assertEquals(4, computer.board("kitchen", "design").color)
        assertEquals("design", done.board!!.id)
        // What was typed is dropped only when the person says so.
        book.beginName(done.board!!.summary())
        book.writeName(name = "Looks")
        book.beginName(done.board!!.summary())
        assertEquals("Looks", book.state.value.naming!!.name)
        book.discardName()
        assertNull(book.state.value.naming)
        assertEquals(1, computer.changes.size)
    }

    @Test fun theLastBoardStaysAndAFullProjectTakesNoMore() = runTest {
        val small = BoardComputer(maxBoards = 2).apply { put("shed", Board("main", "Main board"), Board("tools", "Tools")) }
        desktop.onRead = small::answer
        val book = open("shed")
        assertTrue(book.state.value.full)
        book.beginName(null)
        book.writeName(name = "Garden")
        assertFalse(book.state.value.canSaveName)
        book.saveName()
        book.answered()
        assertTrue(small.changes.isEmpty())
        book.deleteBoard("tools")
        assertFalse(book.answered().full)
        assertTrue("the name is still there, and there is room for it now", book.state.value.canSaveName)
        book.deleteBoard("main")
        book.answered()
        assertEquals(listOf("delete_board"), small.words)
        assertEquals("main", book.state.value.board!!.id)
    }

    @Test fun aBoardThatIsRenamedAndDeletedMeanwhileCanStillBecomeANewOne() = runTest {
        val book = open()
        book.beginName(book.state.value.boards[1].summary())
        book.writeName(name = "Looks")
        computer.put("kitchen", computer.board("kitchen", "main"))
        book.refresh()
        val after = book.answered()
        assertEquals("Looks", after.naming!!.name)
        assertNull(after.naming.board)
        assertEquals("This board is no longer on your computer. Saving makes a new one.", after.problem)
        assertEquals("Looks", book.named().board!!.name)
    }

    @Test fun aNameIsNeverReplacedByTheNameOfAnotherBoard() = runTest {
        val book = open()
        val design = book.state.value.boards[1].summary()
        assertTrue(book.beginName(null))
        // Nothing is written yet, so nothing is lost.
        assertTrue(book.beginName(design))
        book.writeName(name = "Looks")
        assertFalse(book.beginName(null))
        assertFalse(book.beginName(book.state.value.boards[0].summary()))
        assertEquals("Looks", book.state.value.naming!!.name)
        assertEquals("Looks", kept.getValue("kitchen").naming!!.name)
        book.endName()
        assertTrue("it is gone on with, also after something else was opened", book.beginName(design))
        assertEquals("Looks", book.state.value.naming!!.name)
        book.discardName()
        assertTrue(book.beginName(null))
        book.endName()
        assertNull("a form that was only looked at leaves nothing", book.state.value.naming)
        assertTrue(computer.changes.isEmpty())
    }

    @Test fun aNewColourLeavesANameThatWasChangedOnTheComputer() = runTest {
        val book = open()
        book.beginName(book.state.value.boards[1].summary())
        book.writeName(colorIndex = 4)
        // Renamed there after the phone has read it. A name and a colour go together, and the computer compares neither.
        computer.put("kitchen", computer.board("kitchen", "main"), Board("design", "Looks", 1, 2, computer.board("kitchen", "design").tasks))
        assertEquals("Updated board “Looks”.", book.named().notice)
        assertEquals("Looks" to 4, computer.board("kitchen", "design").let { it.name to it.color })
        // The other way round: a new name leaves a colour that was changed there, and is not lost to a name that was.
        book.beginName(book.state.value.boards[1].summary())
        book.writeName(name = "Colours")
        computer.put("kitchen", computer.board("kitchen", "main"), Board("design", "Paint", 2, 9))
        book.refresh()
        assertEquals("Colours" to 2, book.answered().naming!!.let { it.name to it.colorIndex })
        book.named()
        assertEquals("Colours" to 2, computer.board("kitchen", "design").let { it.name to it.color })
        // Somebody was faster with the very same words: there is nothing left to send.
        book.beginName(book.state.value.boards[1].summary())
        book.writeName(name = "Paint and tiles")
        computer.put("kitchen", computer.board("kitchen", "main"), Board("design", "Paint and tiles", 2, 12))
        assertEquals("Updated board “Paint and tiles”.", book.named().notice)
        assertEquals(2, computer.changes.size)
    }

    @Test fun aBoardIsNotRenamedWhileNobodyKnowsWhatItIsCalledNow() = runTest {
        val book = open()
        book.beginName(book.state.value.boards[1].summary())
        book.writeName(colorIndex = 4)
        desktop.closeConnections()
        desktop.unreachable = true
        val stuck = book.named()
        assertNotNull(stuck.problem)
        assertEquals(4, stuck.naming!!.colorIndex)
        assertTrue(computer.changes.isEmpty())
        desktop.unreachable = false
        assertEquals("Updated board “Design”.", book.named().notice)
        assertEquals(1, computer.changes.size)
    }

    @Test fun onlyABoardThatWasJustMadeIsOpened() = runTest {
        val book = open()
        book.beginName(null)
        book.writeName(name = "Garden")
        assertEquals(book.named().board!!.id, book.state.value.made)
        book.beginName(book.state.value.board!!.summary())
        assertNull(book.state.value.made)
        book.writeName(name = "Garden and shed")
        assertNull(book.named().made)
    }

    // ---- What somebody writes is not lost ----

    @Test fun wordsSurviveBackAnotherBoardAndAnotherProject() = runTest {
        val book = open()
        assertTrue(book.begin(OpeningTask.New(BoardColumn.InProgress)))
        book.write { it.copy(title = "Order the lamp") }
        // Back, and another board.
        book.endTask()
        book.choose("design")
        assertEquals("Order the lamp", book.state.value.task!!.title)
        // Another task does not replace them. Asking for a new one leads back to them.
        assertFalse(book.begin(OpeningTask.Saved(3)))
        assertTrue(book.begin(OpeningTask.New(BoardColumn.ToDo)))
        assertEquals("Order the lamp", book.state.value.task!!.title)
        assertEquals(BoardColumn.InProgress, book.state.value.task!!.column)
        // Another project, and back again, also after the store has made a new book.
        val garden = open("garden")
        assertNull(garden.state.value.task)
        garden.begin(OpeningTask.New(BoardColumn.ToDo))
        garden.write { it.copy(title = "Buy a pump") }
        val again = open()
        assertEquals("Order the lamp", again.state.value.task!!.title)
        again.saved()
        assertEquals(listOf("Call Malik", "Buy tiles", "Order the lamp"), titles("kitchen", "main"))
        assertTrue(kept.getValue("kitchen").nothing)
        assertEquals("Buy a pump", kept.getValue("garden").task!!.title)
    }

    @Test fun wordsSurviveTheirBoard() = runTest {
        val book = open()
        book.choose("design")
        book.begin(OpeningTask.New(BoardColumn.ToDo))
        book.write { it.copy(title = "Order the lamp", details = "The green one", reminder = "2030-05-14T09:00") }
        assertEquals("design", book.state.value.task!!.board)
        book.deleteBoard("design")
        val after = book.answered()
        assertEquals("main", after.task!!.board)
        assertEquals("Order the lamp", after.task.title)
        assertTrue(after.canSaveTask)
        book.saved()
        assertEquals("The green one", computer.board("kitchen", "main").tasks.last().details)
        assertEquals("2030-05-14T09:00", computer.board("kitchen", "main").tasks.last().reminder)
    }

    @Test fun changedWordsOfATaskSurviveTheDeletionOfItsBoard() = runTest {
        val book = open()
        book.begin(OpeningTask.Saved(3))
        assertEquals("design", book.state.value.task!!.board)
        book.write { it.copy(title = "Pick calm colours") }
        book.deleteBoard("design")
        val after = book.answered()
        assertEquals("Pick calm colours", after.task!!.title)
        assertEquals("This task is no longer on your computer. Saving adds it as a new one.", after.problem)
        assertEquals("Task added to To do.", book.saved().notice)
        assertEquals(listOf("Call Malik", "Buy tiles", "Pick calm colours"), titles("kitchen", "main"))
        // One that was only looked at has nothing to keep.
        book.begin(OpeningTask.Saved(1))
        computer.edit("kitchen", 1) { null }
        book.refresh()
        assertNull(book.answered().task)
        assertEquals("This task is no longer on your computer.", book.state.value.problem)
    }

    @Test fun lookingAtATaskKeepsNothing() = runTest {
        val book = open()
        book.begin(OpeningTask.Saved(1))
        assertFalse(book.state.value.canSaveTask)
        assertTrue("another one takes its place", book.begin(OpeningTask.Saved(2)))
        book.endTask()
        assertNull(book.state.value.task)
        book.begin(OpeningTask.New(BoardColumn.Done))
        assertEquals("Give the task a title.", book.state.value.task!!.problem)
        assertFalse(book.state.value.canSaveTask)
        book.endTask()
        assertNull(book.state.value.task)
        assertTrue(kept.getValue("kitchen").nothing)
    }

    @Test fun aReminderThatIsSwitchedOffAndOnIsTheSame() {
        val chosen = TaskDraft("main", BoardColumn.ToDo, "Call Malik", reminder = "2030-05-14T09:00")
        val off = chosen.remind(false)
        assertNull(off.reminder)
        assertEquals("2030-05-14T09:00", off.remind(true).reminder)
        assertEquals("twice", "2030-05-14T09:00", off.remind(false).remind(true).reminder)
        // One that was never set starts tomorrow at nine.
        assertEquals(suggestedReminder(), TaskDraft("main", BoardColumn.ToDo).remind(true).reminder)
    }

    // ---- Changing tasks ----

    @Test fun everyChangeIsSentOnceWithTheNewestRevision() = runTest {
        val book = open()
        book.ticked(1, BoardColumn.Done)
        book.ticked(1, BoardColumn.Done)
        assertEquals("it is there already", 1, computer.changes.size)
        book.ticked(1, BoardColumn.ToDo)
        // Three quick ones: none is lost, and each goes with what the one before made of the board.
        book.move("main", 1, BoardColumn.InProgress)
        book.move("main", 2, BoardColumn.Done)
        book.archive("main", 2, true)
        val after = book.answered()
        assertNull(after.problem)
        assertEquals(listOf<Long?>(1, 2, 3, 4, 5), computer.changes.map { it.second.numberField("revision") })
        assertEquals(1, after.boards[0].archivedCards.size)
        assertEquals("Task archived.", after.notice)
        book.archive("main", 2, false)
        assertEquals("Task restored.", book.answered().notice)
        book.moveToBoard("main", 2, "design")
        assertEquals("Task moved to Design.", book.answered().notice)
        assertEquals("done", computer.board("kitchen", "design").tasks.last().column)
        assertEquals(7, computer.changes.size)
    }

    /** The list shows it to whoever sees it. */
    @Test fun aMoveIsSaidAloudOnceItIsDone() = runTest {
        val book = open()
        val heard = mutableListOf<String>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { book.aloud.collect { heard += it } }
        book.ticked(1, BoardColumn.Done)
        assertEquals(listOf("Task moved to Done."), heard)
        assertNull("words above the list would push it away under the finger", book.state.value.notice)
        book.ticked(1, BoardColumn.Done)
        book.ticked(1, BoardColumn.ToDo)
        assertEquals(listOf("Task moved to Done.", "Task moved to To do."), heard)
        // One that was not done says why instead.
        computer.edit("kitchen", 2) { Task(it.id, "Buy blue tiles") }
        book.ticked(1, BoardColumn.Done)
        assertEquals(2, heard.size)
        assertNotNull(book.state.value.problem)
    }

    @Test fun wordsAreSavedBeforeTheMoveAndOnlyWhatChanged() = runTest {
        val book = open()
        book.begin(OpeningTask.Saved(1))
        book.write { it.copy(title = "Call Malik today", column = BoardColumn.InProgress, board = "design") }
        assertEquals("Task saved.", book.saved().notice)
        assertNull(book.state.value.task)
        assertEquals(listOf("edit_card", "move_card_to_board"), computer.words)
        assertEquals("Call Malik today", computer.board("kitchen", "design").tasks.last().title)
        assertEquals("Ask for a price", computer.board("kitchen", "design").tasks.last().details)

        book.begin(OpeningTask.Saved(2))
        book.write { it.copy(column = BoardColumn.Done) }
        assertEquals("Task moved to Done.", book.saved().notice)
        book.begin(OpeningTask.Saved(2))
        book.write { it.copy(reminder = "2030-05-14T09:00") }
        book.saved()
        assertEquals(listOf("edit_card", "move_card_to_board", "move_card", "edit_card"), computer.words)
        assertEquals("2030-05-14T09:00", computer.board("kitchen", "main").tasks.last().reminder)
    }

    @Test fun onlyTheMoveIsLeftWhenTheWordsHaveArrived() = runTest {
        desktop.onRead = { query ->
            if ((query["action"] as? JsonObject)?.textField("op") == "move_card" && computer.changes.size == 1) throw FakeDesktop.Refusal("invalid_request", "No.")
            computer.answer(query)
        }
        val book = open()
        book.begin(OpeningTask.Saved(1))
        book.write { it.copy(title = "Call Malik today", column = BoardColumn.Done) }
        val half = book.saved()
        assertEquals("No.", half.problem)
        assertFalse(half.task!!.wordsChanged)
        assertTrue(half.task.moved)
        assertEquals(listOf("edit_card"), computer.words)
        computer.changes += "kitchen" to JsonObject(emptyMap())
        assertEquals("Task moved to Done.", book.saved().notice)
        assertEquals("move_card", computer.words.last())
        assertEquals(1, computer.words.count { it == "edit_card" })
    }

    @Test fun anArchivedTaskIsRestoredBeforeItIsChanged() = runTest {
        computer.edit("kitchen", 1) { Task(it.id, it.title, it.details, it.column, archived = true) }
        val book = open()
        book.begin(OpeningTask.Saved(1))
        book.write { it.copy(title = "Other words") }
        assertEquals("Call Malik", book.state.value.task!!.title)
        assertFalse(book.state.value.canSaveTask)
        book.archive("main", 1, false)
        val restored = book.answered()
        assertFalse(restored.task!!.saved!!.archived)
        book.write { it.copy(title = "Other words") }
        assertTrue(book.state.value.canSaveTask)
        book.discardTask()
        // Archiving the open one closes it.
        book.begin(OpeningTask.Saved(1))
        book.archive("main", 1, true)
        assertNull(book.answered().task)
    }

    /** Pressed while the boards are read: what is saved is what was there to be seen at the press. */
    @Test fun nothingIsWrittenInAfterSaveWasPressed() = runTest {
        val book = open()
        book.begin(OpeningTask.New(BoardColumn.ToDo))
        book.write { it.copy(title = "Order the lamp") }
        desktop.replyDelayMs = { 200 }
        book.refresh()
        book.state.first { it.reading }
        book.saveTask()
        assertTrue(book.state.value.savingTask)
        assertFalse(book.state.value.canSaveTask)
        book.write { it.copy(title = "Order the lamp and a bulb") }
        book.discardTask()
        assertEquals("Order the lamp", book.state.value.task!!.title)
        assertFalse(book.answered().savingTask)
        assertEquals("Order the lamp", computer.board("kitchen", "main").tasks.last().title)

        book.beginName(null)
        book.writeName(name = "Garden")
        book.refresh()
        book.state.first { it.reading }
        book.saveName()
        assertTrue(book.state.value.savingName)
        assertFalse("only what is being saved stands still", book.state.value.savingTask)
        book.writeName(name = "Garden and shed")
        assertEquals("Garden", book.answered().board!!.name)
        assertEquals(listOf("add_card", "create_board"), computer.words)
    }

    @Test fun aSaveStopsWhereTheReadingBeforeItBroughtNews() = runTest {
        val book = open()
        book.begin(OpeningTask.Saved(1))
        book.write { it.copy(title = "Call Malik today") }
        computer.edit("kitchen", 1) { null }
        desktop.replyDelayMs = { 200 }
        book.refresh()
        book.state.first { it.reading }
        book.saveTask()
        val after = book.answered()
        assertEquals("This task is no longer on your computer. Saving adds it as a new one.", after.problem)
        assertEquals("Call Malik today", after.task!!.title)
        assertTrue("the person decides", computer.changes.isEmpty())
        assertTrue(after.canSaveTask)
    }

    // ---- Somebody else changes the same board ----

    /** The computer looks for the task before it looks at the revision, so this is a refusal and not a stale answer. */
    @Test fun aTaskThatIsGoneThereIsNotGoneOnWithForEver() = runTest {
        val book = open()
        book.begin(OpeningTask.Saved(1))
        book.write { it.copy(title = "Call Malik today") }
        computer.edit("kitchen", 1) { null }
        val asked = desktop.requests.count { it == "data:project_boards" }
        val refused = book.saved()
        assertEquals(listOf("edit_card"), computer.words)
        assertEquals("the boards are read once by themselves", asked + 1, desktop.requests.count { it == "data:project_boards" })
        assertEquals("This task is no longer on your computer. Saving adds it as a new one.", refused.problem)
        assertEquals(listOf("Buy tiles"), refused.boards[0].cards.map { it.title })
        assertEquals("Task added to To do.", book.saved().notice)
        assertEquals(listOf("Buy tiles", "Call Malik today"), titles("kitchen", "main"))
    }

    @Test fun aBoardThatIsGoneThereIsNotShownAnyMore() = runTest {
        val book = open()
        book.choose("design")
        computer.put("kitchen", computer.board("kitchen", "main"))
        book.ticked(3, BoardColumn.Done, board = "design")
        val after = book.state.value
        assertEquals("That board is no longer here.", after.problem)
        assertEquals("main", after.board!!.id)
        assertTrue("and everything else can be changed at once", after.ready)
        // The same while its name was written.
        computer.put("kitchen", computer.board("kitchen", "main"), Board("design", "Design", tasks = listOf(Task(3, "Pick colours"))))
        book.refresh()
        book.answered()
        book.beginName(book.state.value.boards[1].summary())
        book.writeName(name = "Looks")
        computer.put("kitchen", computer.board("kitchen", "main"))
        val named = book.named()
        assertEquals("This board is no longer on your computer. Saving makes a new one.", named.problem)
        assertEquals("Looks", book.named().board!!.name)
        assertEquals(listOf("move_card", "create_board"), computer.words)
    }

    @Test fun aTaskThatWasArchivedThereIsRestoredBeforeItsWordsAreSaved() = runTest {
        val book = open()
        book.begin(OpeningTask.Saved(1))
        book.write { it.copy(title = "Call Malik today") }
        computer.edit("kitchen", 1) { Task(it.id, it.title, it.details, it.column, archived = true) }
        val refused = book.saved()
        assertEquals("This task was archived on your computer. Restore it to save your words.", refused.problem)
        assertTrue(refused.task!!.holdsUnsaved)
        assertFalse(refused.canSaveTask)
        book.archive("main", 1, false)
        assertTrue(book.answered().canSaveTask)
        assertEquals("Task saved.", book.saved().notice)
        assertEquals("Call Malik today", computer.board("kitchen", "main").tasks.first().title)
    }

    @Test fun thePersonAlsoChoosesForATaskThatWasArchivedMeanwhile() = runTest {
        for (keep in listOf(true, false)) {
            computer.edit("kitchen", 1) { Task(1, "Call Malik") }
            val book = open()
            book.begin(OpeningTask.Saved(1))
            book.write { it.copy(title = "Call Malik today") }
            computer.edit("kitchen", 1) { Task(1, "Write to Malik", archived = true) }
            book.refresh()
            assertEquals("Write to Malik", book.answered().task!!.theirs!!.title)
            book.resolveTask(keep)
            val chosen = book.state.value.task!!
            assertNull(chosen.theirs)
            assertEquals(if (keep) "Call Malik today" else "Write to Malik", chosen.title)
            assertEquals(keep, chosen.holdsUnsaved)
            book.discardTask()
        }
        assertTrue(computer.changes.isEmpty())
    }

    @Test fun aChangeOnTheComputerIsPutTogetherWithTheWords() = runTest {
        val book = open()
        book.begin(OpeningTask.Saved(1))
        book.write { it.copy(title = "Call Malik today") }
        computer.edit("kitchen", 1) { Task(it.id, it.title, "Ask for two prices", "in_progress") }
        val stale = book.saved()
        assertEquals("It is not sent again by itself", 1, computer.changes.size)
        assertFalse("what the computer has now was read", stale.needsRefresh)
        assertEquals("This board changed on your computer. Your words are still here. Save again.", stale.problem)
        assertEquals("Call Malik today", stale.task!!.title)
        assertEquals("Ask for two prices", stale.task.details)
        assertEquals(BoardColumn.InProgress, stale.task.column)
        assertNull(stale.task.theirs)
        assertEquals("Task saved.", book.saved().notice)
        val saved = computer.board("kitchen", "main").tasks.first()
        assertEquals("Call Malik today" to "Ask for two prices", saved.title to saved.details)
        assertEquals("in_progress", saved.column)
    }

    @Test fun whereBothChangedTheSameWordsThePersonChooses() = runTest {
        for (keep in listOf(true, false)) {
            computer.edit("kitchen", 1) { Task(1, "Call Malik") }
            val book = open()
            book.begin(OpeningTask.Saved(1))
            book.write { it.copy(title = "Call Malik today") }
            computer.edit("kitchen", 1) { Task(1, "Write to Malik") }
            repeat(2) {
                book.refresh()
                book.answered()
                assertEquals("reading again decides nothing", "Write to Malik", book.state.value.task!!.theirs!!.title)
            }
            assertEquals("Call Malik today", book.state.value.task!!.title)
            assertFalse(book.state.value.canSaveTask)
            book.resolveTask(keep)
            assertEquals(if (keep) "Call Malik today" else "Write to Malik", book.state.value.task!!.title)
            assertEquals(keep, book.state.value.canSaveTask)
            book.discardTask()
        }
        assertTrue(computer.changes.isEmpty())
    }

    @Test fun aTickOnAnOldBoardAsksForAReadingFirst() = runTest {
        val book = open()
        computer.edit("kitchen", 2) { Task(it.id, "Buy blue tiles") }
        book.move("main", 1, BoardColumn.Done)
        // The second one would go to the same old board, so it is not sent at all.
        book.move("main", 2, BoardColumn.Done)
        val stale = book.answered()
        assertTrue(stale.needsRefresh)
        assertEquals("This board changed on your computer. Refresh to see the latest tasks, then try again.", stale.problem)
        assertEquals(1, computer.changes.size)
        book.ticked(1, BoardColumn.Done)
        assertEquals(1, computer.changes.size)
        book.dismissProblem()
        assertNotNull("it stays until the boards were read", book.state.value.problem)
        book.refresh()
        assertNull(book.answered().problem)
        book.ticked(1, BoardColumn.Done)
        assertEquals(2, computer.changes.size)
        assertEquals("done", computer.board("kitchen", "main").tasks.first().column)
    }

    // ---- An answer that never comes ----

    @Test fun aLostAnswerIsLookedUpAndNothingIsSentTwice() = runTest {
        val book = open()
        book.begin(OpeningTask.New(BoardColumn.ToDo))
        book.write { it.copy(title = "Order the lamp") }
        desktop.dropReplyFor = "project_board_mutate"
        val added = book.saved()
        assertNull("the board shows that it was added", added.task)
        assertEquals("Task added to To do.", added.notice)
        assertNull(added.problem)

        book.begin(OpeningTask.Saved(2))
        book.write { it.copy(details = "Blue ones") }
        desktop.dropReplyFor = "project_board_mutate"
        assertEquals("Task saved.", book.saved().notice)
        assertNull(book.state.value.task)

        book.beginName(null)
        book.writeName(name = "Garden")
        desktop.dropReplyFor = "project_board_mutate"
        val made = book.named()
        assertNull(made.naming)
        assertEquals("Created board “Garden”.", made.notice)
        assertEquals("Garden", made.board!!.name)
        assertEquals(listOf("add_card", "edit_card", "create_board"), computer.words)
    }

    @Test fun aTaskThatNeverArrivedSaysSoAndIsLeftToThePerson() = runTest {
        var lose = false
        desktop.onRead = { query ->
            // The connection breaks before the computer has read it.
            if (lose && query.textField("kind") == "project_board_mutate") {
                lose = false
                desktop.dropReplyFor = "project_board_mutate"
                computer.changes += "kitchen" to JsonObject(emptyMap())
                JsonObject(emptyMap())
            } else computer.answer(query)
        }
        val book = open()
        // One that says the same is there already. It is not taken for the new one.
        book.begin(OpeningTask.New(BoardColumn.ToDo))
        book.write { it.copy(title = "Call Malik", details = "Ask for a price") }
        lose = true
        val lost = book.saved()
        assertEquals("Call Malik", lost.task!!.title)
        assertEquals("This task wasn’t saved. Try saving again.", lost.problem)
        assertEquals(1, computer.changes.size)
        assertTrue(lost.canSaveTask)
        assertEquals("Task added to To do.", book.saved().notice)
        assertEquals(listOf("Call Malik", "Buy tiles", "Call Malik"), titles("kitchen", "main"))
    }

    @Test fun aSaveThatCannotBeLookedUpKeepsTheWordsUntilItCan() = runTest {
        val book = open()
        book.begin(OpeningTask.New(BoardColumn.ToDo))
        book.write { it.copy(title = "Order the lamp") }
        desktop.dropReplyFor = "project_board_mutate"
        desktop.unreachable = true
        val unsure = book.saved()
        assertEquals(NOT_CHECKED, unsure.problem)
        assertTrue(unsure.needsRefresh)
        assertEquals("Order the lamp", unsure.task!!.title)
        assertFalse("it may be there already", unsure.canSaveTask)
        book.saveTask()
        book.write { it.copy(title = "Something else") }
        assertEquals("Order the lamp", book.state.value.task!!.title)
        // The app shows the project again, or another computer was chosen in between: it is still looked up first.
        assertNotNull(kept.getValue("kitchen").task!!.sent)
        desktop.unreachable = false
        val again = open()
        assertNull(again.state.value.task)
        assertEquals("Task added to To do.", again.state.value.notice)
        assertEquals(1, computer.changes.size)
    }

    @Test fun aLostTickIsLookedUpBeforeTheNextOne() = runTest {
        val book = open()
        desktop.dropReplyFor = "project_board_mutate"
        book.ticked(1, BoardColumn.Done)
        assertEquals("Your computer did not answer. Refresh to see whether it was done.", book.state.value.problem)
        assertTrue(book.state.value.needsRefresh)
        book.ticked(2, BoardColumn.Done)
        assertEquals(1, computer.changes.size)
        book.refresh()
        val after = book.answered()
        assertEquals(BoardColumn.Done, after.boards[0].cards[0].column)
        assertNull(after.problem)
        assertEquals(1, computer.changes.size)
    }

    @Test fun nothingIsSentOverAConnectionThatIsGone() = runTest {
        val book = open()
        desktop.closeConnections()
        book.ticked(1, BoardColumn.Done)
        val again = book.state.value
        // The boards were read, which connected again. The change is left to the person.
        assertTrue(computer.changes.isEmpty())
        assertEquals("The phone had to connect again first, so nothing was changed. Try again.", again.problem)
        assertFalse(again.needsRefresh)
        book.ticked(1, BoardColumn.Done)
        assertEquals(1, computer.changes.size)
        assertNull(book.state.value.problem)
    }

    // ---- Reading ----

    @Test fun anOlderComputerIsAskedOnce() = runTest {
        desktop.onRead = { throw FakeDesktop.Refusal("invalid_request", "Malformed remote request.") }
        val book = open()
        assertEquals(false, book.state.value.offered)
        assertFalse(book.state.value.loaded)
        assertNull("nothing is wrong with such a computer", book.state.value.listProblem)
        assertNull(book.state.value.problem)
        assertFalse(book.begin(OpeningTask.New(BoardColumn.ToDo)))
        val asked = desktop.requests.count { it == "data:project_boards" }
        book.refresh()
        book.answered()
        open("garden")
        assertEquals(asked, desktop.requests.count { it == "data:project_boards" })
        assertTrue(BOARDS_UNSUPPORTED.startsWith("Update Sovra"))
    }

    @Test fun whatWasReadStaysWhenItCannotBeReadAgain() = runTest {
        desktop.unreachable = true
        val book = open()
        assertNotNull(book.state.value.listProblem)
        assertFalse(book.state.value.loaded)
        desktop.unreachable = false
        book.refresh()
        val read = book.answered()
        assertNull(read.listProblem)
        assertTrue(read.ready)
        desktop.closeConnections()
        desktop.unreachable = true
        book.refresh()
        val old = book.answered()
        assertEquals(read.boards, old.boards)
        assertNotNull(old.listProblem)
    }

    // ---- What is written ----

    @Test fun whatIsWrongWithATaskIsSaidInWords() {
        fun problem(title: String, details: String = "") = TaskDraft("main", BoardColumn.ToDo, title, details).problem
        assertNull(problem("Buy tiles"))
        assertNull(problem("  Buy tiles  ", "Two\nlines"))
        assertNull("letters are counted, not halves of them", problem("🌷".repeat(120)))
        assertEquals("Give the task a title.", problem("   "))
        assertEquals("Shorten the title to 120 characters.", problem("x".repeat(121)))
        assertEquals("Use one line for the title.", problem("One\nTwo"))
        assertEquals("Shorten the details to 2000 characters.", problem("a", "x".repeat(2001)))
        assertEquals("Give the board a name.", BoardNameDraft().problem)
        assertEquals("Shorten the board name to 60 characters.", BoardNameDraft(name = "x".repeat(61)).problem)
    }

    @Test fun aReminderIsNeverShifted() {
        val text = "2030-03-31T02:30"
        assertEquals("the hour that is skipped in some countries that night", text, reminderText(checkNotNull(reminderTime(text))))
        assertNull(reminderTime(null))
        assertNull(reminderTime(""))
        assertNull(reminderTime("2030-02-30T09:00"))
        assertEquals("2027-01-01T09:00", suggestedReminder(LocalDateTime.of(2026, 12, 31, 23, 59)))
    }
}
