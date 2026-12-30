/*
 * Every workflow on the computer, what needs the person first, and the open questions of all
 * of them. The computer's order is kept: it already puts an open question first.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.data.PressState
import ai.sovra.remote.data.Tone
import ai.sovra.remote.data.WorkflowsState
import ai.sovra.remote.protocol.RunsState
import ai.sovra.remote.protocol.WorkflowList
import ai.sovra.remote.protocol.WorkflowQuestion
import ai.sovra.remote.protocol.WorkflowRequest
import ai.sovra.remote.protocol.WorkflowRow
import ai.sovra.remote.protocol.WorkflowsStopped
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

const val NO_WORKFLOWS = "You have no workflows yet. Describe a task in chat, or make one on your computer."
const val WHAT_A_WORKFLOW_IS = "A workflow is a task Sovra does the same way every time."
const val EVERYDAY_EXAMPLE = "For example: “When an invoice arrives, read it, ask me if it is over 500, then file it.”"

/** What a page of workflows can ask for, so the pages themselves know no store. */
internal class WorkflowActs(
    val live: Boolean,
    val press: (WorkflowRequest) -> Unit,
    val again: (String) -> Unit,
    val dismiss: (String) -> Unit,
    /** Opens Chat to describe a task; null while Sovra's window is closed. */
    val describe: (() -> Unit)?,
)

/** @param openId the workflow open beside the list on a wide screen. */
@Composable
internal fun WorkflowListPage(state: WorkflowsState, acts: WorkflowActs, openId: String?, onOpen: (String) -> Unit, onQuestions: () -> Unit) {
    val seen = state.list
    val list = seen.value
    if (list == null) {
        val problem = seen.problem
        if (problem != null) Quiet(problem, icon = SovraIcons.Computer)
        else Quiet(if (seen.busy) "Sovra is starting up on your computer. Your workflows will show here in a moment." else "Looking for your workflows…", busy = true)
        return
    }
    if (list.workflows.isEmpty && list.stopped == null) return FirstWorkflow(acts, list)
    val now = rememberNow(everyMs = 30_000)
    var stopping by rememberSaveable { mutableStateOf(false) }
    if (stopping) AskFirst(
        "Stop everything?", null, "Every run of every workflow stops. Nothing starts again until you let workflows run again.",
        yes = "Stop everything", danger = true, onYes = { stopping = false; acts.press(WorkflowRequest.StopEverything) }, onNo = { stopping = false },
    )
    val (waiting, others) = list.workflows.items.partition { it.questions > 0 }
    // A workflow that turned out to be gone sends the person back here with the reason.
    val gone = state.presses.values.filter { (it.state as? PressState.Refused)?.outcome?.kind == "gone" }
    // That reason, and what came of Stop everything, stand at the top. The person can be at the end.
    val scroll = rememberLazyListState()
    val news = (gone + listOfNotNull(state.presses[WorkflowRequest.STOP_EVERYTHING])).map { it.news }
    var known by rememberSaveable { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(news) {
        if (!known.containsAll(news)) scroll.animateScrollToItem(0)
        known = news
    }
    LazyColumn(Modifier.fillMaxSize(), scroll, contentPadding = PaddingValues(bottom = Space.large), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        item("top") {
            Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
                seen.problem?.let { NoticeBanner(Tone.Warning, it) }
                if (list.runs != RunsState.Ready) NoticeBanner(
                    if (list.runs == RunsState.Starting) Tone.Info else Tone.Warning,
                    list.runsWords ?: "This computer cannot run workflows right now.",
                )
                gone.forEach { Told(it.request.subject, state, acts) }
                Told(WorkflowRequest.STOP_EVERYTHING, state, acts)
                if (list.questions > 0) QuestionsCard(list.questions, onQuestions)
                list.stopped?.let { StoppedCard(it, state, acts) } ?: Told(WorkflowRequest.RUN_AGAIN, state, acts)
                if (list.running > 0 && list.stopped == null) StopEverything(acts, "${list.running} running now") { stopping = true }
            }
        }
        if (waiting.isNotEmpty()) item("waiting") { ListHeading(NEEDS_YOU) }
        items(waiting, key = { "w:${it.id}" }) { WorkflowCard(it, state, acts, now, it.id == openId, onOpen) }
        if (others.isNotEmpty()) item("others") { ListHeading("Your workflows") }
        items(others, key = { "w:${it.id}" }) { WorkflowCard(it, state, acts, now, it.id == openId, onOpen) }
        item("end") {
            Column(Modifier.padding(top = Space.small), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                MoreOnComputer(list.workflows.unreadable)
                Describe(acts)
                if (list.running == 0L && list.stopped == null) StopEverything(acts, null) { stopping = true }
            }
        }
    }
}

