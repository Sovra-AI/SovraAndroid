/*
 * The words the agent pages say that are worked out rather than read from the computer:
 * how long ago, which agent a conversation belongs to and why Start is unavailable. What is
 * kept of a sent message or a new agent is in `data/AgentDrafts.kt`. No Android types, so
 * all of it is unit-tested.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.protocol.AgentBoard
import ai.sovra.remote.protocol.AgentCard
import ai.sovra.remote.protocol.AgentFilter
import ai.sovra.remote.protocol.AgentHelper
import ai.sovra.remote.protocol.AgentProject
import ai.sovra.remote.protocol.AgentState
import ai.sovra.remote.protocol.providerLabel
import ai.sovra.remote.protocol.Block
import ai.sovra.remote.protocol.MAX_SAVE_FILES
import ai.sovra.remote.protocol.safeToSave
import ai.sovra.remote.protocol.parseBlocks
import ai.sovra.remote.protocol.parseInline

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
fun spoken(agent: AgentCard): String = agent.number?.let { "Session $it, ${agent.title}" } ?: agent.title

/**
 * Which agent the open conversation belongs to: its number, name and helper. Null when the
 * computer's list does not hold it (a computer too old to list agents, or one further down
 * than the list reaches).
 */
fun openAgentLine(board: AgentBoard?, session: String?): String? {
    val agent = board?.agents?.firstOrNull { it.id == session } ?: return null
    return listOfNotNull(
        agent.number?.let { "Session $it" } ?: "Session", agent.title, agent.helper.ifBlank { null },
        agent.feature?.let { "Goal: ${shortened(it.goal, GOAL_IN_LINE)}" },
    ).joinToString(" · ")
}

/** How much of a goal the line over the conversation shows; the whole goal is on the Agents page. */
const val GOAL_IN_LINE = 40

/**
 * At most [limit] characters, ending in "…" when cut, by the same rule as the iPhone's
 * `shortGoal` so both phones say the same words. Characters are counted as a person sees them
 * (an emoji or an accented letter is one). A word that ends exactly at [limit] is kept;
 * otherwise the cut is at the last space, and only text with no space at all is cut inside a word.
 */
fun shortened(text: String, limit: Int): String {
    val flat = text.map { if (it.isWhitespace()) ' ' else it }.joinToString("").split(' ').filter { it.isNotEmpty() }.joinToString(" ")
    val characters = GRAPHEME.findAll(flat).map { it.value }.toList()
    if (characters.size <= limit) return flat
    var cut = characters.take(limit)
    if (characters[limit] != " ") {
        val space = cut.lastIndexOf(" ")
        if (space >= 0) cut = cut.take(space)
    }
    return cut.joinToString("").trimEnd() + "…"
}

/** One character as a person sees it: a whole emoji, or a letter with its accent marks. */
private val GRAPHEME = Regex("\\X")

/**
 * Said on a card where no "Goal:" heading is in view (what needs you, the bell). On the
 * Agents page the heading over the agent already says it.
 */
fun onTheGoal(goal: String) = "On the goal: $goal"

/** The goal of the agent a notification is about, when the computer's list holds it. */
fun goalOf(board: AgentBoard?, agent: String?): String? =
    agent?.let { id -> board?.agents?.firstOrNull { it.id == id }?.feature?.goal }

/** How many names "Changing now" shows before counting the rest. */
private const val NAMED_NOW = 2

/**
 * What an agent is changing right now: "Changing now: a.rs, b.rs and 3 more" with file names
 * only, or "Changing now: 2 files" from a computer that says only how many. Null when nothing.
 */
fun changingNowLine(agent: AgentCard): String? = changingNow(agent) { it.substringAfterLast('/').substringAfterLast('\\') }

/** The same with full paths, for a screen reader. */
fun changingNowSpoken(agent: AgentCard): String? = changingNow(agent) { it }

private fun changingNow(agent: AgentCard, name: (String) -> String): String? {
    val now = agent.changingNow ?: return null
    if (now.paths.isEmpty()) return "Changing now: " + if (now.count == 1L) "1 file" else "${now.count} files"
    val named = now.paths.take(NAMED_NOW).map(name)
    val more = now.count - named.size
    val words = when {
        more > 0 -> named.joinToString(", ") + " and $more more"
        else -> named.joinToString(" and ")
    }
    return "Changing now: $words"
}

