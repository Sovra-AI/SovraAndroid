/*
 * Sovra's `/` skills, read from the desktop's own slash menu. Typing `/` in Sovra's chat
 * box lists every enabled skill as a button labelled "/name. description <hint>" — the
 * whole list, including rows scrolled out of view — so the phone can offer the same menu.
 */
package ai.sovra.remote.protocol

import kotlinx.coroutines.delay

data class SkillCapability(
    val label: String,
    val detail: String = "",
    val draft: String,
)

enum class ConnectorPhase(val wire: String) {
    NotConnected("not_connected"),
    Installing("installing"),
    NeedsSetup("needs_setup"),
    Connected("connected"),
    Failed("failed");

    companion object {
        fun fromWire(value: String?): ConnectorPhase? = entries.firstOrNull { it.wire == value }
    }
}

enum class ConnectorStepState(val wire: String) {
    Pending("pending"),
    InProgress("in_progress"),
    Completed("completed"),
    Failed("failed");

    companion object {
        fun fromWire(value: String?): ConnectorStepState? = entries.firstOrNull { it.wire == value }
    }
}

data class ConnectorStep(
    val label: String,
    val state: ConnectorStepState,
    val detail: String = "",
)

data class ConnectorSetup(
    val id: String,
    val skill: String,
    val title: String,
    val kind: String = "",
    val phase: ConnectorPhase,
    val ready: Boolean,
    val canInstallInChat: Boolean,
    val summary: String = "",
    val actionLabel: String = "",
    val fallbackTab: String? = null,
    val fallbackLabel: String = "",
    val percent: Int? = null,
    val error: String? = null,
    val steps: List<ConnectorStep> = emptyList(),
)

/** A lost reply may mean setup already started. Only repeat the read on this computer. */
internal suspend fun RemoteClient.startConnectorSetup(connector: String, skill: String): Outcome<ConnectorSetup> {
    val result = installConnector(connector, skill)
    return if (result is Outcome.Failed && result.code == ErrorCode.OutcomeUnknown) {
        connectorStatus(connector, skill)
    } else result
}

/** Return a reason to offer a manual status check when automatic checks stop. */
internal suspend fun watchConnector(
    read: suspend () -> Outcome<ConnectorSetup>,
    update: (ConnectorSetup) -> Unit,
): String? {
    var failures = 0
    repeat(90) { attempt ->
        if (attempt > 0) delay(1_000)
        when (val result = read()) {
            is Outcome.Ok -> {
                failures = 0
                update(result.value)
                if (result.value.ready || result.value.phase != ConnectorPhase.Installing) return null
            }
            is Outcome.Failed -> {
                failures++
                if (result.code == ErrorCode.NotPaired || result.code == ErrorCode.Disabled ||
                    result.code == ErrorCode.InvalidRequest || failures >= 5
                ) return result.message
            }
        }
    }
    return "Setup is taking longer than usual. Check its progress again."
}

data class Skill(
    /** Command name without the slash: "web-search". */
    val name: String,
    /** Readable name: "Web search". */
    val title: String,
    val description: String,
    /** What to write after the command ("<question>"), empty when nothing is needed. */
    val hint: String,
    val workspace: String? = null,
    val aliases: List<String> = emptyList(),
    val help: String = "",
    /** Complete editable drafts. Some open a different, related skill. */
    val examples: List<String> = emptyList(),
    val desktopAction: Boolean = false,
    val highlights: List<String> = emptyList(),
    val placeholder: String? = null,
    val capabilities: List<SkillCapability> = emptyList(),
    val connector: ConnectorSetup? = null,
)

private val ENTRY = Regex("^/([a-z0-9][a-z0-9-]*)\\.\\s?([\\s\\S]*)$")
private val HINT = Regex("\\s*((?:[<\\[][^<>\\[\\]]*[>\\]]\\s*)+)$")
private val SPECIALIST = Regex("^Consult this specialist when you need help with:\\s*", RegexOption.IGNORE_CASE)

/** The skill that turns a task into a plan for a workflow. */
const val WORKFLOWS_SKILL = "workflows"

