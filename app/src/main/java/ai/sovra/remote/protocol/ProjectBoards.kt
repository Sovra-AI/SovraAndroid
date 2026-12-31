/*
 * Multi-board project kanban contract, mirrored from the desktop:
 * `SovraHarness/crates/sovra-core/src/remote_control/project_boards.rs` and
 * `crates/sovra-core/src/projects/board.rs`.
 */
package ai.sovra.remote.protocol

import java.text.Normalizer
import java.util.Locale
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal const val BOARD_COLOR_COUNT = 6
internal const val MAX_BOARDS = 20
internal const val MAX_BOARD_NAME = 60
internal const val MAX_CARD_TITLE = 120
internal const val MAX_CARD_DETAILS = 2_000
internal const val MAX_BOARD_CARDS = 200

internal enum class BoardColumn(val wire: String, val label: String) {
    ToDo("to_do", "To do"),
    InProgress("in_progress", "In progress"),
    Done("done", "Done");

    companion object {
        fun fromWire(wire: String?): BoardColumn? = entries.firstOrNull { it.wire == wire }
    }
}

internal data class BoardSummary(
    val id: String,
    val name: String,
    val colorIndex: Int,
)

internal data class BoardCard(
    val id: Long,
    val title: String,
    val details: String,
    val column: BoardColumn,
    val archived: Boolean,
    val reminder: String? = null,
)

internal data class ProjectBoard(
    val id: String,
    val name: String,
    val colorIndex: Int,
    val revision: Long,
    val cards: List<BoardCard>,
) {
    val activeCards: List<BoardCard> get() = cards.filterNot { it.archived }
    val archivedCards: List<BoardCard> get() = cards.filter { it.archived }
    val activeCount: Int get() = activeCards.size
    val doneCount: Int get() = activeCards.count { it.column == BoardColumn.Done }
    val archivedCount: Int get() = archivedCards.size

    fun cardsIn(column: BoardColumn, includeArchived: Boolean = false): List<BoardCard> =
        cards.filter { it.column == column && (includeArchived || !it.archived) }

    fun summary(): BoardSummary = BoardSummary(id = id, name = name, colorIndex = colorIndex)
}

internal data class ProjectBoardsSnapshot(
    val project: String,
    val name: String,
    val maxBoards: Int = MAX_BOARDS,
    val colorCount: Int = BOARD_COLOR_COUNT,
    val boards: List<ProjectBoard>,
) {
    val canCreateBoard: Boolean get() = boards.size < maxBoards
    val summaries: List<BoardSummary> get() = boards.map { it.summary() }
}

private val REMINDER_PATTERN = Regex("^(\\d{4})-(\\d{2})-(\\d{2})T(\\d{2}):(\\d{2})$")

internal fun validateBoardName(name: String): String? {
    val trimmed = name.trim()
    return when {
        trimmed.isEmpty() ||
            trimmed.any { it.isISOControl() } ||
            trimmed.codePointCount(0, trimmed.length) > MAX_BOARD_NAME ->
            "Give the board a one-line name of 1 to $MAX_BOARD_NAME characters."
        else -> null
    }
}

internal fun validateCardWords(title: String, details: String): String? {
    val trimmed = title.trim()
    return when {
        trimmed.isEmpty() ||
            trimmed.any { it.isISOControl() } ||
            trimmed.codePointCount(0, trimmed.length) > MAX_CARD_TITLE ->
            "Give the card a one-line title of 1 to $MAX_CARD_TITLE characters."
        '\u0000' in details || details.codePointCount(0, details.length) > MAX_CARD_DETAILS ->
            "Keep card details up to $MAX_CARD_DETAILS characters without unsupported characters."
        else -> null
    }
}

internal fun validateBoardReminder(reminder: String?): String? {
    val text = reminder?.trim().orEmpty()
    if (text.isEmpty()) return null
    val match = REMINDER_PATTERN.matchEntire(text)
        ?: return "Use YYYY-MM-DDTHH:MM for the reminder (for example 2030-05-14T09:00)."
    val year = match.groupValues[1].toIntOrNull() ?: return "Choose a valid reminder date."
    val month = match.groupValues[2].toIntOrNull() ?: return "Choose a valid reminder month."
    val day = match.groupValues[3].toIntOrNull() ?: return "Choose a valid reminder day."
    val hour = match.groupValues[4].toIntOrNull() ?: return "Choose a valid reminder hour."
    val minute = match.groupValues[5].toIntOrNull() ?: return "Choose a valid reminder minute."
    if (year !in 1970..9999 || month !in 1..12 || hour !in 0..23 || minute !in 0..59) {
        return "Choose a valid reminder date and time."
    }
    val maxDay = when (month) {
        2 -> if ((year % 4 == 0 && year % 100 != 0) || year % 400 == 0) 29 else 28
        4, 6, 9, 11 -> 30
        else -> 31
    }
    if (day !in 1..maxDay) return "Choose a valid reminder day for that month."
    return null
}

