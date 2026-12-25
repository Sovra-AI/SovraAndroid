/*
 * What the computer sends about workflows. The files are PROVISIONAL: written by hand from the
 * examples in SovraHarness `docs/remote-control.md`, "Workflows by message", before the
 * desktop's own tests wrote any. When those exist, copy them into a folder beside this one,
 * change [FOLDER] and delete the provisional folder. The tests read what a file holds from the
 * file, by the contract's own table of fixtures, so nothing else has to change.
 */
package ai.sovra.remote.protocol

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

object WorkflowFixtures {
    const val FOLDER = "workflows-provisional"

    /** One file for each act, and for each kind of answer. */
    val ACTS = listOf(
        "try", "run", "stop-run", "turn-on", "turn-off", "stop-everything", "let-run-again", "move-on", "approve-plan", "decline-plan",
        "answer-yes", "answer-no", "answer-choice", "answer-form", "answer-decision",
    )

    fun text(name: String): String =
        checkNotNull(WorkflowFixtures::class.java.getResource("/fixtures/$FOLDER/$name.json")) { "$name.json is missing from $FOLDER" }.readText()

    fun file(name: String): JsonObject = Json.parseToJsonElement(text(name)).jsonObject

    /** The value the computer answered with, whether the file holds the whole reply or only that. */
    fun answer(name: String): JsonObject = file(name).let { root ->
        if (root["status"] == JsonPrimitive("result")) root["value"]!!.jsonObject else root
    }

    /** What the phone asked or did, without the envelope around it. */
    fun operation(name: String): JsonObject = file("$name-request")["operation"]!!.jsonObject

    fun list() = checkNotNull(parseWorkflowList(answer("workflows-response")))
    fun workflow(name: String = "workflow-response") = checkNotNull(parseWorkflow(answer(name))?.value)
    fun runs() = checkNotNull(parseWorkflowRuns(answer("workflow-runs-response"))?.value)
    fun run(name: String = "workflow-run-response") = checkNotNull(parseWorkflowRun(answer(name))?.value)
    fun questions() = checkNotNull(parseWorkflowQuestions(answer("workflow-questions-response")))
    fun question() = checkNotNull(parseWorkflowQuestion(answer("workflow-question-response"))?.value)

    /** The same object with some of it changed: `edit(row, "on" to JsonPrimitive(false))`. */
    fun edit(row: JsonObject, vararg changes: Pair<String, JsonElement?>): JsonObject =
        JsonObject(changes.fold(row.toMap()) { all, (key, value) -> if (value == null) all - key else all + (key to value) })
}

/**
 * The workflows side of the in-memory desktop, answering from the fixtures. Each thing it
 * holds can be replaced while a test runs, which gives it a new `view`, as on the computer.
 */
class WorkflowsComputer(private val desktop: FakeDesktop) {
    private val held = mutableMapOf<String, JsonObject>()

    /** What it is asked, as `kind` or `kind:name`, with whether the phone named the view it holds. */
    val reads = mutableListOf<Pair<String, Boolean>>()
    val presses = mutableListOf<JsonObject>()

    /** Answers a press. The default says that it was done. */
    var onPress: (JsonObject) -> JsonObject = { done(it) }

    /** Turns the next press away with this error code, before anything is done. */
    var pressError: Pair<String, String>? = null

    /** Turns every read away with this error code. */
    var readError: String? = null

