/*
 * The computer's workflows, their runs and their open questions, as SovraHarness
 * `docs/remote-control.md` ("Workflows by message") sends them. Reading only: what a phone
 * may ask for is in `WorkflowRequests.kt`.
 *
 * Whose words a text is stays in its type. A `String` is Sovra's own sentence. [Quoted] is
 * somebody else's (whoever wrote the workflow, an AI model, a file) and is never drawn as
 * Sovra's. A field that arrives in the other shape is not converted: it cannot be read.
 *
 * A row that cannot be read is left out by itself and counted ([Rows]), and never costs the
 * rest of the page. What a person decides by (what a yes does, what a workflow can do) is the
 * exception: when part of that cannot be read, nothing may be pressed.
 */
package ai.sovra.remote.protocol

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** In `features` of the computer's Hello reply when it answers everything here. */
const val WORKFLOWS_FEATURE = "workflows"

/** Shown, and nothing sent, on a computer without [WORKFLOWS_FEATURE]. */
const val UPDATE_FOR_WORKFLOWS = "Update Sovra on your computer to use Workflows."

/** Names of things are opaque and at most this long. */
private const val MAX_NAME_BYTES = 256

/** Somebody else's words. [cut]: it was too long, and ends in "…". */
data class Quoted(val text: String, val cut: Boolean = false)

/** The rows that could be read, and how many could not. */
data class Rows<out T>(val items: List<T>, val unreadable: Int = 0) {
    val isEmpty: Boolean get() = items.isEmpty() && unreadable == 0
}

/** Sovra's words with their kind. The kind may be one this version does not know; the words are always shown. */
data class KindOfWords(val kind: String, val text: String)

// ---------------------------------------------------------------------------------------
// The list
// ---------------------------------------------------------------------------------------

data class WorkflowLastRun(
    val run: String, val words: String, val startedAtMs: Long?, val endedAtMs: Long?,
    val inProgress: Boolean, val simulated: Boolean,
)

data class WorkflowRow(
    val id: String,
    val name: Quoted,
    val on: Boolean,
    /** What is left to do before it is in use as it is ("Ready to try"); null when it is on and unchanged. */
    val next: KindOfWords?,
    val changesNotInUse: Boolean,
    val suggestionWaiting: Boolean,
    val questions: Long,
    val running: Long,
    val lastRun: WorkflowLastRun?,
    /** Why it cannot be opened. Then only turning it off is offered. */
    val problem: String?,
    /** When it starts by itself next, in Sovra's words; null when there is nothing to say about that. */
    val nextStart: String?,
)

/** @property stop what `let_run_again` names; null when it cannot be read, and then only the computer can. */
data class WorkflowsStopped(val stop: String?, val words: String)

/** Whether this computer can run workflows now. Anything unknown counts as [Unavailable]. */
enum class RunsState { Ready, Starting, Unavailable }

data class WorkflowList(
    val workflows: Rows<WorkflowRow>,
    val running: Long,
    val questions: Long,
    val stopped: WorkflowsStopped?,
    val runs: RunsState,
    /** Sovra's words for why it cannot run them yet, or at all. */
    val runsWords: String?,
)

// ---------------------------------------------------------------------------------------
// One workflow
// ---------------------------------------------------------------------------------------

/** The **If** a step stands in, and which of its two lists. */
data class StepUnder(val step: String, val part: String, val words: String)

data class WorkflowMark(val mark: String, val words: String)

data class WorkflowStart(val text: String, val byItself: Boolean, val cut: Boolean)

data class WorkflowStep(
    val step: String, val number: String, val depth: Int, val under: StepUnder?,
    val text: String, val cut: Boolean, val marks: Rows<WorkflowMark>, val notes: Rows<KindOfWords>,
)

/** What this can do. Never cut: a line that cannot be read is counted, and stops a press. */
data class WorkflowCanDo(val reads: Rows<String>, val changes: Rows<String>, val sends: Rows<String>, val asks: Rows<String>) {
    val whole: Boolean get() = listOf(reads, changes, sends, asks).all { it.unreadable == 0 }
}