/** Generate a valid `[a-zA-Z0-9_-]{1,128}` board id that does not collide with [existingIds]. */
internal fun slugifyBoardId(name: String, existingIds: Set<String>): String {
    val normalized = Normalizer.normalize(name.trim(), Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "")
        .lowercase(Locale.ROOT)
    val base = normalized
        .replace(Regex("[^a-z0-9]+"), "-")
        .trim('-')
        .take(48)
        .ifEmpty { "board" }
    if (base !in existingIds) return base
    var index = 2
    while ("$base-$index" in existingIds) {
        index++
    }
    return "$base-$index"
}

/** One validated board mutation sent by a paired phone for a single project. */
internal sealed interface BoardAction {
    data class CreateBoard(
        val boardId: String,
        val name: String,
        val colorIndex: Int,
    ) : BoardAction

    data class RenameBoard(
        val boardId: String,
        val name: String,
        val colorIndex: Int,
    ) : BoardAction

    data class DeleteBoard(
        val boardId: String,
    ) : BoardAction

    data class AddCard(
        val boardId: String,
        val revision: Long,
        val title: String,
        val details: String = "",
        val column: BoardColumn = BoardColumn.ToDo,
        val reminder: String? = null,
    ) : BoardAction

    data class EditCard(
        val boardId: String,
        val revision: Long,
        val cardId: Long,
        val title: String,
        val details: String = "",
        val reminder: String? = null,
    ) : BoardAction

    data class MoveCard(
        val boardId: String,
        val revision: Long,
        val cardId: Long,
        val column: BoardColumn,
    ) : BoardAction

    data class MoveCardToBoard(
        val fromBoard: String,
        val revision: Long,
        val cardId: Long,
        val toBoard: String,
        val column: BoardColumn,
    ) : BoardAction

    data class ArchiveCard(
        val boardId: String,
        val revision: Long,
        val cardId: Long,
        val archived: Boolean,
    ) : BoardAction

    fun validate(): String? = when (this) {
        is CreateBoard -> validateBoardIdAndMeta(boardId, name, colorIndex)
        is RenameBoard -> validateBoardIdAndMeta(boardId, name, colorIndex)
        is DeleteBoard -> if (!validProjectId(boardId)) "Choose a valid board." else null
        is AddCard -> when {
            !validProjectId(boardId) -> "Choose a valid board."
            revision < 0 -> "Refresh the board before saving."
            else -> validateCardWords(title, details) ?: validateBoardReminder(reminder)
        }
        is EditCard -> when {
            !validProjectId(boardId) || cardId <= 0 -> "Open the card again."
            revision < 0 -> "Refresh the board before saving."
            else -> validateCardWords(title, details) ?: validateBoardReminder(reminder)
        }
        is MoveCard -> when {
            !validProjectId(boardId) || cardId <= 0 -> "Open the card again."
            revision < 0 -> "Refresh the board before moving."
            else -> null
        }
        is MoveCardToBoard -> when {
            !validProjectId(fromBoard) || !validProjectId(toBoard) || cardId <= 0 -> "Choose a valid target board."
            revision < 0 -> "Refresh the board before moving."
            else -> null
        }
        is ArchiveCard -> when {
            !validProjectId(boardId) || cardId <= 0 -> "Open the card again."
            revision < 0 -> "Refresh the board before updating."
            else -> null
        }
    }

    /** Alphabetical key order matching the desktop's `serde_json` fixtures. */
    fun toJson(): JsonObject = buildJsonObject {
        when (val action = this@BoardAction) {
            is AddCard -> {
                put("board_id", action.boardId)
                put("column", action.column.wire)
                if (action.details.isNotEmpty()) put("details", action.details)
                put("op", "add_card")
                action.reminder?.trim()?.takeIf { it.isNotEmpty() }?.let { put("reminder", it) }
                put("revision", action.revision)
                put("title", action.title.trim())
            }
            is ArchiveCard -> {
                put("archived", action.archived)
                put("board_id", action.boardId)
                put("card_id", action.cardId)
                put("op", "archive_card")
                put("revision", action.revision)
            }
            is CreateBoard -> {
                put("board_id", action.boardId)
                put("color_index", action.colorIndex)
                put("name", action.name.trim())
                put("op", "create_board")
            }
            is DeleteBoard -> {
                put("board_id", action.boardId)
                put("op", "delete_board")
            }
            is EditCard -> {
                put("board_id", action.boardId)
                put("card_id", action.cardId)
                if (action.details.isNotEmpty()) put("details", action.details)
                put("op", "edit_card")
                action.reminder?.trim()?.takeIf { it.isNotEmpty() }?.let { put("reminder", it) }
                put("revision", action.revision)
                put("title", action.title.trim())
            }
            is MoveCard -> {
                put("board_id", action.boardId)
                put("card_id", action.cardId)
                put("column", action.column.wire)
                put("op", "move_card")
                put("revision", action.revision)
            }
            is MoveCardToBoard -> {
                put("card_id", action.cardId)
                put("column", action.column.wire)
                put("from_board", action.fromBoard)
                put("op", "move_card_to_board")
                put("revision", action.revision)
                put("to_board", action.toBoard)
            }
            is RenameBoard -> {
                put("board_id", action.boardId)
                put("color_index", action.colorIndex)
                put("name", action.name.trim())
                put("op", "rename_board")
            }
        }
    }
}

