/*
 * What the helper waits for: a step that needs an OK, or a question. The one loud thing on the
 * page. The answers stay in reach while the step itself scrolls, and in a low window all of it
 * scrolls. Every press names the step it answers, so a button never answers another one.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.protocol.CodeAnswer
import ai.sovra.remote.protocol.CodeEntry
import ai.sovra.remote.protocol.CodeQuestion
import ai.sovra.remote.protocol.UiElement
import ai.sovra.remote.protocol.waitingTitle
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The person's own words for this step. Kept by the conversation, so they stay when the card moves beside it. */
internal class OwnWords(private val writingNow: MutableState<Boolean>, private val wordsNow: MutableState<String>) {
    var writing by writingNow
    var words by wordsNow

    fun end() {
        writing = false
        words = ""
    }

    /** They did not reach the computer: they are back in their box. */
    fun again(unsent: String) {
        writing = true
        words = unsent
    }
}

@Composable
internal fun rememberOwnWords(step: String?): OwnWords {
    val writing = rememberSaveable(step) { mutableStateOf(false) }
    val words = rememberSaveable(step) { mutableStateOf("") }
    return remember(writing, words) { OwnWords(writing, words) }
}

/** The warning's tone over a surface. Opaque: the conversation runs on behind it. */
internal fun askingGround(p: Palette): Color = p.warning.copy(alpha = if (p.dark) 0.14f else 0.09f).compositeOver(p.surface)

/**
 * @param limit how tall it may be.
 * @param collapsed the keyboard has the room: it is there, but it is not seen, read or touched.
 */
@Composable
internal fun Asking(
    step: CodeEntry.Step, own: OwnWords, busy: Boolean, limit: Dp,
    press: (UiElement) -> Unit, reply: (UiElement, String) -> Unit, collapsed: Boolean = false,
) {
    val question = step.question
    val density = LocalDensity.current
    var answersHeight by remember { mutableStateOf(Layout.control) }
    val inset = if (limit < ROOMY) 14.dp else 20.dp
    // Without room for the answers and a line of the step, the whole card scrolls as one.
    val cramped = limit < answersHeight + inset * 2 + Space.small + Layout.control
    val cardScroll = rememberScrollState()
    val detailScroll = rememberScrollState()
    Surface(
        modifier = Modifier
            .alpha(if (collapsed) 0f else 1f)
            .fillMaxWidth()
            .heightIn(max = limit)
            .then(if (collapsed) Modifier.clearAndSetSemantics {} else Modifier),
        shape = RoundedCornerShape(topStart = Radius.bubble, topEnd = Radius.bubble, bottomStart = Radius.bubble, bottomEnd = Radius.tail),
        color = askingGround(LocalPalette.current),
    ) {
        Column(
            Modifier.then(if (cramped) Modifier.verticalScroll(cardScroll) else Modifier).padding(inset),
            verticalArrangement = Arrangement.spacedBy(Space.small),
        ) {
            Column(
                if (cramped) Modifier else Modifier.weight(1f, fill = false).verticalScroll(detailScroll),
                verticalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                if (question != null) Question(question) else WaitingStep(step, busy, press)
            }
            Box(Modifier.onSizeChanged { answersHeight = with(density) { it.height.toDp() } }) {
                val target = question?.own ?: step.instead
                if (own.writing && target != null) OwnAnswer(own, question != null, busy) { reply(target, it) }
                else if (question != null) QuestionAnswers(question, busy, press) { own.writing = true }
                else StepAnswers(step, busy, press) { own.writing = true }
            }
        }
    }
}

/** From this height the card has air round it. */
private val ROOMY = 260.dp

@Composable
private fun Loud(eyebrow: String, title: String) = Column(verticalArrangement = Arrangement.spacedBy(Space.compact)) {
    SText(eyebrow, style = Type.label, tone = TextTone.Warning)
    // A question can be a whole paragraph: then it is read as one.
    SText(title, Modifier.semantics { heading() }, style = if (title.length > 120) Type.body else Type.title.copy(fontSize = 21.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold))
}

@Composable
private fun Question(question: CodeQuestion) = Loud(question.heading ?: "The helper has a question", question.text)