/** One line of how another version reads. [number] is null for a line that is no step. */
data class WorkflowLine(val number: String?, val depth: Int, val text: String, val cut: Boolean)

/**
 * The version last turned on. It stays after turning off.
 *
 * @property lines how it reads, when it is another version than the one shown; null when it is the same.
 * @property notRead why it cannot be read. Then nobody knows what is new in the one shown.
 */
data class WorkflowInUse(val hash: String, val words: String, val atMs: Long?, val lines: Rows<WorkflowLine>?, val notRead: String?)

/**
 * How a try ended. Only [DidNotWork] is a failure. One that [EndedEarly] did what the workflow
 * says and has nothing to fix, but did not show the whole of it. [Unknown]: it cannot be read.
 */
enum class TryEnd { Worked, DidNotWork, EndedEarly, Unknown }

/**
 * The last try of the workflow exactly as it is here.
 *
 * @property words why it ended early, and what to do. @property problem the first thing that is wrong.
 */
data class WorkflowTried(val end: TryEnd, val words: String?, val problem: String?, val atMs: Long?)

/** Whether a button may be pressed now, and what to say or ask when it is. */
data class MayPress(val can: Boolean, val reasons: List<KindOfWords>, val toFix: List<String>, val ask: String?)

data class Workflow(
    val id: String,
    val name: Quoted,
    val description: Quoted?,
    /** The workflow exactly as it is here. What a press says the person was looking at. */
    val hash: String,
    val on: Boolean,
    val inUse: WorkflowInUse?,
    val changesNotInUse: Boolean,
    val helperBuilt: Boolean,
    val suggestions: Long,
    val start: WorkflowStart,
    val steps: Rows<WorkflowStep>,
    val notes: Rows<KindOfWords>,
    /** Notes the computer left out, of the steps and of the whole. */
    val moreNotes: Long,
    /** Null when it cannot be read: then nothing may be turned on or run from here. */
    val canDo: WorkflowCanDo?,
    val canNowDoMore: Rows<String>,
    val tried: WorkflowTried?,
    val tryIt: MayPress,
    val run: MayPress,
    val turnOn: MayPress,
    val questions: List<String>,
    /** When it starts by itself next, in Sovra's words; null when there is nothing to say about that. */
    val nextStart: String?,
)

// ---------------------------------------------------------------------------------------
// Runs
// ---------------------------------------------------------------------------------------

/** @property startedAtMs for a run that waits its turn, when it was asked for. */
data class WorkflowRunRow(
    val run: String, val words: String, val started: String?, val startedAtMs: Long?, val endedAtMs: Long?,
    val inProgress: Boolean, val waitingItsTurn: Boolean, val questions: Long, val simulated: Boolean,
)

/** @property atMs when it was due. [why] can speak of it as "this time", so it is always shown with it. */
data class NotStarted(val atMs: Long, val why: String)

data class WorkflowRuns(
    val id: String, val name: Quoted?, val runs: Rows<WorkflowRunRow>,
    /** Sent as `after` for the page that follows; null when nothing is older. */
    val next: String?, val older: Long, val notStarted: Rows<NotStarted>,
)

/** [value] is Sovra's text. A word in it that is somebody else's stands in quotes already. */
data class WouldGive(val name: String, val value: String?, val comesFrom: String?)

/** What a try shows of a step it did not do. */
data class Would(
    val kind: String, val text: String, val because: String?, val assuming: Rows<String>, val given: Rows<WouldGive>,
    /** What would put the change back, to read only. Sovra cannot do it: never a button. */
    val wayBack: String?,
    val covers: String?, val marks: Rows<WorkflowMark>, val cut: Boolean,
)

data class RunStep(
    val step: String, val number: String, val depth: Int, val under: StepUnder?, val text: String, val cut: Boolean,
    val state: String, val words: String, val why: String?, val tries: Long,
    val startedAtMs: Long?, val endedAtMs: Long?, val would: Would?,
)

/** @property words that it ended early, why, and what to do. It stands nowhere else in the answer. */
data class TryResult(val end: TryEnd, val words: String?, val problems: Rows<String>, val notChecked: Rows<KindOfWords>)

