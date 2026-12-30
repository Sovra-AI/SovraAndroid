/*
 * What the person asked of Code on this phone, and what the computer's window does not say about
 * itself. The phone turns a page there only as an answer to the person, once for each time: never
 * because somebody at the computer went to another page, the connection came back or a sheet closed.
 */
package ai.sovra.remote.protocol

/** What the person did here that Code answers by going back to the conversation. */
sealed interface CodeAsk {
    /** Opened the Code tab, came back to the conversation, or opened a part. */
    data object Came : CodeAsk

    /** Pressed Open on a session. [left] is what was held back until then. */
    data class Opened(val left: CodeLeft?) : CodeAsk
}

/**
 * The session that was open when a project was chosen on the computer. It stays the open one there
 * until a session of that project is opened, and it is not the one the person wants to see.
 *
 * @property project what the project is called, and [folder] where it is, as far as they are known.
 * @property seen the computer has shown the sessions of the project since.
 */
data class CodeLeft(val session: String?, val project: String?, val folder: String?, val seen: Boolean = false)

/**
 * @property asked what is still to be answered, since [askedAt].
 * @property asks goes up with every time, so that the same one twice counts twice.
 * @property left held back: as long as the computer names this session, the phone never goes to it by itself.
 * @property requestWaits a request waits on the Start page there for its project, also while the list of projects covers it.
 */
data class CodeVisit(
    val asked: CodeAsk? = null, val askedAt: Long = 0, val asks: Int = 0,
    val left: CodeLeft? = null, val requestWaits: Boolean = false,
) {
    fun came(now: Long) = copy(asked = CodeAsk.Came, askedAt = now, asks = asks + 1)

    fun opened(now: Long) = copy(asked = CodeAsk.Opened(left), askedAt = now, asks = asks + 1, left = null)

    /** It is answered, once. */
    fun answered() = copy(asked = null)

    /** What to answer now. A connection can take long to come back, and then the person expects nothing any more. */
    fun due(now: Long): CodeAsk? = asked.takeIf { now - askedAt <= HOLDS_MS }

    /** A project is chosen on the computer: its sessions show there next. */
    fun chose(project: CodeOpenProject, session: String?) = copy(asked = null, left = CodeLeft(session, project.name, project.folder))

    /** What the computer shows now. */
    fun look(screen: CodeScreen, session: String?): CodeVisit = copy(
        left = when {
            left == null || left.session != session || (left.seen && screen.conversation != null) -> null
            else -> left.copy(seen = left.seen || screen.overview != null)
        },
        requestWaits = when {
            screen.start != null -> screen.start.request != null
            screen.conversation != null -> false
            else -> requestWaits
        },
    )

    private companion object {
        const val HOLDS_MS = 20_000L
    }
}