/** Why Start cannot be pressed yet, or null when it can. One reason at a time, the first to fix. */
fun startBlocker(connected: Boolean, projects: Int, placed: Boolean, words: String): String? = when {
    !connected -> "Your computer is not connected right now. Start works again when it is."
    !placed && projects == 0 -> "No project is open on your computer yet. Tap “Choose a folder…” to pick where to work."
    !placed -> "Choose a project above first."
    words.isBlank() -> "Write what you want done first."
    else -> null
}

/**
 * Whether "work in its own copy" is offered for a listed project: unless the computer says
 * it cannot be copied yet. One that does not say (an older computer) is offered as before.
 */
fun offersOwnCopy(project: AgentProject?): Boolean = project != null && project.canCopy != false

/** The own-copy switch in New session, in the words the computer uses for it. */
const val OWN_COPY = "Give it its own copy of the project"

/**
 * Said in New session in place of the own-copy switch, for a project the computer cannot copy
 * yet. Only the person at the computer can agree to save the starting point a copy is made
 * from. With another agent already there, it also says the new one will share the folder.
 */
fun noCopyNote(project: String, busy: Boolean): String {
    val note = "${project.ifBlank { "This project" }} can’t give sessions their own copy yet. Start a session in it from your computer, and Sovra will offer to set that up."
    return if (busy) "$note Another session is running there now, so this one will work in the same folder." else note
}

/** The heading over the helpers the computer lists as not ready. */
const val NOT_READY_YET = "Not ready yet"

/** Under each helper the computer lists as not ready. */
const val SET_UP_FIRST = "Set this up on your computer first."

/**
 * The helper a new agent starts with: the one picked (by its key, never its name), while the
 * computer still lists it as ready, else the first ready one. A helper that stopped being
 * ready is never sent.
 */
fun chosenHelper(board: AgentBoard, picked: String?): AgentHelper? =
    picked?.let { key -> board.helpers.firstOrNull { it.key == key } } ?: board.helpers.firstOrNull()

/**
 * Under a step the computer shortened. The whole step is read by opening the agent, which
 * needs Sovra's window on the computer.
 */
fun shortenedStepNote(canOpen: Boolean): String =
    if (canOpen) "This is shortened. Open it to see the whole step before you allow it."
    else "This is shortened. The whole step can be read in Sovra on your computer once its window is open."

/** Why Open on a card is unavailable while Sovra's window is closed: it shows the agent in that window. */
const val OPEN_NEEDS_WINDOW = "Not available. Sovra’s window is closed on your computer"

/** The question before an agent is stopped, naming it when it has a number. */
fun stopQuestion(agent: AgentCard): String = agent.number?.let { "Stop session $it?" } ?: "Stop this session?"

/** While the agents are read for the first time. */
const val LOOKING_AT_AGENTS = "Looking at your sessions…"

/** On a card that finished or could not finish: its news has been read. */
const val GOT_IT = "Got it"

/**
 * "2 messages waiting · 1 held for you": what waits to go to the agent, or null when nothing
 * does. Messages held for the person are counted apart: they go only when the person says.
 */
fun waitingLine(agent: AgentCard): String? {
    val waiting = when (agent.waiting) { 0L -> null; 1L -> "1 message waiting"; else -> "${agent.waiting} messages waiting" }
    val held = when {
        agent.held <= 0L -> null
        waiting != null -> "${agent.held} held for you"
        agent.held == 1L -> "1 message held for you"
        else -> "${agent.held} messages held for you"
    }
    return listOfNotNull(waiting, held).joinToString(" · ").ifEmpty { null }
}

/** Above a waiting message that was held for the person rather than sent by itself. */
const val HELD_FOR_YOU = "Held for you to pass on"

/** Above a waiting message that goes in by itself. */
const val NEXT_MESSAGE = "Next message"

/** Long words start in a box of a few lines that scrolls, with Show more to open it all. */
fun needsShowMore(text: String): Boolean = text.length > 280 || text.split('\n').size > 6

/** The button that sends the waiting message now, the same as on the computer. */
const val SEND_NOW = "Send now"

/** Markdown as a screen reader should say it: no marks, ticks, bullets or fences, one block after the other. */
fun spokenMarkdown(text: String): String = parseBlocks(text).map { block ->
    when (block) {
        is Block.Heading -> inlineWords(block.text)
        is Block.Paragraph -> inlineWords(block.text)
        is Block.Quote -> inlineWords(block.text)
        is Block.Bullets -> block.items.joinToString(". ") { inlineWords(it) }
        is Block.Code -> block.text
        is Block.Table -> (listOf(block.header) + block.rows).joinToString(". ") { row -> row.joinToString(", ") { inlineWords(it) } }
    }
}.map { part -> part.split('\n').filter { it.isNotBlank() }.joinToString(" ").trim() }.filter { it.isNotEmpty() }.joinToString("\n")

