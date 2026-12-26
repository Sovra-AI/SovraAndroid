/*
 * The workflows of the paired computer as this phone last read them, and the presses about
 * them that are on their way. Holds no Android types, so it is tested against the in-memory
 * desktop.
 *
 * Reading: only what is on screen is read, every 2 seconds while something in it is going on
 * and every 15 seconds otherwise ([tick]). A read changes nothing and is repeated freely.
 *
 * Pressing: a press gets its name once, in [begin], and is sent once. When no answer came it
 * stays as [PressState.NoAnswer]: the thing it was about is read again, and only the person
 * can send it again ([again]), under the same name. Nothing here sends anything by itself.
 */
package ai.sovra.remote.data

import ai.sovra.remote.protocol.ErrorCode
import ai.sovra.remote.protocol.Found
import ai.sovra.remote.protocol.Outcome
import ai.sovra.remote.protocol.PressResult
import ai.sovra.remote.protocol.QuestionList
import ai.sovra.remote.protocol.RemoteClient
import ai.sovra.remote.protocol.Rows
import ai.sovra.remote.protocol.RunsState
import ai.sovra.remote.protocol.Workflow
import ai.sovra.remote.protocol.WorkflowList
import ai.sovra.remote.protocol.WorkflowOutcome
import ai.sovra.remote.protocol.WorkflowQuery
import ai.sovra.remote.protocol.WorkflowQuestion
import ai.sovra.remote.protocol.WorkflowRead
import ai.sovra.remote.protocol.WorkflowRequest
import ai.sovra.remote.protocol.WorkflowRun
import ai.sovra.remote.protocol.WorkflowRuns
import ai.sovra.remote.protocol.isOpaqueName
import ai.sovra.remote.protocol.isPress
import ai.sovra.remote.protocol.newPress
import ai.sovra.remote.protocol.textField
import ai.sovra.remote.protocol.workflowListQuery
import ai.sovra.remote.protocol.workflowQuery
import ai.sovra.remote.protocol.workflowQuestionQuery
import ai.sovra.remote.protocol.workflowQuestionsQuery
import ai.sovra.remote.protocol.workflowRunQuery
import ai.sovra.remote.protocol.workflowRunsQuery
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Where the person is among the workflows. Kept as text with the screen, so it outlives the app. */
sealed interface WorkflowPlace {
    data object All : WorkflowPlace
    data object Questions : WorkflowPlace
    data class One(val id: String) : WorkflowPlace
    data class Runs(val id: String) : WorkflowPlace
    data class Run(val run: String) : WorkflowPlace
    data class Question(val question: String) : WorkflowPlace

    fun save(): String = when (this) {
        All -> "all"
        Questions -> "questions"
        is One -> "one:$id"
        is Runs -> "runs:$id"
        is Run -> "run:$run"
        is Question -> "question:$question"
    }

    companion object {
        fun restore(text: String): WorkflowPlace? {
            val name = text.substringAfter(':', "")
            return when (text.substringBefore(':')) {
                "all" -> All
                "questions" -> Questions
                "one" -> One(name)
                "runs" -> Runs(name)
                "run" -> Run(name)
                "question" -> Question(name)
                else -> null
            }?.takeIf { it is All || it is Questions || isOpaqueName(name) }
        }
    }
}

/**
 * One thing read from the computer.
 *
 * @property gone it is not there any more, in Sovra's words.
 * @property problem why the last read did not work; [value] is then from before.
 * @property busy the computer is starting up or reading; it is asked again shortly.
 */
data class Seen<out T>(val value: T? = null, val view: String? = null, val gone: String? = null, val problem: String? = null, val busy: Boolean = false)

sealed interface PressState {
    /** On its way. Nothing else about the same thing is sent meanwhile. */
    data object Sending : PressState

    /** Nobody can say whether it was done. @property lookedAgain what it was about was read since. */
    data class NoAnswer(val lookedAgain: Boolean = false) : PressState
    data class Done(val outcome: WorkflowOutcome.Done) : PressState
    data class Refused(val outcome: WorkflowOutcome.Refused) : PressState

    /** It was not done, and pressing afresh is fine. */
    data class NothingDone(val code: ErrorCode, val message: String, val windowClosed: Boolean) : PressState
}

