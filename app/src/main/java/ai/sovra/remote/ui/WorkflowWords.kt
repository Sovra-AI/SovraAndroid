/*
 * What the workflow pages say and offer that is worked out rather than read from the
 * computer: which words stand beside a workflow, which button may be pressed and why not, what
 * a refusal leads to, and what is still wrong with a form. No Android types, so all of it is
 * unit-tested. Sovra's own sentences are shown as they come and are not rewritten here.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.data.PressState
import ai.sovra.remote.data.WorkflowPlace
import ai.sovra.remote.protocol.AnswerShape
import ai.sovra.remote.protocol.AssumptionAs
import ai.sovra.remote.protocol.ErrorCode
import ai.sovra.remote.protocol.FieldType
import ai.sovra.remote.protocol.FieldValue
import ai.sovra.remote.protocol.KindOfWords
import ai.sovra.remote.protocol.MayPress
import ai.sovra.remote.protocol.QuestionField
import ai.sovra.remote.protocol.Quoted
import ai.sovra.remote.protocol.Rows
import ai.sovra.remote.protocol.StepUnder
import ai.sovra.remote.protocol.TryEnd
import ai.sovra.remote.protocol.Workflow
import ai.sovra.remote.protocol.WorkflowInUse
import ai.sovra.remote.protocol.WorkflowCanDo
import ai.sovra.remote.protocol.WorkflowPlan
import ai.sovra.remote.protocol.WorkflowQuestion
import ai.sovra.remote.protocol.WorkflowRequest
import ai.sovra.remote.protocol.WorkflowRow
import ai.sovra.remote.protocol.WorkflowTried
import ai.sovra.remote.protocol.assumptionProblem
import ai.sovra.remote.protocol.fieldProblem
import java.text.DateFormat
import java.util.Date

const val NEEDS_YOU = "Needs you"
const val SIMULATED = "Simulated"
const val SIMULATED_MEANS = "This is a try. Nothing is changed and nothing is sent."
const val CHOOSE_A_WORKFLOW = "Choose a workflow to see its steps, try it or run it."
const val ON_YOUR_COMPUTER = "Do this in Sovra on your computer."

/** In place of a part that this version cannot read. It is never left out without a word. */
const val CANNOT_SHOW_PART = "This phone cannot show this part. Look at it on your computer."
const val ANSWER_ON_COMPUTER = "Answer this on your computer."
const val OPEN_SOVRA_TO_BUILD = "Open Sovra on your computer to build this."
const val NOT_HEARD = "Sovra did not hear back"
const val CHANGE_THE_PLAN = "Change the plan: "

/** The picture beside a word. The word always says it too: a picture or a colour never stands alone. */
enum class WorkflowSign { NeedsYou, Running, Done, Wrong, Unsure, Waiting, Ahead, Passed, SaidNo, NoReply, Back, Computer, Edit, OnlyShown, Leaves, None }

data class StateWord(val words: String, val tone: TextTone, val sign: WorkflowSign = WorkflowSign.None)

/** What a row of the list says about its workflow, what needs the person first. */
fun rowWords(row: WorkflowRow): List<StateWord> = buildList {
    if (row.questions > 0) add(StateWord(NEEDS_YOU, TextTone.Warning, WorkflowSign.NeedsYou))
    if (row.running > 0) add(StateWord("Running", TextTone.Link, WorkflowSign.Running))
    add(onOrOff(row.on))
    if (row.changesNotInUse) add(StateWord("Changes not in use yet", TextTone.Secondary, WorkflowSign.Edit))
    // Not a fault: a finished workflow that was only never tried says "Ready to try". Nothing is
    // said when it is on and unchanged, or when all that is left is to answer a waiting change:
    // it cannot be turned on before that, so "Ready to turn on" never stands beside one.
    row.next?.takeUnless { it.kind == "turn_on" && row.suggestionWaiting }?.let { add(StateWord(it.text, TextTone.Secondary)) }
    if (row.suggestionWaiting) add(changeWaiting)
}

