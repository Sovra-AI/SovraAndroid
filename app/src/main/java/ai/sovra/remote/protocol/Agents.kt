/*
 * The computer's coding agents, mirrored from the desktop's
 * `crates/sovra-core/src/remote_control/agents.rs`: what each one is doing (the `agents`
 * read) and what a phone may ask of one (the `agent` operation). There is no "always
 * allow" here and no way to give an agent more freedom: those stay at the computer.
 */
package ai.sovra.remote.protocol

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** How many agents or notifications one read asks for. */
const val BOARD_PAGE = 50
private const val MAX_ID_BYTES = 256
private const val MAX_WORDS_BYTES = 64 * 1024
private const val MAX_ANSWERS = 16

/** One request to one agent. Ids come from the last `agents` read and are never made up. */
sealed interface AgentRequest {
    /** Show this agent on the computer. */
    data class Open(val agent: String) : AgentRequest
    /** Its news has been read. */
    data class Seen(val agent: String) : AgentRequest
    data class Answer(val agent: String, val call: String, val allow: Boolean) : AgentRequest
    /** One list of answers per question, or none at all to skip. */
    data class Reply(val agent: String, val call: String, val answers: List<List<String>>) : AgentRequest
    data class Send(val agent: String, val text: String) : AgentRequest
    data class Stop(val agent: String) : AgentRequest
    /** Switch this agent only. The computer rechecks the helper before accepting it. */
    data class SetHelper(val agent: String, val helper: String) : AgentRequest
    /**
     * @property project any folder of the computer, as it named it.
     * @property newFolder make this one inside it and work there; then there is nothing to copy.
     */
    data class Start(val project: String, val text: String, val helper: String?, val ownCopy: Boolean, val newFolder: String? = null) : AgentRequest

    /** Open a folder as a project, with no task yet. */
    data class OpenProject(val folder: String, val newFolder: String? = null) : AgentRequest

    /** Send the message waiting for this agent now, as Send now does on the computer. [message] is its `next` id. */
    data class SendWaiting(val agent: String, val message: Long) : AgentRequest

    /** Bring an agent's work from its own copy into the project. Only after local confirmation. */
    data class BringIn(val agent: String) : AgentRequest

    /** Ask the agent to fit its work to the project, or update its copy from it. */
    data class FitToProject(val agent: String) : AgentRequest

    /** Save the project's unsaved changes in exactly [files], the list the computer showed, after the person confirmed. */
    data class SaveProjectChanges(val agent: String, val files: List<String>) : AgentRequest

    data class Git(val operation: GitOperation) : AgentRequest

    fun toJson(): JsonObject = buildJsonObject {
        when (val request = this@AgentRequest) {
            is Git -> request.operation.writeTo(this)
            is Open -> { put("act", "open"); put("agent", request.agent) }
            is Seen -> { put("act", "seen"); put("agent", request.agent) }
            is Answer -> { put("act", "answer"); put("agent", request.agent); put("call", request.call); put("allow", request.allow) }
            is Reply -> {
                put("act", "reply"); put("agent", request.agent); put("call", request.call)
                put("answers", JsonArray(request.answers.map { JsonArray(it.map(::JsonPrimitive)) }))
            }
            is Send -> { put("act", "send"); put("agent", request.agent); put("text", request.text) }
            is Stop -> { put("act", "stop"); put("agent", request.agent) }
            is SetHelper -> { put("act", "set_helper"); put("agent", request.agent); put("helper", request.helper) }
            is Start -> {
                put("act", "start"); put("project", request.project)
                request.newFolder?.let { put("new_folder", it) }
                put("text", request.text)
                request.helper?.let { put("helper", it) }
                put("own_copy", request.ownCopy)
            }
            is OpenProject -> {
                put("act", "open_project"); put("folder", request.folder)
                request.newFolder?.let { put("new_folder", it) }
            }
            is SendWaiting -> { put("act", "send_waiting"); put("agent", request.agent); put("message", request.message) }
            is BringIn -> { put("act", "bring_in"); put("agent", request.agent) }
            is FitToProject -> { put("act", "fit_to_project"); put("agent", request.agent) }
            is SaveProjectChanges -> {
                put("act", "save_project_changes"); put("agent", request.agent)
                put("files", JsonArray(request.files.map(::JsonPrimitive)))
            }
        }
    }
}

