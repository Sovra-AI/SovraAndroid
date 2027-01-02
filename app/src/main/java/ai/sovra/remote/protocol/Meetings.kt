/** Meetings belong to the selected project on the paired computer. */
package ai.sovra.remote.protocol

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

internal data class MeetingProject(val id: String, val name: String, val count: Int)
internal data class MeetingSummary(
    val id: String, val title: String, val revision: Long, val created: Long, val updated: Long, val actionCount: Int,
)
internal data class MeetingList(
    val project: String,
    val name: String,
    val meetings: List<MeetingSummary>,
    val boards: List<BoardSummary> = emptyList(),
)
internal data class MeetingCard(
    val original: String,
    val id: Long,
    val title: String,
    val status: String,
    val archived: Boolean,
    val reminder: String? = null,
    val boardId: String? = null,
    val boardName: String? = null,
)
internal data class Meeting(
    val summary: MeetingSummary,
    val notes: String,
    val cards: List<MeetingCard>,
    val added: Int,
    val boards: List<BoardSummary> = emptyList(),
)

internal data class MeetingDraft(
    val project: String, val id: String, val revision: Long,
    val title: String, val notes: String, val addActions: Boolean = true,
    val boardId: String? = null,
) {
    /** The tasks in it go to the board that was chosen. One that is gone is not asked for: the first takes its place. */
    fun onOneOf(boards: List<BoardSummary>): MeetingDraft = when {
        boards.size < 2 -> copy(boardId = null)
        boards.any { it.id == boardId } -> this
        else -> copy(boardId = boards.first().id)
    }

    /** It says which meeting it is, in a way the computer can look up. */
    val named get() = meetingId.matches(project) && meetingId.matches(id) && revision >= 0

    fun problem(): String? = when {
        !named -> "Open the meeting again."
        boardId != null && !meetingId.matches(boardId) -> "Choose the board for the tasks again."
        title.isBlank() -> "Give your meeting a title."
        title.trim().codePointCount(0, title.trim().length) > 120 -> "Use up to 120 characters for the title."
        title.any { it.isISOControl() } -> "Keep the title on one line."
        '\u0000' in notes || utf8Length(notes) > 32_000 -> "These notes are too long or contain unsupported text. Divide them into shorter meetings."
        else -> null
    }

    fun query() = buildJsonObject {
        if (boardId != null) {
            put("add_actions", addActions)
            put("board_id", boardId)
            put("id", id)
            put("kind", "save_meeting")
            put("notes", notes)
            put("project", project)
            put("revision", revision)
            put("title", title.trim())
        } else {
            put("kind", "save_meeting")
            put("project", project)
            put("id", id)
            put("revision", revision)
            put("title", title.trim())
            put("notes", notes)
            put("add_actions", addActions)
        }
    }
}

private val meetingId = Regex("[a-zA-Z0-9_-]{1,128}")
private val prefixes = listOf("[ ] ", "action:", "action item:", "todo:", "to do:", "task:", "follow up:", "follow-up:")
private val spaces = Regex("\\s+")

/** A line of notes that becomes a task with a reminder. */
internal const val ACTION_EXAMPLE = "Action: Call Malik tomorrow at 9am"

/** Mirror the desktop preview. Only a successful save on the computer establishes a link. */
internal fun meetingActions(notes: String, cards: List<MeetingCard>): List<String> {
    val titles = cards.mapTo(mutableSetOf()) { it.original.lowercase() }
    return notes.lineSequence().mapNotNull { raw ->
        val line = raw.trim().let { if (it.startsWith("- ") || it.startsWith("* ") || it.startsWith("• ")) it.drop(2).trimStart() else it }
        if (line.startsWith("[x]", ignoreCase = true)) return@mapNotNull null
        val prefix = prefixes.firstOrNull { line.startsWith(it, ignoreCase = true) }
        val task = if (prefix != null) line.drop(prefix.length).trim() else {
            val at = line.indexOf(" will ", ignoreCase = true)
            if (at < 1 || line.endsWith('?') || line.take(at).split(spaces).size > 3) return@mapNotNull null
            val verb = line.drop(at + 6).trim().split(spaces, limit = 2).first().lowercase()
            if (verb.isEmpty() || verb == "not" || verb == "never") return@mapNotNull null
            line
        }
        task.takeIf { it.isNotBlank() && titles.add(it.lowercase()) }
    }.toList()
}

internal fun meetingsQuery(project: String, id: String? = null) = buildJsonObject {
    put("kind", if (id == null) "meetings" else "meeting")
    put("project", project)
    if (id != null) put("id", id)
}

private fun JsonObject.count(key: String, max: Long = 200) = numberField(key)?.takeIf { it in 0L..max }?.toInt()
private fun JsonObject.identifier() = textField("id")?.takeIf(meetingId::matches)
private fun JsonObject.title(key: String = "title") = textField(key)?.takeIf(String::isNotBlank)

