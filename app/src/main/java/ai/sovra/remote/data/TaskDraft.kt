/*
 * A task, or a board's name, as somebody writes it. It is kept outside every screen until the
 * computer has it. What the computer sends meanwhile is put together with it field by field, so
 * neither side's words are lost and nothing is sent that the person did not change.
 */
package ai.sovra.remote.data

import ai.sovra.remote.protocol.BOARD_COLOR_COUNT
import ai.sovra.remote.protocol.BoardCard
import ai.sovra.remote.protocol.BoardColumn
import ai.sovra.remote.protocol.BoardSummary
import ai.sovra.remote.protocol.MAX_BOARD_NAME
import ai.sovra.remote.protocol.MAX_CARD_DETAILS
import ai.sovra.remote.protocol.MAX_CARD_TITLE
import ai.sovra.remote.protocol.ProjectBoard
import ai.sovra.remote.protocol.validateBoardReminder
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** What nobody has saved yet in one project: at most one task and one board's name. Kept while the app runs. */
internal data class UnsavedTasks(val task: TaskDraft? = null, val naming: BoardNameDraft? = null) {
    val nothing get() = task == null && naming == null
}

/** Which task the person wants to open. */
internal sealed interface OpeningTask {
    data class New(val column: BoardColumn) : OpeningTask
    data class Saved(val id: Long) : OpeningTask
}

private fun letters(text: String) = text.codePointCount(0, text.length)

/**
 * @property saved the computer's copy it was made from, and [savedBoard] the board that one is on. Null for a new task.
 * @property reminder a day and a time on the computer's clock, "YYYY-MM-DDTHH:MM", or none.
 * @property setAside the reminder that was switched off. Switching it on again brings it back.
 * @property theirs the computer's copy, while both sides have changed the same words. The person chooses.
 * @property sent it went out and no answer came. How many tasks on its board said the same before that.
 * @property gone it was on the computer and is not any more, so saving makes a new one.
 */
internal data class TaskDraft(
    val board: String,
    val column: BoardColumn,
    val title: String = "",
    val details: String = "",
    val reminder: String? = null,
    val setAside: String? = null,
    val saved: BoardCard? = null,
    val savedBoard: String? = null,
    val theirs: BoardCard? = null,
    val sent: Int? = null,
    val gone: Boolean = false,
) {
    constructor(card: BoardCard, board: String) : this(
        board, card.column, card.title, card.details, card.reminder, saved = card, savedBoard = board,
    )

    /** Title, details or reminder are not what the computer has. */
    val wordsChanged: Boolean get() =
        if (saved == null) title.isNotBlank() || details.isNotBlank() || reminder != null
        else title.trim() != saved.title.trim() || details.trim() != saved.details.trim() || reminder != saved.reminder

    /** It is to stand in another column or on another board. */
    val moved: Boolean get() = saved != null && (column != saved.column || board != savedBoard)

    /** Something would be lost, or a save the computer has not confirmed. */
    val holdsUnsaved: Boolean get() = wordsChanged || moved || sent != null

    /** The reminder is switched on or off. */
    fun remind(on: Boolean): TaskDraft =
        if (on) copy(reminder = reminder ?: setAside ?: saved?.reminder ?: suggestedReminder())
        else copy(reminder = null, setAside = reminder ?: setAside)

    /** Why it cannot be saved as it is. */
    val problem: String? get() = when {
        title.isBlank() -> "Give the task a title."
        letters(title.trim()) > MAX_CARD_TITLE -> "Shorten the title to $MAX_CARD_TITLE characters."
        title.trim().any(Char::isISOControl) -> "Use one line for the title."
        '\u0000' in details -> "Remove unsupported characters from the details."
        letters(details) > MAX_CARD_DETAILS -> "Shorten the details to $MAX_CARD_DETAILS characters."
        validateBoardReminder(reminder) != null -> "Choose the day and time of the reminder again."
        else -> null
    }

    /** How many tasks of its board say what this one does. By their words, as a number says nothing about them. */
    fun twins(boards: List<ProjectBoard>): Int = boards.firstOrNull { it.id == board }?.cards.orEmpty().count {
        title.trim() == it.title.trim() && details.trim() == it.details.trim() && reminder == it.reminder
    }

    /**
     * Goes on from what the computer has now. What the person did not touch follows the computer.
     * What only the person changed stays. Where both changed the same words, the person's stay in
     * the editor and the computer's are kept beside them in [theirs].
     */
    fun follow(boards: List<ProjectBoard>): TaskDraft {
        val was = saved ?: return onABoard(boards)
        val home = boards.firstOrNull { board -> board.cards.any { it.id == was.id } }
            ?: return copy(saved = null, savedBoard = null, theirs = null, gone = true).onABoard(boards)
        val now = home.cards.first { it.id == was.id }
        var clash = false
        fun <T> settle(mine: T, was: T, now: T): T {
            if (mine == was || mine == now) return now
            if (now != was) clash = true
            return mine
        }
        val next = copy(
            title = settle(title, was.title, now.title),
            details = settle(details, was.details, now.details),
            reminder = settle(reminder, was.reminder, now.reminder),
            column = if (column == was.column) now.column else column,
            board = if (board == savedBoard) home.id else board,
            saved = now, savedBoard = home.id,
        )
        return next.copy(theirs = now.takeIf { (clash || theirs != null) && next.wordsChanged }).onABoard(boards)
    }

    /** Its board was deleted: the words go on, on the board it was saved on or on the first one. */
    private fun onABoard(boards: List<ProjectBoard>): TaskDraft =
        if (boards.isEmpty() || boards.any { it.id == board }) this else copy(board = savedBoard ?: boards.first().id)

    /** The person has seen both and chose. */
    fun resolve(keepDraft: Boolean): TaskDraft {
        val theirs = theirs ?: return this
        return if (keepDraft) copy(theirs = null)
        else copy(title = theirs.title, details = theirs.details, reminder = theirs.reminder, theirs = null)
    }
}

