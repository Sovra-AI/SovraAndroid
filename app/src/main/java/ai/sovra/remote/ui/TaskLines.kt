/*
 * What the Boards part of a project's page and an opened board show, and the words they use,
 * worked out without drawing anything. A task is what the computer calls a card.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.data.BoardNameDraft
import ai.sovra.remote.data.TaskBookState
import ai.sovra.remote.data.TaskDraft
import ai.sovra.remote.data.Tone
import ai.sovra.remote.data.reminderTime
import ai.sovra.remote.protocol.BoardCard
import ai.sovra.remote.protocol.BoardColumn
import ai.sovra.remote.protocol.MAX_BOARDS
import ai.sovra.remote.protocol.ProjectBoard
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

/** What a board without tasks says. Its button stands under it, and the chat takes the same words. */
internal fun emptyBoard(name: String): String = "No tasks yet. Press Add task, or type “Add task to $name: Pick tiles” in the chat."

/** Said on the project's page until its only board has had a task. */
internal const val WHAT_A_BOARD_IS = "A board is a list of tasks. Open it to add the first one."

/** Said once where a task can be archived. */
internal const val ARCHIVED_COME_BACK = "Archived tasks can be brought back."

/** What stands under **Boards** on a project's page. */
internal enum class BoardPart {
    /** The computer has no boards, or nobody knows: the two questions Sovra answers in the chat. */
    Questions,
    Loading,
    /** The computer has boards, and this project's could not be read. */
    Unread,
    Boards,
}

internal fun boardPart(book: TaskBookState): BoardPart = when {
    book.loaded -> BoardPart.Boards
    book.offered == false -> BoardPart.Questions
    book.listProblem == null -> BoardPart.Loading
    book.offered == null -> BoardPart.Questions
    else -> if (book.reading) BoardPart.Loading else BoardPart.Unread
}

/** How many of a board's tasks are neither done nor archived. */
internal val ProjectBoard.left: Int get() = activeCount - doneCount

/** What is left on a board, for the end of its line. */
internal fun leftWords(board: ProjectBoard): String = when {
    board.activeCount == 0 -> "No tasks yet"
    board.left == 0 -> "All done"
    else -> "${counted(board.left, "task")} left"
}

/** A board's name among the others, as it is read aloud. */
internal fun boardAloud(board: ProjectBoard): String = "${board.name}, ${leftWords(board)}"

/** The way to another board. In a project that has as many as it may, it rests and says why. */
internal fun newBoardAloud(most: Int?): String = if (most == null) "New board" else "New board. A project can have up to $most"

/** One board on the project's page. */
internal data class ListedBoard(val id: String, val name: String, val colorIndex: Int, val left: String) {
    val says get() = "Open the board $name · $left"
}

/** How many boards the project's page shows before it is asked for all of them. */
internal const val BOARDS_SHOWN = 5

/**
 * The boards as the project's page shows them. No task is listed there by itself: it is only ever
 * something on a board.
 *
 * @property count how many boards there are, shown or not.
 * @property all every one of them is shown.
 * @property most how many the computer lets a project have.
 * @property first the project has one board, and nothing was ever put on it: not even an archived task is there.
 * @property unsavedTask what the task is called that nobody has saved yet, and [unsavedName] the same for a board's name.
 */
internal data class BoardsOnPage(
    val part: BoardPart,
    val rows: List<ListedBoard> = emptyList(),
    val count: Int = rows.size,
    val all: Boolean = true,
    val most: Int = MAX_BOARDS,
    val first: Boolean = false,
    val unsavedTask: String? = null,
    val unsavedName: String? = null,
)