/**
 * What the computer said when it did what was asked.
 *
 * @property note its own words about what happened, such as "Added to its current goal: …";
 * null from a computer that says nothing more than yes.
 */
data class AgentReply(val note: String? = null) {
    companion object {
        fun from(value: JsonElement): AgentReply =
            AgentReply((value as? JsonObject)?.textField("note")?.trim()?.takeIf { it.isNotEmpty() })
    }
}

/** Same rules as `AgentOperation::validate` on the desktop. Null when the request is fine. */
fun validateAgentRequest(request: AgentRequest): String? {
    fun id(value: String) = value.isNotEmpty() && utf8Length(value) <= MAX_ID_BYTES && value.none { it.isISOControl() }
    fun words(value: String) = when {
        value.isBlank() -> "Write something first."
        utf8Length(value) > MAX_WORDS_BYTES -> "That message is too long to send in one go."
        else -> null
    }
    val gone = "Pick the session again from the list."
    return when (request) {
        is AgentRequest.Git -> request.operation.problem()
        is AgentRequest.Open -> if (id(request.agent)) null else gone
        is AgentRequest.Seen -> if (id(request.agent)) null else gone
        is AgentRequest.Stop -> if (id(request.agent)) null else gone
        is AgentRequest.Answer -> if (id(request.agent) && id(request.call)) null else gone
        is AgentRequest.Reply -> when {
            !id(request.agent) || !id(request.call) -> gone
            request.answers.size > MAX_ANSWERS || request.answers.sumOf { row -> row.sumOf(::utf8Length) } > MAX_WORDS_BYTES ->
                "That answer is too long to send in one go."
            else -> null
        }
        is AgentRequest.Send -> if (id(request.agent)) words(request.text) else gone
        is AgentRequest.SetHelper -> if (id(request.agent) && id(request.helper)) null else gone
        is AgentRequest.Start -> when {
            !isFolderPath(request.project) -> "Choose a project."
            request.newFolder != null && request.ownCopy -> "A new project has nothing to copy yet."
            else -> request.newFolder?.let(::folderNameProblem) ?: words(request.text)
        }
        is AgentRequest.OpenProject -> if (isFolderPath(request.folder)) request.newFolder?.let(::folderNameProblem) else "Choose a folder."
        is AgentRequest.SendWaiting -> if (id(request.agent) && request.message >= 0) null else gone
        is AgentRequest.BringIn -> if (id(request.agent)) null else gone
        is AgentRequest.FitToProject -> if (id(request.agent)) null else gone
        is AgentRequest.SaveProjectChanges -> when {
            !id(request.agent) -> gone
            request.files.isEmpty() || request.files.size > MAX_SAVE_FILES || !request.files.all(::safeToSave) ->
                "These changes can only be saved on your computer."
            else -> null
        }
    }
}

/** The most files one save may name, as on the desktop. */
const val MAX_SAVE_FILES = 200

/** The desktop's own test for a file to save: a path inside the project, with nothing odd in it. */
fun safeToSave(path: String): Boolean =
    path.isNotEmpty() && !path.startsWith("/") && !path.startsWith("-") && path.none { it.isISOControl() } &&
        path.split('/', '\\').none { it == ".." }

/** `needs_you`, `stuck`, `finished`, `working`, `quiet`. Anything newer reads as quiet. */
enum class AgentState(val wire: String) {
    NeedsYou("needs_you"), Stuck("stuck"), Finished("finished"), Working("working"), Quiet("quiet")
}

data class AskOption(val label: String, val description: String)
data class AskQuestion(val header: String, val question: String, val multiple: Boolean, val options: List<AskOption>)

