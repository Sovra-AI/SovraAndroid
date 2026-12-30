/*
 * What the bird button and the bird itself say: how the connection is, how much is new, how
 * much of it needs the person, and which one to say first. Pure, so the words and the counting are tested
 * without a screen. The iPhone app says the same.
 */
package ai.sovra.remote.data

import ai.sovra.remote.protocol.AgentAsk
import ai.sovra.remote.protocol.AgentBoard
import ai.sovra.remote.protocol.AgentCard
import ai.sovra.remote.protocol.AgentState
import ai.sovra.remote.protocol.DesktopInbox
import ai.sovra.remote.protocol.DesktopNotice

/** The connection as the dot on the bird shows it. The words always say it too. */
enum class Link { Connected, Trying, Away }

/** A try is running now, whatever the phase was called before it began. */
private val RemoteState.trying: Boolean
    get() = progress?.let { it.step != ConnectionProgress.Step.Waiting } == true && (phase == Phase.Connecting || phase == Phase.Unreachable)

fun linkOf(state: RemoteState): Link = when (state.phase) {
    // With its window closed the computer still answers: nothing is wrong.
    Phase.Connected, Phase.WindowClosed -> Link.Connected
    Phase.Loading, Phase.Connecting -> Link.Trying
    Phase.Unreachable -> if (state.trying) Link.Trying else Link.Away
    Phase.Unpaired, Phase.Disabled, Phase.Busy, Phase.Revoked, Phase.Incompatible -> Link.Away
}

/** The connection in words, under the computer's name. */
fun connectionWords(state: RemoteState): String = when {
    state.phase == Phase.Connected -> routeLabel(state.route)
    state.trying -> "Connecting…"
    else -> when (state.phase) {
        Phase.Loading -> "Starting"
        Phase.Unpaired -> "Not paired"
        Phase.Connecting -> "Connecting…"
        Phase.Connected -> "Connected"
        Phase.WindowClosed -> "Connected. Sovra’s window is closed"
        // Nobody has to press anything for the next try.
        Phase.Unreachable -> "Can’t reach your computer. Sovra keeps trying"
        Phase.Disabled -> "Phone control is off"
        Phase.Busy -> "Busy"
        Phase.Revoked -> "Forgotten"
        Phase.Incompatible -> "Update needed"
    }
}

/**
 * Under the computer's name behind the bird: the connection, also when the next try is, and that
 * something was asked of the computer and is not done yet.
 */
fun sheetWords(state: RemoteState, now: Long): String {
    val waiting = connectionView(state, now)?.takeIf { it.mood == ConnectionMood.Waiting }
    val words = if (waiting != null) "Can’t reach your computer. ${waiting.message.removeSuffix(".")}" else connectionWords(state)
    return words + if (state.working) " · Working…" else ""
}

/**
 * The connection is gone for longer than a quick reconnect takes, and Sovra goes on trying: only
 * then is there a wait to cut short.
 */
fun offersTryNow(state: RemoteState, now: Long): Boolean =
    (state.phase == Phase.Connecting || state.phase == Phase.Unreachable) && state.progress?.let { showConnectionCard(it, now) } == true

/**
 * Under **AI model** behind the bird: the one in use, or why the row waits. It waits only for what
 * this phone asked for a moment ago, such as a new chat, which would close the list again on the
 * computer. While an answer is being written the model can be changed: that answer is finished by
 * the model that began it, and the next message goes to the new one.
 */
fun modelNote(model: String, waits: Boolean): String = if (waits) "Wait a moment. Sovra is working" else model

/** Read aloud once when the connection is lost. True through every try after that, so it is not said again. */
fun lostAloud(state: RemoteState): String = "No connection to ${state.desktop?.name ?: "your computer"}. Sovra keeps trying."

/**
 * The number on the bird, which leaves nothing out: what is unread in the computer's
 * notifications, and the sessions that wait for the person. A session whose own notification is
 * unread counts once. Most of it may be only news: [thingsThatWait] says how much is not.
 */
fun thingsForYou(inbox: DesktopInbox?, board: AgentBoard?): Long {
    val unread = inbox?.unread ?: 0
    if (board == null) return unread
    val told = inbox?.items.orEmpty().filter { !it.read }.mapNotNull { it.agent }.toSet()
    val counted = board.agents.count { it.state == AgentState.NeedsYou && it.id in told }
    return unread + (board.needsYou - counted).coerceAtLeast(0)
}

/**
 * How many of [thingsForYou] really wait for the person: what the pill and the empty chat speak of
 * ([waiting], decided in `notify/Plan.kt`), and the sessions that wait without being among it.
 */
fun thingsThatWait(waiting: List<DesktopNotice>, board: AgentBoard?): Long {
    val told = waiting.mapNotNull { it.agent }.toSet()
    val counted = board?.agents.orEmpty().count { it.state == AgentState.NeedsYou && it.id in told }
    return waiting.size + ((board?.needsYou ?: 0) - counted).coerceAtLeast(0)
}