/** @property unanswered it was sent once before and nobody answered: it may have been done. */
data class Pressed(val press: String, val request: WorkflowRequest, val state: PressState, val unanswered: Boolean = false) {
    /** Changes when there is something new to say about it, and not when only the same is said again. */
    val news: String get() = press + when (state) {
        PressState.Sending -> ":sending"
        is PressState.NoAnswer -> ":no-answer"
        is PressState.Done -> ":done"
        is PressState.Refused -> ":refused"
        is PressState.NothingDone -> ":nothing-done"
    }
}

data class WorkflowsState(
    val list: Seen<WorkflowList> = Seen(),
    val workflows: Map<String, Seen<Workflow>> = emptyMap(),
    val runs: Map<String, Seen<WorkflowRuns>> = emptyMap(),
    val run: Map<String, Seen<WorkflowRun>> = emptyMap(),
    val questions: Seen<QuestionList> = Seen(),
    val question: Map<String, Seen<WorkflowQuestion>> = emptyMap(),
    /** Presses by what they are about. */
    val presses: Map<String, Pressed> = emptyMap(),
    /** Stops that only the person at the computer can end, as it said when this phone asked. */
    val endedThere: Set<String> = emptySet(),
    /** Workflows whose older runs are being read. */
    val readingOlder: Set<String> = emptySet(),
    /** Workflows that were built from a plan in the open chat while Sovra's helper is still writing there. */
    val fillingIn: Set<String> = emptySet(),
)

/** How many things of one kind are kept, so going back shows them at once. */
private const val KEPT = 24

private fun <T> Map<String, Seen<T>>.with(key: String, seen: Seen<T>): Map<String, Seen<T>> {
    val next = (this - key) + (key to seen)
    return if (next.size <= KEPT) next else next.entries.drop(next.size - KEPT).associate { it.key to it.value }
}

/**
 * A fresh first page over the pages already on screen. Older rows stay, so a list that was
 * read further down is not cut short under the person. When one of those rows was still going
 * on, its words would now be out of date, so only the fresh page is kept.
 */
internal fun mergeRuns(held: WorkflowRuns?, fresh: WorkflowRuns): WorkflowRuns {
    if (held == null || held.id != fresh.id) return fresh
    val names = fresh.runs.items.map { it.run }.toSet()
    val below = held.runs.items.filter { it.run !in names }
    val overlaps = held.runs.items.size > below.size
    // Only the one page was read, or nothing connects the two: the fresh page is all there is to say.
    if (held.runs.items.size <= fresh.runs.items.size || !overlaps || below.any { it.inProgress }) return fresh
    return fresh.copy(runs = Rows(fresh.runs.items + below, maxOf(held.runs.unreadable, fresh.runs.unreadable)), next = held.next, older = held.older)
}

class WorkflowCenter(private val now: () -> Long = System::currentTimeMillis, private val name: () -> String = ::newPress) {
    private val _state = MutableStateFlow(WorkflowsState())
    val state: StateFlow<WorkflowsState> = _state

    /** When each thing was last read, and a count that ends the wait for the next read. */
    private val readAt = mutableMapOf<String, Long>()
    private val nudge = MutableStateFlow(0)
    private var asked: RemoteClient? = null

    private fun meet(client: RemoteClient) {
        if (asked === client) return
        asked = client
        readAt.clear()
    }

    // -----------------------------------------------------------------------------------
    // Reading
    // -----------------------------------------------------------------------------------

    /** How one read went. [Lost]: the connection dropped or the computer was busy, so it is asked again soon. */
    private enum class Look { Read, Refused, Lost }

    /** One thing on screen: how it is kept, how it is read, and whether something in it is going on. */
    private class Part(val key: String, val going: (WorkflowsState) -> Boolean, val read: suspend WorkflowCenter.(RemoteClient) -> Look)

    private val list = Part("list", { it.list.busy || it.list.value?.let { list -> list.running > 0 || list.runs == RunsState.Starting } == true }) { client ->
        read(client, workflowListQuery(), _state.value.list) { seen -> _state.update { it.copy(list = seen) } }
    }
    private val questions = Part("questions", { it.questions.busy || it.questions.value?.questions?.isEmpty == false }) { client ->
        read(client, workflowQuestionsQuery(), _state.value.questions) { seen -> _state.update { it.copy(questions = seen) } }
    }

    private fun workflow(id: String) = Part("workflow:$id", { it.workflows[id]?.busy == true || id in it.fillingIn || it.isGoing(id) }) { client ->
        readFound(client, workflowQuery(id), _state.value.workflows[id]) { seen -> _state.update { it.copy(workflows = it.workflows.with(id, seen)) } }
    }

