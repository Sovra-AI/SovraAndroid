/*
 * What the person has written or sent on the agent pages and the computer has not yet
 * answered for: the New agent form, starts it accepted, starts it then could not finish,
 * half-written messages and the line a card keeps after one went. Kept beside the board,
 * not in the page, so leaving Agents and coming back loses none of it. No Android types,
 * so all of it is unit-tested.
 */
package ai.sovra.remote.data

import ai.sovra.remote.protocol.AgentBoard
import ai.sovra.remote.protocol.AgentCard
import ai.sovra.remote.protocol.AgentReply
import ai.sovra.remote.protocol.AgentState
import ai.sovra.remote.protocol.DesktopInbox
import ai.sovra.remote.protocol.Folder

/**
 * New agent, as filled in so far.
 *
 * @property project the project picked, by its folder; [PICKED] for the folder chosen by hand; null until one is picked.
 * @property picked the folder chosen by hand. It stays on offer when a project is picked instead.
 * @property newFolder make this one inside [picked] and work there.
 * @property helper the helper picked, by its key (`AgentHelper.key`: its id, empty for Sovra's own); null until one is picked.
 * @property ownCopy null follows the project: a busy one suggests a copy.
 * @property refused why the computer did not start the last one, in its words.
 */
data class NewAgentForm(
    val text: String = "",
    val project: String? = null,
    val picked: Folder? = null,
    val newFolder: String? = null,
    val helper: String? = null,
    val ownCopy: Boolean? = null,
    val refused: String? = null,
) {
    companion object {
        /** Stands for the folder chosen by hand among the projects; no path looks like this. */
        const val PICKED = "\u0000picked"
    }
}

/**
 * A new agent the computer accepted but that is not on its list yet. The computer says yes
 * before it has made the agent's copy of the project, so the form is kept until the agent
 * shows or the computer says it could not start.
 *
 * @property form what was sent, with every choice as it stood, so Try again brings all of it back.
 * @property known the agents that were there before.
 * @property mark the failed start already in the computer's notifications, which is not this one.
 */
data class PendingStart(val form: NewAgentForm, val known: List<String>, val mark: String?, val atMs: Long) {
    val text: String get() = form.text

    companion object {
        /** Long after, a failed start is somebody else's. */
        const val KEEP_MS = 10 * 60_000L
    }
}

/** A start the computer accepted and then could not finish, in its words. Stays until the person acts on it. */
data class FailedStart(val form: NewAgentForm, val title: String, val reason: String)

/**
 * The line a card keeps after a message went.
 *
 * @property busy the agent was working or waiting then, so the message waits for it.
 * @property said what the agent had said last then.
 * @property steps the most steps seen in the agent's turn since; fewer means a new turn began.
 */
data class SentNote(val note: String, val busy: Boolean, val said: String, val steps: Long)

data class AgentDrafts(
    val form: NewAgentForm = NewAgentForm(),
    /** Oldest first. */
    val starts: List<PendingStart> = emptyList(),
    val failed: List<FailedStart> = emptyList(),
    /** A message being written to an agent, by the agent's id. */
    val messages: Map<String, String> = emptyMap(),
    val sent: Map<String, SentNote> = emptyMap(),
    /** The current folder filter. Cleared together with drafts when leaving this computer. */
    val project: String? = null,
    /** In memory on this connection. Identical branch names in other projects are independent. */
    val checklists: Map<Pair<String, String>, String> = emptyMap(),
)

private const val SENT_SHOWN = 60

/** What stays on a card after a message went: the words, so nobody sends them twice. */
fun sentNote(state: AgentState, text: String): String {
    val words = text.trim().split(Regex("\\s+")).joinToString(" ")
    val shown = if (words.length > SENT_SHOWN) words.take(SENT_SHOWN).trimEnd() + "…" else words
    return if (busy(state)) "Sent: “$shown”. It reads this when its current step ends." else "Sent: “$shown”."
}

private fun busy(state: AgentState) = state == AgentState.Working || state == AgentState.NeedsYou

/** A message that adds words to the goal an agent already has. */
const val GOAL_COMMAND = "/goal "

/** What is said once they are added. */
const val ADDED_TO_GOAL = "Added to its current goal: "

/**
 * What a card says after a message went: the computer's own note when it sent one, such as
 * "Added to its current goal: …". A `/goal` to an agent on a goal is added to that goal, so
 * a computer that says nothing more gets the same words from here. The same as on iPhone.
 */
fun sentNote(agent: AgentCard, text: String, reply: AgentReply?): String {
    reply?.note?.let { return it }
    val words = text.trim()
    if (agent.feature != null && words.lowercase().startsWith(GOAL_COMMAND)) {
        val goal = words.drop(GOAL_COMMAND.length).trim()
        if (goal.isNotEmpty()) {
            val shown = goal.split(Regex("\\s+")).joinToString(" ")
            return ADDED_TO_GOAL + if (shown.length > SENT_SHOWN) shown.take(SENT_SHOWN).trimEnd() + "…" else shown
        }
    }
    return sentNote(agent.state, text)
}

