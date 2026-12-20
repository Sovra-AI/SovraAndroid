/*
 * The words the agent pages say that are worked out rather than read from the computer:
 * how long ago, which agent a conversation belongs to, why Start is unavailable, that a
 * message was sent, and what became of a new agent. No Android types, so all of it is
 * unit-tested.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.protocol.AgentBoard
import ai.sovra.remote.protocol.AgentCard
import ai.sovra.remote.protocol.AgentState
import ai.sovra.remote.protocol.DesktopInbox

/**
 * The state with its time. A working or waiting agent shows how long it has been so; any
 * other shows when it last did something. With no saved time it shows none: `since_ms` is
 * then only when the computer's Sovra started, which would read "just now" after a restart.
 */
fun stateLine(agent: AgentCard, nowMs: Long): String {
    val then = when (agent.state) {
        AgentState.Working, AgentState.NeedsYou -> agent.sinceMs
        AgentState.Stuck, AgentState.Finished, AgentState.Quiet -> agent.lastActiveMs
    }
    return if (then == null) agent.label else "${agent.label} · ${ago(then, nowMs)}"
}

/** The title with the agent's number in front, as the computer's list shows it. */
internal fun numbered(agent: AgentCard): String = agent.number?.let { "$it · ${agent.title}" } ?: agent.title

/** The same, said aloud: what a button says it acts on. */
fun spoken(agent: AgentCard): String = agent.number?.let { "Agent $it, ${agent.title}" } ?: agent.title

/**
 * Which agent the open conversation belongs to: its number, name and helper. Null when the
 * computer's list does not hold it (a computer too old to list agents, or one further down
 * than the list reaches).
 */
fun openAgentLine(board: AgentBoard?, session: String?): String? {
    val agent = board?.agents?.firstOrNull { it.id == session } ?: return null
    return listOfNotNull(agent.number?.let { "Agent $it" } ?: "Agent", agent.title, agent.helper.ifBlank { null }).joinToString(" · ")
}

/** Why Start cannot be pressed yet, or null when it can. One reason at a time, the first to fix. */
fun startBlocker(connected: Boolean, projects: Int, placed: Boolean, words: String): String? = when {
    !connected -> "Your computer is not connected right now. Start works again when it is."
    !placed && projects == 0 -> "No project is open on your computer yet. Press “Choose a folder…” to pick where the agent should work."
    !placed -> "Choose a project above first."
    words.isBlank() -> "Write what the agent should do first."
    else -> null
}

private const val SENT_SHOWN = 60

/** What stays on a card after a message went: the words, so nobody sends them twice. */
fun sentNote(state: AgentState, text: String): String {
    val words = text.trim().split(Regex("\\s+")).joinToString(" ")
    val shown = if (words.length > SENT_SHOWN) words.take(SENT_SHOWN).trimEnd() + "…" else words
    return when (state) {
        AgentState.Working, AgentState.NeedsYou -> "Sent: “$shown”. It reads this when its current step ends."
        AgentState.Stuck, AgentState.Finished, AgentState.Quiet -> "Sent: “$shown”."
    }
}

/** The computer's one notification for an agent that could not start; each failure replaces the last. */
private const val START_FAILED = "agent-start"

/** Tells one failed start from the next. Null when the computer's list holds none. */
fun startMark(inbox: DesktopInbox?): String? =
    inbox?.items?.firstOrNull { it.key == START_FAILED }?.let { "${it.atMs}:${it.count}:${it.title}:${it.body}" }

/**
 * A new agent the computer accepted but that is not on its list yet. The computer says yes
 * before it has made the agent's copy of the project, so the words are kept until the agent
 * shows or the computer says it could not start.
 *
 * @property known the agents that were there before.
 * @property mark the failed start already in the computer's notifications, which is not this one.
 */
data class PendingStart(val text: String, val known: List<String>, val mark: String?, val atMs: Long) {
    fun save(): List<String> = listOf(text, atMs.toString(), mark ?: "", if (mark == null) "" else "1") + known

    companion object {
        /** Long after, a failed start is somebody else's. */
        const val KEEP_MS = 10 * 60_000L

        fun restore(saved: List<String>): PendingStart? {
            if (saved.size < 4) return null
            return PendingStart(saved[0], saved.drop(4), saved[2].takeIf { saved[3].isNotEmpty() }, saved[1].toLongOrNull() ?: return null)
        }
    }
}

sealed interface StartOutcome {
    data object Waiting : StartOutcome
    /** It is on the list, or too long ago to tell: the kept words can go. */
    data object Started : StartOutcome
    /** In the computer's words. */
    data class Failed(val title: String, val reason: String) : StartOutcome
}

fun startOutcome(pending: PendingStart, board: AgentBoard?, inbox: DesktopInbox?, nowMs: Long): StartOutcome {
    if (nowMs - pending.atMs >= PendingStart.KEEP_MS) return StartOutcome.Started
    if (board != null && board.agents.any { it.id !in pending.known }) return StartOutcome.Started
    val failed = inbox?.items?.firstOrNull { it.key == START_FAILED }
    return if (failed != null && startMark(inbox) != pending.mark) StartOutcome.Failed(failed.title, failed.body) else StartOutcome.Waiting
}
