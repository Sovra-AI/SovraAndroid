/*
 * Plain words for the connection: what the phone is doing right now, how long it has
 * been trying, and what to check. Pure, so the wording is tested without rendering.
 * Same wording as the Expo app's `src/components/connection-status.ts`.
 */
package ai.sovra.remote.data

import ai.sovra.remote.protocol.Route
import kotlin.math.roundToLong

/** What the phone is doing to reach the computer while it is not connected. */
data class ConnectionProgress(
    /** Starting: binding the secure endpoint. Reaching: dialling and saying Hello. Waiting: the last try failed; another is scheduled. */
    val step: Step,
    /** 1 for the first try since the screen opened or the last success. */
    val attempt: Int,
    /** When this run of tries began (ms since epoch). */
    val since: Long,
    /** When the next try starts, while waiting. */
    val retryAt: Long?,
) {
    enum class Step { Starting, Reaching, Waiting }
}

/** How the connection screen should feel: quietly busy, waiting to try again, or needing the person. */
enum class ConnectionMood { Trying, Waiting, Attention }

/** What the person can do about it. */
enum class ConnectionAction {
    /** Skip the wait and try now. */
    TryNow,

    /** Start connecting again from a state that does not retry by itself. */
    TryAgain,

    /** Go to the pairing screen; the saved computer is kept until a new one is paired. */
    PairAgain,
}

/** Everything the connection screen says, in plain words. */
data class ConnectionView(
    val mood: ConnectionMood,
    val title: String,
    /** One sentence: what is happening, or what to do. */
    val message: String,
    /** Things to check on the computer; empty while nothing looks wrong. */
    val checks: List<String>,
    /** The main button, if there is something to press. */
    val primary: ConnectionAction?,
    /** A second, quieter choice. */
    val secondary: ConnectionAction?,
    /** For the Details section: how long, which try, and the computer's or network's own words. */
    val details: List<String>,
)

/** After this long without an answer, say why it may be slow. */
private const val SLOW_MS = 6000L

/** From this try on, list what to check on the computer even while trying. */
private const val CHECKLIST_ATTEMPT = 3

/** A single try can run for most of a minute: after this long, list what to check as well. */
private const val CHECKLIST_MS = 15_000L

private fun seconds(ms: Long): Long = maxOf(0L, (ms / 1000.0).roundToLong())

/** What to look at on the computer when it does not answer. */
fun connectionChecks(computer: String): List<String> = listOf(
    "$computer is switched on and awake",
    // Sovra goes on running, and answering this phone, after its window is closed.
    "Sovra is running on it",
    "It is connected to the internet",
)

fun cannotReach(computer: String) = "Can’t reach $computer"

/**
 * In an empty chat while the computer is out of reach, under [cannotReach]. The same through every
 * try, so the page does not change with each of them; how the tries go is said above it.
 */
const val CHAT_OUT_OF_REACH = "Sovra keeps trying. You can write here again once it is connected."

private fun progressDetails(progress: ConnectionProgress, now: Long, lastError: String?): List<String> {
    val lines = mutableListOf("Trying for ${seconds(now - progress.since)} s" + if (progress.attempt > 1) ", try ${progress.attempt}" else "")
    if (lastError != null && (progress.step == ConnectionProgress.Step.Waiting || progress.attempt > 1)) lines += "Last answer: $lastError"
    return lines
}

/** While connecting or waiting to try again. */
fun describeConnection(progress: ConnectionProgress, computer: String, now: Long, lastError: String?): ConnectionView {
    val details = progressDetails(progress, now, lastError)
    if (progress.step == ConnectionProgress.Step.Waiting) {
        val wait = progress.retryAt?.let { maxOf(1L, seconds(it - now)) }
        return ConnectionView(
            mood = ConnectionMood.Waiting,
            title = cannotReach(computer),
            message = if (wait != null) "Trying again in $wait s." else "Trying again shortly.",
            checks = connectionChecks(computer),
            primary = ConnectionAction.TryNow,
            secondary = null,
            details = details,
        )
    }
    val slow = progress.attempt > 1 || now - progress.since >= SLOW_MS
    return ConnectionView(
        mood = ConnectionMood.Trying,
        title = "Connecting to $computer…",
        message = if (slow) {
            "Still trying. This can take a little longer on mobile data or a new network."
        } else {
            "This usually takes a few seconds."
        },
        checks = if (progress.attempt >= CHECKLIST_ATTEMPT || now - progress.since >= CHECKLIST_MS) connectionChecks(computer) else emptyList(),
        primary = null,
        secondary = null,
        details = details,
    )
}