/** @param all the person asked for all of them. */
internal fun boardsOnPage(book: TaskBookState, all: Boolean = false): BoardsOnPage {
    val few = book.boards.size <= BOARDS_SHOWN
    // The ones with something left first, each group in the order it was made.
    val shown = if (few || all) book.boards else book.boards.sortedBy { it.left == 0 }.take(BOARDS_SHOWN)
    return BoardsOnPage(
        boardPart(book),
        rows = shown.map { ListedBoard(it.id, it.name, it.colorIndex, leftWords(it)) },
        count = book.boards.size,
        all = few || all,
        most = book.maxBoards,
        first = book.boards.singleOrNull()?.cards?.isEmpty() == true,
        unsavedTask = book.task?.takeIf { it.holdsUnsaved }?.let(::unsavedTaskTitle),
        unsavedName = book.naming?.takeIf { it.holdsUnsaved }?.let(::unsavedBoardName),
    )
}

internal fun unsavedTaskTitle(task: TaskDraft): String = task.title.trim().ifEmpty { "New task" }

internal fun unsavedBoardName(name: BoardNameDraft): String = name.name.trim().ifEmpty { name.board?.name ?: "New board" }

/** The quiet line of a task on its board: the heading above it says the rest. */
internal fun boardTaskState(card: BoardCard, now: LocalDateTime = LocalDateTime.now(), locale: Locale = Locale.getDefault()): String = when {
    card.archived -> "Archived · ${card.column.label}"
    card.column == BoardColumn.Done -> ""
    else -> taskWhen(card.reminder, now, locale).orEmpty()
}

/** The details as a task on its board shows the first lines of them. */
internal fun detailLines(card: BoardCard): String =
    card.details.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")

/** Said before a board goes, so that nobody loses a task with it. */
internal fun deleteWords(board: ProjectBoard): String = when (val tasks = board.cards.size) {
    0 -> "It has no tasks. This can’t be undone."
    1 -> "Its task goes with it and can’t be brought back. If you still need it, move it to another board first."
    else -> "Its $tasks tasks go with it and can’t be brought back. Move the ones you still need to another board first."
}

/** How far a board is. Null while there is nothing on it. */
internal fun boardProgress(board: ProjectBoard): String? =
    if (board.activeCount == 0) null else "${board.doneCount} of ${board.activeCount} done"

/** When a reminder comes, on the computer's clock: "Today, 09:00", "Fri, 09:00", "14 May, 09:00". */
internal fun taskWhen(reminder: String?, now: LocalDateTime = LocalDateTime.now(), locale: Locale = Locale.getDefault()): String? {
    val time = reminderTime(reminder) ?: return null
    return "${taskDay(time, now, locale)}, ${clockWords(time, locale)}"
}

private fun taskDay(time: LocalDateTime, now: LocalDateTime, locale: Locale): String =
    when (ChronoUnit.DAYS.between(now.toLocalDate(), time.toLocalDate())) {
        -1L -> "Yesterday"
        0L -> "Today"
        1L -> "Tomorrow"
        in 2L..6L -> DateTimeFormatter.ofPattern("EEE", locale).format(time)
        else -> DateTimeFormatter.ofPattern(if (time.year == now.year) "d MMM" else "d MMM uuuu", locale).format(time)
    }

internal fun clockWords(time: LocalDateTime, locale: Locale = Locale.getDefault()): String =
    DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale).format(time)

/** @property refreshes nothing can be changed before the tasks are read again. */
internal data class TaskWords(val tone: Tone, val text: String, val refreshes: Boolean)

/** What to say about the project's tasks above any part of it: why the last change was not done, or that it was. */
internal fun taskWords(book: TaskBookState): TaskWords? = when {
    book.problem != null -> TaskWords(if (book.needsRefresh) Tone.Warning else Tone.Danger, book.problem, book.needsRefresh)
    book.notice != null -> TaskWords(Tone.Success, book.notice, refreshes = false)
    else -> null
}

/** From this width the three columns stand side by side, unless the text is so large that their names would break. */
internal fun columnsFit(width: Dp, fontScale: Float): Boolean = width >= 744.dp && fontScale < 1.5f