/** What came of the last press about this. */
@Composable
internal fun Told(subject: String, state: WorkflowsState, acts: WorkflowActs) =
    PressNote(state.presses[subject], acts.live, onAgain = { acts.again(subject) }, onDismiss = { acts.dismiss(subject) })

@Composable
internal fun ListHeading(text: String) =
    SText(text, Modifier.padding(top = Space.small, start = Space.compact).semantics { heading() }, style = Type.label, tone = TextTone.Secondary)

/** Nothing here yet: what this is, an example from everyday life and the one next step. */
@Composable
private fun FirstWorkflow(acts: WorkflowActs, list: WorkflowList) = Quiet(NO_WORKFLOWS, icon = SovraIcons.Workflow, title = "Workflows") {
    SText("$WHAT_A_WORKFLOW_IS $EVERYDAY_EXAMPLE")
    if (list.runs != RunsState.Ready) list.runsWords?.let { NoticeBanner(Tone.Info, it) }
    Describe(acts, first = true)
}

@Composable
private fun Describe(acts: WorkflowActs, first: Boolean = false) {
    val describe = acts.describe
    ActButton(
        "Describe a task in chat", { describe?.invoke() }, variant = if (first) ButtonVariant.Primary else ButtonVariant.Secondary, enabled = acts.live && describe != null,
        reasons = if (describe == null) listOf("Open Sovra on your computer to describe a task.")
        else listOf("Sovra’s helper shows you a short plan first. Nothing is built until you say so."),
    )
}

@Composable
private fun StopEverything(acts: WorkflowActs, running: String?, onStop: () -> Unit) {
    running?.let { StateWordView(StateWord(it, TextTone.Link, WorkflowSign.Running), Modifier.padding(horizontal = Space.compact)) }
    ActButton("Stop everything", onStop, ButtonVariant.Danger, acts.live, listOf("Stops every run of every workflow, until you let them run again."))
}

/**
 * Who stopped everything, and the one way to let workflows start again. Once the computer has
 * said that only the person there can end this stop, the button is not offered for it any more.
 */
@Composable
internal fun StoppedCard(stopped: WorkflowsStopped, state: WorkflowsState, acts: WorkflowActs) = Part("Workflows are stopped") {
    SText(stopped.words)
    val stop = stopped.stop?.takeIf { it !in state.endedThere }
    val refused = state.presses[WorkflowRequest.RUN_AGAIN]?.state is PressState.Refused
    if (stop != null) {
        SText("Nothing can be tried or run until you let workflows run again. What was stopped stays stopped.", style = Type.caption, tone = TextTone.Secondary)
        ActButton("Let workflows run again", { acts.press(WorkflowRequest.LetRunAgain(stop)) }, variant = ButtonVariant.Primary, enabled = acts.live)
    } else if (!refused) SText("Let them run again in Sovra on your computer.", tone = TextTone.Secondary)
    Told(WorkflowRequest.RUN_AGAIN, state, acts)
}

@Composable
private fun QuestionsCard(count: Long, onOpen: () -> Unit) {
    val p = LocalPalette.current
    Card(Modifier.fillMaxWidth().border(2.dp, p.warning, RoundedCornerShape(Radius.card))) {
        StateWordView(StateWord(if (count == 1L) "A workflow has a question for you" else "$count questions are waiting for you", TextTone.Warning, WorkflowSign.NeedsYou), style = Type.label)
        SButton(if (count == 1L) "See the question" else "See the questions", onOpen, Modifier.fillMaxWidth().heightIn(min = Layout.touch), variant = ButtonVariant.Primary)
    }
}

