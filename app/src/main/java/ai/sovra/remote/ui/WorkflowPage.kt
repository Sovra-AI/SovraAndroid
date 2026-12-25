/*
 * One workflow: where it stands, what needs the person, what may be pressed and why not, its
 * steps as numbered sentences, and everything it can do. The second half is its runs and tries.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.data.PressState
import ai.sovra.remote.data.Seen
import ai.sovra.remote.data.Tone
import ai.sovra.remote.data.WorkflowsState
import ai.sovra.remote.protocol.KindOfWords
import ai.sovra.remote.protocol.Rows
import ai.sovra.remote.protocol.Workflow
import ai.sovra.remote.protocol.WorkflowInUse
import ai.sovra.remote.protocol.WorkflowRequest
import ai.sovra.remote.protocol.WorkflowRunRow
import ai.sovra.remote.protocol.WorkflowStep
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** What to do about something that is not there any more. */
@Composable
internal fun GonePage(words: String, onBackToList: () -> Unit, content: @Composable () -> Unit = {}) = Quiet(words, icon = SovraIcons.Workflow, title = "Not here any more") {
    content()
    SButton("Back to your workflows", onBackToList, Modifier.fillMaxWidth().heightIn(min = Layout.touch))
}

/** The page of something that is still being read, cannot be read or is gone; null once it is there. */
@Composable
internal fun <T> notThere(seen: Seen<T>?, reading: String, onBackToList: () -> Unit): (@Composable () -> Unit)? = when {
    seen?.value != null -> null
    seen?.gone != null -> { { GonePage(seen.gone, onBackToList) } }
    seen?.problem != null -> { { Quiet(seen.problem, icon = SovraIcons.Computer) } }
    seen?.busy == true -> { { Quiet("Sovra is busy on your computer. Asking again in a moment…", busy = true) } }
    else -> { { Quiet(reading, busy = true) } }
}