    private fun runs(id: String) = Part("runs:$id", { it.runs[id]?.busy == true || it.isGoing(id) }) { client ->
        readFound(client, workflowRunsQuery(id), _state.value.runs[id]) { seen ->
            _state.update { it.copy(runs = it.runs.with(id, seen.copy(value = seen.value?.let { fresh -> mergeRuns(it.runs[id]?.value, fresh) }))) }
        }
    }

    private fun run(run: String) = Part("run:$run", { it.run[run]?.let { seen -> seen.busy || seen.value?.inProgress == true } == true }) { client ->
        readFound(client, workflowRunQuery(run), _state.value.run[run]) { seen -> _state.update { it.copy(run = it.run.with(run, seen)) } }
    }

    /** A question belongs to a run that waits for it: it can be answered elsewhere at any moment. */
    private fun question(question: String) = Part("question:$question", { it.question[question]?.gone == null }) { client ->
        readFound(client, workflowQuestionQuery(question), _state.value.question[question]) { seen ->
            _state.update { it.copy(question = it.question.with(question, seen)) }
        }
    }

    private fun parts(place: WorkflowPlace): List<Part> = when (place) {
        WorkflowPlace.All -> listOf(list)
        WorkflowPlace.Questions -> listOf(questions)
        // The list also says whether every workflow is stopped, which a workflow's own page offers to end.
        is WorkflowPlace.One -> listOf(workflow(place.id), runs(place.id), list)
        is WorkflowPlace.Runs -> listOf(runs(place.id))
        is WorkflowPlace.Run -> listOf(run(place.run))
        // The number of the step that asks is in its run.
        is WorkflowPlace.Question -> listOfNotNull(question(place.question), _state.value.question[place.question]?.value?.let { run(it.run) })
    }

    /** Read what is due of what is on screen, and say how long to wait before the next look. */
    suspend fun tick(client: RemoteClient, places: Collection<WorkflowPlace>): Long {
        meet(client)
        for (part in places.flatMap(::parts).distinctBy { it.key }) {
            if (now() - (readAt[part.key] ?: Long.MIN_VALUE / 2) < waitFor(part)) continue
            readAt[part.key] = now()
            when (part.read(this, client)) {
                Look.Read -> looked(part.key)
                Look.Refused -> Unit
                Look.Lost -> readAt[part.key] = now() - (waitFor(part) - GOING_MS)
            }
        }
        // A question that was just read may have named a run to read beside it.
        val shown = places.flatMap(::parts).distinctBy { it.key }
        return shown.minOfOrNull { part -> waitFor(part) - (now() - (readAt[part.key] ?: 0)) }?.coerceIn(SOONEST_MS, STILL_MS) ?: STILL_MS
    }

    private fun waitFor(part: Part) = if (part.going(_state.value)) GOING_MS else STILL_MS

    /** Wait for the next look, or for a press that wants one now. */
    suspend fun rest(ms: Long) {
        val seen = nudge.value
        withTimeoutOrNull(ms) { nudge.first { it != seen } }
    }

    /** Everything on screen is due again. */
    fun lookAgain() {
        readAt.clear()
        nudge.update { it + 1 }
    }

    private suspend fun <T : Any> read(client: RemoteClient, query: WorkflowQuery<T>, held: Seen<T>, put: (Seen<T>) -> Unit): Look =
        when (val result = client.workflowRead(query, held.view.takeIf { held.value != null })) {
            is Outcome.Ok -> {
                if (asked === client) when (val read = result.value) {
                    WorkflowRead.Unchanged -> put(held.copy(problem = null, busy = false))
                    is WorkflowRead.Fresh -> put(Seen(read.value, read.view))
                }
                Look.Read
            }
            is Outcome.Failed -> {
                val seen = failed(result, held)
                if (asked === client) seen?.let(put)
                if (seen?.problem != null) Look.Refused else Look.Lost
            }
        }

    /** The same for something that can be gone. What it was is then not shown any more. */
    private suspend fun <T : Any> readFound(client: RemoteClient, query: WorkflowQuery<Found<T>>, held: Seen<T>?, put: (Seen<T>) -> Unit): Look {
        val before = held ?: Seen()
        return read(client, query, Seen(if (before.value != null || before.gone != null) Found(before.value, before.gone) else null, before.view, null, before.problem, before.busy)) { seen ->
            put(Seen(seen.value?.value, seen.view, seen.value?.gone, seen.problem, seen.busy))
        }
    }

