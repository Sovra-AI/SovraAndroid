/*
 * What a phone asks about workflows (reads, safe to repeat) and what it may do with them
 * (acts, one for each press of the person). The forms are SovraHarness
 * `docs/remote-control.md`, "Workflows by message".
 *
 * An act names what the person was looking at: the hash of the workflow or the question, the
 * stop, the plan. It is never filled in with a newer one on the person's behalf.
 */
package ai.sovra.remote.protocol

import java.security.SecureRandom
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** Runs on one page; the desktop sends at most 50. */
const val RUNS_PAGE = 20
const val MAX_FORM_TEXT = 4000
const val MAX_ASSUMPTION = 500

/** One read, with how to understand its answer. [key] tells reads of different things apart. */
class WorkflowQuery<T : Any>(
    val key: String,
    private val kind: String,
    val parse: (JsonObject) -> T?,
    private val fields: JsonObjectBuilder.() -> Unit = {},
) {
    /** @param view the view held of the same thing, so an unchanged answer is a few bytes. */
    fun toJson(view: String? = null): JsonObject = buildJsonObject {
        put("kind", kind)
        fields()
        view?.let { put("view", it) }
    }
}

fun workflowListQuery() = WorkflowQuery("list", "workflows", ::parseWorkflowList)
fun workflowQuery(id: String) = WorkflowQuery("workflow:$id", "workflow", ::parseWorkflow) { put("id", id) }
fun workflowRunsQuery(id: String, after: String? = null, limit: Int = RUNS_PAGE) =
    WorkflowQuery("runs:${after.orEmpty()}:$id", "workflow_runs", ::parseWorkflowRuns) {
        put("id", id)
        after?.let { put("after", it) }
        put("limit", limit)
    }
fun workflowRunQuery(run: String) = WorkflowQuery("run:$run", "workflow_run", ::parseWorkflowRun) { put("run", run) }
fun workflowQuestionsQuery() = WorkflowQuery("questions", "workflow_questions", ::parseWorkflowQuestions)
fun workflowQuestionQuery(question: String) = WorkflowQuery("question:$question", "workflow_question", ::parseWorkflowQuestion) { put("question", question) }

/** What was put in one box of a form. A number is text, with a point and no separators. */
sealed interface FieldValue {
    val field: Long

    data class Text(override val field: Long, val text: String) : FieldValue
    data class Number(override val field: Long, val number: String) : FieldValue
    data class YesNo(override val field: Long, val yes: Boolean) : FieldValue

    fun toJson(): JsonObject = buildJsonObject {
        put("field", field)
        when (val value = this@FieldValue) {
            is Text -> put("text", value.text)
            is Number -> put("number", value.number)
            is YesNo -> put("yes", value.yes)
        }
    }

    companion object {
        fun fromJson(row: JsonObject): FieldValue? {
            val field = row.numberField("field") ?: return null
            return when {
                "text" in row -> row.textField("text")?.let { Text(field, it) }
                "number" in row -> row.textField("number")?.let { Number(field, it) }
                "yes" in row -> row.flag("yes")?.let { YesNo(field, it) }
                else -> null
            }
        }
    }
}

/** An answer. Options and boxes are named by their number, never by their words. */
sealed interface QuestionAnswer {
    data object Yes : QuestionAnswer
    data object No : QuestionAnswer
    data class Choice(val option: Long) : QuestionAnswer
    data class Form(val values: List<FieldValue>) : QuestionAnswer
    data class Decision(val choice: String) : QuestionAnswer

    fun toJson(): JsonObject = buildJsonObject {
        when (val answer = this@QuestionAnswer) {
            Yes -> put("kind", "yes")
            No -> put("kind", "no")
            is Choice -> { put("kind", "choice"); put("option", answer.option) }
            is Form -> { put("kind", "form"); put("values", JsonArray(answer.values.map(FieldValue::toJson))) }
            is Decision -> { put("kind", "decision"); put("choice", answer.choice) }
        }
    }

    companion object {
        fun fromJson(row: JsonObject): QuestionAnswer? = when (row.textField("kind")) {
            "yes" -> Yes
            "no" -> No
            "choice" -> row.numberField("option")?.let(::Choice)
            "form" -> (row["values"] as? JsonArray)?.map { (it as? JsonObject)?.let(FieldValue::fromJson) ?: return null }?.let(::Form)
            "decision" -> row.textField("choice")?.let(::Decision)
            else -> null
        }
    }
}

