/*
 * What the Tasks part of a project's page and its board of tasks show, and the words they use,
 * worked out without drawing anything. A task is what the computer calls a card.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.data.TaskBookState
import ai.sovra.remote.data.TaskDraft
import ai.sovra.remote.data.Tone
import ai.sovra.remote.data.reminderTime
import ai.sovra.remote.protocol.BoardCard
import ai.sovra.remote.protocol.BoardColumn
import ai.sovra.remote.protocol.ProjectBoard
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

internal const val NO_TASKS = "Write down what needs doing, with a reminder if you like."

/** What stands under **Tasks** on a project's page. */
internal enum class TaskPart {
    /** The computer has no boards, or nobody knows: the two questions Sovra answers in the chat. */
    Questions,
    Loading,
    /** The computer has boards, and this project's could not be read. */
    Unread,
    Tasks,
}

internal fun taskPart(book: TaskBookState): TaskPart = when {
    book.loaded -> TaskPart.Tasks
    book.offered == false -> TaskPart.Questions
    book.listProblem == null -> TaskPart.Loading
    book.offered == null -> TaskPart.Questions
    else -> if (book.reading) TaskPart.Loading else TaskPart.Unread
}

/** A task and the board it was seen on. By its number alone it could be taken for another one. */
internal data class TaskKey(val board: String, val id: Long)

/** @property detail when it is due, or that it is being worked on, and its board where there are several. */
internal data class ListedTask(val board: String, val card: BoardCard, val detail: String) {
    val key get() = TaskKey(board, card.id)
    val done get() = card.column == BoardColumn.Done
}

/**
 * The tasks of every board, as the project's page shows them.
 *
 * @property left how many are neither done nor archived.
 * @property allDone there are tasks, and every one of them is done.
 * @property unsaved what the task is called that nobody has saved yet. It has a row of its own.
 */
internal data class TasksOnPage(
    val part: TaskPart,
    val rows: List<ListedTask> = emptyList(),
    val left: Int = 0,
    val allDone: Boolean = false,
    val unsaved: String? = null,
)

/** @param ticked what was ticked on this visit to the page. It stays, crossed out, so that it can be taken back. */
internal fun tasksOnPage(
    book: TaskBookState, ticked: Set<TaskKey> = emptySet(), now: LocalDateTime = LocalDateTime.now(), locale: Locale = Locale.getDefault(),
): TasksOnPage {
    val unsaved = book.task?.takeIf { it.holdsUnsaved }
    val active = book.boards.flatMap { board -> board.activeCards.map { board to it } }
    val left = active.count { (_, card) -> card.column != BoardColumn.Done }
    return TasksOnPage(
        taskPart(book),
        rows = active
            .filter { (board, card) -> card.column != BoardColumn.Done || TaskKey(board.id, card.id) in ticked }
            .filter { (_, card) -> card.id != unsaved?.saved?.id }
            // What has a time comes first, the earliest on top. The rest stays in the order it was written.
            .sortedWith(compareBy<Pair<ProjectBoard, BoardCard>, String?>(nullsLast()) { (_, card) -> card.reminder }.thenBy { (_, card) -> card.id })
            .take(NEWEST)
            .map { (board, card) ->
                val state = if (card.column == BoardColumn.Done) card.column.label
                else taskWhen(card.reminder, now, locale) ?: card.column.label.takeIf { card.column == BoardColumn.InProgress }
                ListedTask(board.id, card, listOfNotNull(state, board.name.takeIf { book.several }).joinToString(" · "))
            },
        left = left,
        allDone = left == 0 && active.isNotEmpty(),
        unsaved = unsaved?.let(::unsavedTaskTitle),
    )
}

internal fun unsavedTaskTitle(task: TaskDraft): String = task.title.trim().ifEmpty { "New task" }

/** The quiet line of a task on its board: the heading above it says the rest. */
internal fun boardTaskDetail(card: BoardCard, now: LocalDateTime = LocalDateTime.now(), locale: Locale = Locale.getDefault()): String {
    if (card.archived) return "Archived · ${card.column.label}"
    return listOfNotNull(
        taskWhen(card.reminder, now, locale).takeIf { card.column != BoardColumn.Done },
        card.details.lineSequence().firstOrNull { it.isNotBlank() }?.trim(),
    ).joinToString(" · ")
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