/** [name] can be empty when Sovra no longer has the version, and [workflow] and [started] are null when it can no longer read how it began. */
data class WorkflowRun(
    val run: String, val workflow: String?, val name: Quoted, val sameAsNow: Boolean, val simulated: Boolean,
    val words: String, val started: String?, val startedAtMs: Long?, val endedAtMs: Long?,
    val inProgress: Boolean, val waitingItsTurn: Boolean, val trouble: String?,
    val steps: Rows<RunStep>, val questions: List<String>, val tryResult: TryResult?,
)

// ---------------------------------------------------------------------------------------
// Questions
// ---------------------------------------------------------------------------------------

/** Sovra's own description of the action a question is about. All of it is shown before an answer. */
data class QuestionAbout(val text: String, val places: List<String>, val cannotBeUndone: Boolean, val leavesThisComputer: Boolean)

data class QuestionOption(val option: Long, val label: Quoted)

enum class FieldType(val wire: String) { Text("text"), Number("number"), YesNo("yes_no") }

data class QuestionField(val field: Long, val label: Quoted, val type: FieldType)

data class DecisionChoice(val choice: String, val label: String) {
    /** It only ends the run, as a no does. The others let the workflow go on. */
    val stops: Boolean get() = choice == "leave_it"
}

/** What to draw for an answer. */
sealed interface AnswerShape {
    data object YesOrNo : AnswerShape
    data class Choice(val options: Rows<QuestionOption>) : AnswerShape
    data class Form(val fields: List<QuestionField>) : AnswerShape
    data class Decision(val choices: List<DecisionChoice>) : AnswerShape

    /** A kind, a type or a choice this version does not know: "Answer this on your computer." */
    data object OnTheComputer : AnswerShape
}

data class WorkflowQuestion(
    val question: String,
    /** False: this is only the start of it. It is read by itself before it is answered. */
    val whole: Boolean,
    /** The hash of the question. An answer names it. */
    val content: String?,
    val run: String, val name: Quoted,
    /** The step that asks. Its number is the one the run's steps give it. */
    val step: String?,
    val simulated: Boolean,
    /** Exactly one of the two: the workflow's own question, or what went wrong in Sovra's words. */
    val asks: Quoted?, val trouble: String?,
    val about: QuestionAbout?,
    /** There is a description of what it does, and this version cannot show all of it. Then it can only be stopped from here. */
    val aboutUnreadable: Boolean,
    val answer: AnswerShape?,
    val youMayAnswer: Boolean, val whoMayAnswer: String,
    val expiresAtMs: Long?,
    /** What happens when it runs out of time, and who is asked next. */
    val then: KindOfWords?,
    /** The chat this question stands in, from beside the question; null for a try or when absent. */
    val chat: String? = null,
) {
    /** Its buttons can be drawn, all of them, and may be shown to whoever may answer. */
    val answerable: Boolean
        get() = whole && content != null && answer != null && answer != AnswerShape.OnTheComputer

    /** The step went wrong, and it is known that it did. Where going on as if it was done is offered too, nobody knows. */
    val didNotWork: Boolean
        get() = trouble != null && answer is AnswerShape.Decision && answer.choices.none { it.choice == "carry_on" }
}

data class QuestionList(val questions: Rows<WorkflowQuestion>, val more: Long)

// ---------------------------------------------------------------------------------------
// The plan in a chat
// ---------------------------------------------------------------------------------------

data class WorkflowPlan(
    val plan: String, val lines: Rows<Quoted>, val assumptions: Rows<Quoted>,
    val standing: KindOfWords, val workflow: String?, val canAnswer: Boolean,
) {
    /** An approval names every assumption in order, so one that cannot be read stops it. */
    val whole: Boolean get() = lines.unreadable == 0 && assumptions.unreadable == 0

    /** Where it stands may still change, so its message is read again. */
    val open: Boolean get() = canAnswer || standing.kind == "waiting" || standing.kind == "approved"

    /** It was approved and its workflow is not made yet. */
    val approved: Boolean get() = standing.kind == "approved"

    /** Sovra no longer keeps it. */
    val forgotten: Boolean get() = standing.kind == "forgotten"
}

