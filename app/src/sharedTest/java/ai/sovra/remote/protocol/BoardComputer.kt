package ai.sovra.remote.protocol

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/**
 * Projects with boards of tasks. The computer's own checks, in its own order and with its own
 * answers, kept apart from what the phone checks itself: `persist_board` in
 * `SovraHarness/crates/sovra-runtime/src/projects/meetings.rs` and `projects/board.rs` in its core.
 */
class BoardComputer(private val maxBoards: Int = 20) {
    class Task(val id: Long, val title: String, val details: String = "", val column: String = "to_do", val archived: Boolean = false, val reminder: String? = null)
    class Board(val id: String, val name: String, val color: Int = 0, val revision: Long = 1, val tasks: List<Task> = emptyList())

    val projects = linkedMapOf<String, List<Board>>()
    /** Every change that was asked for, done or not, with its project. */
    val changes = mutableListOf<Pair<String, JsonObject>>()

    val words get() = changes.map { it.second.textField("op") }

    fun put(project: String, vararg boards: Board) {
        projects[project] = boards.toList()
    }

    fun board(project: String, id: String) = checkNotNull(projects[project]).first { it.id == id }

    /** Somebody changes a task on the computer itself. */
    fun edit(project: String, id: Long, change: (Task) -> Task?) {
        projects[project] = checkNotNull(projects[project]).map { board ->
            if (board.tasks.none { it.id == id }) board else board.with(board.tasks.mapNotNull { if (it.id == id) change(it) else it })
        }
    }

    fun answer(query: JsonObject): JsonObject? {
        val project = query.textField("project") ?: return null
        if (project !in projects) return null
        when (query.textField("kind")) {
            "project_boards" -> Unit
            "project_board_mutate" -> {
                val action = checkNotNull(query["action"]).jsonObject
                changes += project to action
                projects[project] = checkNotNull(projects[project]).after(action)
            }
            else -> return null
        }
        return buildJsonObject {
            put("project", project)
            put("name", project.replaceFirstChar(Char::uppercase))
            put("max_boards", maxBoards)
            put("color_count", BOARD_COLOR_COUNT)
            put("boards", buildJsonArray { checkNotNull(projects[project]).forEach { add(it.toJson()) } })
        }
    }

    private fun refuse(words: String): Nothing = throw FakeDesktop.Refusal("storage_unavailable", words)
    private fun noTask(): Nothing = refuse("That task is no longer here. Check the board and try again.")

    private fun Board.with(tasks: List<Task>) = Board(id, name, color, revision + 1, tasks)

    private fun List<Board>.after(action: JsonObject): List<Board> {
        fun words(key: String) = checkNotNull(action.textField(key)) { "$key is missing in $action" }
        fun named(id: String, name: String) {
            if (any { it.id != id && it.name.equals(name, ignoreCase = true) }) refuse("A board named “$name” already exists.")
        }
        fun known(id: String) = firstOrNull { it.id == id } ?: refuse("That board is no longer here.")
        fun latest(id: String) = known(id).also {
            if (it.revision != action.numberField("revision")) throw FakeDesktop.Refusal("stale_observation", "The board changed.")
        }
        fun Board.changed(archived: Boolean = false, change: (Task) -> Task): List<Board> {
            val id = checkNotNull(action.numberField("card_id"))
            if (tasks.none { it.id == id && it.archived == archived }) noTask()
            val next = with(tasks.map { if (it.id == id) change(it) else it })
            return this@after.map { if (it.id == next.id) next else it }
        }
        return when (val op = words("op")) {
            "create_board" -> {
                if (size >= maxBoards) refuse("A project holds up to $maxBoards boards.")
                if (any { it.id == words("board_id") }) refuse("A board with that ID already exists.")
                named(words("board_id"), words("name"))
                this + Board(words("board_id"), words("name"), checkNotNull(action.numberField("color_index")).toInt(), 0)
            }
            "rename_board" -> {
                val board = known(words("board_id"))
                named(board.id, words("name"))
                val same = board.name == words("name") && board.color.toLong() == action.numberField("color_index")
                if (same) this else map { if (it === board) Board(it.id, words("name"), checkNotNull(action.numberField("color_index")).toInt(), it.revision + 1, it.tasks) else it }
            }
            "delete_board" -> {
                if (size == 1) refuse("A project keeps at least one board.")
                this - known(words("board_id"))
            }
            "add_card" -> {
                val board = latest(words("board_id"))
                // As the computer once did: the number of a deleted task can come back.
                val id = (flatMap { it.tasks }.maxOfOrNull { it.id } ?: 0) + 1
                val next = board.with(board.tasks + Task(id, words("title"), action.textField("details").orEmpty(), words("column"), reminder = action.textField("reminder")))
                map { if (it === board) next else it }
            }
            "edit_card" -> {
                // The one change that looks for its task before the revision, and before the board.
                val on = firstOrNull { it.id == words("board_id") }
                if (on?.tasks.orEmpty().none { it.id == action.numberField("card_id") && !it.archived }) noTask()
                latest(words("board_id")).changed {
                    Task(it.id, words("title"), action.textField("details").orEmpty(), it.column, it.archived, action.textField("reminder"))
                }
            }
            "move_card" -> latest(words("board_id")).changed { Task(it.id, it.title, it.details, words("column"), it.archived, it.reminder) }
            "archive_card" -> (action.flag("archived") == true).let { put ->
                latest(words("board_id")).changed(archived = !put) { Task(it.id, it.title, it.details, it.column, put, it.reminder) }
            }
            "move_card_to_board" -> {
                val to = known(words("to_board"))
                val from = latest(words("from_board"))
                val task = from.tasks.firstOrNull { it.id == action.numberField("card_id") && !it.archived } ?: noTask()
                map {
                    when {
                        it === from -> from.with(from.tasks - task)
                        it === to -> to.with(to.tasks + Task(task.id, task.title, task.details, words("column"), reminder = task.reminder))
                        else -> it
                    }
                }
            }
            else -> error("unknown change: $op")
        }
    }

    private fun Board.toJson() = buildJsonObject {
        put("id", id)
        put("name", name)
        put("color_index", color)
        put("revision", revision)
        put("cards", buildJsonArray {
            tasks.forEach { task ->
                add(buildJsonObject {
                    put("id", task.id)
                    put("title", task.title)
                    put("details", task.details)
                    put("column", task.column)
                    put("archived", task.archived)
                    task.reminder?.let { put("reminder", it) }
                })
            }
        })
    }
}