private fun validateBoardIdAndMeta(boardId: String, name: String, colorIndex: Int): String? = when {
    !validProjectId(boardId) -> "Choose a valid board name."
    colorIndex !in 0 until BOARD_COLOR_COUNT -> "Choose one of the available board colours."
    else -> validateBoardName(name)
}

internal fun projectBoardsQuery(project: String): JsonObject = buildJsonObject {
    put("kind", "project_boards")
    put("project", project)
}

internal fun projectBoardMutateQuery(project: String, action: BoardAction): JsonObject = buildJsonObject {
    put("action", action.toJson())
    put("kind", "project_board_mutate")
    put("project", project)
}

/**
 * Parse optional `boards` summary list in `meetings` / `meeting` responses.
 * Returns empty list when absent or null (older desktops); returns null when present and malformed.
 */
internal fun parseOptionalBoardSummaries(root: JsonObject): List<BoardSummary>? {
    val raw = root["boards"] ?: return emptyList()
    if (raw is JsonNull) return emptyList()
    val array = raw as? JsonArray ?: return null
    if (array.size > MAX_BOARDS) return null
    val parsed = array.map { item ->
        val row = item as? JsonObject ?: return null
        val id = row.textField("id")?.takeIf(::validProjectId) ?: return null
        val name = row.textField("name")?.takeIf(String::isNotBlank) ?: return null
        val colorIndex = row.numberField("color_index")?.takeIf { it in 0L until BOARD_COLOR_COUNT }?.toInt()
            ?: return null
        BoardSummary(id = id, name = name, colorIndex = colorIndex)
    }
    if (parsed.distinctBy { it.id }.size != parsed.size) return null
    return parsed
}

/** Strict decoder for `project_boards` and `project_board_mutate` responses. */
internal fun parseProjectBoards(value: JsonElement, expectedProject: String): ProjectBoardsSnapshot? {
    val root = value as? JsonObject ?: return null
    if (root.textField("project") != expectedProject) return null
    val name = root.textField("name")?.takeIf(String::isNotBlank) ?: return null
    val maxBoards = root.numberField("max_boards")?.takeIf { it in 1L..100L }?.toInt() ?: return null
    val colorCount = root.numberField("color_count")?.takeIf { it in 1L..32L }?.toInt() ?: return null
    val boardRows = root["boards"] as? JsonArray ?: return null
    if (boardRows.isEmpty() || boardRows.size > maxBoards) return null

    val boards = mutableListOf<ProjectBoard>()
    val seenBoards = mutableSetOf<String>()
    val seenCards = mutableSetOf<Long>()

    for (boardElement in boardRows) {
        val boardObj = boardElement as? JsonObject ?: return null
        val id = boardObj.textField("id")?.takeIf(::validProjectId) ?: return null
        if (!seenBoards.add(id)) return null
        val boardName = boardObj.textField("name")?.takeIf(String::isNotBlank) ?: return null
        val colorIndex = boardObj.numberField("color_index")?.takeIf { it in 0L until colorCount }?.toInt()
            ?: return null
        val revision = boardObj.numberField("revision")?.takeIf { it >= 0L } ?: return null
        val cardRows = boardObj["cards"] as? JsonArray ?: return null
        if (cardRows.size > MAX_BOARD_CARDS) return null

        val cards = mutableListOf<BoardCard>()
        for (cardElement in cardRows) {
            val cardObj = cardElement as? JsonObject ?: return null
            val cardId = cardObj.numberField("id")?.takeIf { it > 0L } ?: return null
            if (!seenCards.add(cardId)) return null
            val title = cardObj.textField("title")?.takeIf(String::isNotBlank) ?: return null
            val details = when (cardObj["details"]) {
                null, JsonNull -> ""
                else -> cardObj.textField("details") ?: return null
            }
            val column = BoardColumn.fromWire(cardObj.textField("column")) ?: return null
            val archived = cardObj.flag("archived") ?: return null
            val reminder = when (cardObj["reminder"]) {
                null, JsonNull -> null
                else -> cardObj.textField("reminder")?.takeIf { it.isNotBlank() && validateBoardReminder(it) == null }
                    ?: return null
            }
            cards += BoardCard(
                id = cardId,
                title = title,
                details = details,
                column = column,
                archived = archived,
                reminder = reminder,
            )
        }
        boards += ProjectBoard(
            id = id,
            name = boardName,
            colorIndex = colorIndex,
            revision = revision,
            cards = cards,
        )
    }

    return ProjectBoardsSnapshot(
        project = expectedProject,
        name = name,
        maxBoards = maxBoards,
        colorCount = colorCount,
        boards = boards,
    )
}