/** The line for a message that just went to this agent. */
fun sentTo(agent: AgentCard, text: String, reply: AgentReply? = null) = SentNote(sentNote(agent, text, reply), busy(agent.state), agent.lastWords, agent.steps)

/**
 * The line as it stands now, or null once it has served.
 *
 * A working agent says something between every two steps, so new words do not mean it has
 * read the message: that waits for its turn to end. The line stays until the agent stops, or
 * its count of steps starts again, which is the next turn. An agent that was not working
 * starts on the message at once: there the line goes when it says something new.
 */
fun sentKept(note: SentNote, agent: AgentCard): SentNote? = when {
    !note.busy -> note.takeIf { agent.lastWords == note.said }
    !busy(agent.state) || agent.steps < note.steps -> null
    else -> note.copy(steps = agent.steps)
}

/** The computer's one notification for an agent that could not start; each failure replaces the last. */
private const val START_FAILED = "agent-start"
private const val COULD_NOT_START = " couldn’t start"
// Older desktops can still return their original default title.
private val UNNAMED = setOf("New session", "New agent")

/** Tells one failed start from the next. Null when the computer's list holds none. */
fun startMark(inbox: DesktopInbox?): String? =
    inbox?.items?.firstOrNull { it.key == START_FAILED }?.let { "${it.atMs}:${it.count}:${it.title}:${it.body}" }

/**
 * Whether the computer would give this name to an agent asked to do this. It names an agent
 * by the first words of its task (`title_for` on the desktop) and shortens long ones with
 * "…", so the name without that is how the task's first line begins.
 */
fun namesTask(title: String, text: String): Boolean {
    val line = text.lineSequence()
        .map { it.trim().trimStart('#', '*', '-', '>', ' ') }
        .firstOrNull { it.isNotEmpty() }
        ?.replace("*", "")?.replace("`", "")?.trim()
        ?.ifEmpty { null } ?: return title.trim() in UNNAMED
    val named = title.trim().removeSuffix("…").trimEnd()
    return named.isNotEmpty() && line.startsWith(named)
}

/**
 * What the last read of the computer means for what is kept.
 *
 * Each new agent answers one start, the oldest whose task it is named after; an agent that
 * somebody else started, or one that only moved into the list, answers none. The computer's
 * notice that an agent could not start goes to the start whose task it names. Sent lines
 * that have served are dropped, and so is a picked helper that is no longer ready.
 */
fun settleDrafts(drafts: AgentDrafts, board: AgentBoard?, inbox: DesktopInbox?, nowMs: Long): AgentDrafts {
    var starts = drafts.starts.filter { nowMs - it.atMs < PendingStart.KEEP_MS }
    if (board != null) {
        val claimed = mutableListOf<String>()
        starts = starts.filter { start ->
            val agent = board.agents.firstOrNull { it.id !in start.known && it.id !in claimed && namesTask(it.title, start.text) }
            agent?.let { claimed += it.id }
            agent == null
        }
        // A second start with the same words waits for an agent of its own.
        if (claimed.isNotEmpty()) starts = starts.map { it.copy(known = it.known + claimed) }
    }
    var failed = drafts.failed
    val notice = inbox?.items?.firstOrNull { it.key == START_FAILED }
    val mark = startMark(inbox)
    if (notice != null) {
        val fresh = starts.filter { it.mark != mark }
        val about = if (notice.title.endsWith(COULD_NOT_START)) fresh.firstOrNull { namesTask(notice.title.removeSuffix(COULD_NOT_START), it.text) }
        // A computer that words it differently: only when there is no doubt which start it is.
        else fresh.singleOrNull()
        if (about != null) {
            failed = failed + FailedStart(about.form, notice.title, notice.body)
            // This notice is answered for: it is not about the starts still waiting.
            starts = starts.filter { it !== about }.map { it.copy(mark = mark) }
        }
    }
    val sent = if (board == null) drafts.sent else drafts.sent.mapNotNull { (id, note) ->
        val agent = board.agents.firstOrNull { it.id == id } ?: return@mapNotNull null
        sentKept(note, agent)?.let { id to it }
    }.toMap()
    // A helper picked earlier that the computer no longer lists as ready is put aside for
    // good: the form shows the one that will do the work, and the old pick does not come back
    // by itself later. Not while the computer is still reading, or lists no helper at all.
    val form = drafts.form.let { form ->
        val gone = form.helper != null && board != null && !board.loading && board.helpers.isNotEmpty() && board.helpers.none { it.key == form.helper }
        if (gone) form.copy(helper = null) else form
    }
    return if (starts == drafts.starts && failed == drafts.failed && sent == drafts.sent && form == drafts.form) drafts
    else drafts.copy(form = form, starts = starts, failed = failed, sent = sent)
}