val changeWaiting = StateWord("A change is waiting for you on your computer", TextTone.Secondary, WorkflowSign.Computer)

/** Beside everything about a try, wherever it is listed. */
val simulatedWord = StateWord(SIMULATED, TextTone.Link, WorkflowSign.OnlyShown)

fun onOrOff(on: Boolean) = if (on) StateWord("On", TextTone.Success, WorkflowSign.Done) else StateWord("Off", TextTone.Secondary)

/** One step of a run. The words are Sovra's, also for a state this version does not know. */
fun stepWord(state: String, words: String): StateWord = when (state) {
    "done" -> StateWord(words, TextTone.Success, WorkflowSign.Done)
    "running" -> StateWord(words, TextTone.Link, WorkflowSign.Running)
    "needs_you" -> StateWord(words, TextTone.Warning, WorkflowSign.NeedsYou)
    "failed", "refused" -> StateWord(words, TextTone.Danger, WorkflowSign.Wrong)
    "cannot_tell" -> StateWord(words, TextTone.Warning, WorkflowSign.Unsure)
    "nobody_answered" -> StateWord(words, TextTone.Warning, WorkflowSign.NoReply)
    "waiting" -> StateWord(words, TextTone.Secondary, WorkflowSign.Waiting)
    "not_yet" -> StateWord(words, TextTone.Secondary, WorkflowSign.Ahead)
    // A person's own no is their choice and no fault.
    "said_no" -> StateWord(words, TextTone.Secondary, WorkflowSign.SaidNo)
    "put_back" -> StateWord(words, TextTone.Secondary, WorkflowSign.Back)
    "skipped", "not_reached" -> StateWord(words, TextTone.Secondary, WorkflowSign.Passed)
    "would_do" -> StateWord(words, TextTone.Link, WorkflowSign.OnlyShown)
    else -> StateWord(words, TextTone.Secondary)
}

/** How a try ended, over what there is to say about it. Only one that did not work looks like a failure. */
fun tryEndWord(end: TryEnd): StateWord = when (end) {
    TryEnd.Worked -> StateWord("It worked", TextTone.Success, WorkflowSign.Done)
    TryEnd.DidNotWork -> StateWord("It did not work", TextTone.Danger, WorkflowSign.Wrong)
    TryEnd.EndedEarly -> StateWord("It ended early", TextTone.Secondary, WorkflowSign.Waiting)
    TryEnd.Unknown -> StateWord("How it ended cannot be shown here. Look at it on your computer.", TextTone.Secondary, WorkflowSign.Computer)
}

/** The same on the page of the workflow, about its last try. */
fun triedWord(tried: WorkflowTried?): StateWord = when (tried?.end) {
    null -> StateWord("It has not been tried as it is now.", TextTone.Secondary)
    TryEnd.Worked -> tryEndWord(tried.end).copy(words = "The last try worked.")
    TryEnd.DidNotWork -> tryEndWord(tried.end).copy(words = "The last try did not work.")
    TryEnd.EndedEarly -> tryEndWord(tried.end).copy(words = "The last try ended early.")
    TryEnd.Unknown -> tryEndWord(tried.end).copy(words = "It was tried as it is now. How that ended cannot be shown here. Look at it on your computer.")
}

/** Why its last try ended so. What also keeps **Turn on** away is said under that button, and once only. */
fun triedWhy(workflow: Workflow): List<String> =
    listOfNotNull(workflow.tried?.words, workflow.tried?.problem) - turnOnButton(workflow).reasons.toSet()

/** @param of what there are more of, where it would not be clear from what stands above. */
fun moreOnComputer(count: Number, of: String? = null) = (of?.let { "$it: " } ?: "") + "$count more on your computer"

