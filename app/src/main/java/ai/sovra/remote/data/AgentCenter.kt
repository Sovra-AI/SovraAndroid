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
import ai.sovra.remote.protocol.AgentCard
import ai.sovra.remote.protocol.AgentReply
import ai.sovra.remote.protocol.AgentRequest
import ai.sovra.remote.protocol.DesktopInbox
import ai.sovra.remote.protocol.ErrorCode
import ai.sovra.remote.protocol.Outcome
import ai.sovra.remote.protocol.RemoteClient
import ai.sovra.remote.protocol.Route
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

/**
 * Whether a refused look at the computer's window means only that the window is closed,
 * with Sovra and its agents still running. A current computer says so itself. An older one
 * answers `disabled` as it does for a phone whose access was switched off, so its agents are
 * read once: they answer only while access is on.
 */
suspend fun onlyWindowClosed(refused: Outcome.Failed, client: RemoteClient, agents: AgentCenter): Boolean {
    if (refused.code != ErrorCode.Disabled) return false
    if (refused.windowClosed) return true
    if (!agents.answers(client)) return false
    client.sawWindowClosed()
    return true
}

class AgentCenter(private val now: () -> Long = System::currentTimeMillis) {
    val git = ProjectGit()
    private val _state = MutableStateFlow(AgentsState())
    val state: StateFlow<AgentsState> = _state

    /** What the person wrote or sent here that the computer has not answered for yet. Outlives the Agents page. */
    private val _drafts = MutableStateFlow(AgentDrafts())
    val drafts: StateFlow<AgentDrafts> = _drafts

    fun checklist(project: String, branch: String, value: String) = _drafts.update {
        val key = project to branch
        it.copy(checklists = if (value.isEmpty()) it.checklists - key else it.checklists + (key to value))
    }

    private val inFlight = mutableListOf<AgentRequest>()

    // Save only unsent words. Project choices, confirmations and pending actions
    // must be resolved against the next live board, never carried across sessions.
    internal fun unsent(): AgentDrafts {
        val current = drafts.value
        val text = current.form.text.takeUnless { words ->
            inFlight.any { it is AgentRequest.Start && it.text == words.trim() }
        }.orEmpty()
        val messages = current.messages.filterNot { (id, words) ->
            inFlight.any { it is AgentRequest.Send && it.agent == id && it.text == words.trim() }
        }
        return AgentDrafts(form = NewAgentForm(text = text), messages = messages)
    }

    internal fun restoreWriting(writing: AgentDrafts) {
        _drafts.value = writing
    }

    private fun settle() {
        val read = _state.value
        _drafts.update { settleDrafts(it, read.board, read.inbox, now()) }
    }

    /** Local filter only. An unfinished request keeps its original project. */
    fun showProject(folder: String?) = _drafts.update { it.copy(project = folder) }

    /** New agent was filled in. */
    fun edit(change: (NewAgentForm) -> NewAgentForm) = _drafts.update { it.copy(form = change(it.form)) }

    /** The computer accepted a start: the form is empty again, and what was sent waits for the agent to show. */
    fun started(start: PendingStart) {
        _drafts.update { it.copy(form = NewAgentForm(), starts = it.starts + start) }
        settle()
    }

    /** Put back everything a failed start was sent with, under the computer's reason. */
    fun tryAgain(start: FailedStart) = _drafts.update { it.copy(form = start.form.copy(refused = start.reason), failed = it.failed - start) }

    fun dismiss(start: FailedStart) = _drafts.update { it.copy(failed = it.failed - start) }

    /** A message to an agent is being written; null when it is put aside. */
    fun message(agent: String, text: String?) = _drafts.update { it.copy(messages = if (text == null) it.messages - agent else it.messages + (agent to text)) }

    /** A message went to the agent, which looked like this when Send was pressed. */
    fun sent(agent: AgentCard, text: String, reply: AgentReply? = null) {
        _drafts.update { it.copy(messages = it.messages - agent.id, sent = it.sent + (agent.id to sentTo(agent, text, reply))) }
        settle()
    }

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
        val relay = client.route == Route.Relay
        val agentsInterval = if (watching) (if (relay) RELAY_WATCHED_MS else WATCHED_MS) else (if (relay) RELAY_GLANCE_MS else GLANCE_MS)
        val inboxInterval = if (relay) RELAY_GLANCE_MS else GLANCE_MS
        if (!_state.value.agentsTooOld && now() - agentsAt >= agentsInterval) readAgents(client)
        if (!_state.value.inboxTooOld && now() - inboxAt >= inboxInterval) readInbox(client)
    }

    /** With the app closed: only the notifications, and the caller needs to know whether the computer answered. */
    suspend fun pollInbox(client: RemoteClient): Outcome<Unit> {
        meet(client)
        return readInbox(client)
    }

    /**
     * The computer refused a look at its window the way it refuses a phone whose access was
     * switched off, and is too old to say which it is. One read of the agents tells: they
     * answer only while access is on, so then just the window is closed.
     */
    suspend fun answers(client: RemoteClient): Boolean {
        meet(client)
        return !_state.value.agentsTooOld && readAgents(client)
    }

    /** True when the computer answered with its agents. */
    private suspend fun readAgents(client: RemoteClient): Boolean {
        agentsAt = now()
        return when (val result = client.agents()) {
            is Outcome.Ok -> {
                _state.update { it.copy(board = result.value, agentsTooOld = false, problem = null) }
                git.observe(result.value.git)
                settle()
                true
            }
            is Outcome.Failed -> {
                _state.update {
                    when (result.code) {
                        ErrorCode.InvalidRequest -> it.copy(board = null, agentsTooOld = true, problem = null)
                        ErrorCode.StorageUnavailable -> it.copy(problem = result.message)
                        // The connection itself: the remote screen already says so.
                        else -> it
                    }
                }
                false
            }
        }
    }

    private suspend fun readInbox(client: RemoteClient): Outcome<Unit> {
        inboxAt = now()
        return when (val result = client.notifications()) {
            is Outcome.Ok -> {
                _state.update { it.copy(inbox = result.value, inboxTooOld = false) }
                settle()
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
    suspend fun act(client: RemoteClient, request: AgentRequest): Outcome<AgentReply> {
        meet(client)
        inFlight.add(request)
        try {
            val result = client.agent(request)
            agentsAt = 0
            inboxAt = 0
            poll(client)
            return result
        } finally {
            inFlight.remove(request)
        }
    }

    /** Another computer, or none. */
    fun reset() {
        asked = null
        git.reset()
        _state.value = AgentsState()
        _drafts.value = AgentDrafts()
    }

    companion object {
        const val WATCHED_MS = 1500L
        const val GLANCE_MS = 6000L
        const val RELAY_WATCHED_MS = 2500L
        const val RELAY_GLANCE_MS = 10_000L
    }
}