/** @property reply what the helper said, shown in place of the message's text, which repeats the plan. */
data class MessagePlans(val reply: String, val plans: Rows<WorkflowPlan>)

// ---------------------------------------------------------------------------------------
// Reading
// ---------------------------------------------------------------------------------------

/** What this version cannot read. Caught where a row or a page is read, and never leaves this file. */
private class Unreadable : Exception() {
    override fun fillInStackTrace(): Throwable = this
}

private inline fun <T> readable(read: () -> T): T? = try {
    read()
} catch (_: Unreadable) {
    null
}

private fun JsonObject.has(key: String) = get(key).let { it != null && it != JsonNull }
private fun JsonObject.inner(key: String): JsonObject = get(key) as? JsonObject ?: throw Unreadable()

/** Sovra's own words. An object here is somebody else's, and is never taken for them. */
private fun JsonObject.words(key: String): String = textField(key) ?: throw Unreadable()
private fun JsonObject.wordsOrNull(key: String): String? = if (has(key)) words(key) else null
private fun JsonObject.truth(key: String): Boolean = flag(key) ?: throw Unreadable()
private fun JsonObject.count(key: String): Long = numberField(key)?.takeIf { it >= 0 } ?: throw Unreadable()
private fun JsonObject.timeOrNull(key: String): Long? = if (has(key)) numberField(key) else null
private fun JsonObject.thing(key: String): String = textField(key)?.takeIf(::isOpaqueName) ?: throw Unreadable()
private fun JsonObject.thingOrNull(key: String): String? = if (has(key)) thing(key) else null
private fun JsonObject.hash(key: String): String = textField(key)?.takeIf(::isHex32) ?: throw Unreadable()

/** A name the computer gave to something: sent back as it is, never taken apart. */
internal fun isOpaqueName(value: String) = value.isNotEmpty() && utf8Length(value) <= MAX_NAME_BYTES

private fun quoted(value: JsonElement?): Quoted {
    val row = value as? JsonObject ?: throw Unreadable()
    return Quoted(row.textField("quoted") ?: throw Unreadable(), row.flag("cut") == true)
}

private fun JsonObject.quotedOrNull(key: String): Quoted? = if (has(key)) quoted(get(key)) else null

private fun <T : Any> rows(list: JsonElement?, read: (JsonElement) -> T): Rows<T> {
    val items = (list as? JsonArray ?: throw Unreadable()).map { row -> readable { read(row) } }
    return Rows(items.filterNotNull(), items.count { it == null })
}

private fun <T : Any> JsonObject.rows(key: String, read: (JsonObject) -> T): Rows<T> =
    rows(get(key)) { read(it as? JsonObject ?: throw Unreadable()) }

/**
 * Rows that each have a name of their own, by which the phone tells them apart and presses. One
 * whose name was there already is counted with those that cannot be read: nobody can say which
 * of the two a press would be about.
 */
private fun <T> Rows<T>.named(name: (T) -> Any): Rows<T> {
    val own = items.distinctBy(name)
    return Rows(own, unreadable + items.size - own.size)
}

private fun sentence(value: JsonElement): String =
    (value as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() } ?: throw Unreadable()

private fun JsonObject.sentences(key: String): Rows<String> = rows(get(key), ::sentence)

/** Names of questions, or things to fix: what cannot be read is only left out. */
private fun JsonObject.texts(key: String): List<String> =
    (get(key) as? JsonArray).orEmpty().mapNotNull { readable { sentence(it) } }

private fun kindOfWords(row: JsonObject) = KindOfWords(row.textField("kind").orEmpty(), row.words("text"))

/** The same, where the contract calls the sentence `words`. */
private fun standing(row: JsonObject) = KindOfWords(row.textField("kind").orEmpty(), row.words("words"))
private fun mark(row: JsonObject) = WorkflowMark(row.textField("mark").orEmpty(), row.words("words"))