/** What an agent waits for. */
sealed interface AgentAsk {
    val call: String

    data class Step(override val call: String, val summary: String, val why: String?) : AgentAsk {
        /** The computer shortens long steps and ends them with "…". */
        val shortened: Boolean get() = summary.trimEnd().endsWith("…")
    }
    data class Question(override val call: String, val questions: List<AskQuestion>) : AgentAsk
}

data class AgentCard(
    val id: String,
    /** The agent's own number on the computer, which it keeps; null from a computer that sends none. */
    val number: Long? = null,
    /** The model it works on, when the computer says; two agents of one helper can differ here. */
    val model: String? = null,
    val title: String,
    val project: String,
    val branch: String?,
    val helper: String,
    val ownCopy: Boolean,
    val state: AgentState,
    /** The computer's own words for the state; always shown instead of ours. */
    val label: String,
    /** When it entered this state; for an agent that never worked since the computer's Sovra started, only when that started. */
    val sinceMs: Long,
    /**
     * When it last did something, which the computer keeps across restarts; null when it has no
     * saved time. An older computer does not say: there it is [sinceMs], as it was before.
     */
    val lastActiveMs: Long? = null,
    val doing: String,
    val steps: Long,
    /** Done and total. */
    val plan: Pair<Long, Long>?,
    val filesChanged: Long,
    /** Files another agent in the same project also changes. */
    val sharedFiles: Long,
    val lastWords: String,
    val asks: List<AgentAsk>,
    /** The overall goal it shares with other agents; null for one on its own and from an older computer. */
    val feature: AgentFeature? = null,
    /** What it is changing in the request that is running; null when nothing, or from an older computer. */
    val changingNow: ChangingNow? = null,
    /** Messages for it that go out by themselves: at its next step, or when its turn ends. 0 from an older computer. */
    val waiting: Long = 0,
    /** Messages held for the person to pass on: from other agents, or kept from a turn that was stopped. */
    val held: Long = 0,
    /** The message Send now sends; null when nothing waits, and from an older computer. */
    val next: NextMessage? = null,
    /**
     * Its own copy may hold work the project does not have. Null when the computer does not
     * say (an older one, or an agent working in the project itself): then nothing is offered.
     */
    val toBringIn: Boolean? = null,
    /** The project has work its copy was made before. */
    val behind: Boolean = false,
    /** Why its work was not brought in the last time; null when nothing stands in the way. */
    val blocked: Blocked? = null,
    /** How the last bring-in, save or update went, in the window's words. */
    val copyNote: CopyNote? = null,
    /** How much it thinks, in the computer's words ("Think hard"); null when it does not say. */
    val thinking: String? = null,
    /** The original project, also for a separate copy. Older computers send only its name. */
    val projectFolder: String? = null,
    /** The agent's separate working folder, when the computer reports one. */
    val worktree: String? = null,
) {
    /**
     * The one thing to say about it: what it is doing, or once it stops, what it said last.
     * An agent that could not finish says why first: its last words are from before it failed.
     */
    val news: String get() = if (newsIsLastWords) lastWords else doing

    /** [news] is what the agent wrote, which is Markdown; [doing] is plain words. */
    val newsIsLastWords: Boolean get() = when {
        state == AgentState.Working || lastWords.isBlank() -> false
        state == AgentState.Stuck && doing.isNotBlank() -> false
        else -> true
    }
}

/**
 * The message `send_waiting` sends.
 *
 * @property held it was held for the person to pass on.
 * @property text its full words, as Markdown; a very long one ends by saying how much is not shown.
 */
data class NextMessage(val id: Long, val held: Boolean, val text: String)