/** What the person made of one assumption of a plan. */
sealed interface AssumptionAs {
    data object ItWas : AssumptionAs
    data class Changed(val to: String) : AssumptionAs
    data object TakenOut : AssumptionAs

    fun toJson(): JsonObject = buildJsonObject {
        when (val assumption = this@AssumptionAs) {
            ItWas -> put("as", "it_was")
            is Changed -> { put("as", "changed"); put("to", assumption.to) }
            TakenOut -> put("as", "taken_out")
        }
    }

    companion object {
        fun fromJson(row: JsonObject): AssumptionAs? = when (row.textField("as")) {
            "it_was" -> ItWas
            "changed" -> row.textField("to")?.let(::Changed)
            "taken_out" -> TakenOut
            else -> null
        }
    }
}

/** One thing a press asks for. */
sealed interface WorkflowRequest {
    data class Try(val id: String, val seen: String) : WorkflowRequest
    data class Run(val id: String, val seen: String, val confirmed: Boolean = false) : WorkflowRequest
    data class StopRun(val run: String) : WorkflowRequest
    data class TurnOn(val id: String, val seen: String, val confirmed: Boolean = false) : WorkflowRequest
    data class TurnOff(val id: String) : WorkflowRequest
    data object StopEverything : WorkflowRequest
    data class LetRunAgain(val stop: String) : WorkflowRequest
    data class Answer(val question: String, val content: String, val answer: QuestionAnswer) : WorkflowRequest
    data class MoveOn(val question: String, val content: String) : WorkflowRequest
    data class ApprovePlan(val chat: String, val plan: String, val assumptions: List<AssumptionAs>) : WorkflowRequest
    data class DeclinePlan(val chat: String, val plan: String) : WorkflowRequest

    /**
     * What the press is about. Two presses about one subject are never on their way together,
     * so a question cannot be answered twice. Stopping and turning off are subjects of their
     * own: a start that waits for its answer never holds them back.
     */
    val subject: String
        get() = when (this) {
            is Try -> workflowSubject(id)
            is Run -> workflowSubject(id)
            is TurnOn -> workflowSubject(id)
            is TurnOff -> offSubject(id)
            is StopRun -> stopSubject(run)
            StopEverything -> STOP_EVERYTHING
            is LetRunAgain -> RUN_AGAIN
            is Answer -> questionSubject(question)
            is MoveOn -> questionSubject(question)
            is ApprovePlan -> planSubject(plan)
            is DeclinePlan -> planSubject(plan)
        }

    fun toJson(): JsonObject = buildJsonObject {
        when (val request = this@WorkflowRequest) {
            is Try -> { put("act", "try"); put("id", request.id); put("seen", request.seen) }
            is Run -> { put("act", "run"); put("id", request.id); put("seen", request.seen); put("confirmed", request.confirmed) }
            is StopRun -> { put("act", "stop_run"); put("run", request.run) }
            is TurnOn -> { put("act", "turn_on"); put("id", request.id); put("seen", request.seen); put("confirmed", request.confirmed) }
            is TurnOff -> { put("act", "turn_off"); put("id", request.id) }
            StopEverything -> put("act", "stop_everything")
            is LetRunAgain -> { put("act", "let_run_again"); put("stop", request.stop) }
            is Answer -> { put("act", "answer"); put("question", request.question); put("content", request.content); put("answer", request.answer.toJson()) }
            is MoveOn -> { put("act", "move_on"); put("question", request.question); put("content", request.content) }
            is ApprovePlan -> {
                put("act", "approve_plan"); put("chat", request.chat); put("plan", request.plan)
                put("assumptions", JsonArray(request.assumptions.map(AssumptionAs::toJson)))
            }
            is DeclinePlan -> { put("act", "decline_plan"); put("chat", request.chat); put("plan", request.plan) }
        }
    }