private fun under(row: JsonObject): StepUnder? =
    if (row.has("under")) row.inner("under").let { StepUnder(it.thing("step"), it.words("part"), it.words("words")) } else null

private fun JsonObject.depth(): Int = count("depth").coerceAtMost(64).toInt()

/** How the last run went is only shown: one that cannot be read does not cost the row. */
private fun lastRun(row: JsonObject): WorkflowLastRun? = readable {
    row.inner("last_run").let { run ->
        WorkflowLastRun(
            run.thing("run"), run.words("words"), run.timeOrNull("started_at_ms"), run.timeOrNull("ended_at_ms"),
            run.truth("in_progress"), run.truth("simulated"),
        )
    }
}

private fun workflowRow(row: JsonObject) = WorkflowRow(
    id = row.thing("id"), name = quoted(row["name"]), on = row.truth("on"),
    next = if (row.has("next")) standing(row.inner("next")) else null,
    changesNotInUse = row.truth("changes_not_in_use"), suggestionWaiting = row.count("suggestions") > 0,
    questions = row.count("questions"), running = row.count("running"), lastRun = lastRun(row), problem = row.wordsOrNull("problem"),
    nextStart = row.wordsOrNull("next_start"),
)

fun parseWorkflowList(root: JsonObject): WorkflowList? = readable {
    val overall = root.inner("overall")
    val runs = root["runs"] as? JsonObject
    WorkflowList(
        workflows = root.rows("workflows", ::workflowRow).named { it.id },
        running = overall.count("running"),
        questions = overall.count("questions"),
        // Being stopped is never left out because its row is odd: without the name of the stop
        // the phone says it, and letting them run again is left to the computer.
        stopped = if (!overall.has("stopped")) null else (overall["stopped"] as? JsonObject).let { stopped ->
            WorkflowsStopped(stopped?.textField("stop")?.takeIf(::isOpaqueName), stopped?.textField("words") ?: "Every workflow is stopped.")
        },
        runs = when (runs?.textField("state")) {
            "ready" -> RunsState.Ready
            "starting" -> RunsState.Starting
            else -> RunsState.Unavailable
        },
        runsWords = runs?.textField("words"),
    )
}

private fun canDo(row: JsonObject): WorkflowCanDo? = readable {
    row.inner("can_do").let { WorkflowCanDo(it.sentences("reads"), it.sentences("changes"), it.sentences("sends"), it.sentences("asks")) }
}

/** `try` and `run` give one reason, `turn_on` a list with kinds. A button that cannot be read is unavailable. */
private fun mayPress(row: JsonObject, key: String): MayPress = readable {
    val may = row.inner(key)
    val reasons = if (may.has("reasons")) may.rows("reasons", ::kindOfWords).items
    else listOfNotNull(may.wordsOrNull("reason")?.let { KindOfWords("", it) })
    MayPress(may.truth("can"), reasons, may.texts("to_fix"), may.wordsOrNull("ask"))
} ?: MayPress(false, listOf(KindOfWords("", "Do this on your computer.")), emptyList(), null)

/** What cannot be read of it is counted or said: it is never taken for the version that is shown. */
private fun inUse(row: JsonObject) = WorkflowInUse(
    row.hash("hash"), row.words("words"), row.timeOrNull("at_ms"),
    lines = if (!row.has("lines")) null else readable {
        row.rows("lines") { WorkflowLine(it.wordsOrNull("number"), it.depth(), it.words("text"), it.flag("cut") == true) }
    } ?: Rows(emptyList(), 1),
    notRead = if (row.has("not_read")) row.textField("not_read") ?: "Look at that version on your computer." else null,
)

/** @param faults something is said to be wrong, which decides for a kind this version does not know. */
private fun tryEnd(row: JsonObject, faults: Boolean): TryEnd {
    val worked = row.truth("worked")
    return when (row.textField("kind")) {
        "worked" -> if (worked) TryEnd.Worked else TryEnd.Unknown
        "did_not_work" -> TryEnd.DidNotWork
        "nobody_answered", "said_no", "stopped" -> TryEnd.EndedEarly
        else -> if (faults) TryEnd.DidNotWork else TryEnd.EndedEarly
    }
}

