/*
 * One open question. Sovra's own description of what a yes does, and every place it can reach,
 * stands above the buttons, and nothing that lets the workflow go on can be pressed before the
 * start and the end of all that were on screen. A no never waits for that: the answers stay on
 * screen under the question, so refusing is one press from the moment the question is there.
 * The workflow's own question can say anything, so it is set apart as somebody else's words.
 *
 * An answer is always a press on this page: never from the notification, never by itself.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.data.PressState
import ai.sovra.remote.data.Tone
import ai.sovra.remote.data.WorkflowsState
import ai.sovra.remote.protocol.AnswerShape
import ai.sovra.remote.protocol.FieldType
import ai.sovra.remote.protocol.FieldValue
import ai.sovra.remote.protocol.QuestionAbout
import ai.sovra.remote.protocol.QuestionAnswer
import ai.sovra.remote.protocol.QuestionField
import ai.sovra.remote.protocol.Quoted
import ai.sovra.remote.protocol.WorkflowQuestion
import ai.sovra.remote.protocol.WorkflowRequest
import ai.sovra.remote.protocol.fieldProblem
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

@Composable
internal fun WorkflowQuestionPage(id: String, state: WorkflowsState, acts: WorkflowActs, onRun: (String) -> Unit, onBackToList: () -> Unit) {
    val seen = state.question[id]
    val subject = WorkflowRequest.questionSubject(id)
    val pressed = state.presses[subject]
    // The run stays known after the question is answered and gone.
    var run by rememberSaveable(id) { mutableStateOf<String?>(null) }
    seen?.value?.run?.let { if (run != it) run = it }
    val seeRun: @Composable (ButtonVariant) -> Unit = { look -> run?.let { SButton("See what it does now", { onRun(it) }, Modifier.fillMaxWidth().heightIn(min = Layout.touch), variant = look) } }
    (pressed?.state as? PressState.Done)?.let { done ->
        // Moving a try on is what happens without an answer, so it is not called one.
        return Quiet(done.outcome.words, icon = SovraIcons.Check, title = if (pressed.request is WorkflowRequest.MoveOn) "The try goes on" else "Your answer was sent") {
            seeRun(ButtonVariant.Primary)
            SButton("Back to your workflows", onBackToList, Modifier.fillMaxWidth().heightIn(min = Layout.touch))
        }
    }
    if (seen?.gone != null) return Quiet(seen.gone, icon = SovraIcons.Workflow, title = "Nothing left to answer") {
        PressNote(pressed, acts.live, onAgain = { acts.again(subject) }, onDismiss = { acts.dismiss(subject) })
        seeRun(ButtonVariant.Primary)
        SButton("Back to your workflows", onBackToList, Modifier.fillMaxWidth().heightIn(min = Layout.touch))
    }
    notThere(seen, "Reading the question…", onBackToList)?.let { return it() }
    val question = seen!!.value!!
    val scroll = rememberScrollState()

    // What was in sight, and where the first line stands and the last one ends. Kept for this exact
    // question, also while its page is closed: with another content it is read again from nothing.
    var sight by key(question.content) { rememberSaveable(stateSaver = inSightSaver) { mutableStateOf(InSight()) } }
    var first by remember(question.content) { mutableFloatStateOf(Float.MAX_VALUE) }
    var last by remember(question.content) { mutableFloatStateOf(Float.MAX_VALUE) }
    val hint = readHint(sight)
    var shown by rememberSaveable(id) { mutableStateOf<String?>(null) }
    var changed by rememberSaveable(id) { mutableStateOf(false) }
    val reply = replyTo(question)
    val can = acts.live && pressed?.state != PressState.Sending && pressed?.state !is PressState.NoAnswer
    val answers: @Composable (Modifier) -> Unit = { AnswerButtons(question, reply, can, hint, it) { answer -> acts.press(WorkflowRequest.Answer(question.question, question.content!!, answer)) } }
    // What came of a press stands where it can be seen without moving on in a question that is
    // not read yet: going to the end by itself would count as having read it.
    val noteOnTop = remember(pressed?.state) { hint != null }
    val noteInView = remember { BringIntoViewRequester() }
    LaunchedEffect(pressed?.state) { if (pressed != null) noteInView.bringIntoView() }
    val note: @Composable () -> Unit = {
        Box(Modifier.fillMaxWidth().bringIntoViewRequester(noteInView)) { PressNote(pressed, acts.live, onAgain = { acts.again(subject) }, onDismiss = { acts.dismiss(subject) }) }
    }
    val dismissOnScroll = rememberDismissKeyboardOnScroll()
    BoxWithConstraints(Modifier.fillMaxSize().dismissKeyboardOnTap()) {
        val room = constraints.maxHeight
        var above by remember { mutableIntStateOf(0) }
        var below by remember { mutableIntStateOf(0) }
        // Large words can make the explanation of a try as tall as the question. Then only
        // Simulated stays, and the explanation scrolls with the page.
        var tall by remember(room) { mutableStateOf(false) }
        val answered = answering(question) == Answering.Buttons
        // Under the question while enough of it stays in view. Otherwise they scroll with it.
        val pinned = answered && room - above - below >= room * LEAST_IN_VIEW
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
            if (question.simulated) Box(Modifier.onSizeChanged { above = it.height; if (it.height > room * MOST_ON_TOP) tall = true }) { SimulatedBanner(TRY_MEANS.takeIf { !tall }) }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val density = LocalDensity.current
                val page by rememberUpdatedState(with(density) { maxHeight.toPx() })
                val line = with(density) { Type.body.lineHeight.toPx() }
                LaunchedEffect(question.content, line) {
                    // Back to the top first: how far the earlier content was read says nothing about this one.
                    if (shown != null && shown != question.content) {
                        changed = true
                        scroll.scrollTo(0)
                    }
                    shown = question.content
                    snapshotFlow { sight.and(scroll.value.toFloat(), page, first, line, last) }.collect { sight = it }
                }
                Column(Modifier.fillMaxSize().nestedScroll(dismissOnScroll).verticalScroll(scroll).padding(bottom = Space.large), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                    if (question.simulated && tall) SText(TRY_MEANS, Modifier.padding(horizontal = Space.compact), style = Type.caption)
                    seen.problem?.let { NoticeBanner(Tone.Warning, it) }
                    if (changed) NoticeBanner(Tone.Warning, "This question changed. Read it again before you answer.") { changed = false }
                    if (pressed != null && noteOnTop) note()
                    // Drawn anew for another content, so where it stands is never that of the one before.
                    key(question.content) {
                        // The lines count, not the edges of the cards around them: TalkBack brings
                        // no more than a line into view.
                        val edge = with(density) { Space.medium.toPx() }
                        WhoAsks(question, state, Modifier.onGloballyPositioned { first = it.positionInParent().y + edge })
                        question.about?.let { Part(aboutHeading(question)) { WhatItDoes(it) } }
                        if (question.aboutUnreadable) Part(aboutHeading(question)) { SText(CANNOT_SHOW_ABOUT) }
                        WhenItEnds(question, Modifier.onGloballyPositioned { last = it.positionInParent().y + it.size.height })
                    }
                    when (answering(question)) {
                        Answering.SomeoneElse -> SText(question.whoMayAnswer, style = Type.label)
                        Answering.OnTheComputer, Answering.ReadItAll -> SText(ANSWER_ON_COMPUTER, style = Type.label)
                        Answering.Buttons -> {
                            reply.boxes(can && !question.aboutUnreadable)
                            if (pressed != null && !noteOnTop) note()
                            if (!pinned) answers(Modifier.onSizeChanged { below = it.height })
                            if (showsSilence(question)) ActButton(
                                "See what happens if nobody answers", { acts.press(WorkflowRequest.MoveOn(question.question, question.content!!)) }, ButtonVariant.Ghost, enabled = can && hint == null && !question.aboutUnreadable,
                                reasons = listOf(if (question.aboutUnreadable) ON_THE_COMPUTER_ONLY else hint?.let { "$it." } ?: "Goes on now as if nobody had answered."),
                            )
                        }
                    }
                }
            }
            if (pinned) answers(Modifier.onSizeChanged { below = it.height })
        }
    }
}

/** How much of the page the question keeps for itself while the answers stay under it. */
private const val LEAST_IN_VIEW = 0.3f

