package ai.sovra.remote.data

import ai.sovra.remote.protocol.AgentReply
import ai.sovra.remote.protocol.AgentRequest
import ai.sovra.remote.protocol.ErrorCode
import ai.sovra.remote.protocol.GitAction
import ai.sovra.remote.protocol.GitOperation
import ai.sovra.remote.protocol.GitPhase
import ai.sovra.remote.protocol.GitReport
import ai.sovra.remote.protocol.Outcome
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull

data class GitState(
    val operation: GitOperation? = null,
    val report: GitReport? = null,
    val problem: String? = null,
    val checkingWith: String? = null,
    val waiting: Boolean = false,
    /** The branches as they were last read, for the time that they are read again. */
    val before: GitReport? = null,
) {
    /** The branches that are known by now. */
    internal val branches: GitReport?
        get() = report?.takeIf { operation?.action == GitAction.List && it.phase == GitPhase.Ready } ?: before
}

/**
 * The computer reports one latest action across all its clients. Match both keys,
 * ignore unrelated reads, and observe the existing agent poll instead of sending
 * the operation again. Work continues when the user leaves the screen.
 */
class ProjectGit {
    private val current = MutableStateFlow(GitState())
    val state: StateFlow<GitState> = current

    fun observe(report: GitReport?) {
        if (report == null) return
        current.update { old ->
            if (old.waiting && old.checkingWith == null && old.operation?.let(report::matches) == true)
                old.copy(report = report, waiting = !report.finished)
            else old
        }
    }

    fun reset() { current.value = GitState() }

    suspend fun run(
        operation: GitOperation,
        review: GitReport? = null,
        ask: suspend (AgentRequest) -> Outcome<AgentReply>,
    ) {
        val old = current.value
        if (old.waiting || operation.problem() != null) return
        if (operation.confirmed) {
            if (review == null || review != old.report || operation.request == review.request) return
            val expected = review.confirmed(operation.instructions, followed = true) ?: return
            if (operation != expected.copy(request = operation.request)) return
        }
        if (!current.compareAndSet(old, GitState(operation, waiting = true, before = old.branches))) return
        val answer = withTimeoutOrNull(90_000) {
            val result = ask(AgentRequest.Git(operation))
            if (result is Outcome.Ok || (result is Outcome.Failed && result.code == ErrorCode.OutcomeUnknown)) {
                current.first { it.operation != operation || !it.waiting }
            }
            result
        }
        current.update { now ->
            if (now.operation != operation || !now.waiting) now
            else now.copy(waiting = false, problem = (answer as? Outcome.Failed)?.message
                ?: "The computer hasn’t confirmed the result. Check Git on the computer before trying again.")
        }
    }

    /** Sending a checklist invalidates this review even if the acknowledgement is lost. */
    suspend fun check(
        review: GitReport,
        message: AgentRequest.Send,
        ask: suspend (AgentRequest) -> Outcome<AgentReply>,
    ) {
        val old = current.value
        if (old.waiting || old.report != review) return
        val checking = old.copy(report = null, checkingWith = message.agent, waiting = true)
        if (!current.compareAndSet(old, checking)) return
        val result = withTimeoutOrNull(30_000) { ask(message) }
        val problem = when (result) {
            is Outcome.Ok -> null
            is Outcome.Failed -> result.message
            null -> "Check the session to see if the checklist arrived."
        }
        current.compareAndSet(checking, checking.copy(waiting = false, problem = problem))
    }
}