/** One that cannot be read is said to be there: it is never taken for a workflow nobody tried. */
private fun tried(row: JsonObject): WorkflowTried? = if (!row.has("tried")) null else readable {
    row.inner("tried").let { WorkflowTried(tryEnd(it, it.has("problem")), it.wordsOrNull("words"), it.wordsOrNull("problem"), it.timeOrNull("at_ms")) }
} ?: WorkflowTried(TryEnd.Unknown, null, null, null)

private fun workflow(row: JsonObject) = Workflow(
    id = row.thing("id"), name = quoted(row["name"]), description = row.quotedOrNull("description"), hash = row.hash("hash"),
    on = row.truth("on"),
    inUse = readable { inUse(row.inner("in_use")) },
    changesNotInUse = row.truth("changes_not_in_use"), helperBuilt = row.truth("helper_built"), suggestions = row.count("suggestions"),
    start = row.inner("when").let { WorkflowStart(it.words("text"), it.flag("at_a_time") == true, it.flag("cut") == true) },
    steps = row.rows("steps") { step ->
        WorkflowStep(
            step.thing("step"), step.words("number"), step.depth(), under(step), step.words("text"), step.flag("cut") == true,
            step.rows("marks", ::mark), step.rows("notes", ::kindOfWords),
        )
    }.named { it.step },
    notes = row.rows("notes", ::kindOfWords), moreNotes = row.count("more_notes"),
    canDo = canDo(row), canNowDoMore = row.sentences("can_now_do_more"),
    tried = tried(row),
    tryIt = mayPress(row, "try"), run = mayPress(row, "run"), turnOn = mayPress(row, "turn_on"),
    questions = row.texts("questions").filter(::isOpaqueName), nextStart = row.wordsOrNull("next_start"),
)

/** What was read, or the sentence that says why it is not there any more. Never both. */
data class Found<out T>(val value: T?, val gone: String?)

/** What is under [key], or why it is gone. Null when neither can be read. */
private fun <T : Any> found(root: JsonObject, key: String, read: () -> T): Found<T>? =
    if (root.has(key)) readable(read)?.let { Found(it, null) } else root.textField("gone")?.let { Found(null, it) }

fun parseWorkflow(root: JsonObject): Found<Workflow>? = found(root, "workflow") { workflow(root.inner("workflow")) }

fun parseWorkflowRuns(root: JsonObject): Found<WorkflowRuns>? = found(root, "runs") {
    WorkflowRuns(
        id = root.thing("id"), name = root.quotedOrNull("name"),
        runs = root.rows("runs") { run ->
            WorkflowRunRow(
                run.thing("run"), run.words("words"), run.wordsOrNull("started"), run.timeOrNull("started_at_ms"), run.timeOrNull("ended_at_ms"),
                run.truth("in_progress"), run.truth("waiting_its_turn"), run.count("questions"), run.truth("simulated"),
            )
        }.named { it.run },
        next = root.thingOrNull("next"), older = root.numberField("older")?.coerceAtLeast(0) ?: 0,
        notStarted = root.rows("not_started") { NotStarted(it.count("at_ms"), it.words("why")) },
    )
}

private fun would(row: JsonObject) = Would(
    kind = row.textField("kind").orEmpty(), text = row.words("text"), because = row.wordsOrNull("because"),
    assuming = row.sentences("assuming"),
    given = row.rows("given") { WouldGive(it.words("name"), it.wordsOrNull("value"), it.wordsOrNull("comes_from")) },
    wayBack = row.wordsOrNull("put_back"), covers = row.wordsOrNull("covers"),
    marks = row.rows("marks", ::mark), cut = row.flag("cut") == true,
)

private fun runStep(row: JsonObject) = RunStep(
    row.thing("step"), row.words("number"), row.depth(), under(row), row.words("text"), row.flag("cut") == true,
    state = row.words("state"), words = row.words("words"), why = row.wordsOrNull("why"), tries = row.numberField("tries") ?: 0,
    startedAtMs = row.timeOrNull("started_at_ms"), endedAtMs = row.timeOrNull("ended_at_ms"),
    would = if (row.has("would")) would(row.inner("would")) else null,
)