@Composable
private fun WorkflowCard(row: WorkflowRow, state: WorkflowsState, acts: WorkflowActs, now: Long, open: Boolean, onOpen: (String) -> Unit) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(Radius.card)
    val broken = row.problem
    var asking by rememberSaveable(row.id) { mutableStateOf(false) }
    if (asking) TurnOffQuestion(row.name, onYes = { asking = false; acts.press(WorkflowRequest.TurnOff(row.id)) }, onNo = { asking = false })
    Column(
        Modifier.fillMaxWidth().heightIn(min = Layout.touch).clip(shape).background(if (open) p.selection else p.surface).border(1.dp, if (open) p.ring else p.border, shape)
            .then(if (broken == null) Modifier.clickable(role = Role.Button, onClickLabel = "Open this workflow") { onOpen(row.id) }.semantics { selected = open } else Modifier)
            .padding(horizontal = Space.medium, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(Space.small),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.small)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.snug)) {
                WorkflowName(row.name)
                row.nextStart?.let { SText(it, style = Type.caption) }
                if (broken == null) StateWords(rowWords(row))
                else {
                    StateWordView(onOrOff(row.on))
                    SText("This workflow cannot be opened.", style = Type.label, tone = TextTone.Warning)
                    SText(broken)
                }
                row.lastRun?.takeIf { broken == null }?.let { last ->
                    if (last.simulated) StateWordView(simulatedWord)
                    SText(last.words, style = Type.caption, tone = TextTone.Secondary)
                    runTimeWords(last.startedAtMs, last.endedAtMs, now)?.let { SText(it.replaceFirstChar(Char::uppercase), style = Type.caption, tone = TextTone.Muted) }
                }
            }
            if (broken == null) SIcon(SovraIcons.Chevron, null, tint = p.mutedText, size = 18.dp)
        }
        if (broken != null && row.on) SButton("Turn off", { asking = true }, Modifier.fillMaxWidth().heightIn(min = Layout.touch), enabled = acts.live, says = "Turn off this workflow")
        if (broken != null) Told(WorkflowRequest.offSubject(row.id), state, acts)
    }
}

@Composable
internal fun TurnOffQuestion(name: ai.sovra.remote.protocol.Quoted, onYes: () -> Unit, onNo: () -> Unit) = AskFirst(
    "Turn off this workflow?", name, "Its runs in progress stop.", yes = "Turn off", danger = true, onYes = onYes, onNo = onNo,
)

// ---------------------------------------------------------------------------------------
// The open questions
// ---------------------------------------------------------------------------------------

@Composable
internal fun WorkflowQuestionsPage(state: WorkflowsState, onOnly: (String) -> Unit, onOpen: (String) -> Unit) {
    val seen = state.questions
    // One question needs no list of one. Only on arriving: a list that is being looked at does
    // not turn into a question under the person's finger when the others are answered elsewhere.
    var arrived by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(seen.value) {
        val found = seen.value ?: return@LaunchedEffect
        if (!arrived && found.more == 0L && found.questions.unreadable == 0) found.questions.items.singleOrNull()?.let { onOnly(it.question) }
        arrived = true
    }
    val list = seen.value ?: return if (seen.problem != null) Quiet(seen.problem, icon = SovraIcons.Computer) else Quiet("Reading the questions…", busy = true)
    if (list.questions.isEmpty && list.more == 0L) return Quiet("Nothing is waiting for your answer.", icon = SovraIcons.Check)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = Space.large), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        seen.problem?.let { item("problem") { NoticeBanner(Tone.Warning, it) } }
        items(list.questions.items, key = { it.question }) { QuestionCard(it, onOpen) }
        item("more") { MoreOnComputer(list.more + list.questions.unreadable) }
    }
}

@Composable
private fun QuestionCard(question: WorkflowQuestion, onOpen: (String) -> Unit) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(Radius.card)
    Column(
        Modifier.testTag("question:${question.question}").fillMaxWidth().clip(shape).background(p.surface).border(1.dp, p.border, shape)
            .clickable(role = Role.Button, onClickLabel = "Open this question") { onOpen(question.question) }
            .padding(horizontal = Space.medium, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(Space.snug),
    ) {
        if (question.simulated) StateWordView(simulatedWord)
        WorkflowName(question.name)
        question.asks?.let { QuotedWords(it, "The workflow asks") }
        question.trouble?.let {
            StateWordView(StateWord(troubleHeading(question, null), TextTone.Warning, WorkflowSign.NeedsYou))
            SText(it)
        }
        if (!question.youMayAnswer) SText(question.whoMayAnswer, style = Type.caption, tone = TextTone.Secondary)
        question.expiresAtMs?.let { SText(answerBy(it), style = Type.caption, tone = TextTone.Secondary) }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.compact)) {
            SText(if (question.whole) "Open" else "Read it all", style = Type.label, tone = TextTone.Link)
            SIcon(SovraIcons.Chevron, null, tint = p.link, size = 16.dp)
        }
    }
}