/** @param alone whether this page has the screen to itself, without the list beside it. */
@Composable
internal fun WorkflowPage(
    id: String, state: WorkflowsState, acts: WorkflowActs, alone: Boolean,
    onRun: (String) -> Unit, onRuns: () -> Unit, onQuestion: (String) -> Unit, onBackToList: () -> Unit,
) {
    val seen = state.workflows[id]
    notThere(seen, "Reading this workflow…", onBackToList)?.let { return it() }
    val workflow = seen!!.value!!
    val now = rememberNow(everyMs = 30_000)
    var stepOpen by rememberSaveable(id) { mutableStateOf<String?>(null) }
    var turningOff by rememberSaveable(id) { mutableStateOf(false) }
    // What is being confirmed, tied to the workflow as it was when it was asked. If the workflow
    // changes meanwhile the question closes: a yes is never taken for something newer.
    var asking by rememberSaveable(id) { mutableStateOf<String?>(null) }
    var askingOf by rememberSaveable(id) { mutableStateOf<String?>(null) }
    var askWords by rememberSaveable(id) { mutableStateOf<String?>(null) }
    val changedWhileAsking = asking != null && askingOf != workflow.hash
    fun ask(what: String, words: String?) { asking = what; askingOf = workflow.hash; askWords = words }
    val close: () -> Unit = { asking = null }
    val subject = WorkflowRequest.workflowSubject(id)
    val pressed = state.presses[subject]
    val sending = pressed?.state == PressState.Sending
    val run: () -> Unit = { workflow.run.ask?.let { ask("run", it) } ?: acts.press(WorkflowRequest.Run(id, workflow.hash)) }
    val turnOn: () -> Unit = { workflow.turnOn.ask?.let { ask("turn_on", it) } ?: acts.press(WorkflowRequest.TurnOn(id, workflow.hash)) }
    val tryIt: () -> Unit = { acts.press(WorkflowRequest.Try(id, workflow.hash)) }

    if (asking == "turn_on" && !changedWhileAsking) return TurnOnQuestion(
        workflow, askWords, acts.live, onYes = { close(); acts.press(WorkflowRequest.TurnOn(id, workflow.hash, confirmed = true)) }, onNo = close,
    )
    if (asking == "run" && !changedWhileAsking) AskFirst(
        "Run this workflow?", workflow.name, askWords.orEmpty(), yes = "Run", danger = false,
        onYes = { close(); acts.press(WorkflowRequest.Run(id, workflow.hash, confirmed = true)) }, onNo = close,
    )
    if (turningOff) TurnOffQuestion(workflow.name, onYes = { turningOff = false; acts.press(WorkflowRequest.TurnOff(id)) }, onNo = { turningOff = false })
    stepOpen?.let { open -> workflow.steps.items.firstOrNull { it.step == open }?.let { WorkflowStepSheet(it) { stepOpen = null } } }

    val headings = remember(workflow.steps) { listHeadings(workflow.steps.items.map { it.under }) }
    val going = state.runs[id]?.value?.runs?.items.orEmpty().filter { it.inProgress }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = Space.large), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        item("top") {
            Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
                seen.problem?.let { NoticeBanner(Tone.Warning, it) }
                if (changedWhileAsking) NoticeBanner(Tone.Warning, "This workflow changed. Look at it again before you decide.", onDismiss = close)
                About(workflow, now)
                if (id in state.fillingIn) NoticeBanner(Tone.Info, "Sovra’s helper is still filling in the steps.")
                workflow.questions.forEachIndexed { at, question -> WaitingForYou(if (workflow.questions.size > 1) at + 1 else null) { onQuestion(question) } }
                // Beside the list, the list already says this and has the button.
                if (alone) state.list.value?.stopped?.let { StoppedCard(it, state.presses[WorkflowRequest.RUN_AGAIN], acts) }
                PressNote(
                    pressed, acts.live, onAgain = { acts.again(subject) }, onDismiss = { acts.dismiss(subject) },
                    offer = when ((pressed?.state as? PressState.Refused)?.outcome?.kind?.let(::afterRefusal)) {
                        AfterRefusal.TryIt -> ("Try it" to tryIt).takeIf { tryButton(workflow).can }
                        AfterRefusal.TurnOn -> ("Turn on" to turnOn).takeIf { turnOnButton(workflow).can }
                        AfterRefusal.Ask -> "Answer Sovra’s question" to {
                            ask(if (pressed.request is WorkflowRequest.TurnOn) "turn_on" else "run", pressed.state.outcome.reason)
                        }
                        else -> null
                    },
                )
                going.forEach { Going(it, state, acts, now) { onRun(it.run) } }
                Buttons(workflow, acts.live && !sending, tryIt, run, turnOn) { turningOff = true }
                state.presses[WorkflowRequest.offSubject(id)]?.let { off ->
                    PressNote(off, acts.live, onAgain = { acts.again(off.request.subject) }, onDismiss = { acts.dismiss(off.request.subject) })
                }
            }
        }
        val runsNow = otherVersion(workflow)
        item("steps") { ListHeading(if (workflow.on && workflow.changesNotInUse) "With the changes, step by step" else "What it does, step by step") }
        item("when") { StepSurface(0, null, null) { SText(workflow.start.text); if (workflow.start.cut) Cut() } }
        itemsIndexed(workflow.steps.items, key = { _, step -> "s:${step.step}" }) { at, step ->
            StepSurface(step.depth, headings[at], onClick = { stepOpen = step.step }) {
                StepSentence(step.number, step.text, step.cut)
                Marks(step.marks)
                Notes(step.notes)
            }
        }
        item("rest") {
            Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
                MoreOnComputer(workflow.steps.unreadable)
                if (!workflow.notes.isEmpty) Part("About the whole workflow") { Notes(workflow.notes) }
                runsNow?.let { RunsNow(it, workflow.on) }
                Part("What this can do") { CanDo(workflow.canDo) }
                WhatIsNew(workflow)
                ListRow("Runs and tries", "What it did, and when", icon = SovraIcons.Chats, onClick = onRuns)
            }
        }
    }
}

@Composable
internal fun Cut() = SText("Shortened here. All of it is on your computer.", style = Type.caption, tone = TextTone.Secondary)

@Composable
internal fun Notes(notes: Rows<KindOfWords>) {
    notes.items.forEach { SText(noteWords(it), style = Type.caption, tone = noteTone(it)) }
    MoreOnComputer(notes.unreadable)
}

