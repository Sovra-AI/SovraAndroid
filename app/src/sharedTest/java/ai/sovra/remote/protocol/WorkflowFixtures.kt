/*
 * What the computer sends about workflows, written by SovraHarness's own tests from its code
 * (`crates/sovra-core/src/remote_control/fixtures/`) and copied here unchanged into
 * `src/sharedTest/resources/fixtures/workflows/`. SovraHarness `docs/remote-control.md`,
 * "Fixtures", says what each file holds. What `send_chat` answers is written by the window's own
 * tests (`crates/sovra-ui/tests/fixtures/phone/chat-message-*.json`) and is in `fixtures/chat/`.
 * The tests read their expected words from the files, so a sentence that changes there needs new
 * copies here and nothing else.
 */
package ai.sovra.remote.protocol

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject

object WorkflowFixtures {
    const val FOLDER = "workflows"

    /** One file for each act, and for each kind of answer. */
    val ACTS = listOf(
        "try", "run", "stop-run", "turn-on", "turn-off", "stop-everything", "let-run-again", "move-on", "approve-plan", "decline-plan",
        "answer-yes", "answer-no", "answer-choice", "answer-form", "answer-decision",
    )

    /** The tries that ended before they had shown the whole workflow, one of each kind. */
    val ENDED_EARLY = listOf("workflow-try-nobody-answered-response", "workflow-try-said-no-response", "workflow-try-stopped-response")

    /** What the computer says became of a message, one of each kind. */
    const val WAITS_FOR_THE_REPLY = "chat-message-waits-for-the-reply"
    const val WAITS_FOR_AN_AI = "chat-message-waits-for-an-ai"
    const val NOT_SENT = "chat-message-not-sent"

    fun sent(name: String): JsonObject =
        Json.parseToJsonElement(checkNotNull(WorkflowFixtures::class.java.getResource("/fixtures/chat/$name.json")) { "$name.json is missing" }.readText()).jsonObject

    /** The words of such an example, whichever of the two fields they are in. */
    fun words(name: String): String = sent(name).let { checkNotNull(it.textField("told") ?: it.textField("notice")) }

    fun text(name: String): String =
        checkNotNull(WorkflowFixtures::class.java.getResource("/fixtures/$FOLDER/$name.json")) { "$name.json is missing from $FOLDER" }.readText()

    fun file(name: String): JsonObject = Json.parseToJsonElement(text(name)).jsonObject

    /** The value the computer answered with, whether the file holds the whole reply or only that. */
    fun answer(name: String): JsonObject = file(name).let { root ->
        if (root["status"] == JsonPrimitive("result")) root["value"]!!.jsonObject else root
    }

    /** What the phone asked or did, without the envelope around it. */
    fun operation(name: String): JsonObject = file("$name-request")["operation"]!!.jsonObject

    fun list(name: String = "workflows-response") = checkNotNull(parseWorkflowList(answer(name)))
    fun workflow(name: String = "workflow-response") = checkNotNull(parseWorkflow(answer(name))?.value)
    fun runs(name: String = "workflow-runs-response") = checkNotNull(parseWorkflowRuns(answer(name))?.value)
    fun run(name: String = "workflow-run-response") = checkNotNull(parseWorkflowRun(answer(name))?.value)
    fun questions() = checkNotNull(parseWorkflowQuestions(answer("workflow-questions-response")))
    fun question(name: String = "workflow-question-response") = checkNotNull(parseWorkflowQuestion(answer(name))?.value)

    /** The same object with some of it changed: `edit(row, "on" to JsonPrimitive(false))`. */
    fun edit(row: JsonObject, vararg changes: Pair<String, JsonElement?>): JsonObject =
        JsonObject(changes.fold(row.toMap()) { all, (key, value) -> if (value == null) all - key else all + (key to value) })
}

/**
 * The workflows side of the in-memory desktop, answering from the fixtures. The files were
 * written one by one and share names, so what they hold is given the names the list and the
 * page of runs use; nothing else in them is changed. Each thing held can be replaced while a
 * test runs, which gives it a new `view`, as on the computer.
 *
 * @param nowMs moves every time in the files to about this moment, for screens to be looked at.
 */
