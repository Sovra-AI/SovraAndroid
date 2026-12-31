/*
 * One project's tasks and what is being written for them. Each project has a book of its own, so
 * an answer can never land in another one. Every change carries the revision that was read last
 * and is sent once: after a stale or a lost answer only a new reading says what the computer has.
 */
package ai.sovra.remote.data

import ai.sovra.remote.protocol.BOARDS_UNSUPPORTED
import ai.sovra.remote.protocol.BoardAction
import ai.sovra.remote.protocol.BoardCard
import ai.sovra.remote.protocol.BoardColumn
import ai.sovra.remote.protocol.BoardSummary
import ai.sovra.remote.protocol.ErrorCode
import ai.sovra.remote.protocol.MAX_BOARDS
import ai.sovra.remote.protocol.Outcome
import ai.sovra.remote.protocol.ProjectBoard
import ai.sovra.remote.protocol.ProjectBoardsSnapshot
import ai.sovra.remote.protocol.newBoardId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val BOARD_CHANGED = "This board changed on your computer. Refresh to see the latest tasks, then try again."
private const val NO_ANSWER = "Your computer did not answer. Refresh to see whether it was done."
private const val NOT_SENT = "The phone had to connect again first, so nothing was changed. Try again."
private const val NOT_THERE = "That task is no longer here. Look through the tasks and try again."
/** A save whose answer did not come and could not be looked up either. */
internal const val NOT_CHECKED = "Couldn’t check the save. Your writing is still here. Reconnect and check again."

/**
 * @property offered whether the computer has boards. Null until it was asked.
 * @property reading the boards are being read.
 * @property saving a change is on its way.
 * @property savingTask the words of the task are being saved, from the press on. They stand still until that has ended.
 * @property savingName the same for the name of a board.
 * @property needsRefresh what is shown may not be what the computer has. Nothing is changed before the next reading.
 * @property listProblem why the tasks could not be read.
 * @property problem why a change was not done.
 * @property made the board that was made from the name written last. It is to be shown.
 */
internal data class TaskBookState(
    val boards: List<ProjectBoard> = emptyList(),
    val maxBoards: Int = MAX_BOARDS,
    val loaded: Boolean = false,
    val offered: Boolean? = null,
    val reading: Boolean = false,
    val saving: Boolean = false,
    val savingTask: Boolean = false,
    val savingName: Boolean = false,
    val needsRefresh: Boolean = false,
    val chosen: String? = null,
    val listProblem: String? = null,
    val problem: String? = null,
    val notice: String? = null,
    val task: TaskDraft? = null,
    val naming: BoardNameDraft? = null,
    val made: String? = null,
) {
    /** The board that is shown. */
    val board: ProjectBoard? get() = boards.firstOrNull { it.id == chosen } ?: boards.firstOrNull()
    val several: Boolean get() = boards.size > 1
    val full: Boolean get() = boards.size >= maxBoards

    /** The boards are what the computer has, as far as anybody knows, and can be changed. */
    val ready: Boolean get() = loaded && !needsRefresh
    val holdsUnsavedTask: Boolean get() = task?.holdsUnsaved == true
    val holdsUnsavedName: Boolean get() = naming?.holdsUnsaved == true
    val canSaveTask: Boolean get() = ready && !savingTask && task != null && task.sent == null && task.problem == null && task.theirs == null &&
        task.saved?.archived != true && (task.saved == null || task.wordsChanged || task.moved)
    val canSaveName: Boolean get() = ready && !savingName && naming != null && naming.sent == null && naming.problem == null &&
        (naming.board != null && naming.holdsUnsaved || naming.board == null && !full)

    /** This is the task with the unsaved words. */
    fun isWriting(wanted: OpeningTask): Boolean = task != null && task.holdsUnsaved && when (wanted) {
        is OpeningTask.New -> task.saved == null
        is OpeningTask.Saved -> task.saved?.id == wanted.id
    }
}

/**
 * @param unsaved what was being written when this project was open last.
 * @param keep is told whenever that changes, and keeps it for as long as the app runs.
 * @param known whether the computer has boards, as far as any project has shown.
 * @param boardsAre is told which boards there are, after every answer.
 * @param read the project's boards.
 * @param send one change. It must send it at most once.
 */