/** The heading of each list of an **If** ("Then", "Otherwise"), once, over its first step. */
fun listHeadings(under: List<StepUnder?>): List<String?> {
    val said = mutableSetOf<Pair<String, String>>()
    return under.map { it?.takeIf { place -> said.add(place.step to place.part) }?.words }
}

/** "To fill in: …". A kind this version does not know shows its text alone. */
fun noteWords(note: KindOfWords): String = when (note.kind) {
    "fill_in" -> "To fill in: ${note.text}"
    "fix" -> "To fix: ${note.text}"
    "worth_knowing" -> "Worth knowing: ${note.text}"
    else -> note.text
}

fun noteTone(note: KindOfWords): TextTone = if (note.kind == "fill_in" || note.kind == "fix") TextTone.Warning else TextTone.Secondary

/** One of the four lists of **What this can do**, with the word for an empty one. */
data class CanDoList(val title: String, val lines: Rows<String>, val none: String)

fun canDoLists(can: WorkflowCanDo): List<CanDoList> = listOf(
    CanDoList("It reads", can.reads, "Nothing"),
    CanDoList("It can change", can.changes, "Nothing"),
    CanDoList("It can send to", can.sends, "Nowhere"),
    CanDoList("It will ask", can.asks, "Never"),
)

/** @property reasons why it is unavailable, all of them, shown under it. */
data class WorkflowButton(val can: Boolean, val reasons: List<String>)

private const val CANNOT_SHOW = "This phone cannot show all of it. Use Sovra on your computer for this."
private const val CHANGE_FIRST = "A change is waiting for your answer. Look at it before you turn this on."

/** Over the buttons while nobody answered for the last press: one more could do the same a second time. */
const val LAST_PRESS_OPEN = "Sovra did not hear back about your last press. Press Try again or Leave it first."

private fun button(may: MayPress): WorkflowButton {
    if (may.can) return WorkflowButton(true, emptyList())
    val fixed = may.toFix.isNotEmpty() || may.reasons.any { it.kind == "not_ready" || it.kind == "suggestion_waiting" }
    val reasons = (may.reasons.map { it.text } + may.toFix).distinct().ifEmpty { listOf("Not available right now.") }
    return WorkflowButton(false, if (fixed) reasons + ON_YOUR_COMPUTER else reasons)
}

/** A try changes nothing and sends nothing, so it does not wait for what the workflow can do to be shown. */
fun tryButton(workflow: Workflow) = button(workflow.tryIt)
fun runButton(workflow: Workflow) = shown(workflow, button(workflow.run))

/** One that starts by itself at a time is run beside that, and not instead of it. */
fun runLabel(workflow: Workflow) = if (workflow.start.byItself) "Run now" else "Run"

/** A change that waits is answered on the computer first, whatever else the button says. */
fun turnOnButton(workflow: Workflow) = shown(workflow, button(workflow.turnOn)).let {
    if (it.can && workflow.suggestions > 0) WorkflowButton(false, listOf(CHANGE_FIRST, ON_YOUR_COMPUTER)) else it
}

/** Under a button that is held back by what already stands under one above it. */
const val HELD_BACK_TOO = "What is to fix above holds this back too."

/**
 * The buttons as they stand under each other, with what there is to fix listed once. One that is
 * held back by the same as one above it says so, and then only what is its own.
 */
fun eachReasonOnce(buttons: List<WorkflowButton>): List<WorkflowButton> {
    val said = mutableSetOf<String>()
    return buttons.map { button ->
        // Where to do something about it is no reason: it belongs to the ones it stands with.
        val reasons = button.reasons - ON_YOUR_COMPUTER
        val own = reasons.filter { it !in said }
        said += reasons
        when {
            // Without anything to fix, "what is to fix above" would send the person looking for it.
            own.size == reasons.size || ON_YOUR_COMPUTER !in button.reasons -> button
            own.isEmpty() -> button.copy(reasons = listOf(HELD_BACK_TOO))
            else -> button.copy(reasons = listOf(HELD_BACK_TOO) + button.reasons.filter { it in own || it == ON_YOUR_COMPUTER })
        }
    }
}