    init {
        put("workflows", WorkflowFixtures.answer("workflows-response"))
        put("workflow", WorkflowFixtures.answer("workflow-response"))
        put("workflow", WorkflowFixtures.answer("workflow-turn-on-response"))
        put("workflow_runs", WorkflowFixtures.answer("workflow-runs-response"))
        put("workflow_run", WorkflowFixtures.answer("workflow-run-response"))
        put("workflow_run", WorkflowFixtures.answer("workflow-try-response"))
        put("workflow_questions", WorkflowFixtures.answer("workflow-questions-response"))
        WorkflowFixtures.answer("workflow-questions-response")["questions"].let { rows ->
            for (row in rows as kotlinx.serialization.json.JsonArray) {
                val question = WorkflowFixtures.edit(row.jsonObject, "whole" to JsonPrimitive(true))
                // The contract's list leaves these out of a question that is not whole.
                val whole = if ("content" in question) question else WorkflowFixtures.edit(
                    question, "content" to JsonPrimitive("cf".repeat(32)), "about" to JsonNull, "answer" to JsonObject(mapOf("kind" to JsonPrimitive("yes_or_no"))),
                )
                put("workflow_question", JsonObject(mapOf("view" to JsonPrimitive(""), "question" to whole, "gone" to JsonNull)))
            }
        }
        desktop.features = setOf(WORKFLOWS_FEATURE)
        desktop.onWorkflow = ::press
    }

    /** The name in an answer that says what it is about. */
    private fun nameIn(kind: String, answer: JsonObject): String? = when (kind) {
        "workflow" -> (answer["workflow"] as? JsonObject)?.textField("id")
        "workflow_runs" -> answer.textField("id")
        "workflow_run" -> (answer["run"] as? JsonObject)?.textField("run")
        "workflow_question" -> (answer["question"] as? JsonObject)?.textField("question")
        else -> null
    }

    private fun nameAsked(query: JsonObject): String? = query.textField("id") ?: query.textField("run") ?: query.textField("question")

    private var views = 0

    fun put(kind: String, answer: JsonObject, name: String? = nameIn(kind, answer)) {
        views += 1
        held[listOfNotNull(kind, name).joinToString(":")] = WorkflowFixtures.edit(answer, "view" to JsonPrimitive("view-$views"))
    }

    /** Change what is held about one thing. */
    fun change(kind: String, name: String? = null, edit: (JsonObject) -> JsonObject) =
        put(kind, edit(checkNotNull(held[listOfNotNull(kind, name).joinToString(":")])), name)

    /** Null for a read that is not about workflows. */
    fun answer(query: JsonObject): JsonObject? {
        val kind = query.textField("kind")?.takeIf { it.startsWith("workflow") } ?: return null
        val name = nameAsked(query)
        val view = query.textField("view")
        reads += listOfNotNull(kind, name).joinToString(":") to (view != null)
        readError?.let { throw FakeDesktop.Refusal(it) }
        val key = when (kind) {
            "workflow" -> "workflow"
            "workflow_runs" -> "runs"
            "workflow_run" -> "run"
            else -> "question"
        }
        val answer = held[listOfNotNull(kind, name).joinToString(":")]
            ?: return JsonObject(mapOf("view" to JsonPrimitive("gone"), key to JsonNull, "gone" to JsonPrimitive("It is not there any more.")))
        if (query.textField("after") != null) return answer
        return if (view != null && view == answer.textField("view")) JsonObject(mapOf("unchanged" to JsonPrimitive(true), "view" to JsonPrimitive(view))) else answer
    }

    private fun press(operation: JsonObject): JsonObject {
        presses += operation
        pressError?.let { (code, words) ->
            pressError = null
            throw FakeDesktop.Refusal(code, words)
        }
        return onPress(operation)
    }

    companion object {
        fun done(operation: JsonObject, words: String = "It has started.", run: String? = null, again: Boolean = false): JsonObject = WorkflowFixtures.edit(
            WorkflowFixtures.answer("workflow-done-response"),
            "press" to operation["press"], "words" to JsonPrimitive(words), "run" to (run?.let(::JsonPrimitive) ?: JsonNull), "again" to JsonPrimitive(again),
        )

        fun refused(operation: JsonObject, kind: String, reason: String): JsonObject = WorkflowFixtures.edit(
            WorkflowFixtures.answer("workflow-refused-response"),
            "press" to operation["press"], "kind" to JsonPrimitive(kind), "reason" to JsonPrimitive(reason),
            "to_fix" to kotlinx.serialization.json.JsonArray(emptyList()),
        )
    }
}