/**
 * Why an agent's work was not brought in.
 *
 * @property kind `clash` (the project changed the same lines) or `unsaved` (the project folder
 * has unsaved changes in files this work changes too); anything newer is kept as sent.
 * @property words the sentence the window shows, shown as it is.
 * @property files full paths, at most [MAX_SAVE_FILES].
 * @property agents for a clash, the agents whose work caused it; already named in [words].
 * @property question for `unsaved` only: what to ask before saving. Null when a file cannot be
 * shown exactly as it would be saved; then the changes are saved at the computer.
 */
data class Blocked(val kind: String, val words: String, val files: List<String>, val agents: List<String>, val question: String?) {
    val clash: Boolean get() = kind == "clash"
    val unsaved: Boolean get() = kind == "unsaved"
}

/** How the last try went; [ok] is false when it did not work, such as a bring-in that was undone. */
data class CopyNote(val text: String, val ok: Boolean)

/**
 * An overall goal several agents work towards together.
 *
 * @property id agents with the same id belong together.
 * @property goal the goal in the person's words.
 */
data class AgentFeature(val id: String, val goal: String)

/**
 * The files an agent is changing right now. The computer (0.49.0) sends only how many; a
 * list of paths is read too, so the names show once a computer sends them.
 *
 * @property count never below one.
 * @property paths full paths, at most [count]; empty when the computer sent only a number.
 */
data class ChangingNow(val count: Long, val paths: List<String> = emptyList())

/**
 * @property canCopy whether an agent can be given its own copy of this project now. False
 * when the folder has no starting point saved yet; null when the computer does not say (an
 * older one never does), which is treated as before: the copy is offered.
 */
data class AgentProject(val folder: String, val name: String, val busy: Boolean, val canCopy: Boolean? = null)

/** `id` is null for Sovra's own helper. */
data class AgentHelper(val id: String?, val name: String) {
    /**
     * What a choice of this helper is kept by: its id, never its name, which two helpers
     * can share. Empty for Sovra's own helper, which has no id; no id is empty.
     */
    val key: String get() = id.orEmpty()
}

/**
 * A helper the computer has but an agent cannot be started with yet. Shown, never offered.
 *
 * @property state `needs_sign_in` or `not_installed`; anything newer is kept as sent.
 * @property label the computer's own words for the state.
 */
data class HelperToSetUp(val id: String, val name: String, val state: String, val label: String)

data class AgentBoard(
    val agents: List<AgentCard>,
    val total: Long,
    val needsYou: Long,
    val working: Long,
    val projects: List<AgentProject>,
    val helpers: List<AgentHelper>,
    /** The computer is still reading its saved agents; ask again shortly. */
    val loading: Boolean,
    /** Helpers that are not ready, from a computer that lists them; an older one sends none. */
    val helpersToSetUp: List<HelperToSetUp> = emptyList(),
    val gitAvailable: Boolean = false,
    val git: GitReport? = null,
)

/** Old boards only named the project. Ambiguous cards stay reachable in All projects. */
fun AgentBoard.folderOf(agent: AgentCard): String? =
    agent.projectFolder ?: projects.singleOrNull { it.name == agent.project }?.folder

fun AgentBoard.agentsIn(folder: String?): List<AgentCard> =
    if (folder == null) agents else agents.filter { folderOf(it) == folder }

fun AgentBoard.projectLabel(project: AgentProject): String =
    if (projects.any { it.name == project.name && it.folder != project.folder }) project.folder else project.name