private fun inlineWords(text: String) = parseInline(text).joinToString("") { it.text }

/** The button that brings an agent's work from its own copy into the project. */
const val BRING_IN = "Bring into project"

/** The button that asks an agent whose copy is behind to take the project's newer work. */
const val UPDATE_COPY = "Update this copy from the project"

/** The button that opens the question before saving the project's changes. */
const val SAVE_CHANGES_ASK = "Save these changes…"

/** The title of that question. */
const val SAVE_QUESTION_TITLE = "Save the project's changes?"

/** The confirm button under that question. */
const val SAVE_CHANGES = "Save these changes"

/** Said when the computer could not show the changes exactly, so a phone does not save them. */
const val SAVE_AT_COMPUTER = "These changes can only be saved on your computer."

/** The button that asks a clashing agent to fit its work to the project. */
fun fitLabel(title: String) = "Ask $title to fit its work to the project"

/** On an own-copy card whose work is all in the project: removing the copy is done at the computer. */
const val REMOVE_COPY_AT_COMPUTER = "To remove its own copy, use your computer."

/** "Files (2)", the heading of the list of files in the way. */
fun filesHeading(count: Int) = "Files ($count)"

/**
 * What a card in its own copy offers for its work. Nothing at all from a computer that does
 * not say whether there is work to bring in, and no button while the agent works or waits
 * for the person: the computer would refuse it then, as its window hides it.
 *
 * @property fit the label of the one fit-or-update button, or null for none.
 * @property save Save these changes… is offered, behind the computer's own question.
 * @property saveAtComputer the changes are in the way but can only be saved at the computer.
 * @property removeAtComputer its work is all in the project; its copy can be removed at the computer.
 */
data class CopyActions(
    val bringIn: Boolean = false,
    val fit: String? = null,
    val save: Boolean = false,
    val saveAtComputer: Boolean = false,
    val removeAtComputer: Boolean = false,
)

fun copyActions(agent: AgentCard): CopyActions {
    val toBringIn = agent.toBringIn
    if (!agent.ownCopy || toBringIn == null) return CopyActions()
    val blocked = agent.blocked
    val unsaved = blocked?.unsaved == true
    // Only a list the computer showed in full, and that it would itself accept, is offered here.
    // Saving is about the project folder, so it does not wait for this agent, as on iPhone.
    val savable = unsaved && blocked?.question != null && blocked.files.isNotEmpty() && blocked.files.size <= MAX_SAVE_FILES && blocked.files.all(::safeToSave)
    val saving = CopyActions(save = savable, saveAtComputer = unsaved && !savable)
    if (agent.state == AgentState.Working || agent.state == AgentState.NeedsYou) return saving
    return saving.copy(
        bringIn = toBringIn,
        fit = when {
            blocked?.clash == true -> fitLabel(agent.title)
            agent.behind -> UPDATE_COPY
            else -> null
        },
        removeAtComputer = !toBringIn && blocked == null && !agent.behind,
    )
}

/** What a screen reader hears for what stands in the way: the sentence and every file. */
fun blockedSpoken(blocked: ai.sovra.remote.protocol.Blocked): String =
    if (blocked.files.isEmpty()) blocked.words else "${blocked.words} Files: ${blocked.files.joinToString(", ")}."

/** How the last try went, unless the reason in the way already says the same words. */
fun copyNoteShown(agent: AgentCard): ai.sovra.remote.protocol.CopyNote? =
    agent.copyNote?.takeIf { agent.ownCopy && it.text != agent.blocked?.words }

/** Chip label with its count when non-empty, matching [ai.sovra.remote.protocol.AgentSection.title] style. */
fun filterCountLabel(filter: AgentFilter, cards: List<AgentCard>): String {
    val count = filter.count(cards)
    return if (count == 0) filter.label else "${filter.label} · $count"
}

/** Plain explanation when search or filter chips hide every session. */
fun emptyAgentsFilterNote(status: AgentFilter, provider: String?, query: String): String {
    val parts = buildList {
        if (status != AgentFilter.ALL) add(status.label.lowercase())
        provider?.trim()?.takeIf(String::isNotEmpty)?.let { add(providerLabel(it)) }
        query.trim().takeIf(String::isNotEmpty)?.let { add("“$it”") }
    }
    return if (parts.isEmpty()) "No sessions match." else "No sessions match ${parts.joinToString(" · ")}. Clear your filters to see them all."
}