/** What the person did not see is not theirs to start. */
private fun shown(workflow: Workflow, button: WorkflowButton) =
    if (button.can && (workflow.canDo?.whole != true || workflow.canNowDoMore.unreadable > 0 || workflow.steps.unreadable > 0)) WorkflowButton(false, listOf(CANNOT_SHOW)) else button

/** The version last turned on, when it is another one than the one that is shown. Also while the workflow is off. */
fun otherVersion(workflow: Workflow): WorkflowInUse? = workflow.inUse?.takeIf { it.notRead != null || it.lines != null }

/** In place of what is new, when nobody can say. Never left out: that would read as "nothing more". */
const val CANNOT_TELL_WHAT_IS_NEW = "Sovra cannot tell. Read all of what this can do before you turn it on."

/** What a refusal leads to, beside its reason. */
enum class AfterRefusal { Nothing, TryIt, TurnOn, Ask, LetRunAgain, BackToTheList }

fun afterRefusal(kind: String, request: WorkflowRequest): AfterRefusal = when (kind) {
    "not_tried" -> AfterRefusal.TryIt
    "off" -> AfterRefusal.TurnOn
    // A try has nothing to say yes to, and a yes would run it. What the computer says is all there is:
    // for a folder that Sovra chose, the first try is made there.
    "confirm" -> if (request is WorkflowRequest.Run || request is WorkflowRequest.TurnOn) AfterRefusal.Ask else AfterRefusal.Nothing
    "stopped" -> AfterRefusal.LetRunAgain
    "gone" -> AfterRefusal.BackToTheList
    // Rather than an offer, the rest have words under them or are said by the reason alone.
    else -> AfterRefusal.Nothing
}

/** Said under Sovra's reason, or null when the reason says it all. */
fun refusalHelp(kind: String): String? = when (kind) {
    "changed", "already_on" -> "This is how it is now. Look at it before you decide."
    "not_ready", "suggestion_waiting" -> ON_YOUR_COMPUTER
    "not_fitting" -> "What you wrote is kept. Put it right and send it again."
    "not_now" -> "Press it again in a moment."
    else -> null
}

/** Under a press of which nothing was done. */
fun nothingDoneWords(state: PressState.NothingDone): String = when {
    state.windowClosed -> OPEN_SOVRA_TO_BUILD
    state.code == ErrorCode.StaleSession -> "Nothing was done. The connection had to be made again. Press it again."
    state.code == ErrorCode.Busy -> "Nothing was done. Sovra is busy. Press it again in a moment."
    state.code == ErrorCode.Unreachable -> "Nothing was sent. Your computer cannot be reached right now."
    state.code == ErrorCode.Disabled -> "Nothing was done. Phone control is off on your computer."
    state.code == ErrorCode.NotPaired -> "Nothing was done. Your computer does not know this phone any more."
    else -> "Nothing was done. ${state.message}"
}

/**
 * The words on the button that was pressed, to say which press no answer came to.
 *
 * @param workflow the one it was about: its button for running it is not named alike everywhere.
 */
fun pressedWords(request: WorkflowRequest, workflow: Workflow? = null): String = "You pressed: " + when (request) {
    is WorkflowRequest.Try -> "Try it"
    is WorkflowRequest.Run -> workflow?.let(::runLabel) ?: "Run"
    is WorkflowRequest.StopRun -> "Stop"
    is WorkflowRequest.TurnOn -> "Turn on"
    is WorkflowRequest.TurnOff -> "Turn off"
    WorkflowRequest.StopEverything -> "Stop everything"
    is WorkflowRequest.LetRunAgain -> "Let workflows run again"
    is WorkflowRequest.Answer -> "Your answer"
    is WorkflowRequest.MoveOn -> "See what happens if nobody answers"
    is WorkflowRequest.ApprovePlan -> "Build it"
    is WorkflowRequest.DeclinePlan -> "Not now"
}

