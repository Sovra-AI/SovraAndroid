/*
 * What the person asked of Code, and the way back to the conversation that goes on for it. The
 * store of the computer holds this: the page of Code leaves with every other tab, with Settings and
 * when the connection is lost, while a way there goes on, and what it left on the computer is to be
 * known. Another computer has a store of its own, and nothing of this.
 */
package ai.sovra.remote.data

import ai.sovra.remote.protocol.CODE_ASK_MS
import ai.sovra.remote.protocol.CodeAsk
import ai.sovra.remote.protocol.CodeLeft
import ai.sovra.remote.protocol.CodeScreen
import ai.sovra.remote.protocol.CodeVisit
import ai.sovra.remote.protocol.CodeWaits
import ai.sovra.remote.protocol.InspectResult
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue

@Stable
class CodeVisits(now: CodeVisit = CodeVisit(), arrivals: Int = 0) {
    var now by mutableStateOf(now)

    /** Goes up when something is to be seen in the conversation, whichever part was open. */
    var arrivals by mutableIntStateOf(arrivals)
        private set

    /** What a way there goes on for just now. */
    var walking by mutableStateOf<CodeAsk?>(null)
        private set

    /** What was shown here when the last way ended, and what that was for if it came there. The next look says how it is by now. */
    private var shown by mutableStateOf<InspectResult?>(null)
    private var cameFor by mutableStateOf<CodeAsk?>(null)

    /** What the last one was for, when it did not come to the conversation. */
    var failed by mutableStateOf<CodeAsk?>(null)

    /** More, Review changes and where the project runs were opened there from here, and are still to be closed there. */
    var moreIsOpen = false
    var reviewIsOpen = false
    var connectIsOpen = false

    /** When one of them was closed there from here. A slow computer shows that late. */
    var closedAt = 0L

    /** What closes there just now is what was closed from here. That holds for one closing. */
    fun closesLate() = (System.currentTimeMillis() - closedAt <= CODE_ASK_MS).also { closedAt = 0L }

    fun goes(ask: CodeAsk) {
        walking = ask
        failed = null
    }

    /** @param last what the computer showed at the end of it, when it came there. */
    fun ended(last: InspectResult?, shown: InspectResult?) {
        cameFor = walking.takeIf { last != null }
        this.shown = shown.takeIf { it !== last }
        walking = null
    }

    /** What the person still waits for, as [snapshot] is from before the way or its end. */
    fun goingTo(snapshot: InspectResult) = walking ?: cameFor.takeIf { snapshot === shown }

    /** What [snapshot] says. One from before the way says nothing of what the way did. */
    fun look(snapshot: InspectResult, screen: CodeScreen) = if (walking != null || snapshot === shown) now else now.look(screen, snapshot.codeSession)

    fun came() {
        now = now.came(System.currentTimeMillis())
    }

    /** The person pressed Open on this session. */
    fun opened(session: String) {
        now = now.opened(session, System.currentTimeMillis())
        arrive()
    }

    fun arrive() {
        arrivals += 1
    }

    /** The same once more. */
    fun again() {
        val session = (failed as? CodeAsk.Opened)?.session ?: return came()
        now = now.opened(session, System.currentTimeMillis())
    }

    companion object {
        /** A person who opened Code just now. */
        fun first() = CodeVisits().apply { came() }

        /** Fills [into] when Android put the app away meanwhile. One that is in use knows better. */
        fun saver(into: CodeVisits): Saver<CodeVisits, Any> = listSaver(
            save = { visits ->
                val visit = visits.now
                val left = visit.left
                listOf(
                    visit.asked != null, (visit.asked as? CodeAsk.Opened)?.session, visit.askedAt, visit.asks, visit.waits?.name, visit.startedFor,
                    left != null, left?.session, left?.project, left?.folder, left?.seen == true, visits.arrivals, visits.moreIsOpen, visits.reviewIsOpen,
                    visits.connectIsOpen,
                )
            },
            restore = { saved ->
                into.apply {
                    if (now != CodeVisit() || arrivals != 0) return@apply
                    now = CodeVisit(
                        asked = if (saved[0] == true) (saved[1] as String?)?.let(CodeAsk::Opened) ?: CodeAsk.Came else null,
                        askedAt = saved[2] as Long, asks = saved[3] as Int,
                        waits = (saved[4] as String?)?.let(CodeWaits::valueOf), startedFor = saved[5] as String?,
                        left = if (saved[6] == true) CodeLeft(saved[7] as String?, saved[8] as String?, saved[9] as String?, saved[10] == true) else null,
                    )
                    arrivals = saved[11] as Int
                    moreIsOpen = saved[12] == true
                    reviewIsOpen = saved[13] == true
                    connectIsOpen = saved[14] == true
                }
            },
        )
    }
}