/** What it wants to do: in plain words, then exactly, then why. */
@Composable
private fun WaitingStep(step: CodeEntry.Step, busy: Boolean, press: (UiElement) -> Unit) {
    Loud("Needs your OK", waitingTitle(step))
    OnTheCanvas {
        SelectionContainer { SText(step.what, Modifier.padding(horizontal = 14.dp, vertical = 12.dp), style = Type.label.copy(fontFamily = Mono.fontFamily, fontWeight = FontWeight.Normal)) }
    }
    // The red of a problem is too faint on this ground: the one that marks a removed line reads on it.
    val p = LocalPalette.current
    step.note?.let { SText(it, style = Type.caption.copy(color = if (step.refused) p.removedText else p.secondaryText)) }
    step.details?.let { toggle ->
        SButton(toggle.label, { press(toggle.element) }, variant = ButtonVariant.Ghost, compact = true, enabled = !busy, says = toggle.element.label)
    }
    if (step.changes.isNotEmpty()) OnTheCanvas { step.changes.forEach { ChangeView(it, tall = true) } }
    step.output?.takeIf { it.isNotBlank() && step.change == null }?.let { OnTheCanvas { Output(it) } }
}

@Composable
private fun OnTheCanvas(content: @Composable () -> Unit) =
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(Space.medium)).background(LocalPalette.current.canvas)) { content() }

@Composable
private fun OwnAnswer(own: OwnWords, question: Boolean, busy: Boolean, onSend: (String) -> Unit) {
    val send: () -> Unit = {
        val text = own.words.trim()
        if (text.isNotEmpty() && !busy) {
            own.end()
            onSend(text)
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
        SearchBox(
            own.words, { own.words = it }, if (question) "Your answer" else "What should the helper do instead?",
            onSearch = send, icon = SovraIcons.Chat, clearLabel = "Clear what you wrote",
        )
        Row(horizontalArrangement = Arrangement.spacedBy(Space.small)) {
            SButton("Send", send, variant = ButtonVariant.Primary, pill = true, enabled = !busy && own.words.isNotBlank(), hint = "Send this to the helper")
            SButton("Cancel", own::end, variant = ButtonVariant.Ghost, pill = true)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuestionAnswers(question: CodeQuestion, busy: Boolean, press: (UiElement) -> Unit, onOwn: () -> Unit) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.small), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        question.options.forEach { option -> SButton(option.label, { press(option.element) }, enabled = !busy, hint = "Answer: ${option.label}") }
        question.sendAnswers?.let { all -> SButton("Send answers", { press(all) }, variant = ButtonVariant.Primary, enabled = !busy && all.disabled != true) }
        question.own?.let { SButton("Type your own answer", onOwn, variant = ButtonVariant.Ghost, enabled = !busy) }
        question.skip?.let { skip -> SButton("Skip", { press(skip) }, variant = ButtonVariant.Ghost, enabled = !busy, hint = "Skip this question") }
    }

@Composable
private fun StepAnswers(step: CodeEntry.Step, busy: Boolean, press: (UiElement) -> Unit, onInstead: () -> Unit) =
    Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
        AllowOrNot(step.answers.filter { it.label == "Allow" || it.label == "Decline" }, busy, press)
        step.moreChoices?.let { toggle ->
            SButton(toggle.label.orEmpty(), { press(toggle) }, Modifier.align(Alignment.CenterHorizontally), variant = ButtonVariant.Ghost, compact = true, enabled = !busy)
        }
        step.answers.filter { it.label == "Always allow" || it.label == "Allow all edits" }.forEach { answer ->
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.compact)) {
                SButton(answer.label, { press(answer.element) }, enabled = !busy, pill = true)
                SText(
                    if (answer.label == "Always allow") "Allow this kind of step in this project without asking again."
                    else "Let the helper change files without asking. It will still ask about commands.",
                    style = Type.caption,
                    tone = TextTone.Secondary,
                )
            }
        }
        step.instead?.let {
            SButton("Tell it what to do instead", onInstead, variant = ButtonVariant.Ghost, enabled = !busy, hint = "Decline, and say what the helper should do")
        }
    }

/** The two answers, as large as each other: side by side while their words fit there. */
@Composable
private fun AllowOrNot(answers: List<CodeAnswer>, busy: Boolean, press: (UiElement) -> Unit) {
    if (answers.isEmpty()) return
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val stacked = maxWidth < 250.dp * LocalDensity.current.fontScale
        val each = @Composable { answer: CodeAnswer, where: Modifier ->
            val allow = answer.label == "Allow"
            SButton(
                if (allow) "Allow" else "Don’t allow", { press(answer.element) }, where.heightIn(min = 52.dp), enabled = !busy, pill = true,
                variant = if (allow) ButtonVariant.Primary else ButtonVariant.Secondary,
                hint = if (allow) "Allow this step once" else "Refuse this step",
            )
        }
        if (stacked) Column(verticalArrangement = Arrangement.spacedBy(Space.small)) { answers.forEach { each(it, Modifier.fillMaxWidth()) } }
        else Row(horizontalArrangement = Arrangement.spacedBy(Space.small)) { answers.forEach { each(it, Modifier.weight(1f)) } }
    }
}