    private fun <T> failed(result: Outcome.Failed, held: Seen<T>): Seen<T>? = when (result.code) {
        ErrorCode.Busy -> held.copy(busy = true, problem = null)
        ErrorCode.InvalidRequest, ErrorCode.StorageUnavailable -> held.copy(problem = result.message, busy = false)
        // The connection itself: the page around this one already says so.
        else -> null
    }

    /**
     * The person is on the way to the open questions. Which ones there were at an earlier visit
     * says nothing about who waits now, so they are read before any of them is shown.
     */
    fun forgetQuestions() {
        _state.update { it.copy(questions = Seen()) }
        readAt.remove(questions.key)
        nudge.update { it + 1 }
    }

    /** Sovra's helper is, or is no longer, filling in the steps of these. */
    fun fillingIn(workflows: Set<String>) {
        if (_state.value.fillingIn != workflows) _state.update { it.copy(fillingIn = workflows) }
    }

    /** The page of runs after the ones that are shown. */
    suspend fun older(client: RemoteClient, id: String) {
        meet(client)
        val shown = _state.value.runs[id]?.value ?: return
        val after = shown.next ?: return
        if (id in _state.value.readingOlder) return
        _state.update { it.copy(readingOlder = it.readingOlder + id) }
        try {
            val result = client.workflowRead(workflowRunsQuery(id, after))
            if (asked !== client) return
            val page = ((result as? Outcome.Ok)?.value as? WorkflowRead.Fresh)?.value?.value
            _state.update { state ->
                val seen = state.runs[id] ?: return@update state
                val held = seen.value
                // A fresh first page may have replaced the list meanwhile: this page then belongs nowhere.
                if (held == null || held.next != after) return@update state
                if (page == null) return@update state.copy(runs = state.runs.with(id, seen.copy(problem = (result as? Outcome.Failed)?.message ?: "Older runs cannot be shown right now.")))
                val names = held.runs.items.map { it.run }.toSet()
                val rows = Rows(held.runs.items + page.runs.items.filter { it.run !in names }, held.runs.unreadable + page.runs.unreadable)
                state.copy(runs = state.runs.with(id, seen.copy(value = held.copy(runs = rows, next = page.next, older = page.older), problem = null)))
            }
        } finally {
            _state.update { it.copy(readingOlder = it.readingOlder - id) }
        }
    }

    // -----------------------------------------------------------------------------------
    // Pressing
    // -----------------------------------------------------------------------------------

    /**
     * The person pressed. Null when a press about the same thing is still on its way: a second
     * tap is not a second press. The very same request after a lost answer is the same press,
     * so that what may have been done is not done twice.
     */
    fun begin(request: WorkflowRequest): Pressed? {
        val before = _state.value.presses[request.subject]
        if (before?.state == PressState.Sending) return null
        val same = before?.takeIf { it.state is PressState.NoAnswer && it.request == request }
        return start(Pressed(same?.press ?: name(), request, PressState.Sending, unanswered = same != null))
    }

    /** **Try again** after a lost answer: the same press with the same request, once what it was about was read. */
    fun again(subject: String): Pressed? {
        val before = _state.value.presses[subject] ?: return null
        if ((before.state as? PressState.NoAnswer)?.lookedAgain != true) return null
        return start(before.copy(state = PressState.Sending, unanswered = true))
    }

    private fun start(pressed: Pressed) = pressed.also { _state.update { state -> state.copy(presses = state.presses + (it.request.subject to it)) } }

    /** Send what [begin] or [again] gave, once. @param client null when there is no connection to send it over. */
    suspend fun send(client: RemoteClient?, pressed: Pressed) {
        val result = if (client == null) PressResult.NothingDone(ErrorCode.Unreachable, "Your computer is not reachable right now.")
        else {
            meet(client)
            client.workflow(pressed.press, pressed.request)
        }
        if (client != null && asked !== client) return // another computer since
        val state = when (result) {
            is PressResult.Answered -> when (val outcome = result.outcome) {
                is WorkflowOutcome.Done -> PressState.Done(outcome)
                is WorkflowOutcome.Refused -> PressState.Refused(outcome)
            }
            // Not sent, or turned away. If it was sent before without an answer, that is still not known.
            is PressResult.NothingDone -> if (pressed.unanswered) PressState.NoAnswer() else PressState.NothingDone(result.code, result.message, result.windowClosed)
            is PressResult.NoAnswer -> PressState.NoAnswer()
        }
        val ended = (pressed.request as? WorkflowRequest.LetRunAgain)?.stop?.takeIf { (state as? PressState.Refused)?.outcome?.kind == "stopped" }
        if (ended != null) _state.update { it.copy(endedThere = it.endedThere + ended) }
        _state.update { current ->
            if (current.presses[pressed.request.subject]?.press != pressed.press) current
            else current.copy(presses = current.presses + (pressed.request.subject to pressed.copy(state = state, unanswered = state is PressState.NoAnswer)))
        }
        lookAgain()
    }

