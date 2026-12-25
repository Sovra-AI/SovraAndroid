/*
 * One open question. Sovra's own description of what a yes does, and every place it can reach,
 * stands above the buttons, and no answer can be pressed before the end of it was on screen.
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.onGloballyPositioned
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
        return Quiet(done.outcome.words, icon = SovraIcons.Check, title = "Your answer was sent") {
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

    // How far down the page has been on screen, and where the description ends. Kept for this
    // exact question: when its content changes, it has to be read again from the top.
    var aboutEnd by remember(question.content) { mutableFloatStateOf(if (question.about == null) 0f else Float.MAX_VALUE) }
    var read by rememberSaveable(id, question.content) { mutableStateOf(question.about == null) }
    var shown by rememberSaveable(id) { mutableStateOf<String?>(null) }
    var changed by rememberSaveable(id) { mutableStateOf(false) }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        if (question.simulated) SimulatedBanner("This is a try. Your answer counts only for the try and changes nothing.")
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val page by rememberUpdatedState(with(LocalDensity.current) { maxHeight.toPx() })
            LaunchedEffect(question.content) {
                // Back to the top first: how far the earlier content was read says nothing about this one.
                if (shown != null && shown != question.content) {
                    changed = true
                    scroll.scrollTo(0)
                }
                shown = question.content
                snapshotFlow { scroll.value + page >= aboutEnd }.collect { if (it) read = true }
            }
            Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(bottom = Space.large), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                seen.problem?.let { NoticeBanner(Tone.Warning, it) }
                if (changed) NoticeBanner(Tone.Warning, "This question changed. Read it again before you answer.") { changed = false }
                WhoAsks(question, state)
                question.about?.let { about ->
                    Part(
                        aboutHeading(question),
                        Modifier.onGloballyPositioned { aboutEnd = it.positionInParent().y + it.size.height },
                    ) { WhatItDoes(about) }
                }
                WhenItEnds(question)
                when (answering(question)) {
                    Answering.SomeoneElse -> SText(question.whoMayAnswer, style = Type.label)
                    Answering.OnTheComputer, Answering.ReadItAll -> SText(ANSWER_ON_COMPUTER, style = Type.label)
                    Answering.Buttons -> Answers(
                        question, enabled = acts.live && read && pressed?.state != PressState.Sending && pressed?.state !is PressState.NoAnswer,
                        note = {
                            PressNote(pressed, acts.live, onAgain = { acts.again(subject) }, onDismiss = { acts.dismiss(subject) })
                            if (!read) SText("Read what it does first. Scroll down to the end.", style = Type.caption, tone = TextTone.Secondary)
                        },
                        send = { acts.press(WorkflowRequest.Answer(question.question, question.content!!, it)) },
                        moveOn = { acts.press(WorkflowRequest.MoveOn(question.question, question.content!!)) },
                    )
                }
            }
        }
    }
}

/** Which workflow and step, then its own question, or what went wrong in Sovra's words. */
@Composable
private fun WhoAsks(question: WorkflowQuestion, state: WorkflowsState) = Card(Modifier.fillMaxWidth()) {
    val number = state.run[question.run]?.value?.steps?.items?.firstOrNull { it.step == question.step }?.number
    WorkflowName(question.name)
    question.asks?.let {
        SText(if (number == null) "The workflow asks" else "The workflow asks, at step $number", style = Type.caption, tone = TextTone.Secondary)
        QuotedWords(it, "The workflow asks", style = Type.sectionTitle)
    }
    question.trouble?.let {
        StateWordView(StateWord(if (number == null) "A step did not work" else "Step $number did not work", TextTone.Warning, WorkflowSign.NeedsYou), style = Type.label)
        SText(it)
    }
}

@Composable
private fun WhatItDoes(about: QuestionAbout) {
    SText(about.text)
    about.places.forEach { place ->
        Row(horizontalArrangement = Arrangement.spacedBy(Space.small)) {
            SIcon(SovraIcons.Folder, null, Modifier.padding(top = 3.dp), tint = LocalPalette.current.link, size = 18.dp)
            SText(place, Modifier.weight(1f))
        }
    }
    if (about.cannotBeUndone) StateWordView(StateWord("Cannot be undone", TextTone.Danger, WorkflowSign.NeedsYou), style = Type.label)
    if (about.leavesThisComputer) StateWordView(StateWord("Leaves this computer", TextTone.Warning, WorkflowSign.Next), style = Type.label)
}

