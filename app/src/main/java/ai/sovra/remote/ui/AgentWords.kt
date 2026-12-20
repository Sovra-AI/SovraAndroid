/*
 * The words the agent pages say that are worked out rather than read from the computer:
 * how long ago, which agent a conversation belongs to and why Start is unavailable. What is
 * kept of a sent message or a new agent is in `data/AgentDrafts.kt`. No Android types, so
 * all of it is unit-tested.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.protocol.AgentBoard
import ai.sovra.remote.protocol.AgentCard
import ai.sovra.remote.protocol.AgentProject
import ai.sovra.remote.protocol.AgentState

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

/**
 * Whether "work in its own copy" is offered for a listed project: unless the computer says
 * it cannot be copied yet. One that does not say (an older computer) is offered as before.
 */
fun offersOwnCopy(project: AgentProject?): Boolean = project != null && project.canCopy != false

/** Said in New agent in place of the own-copy switch, for a project the computer cannot copy yet. */
const val NO_COPY_YET = "This project can’t give agents their own copy yet. Start an agent in it from your computer, and Sovra will offer to set that up."

/** Under each helper the computer lists as not ready. */
const val SET_UP_FIRST = "Set this up on your computer first."

/**
 * The helper a new agent starts with: the one picked, while the computer still lists it as
 * ready, else the first ready one. A helper that stopped being ready is never sent.
 */
fun chosenHelper(board: AgentBoard, picked: String?): String? =
    picked?.takeIf { name -> board.helpers.any { it.name == name } } ?: board.helpers.firstOrNull()?.name