/**
 * The name and the colour of a board, new or being changed.
 *
 * @property board as the computer had it when the person began. Null for a new board.
 * @property sent it went out and no answer came: the ID of the board it was about.
 */
internal data class BoardNameDraft(
    val board: BoardSummary? = null,
    val name: String = board?.name.orEmpty(),
    val colorIndex: Int = board?.colorIndex ?: 0,
    val sent: String? = null,
) {
    /** Something would be lost. The colour of a board that has no name yet is not. */
    val holdsUnsaved: Boolean get() = sent != null ||
        if (board == null) name.isNotBlank() else name.trim() != board.name.trim() || colorIndex != board.colorIndex

    /**
     * Goes on from the board as the computer has it [now]. What the person did not touch follows
     * the computer: a new colour never brings back a name that was changed there.
     */
    fun follow(now: BoardSummary): BoardNameDraft {
        val was = board ?: return this
        return copy(
            board = now,
            name = if (name.trim() == was.name.trim()) now.name else name,
            colorIndex = if (colorIndex == was.colorIndex) now.colorIndex else colorIndex,
        )
    }

    val problem: String? get() = when {
        name.isBlank() -> "Give the board a name."
        letters(name.trim()) > MAX_BOARD_NAME -> "Shorten the board name to $MAX_BOARD_NAME characters."
        name.trim().any(Char::isISOControl) -> "Use one line for the board name."
        else -> null
    }

    /** The computer has it as it is written here. */
    fun isIn(boards: List<ProjectBoard>): Boolean = boards.any {
        it.id == sent && (board == null || it.name.trim() == name.trim() && it.colorIndex == colorIndex)
    }

    companion object {
        /** Each new board starts with another colour. */
        fun new(boards: List<ProjectBoard>) = BoardNameDraft(colorIndex = boards.size % BOARD_COLOR_COUNT)
    }
}

// ---------------------------------------------------------------------------------------
// Reminders
// ---------------------------------------------------------------------------------------

private val REMINDER = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm")

/** A reminder is a day and a time on the computer's clock. It has no zone, so nothing here ever shifts it. */
internal fun reminderTime(text: String?): LocalDateTime? =
    text?.takeIf { it.isNotBlank() && validateBoardReminder(it) == null }?.let { LocalDateTime.parse(it.trim(), REMINDER) }

internal fun reminderText(time: LocalDateTime): String = REMINDER.format(time)

/** Where choosing starts: tomorrow at nine. */
internal fun suggestedReminder(now: LocalDateTime = LocalDateTime.now()): String =
    reminderText(now.toLocalDate().plusDays(1).atTime(LocalTime.of(9, 0)))