@Composable
private fun About(workflow: Workflow, now: Long) = Card(Modifier.fillMaxWidth()) {
    WorkflowName(workflow.name, Type.sectionTitle, heading = true)
    workflow.description?.let { QuotedWords(it, "What its maker says about it") }
    StateWords(listOfNotNull(onOrOff(workflow.on), StateWord("Changes not in use yet", TextTone.Secondary, WorkflowSign.Edit).takeIf { workflow.changesNotInUse }))
    workflow.inUse?.let { used ->
        SText(used.words + (used.atMs?.let { " " + agoWords(it, now).replaceFirstChar(Char::uppercase) + "." } ?: ""), style = Type.caption, tone = TextTone.Secondary)
    }
    workflow.tried.let { tried ->
        SText(
            when {
                tried == null -> "Not tried yet as it is now."
                tried.worked -> "Tried as it is now, and it worked."
                else -> "Tried as it is now, and it did not work."
            } + (tried?.atMs?.let { " " + agoWords(it, now).replaceFirstChar(Char::uppercase) + "." } ?: ""),
            style = Type.caption, tone = TextTone.Secondary,
        )
        tried?.problem?.takeIf { !tried.worked }?.let { SText(it, style = Type.caption, tone = TextTone.Warning) }
    }
    if (workflow.helperBuilt) SText(
        "Worth knowing: Sovra’s helper built parts of this." + if (!workflow.on || workflow.changesNotInUse) " Read what it can do before you turn it on." else "", style = Type.caption,
    )
    if (workflow.suggestions > 0) StateWordView(changeWaiting)
}

@Composable
internal fun WaitingForYou(number: Int?, onOpen: () -> Unit) {
    val p = LocalPalette.current
    Card(Modifier.fillMaxWidth().border(2.dp, p.warning, RoundedCornerShape(Radius.card))) {
        StateWordView(StateWord(NEEDS_YOU, TextTone.Warning, WorkflowSign.NeedsYou), style = Type.label)
        SButton(if (number == null) "See the question" else "See question $number", onOpen, Modifier.fillMaxWidth().heightIn(min = Layout.touch), variant = ButtonVariant.Primary)
    }
}

/** A run or a try that is going on now, with the way to watch it and to stop it. */
@Composable
private fun Going(row: WorkflowRunRow, state: WorkflowsState, acts: WorkflowActs, now: Long, onWatch: () -> Unit) = Card(Modifier.fillMaxWidth()) {
    if (row.simulated) StateWordView(simulatedWord)
    val sign = if (row.questions > 0) WorkflowSign.NeedsYou else if (row.waitingItsTurn) WorkflowSign.Waiting else WorkflowSign.Running
    StateWordView(StateWord(row.words, TextTone.Primary, sign), style = Type.label)
    SText(listOfNotNull(row.started, runTimeWords(row.startedAtMs, null, now, row.waitingItsTurn)?.replaceFirstChar(Char::uppercase)).joinToString(" "), style = Type.caption, tone = TextTone.Secondary)
    SameSize({ SButton("Watch", onWatch, it, hint = "See it step by step") }, { StopButton(row.run, row.simulated, acts, state, it) })
    StopNote(row.run, state, acts)
}

/** Stopping a real run asks first. A try changes nothing, so it stops at once. */
@Composable
internal fun StopButton(run: String, simulated: Boolean, acts: WorkflowActs, state: WorkflowsState, modifier: Modifier = Modifier) {
    var asking by rememberSaveable(run) { mutableStateOf(false) }
    val stop: () -> Unit = { asking = false; acts.press(WorkflowRequest.StopRun(run)) }
    if (asking) AskFirst("Stop this run?", null, "It stops where it is. What it has already done stays done.", yes = "Stop", danger = true, onYes = stop, onNo = { asking = false }, no = "Keep going")
    SButton(
        "Stop", { if (simulated) stop() else asking = true }, modifier, variant = ButtonVariant.Danger, says = if (simulated) "Stop this try" else "Stop this run",
        enabled = acts.live && state.presses[WorkflowRequest.stopSubject(run)]?.state != PressState.Sending,
    )
}

@Composable
internal fun StopNote(run: String, state: WorkflowsState, acts: WorkflowActs) {
    val subject = WorkflowRequest.stopSubject(run)
    PressNote(state.presses[subject], acts.live, onAgain = { acts.again(subject) }, onDismiss = { acts.dismiss(subject) })
}

