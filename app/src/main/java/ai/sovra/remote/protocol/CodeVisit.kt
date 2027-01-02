/*
 * What the person asked of Code on this phone, and what the computer's window does not say about
 * itself. The phone turns a page there only as an answer to the person, once for each time: never
 * because somebody at the computer went to another page, the connection came back or a sheet closed.
 * Pure. The screen round the page of Code holds it, as that page goes and comes back.
 */
package ai.sovra.remote.protocol

/** What the person did here that Code answers by going back to the conversation. */
sealed interface CodeAsk {
    /** Opened the Code tab, came back to the conversation, or opened a part. */
    data object Came : CodeAsk

    /** Pressed Open on this [session]. The computer can take a moment until it is the open one there. */
    data class Opened(val session: String) : CodeAsk
}

/**
 * The open session is not one of the project that the computer shows: that project was chosen here
 * or there. It stays the open one until a session of the project is opened, and it is not the one
 * the person wants to see.
 *
 * @property project what the project is called, and [folder] where it is, as far as they are known.
 * @property seen the computer has shown something else than the conversation since.
 */
data class CodeLeft(val session: String?, val project: String?, val folder: String?, val seen: Boolean = false)

/**
 * What waits on the Start page there until a project is chosen: words that any session can take, or
 * a new project, which needs its own place first. That one is for a board, or has no words yet.
 */
enum class CodeWaits { Request, Project }

/**
 * @property asked what is still to be answered, since [askedAt].
 * @property asks goes up with every time, so that the same one twice counts twice.
 * @property left held back: as long as the computer names this session, the phone never goes to it by itself.
 * @property waits what waits on the Start page there, also while the list of projects or the sessions have its place.
 * @property startedFor the way to this session opened the Start page and did not come to its end. Nobody asked for that page.
 */
data class CodeVisit(
    val asked: CodeAsk? = null, val askedAt: Long = 0, val asks: Int = 0,
    val left: CodeLeft? = null, val waits: CodeWaits? = null, val startedFor: String? = null,
) {
    /** It does not take the place of an Open that is still to be answered. */
    fun came(now: Long) = if (due(now) is CodeAsk.Opened) copy(asks = asks + 1) else copy(asked = CodeAsk.Came, askedAt = now, asks = asks + 1)

    fun opened(session: String, now: Long) =
        copy(asked = CodeAsk.Opened(session), askedAt = now, asks = asks + 1, left = left?.takeIf { it.session != session })

    /** [ask], which was number [number], is answered, once. What came meanwhile is still to be. */
    fun answered(ask: CodeAsk? = asked, number: Int = asks) = when {
        number == asks -> copy(asked = null)
        asked == ask -> copy(asked = CodeAsk.Came)
        else -> this
    }

    /** What to answer now. A connection can take long to come back, and then the person expects nothing any more. */
    fun due(now: Long): CodeAsk? = asked.takeIf { now - askedAt <= CODE_ASK_MS }

    /** A project is chosen on the computer: its sessions show there next. */
    fun chose(project: CodeOpenProject, session: String?) = copy(asked = null, left = CodeLeft(session, project.name, project.folder), startedFor = null)

    /** The way back came to the sessions of [project] instead, as the open [session] is not one of them. */
    fun strayed(session: String?, project: String?) = copy(left = left ?: CodeLeft(session, project, null, seen = true), startedFor = null)

    /** What the computer shows now. */
    fun look(screen: CodeScreen, session: String?): CodeVisit = copy(
        left = when {
            left == null || left.session != session || (left.seen && screen.conversation != null) -> null
            else -> left.copy(seen = left.seen || screen.elsewhere || screen.start != null)
        },
        waits = when {
            screen.start != null -> screen.start.waits
            screen.conversation != null -> null
            else -> waits
        },
        startedFor = startedFor?.takeIf { it == session && screen.conversation == null && screen.start?.waits == null },
    )

    /** The Start page shows only because a way that was cut opened it. */
    fun leftBehind(screen: CodeScreen, session: String?) =
        screen.start != null && screen.start.waits == null && startedFor != null && startedFor == session
}

/** How long the person waits for what they asked of Code. */
const val CODE_ASK_MS = 20_000L