/**
 * A state that needs the person, not another try by itself. Null for the states that connect
 * on their own. The computer's own message goes in the details, never parsed.
 */
fun describeProblem(phase: Phase, computer: String, detail: String?): ConnectionView? {
    val details = if (detail != null) listOf("$computer said: $detail") else emptyList()
    fun problem(title: String, message: String, secondary: ConnectionAction? = null) = ConnectionView(
        ConnectionMood.Attention, title, message, emptyList(), ConnectionAction.TryAgain, secondary, details,
    )
    return when (phase) {
        Phase.Disabled -> problem("Phone control is off", "In Sovra on $computer, open Skills and choose “Use Sovra from your phone”.")
        Phase.Busy -> problem("$computer is busy", "Another phone may be in control, or a new phone is being paired. Sovra keeps trying.")
        Phase.Incompatible -> problem("Update needed", "This app and Sovra on $computer are different versions. Update both, then try again.")
        Phase.Revoked -> problem(
            "$computer doesn’t recognise this phone",
            "It may have been forgotten there, or Sovra was reset. Try again first; if it still says no, pair again. Nothing on your computer is lost.",
            ConnectionAction.PairAgain,
        )
        // A closed window is no problem to fix: the agents and the bell go on working.
        Phase.Loading, Phase.Unpaired, Phase.Connecting, Phase.Connected, Phase.WindowClosed, Phase.Unreachable -> null
    }
}

/** The one line said while Sovra's window is closed on the computer and Sovra itself still runs. */
const val WINDOW_CLOSED = "Sovra’s window is closed on your computer. Your sessions are still running."

/** Under it, on a page that needs the computer's screen: what still works and how to get the rest back. */
const val WINDOW_CLOSED_HELP = "You can still see your sessions here, answer questions, send messages, stop a session or start a new one. To use this page, open Sovra on your computer."

/** The computer answers about its agents and its bell: connected, also with its window closed. */
val RemoteState.reachesAgents: Boolean get() = phase == Phase.Connected || phase == Phase.WindowClosed

/**
 * Nothing from the computer to show, or a problem only the person can fix: the connection
 * gets the page to itself, and nothing may cover it. With the last view still here the tabs
 * stay and a banner says it is reconnecting. Never while Sovra's window is closed on the
 * computer: nothing is wrong then.
 */
val RemoteState.connectionHasThePage: Boolean
    get() = phase != Phase.WindowClosed && (snapshot == null || describeProblem(phase, "", null) != null)

/**
 * The way to the agents is offered: the computer has answered about them, and the connection
 * does not need the page. A computer too old to list them answered too: its page says so.
 */
fun offersAgents(state: RemoteState, agents: AgentsState): Boolean =
    (agents.board != null || agents.agentsTooOld) && !state.connectionHasThePage

/**
 * The bell is offered: it has something to open (the computer answered about its
 * notifications, or is too old for them and the page says so), and the connection does not
 * need the page.
 */
fun offersBell(state: RemoteState, agents: AgentsState): Boolean =
    (agents.inbox != null || agents.inboxTooOld) && !state.connectionHasThePage

/** While the window is closed, looks at the screen only find out when it opens: no more often than this. */
private const val CLOSED_LOOK_MS = 5000L

/** How long to wait between two looks at a computer whose window is closed. */
fun closedLookMs(refreshMs: Long): Long = maxOf(refreshMs, CLOSED_LOOK_MS)

/**
 * Why the buttons on the agents page do not work, while the computer does not answer about
 * its agents. Null while it does, also with its window closed.
 *
 * @param held a list from before is on screen under this line.
 * @param now the time, for the page itself: a reconnect is not mentioned in its first
 * moment, as on the tabs, so a quick return from another app shows nothing at all.
 */