/** How much of the page the heading of a try takes at most. */
private const val MOST_ON_TOP = 0.2f

private const val TRY_MEANS = "This is a try. Your answer counts only for the try and changes nothing."

private val inSightSaver = listSaver<InSight, Boolean>(save = { listOf(it.start, it.end) }, restore = { InSight(it[0], it[1]) })

/** Beside a button that lets the workflow go on, where a part of what it does cannot be shown here at all. */
internal const val ON_THE_COMPUTER_ONLY = "Only on your computer."

/** Which workflow and step, then its own question, or what went wrong in Sovra's words. */
@Composable
private fun WhoAsks(question: WorkflowQuestion, state: WorkflowsState, modifier: Modifier) = Card(modifier.fillMaxWidth()) {
    val number = state.run[question.run]?.value?.steps?.items?.firstOrNull { it.step == question.step }?.number
    WorkflowName(question.name)
    question.asks?.let {
        SText(if (number == null) "The workflow asks" else "The workflow asks, at step $number", style = Type.caption, tone = TextTone.Secondary)
        QuotedWords(it, "The workflow asks", style = Type.sectionTitle)
    }
    question.trouble?.let {
        StateWordView(StateWord(troubleHeading(question, number), TextTone.Warning, WorkflowSign.NeedsYou), style = Type.label)
        troubleStep(question, number)?.let { step -> SText(step, style = Type.caption, tone = TextTone.Secondary) }
        SText(it)
    }
}