private inline fun <T> JsonObject.rows(key: String, max: Int, read: (JsonObject) -> T?): List<T>? {
    val rows = get(key) as? JsonArray ?: return null
    if (rows.size > max) return null
    return rows.map { read(it as? JsonObject ?: return null) ?: return null }
}

internal fun meetingProjects(value: JsonElement): List<MeetingProject>? =
    (value as? JsonObject)?.rows("projects", 500) { row ->
        MeetingProject(row.identifier() ?: return@rows null, row.title("name") ?: return@rows null, row.count("meeting_count") ?: return@rows null)
    }?.takeIf { list -> list.distinctBy { it.id }.size == list.size }

private fun summary(row: JsonObject): MeetingSummary? {
    return MeetingSummary(
        row.identifier() ?: return null, row.title() ?: return null,
        row.numberField("revision")?.takeIf { it > 0 } ?: return null,
        row.numberField("created_at_ms") ?: return null, row.numberField("updated_at_ms") ?: return null,
        row.count("action_count") ?: return null,
    )
}

internal fun meetingList(value: JsonElement, project: String): MeetingList? {
    val root = value as? JsonObject ?: return null
    if (root.textField("project") != project) return null
    val boards = parseOptionalBoardSummaries(root) ?: return null
    val meetings = root.rows("meetings", 200, ::summary) ?: return null
    if (meetings.distinctBy { it.id }.size != meetings.size) return null
    return MeetingList(project, root.title("name") ?: return null, meetings, boards)
}

private val COLUMNS = mapOf("to_do" to "To do", "in_progress" to "In progress", "done" to "Done")

internal fun meetingDetail(value: JsonElement, project: String, id: String): Meeting? {
    val root = value as? JsonObject ?: return null
    if (root.textField("project") != project) return null
    val boards = parseOptionalBoardSummaries(root) ?: return null
    val row = root["meeting"] as? JsonObject ?: return null
    val details = summary(row)?.takeIf { it.id == id } ?: return null
    val notes = row.textField("notes")?.takeIf { utf8Length(it) <= 32_000 } ?: return null
    val cards = row.rows("actions", 200) { action ->
        val status = COLUMNS[action.textField("column")] ?: return null
        val boardId = when (action["board_id"]) {
            null, JsonNull -> null
            else -> action.textField("board_id")?.takeIf(meetingId::matches) ?: return null
        }
        val boardName = when (action["board_name"]) {
            null, JsonNull -> null
            else -> action.textField("board_name")?.takeIf(String::isNotBlank) ?: return null
        }
        MeetingCard(
            action.title() ?: return null,
            action.numberField("card_id")?.takeIf { it > 0 } ?: return null,
            action.title("card_title") ?: return null,
            status,
            action.flag("archived") ?: return null,
            action.textField("reminder"),
            boardId = boardId,
            boardName = boardName,
        )
    } ?: return null
    val added = root.count("added") ?: return null
    if (cards.size != details.actionCount || added > cards.size || cards.distinctBy { it.id }.size != cards.size) return null
    return Meeting(details, notes, cards, added, boards)
}

/** What [meetingDetail] reads, for a meeting this phone keeps beside a draft of it. It is never sent. */
internal fun Meeting.toJson(project: String): JsonObject = buildJsonObject {
    put("project", project)
    put("meeting", buildJsonObject {
        put("id", summary.id)
        put("title", summary.title)
        put("revision", summary.revision)
        put("created_at_ms", summary.created)
        put("updated_at_ms", summary.updated)
        put("action_count", summary.actionCount)
        put("notes", notes)
        put("actions", JsonArray(cards.map { card ->
            buildJsonObject {
                put("title", card.original)
                put("card_id", card.id)
                put("card_title", card.title)
                put("column", COLUMNS.entries.first { it.value == card.status }.key)
                put("archived", card.archived)
                card.reminder?.let { put("reminder", it) }
                card.boardId?.let { put("board_id", it) }
                card.boardName?.let { put("board_name", it) }
            }
        }))
    })
    put("boards", JsonArray(boards.map { board ->
        buildJsonObject {
            put("id", board.id)
            put("name", board.name)
            put("color_index", board.colorIndex)
        }
    }))
    put("added", added)
}

/** Only suggest names that can be addressed unambiguously. Never send while typing. */
internal fun projectSuggestions(draft: String, projects: List<MeetingProject>): List<String> {
    if (!draft.startsWith("@") || ':' in draft || '\n' in draft) return emptyList()
    val prefix = draft.removePrefix("@").removePrefix("project ")
    return projects.groupBy { it.name.lowercase() }.values
        .mapNotNull { it.singleOrNull()?.name }
        .filter { ':' !in it && it.none(Char::isISOControl) && it.startsWith(prefix, ignoreCase = true) }
        .take(8)
}