fun agentsAwayNote(state: RemoteState, held: Boolean = true, now: Long? = null): String? = awayNote(
    state, now,
    if (held) "This is how your sessions were when it last answered. The buttons work again once it is connected." else "Your sessions will show here once it is connected.",
)

/** The same on the workflow pages, which also go on working with Sovra's window closed. */
fun workflowsAwayNote(state: RemoteState, now: Long? = null): String? =
    awayNote(state, now, "What you see is from when it last answered. The buttons work again once it is connected.")

private fun awayNote(state: RemoteState, now: Long?, then: String): String? {
    if (state.reachesAgents) return null
    val computer = state.desktop?.name ?: "your computer"
    describeProblem(state.phase, computer, null)?.let { return "${it.title}. Close this page to see what to do." }
    if (now != null && state.progress?.let { showConnectionCard(it, now) } != true) return null
    val waiting = state.phase == Phase.Unreachable || state.progress?.step == ConnectionProgress.Step.Waiting
    val lead = if (waiting) "Can’t reach $computer. Sovra keeps trying." else "Reconnecting to $computer…"
    return "$lead $then"
}

/** The label on a connection button. */
fun actionLabel(action: ConnectionAction): String = when (action) {
    ConnectionAction.TryNow -> "Try now"
    ConnectionAction.TryAgain -> "Try again"
    ConnectionAction.PairAgain -> "Pair again"
}

/** One line for the slim banner shown over content that is already on screen. */
fun connectionBanner(view: ConnectionView, computer: String): String = when (view.mood) {
    ConnectionMood.Trying -> "Reconnecting to $computer…"
    ConnectionMood.Waiting -> "${view.title}. ${view.message}"
    ConnectionMood.Attention -> view.title
}

/** What the connection has to say while the computer's view is not live; null when there is nothing to say yet. */
fun connectionView(state: RemoteState, now: Long): ConnectionView? {
    val computer = state.desktop?.name ?: "your computer"
    describeProblem(state.phase, computer, state.detail)?.let { return it }
    if (state.phase != Phase.Connecting && state.phase != Phase.Unreachable) return null
    // Before the first try is recorded, it is still the start of connecting.
    val progress = state.progress ?: ConnectionProgress(ConnectionProgress.Step.Starting, 1, now, null)
    return describeConnection(progress, computer, now, state.detail)
}

/** A quick reconnect (back from another app) should not flash anything. */
internal const val QUIET_MS = 1500L

/** Show reconnecting over existing content only once a try is slow, has failed, or is a retry. */
fun showConnectionCard(progress: ConnectionProgress, now: Long): Boolean =
    progress.step == ConnectionProgress.Step.Waiting || progress.attempt > 1 || now - progress.since >= QUIET_MS

/** The status line once connected. */
fun routeLabel(route: Route?): String = when (route) {
    Route.Direct -> "Connected directly"
    Route.Relay -> "Connected through an encrypted relay"
    else -> "Connected"
}

/** While pairing: one line that keeps moving, so a slow network never looks frozen. */
fun pairingStatus(elapsedMs: Long): String {
    val elapsed = seconds(elapsedMs)
    return when {
        elapsedMs >= SLOW_MS -> "Pairing securely with your computer… $elapsed s. Over mobile data or a new network this can take a little longer."
        elapsed > 0 -> "Pairing securely with your computer… $elapsed s"
        else -> "Pairing securely with your computer…"
    }
}

private val LOG_LINE = Regex("""^\d{4}-\d{2}-\d{2}T(\d{2}:\d{2}:\d{2}\.\d{3})\d*Z\s+(\w+)\s+(.*)$""")
private val LOG_TARGET = Regex("""(?:^|: )((?:[a-z_][a-z0-9_]*::)*[a-z_][a-z0-9_]*): (.*)$""")

/** Shortens one transport log line for a phone screen: time, level initial, target and message. */
fun shortLogLine(line: String): String {
    val match = LOG_LINE.matchEntire(line) ?: return line
    val (time, level, rest) = match.destructured
    val target = LOG_TARGET.find(rest)
    val body = if (target != null) "${target.groupValues[1].replace(Regex("^iroh(_relay)?::"), "")}: ${target.groupValues[2]}" else rest
    return "$time ${level.take(1)} $body"
}