private fun needYou(count: Long) = if (count == 1L) "1 needs you" else "$count need you"

/**
 * Read aloud for the bird button: the computer, the connection, what needs the person, what is
 * only new, and what the button opens.
 *
 * @param all the number on the bird.
 * @param waits how many of those need the person. The rest is news.
 */
fun birdSays(state: RemoteState, all: Long, waits: Long): String {
    val words = if (state.phase == Phase.Connected) "connected" else connectionWords(state).replaceFirstChar { it.lowercase() }.removeSuffix("…")
    return listOfNotNull(
        "${state.desktop?.name ?: "Your computer"}, $words",
        "Working".takeIf { state.working },
        needYou(waits).takeIf { waits > 0 },
        "${all - waits} new".takeIf { all > waits },
        // The connection page has nothing to notify about and no sessions to show.
        if (state.connectionHasThePage) "Opens your computers and settings" else "Opens notifications, sessions and settings",
    ).joinToString(". ")
}

/**
 * What waits for the person, in one sentence for the bird and a few words for the pill.
 *
 * @property keys what it is about, each with when and how often it was told, so that the same
 *   things can be put off for a while and something new is still said: also a session's next
 *   question, which has the key of the one before.
 */
data class ForYou(val keys: Set<String>, val says: String, val short: String, val action: String) {
    /**
     * Null while the person has put all of it off. **Later** is said in an empty chat and is
     * about that: once the chat has begun, what still waits may be said over it again.
     */
    fun unlessPutOff(putOff: Set<String>, begun: Boolean): ForYou? = takeIf { begun || !putOff.containsAll(keys) }
}

/** What **Later** put off, and the empty chat it was said in: another chat says all of it again. */
data class PutOff(private val chat: String? = null, private val keys: Set<String> = emptySet()) {
    fun inChat(now: String): Set<String> = if (now == chat) keys else emptySet()

    fun adding(more: ForYou, now: String) = PutOff(now, inChat(now) + more.keys)
}

private const val ANSWER = "Answer"
private const val SEE_THEM = "See them"

/** Null when nothing waits. [waiting] is decided in `notify/Plan.kt`. */
fun forYou(waiting: List<DesktopNotice>, board: AgentBoard?): ForYou? {
    if (waiting.isEmpty()) return null
    val keys = waiting.map { "${it.key} ${it.atMs} ${it.count}" }.toSet()
    val cards = waiting.map { notice -> board?.agents?.firstOrNull { it.id == notice.agent && it.state == AgentState.NeedsYou } }
    val one = waiting.singleOrNull()
    return when {
        one == null && cards.all { it != null } ->
            ForYou(keys, "${waiting.size} sessions need an answer from you.", "${waiting.size} sessions need you", SEE_THEM)
        one == null -> ForYou(keys, "${waiting.size} things need you.", "${waiting.size} things need you", SEE_THEM)
        cards.single() != null -> checkNotNull(cards.single()).let { card ->
            val name = card.title.trim().ifEmpty { null }
            if (asksForOk(card)) {
                ForYou(keys, "${name ?: "One of your sessions"} needs your OK to go on.", "${name ?: "A session"} needs your OK", ANSWER)
            } else {
                ForYou(keys, "${name ?: "One of your sessions"} has a question for you.", "${name ?: "A session"} asks", ANSWER)
            }
        }
        // A workflow's question, a session that could not finish, or news about neither: the computer's own words.
        else -> ForYou(keys, sentence(one!!.title), one.title, if (one.question != null) ANSWER else "Open")
    }
}

private fun asksForOk(card: AgentCard) = card.asks.firstOrNull() is AgentAsk.Step

private fun sentence(words: String) = words.trim().let { if (it.isEmpty() || it.last() in ".!?…") it else "$it." }

/**
 * Which session needs the person, under **Sessions** behind the bird. Null when none does, and when
 * the card above it ([shown]) is about that same session: once is enough. They are compared by
 * session, because the computer puts its title in other words ("Garden website: needs your OK").
 */
fun sessionsNote(board: AgentBoard?, shown: List<DesktopNotice> = emptyList()): String? {
    val needing = board?.agents.orEmpty().filter { it.state == AgentState.NeedsYou }
    val count = board?.needsYou ?: return null
    val one = needing.singleOrNull()
    return when {
        count <= 0 -> null
        count > 1 || one == null -> if (count == 1L) "One needs you" else "$count need you"
        // A card about several things names none of them.
        shown.singleOrNull()?.agent == one.id -> null
        else -> one.title.trim().ifEmpty { "One" } + if (asksForOk(one)) " needs your OK" else " has a question"
    }
}