/** Under "Sovra did not hear back". */
fun notHeardWords(lookedAgain: Boolean): String =
    if (lookedAgain) "It may have been done. Look at how things are now. If it is still needed, press Try again. It is never done twice."
    else "It may have been done. Reading how things are now…"

// ---------------------------------------------------------------------------------------
// Questions
// ---------------------------------------------------------------------------------------

/**
 * What of a question has been in sight so far, of all that stands above its buttons as one text.
 * It is read when its [start] and its [end] have been, not necessarily together. What was in
 * sight stays so.
 */
data class InSight(val start: Boolean = false, val end: Boolean = false) {
    val whole: Boolean get() = start && end

    /** With what is on screen now: [page] of it from [from] on, where the first line stands at [first] and the last one ends at [last]. */
    fun and(from: Float, page: Float, first: Float, line: Float, last: Float) = InSight(
        start || (from <= first + 1 && first + line <= from + page + 1),
        end || last <= from + page + 1,
    )
}

/** Beside a button that lets the workflow go on, until what stands above it was read. */
const val READ_FIRST = "Read to the end first"
const val READ_FROM_THE_START = "Read it from the start first"

fun readHint(sight: InSight): String? = if (sight.whole) null else if (sight.end) READ_FROM_THE_START else READ_FIRST

/** The computer's own words for a step of which nobody knows. */
const val CANNOT_TELL_WHETHER = "Sovra cannot tell whether a step happened"

/** Over Sovra's words about a step that did not go as it should. Nobody can say that it did not work while nobody knows. */
fun troubleHeading(question: WorkflowQuestion, number: String?): String = when {
    !question.didNotWork -> CANNOT_TELL_WHETHER
    number == null -> "A step did not work"
    else -> "Step $number did not work"
}

/** Beside [troubleHeading], where it does not name the step itself. */
fun troubleStep(question: WorkflowQuestion, number: String?): String? = number?.takeIf { !question.didNotWork }?.let { "Step $it" }

/** Over Sovra's description of the action. A step that went wrong is never headed as a yes. */
fun aboutHeading(question: WorkflowQuestion) = if (question.trouble != null) "What this step does" else "If you say yes"

enum class Answering { Buttons, SomeoneElse, ReadItAll, OnTheComputer }

fun answering(question: WorkflowQuestion): Answering = when {
    !question.youMayAnswer -> Answering.SomeoneElse
    !question.whole -> Answering.ReadItAll
    !question.answerable -> Answering.OnTheComputer
    else -> Answering.Buttons
}

/** In place of what a yes does, and beside every button that would let it happen. A no is never kept from anybody. */
const val CANNOT_SHOW_ABOUT = "This phone cannot show all of what this does. You can stop it here. To let it go on, answer on your computer."

/** Every box with what was put in it, or null for one that is still empty. */
fun formValues(fields: List<QuestionField>, texts: Map<Long, String>, choices: Map<Long, Boolean>): List<FieldValue?> = fields.map { field ->
    when (field.type) {
        FieldType.Text -> texts[field.field]?.takeIf { it.isNotBlank() }?.let { FieldValue.Text(field.field, it) }
        FieldType.Number -> texts[field.field]?.trim()?.takeIf { it.isNotEmpty() }?.let { FieldValue.Number(field.field, it) }
        FieldType.YesNo -> choices[field.field]?.let { FieldValue.YesNo(field.field, it) }
    }
}

/** Why the form cannot be sent yet, or null. All boxes are needed. */
fun formProblem(values: List<FieldValue?>): String? =
    if (values.any { it == null }) "Fill in every box first, or say No." else values.firstNotNullOfOrNull { fieldProblem(it!!) }

/** A try shows what silence does, where silence does something. */
fun showsSilence(question: WorkflowQuestion) = question.simulated && question.then != null