private fun tryResult(row: JsonObject): TryResult {
    val problems = row.sentences("problems")
    return TryResult(tryEnd(row, !problems.isEmpty), row.wordsOrNull("words"), problems, row.rows("not_checked", ::kindOfWords))
}

fun parseWorkflowRun(root: JsonObject): Found<WorkflowRun>? = found(root, "run") {
    val row = root.inner("run")
    WorkflowRun(
        row.thing("run"), row.thingOrNull("workflow"), quoted(row["name"]), row.truth("same_as_now"), row.truth("simulated"),
        row.words("words"), row.wordsOrNull("started"), row.timeOrNull("started_at_ms"), row.timeOrNull("ended_at_ms"),
        row.truth("in_progress"), row.truth("waiting_its_turn"), row.wordsOrNull("trouble"),
        row.rows("steps", ::runStep).named { it.step }, row.texts("questions").filter(::isOpaqueName),
        // What a try could not check is always shown, so a result that cannot be read costs the page.
        if (row.has("try_result")) tryResult(row.inner("try_result")) else null,
    )
}

private val DECISIONS = setOf("try_again", "carry_on", "leave_it")

private fun answerShape(value: JsonElement?): AnswerShape = readable {
    val row = value as? JsonObject ?: throw Unreadable()
    // Every box is needed and every decision is one, so a single one that cannot be drawn
    // leaves the whole question to the computer.
    fun <T> all(rows: Rows<T>): List<T> = rows.items.takeIf { rows.unreadable == 0 && it.isNotEmpty() } ?: throw Unreadable()
    when (row.textField("kind")) {
        "yes_or_no" -> AnswerShape.YesOrNo
        "choice" -> AnswerShape.Choice(row.rows("options") { QuestionOption(it.count("option"), quoted(it["label"])) }.named { it.option }.also { if (it.items.isEmpty()) throw Unreadable() })
        "form" -> AnswerShape.Form(all(row.rows("fields") { field ->
            val type = FieldType.entries.firstOrNull { it.wire == field.textField("type") } ?: throw Unreadable()
            QuestionField(field.count("field"), quoted(field["label"]), type)
        }.named { it.field }))
        "decision" -> AnswerShape.Decision(all(row.rows("choices") { choice ->
            DecisionChoice(choice.words("choice").takeIf { it in DECISIONS } ?: throw Unreadable(), choice.words("label"))
        }.named { it.choice }))
        else -> AnswerShape.OnTheComputer
    }
} ?: AnswerShape.OnTheComputer

private fun about(row: JsonObject): QuestionAbout {
    val places = row.sentences("places")
    if (places.unreadable > 0) throw Unreadable()
    return QuestionAbout(row.words("text"), places.items, row.truth("cannot_be_undone"), row.truth("leaves_this_computer"))
}

private fun question(row: JsonObject, chat: String? = null): WorkflowQuestion {
    val whole = row.truth("whole")
    val asks = row.quotedOrNull("asks")
    val trouble = row.wordsOrNull("trouble")
    // Exactly one is there. With both or neither it is not known whose question this is.
    if ((asks == null) == (trouble == null)) throw Unreadable()
    val about = readable { about(row.inner("about")) }
    return WorkflowQuestion(
        question = row.thing("question"), whole = whole, content = row.textField("content")?.takeIf(::isHex32),
        run = row.thing("run"), name = quoted(row["name"]),
        step = row.textField("step")?.takeIf(::isOpaqueName), simulated = row.truth("simulated"),
        asks = asks, trouble = trouble, about = about,
        // In a whole question `about` is there or null. One that is missing or odd is never passed over.
        aboutUnreadable = whole && about == null && row["about"] != JsonNull,
        answer = if (whole) answerShape(row["answer"]) else null,
        youMayAnswer = row.truth("you_may_answer"), whoMayAnswer = row.words("who_may_answer"),
        expiresAtMs = row.timeOrNull("expires_at_ms"),
        then = if (row.has("then")) standing(row.inner("then")) else null,
        chat = chat,
    )
}