@Composable
private fun WhatItDoes(about: QuestionAbout) {
    SText(about.text)
    if (about.places.isNotEmpty()) SText("Every folder or address it can reach", style = Type.label)
    about.places.forEach { place ->
        Row(horizontalArrangement = Arrangement.spacedBy(Space.small)) {
            FirstLineIcon(SovraIcons.Folder, LocalPalette.current.link, 18, Type.body)
            SText(place, Modifier.weight(1f))
        }
    }
    if (about.cannotBeUndone) StateWordView(StateWord("Cannot be undone", TextTone.Danger, WorkflowSign.NeedsYou), style = Type.label)
    if (about.leavesThisComputer) StateWordView(StateWord("Leaves this computer", TextTone.Warning, WorkflowSign.Leaves), style = Type.label)
}

@Composable
private fun WhenItEnds(question: WorkflowQuestion, modifier: Modifier) {
    val ends = question.expiresAtMs
    Column(modifier.padding(horizontal = Space.compact), verticalArrangement = Arrangement.spacedBy(Space.compact)) {
        if (ends == null && question.then == null) SText("This waits as long as it takes.", style = Type.caption, tone = TextTone.Secondary)
        ends?.let { SText(answerBy(it), style = Type.caption) }
        question.then?.let { SText(it.text, style = Type.caption, tone = TextTone.Secondary) }
    }
}

/** What the person has put together so far. [missing] says what is still needed before it can be sent. */
private class Reply(val label: String, val answer: QuestionAnswer?, val missing: String?, val boxes: @Composable (enabled: Boolean) -> Unit = {})

/** Kept by the question and what it says, so what was picked or typed stays while the answers move, through a refusal, a turn of the phone and Android putting the app away. */
@Composable
private fun replyTo(question: WorkflowQuestion): Reply = when (val shape = question.answer) {
    is AnswerShape.Choice -> {
        var picked by key(question.content) { rememberSaveable(question.question) { mutableStateOf<Long?>(null) } }
        Reply("Send this answer", picked?.let { QuestionAnswer.Choice(it) }, "Choose one first, or say No.".takeIf { picked == null }) { enabled ->
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                shape.options.items.forEach { option -> Option(option.label, picked == option.option, enabled) { picked = option.option } }
                MoreOnComputer(shape.options.unreadable)
            }
        }
    }
    is AnswerShape.Form -> {
        val boxes = shape.fields.map { FormBox(it, rememberSaveable(question.question, it.field, it.type.wire) { mutableStateOf("") }, rememberSaveable(question.question, it.field, it.type.wire) { mutableStateOf(null) }) }
        val values = boxes.map { it.value }
        val problem = formProblem(values)
        Reply("Send these answers", QuestionAnswer.Form(values.filterNotNull()).takeIf { problem == null }, problem) { enabled -> boxes.forEach { FormBoxView(it, enabled) } }
    }
    else -> Reply("Yes", QuestionAnswer.Yes, null)
}

/** The answers themselves. Only what ends the run can be pressed while there is a [hint] to read first, or while part of what it does cannot be shown. */
@Composable
private fun AnswerButtons(question: WorkflowQuestion, reply: Reply, can: Boolean, hint: String?, modifier: Modifier, send: (QuestionAnswer) -> Unit) = Column(modifier, verticalArrangement = Arrangement.spacedBy(Space.small)) {
    val shape = question.answer
    val waits = if (question.aboutUnreadable) ON_THE_COMPUTER_ONLY else hint?.let { "$it." } ?: reply.missing
    waits?.let { SText(it, style = Type.caption, tone = TextTone.Secondary) }
    val whyNot = if (can) waits?.removeSuffix(".") else "Not available right now"
    if (shape is AnswerShape.Decision) shape.choices.forEach { choice ->
        SButton(choice.label, { send(QuestionAnswer.Decision(choice.choice)) }, Modifier.fillMaxWidth().heightIn(min = Layout.touch), enabled = can && (waits == null || choice.stops), whyNot = whyNot)
    } else SameSize(
        // The same size and the same look: neither answer is put forward.
        { SButton(reply.label, { reply.answer?.let(send) }, it, enabled = can && waits == null, whyNot = whyNot, hint = if (shape == AnswerShape.YesOrNo) "Say yes" else null) },
        { SButton("No", { send(QuestionAnswer.No) }, it, enabled = can, whyNot = whyNot, hint = "Say no and end the run") },
    )
}