/** Whether this kind of answer can also be **No**. A decision about a step that went wrong cannot. */
fun offersNo(shape: AnswerShape?) = shape is AnswerShape.YesOrNo || shape is AnswerShape.Choice || shape is AnswerShape.Form

// ---------------------------------------------------------------------------------------
// The plan
// ---------------------------------------------------------------------------------------

/**
 * The button that brings a plan on when it stopped on its way, with the message it sends in the
 * chat: an approved plan whose reply ended before the workflow was made, and one that Sovra no
 * longer keeps. Without it a person would have no way on.
 *
 * @param quiet it is certain that Sovra's helper is not writing in the chat. While it is, the
 *   message would make it build a second time.
 */
fun planMessage(plan: WorkflowPlan, quiet: Boolean): Pair<String, String>? = when {
    plan.approved && quiet -> "Carry on" to "Build it"
    plan.forgotten -> "Ask for it again" to "Show me the plan for this again."
    else -> null
}

/** What the person made of one assumption so far: [text] when changed, [out] when taken out. */
data class AssumptionEdit(val text: String? = null, val out: Boolean = false)

fun assumptionAs(was: Quoted, edit: AssumptionEdit): AssumptionAs = when {
    edit.out -> AssumptionAs.TakenOut
    edit.text == null || edit.text.trim() == was.text -> AssumptionAs.ItWas
    else -> AssumptionAs.Changed(edit.text.trim())
}

/** Why the plan cannot be built as it was edited, or null. */
fun assumptionsProblem(assumptions: List<AssumptionAs>): String? =
    assumptions.firstNotNullOfOrNull { (it as? AssumptionAs.Changed)?.let { changed -> assumptionProblem(changed.to) } }

// ---------------------------------------------------------------------------------------
// Times
// ---------------------------------------------------------------------------------------

/** The day and the time, by the computer's clock. Nothing is counted down: this phone's clock may differ. */
fun answerBy(expiresAtMs: Long): String = "Answer by ${DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(expiresAtMs))}."

/** When something was due that did not happen. The day and the time, because Sovra's words beside it say "at this time". */
fun dueWords(atMs: Long): String = DateFormat.getDateTimeInstance(DateFormat.FULL, DateFormat.SHORT).format(Date(atMs))

/** "just now", "5 min ago", "3 days ago". */
fun agoWords(thenMs: Long, nowMs: Long): String = ago(thenMs, nowMs).let { if (it == "just now") it else "$it ago" }

private fun tookWords(ms: Long): String = when {
    ms < 1_000 -> "less than a second"
    ms < 60_000 -> "${ms / 1_000} s"
    else -> ago(0, ms)
}

/** "2 h ago · took 4 s", or null when its beginning can no longer be read. */
fun runTimeWords(startedMs: Long?, endedMs: Long?, nowMs: Long, waitingItsTurn: Boolean = false): String? {
    if (startedMs == null) return null
    val started = agoWords(startedMs, nowMs)
    if (waitingItsTurn) return "Asked for $started"
    return if (endedMs == null || endedMs < startedMs) started else "$started · took ${tookWords(endedMs - startedMs)}"
}

// ---------------------------------------------------------------------------------------
// Where the person is
// ---------------------------------------------------------------------------------------

/** The pages opened one from another, the list always first. Back closes the last one. */
fun placesAfter(places: List<WorkflowPlace>, next: WorkflowPlace): List<WorkflowPlace> {
    if (next == WorkflowPlace.All) return listOf(WorkflowPlace.All)
    val at = places.indexOf(next)
    // A page that is open already is gone back to, never opened a second time.
    return if (at >= 0) places.take(at + 1) else places.ifEmpty { listOf(WorkflowPlace.All) } + next
}

fun savePlaces(places: List<WorkflowPlace>): List<String> = places.map { it.save() }

fun restorePlaces(saved: List<String>): List<WorkflowPlace> =
    listOf(WorkflowPlace.All) + saved.mapNotNull(WorkflowPlace::restore).filter { it != WorkflowPlace.All }