@Composable
private fun Buttons(workflow: Workflow, live: Boolean, tryIt: () -> Unit, run: () -> Unit, turnOn: () -> Unit, turnOff: () -> Unit) = Card(Modifier.fillMaxWidth()) {
    val trying = tryButton(workflow)
    val running = runButton(workflow)
    val turning = turnOnButton(workflow)
    // One button leads: the next thing to do. The others are there, and quieter. None leads
    // when nothing can be pressed: the reasons under them do.
    val first = if (running.can) "run" else if (turning.can) "on" else if (trying.can) "try" else null
    fun look(which: String) = if (which == first) ButtonVariant.Primary else ButtonVariant.Secondary
    ActButton("Try it", tryIt, look("try"), live && trying.can, trying.reasons.ifEmpty { listOf("Goes through it without changing or sending anything.") })
    ActButton("Run", run, look("run"), live && running.can, running.reasons)
    ActButton("Turn on", turnOn, look("on"), live && turning.can, turning.reasons)
    if (workflow.on) ActButton("Turn off", turnOff, enabled = live)
}

/** What it can do that the version in use could not, or that nobody can say. */
@Composable
private fun WhatIsNew(workflow: Workflow) {
    val known = workflow.inUse?.notRead == null
    if (known && workflow.canNowDoMore.isEmpty) return
    Part("What it can do now that it could not before") { if (known) Sentences(workflow.canNowDoMore) else SText(CANNOT_TELL_WHAT_IS_NEW) }
}

/** How the version in use reads, to compare with the steps above it. Only words: nothing in it can be pressed. */
@Composable
private fun RunsNow(version: WorkflowInUse, on: Boolean) = Part(if (on) "What runs now" else "The version last turned on", Modifier.testTag("what-runs-now")) {
    version.notRead?.let { SText(it) }
    version.lines?.let { lines ->
        lines.items.forEach { line ->
            Column(Modifier.padding(start = 12.dp * line.depth.coerceAtMost(DEEPEST)).semantics(mergeDescendants = true) {}) {
                line.number?.let { StepSentence(it, line.text, line.cut) } ?: run { SText(line.text); if (line.cut) Cut() }
            }
        }
        MoreOnComputer(lines.unreadable)
    }
}

/** Everything it can do, whole, above the button that turns it on. */
@Composable
private fun TurnOnQuestion(workflow: Workflow, words: String?, live: Boolean, onYes: () -> Unit, onNo: () -> Unit) {
    BackHandler(onBack = onNo)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = Space.large), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        SText("Turn on this workflow?", Modifier.semantics { heading() }, style = Type.sectionTitle)
        WorkflowName(workflow.name)
        words?.let { SText(it) }
        Part("What this can do") { CanDo(workflow.canDo) }
        WhatIsNew(workflow)
        SButton("Turn on", onYes, Modifier.fillMaxWidth().heightIn(min = Layout.touch), variant = ButtonVariant.Primary, enabled = live && turnOnButton(workflow).can)
        SButton("Not now", onNo, Modifier.fillMaxWidth().heightIn(min = Layout.touch))
    }
}

// ---------------------------------------------------------------------------------------
// Steps, on a workflow and on a run
// ---------------------------------------------------------------------------------------

/** From this many lists deep on, a step is not moved in further: its number still says where it stands. */
private const val DEEPEST = 4

/** One step in the list, moved in under its **If**, with "Then" or "Otherwise" once above the first of a list. */
@Composable
internal fun StepSurface(depth: Int, heading: String?, onClick: (() -> Unit)?, content: @Composable () -> Unit) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(Radius.card)
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        repeat(depth.coerceAtMost(DEEPEST)) { Box(Modifier.width(10.dp).fillMaxHeight()) { Box(Modifier.width(2.dp).fillMaxHeight().background(p.border)) } }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.compact)) {
            heading?.let { SText(it, Modifier.padding(top = Space.compact, start = Space.compact).semantics { heading() }, style = Type.label, tone = TextTone.Link) }
            Column(
                Modifier.fillMaxWidth().heightIn(min = Layout.touch).clip(shape).background(p.surface).border(1.dp, p.border, shape)
                    .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClickLabel = "See everything about this step", onClick = onClick) else Modifier)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(Space.snug, Alignment.CenterVertically),
            ) { content() }
        }
    }
}