internal fun JsonObject.flag(key: String) = (get(key) as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull
private fun JsonObject.rows(key: String): List<JsonObject>? = (get(key) as? JsonArray)?.map { it as? JsonObject ?: return null }

/** For a list that is only shown: what is not a row is left out by itself, and the rest is kept. */
private fun JsonObject.readableRows(key: String): List<JsonObject> = (get(key) as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }

private fun parseAsk(row: JsonObject): AgentAsk? {
    val call = row.textField("call") ?: return null
    return when (row.textField("kind")) {
        "step" -> AgentAsk.Step(call, row.textField("summary") ?: return null, row.textField("why"))
        "question" -> AgentAsk.Question(
            call,
            (row.rows("questions") ?: return null).map { question ->
                AskQuestion(
                    header = question.textField("header").orEmpty(),
                    question = question.textField("question") ?: return null,
                    multiple = question.flag("multiple") == true,
                    options = question.rows("options").orEmpty().map { AskOption(it.textField("label") ?: return null, it.textField("description").orEmpty()) },
                )
            },
        )
        else -> null
    }
}

private fun parseCard(row: JsonObject): AgentCard? {
    val state = row.textField("state") ?: return null
    val since = row.numberField("since_ms") ?: return null
    return AgentCard(
        id = row.textField("id")?.takeIf { it.isNotEmpty() } ?: return null,
        number = row.numberField("number")?.takeIf { it > 0 },
        model = row.textField("model")?.takeIf { it.isNotBlank() },
        title = row.textField("title") ?: return null,
        project = row.textField("project").orEmpty(),
        branch = row.textField("branch")?.takeIf(String::isNotBlank),
        projectFolder = row.textField("project_folder")?.takeIf(::isFolderPath),
        worktree = row.textField("worktree")?.takeIf(::isFolderPath),
        helper = row.textField("helper").orEmpty(),
        ownCopy = row.flag("own_copy") == true,
        state = AgentState.entries.firstOrNull { it.wire == state } ?: AgentState.Quiet,
        label = row.textField("label") ?: return null,
        sinceMs = since,
        // An explicit null means no saved time. A missing key is a computer from before the key.
        lastActiveMs = if ("last_active_ms" in row) row.numberField("last_active_ms") else since,
        doing = row.textField("doing").orEmpty(),
        steps = row.numberField("steps") ?: 0,
        plan = (row["plan"] as? JsonObject)?.let { plan ->
            val total = plan.numberField("total") ?: 0
            if (total > 0) (plan.numberField("done") ?: 0) to total else null
        },
        filesChanged = row.numberField("files_changed") ?: 0,
        sharedFiles = row.numberField("shared_files") ?: 0,
        lastWords = row.textField("last_words").orEmpty(),
        // An ask this version does not know is left out: the card still offers Open.
        asks = row.rows("asks").orEmpty().mapNotNull(::parseAsk),
        // Both optional: one this version cannot read is left out, and never costs the card.
        feature = parseFeature(row["feature"]),
        changingNow = parseChangingNow(row["changing_now"]),
        // Optional: an older computer sends none of them, and one that cannot be read is left out.
        waiting = row.numberField("waiting")?.coerceAtLeast(0) ?: 0,
        held = row.numberField("held")?.coerceAtLeast(0) ?: 0,
        next = parseNext(row["next"]),
        // Only an agent in its own copy has these, and only from a computer that sends them.
        toBringIn = row.flag("to_bring_in"),
        behind = row.flag("behind") == true,
        blocked = parseBlocked(row["blocked"]),
        copyNote = (row["copy_note"] as? JsonObject)?.let { note ->
            note.textField("text")?.trim()?.takeIf(String::isNotEmpty)?.let { CopyNote(it, note.flag("ok") == true) }
        },
        thinking = row.textField("thinking")?.takeIf { it.isNotBlank() },
    )
}

private fun JsonObject.texts(key: String): List<String> =
    (get(key) as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content?.takeIf(String::isNotEmpty) }

private fun parseBlocked(value: JsonElement?): Blocked? {
    val blocked = value as? JsonObject ?: return null
    val kind = blocked.textField("kind")?.takeIf { it.isNotEmpty() } ?: return null
    val words = blocked.textField("words")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return Blocked(kind, words, blocked.texts("files"), blocked.texts("agents"), blocked.textField("question")?.takeIf { it.isNotBlank() })
}

private fun parseNext(value: JsonElement?): NextMessage? {
    val next = value as? JsonObject ?: return null
    val id = next.numberField("id")?.takeIf { it >= 0 } ?: return null
    val text = next.textField("text")?.takeIf { it.isNotBlank() } ?: return null
    return NextMessage(id, next.flag("held") == true, text)
}

private fun parseFeature(value: JsonElement?): AgentFeature? {
    val feature = value as? JsonObject ?: return null
    val id = feature.textField("id")?.takeIf { it.isNotEmpty() } ?: return null
    val goal = feature.textField("goal")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return AgentFeature(id, goal)
}

private fun parseChangingNow(value: JsonElement?): ChangingNow? = when (value) {
    is JsonArray -> value
        .mapNotNull { (it as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content?.trim()?.takeIf(String::isNotEmpty) }
        .distinct()
        .takeIf { it.isNotEmpty() }
        ?.let { ChangingNow(it.size.toLong(), it) }
    is JsonPrimitive -> value.takeUnless { it.isString }?.content?.toLongOrNull()?.takeIf { it > 0 }?.let { ChangingNow(it) }
    else -> null
}

/** Null when the reply is not a board. */
fun parseAgents(value: JsonElement): AgentBoard? {
    val root = value as? JsonObject ?: return null
    val helpers = root.rows("helpers").orEmpty().map {
        AgentHelper(it["id"].takeUnless { id -> id == JsonNull }?.let { _ -> it.textField("id") }, it.textField("name") ?: return null)
    }
    val ready = helpers.mapNotNull { it.id }.toSet()
    return AgentBoard(
        agents = (root.rows("agents") ?: return null).map { parseCard(it) ?: return null },
        total = root.numberField("total") ?: return null,
        needsYou = root.numberField("needs_you") ?: return null,
        working = root.numberField("working") ?: return null,
        projects = root.rows("projects").orEmpty().map {
            val folder = it.textField("folder") ?: return null
            AgentProject(folder, it.textField("name")?.takeIf(String::isNotBlank) ?: folder, it.flag("busy") == true, it.flag("can_copy"))
        },
        helpers = helpers,
        loading = root.flag("loading") == true,
        gitAvailable = root.flag("git_available") == true,
        git = if (root.flag("git_available") == true) parseGit(root["git"]) else null,
        // Optional and only shown: a row this version cannot read is left out by itself, and
        // never costs the other rows or the agents. A helper that is ready is never listed
        // here as well.
        helpersToSetUp = root.readableRows("helpers_to_set_up").mapNotNull {
            val id = it.textField("id")?.takeIf { id -> id.isNotEmpty() && id !in ready } ?: return@mapNotNull null
            val name = it.textField("name")?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            val state = it.textField("state").orEmpty()
            HelperToSetUp(id, name, state, it.textField("label")?.takeIf(String::isNotBlank) ?: setUpLabel(state))
        },
    )
}

/** Words for a helper's state when the computer sent none. */
private fun setUpLabel(state: String) = when (state) {
    "needs_sign_in" -> "Needs sign-in"
    "not_installed" -> "Not on this computer"
    else -> "Not ready yet"
}

/** The sections of the Agents screen, in the order they are read. */
enum class AgentGroup(val title: String, val state: AgentState) {
    NeedsYou("Needs you", AgentState.NeedsYou),
    // What is running comes before what is over, so it is on screen without scrolling.
    Working("Working", AgentState.Working),
    Stuck("Couldn’t finish", AgentState.Stuck),
    Finished("Finished", AgentState.Finished),
    Earlier("Earlier", AgentState.Quiet),
}

/** Groups with someone in them, keeping the computer's order inside each. */
fun groupAgents(agents: List<AgentCard>): List<Pair<AgentGroup, List<AgentCard>>> =
    AgentGroup.entries.map { group -> group to agents.filter { it.state == group.state } }.filter { it.second.isNotEmpty() }

/** Status filter chips for the Sessions / Agents screen. */
enum class AgentFilter(val label: String) {
    ALL("All"),
    NEEDS_YOU("Needs you"),
    WORKING("Working"),
    FINISHED("Finished");

    fun matches(card: AgentCard): Boolean = when (this) {
        ALL -> true
        NEEDS_YOU -> card.state == AgentState.NeedsYou
        WORKING -> card.state == AgentState.Working
        FINISHED -> card.state == AgentState.Finished || card.state == AgentState.Stuck || card.state == AgentState.Quiet
    }

    fun count(cards: List<AgentCard>): Int = cards.count(::matches)
}

/** Human-friendly provider label for a coding helper ID or name. */
fun providerLabel(helper: String): String {
    val trimmed = helper.trim()
    return when (trimmed.lowercase()) {
        "", "sovra", "built-in", "builtin" -> "Sovra"
        "claude", "claude-code", "claude code", "claudecode", "anthropic" -> "Claude Code"
        "codex", "openai-codex", "openai codex" -> "Codex"
        "antigravity", "agy", "google-antigravity", "google antigravity" -> "Antigravity"
        "grok", "xai", "grok-cli", "grok cli" -> "Grok"
        "opencode", "open-code", "open code" -> "OpenCode"
        else -> trimmed
    }
}

/** Distinct friendly provider names present in [cards], sorted alphabetically ignoring case. */
fun availableProviders(cards: List<AgentCard>): List<String> =
    cards.map { providerLabel(it.helper) }
        .distinctBy { it.lowercase() }
        .sortedBy { it.lowercase() }

/**
 * Filter [cards] by [status], optional [provider] (raw ID or friendly label), and
 * case-insensitive [query] across title, project, branch, helper/provider label, doing, and lastWords.
 */
fun filterAgents(
    cards: List<AgentCard>,
    status: AgentFilter = AgentFilter.ALL,
    provider: String? = null,
    query: String = "",
): List<AgentCard> {
    val wantedProvider = provider?.trim()?.takeIf(String::isNotEmpty)?.let(::providerLabel)
    val q = query.trim().lowercase()
    return cards.filter { card ->
        if (!status.matches(card)) return@filter false
        if (wantedProvider != null && !providerLabel(card.helper).equals(wantedProvider, ignoreCase = true)) {
            return@filter false
        }
        if (q.isEmpty()) return@filter true
        card.title.lowercase().contains(q) ||
            card.project.lowercase().contains(q) ||
            card.branch.orEmpty().lowercase().contains(q) ||
            card.helper.lowercase().contains(q) ||
            providerLabel(card.helper).lowercase().contains(q) ||
            card.doing.lowercase().contains(q) ||
            card.lastWords.lowercase().contains(q)
    }
}

/**
 * One part of the Agents screen: the agents on one shared goal, or one of the [AgentGroup]s.
 *
 * @property goal the shared goal, or null for a part named by its [group].
 */
data class AgentSection(val key: String, val goal: String?, val group: AgentGroup?, val agents: List<AgentCard>) {
    /** Its heading. A goal names itself; a group also counts who is in it, as before. */
    val title: String get() = goal?.let { "Goal: $it" } ?: "${group?.title.orEmpty()} · ${agents.size}"
}

/**
 * The Agents screen from top to bottom. Agents that share a goal come first, one part per
 * goal in the order the computer lists them, with those who need the person first inside it.
 * The rest keep the groups of [groupAgents]. With no goal at all this is exactly those groups.
 */
fun agentSections(agents: List<AgentCard>): List<AgentSection> {
    val goals = agents.filter { it.feature != null }.groupBy { it.feature!!.id }.map { (id, onGoal) ->
        AgentSection(
            key = "goal:$id",
            goal = onGoal.first().feature!!.goal,
            group = null,
            agents = onGoal.sortedBy { if (it.state == AgentState.NeedsYou) 0 else 1 },
        )
    }
    val rest = groupAgents(agents.filter { it.feature == null }).map { (group, inIt) -> AgentSection("group:${group.name}", null, group, inIt) }
    return goals + rest
}

fun agentsQuery(limit: Int = BOARD_PAGE): JsonObject = buildJsonObject { put("kind", "agents"); put("limit", limit) }