@Composable
private fun Option(label: Quoted, picked: Boolean, enabled: Boolean, onPick: () -> Unit) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(Radius.button)
    Row(
        Modifier.fillMaxWidth().heightIn(min = Layout.touch).clip(shape).background(if (picked) p.selection else p.surface).border(1.dp, if (picked) p.ring else p.border, shape)
            .selectable(picked, enabled = enabled, role = Role.RadioButton, onClick = onPick).padding(horizontal = 12.dp, vertical = Space.small),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.small),
    ) {
        RadioButton(picked, null, enabled = enabled, colors = RadioButtonDefaults.colors(selectedColor = p.link, unselectedColor = p.controlBorder))
        QuotedWords(label, "One of the workflow’s answers", Modifier.weight(1f))
    }
}

/** One box of a form, and what is in it now; null while it is empty. */
private class FormBox(val asks: QuestionField, text: MutableState<String>, yes: MutableState<Boolean?>) {
    var text by text
    var yes by yes
    val value: FieldValue? get() = formValues(listOf(asks), mapOf(asks.field to text), yes?.let { mapOf(asks.field to it) } ?: emptyMap()).single()
}

@Composable
private fun FormBoxView(box: FormBox, enabled: Boolean) = Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.compact)) {
    val field = box.asks
    QuotedWords(field.label, "The workflow asks for", style = Type.label)
    if (field.type == FieldType.YesNo) {
        Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(Space.small)) {
            Pick("Yes", box.yes == true, enabled, Modifier.weight(1f)) { box.yes = true }
            Pick("No", box.yes == false, enabled, Modifier.weight(1f)) { box.yes = false }
        }
    } else {
        val number = field.type == FieldType.Number
        TypeHere(
            box.text, { box.text = it }, "${field.label.text}. ${if (number) "A number" else "Text"}", enabled,
            hint = if (number) "For example 12.50" else "Write here", keyboard = if (number) KeyboardType.Decimal else KeyboardType.Text,
            problem = box.value?.let(::fieldProblem), lines = if (number) 1 else 6,
        )
    }
}

@Composable
private fun Pick(label: String, picked: Boolean, enabled: Boolean, modifier: Modifier, onPick: () -> Unit) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(Radius.button)
    Row(
        modifier.heightIn(min = Layout.touch).clip(shape).background(if (picked) p.selection else p.surface).border(1.dp, if (picked) p.ring else p.border, shape)
            .selectable(picked, enabled = enabled, role = Role.RadioButton, onClick = onPick).padding(horizontal = Space.small),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.compact),
    ) {
        RadioButton(picked, null, enabled = enabled, colors = RadioButtonDefaults.colors(selectedColor = p.link, unselectedColor = p.controlBorder))
        SText(label, style = Type.label)
    }
}

/** A text box with its label above it, and what is wrong with it under it. */
@Composable
internal fun TypeHere(
    text: String, onChange: (String) -> Unit, says: String, enabled: Boolean,
    hint: String = "Write here", keyboard: KeyboardType = KeyboardType.Text, problem: String? = null, lines: Int = 1,
) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(Radius.button)
    Box(
        Modifier.fillMaxWidth().heightIn(min = Layout.touch).clip(shape).background(p.canvas).border(1.dp, if (problem != null) p.danger else p.controlBorder, shape)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (text.isEmpty()) SText(hint, tone = TextTone.Muted)
        BasicTextField(
            text, onChange,
            Modifier.fillMaxWidth().semantics { contentDescription = says; if (problem != null) error(problem) },
            enabled = enabled, singleLine = lines == 1, maxLines = lines, keyboardOptions = KeyboardOptions(keyboardType = keyboard),
            textStyle = Type.body.copy(color = p.text), cursorBrush = SolidColor(p.ring),
        )
    }
    problem?.let { SText(it, style = Type.caption, tone = TextTone.Danger) }
}