/** The number beside the sentence, or above it when large text leaves too little room beside it. */
@Composable
internal fun StepSentence(number: String, text: String, cut: Boolean) {
    val says = Modifier.semantics { contentDescription = "Step $number" }
    if (LocalDensity.current.fontScale >= 1.5f) {
        SText(number, says, style = Type.label, tone = TextTone.Secondary)
        SText(text)
    } else Row(horizontalArrangement = Arrangement.spacedBy(Space.small)) {
        SText(number, says.widthIn(min = 20.dp).padding(top = 2.dp), style = Type.label, tone = TextTone.Secondary)
        SText(text, Modifier.weight(1f))
    }
    if (cut) Cut()
}

@Composable
private fun WorkflowStepSheet(step: WorkflowStep, onClose: () -> Unit) = DetailSheet("Step ${step.number}", onClose) {
    step.under?.let { SText(it.words, style = Type.label, tone = TextTone.Link) }
    SText(step.text)
    if (step.cut) Cut()
    Marks(step.marks)
    if (!step.notes.isEmpty) Column(verticalArrangement = Arrangement.spacedBy(Space.small)) { step.notes.items.forEach { SText(noteWords(it), tone = noteTone(it)) }; MoreOnComputer(step.notes.unreadable) }
    if (step.notes.items.any { it.kind == "fill_in" || it.kind == "fix" }) SText(ON_YOUR_COMPUTER, tone = TextTone.Secondary)
}

// ---------------------------------------------------------------------------------------
// Runs and tries
// ---------------------------------------------------------------------------------------

@Composable
internal fun WorkflowRunsPage(id: String, state: WorkflowsState, live: Boolean, onRun: (String) -> Unit, onOlder: () -> Unit, onBackToList: () -> Unit) {
    val seen = state.runs[id]
    notThere(seen, "Reading what it did…", onBackToList)?.let { return it() }
    val runs = seen!!.value!!
    if (runs.runs.isEmpty && runs.notStarted.isEmpty) return Quiet("Nothing yet. When you run it or try it, what it did shows here.", icon = SovraIcons.Workflow)
    val now = rememberNow(everyMs = 30_000)
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = Space.large), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        item("top") {
            Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
                runs.name?.let { WorkflowName(it) }
                seen.problem?.let { NoticeBanner(Tone.Warning, it) }
            }
        }
        items(runs.runs.items, key = { "r:${it.run}" }) { RunCard(it, now) { onRun(it.run) } }
        item("older") {
            Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
                MoreOnComputer(runs.runs.unreadable)
                if (runs.next != null) ActButton(
                    if (id in state.readingOlder) "Reading older runs…" else "Show older runs", onOlder, ButtonVariant.Ghost, enabled = live && id !in state.readingOlder,
                    reasons = if (runs.older > 0) listOf("${runs.older} older") else emptyList(),
                )
            }
        }
        if (!runs.notStarted.isEmpty) item("not-started") {
            Part("Starts that did not happen") {
                runs.notStarted.items.forEach {
                    Column {
                        SText(it.why)
                        SText(agoWords(it.atMs, now).replaceFirstChar(Char::uppercase), style = Type.caption, tone = TextTone.Secondary)
                    }
                }
                MoreOnComputer(runs.notStarted.unreadable)
            }
        }
    }
}

@Composable
private fun RunCard(run: WorkflowRunRow, now: Long, onOpen: () -> Unit) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(Radius.card)
    Row(
        Modifier.fillMaxWidth().heightIn(min = Layout.touch).clip(shape).background(p.surface).border(1.dp, p.border, shape)
            .clickable(role = Role.Button, onClickLabel = if (run.simulated) "Open this try" else "Open this run", onClick = onOpen)
            .padding(horizontal = Space.medium, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.small),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.compact)) {
            if (run.simulated) StateWordView(simulatedWord)
            if (run.questions > 0) StateWordView(StateWord(NEEDS_YOU, TextTone.Warning, WorkflowSign.NeedsYou))
            SText(run.words, style = Type.label)
            run.started?.let { SText(it, style = Type.caption, tone = TextTone.Secondary) }
            runTimeWords(run.startedAtMs, run.endedAtMs, now, run.waitingItsTurn)?.let { SText(it.replaceFirstChar(Char::uppercase), style = Type.caption, tone = TextTone.Muted) }
        }
        SIcon(SovraIcons.Chevron, null, tint = p.mutedText, size = 18.dp)
    }
}
