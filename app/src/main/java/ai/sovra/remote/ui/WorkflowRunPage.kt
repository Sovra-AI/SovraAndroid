/*
 * One run or try, live: the steps of the version it was made from, each with its state as a
 * sign and a word. A try says "Simulated" above everything from its first step to its end.
 * Once it is over, how it ended comes first, and what it could not check always last.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.data.Tone
import ai.sovra.remote.data.WorkflowsState
import ai.sovra.remote.protocol.RunStep
import ai.sovra.remote.protocol.TryResult
import ai.sovra.remote.protocol.WorkflowRun
import ai.sovra.remote.protocol.Would
import ai.sovra.remote.protocol.WouldGive
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable
internal fun WorkflowRunPage(
    id: String, state: WorkflowsState, acts: WorkflowActs,
    onWorkflow: (String) -> Unit, onQuestion: (String) -> Unit, onBackToList: () -> Unit,
) {
    val seen = state.run[id]
    notThere(seen, "Reading this run…", onBackToList)?.let { return it() }
    val run = seen!!.value!!
    val now = rememberNow(everyMs = 30_000)
    var stepOpen by rememberSaveable(id) { mutableStateOf<String?>(null) }
    stepOpen?.let { open -> run.steps.items.firstOrNull { it.step == open }?.let { RunStepSheet(it, run.simulated) { stepOpen = null } } }
    val headings = remember(run.steps) { listHeadings(run.steps.items.map { it.under }) }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        // Outside the list, so it stays in view from the first step to the last.
        if (run.simulated) SimulatedBanner()
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = Space.large), verticalArrangement = Arrangement.spacedBy(Space.small)) {
            item("top") {
                Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
                    seen.problem?.let { NoticeBanner(Tone.Warning, it) }
                    HowItStands(run, now)
                    run.tryResult?.let { HowTheTryEnded(it) }
                    run.questions.forEachIndexed { at, question -> WaitingForYou(if (run.questions.size > 1) at + 1 else null) { onQuestion(question) } }
                    if (run.inProgress) StopButton(run.run, run.simulated, acts, state, Modifier.fillMaxWidth().heightIn(min = Layout.touch))
                    StopNote(run.run, state, acts)
                }
            }
            if (!run.steps.isEmpty) item("steps") { ListHeading(if (run.simulated) "What it would do, step by step" else "What it did, step by step") }
            itemsIndexed(run.steps.items, key = { _, step -> "s:${step.step}" }) { at, step ->
                StepSurface(step.depth, headings[at], onClick = { stepOpen = step.step }) {
                    StepSentence(step.number, step.text, step.cut)
                    StateWordView(stepWord(step.state, step.words), style = Type.label)
                    step.why?.let { SText(it) }
                    step.would?.let { WouldShort(it) }
                }
            }
            item("end") {
                Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
                    MoreOnComputer(run.steps.unreadable, "Steps")
                    run.tryResult?.let { NotChecked(it) }
                    run.workflow?.let { SButton("Open the workflow", { onWorkflow(it) }, Modifier.fillMaxWidth().heightIn(min = Layout.touch)) }
                }
            }
        }
    }
}

@Composable
private fun HowItStands(run: WorkflowRun, now: Long) = Card(Modifier.fillMaxWidth()) {
    WorkflowName(run.name, Type.sectionTitle, heading = true)
    // Said aloud when it changes, so a run can be followed without looking.
    SText(run.words, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = Type.label)
    val began = listOfNotNull(run.started, runTimeWords(run.startedAtMs, run.endedAtMs, now, run.waitingItsTurn)?.replaceFirstChar(Char::uppercase)).joinToString(" ")
    if (began.isNotEmpty()) SText(began, style = Type.caption, tone = TextTone.Secondary)
    run.trouble?.let { SText(it, tone = TextTone.Warning) }
    if (!run.sameAsNow && !run.steps.isEmpty) SText("The workflow has changed since. These are the steps as they were then.", style = Type.caption, tone = TextTone.Secondary)
}

/** What a step that was only shown would do, and with what. */
@Composable
private fun WouldShort(would: Would) {
    SText(would.text)
    Given(would)
}

@Composable
private fun Given(would: Would) {
    would.given.items.forEach { GivenValue(it) }
    MoreOnComputer(would.given.unreadable)
    if (would.cut) SText("Something is left out here. All of it is on your computer.", style = Type.caption, tone = TextTone.Secondary)
}

@Composable
private fun GivenValue(value: WouldGive) = Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
    SText("${value.name}:", style = Type.caption, tone = TextTone.Secondary)
    value.value?.let { SText(it) }
    value.comesFrom?.let { SText(it, style = Type.caption, tone = TextTone.Secondary) }
}

/** Only a try with something to fix looks like a failure. Why one ended early is said here and nowhere else. */
@Composable
private fun HowTheTryEnded(result: TryResult) = Card(Modifier.fillMaxWidth()) {
    StateWordView(tryEndWord(result.end), Modifier.semantics(mergeDescendants = true) { heading() }, style = Type.sectionTitle)
    result.words?.let { SText(it) }
    if (!result.problems.isEmpty) Sentences(result.problems)
}

@Composable
private fun NotChecked(result: TryResult) = Part("What it could not check") {
    result.notChecked.items.forEach { SText(it.text) }
    MoreOnComputer(result.notChecked.unreadable)
    SText("A try shows what each step would be given. It does not show that a folder is there or that a message arrives.", style = Type.caption, tone = TextTone.Secondary)
}

@Composable
private fun RunStepSheet(step: RunStep, simulated: Boolean, onClose: () -> Unit) = DetailSheet("Step ${step.number}", onClose) {
    if (simulated) SimulatedBanner()
    step.under?.let { SText(it.words, style = Type.label, tone = TextTone.Link) }
    SText(step.text)
    if (step.cut) Cut()
    StateWordView(stepWord(step.state, step.words), style = Type.label)
    step.why?.let { SText(it) }
    if (step.tries > 1) SText("Sovra tried this ${step.tries} times.", tone = TextTone.Secondary)
    val would = step.would ?: return@DetailSheet
    SText(would.text, style = Type.label)
    would.because?.let { SText(it) }
    if (!would.assuming.isEmpty) Column(verticalArrangement = Arrangement.spacedBy(Space.compact)) {
        SText("This assumes", style = Type.label)
        Sentences(would.assuming)
    }
    if (!would.given.isEmpty || would.cut) Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
        SText("It would be given", style = Type.label)
        Given(would)
    }
    would.covers?.let {
        Column(verticalArrangement = Arrangement.spacedBy(Space.compact)) {
            SText("What a yes lets through", style = Type.label)
            SText(it)
        }
    }
    // Words to read. Sovra cannot put a change back, so this is never a button.
    would.wayBack?.let { SText(it, tone = TextTone.Secondary) }
    Marks(would.marks)
}
