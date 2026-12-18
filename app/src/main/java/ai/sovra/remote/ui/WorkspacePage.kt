package ai.sovra.remote.ui

import kotlin.coroutines.resume
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Asks the open page whether leaving it now could lose work.
 *
 * The computer's bridge answers. One from an older Sovra has no answer, and a page that
 * is busy or stuck gives none in time: both count as unsaved, so the person is asked.
 */
internal class WorkspacePage {
    /** Runs a script in the page and returns its JSON result; null while no page can answer. */
    var evaluate: ((script: String, reply: (String?) -> Unit) -> Unit)? = null

    /** A save or tool is still on its way to the computer. */
    var waiting = false

    suspend fun unsaved(limit: Duration = 400.milliseconds): Boolean {
        val ask = evaluate
        if (waiting || ask == null) return true
        val answer = withTimeoutOrNull(limit) {
            suspendCancellableCoroutine<String?> { reply -> ask(QUESTION) { if (reply.isActive) reply.resume(it) } }
        }
        return answer != "false"
    }

    private companion object {
        const val QUESTION = "typeof window.__sovraUnsaved === 'function' ? window.__sovraUnsaved() === true : true"
    }
}