internal class TaskBook(
    private val scope: CoroutineScope,
    unsaved: UnsavedTasks = UnsavedTasks(),
    private val keep: (UnsavedTasks) -> Unit = {},
    private val known: () -> Boolean? = { null },
    private val boardsAre: (List<BoardSummary>) -> Unit = {},
    private val read: suspend () -> Outcome<ProjectBoardsSnapshot>,
    private val send: suspend (BoardAction) -> Outcome<ProjectBoardsSnapshot>,
) {
    private val current = MutableStateFlow(TaskBookState(task = unsaved.task, naming = unsaved.naming))
    val state = current.asStateFlow()

    private val spoken = MutableSharedFlow<String>(extraBufferCapacity = 8)
    /** What was done where the list alone shows it. Said to whoever listens then, and to nobody later. */
    val aloud = spoken.asSharedFlow()

    private var now: TaskBookState
        get() = current.value
        set(value) {
            val before = current.value
            current.value = value
            if (!closed && (before.task != value.task || before.naming != value.naming)) keep(UnsavedTasks(value.task, value.naming))
        }
    private var closed = false
    private var reading: Job? = null
    private val turn = Mutex()
    private var waiting = 0

    /** Another computer is chosen, or this one is gone. An answer that still comes changes nothing. */
    fun close() {
        closed = true
    }

    // ---- What is shown ----

    fun choose(board: String) {
        if (now.boards.any { it.id == board }) now = now.copy(chosen = board, notice = null)
    }

    fun dismissNotice() {
        now = now.copy(notice = null)
    }

    fun dismissProblem() {
        if (!now.needsRefresh) now = now.copy(problem = null)
    }

    // ---- Reading ----

    /** Reads the boards once, for everybody who asks meanwhile. A screen that goes away does not end it. */
    fun refresh() {
        // The answer to a change brings the boards with it.
        if (closed || now.saving || reading?.isActive == true) return
        now = now.copy(reading = true)
        reading = scope.launch { look() }
    }

    /** @return whether what is shown now is what the computer has. */
    private suspend fun look(): Boolean {
        if (closed) return false
        now = now.copy(reading = true, offered = now.offered ?: known())
        val reply = read()
        if (closed) return false
        now = now.copy(reading = false, offered = now.offered ?: known())
        when {
            reply is Outcome.Ok -> {
                now = now.copy(listProblem = null, problem = null)
                apply(reply.value)
            }
            // The project is as it is on a computer without boards. That is nothing to complain about.
            reply is Outcome.Failed && reply.message == BOARDS_UNSUPPORTED ->
                now = now.copy(boards = emptyList(), loaded = false, offered = false, needsRefresh = false, listProblem = null, problem = null)
            reply is Outcome.Failed ->
                // What was sent and never answered is still to be looked up. That matters more than the list.
                now = if (now.task?.sent != null || now.naming?.sent != null)
                    now.copy(needsRefresh = true, problem = NOT_CHECKED, listProblem = reply.message.takeUnless { now.loaded })
                else now.copy(listProblem = reply.message)
        }
        return reply is Outcome.Ok
    }

    private fun apply(snapshot: ProjectBoardsSnapshot) {
        val boards = snapshot.boards
        now = now.copy(
            boards = boards, maxBoards = snapshot.maxBoards, loaded = true, offered = true, needsRefresh = false, listProblem = null,
            chosen = now.chosen?.takeIf { id -> boards.any { it.id == id } } ?: boards.firstOrNull()?.id,
        )
        boardsAre(boards.map { it.summary() })
        followTask()
        followName()
    }

    // ---- Changing something ----

    private enum class Answer { Done, Refused, Changed, Unknown }

    private enum class Writing { Task, Name }

    /**
     * One change after the other, each once. It waits for a reading under way, so that it carries the newest revision.
     *
     * @param saves what the person cannot write in until it is done.
     */
    private fun change(saves: Writing? = null, work: suspend () -> Unit) {
        if (closed || !now.loaded) return
        if (now.needsRefresh) {
            now = now.copy(problem = now.problem ?: BOARD_CHANGED)
            return
        }
        waiting++
        now = now.copy(saving = true, savingTask = now.savingTask || saves == Writing.Task, savingName = now.savingName || saves == Writing.Name)
        scope.launch {
            try {
                turn.withLock {
                    reading?.join()
                    // What the one before found out may stand in the way of this one. It is not sent then.
                    if (!closed && now.ready) work()
                }
            } finally {
                waiting--
                now = now.copy(
                    saving = waiting > 0,
                    savingTask = now.savingTask && saves != Writing.Task, savingName = now.savingName && saves != Writing.Name,
                )
            }
        }
    }

    private suspend fun post(action: BoardAction): Answer {
        action.validate()?.let {
            forgetSent()
            now = now.copy(problem = it)
            return Answer.Refused
        }
        now = now.copy(problem = null, notice = null)
        val reply = send(action)
        if (closed) return Answer.Refused
        return when (reply) {
            is Outcome.Ok -> {
                forgetSent()
                apply(reply.value)
                Answer.Done
            }
            is Outcome.Failed -> when (reply.code) {
                ErrorCode.StaleObservation -> {
                    forgetSent()
                    now = now.copy(needsRefresh = true, problem = BOARD_CHANGED)
                    Answer.Changed
                }
                // Not paired: the computer let go of this phone while it was on its way, and nobody heard the answer.
                ErrorCode.OutcomeUnknown, ErrorCode.NotPaired -> {
                    now = now.copy(needsRefresh = true, problem = NO_ANSWER)
                    Answer.Unknown
                }
                // Only a reading connects again. The change itself is left to the person.
                ErrorCode.StaleSession -> {
                    forgetSent()
                    look()
                    if (!closed) now = now.copy(problem = now.problem ?: NOT_SENT)
                    Answer.Refused
                }
                // It looked and said no. A task or a board that is gone there may still be in sight here.
                ErrorCode.StorageUnavailable, ErrorCode.InvalidRequest -> {
                    forgetSent()
                    now = now.copy(problem = reply.message)
                    look()
                    // The reading itself may have said why. Else the computer's own reason stays.
                    if (!closed && now.problem == null) now = now.copy(problem = reply.message)
                    Answer.Refused
                }
                else -> {
                    forgetSent()
                    now = now.copy(problem = reply.message)
                    Answer.Refused
                }
            }
        }
    }

    /** It was not done, or the answer came: there is nothing to look up. */
    private fun forgetSent() {
        now = now.copy(task = now.task?.copy(sent = null), naming = now.naming?.copy(sent = null))
    }

    private suspend fun done(action: BoardAction, words: String?): Boolean {
        if (post(action) != Answer.Done) return false
        now = now.copy(notice = words)
        return true
    }

    /** The task as it is now, on the board it was pressed on. Its number alone could mean another one by then. */
    private fun find(board: String, id: Long): Pair<ProjectBoard, BoardCard>? {
        val on = now.boards.firstOrNull { it.id == board }
        val card = on?.cards?.firstOrNull { it.id == id }
        if (on == null || card == null) {
            now = now.copy(problem = NOT_THERE)
            return null
        }
        return on to card
    }

    /** The list shows it: words above it would only push it away under the finger. They are said [aloud]. */
    fun move(board: String, id: Long, column: BoardColumn) = change {
        val (on, card) = find(board, id) ?: return@change
        if (card.column != column && done(BoardAction.MoveCard(on.id, on.revision, id, column), null)) {
            spoken.tryEmit("Task moved to ${column.label}.")
        }
    }

    fun moveToBoard(board: String, id: Long, to: String) = change {
        val (on, card) = find(board, id) ?: return@change
        val target = now.boards.firstOrNull { it.id == to && it.id != board } ?: return@change
        done(BoardAction.MoveCardToBoard(on.id, on.revision, id, to, card.column), "Task moved to ${target.name}.")
    }

    fun archive(board: String, id: Long, archived: Boolean) = change {
        val (on, card) = find(board, id) ?: return@change
        if (card.archived == archived) return@change
        val ended = done(BoardAction.ArchiveCard(on.id, on.revision, id, archived), if (archived) "Task archived." else "Task restored.")
        // An archived task has nothing left to change, so the page it was opened from takes its place.
        if (ended && archived && now.task?.saved?.id == id && !now.holdsUnsavedTask) now = now.copy(task = null)
    }

    /** Its tasks go with it. The last board stays. */
    fun deleteBoard(id: String) = change {
        if (now.several && now.boards.any { it.id == id }) done(BoardAction.DeleteBoard(id), "Board deleted.")
    }

    // ---- The task being written ----

    /**
     * Opens a task, or goes on with the one that is being written if that is the one.
     *
     * @return false while other words are not saved. They are never replaced here.
     */
    fun begin(wanted: OpeningTask): Boolean {
        if (now.isWriting(wanted)) return true
        if (!now.loaded || now.holdsUnsavedTask) return false
        val draft = when (wanted) {
            is OpeningTask.New -> TaskDraft(now.board?.id ?: return false, wanted.column)
            is OpeningTask.Saved -> now.boards.firstNotNullOfOrNull { board ->
                board.cards.firstOrNull { it.id == wanted.id }?.let { TaskDraft(it, board.id) }
            } ?: return false
        }
        forgetProblem()
        now = now.copy(task = draft)
        return true
    }

    fun write(edit: (TaskDraft) -> TaskDraft) {
        if (now.task?.saved?.archived != true) rewrite(edit)
    }

    private fun rewrite(edit: (TaskDraft) -> TaskDraft) {
        val draft = now.task ?: return
        if (draft.sent == null && !now.savingTask) now = now.copy(task = edit(draft))
    }

    /** A save that is on its way is not dropped: its answer says how it ended. */
    fun discardTask() {
        if (now.task == null || now.savingTask) return
        if (now.holdsUnsavedTask) forgetProblem()
        now = now.copy(task = null)
    }

    /** Nothing is kept of a task that was only looked at. */
    fun endTask() {
        if (!now.holdsUnsavedTask) discardTask()
    }

    /** Also for a task that was archived meanwhile: choosing changes nothing on the computer. */
    fun resolveTask(keepDraft: Boolean) = rewrite { it.resolve(keepDraft) }

    /** What went wrong before is not said about the next thing, unless the boards are still to be read again. */
    private fun forgetProblem() = dismissProblem()

    /**
     * Saves what the person changed and nothing else: the words, then the place. Each is sent
     * once. If only the first is done, only the second is still to do.
     */
    fun saveTask() {
        val pressed = now.task?.takeIf { now.canSaveTask } ?: return
        change(Writing.Task) {
            // A reading that was under way may have brought something the person has to see first.
            val draft = now.task?.takeIf { it.theirs == null && it.saved?.id == pressed.saved?.id && it.saved?.archived != true } ?: return@change
            val saved = draft.saved ?: return@change addTask(draft)
            if (draft.wordsChanged) {
                val on = boardOf(draft.savedBoard) ?: return@change
                if (!postTask(BoardAction.EditCard(on.id, on.revision, saved.id, draft.title, draft.details, draft.reminder))) return@change
            }
            // The answer has brought the task as it is now, and its board with a new revision.
            val left = now.task ?: return@change
            if (left.moved) {
                val on = boardOf(left.savedBoard) ?: return@change
                val place = if (left.board == on.id) BoardAction.MoveCard(on.id, on.revision, saved.id, left.column)
                else BoardAction.MoveCardToBoard(on.id, on.revision, saved.id, left.board, left.column)
                if (!postTask(place)) return@change
            }
            val where = if (left.board == left.savedBoard) left.column.label else boardOf(left.board)?.name
            finishTask(if (draft.wordsChanged || !left.moved || where == null) "Task saved." else "Task moved to $where.")
        }
    }

    private suspend fun addTask(draft: TaskDraft) {
        val on = boardOf(draft.board) ?: return
        if (!postTask(BoardAction.AddCard(on.id, on.revision, draft.title, draft.details, draft.column, draft.reminder))) return
        now = now.copy(chosen = draft.board)
        finishTask("Task added to ${draft.column.label}.")
    }

    private fun boardOf(id: String?) = now.boards.firstOrNull { it.id == id }

    private fun finishTask(words: String) {
        now = now.copy(task = null, problem = null, notice = words)
    }

    /** The boards are read again after a stale or a lost answer, never the change sent again. */
    private suspend fun postTask(action: BoardAction): Boolean {
        // Written down first: whatever happens on the way, it is looked up and not sent again.
        now = now.copy(task = now.task?.let { it.copy(sent = it.twins(now.boards)) })
        val answer = post(action)
        if (answer == Answer.Changed || answer == Answer.Unknown) look()
        if (answer == Answer.Changed && now.ready && now.problem == null && now.task != null && now.task?.theirs == null) {
            now = now.copy(problem = "This board changed on your computer. Your words are still here. Save again.")
        }
        return answer == Answer.Done
    }

    /** The task being written goes on from what the computer has now. */
    private fun followTask() {
        val before = now.task ?: return
        val isNew = before.saved == null
        val draft = before.copy(sent = null).follow(now.boards)
        if (before.sent != null) {
            val arrived = if (isNew) draft.board == before.board && draft.twins(now.boards) > before.sent
            else !draft.gone && !draft.holdsUnsaved
            if (arrived) return finishTask(if (isNew) "Task added to ${draft.column.label}." else "Task saved.")
        }
        val problem = when {
            draft.gone && !isNew && !before.holdsUnsaved -> "This task is no longer on your computer."
            draft.gone && !isNew -> "This task is no longer on your computer. Saving adds it as a new one."
            draft.saved?.archived == true && before.saved?.archived == false && draft.holdsUnsaved ->
                "This task was archived on your computer. Restore it to save your words."
            before.sent == null || draft.theirs != null -> now.problem
            isNew -> "This task wasn’t saved. Try saving again."
            draft.wordsChanged -> "Your changes weren’t saved. Try saving again."
            else -> "Your words are saved, but the task was not moved. Try saving again."
        }
        now = now.copy(task = draft.takeUnless { it.gone && !isNew && !before.holdsUnsaved }, problem = problem)
    }

    // ---- The name of a board ----

    /**
     * @param board null for a new one. A name nobody saved yet is gone on with, if it is for the same board.
     * @return false while the name of another one is not saved. It is never replaced here.
     */
    fun beginName(board: BoardSummary?): Boolean {
        val held = now.naming?.takeIf { it.holdsUnsaved }
        if (held != null) return held.board?.id == board?.id
        forgetProblem()
        now = now.copy(naming = if (board == null) BoardNameDraft.new(now.boards) else BoardNameDraft(board), made = null)
        return true
    }

    fun writeName(name: String? = null, colorIndex: Int? = null) {
        val draft = now.naming?.takeIf { it.sent == null && !now.savingName } ?: return
        now = now.copy(naming = draft.copy(name = name ?: draft.name, colorIndex = colorIndex ?: draft.colorIndex))
    }

    fun discardName() {
        if (now.savingName) return
        if (now.naming?.holdsUnsaved == true) forgetProblem()
        now = now.copy(naming = null)
    }

    /** Nothing is kept of a name that was only looked at. */
    fun endName() {
        if (!now.holdsUnsavedName) discardName()
    }

    /** The name stays in its box until the computer has it. */
    fun saveName() {
        val pressed = now.naming?.takeIf { now.canSaveName } ?: return
        change(Writing.Name) {
            // The computer takes a name and a colour together and does not check what they were before.
            // So they are read first: only what the person changed may be different afterwards.
            if (pressed.board != null && !look()) {
                if (!closed) now = now.copy(problem = now.problem ?: now.listProblem)
                return@change
            }
            val draft = now.naming?.takeIf { it.board?.id == pressed.board?.id } ?: return@change
            if (draft.board != null && !draft.holdsUnsaved) return@change finishName(draft, draft.board.id)
            // A new one for every try, so that the name of a deleted board can be used again and its ID never is.
            val id = draft.board?.id ?: newBoardId()
            now = now.copy(naming = draft.copy(sent = id))
            val answer = post(
                if (draft.board == null) BoardAction.CreateBoard(id, draft.name, draft.colorIndex)
                else BoardAction.RenameBoard(id, draft.name, draft.colorIndex),
            )
            when (answer) {
                Answer.Done -> finishName(draft, id)
                // Only a reading says whether it was done. It is not sent again.
                Answer.Changed, Answer.Unknown -> look()
                Answer.Refused -> Unit
            }
        }
    }

    private fun finishName(draft: BoardNameDraft, id: String) {
        val name = draft.name.trim()
        now = now.copy(
            naming = null, problem = null, chosen = id, made = id.takeIf { draft.board == null },
            notice = if (draft.board == null) "Created board “$name”." else "Updated board “$name”.",
        )
    }

    private fun followName() {
        val draft = now.naming ?: return
        val sent = draft.sent
        val there = now.boards.firstOrNull { it.id == draft.board?.id }?.summary()
        val gone = draft.board != null && there == null
        now = when {
            sent != null && draft.isIn(now.boards) -> return finishName(draft, sent)
            gone && !draft.holdsUnsaved -> now.copy(naming = null)
            // What was typed can still become a board.
            gone -> now.copy(
                naming = draft.copy(board = null, sent = null),
                problem = "This board is no longer on your computer. Saving makes a new one.",
            )
            else -> now.copy(
                naming = (if (there == null) draft else draft.follow(there)).copy(sent = null),
                problem = if (sent != null) "The board wasn’t saved. Try saving again." else now.problem,
            )
        }
    }
}