private fun namesWorkflows(command: String, skills: List<Skill>): Boolean {
    val name = command.lowercase()
    return name == WORKFLOWS_SKILL || skills.any { it.name == WORKFLOWS_SKILL && name in it.aliases }
}

/** `/workflows` with nothing after it. Sent, it would open the page on the computer: the phone shows its own list. */
fun asksForWorkflows(message: String, skills: List<Skill>): Boolean =
    message.trim().let { it.startsWith("/") && namesWorkflows(it.drop(1), skills) }

/**
 * Whether the message itself is said in the chat. `/find-patterns` and its like only do something on
 * the computer and never stand there. The task in `/workflows <task>` does.
 */
fun isSaidInTheChat(message: String, skills: List<Skill>): Boolean {
    val words = message.trim()
    if (!words.startsWith("/")) return true
    val command = words.drop(1).takeWhile { !it.isWhitespace() }.lowercase()
    return namesWorkflows(command, skills) || skills.none { it.desktopAction && (it.name == command || command in it.aliases) }
}

fun titleOf(name: String): String = name.split('-').filter { it.isNotEmpty() }.joinToString(" ").replaceFirstChar { it.uppercase() }

/** Every skill in the desktop's open `/` menu, in its order. */
fun readSkillMenu(snapshot: InspectResult): List<Skill> {
    val seen = mutableSetOf<String>()
    return snapshot.elements.mapNotNull { element ->
        if (element.role != "Button" || element.label == null) return@mapNotNull null
        val entry = ENTRY.matchEntire(element.label.trim()) ?: return@mapNotNull null
        val name = entry.groupValues[1]
        if (!seen.add(name)) return@mapNotNull null
        val rest = entry.groupValues[2].trim()
        val hint = HINT.find(rest)
        Skill(
            name = name,
            title = titleOf(name),
            // Specialist skills describe themselves to the AI; keep the part people need.
            description = (if (hint != null) rest.substring(0, hint.range.first) else rest).replace(SPECIALIST, "").trim(),
            hint = hint?.groupValues?.get(1)?.trim() ?: "",
        )
    }
}

/** A skill that cannot run without text after it (`<…>`; `[…]` is optional). */
fun Skill.needsText(): Boolean = hint.contains('<')

/** The hint in plain words: "<what to present>" → "what to present". */
fun Skill.hintText(): String = hint.replace(Regex("[<>\\[\\]]"), "").replace(Regex("\\s+"), " ").trim()

/** A prompt for the chat box: "<question>" → "Your question…", "<what to present>" → "What to present…". */
fun Skill.hintPrompt(): String {
    val hint = hintText()
    if (hint.isEmpty()) return "Add details, or just tap Send"
    val question = Regex("^(what|which|who|how|where|when)\\b", RegexOption.IGNORE_CASE).containsMatchIn(hint)
    val text = if (question) hint else "your $hint"
    return text.replaceFirstChar { it.uppercase() } + "…"
}

/** A greyed-out example for the empty chat box while this skill is armed. */
fun Skill.examplePlaceholder(): String {
    placeholder?.trim()?.takeIf(String::isNotEmpty)?.let { return it }
    val prefix = "/$name "
    val first = examples.firstOrNull()?.trim()
    if (first != null && first.startsWith(prefix)) {
        val sample = first.removePrefix(prefix).trim()
        if (sample.isNotEmpty()) {
            return if (sample.startsWith("e.g. ", ignoreCase = true)) sample else "e.g. $sample"
        }
    }
    return hintPrompt()
}

/** The same ranking as the desktop menu: exact, prefix, word, contains, description. */
fun matchSkills(skills: List<Skill>, query: String): List<Skill> {
    val wanted = query.trim().removePrefix("/").lowercase().let { if (it in groupWords && it != "group") "groups" else it }
    if (wanted.isEmpty()) return skills
    fun score(skill: Skill): Int? {
        val title = skill.title.lowercase()
        return when {
            skill.name == wanted || wanted in skill.aliases -> 0
            skill.name.startsWith(wanted) -> 1
            skill.aliases.any { it.startsWith(wanted) } -> 2
            title.split(Regex("\\s+")).any { it.startsWith(wanted) } -> 3
            skill.name.contains(wanted) || title.contains(wanted) -> 4
            wanted.length >= 3 && skill.description.lowercase().contains(wanted) -> 5
            else -> null
        }
    }
    return skills.withIndex().mapNotNull { (index, skill) -> score(skill)?.let { Triple(skill, index, it) } }
        .sortedWith(compareBy({ it.third }, { it.second }))
        .map { it.first }
}