    /** What came of it has been read, or the person leaves it. A press on its way stays. */
    fun dismiss(subject: String) = _state.update { state ->
        if (state.presses[subject]?.state == PressState.Sending) state else state.copy(presses = state.presses - subject)
    }

    /** Something was read: a press without an answer about it may now be tried again. */
    fun looked(part: String) = _state.update { state ->
        val waiting = state.presses.values.filter { it.state == PressState.NoAnswer(false) && about(it.request, part, state) }
        if (waiting.isEmpty()) state
        else state.copy(presses = state.presses + waiting.associate { it.request.subject to it.copy(state = PressState.NoAnswer(true)) })
    }

    private fun about(request: WorkflowRequest, part: String, state: WorkflowsState): Boolean = when (request) {
        is WorkflowRequest.Try -> part == "workflow:${request.id}"
        is WorkflowRequest.Run -> part == "workflow:${request.id}"
        is WorkflowRequest.TurnOn -> part == "workflow:${request.id}"
        is WorkflowRequest.TurnOff -> part == "workflow:${request.id}" || part == "list"
        is WorkflowRequest.StopRun -> part == "run:${request.run}" ||
            part.startsWith("runs:") && state.runs[part.removePrefix("runs:")]?.value?.runs?.items?.any { it.run == request.run } == true
        WorkflowRequest.StopEverything, is WorkflowRequest.LetRunAgain -> part == "list"
        is WorkflowRequest.Answer -> part == "question:${request.question}"
        is WorkflowRequest.MoveOn -> part == "question:${request.question}"
        is WorkflowRequest.ApprovePlan -> part == planPart(request.plan)
        is WorkflowRequest.DeclinePlan -> part == planPart(request.plan)
    }

    // -----------------------------------------------------------------------------------
    // Coming and going
    // -----------------------------------------------------------------------------------

    /**
     * Presses that nobody answered for, also those still on their way, as text to keep with
     * the screen while Android puts the app away. One whose answer never arrived because of
     * that can then still be tried again under its own name.
     */
    fun unanswered(): String = JsonArray(
        _state.value.presses.values.filter { it.state == PressState.Sending || it.state is PressState.NoAnswer }.map {
            buildJsonObject { put("press", it.press); put("request", it.request.toJson()) }
        },
    ).toString().takeIf { it.length <= MAX_KEPT_TEXT }.orEmpty()

    /** Bring them back. What this phone has learned since is not overwritten. */
    fun restoreUnanswered(text: String) {
        val rows = runCatching { Json.parseToJsonElement(text) as? JsonArray }.getOrNull().orEmpty()
        val back = rows.mapNotNull { row ->
            val press = (row as? JsonObject)?.textField("press")?.takeIf(::isPress) ?: return@mapNotNull null
            WorkflowRequest.fromJson(row["request"])?.let { Pressed(press, it, PressState.NoAnswer(), unanswered = true) }
        }
        _state.update { it.copy(presses = back.associateBy { pressed -> pressed.request.subject } + it.presses) }
    }

    /** Another computer, or none. */
    fun reset() {
        asked = null
        readAt.clear()
        _state.value = WorkflowsState()
    }

    companion object {
        /** While something in progress is on screen, and for anything else on it. */
        const val GOING_MS = 2_000L
        const val STILL_MS = 15_000L
        private const val SOONEST_MS = 200L

        /** Saved with the screen, which Android keeps small. */
        private const val MAX_KEPT_TEXT = 64 * 1024

        fun planPart(plan: String) = "plan:$plan"
    }
}

/** A run or a try of this workflow is going on, as far as this phone knows. */
private fun WorkflowsState.isGoing(id: String): Boolean =
    runs[id]?.value?.runs?.items?.any { it.inProgress } == true || list.value?.workflows?.items?.firstOrNull { it.id == id }?.let { it.running > 0 } == true