@Composable
private fun WhenItEnds(question: WorkflowQuestion) {
    val ends = question.expiresAtMs
    Column(Modifier.padding(horizontal = Space.compact), verticalArrangement = Arrangement.spacedBy(Space.compact)) {
        if (ends == null && question.then == null) SText("It waits until you answer.", style = Type.caption, tone = TextTone.Secondary)
        ends?.let { SText(answerBy(it), style = Type.caption) }
        question.then?.let { SText(it.text, style = Type.caption, tone = TextTone.Secondary) }
    }
}

@Composable
private fun Answers(question: WorkflowQuestion, enabled: Boolean, note: @Composable () -> Unit, send: (QuestionAnswer) -> Unit, moveOn: () -> Unit) {
    val whyNot = "Not available right now"
    val no: @Composable (Modifier) -> Unit = { SButton("No", { send(QuestionAnswer.No) }, it, enabled = enabled, whyNot = whyNot, hint = "Say no and end the run") }
    when (val shape = question.answer) {
        AnswerShape.YesOrNo -> {
            note()
            // The same size and the same look: neither answer is put forward.
            SameSize({ SButton("Yes", { send(QuestionAnswer.Yes) }, it, enabled = enabled, whyNot = whyNot, hint = "Say yes") }, no)
        }
        is AnswerShape.Choice -> {
            var picked by rememberSaveable(question.question, question.content) { mutableStateOf<Long?>(null) }
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                shape.options.items.forEach { option -> Option(option.label, picked == option.option, enabled) { picked = option.option } }
                MoreOnComputer(shape.options.unreadable)
            }
            note()
            if (picked == null) SText("Pick one first, or say No.", style = Type.caption, tone = TextTone.Secondary)
            SameSize({ SButton("Send this answer", { picked?.let { send(QuestionAnswer.Choice(it)) } }, it, enabled = enabled && picked != null, whyNot = "Pick one first") }, no)
        }
        is AnswerShape.Form -> {
            // Kept by the box's number, so what was typed stays through a refusal, a turn of the
            // phone and Android putting the app away.
            val values = shape.fields.map { field -> formBox(question.question, field, enabled) }
            note()
            val problem = formProblem(values)
            problem?.let { SText(it, style = Type.caption, tone = TextTone.Secondary) }
            SameSize({ SButton("Send these answers", { send(QuestionAnswer.Form(values.filterNotNull())) }, it, enabled = enabled && problem == null, whyNot = problem ?: whyNot) }, no)
        }
        is AnswerShape.Decision -> {
            note()
            shape.choices.forEach { choice ->
                SButton(choice.label, { send(QuestionAnswer.Decision(choice.choice)) }, Modifier.fillMaxWidth().heightIn(min = Layout.touch), enabled = enabled, whyNot = whyNot)
            }
        }
        AnswerShape.OnTheComputer, null -> SText(ANSWER_ON_COMPUTER, style = Type.label)
    }
    if (question.simulated) ActButton(
        "See what happens if nobody answers", moveOn, ButtonVariant.Ghost, enabled = enabled, reasons = listOf("Goes on now as if the time had run out."),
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
@Composable
private fun formBox(question: String, field: QuestionField, enabled: Boolean): FieldValue? {
    var text by rememberSaveable(question, field.field, field.type.wire) { mutableStateOf("") }
    var yes by rememberSaveable(question, field.field, field.type.wire) { mutableStateOf<Boolean?>(null) }
    val value = formValues(listOf(field), mapOf(field.field to text), yes?.let { mapOf(field.field to it) } ?: emptyMap()).single()
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.compact)) {
        QuotedWords(field.label, "The workflow asks for", style = Type.label)
        if (field.type == FieldType.YesNo) {
            Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(Space.small)) {
                Pick("Yes", yes == true, enabled, Modifier.weight(1f)) { yes = true }
                Pick("No", yes == false, enabled, Modifier.weight(1f)) { yes = false }
            }
        } else {
            val number = field.type == FieldType.Number
            val problem = value?.let(::fieldProblem)
            TypeHere(
                text, { text = it }, "${field.label.text}. ${if (number) "A number" else "Text"}", enabled,
                hint = if (number) "For example 12.50" else "Write here", keyboard = if (number) KeyboardType.Decimal else KeyboardType.Text, problem = problem, lines = if (number) 1 else 6,
            )
        }
    }
    return value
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
