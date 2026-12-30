package ai.sovra.remote.protocol

import java.util.UUID
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.put

const val GIT_CHECKLIST_BYTES = 2000
private val requestId = Regex("[A-Za-z0-9_-]{1,96}")
private val objectId = Regex("[a-fA-F0-9]{40}([a-fA-F0-9]{24})?")
private fun branch(name: String) = name.isNotEmpty() && utf8Length(name) <= 1024 &&
    !name.startsWith('-') && name.none { it.isWhitespace() || it.isISOControl() }

enum class GitAction { List, Preview, Merge, Pull }
enum class GitPhase { Checking, Ready, Merging, Updating, Done, Blocked }

/** Each tap gets a new id. A write can only refer to the commits shown in a ready review. */
data class GitOperation(
    val project: String,
    val action: GitAction,
    val source: String = "",
    val target: String = "",
    val head: String = "",
    val tip: String = "",
    val upstream: String = "",
    val instructions: String = "",
    val confirmed: Boolean = false,
    val request: String = UUID.randomUUID().toString(),
) {
    internal fun writeTo(out: JsonObjectBuilder) = with(out) {
        put("act", "git")
        put("project", project)
        put("request", request)
        put("action", action.name.lowercase())
        if (source.isNotEmpty()) put("source", source)
        if (target.isNotEmpty()) put("target", target)
        if (head.isNotEmpty()) put("head", head)
        if (tip.isNotEmpty()) put("tip", tip)
        if (upstream.isNotEmpty()) put("upstream", upstream)
        if (action == GitAction.Merge) put("instructions", instructions)
        if (confirmed) put("confirmed", true)
    }

    fun problem(): String? {
        if (!isFolderPath(project) || utf8Length(project) > 4096 || !requestId.matches(request)) return "Choose the project again."
        if (utf8Length(instructions) > GIT_CHECKLIST_BYTES || '\u0000' in instructions) return "Shorten the merge checklist."
        val valid = when (action) {
            GitAction.List, GitAction.Preview -> !confirmed && target.isEmpty() && head.isEmpty() &&
                tip.isEmpty() && upstream.isEmpty() && instructions.isEmpty() &&
                if (action == GitAction.List) source.isEmpty() else branch(source)
            GitAction.Merge -> confirmed && branch(source) && branch(target) && source != target &&
                objectId.matches(head) && objectId.matches(tip) && upstream.isEmpty()
            GitAction.Pull -> confirmed && branch(target) && branch(upstream) && objectId.matches(head) &&
                source.isEmpty() && tip.isEmpty() && instructions.isEmpty()
        }
        return if (valid) null else "Refresh Git and review the branches again."
    }
}

data class GitBranch(val name: String, val tip: String, val folder: String, val subject: String)

data class GitReport(
    val project: String,
    val request: String,
    val phase: GitPhase,
    val message: String,
    val steps: List<String>,
    val target: String,
    val head: String,
    val upstream: String,
    val branches: List<GitBranch>,
    val source: String,
    val tip: String,
    val commits: Long,
    val files: List<String>,
) {
    val finished: Boolean get() = phase in setOf(GitPhase.Ready, GitPhase.Done, GitPhase.Blocked)

    fun matches(operation: GitOperation) = request == operation.request && project == operation.project &&
        (phase != GitPhase.Ready || (!operation.confirmed && source == operation.source))

    /** The caller must still show a separate confirmation for either write. */
    fun confirmed(instructions: String, followed: Boolean): GitOperation? {
        if (phase != GitPhase.Ready || (instructions.isNotBlank() && !followed)) return null
        val operation = if (source.isEmpty()) {
            if (instructions.isNotEmpty()) return null
            GitOperation(project, GitAction.Pull, target = target, head = head, upstream = upstream, confirmed = true)
        } else {
            if (commits <= 0) return null
            GitOperation(project, GitAction.Merge, source, target, head, tip, instructions = instructions, confirmed = true)
        }
        return operation.takeIf { it.problem() == null }
    }
}