class WorkflowsComputer(private val desktop: FakeDesktop, private val nowMs: Long? = null) {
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
        val list = WorkflowFixtures.answer("workflows-response")
        val runs = WorkflowFixtures.answer("workflow-runs-response")
        val question = WorkflowFixtures.answer("workflow-question-response")
        put("workflows", list)
        for (row in (list["workflows"] as JsonArray).map { it.jsonObject }) {
            put("workflow", workflowOf(row, question["question"]!!.jsonObject["question"]!!))
            put("workflow_runs", WorkflowFixtures.edit(runs, "id" to row["id"], "name" to row["name"]))
        }
        val whole = WorkflowFixtures.answer("workflow-response")
        put("workflow", whole)
        put("workflow_runs", WorkflowFixtures.edit(runs, "id" to whole["workflow"]!!.jsonObject["id"]))
        put("workflow_runs", runs)
        val going = WorkflowFixtures.answer("workflow-run-response")
        put("workflow_run", going)
        named(WorkflowFixtures.answer("workflow-run-states-response"), JsonPrimitive(EVERY_STATE))
        for (tried in WorkflowFixtures.ENDED_EARLY + "workflow-try-response") put("workflow_run", WorkflowFixtures.answer(tried))
        // The try in the list of runs went through to its end and changed nothing.
        named(WorkflowFixtures.answer("workflow-try-worked-response"), (runs["runs"] as JsonArray).map { it.jsonObject }.first { it["simulated"] == JsonPrimitive(true) }["run"]!!)
        put("workflow_questions", WorkflowFixtures.answer("workflow-questions-response"))
        for (row in (WorkflowFixtures.answer("workflow-questions-response")["questions"] as JsonArray).map { it.jsonObject }) {
            // The list leaves these out of a question that is not whole. Read by itself it has them.
            val read = if ("content" in row) row else WorkflowFixtures.edit(
                row, "content" to JsonPrimitive("cf".repeat(32)), "about" to question["question"]!!.jsonObject["about"], "answer" to JsonObject(mapOf("kind" to JsonPrimitive("yes_or_no"))),
            )
            put("workflow_question", JsonObject(mapOf("question" to WorkflowFixtures.edit(read, "whole" to JsonPrimitive(true)), "gone" to JsonNull)))
        }
        put("workflow_question", question)
        // The run that is going asks about a step that did not work.
        val trouble = (WorkflowFixtures.answer("workflow-questions-response")["questions"] as JsonArray).map { it.jsonObject }.first { it["trouble"] != JsonNull }
        val run = going["run"]!!.jsonObject
        put("workflow_question", JsonObject(mapOf("question" to WorkflowFixtures.edit(trouble, "question" to (run["questions"] as JsonArray).single(), "run" to run["run"]), "gone" to JsonNull)))
        desktop.features = setOf(WORKFLOWS_FEATURE)
        desktop.onWorkflow = ::press
    }

    private fun named(answer: JsonObject, run: JsonElement) = put("workflow_run", WorkflowFixtures.edit(answer, "run" to WorkflowFixtures.edit(answer["run"]!!.jsonObject, "run" to run)))

    /** Turning this workflow on has a question first, in the words of the example that has one. */
    fun asksBeforeTurningOn(id: String) = editWorkflow(id, "turn_on" to WorkflowFixtures.answer("workflow-turn-on-response")["workflow"]!!.jsonObject["turn_on"]!!)

    /** This workflow cannot be tried from here, for this reason. */
    fun cannotBeTried(id: String, reason: String) = editWorkflow(
        id, "try" to JsonObject(mapOf("can" to JsonPrimitive(false), "reason" to JsonPrimitive(reason), "to_fix" to JsonArray(emptyList()))),
    )

    /** The version last turned on can no longer be read, as the example says it, whether the workflow is on or off. */
    fun cannotReadTheVersionInUse(id: String) {
        val example = WorkflowFixtures.answer("workflow-not-read-response")["workflow"]!!.jsonObject
        editWorkflow(id, *listOf("in_use", "can_now_do_more", "turn_on").map { it to example[it] }.toTypedArray())
    }

    /** One of the examples in place of this workflow, which keeps its own id and name. */
    fun holds(id: String, example: String) {
        val own = held["workflow:$id"]!!["workflow"]!!.jsonObject
        val answer = WorkflowFixtures.answer(example)
        put("workflow", WorkflowFixtures.edit(answer, "workflow" to WorkflowFixtures.edit(answer["workflow"]!!.jsonObject, "id" to own["id"], "name" to own["name"])))
    }

    /** A part of what this question is about cannot be read by this version of the app. */
    fun describesWhatCannotBeRead(question: String) = editQuestion(question) { row ->
        arrayOf("about" to WorkflowFixtures.edit(row["about"]!!.jsonObject, "places" to JsonArray(listOf(JsonPrimitive(7)))))
    }

    /** What this question is about names so many places that no phone shows them all at once. */
    fun describesAtLength(question: String, places: Int = 30) = editQuestion(question) { row ->
        val about = row["about"] as? JsonObject ?: WorkflowFixtures.answer("workflow-question-response")["question"]!!.jsonObject["about"]!!.jsonObject
        arrayOf("about" to WorkflowFixtures.edit(about, "places" to JsonArray((1..places).map { JsonPrimitive("Folder $it to move from: it can change things in \"/home/sam/Invoices/$it\".") })))
    }

    /** A step that cannot tell whether it happened also offers to go on as if it did. */
    fun offersToCarryOn(question: String) = editQuestion(question) { row ->
        val shape = row["answer"]!!.jsonObject
        val carryOn = json.parseToJsonElement("{\"choice\":\"carry_on\",\"label\":\"$CARRY_ON\"}")
        arrayOf("answer" to WorkflowFixtures.edit(shape, "choices" to JsonArray((shape["choices"] as JsonArray).toMutableList().apply { add(1, carryOn) })))
    }

    private fun editQuestion(id: String, changes: (JsonObject) -> Array<Pair<String, JsonElement?>>) = change("workflow_question", id) {
        val row = it["question"]!!.jsonObject
        WorkflowFixtures.edit(it, "question" to WorkflowFixtures.edit(row, *changes(row)))
    }

    private fun editWorkflow(id: String, vararg changes: Pair<String, JsonElement?>) =
        change("workflow", id) { WorkflowFixtures.edit(it, "workflow" to WorkflowFixtures.edit(it["workflow"]!!.jsonObject, *changes)) }

    /** One of the workflow files as the workflow a row of the list is about. */
    private fun workflowOf(row: JsonObject, question: JsonElement): JsonObject {
        val answer = WorkflowFixtures.answer(
            when ((row["next"] as? JsonObject)?.textField("kind")) {
                "finish" -> "workflow-response"
                "turn_on" -> "workflow-changed-response"
                // It has to be tried again: the last try did not show the whole of it.
                "try" -> "workflow-tried-early-response"
                else -> "workflow-on-response"
            },
        )
        val changes = listOfNotNull(
            "id" to row["id"], "name" to row["name"], "on" to row["on"], "changes_not_in_use" to row["changes_not_in_use"], "suggestions" to row["suggestions"],
            ("questions" to JsonArray(listOf(question))).takeIf { row["questions"] != JsonPrimitive(0) },
        )
        return WorkflowFixtures.edit(answer, "workflow" to WorkflowFixtures.edit(answer["workflow"]!!.jsonObject, *changes.toTypedArray()))
    }

    /** Every time in an answer, moved from when the files were written to [nowMs]. */
    private fun moved(value: JsonElement, key: String = ""): JsonElement = when {
        nowMs == null -> value
        value is JsonObject -> JsonObject(value.mapValues { (name, inner) -> moved(inner, name) })
        value is JsonArray -> JsonArray(value.map { moved(it) })
        key.endsWith("_ms") && value is JsonPrimitive && value != JsonNull -> JsonPrimitive(value.content.toLong() - WRITTEN_MS + nowMs)
        else -> value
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
        held[listOfNotNull(kind, name).joinToString(":")] = WorkflowFixtures.edit(moved(answer).jsonObject, "view" to JsonPrimitive("view-$views"))
    }

    /** Change what is held about one thing. */
    fun change(kind: String, name: String? = null, edit: (JsonObject) -> JsonObject) {
        val key = listOfNotNull(kind, name).joinToString(":")
        views += 1
        held[key] = WorkflowFixtures.edit(edit(checkNotNull(held[key])), "view" to JsonPrimitive("view-$views"))
    }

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
        /** The name given to the run that has one step in every state. */
        const val EVERY_STATE = "run-every-state"

        /** The computer's own label for this decision, which no example holds. */
        const val CARRY_ON = "It did happen: carry on"

        /** About when the times in the files are from. */
        private const val WRITTEN_MS = 1_765_350_010_000L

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