    companion object {
        const val STOP_EVERYTHING = "stop-everything"
        const val RUN_AGAIN = "run-again"
        fun workflowSubject(id: String) = "workflow:$id"
        fun offSubject(id: String) = "off:$id"
        fun stopSubject(run: String) = "stop:$run"
        fun questionSubject(question: String) = "question:$question"
        fun planSubject(plan: String) = "plan:$plan"

        /** Read back a press that was kept while the app was away. */
        fun fromJson(value: JsonElement?): WorkflowRequest? {
            val row = value as? JsonObject ?: return null
            fun text(key: String) = row.textField(key)?.takeIf(::isOpaqueName)
            val confirmed = row.flag("confirmed") == true
            return when (row.textField("act")) {
                "try" -> Try(text("id") ?: return null, text("seen") ?: return null)
                "run" -> Run(text("id") ?: return null, text("seen") ?: return null, confirmed)
                "stop_run" -> StopRun(text("run") ?: return null)
                "turn_on" -> TurnOn(text("id") ?: return null, text("seen") ?: return null, confirmed)
                "turn_off" -> TurnOff(text("id") ?: return null)
                "stop_everything" -> StopEverything
                "let_run_again" -> LetRunAgain(text("stop") ?: return null)
                "answer" -> Answer(
                    text("question") ?: return null, text("content") ?: return null,
                    (row["answer"] as? JsonObject)?.let(QuestionAnswer::fromJson) ?: return null,
                )
                "move_on" -> MoveOn(text("question") ?: return null, text("content") ?: return null)
                "approve_plan" -> ApprovePlan(
                    text("chat") ?: return null, text("plan") ?: return null,
                    (row["assumptions"] as? JsonArray)?.map { (it as? JsonObject)?.let(AssumptionAs::fromJson) ?: return null } ?: return null,
                )
                "decline_plan" -> DeclinePlan(text("chat") ?: return null, text("plan") ?: return null)
                else -> null
            }
        }
    }
}

private val PRESS = Regex("^[0-9a-f]{32}$")
fun isPress(value: String?): Boolean = value != null && PRESS.matches(value)

private val random = SecureRandom()

/** 16 random bytes in lower case, made when the person presses. */
fun newPress(): String = ByteArray(16).also(random::nextBytes).joinToString("") { "%02x".format(it) }

private val NUMBER = Regex("^-?[0-9]+(\\.[0-9]+)?$")

/** Digits with at most one point, as the computer wants it. */
fun isPlainNumber(text: String): Boolean = NUMBER.matches(text)

const val NUMBER_HINT = "Write digits only, with a point if you need one. For example 12.50"

/** An assumption changed by the person: one line of 1 to 500 characters. */
fun assumptionProblem(text: String): String? = when {
    text.isBlank() -> "Write what Sovra should assume, or take it out."
    text.any { it == '\n' || it == '\r' } -> "Keep it on one line."
    text.length > MAX_ASSUMPTION -> "Keep it under $MAX_ASSUMPTION letters."
    else -> null
}

/** What is wrong with what was put in one box, or null. */
fun fieldProblem(value: FieldValue): String? = when (value) {
    is FieldValue.Text -> if (value.text.isBlank()) "Fill in every box first." else if (value.text.length > MAX_FORM_TEXT) "Keep each answer under $MAX_FORM_TEXT letters." else null
    is FieldValue.Number -> if (isPlainNumber(value.number)) null else NUMBER_HINT
    is FieldValue.YesNo -> null
}

/** Null when the request may be sent. The screens do not offer what this refuses. */
fun validateWorkflowRequest(request: WorkflowRequest): String? = when (request) {
    is WorkflowRequest.Answer -> (request.answer as? QuestionAnswer.Form)?.values?.firstNotNullOfOrNull(::fieldProblem)
    is WorkflowRequest.ApprovePlan -> request.assumptions.firstNotNullOfOrNull { (it as? AssumptionAs.Changed)?.let { changed -> assumptionProblem(changed.to) } }
    else -> null
}

/** What is known after a press was sent. */
sealed interface PressResult {
    data class Answered(val outcome: WorkflowOutcome) : PressResult

    /** Nothing was done: it never left the phone, or the computer turned the request itself away. */
    data class NothingDone(val code: ErrorCode, val message: String, val windowClosed: Boolean = false) : PressResult

    /** It may have been done. Only the same press may be sent again, and only by the person. */
    data class NoAnswer(val message: String) : PressResult
}

/** Of an error that ended a press which left the phone: whether the contract says that nothing was done. */
internal fun pressFailed(failed: Outcome.Failed): PressResult = when {
    failed.code == ErrorCode.InvalidRequest || failed.code == ErrorCode.StaleSession || failed.code == ErrorCode.Busy ||
        failed.code == ErrorCode.Disabled && failed.windowClosed ->
        PressResult.NothingDone(failed.code, failed.message, failed.windowClosed)
    // Anything else does not say, so it counts as unanswered. The same press is safe either way.
    else -> PressResult.NoAnswer(failed.message)
}
