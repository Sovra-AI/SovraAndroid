/*
 * What the computer's coding agents are doing and what its bell holds, read over the one
 * paired connection. Holds no Android types, so it is tested against the in-memory desktop.
 *
 * A computer whose Sovra predates either read answers `invalid_request`. That is not an
 * error to show: the Agents screen says the computer needs updating, and it is not asked
 * again on that connection.
 */
package ai.sovra.remote.data

import ai.sovra.remote.protocol.AgentBoard
import ai.sovra.remote.protocol.AgentRequest
import ai.sovra.remote.protocol.DesktopInbox
import ai.sovra.remote.protocol.ErrorCode
import ai.sovra.remote.protocol.Outcome
import ai.sovra.remote.protocol.RemoteClient
import ai.sovra.remote.protocol.ok
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

data class AgentsState(
    /** Null until the computer has answered once. */
    val board: AgentBoard? = null,
    val inbox: DesktopInbox? = null,
    /** The computer's Sovra is too old for this phone to see its agents. */
    val agentsTooOld: Boolean = false,
    val inboxTooOld: Boolean = false,
    /** Why the last read of the agents failed, in the computer's words. The last board is kept. */
    val problem: String? = null,
)

class AgentCenter(private val now: () -> Long = System::currentTimeMillis) {
    private val _state = MutableStateFlow(AgentsState())
    val state: StateFlow<AgentsState> = _state

    /** Told every notification list read, so the phone can show what is new. */
    var onInbox: ((DesktopInbox) -> Unit)? = null

    /** The Agents screen is open: read it as often as the rest of the screen. */
    var watching = false

    private var asked: RemoteClient? = null
    private var agentsAt = 0L
    private var inboxAt = 0L

    private fun meet(client: RemoteClient) {
        if (asked === client) return
        asked = client
        agentsAt = 0
        inboxAt = 0
        _state.update { it.copy(agentsTooOld = false, inboxTooOld = false) }
    }

    /** With the app open: read whatever is due. Never fails the caller; the view has its own errors. */
    suspend fun poll(client: RemoteClient) {
        meet(client)
        if (!_state.value.agentsTooOld && now() - agentsAt >= (if (watching) WATCHED_MS else GLANCE_MS)) readAgents(client)
        if (!_state.value.inboxTooOld && now() - inboxAt >= GLANCE_MS) readInbox(client)
    }

    /** With the app closed: only the notifications, and the caller needs to know whether the computer answered. */
    suspend fun pollInbox(client: RemoteClient): Outcome<Unit> {
        meet(client)
        return readInbox(client)
    }

    private suspend fun readAgents(client: RemoteClient) {
        agentsAt = now()
        when (val result = client.agents()) {
            is Outcome.Ok -> _state.update { it.copy(board = result.value, agentsTooOld = false, problem = null) }
            is Outcome.Failed -> _state.update {
                when (result.code) {
                    ErrorCode.InvalidRequest -> it.copy(board = null, agentsTooOld = true, problem = null)
                    ErrorCode.StorageUnavailable -> it.copy(problem = result.message)
                    // The connection itself: the remote screen already says so.
                    else -> it
                }
            }
        }
    }

    private suspend fun readInbox(client: RemoteClient): Outcome<Unit> {
        inboxAt = now()
        return when (val result = client.notifications()) {
            is Outcome.Ok -> {
                _state.update { it.copy(inbox = result.value, inboxTooOld = false) }
                onInbox?.invoke(result.value)
                ok(Unit)
            }
            is Outcome.Failed ->
                if (result.code == ErrorCode.InvalidRequest) {
                    _state.update { it.copy(inbox = null, inboxTooOld = true) }
                    ok(Unit) // it answered; it just has nothing for this phone
                } else result
        }
    }

    /** Ask one agent for something, then read what came of it. */
    suspend fun act(client: RemoteClient, request: AgentRequest): Outcome<Unit> {
        meet(client)
        val result = client.agent(request)
        agentsAt = 0
        inboxAt = 0
        poll(client)
        return result
    }

    /** Another computer, or none. */
    fun reset() {
        asked = null
        _state.value = AgentsState()
    }

    companion object {
        const val WATCHED_MS = 1500L
        const val GLANCE_MS = 6000L
    }
}