/** "/web" while still typing the command (no space yet) → "web"; otherwise null. */
fun slashQuery(draft: String): String? = Regex("^\\s*/([A-Za-z0-9-]*)$").matchEntire(draft.trimEnd(' ', '\t'))?.groupValues?.get(1)

/** An explanation from the desktop composer after a slash command or project mention. */
fun skillNotice(snapshot: InspectResult, before: InspectResult? = null): String? {
    fun alerts(view: InspectResult) = view.elements.asSequence()
        .filter { it.visible && it.role == "Alert" }
        .mapNotNull { it.label?.trim()?.takeIf(String::isNotEmpty) }
    val previous = before?.let { alerts(it).toSet() }.orEmpty()
    return alerts(snapshot).firstOrNull { it !in previous }
}

/** Turn the desktop's terse skill notices into plain words for the phone. */
fun explainNotice(notice: String): String {
    val usage = Regex("^Usage: /([a-z0-9-]+)\\s*(.*)$").matchEntire(notice) ?: return notice
    val what = usage.groupValues[2].replace(Regex("[<>\\[\\]]"), "").trim()
    val title = titleOf(usage.groupValues[1])
    return if (what.isNotEmpty()) "$title needs a little more: tell it $what." else "$title needs a little more text."
}

private suspend fun clearComposer(client: RemoteClient): Outcome<Unit> {
    // "secondary" is Cmd on macOS and Ctrl elsewhere (GPUI keystroke syntax).
    for (key in listOf("secondary-a", "backspace")) {
        val result = client.act(Intent.Key(key))
        if (result is Outcome.Failed) return result
    }
    return ok(Unit)
}

/**
 * The skills that are switched on.
 *
 * @property complete the computer listed them itself, so one that is missing is off. Names read
 *   from an older computer's `/` menu are what a look at its window showed, and prove no such thing.
 */
data class SkillList(val skills: List<Skill>, val complete: Boolean)

private const val MENU_LOOKS = 4
private const val MENU_WAIT_MS = 250L

/**
 * Read the skills by opening Sovra's `/` menu on the computer, then leave the chat box
 * empty again. Opens Chat first when another page is showing.
 */
suspend fun loadSkills(client: RemoteClient): Outcome<SkillList> {
    when (val records = client.workspaceSkills()) {
        is Outcome.Ok -> return ok(SkillList(records.value, complete = true))
        is Outcome.Failed -> if (records.code != ErrorCode.InvalidRequest) return records
    }
    val page = openChatPage(client)
    if (page is Outcome.Failed) return page
    val composer = findComposer((page as Outcome.Ok).value)
        ?: return fail(ErrorCode.InvalidRequest, "Open a chat on your computer to see the skills.")
    (client.act(Intent.Click(composer.ref())) as? Outcome.Failed)?.let { return it }
    (clearComposer(client) as? Outcome.Failed)?.let { return it }
    (client.act(Intent.Type("/")) as? Outcome.Failed)?.let { return it }
    // The menu appears on Sovra's next frame; look again briefly rather than give up.
    var skills = emptyList<Skill>()
    for (attempt in 0 until MENU_LOOKS) {
        if (skills.isNotEmpty()) break
        if (attempt > 0) delay(MENU_WAIT_MS)
        when (val menu = client.inspect()) {
            is Outcome.Failed -> {
                clearComposer(client)
                return menu
            }
            is Outcome.Ok -> skills = readSkillMenu(menu.value)
        }
    }
    (clearComposer(client) as? Outcome.Failed)?.let { return it }
    return if (skills.isEmpty()) fail(ErrorCode.InvalidRequest, "Sovra did not list its skills. Try again.") else ok(SkillList(skills, complete = false))
}