/** A corrupt or new optional snapshot cannot take away the ordinary agent list. */
internal fun parseGit(value: JsonElement?): GitReport? {
    val row = value as? JsonObject ?: return null
    fun strings(key: String): List<String>? = (row[key] as? JsonArray)?.map {
        (it as? JsonPrimitive)?.takeIf(JsonPrimitive::isString)?.content ?: return null
    }
    return GitReport(
        project = row.textField("project")?.takeIf(::isFolderPath) ?: return null,
        request = row.textField("request")?.takeIf(requestId::matches) ?: return null,
        phase = GitPhase.entries.firstOrNull { it.name.lowercase() == row.textField("phase") } ?: return null,
        message = row.textField("message") ?: return null,
        steps = strings("steps") ?: return null,
        target = row.textField("target") ?: return null,
        head = row.textField("head") ?: return null,
        upstream = row.textField("upstream") ?: return null,
        branches = (row["branches"] as? JsonArray)?.map {
            val item = it as? JsonObject ?: return null
            GitBranch(item.textField("name") ?: return null, item.textField("tip") ?: return null,
                item.textField("folder") ?: return null, item.textField("subject") ?: return null)
        } ?: return null,
        source = row.textField("source") ?: return null,
        tip = row.textField("tip") ?: return null,
        commits = row.numberField("commits")?.takeIf { it >= 0 } ?: return null,
        files = strings("files") ?: return null,
    )
}

/** Filter tabs for the Project Git branch list. */
enum class ProjectGitFilter(val label: String) {
    ALL("All"),
    WORKTREES("Worktrees"),
    OTHER("Other branches"),
}

/**
 * Filter [branches] by worktree status and case-insensitive [query] matching branch name,
 * folder/worktree path, commit subject/tip, and attached helper/agent titles and providers.
 */
fun filterBranches(
    branches: List<GitBranch>,
    filter: ProjectGitFilter = ProjectGitFilter.ALL,
    query: String = "",
    helpersByBranch: Map<String, List<AgentCard>> = emptyMap(),
): List<GitBranch> {
    val q = query.trim().lowercase()
    return branches.filter { item ->
        val hasWorktree = item.folder.isNotBlank()
        val passesFilter = when (filter) {
            ProjectGitFilter.ALL -> true
            ProjectGitFilter.WORKTREES -> hasWorktree
            ProjectGitFilter.OTHER -> !hasWorktree
        }
        if (!passesFilter) return@filter false
        if (q.isEmpty()) return@filter true
        if (
            item.name.lowercase().contains(q) ||
            item.folder.lowercase().contains(q) ||
            item.subject.lowercase().contains(q) ||
            item.tip.lowercase().contains(q)
        ) return@filter true
        helpersByBranch[item.name].orEmpty().any { helper ->
            helper.title.lowercase().contains(q) ||
                helper.helper.lowercase().contains(q) ||
                providerLabel(helper.helper).lowercase().contains(q)
        }
    }
}

/** Filter [branches] for [project], matching helpers known on this [AgentBoard]. */
fun AgentBoard.filterBranches(
    project: String,
    branches: List<GitBranch>,
    filter: ProjectGitFilter = ProjectGitFilter.ALL,
    query: String = "",
): List<GitBranch> = filterBranches(
    branches = branches,
    filter = filter,
    query = query,
    helpersByBranch = branches.associate { it.name to gitHelpers(project, it.name) },
)

/** Never infer an agent from a display name or from another project's branch. */
fun AgentBoard.gitHelpers(project: String, branch: String): List<AgentCard> =
    agents.filter { it.projectFolder == project && it.branch == branch }

fun AgentCard.canCheckGit() = state in setOf(AgentState.Quiet, AgentState.Finished) &&
    asks.isEmpty() && waiting == 0L && held == 0L

fun AgentCard.prepareGit(instructions: String): AgentRequest.Send? {
    if (!canCheckGit() || instructions.isBlank() || utf8Length(instructions) > GIT_CHECKLIST_BYTES || '\u0000' in instructions) return null
    return AgentRequest.Send(id, "Review this checklist for the current branch and report what is still needed. " +
        "Only check and report. Do not change files, commit, merge, pull, or push.\n\n$instructions")
}