fun parseWorkflowQuestion(root: JsonObject): Found<WorkflowQuestion>? = found(root, "question") {
    val chat = root.textField("chat")?.takeIf(::isOpaqueName)
    question(root.inner("question"), chat)
}

fun parseWorkflowQuestions(root: JsonObject): QuestionList? = readable {
    val chats = (root["chats"] as? JsonObject)?.entries?.mapNotNull { (key, value) ->
        val chat = (value as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf(::isOpaqueName)
        if (isOpaqueName(key) && chat != null) key to chat else null
    }?.toMap().orEmpty()
    QuestionList(
        root.rows("questions") { row ->
            val q = question(row)
            chats[q.question]?.let { q.copy(chat = it) } ?: q
        }.named { it.question },
        root.numberField("more")?.coerceAtLeast(0) ?: 0,
    )
}

/** The plans on one message of the `messages` read; null when it carries none, or none this version can read. */
fun parseMessagePlans(message: JsonObject): MessagePlans? = readable {
    val row = message.inner("workflow_plans")
    val plans = row.rows("plans") { plan ->
        WorkflowPlan(
            plan = plan.thing("plan"), lines = rows(plan["lines"], ::quoted), assumptions = rows(plan["assumptions"], ::quoted),
            standing = standing(plan.inner("standing")), workflow = plan.thingOrNull("workflow"), canAnswer = plan.truth("can_answer"),
        )
    }
    // The message's text still has the plan in words, for when no card can be drawn.
    if (plans.items.isEmpty()) throw Unreadable()
    MessagePlans(row.words("reply"), plans)
}

/** One answer of the computer to a question about workflows. */
sealed interface WorkflowRead<out T> {
    /** Nothing changed since the view the phone named. */
    data object Unchanged : WorkflowRead<Nothing>
    data class Fresh<T>(val view: String?, val value: T) : WorkflowRead<T>
}

/** @param held the view the phone named in its request. Null when the answer cannot be read. */
fun <T : Any> readWorkflowAnswer(value: JsonElement, held: String?, parse: (JsonObject) -> T?): WorkflowRead<T>? {
    val root = value as? JsonObject ?: return null
    val view = root.textField("view")?.takeIf(::isOpaqueName)
    if (root.flag("unchanged") == true) return if (held != null && view == held) WorkflowRead.Unchanged else null
    return parse(root)?.let { WorkflowRead.Fresh(view, it) }
}

/** What came of a press. */
sealed interface WorkflowOutcome {
    /** It is the first answer to this press, which was sent before. */
    val again: Boolean

    /** @property run the run or try it started. @property notStopped what a stop could not reach, and [moreNotStopped] how many more. */
    data class Done(
        override val again: Boolean, val words: String, val run: String?, val notStopped: Rows<RunNotStopped>, val moreNotStopped: Long,
    ) : WorkflowOutcome
    data class Refused(override val again: Boolean, val kind: String, val reason: String, val toFix: List<String>) : WorkflowOutcome
}

data class RunNotStopped(val run: String, val why: String)

/** Null when it is not an answer to [press]. Then the press counts as unanswered. */
fun parseWorkflowOutcome(value: JsonElement, press: String): WorkflowOutcome? = readable {
    val row = value as? JsonObject ?: throw Unreadable()
    if (row.textField("press") != press) throw Unreadable()
    val again = row.flag("again") == true
    when (row.textField("outcome")) {
        "done" -> WorkflowOutcome.Done(
            again, row.words("words"), row.thingOrNull("run"),
            if (row.has("not_stopped")) row.rows("not_stopped") { RunNotStopped(it.thing("run"), it.words("why")) } else Rows(emptyList()),
            if (row.has("more_not_stopped")) row.count("more_not_stopped") else 0,
        )
        "refused" -> WorkflowOutcome.Refused(again, row.textField("kind").orEmpty(), row.words("reason"), row.texts("to_fix"))
        else -> throw Unreadable()
    }
}
