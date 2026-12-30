/*
 * What the helper waits for: a step that needs an OK, or a question. The one loud thing on the
 * page. The answers stay in reach only while the title and exactly what it asks for stand above
 * them in full; without the room for that, all of it scrolls from its top. Every press names the
 * step it answers, so a button never answers another one.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.protocol.CodeAnswer
import ai.sovra.remote.protocol.CodeEntry
import ai.sovra.remote.protocol.CodeQuestion
import ai.sovra.remote.protocol.FEWER_CHOICES
import ai.sovra.remote.protocol.UiElement
import ai.sovra.remote.protocol.waitingTitle
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * What the card of one waiting step keeps, also when it moves beside the conversation: the
 * person's own words for it, how far it was read, and how tall its parts are in full.
 */
@Stable
internal class AskingCard(writingNow: MutableState<Boolean>, wordsNow: MutableState<String>, val scroll: ScrollState) {
    var writing by writingNow
    var words by wordsNow

    /** In pixels, and 0 until it was laid out once: the title with exactly what it asks for, the title alone, all answers, the first of them. */
    var head by mutableIntStateOf(0)
    var title by mutableIntStateOf(0)
    var answers by mutableIntStateOf(0)
    var firstAnswer by mutableIntStateOf(0)

    /** What was opened last under the first two answers: 1 is more choices, 2 a box for own words. */
    val added = BringIntoViewRequester()
    var addedBefore: Int? = null

    fun end() {
        writing = false
        words = ""
    }

    /** They did not reach the computer: they are back in their box. */
    fun again(unsent: String) {
        writing = true
        words = unsent
    }

    /** What it takes to have the title, exactly what it asks for and all answers in sight at once. Null until that is known. */
    fun need(density: Density, short: Boolean): Dp? =
        if (head == 0 || answers == 0) null else with(density) { (head + answers).toDp() } + Space.small + inset(short) * 2

    /** Less than this shows a cut title, or a title without a single answer. */
    fun least(density: Density, short: Boolean): Dp =
        with(density) { title.toDp() + maxOf(firstAnswer.toDp(), Layout.control) } + Space.small + inset(short) * 2
}

private val MORE_BELOW = 28.dp

/** In a low window the card has less air round it. */
private fun inset(short: Boolean) = if (short) 14.dp else 20.dp

@Composable
internal fun rememberAskingCard(step: String?): AskingCard {
    val writing = rememberSaveable(step) { mutableStateOf(false) }
    val words = rememberSaveable(step) { mutableStateOf("") }
    val scroll = rememberSaveable(step, saver = ScrollState.Saver) { ScrollState(0) }
    return remember(writing, words, scroll) { AskingCard(writing, words, scroll) }
}

/** The warning's tone over a surface. Opaque: the conversation runs on behind it. */
internal fun askingGround(p: Palette): Color = p.warning.copy(alpha = if (p.dark) 0.14f else 0.09f).compositeOver(p.surface)

/**
 * @param comfortable how tall it is at most while all that matters fits in that.
 * @param room how tall it may be otherwise.
 * @param short the window is low.
 * @param collapsed the keyboard has the room: it is there, but it is not seen, read or touched.
 */
@Composable
internal fun Asking(
    step: CodeEntry.Step, card: AskingCard, busy: Boolean, comfortable: Dp, room: Dp, short: Boolean,
    press: (UiElement) -> Unit, reply: (UiElement, String) -> Unit, collapsed: Boolean = false,
) {
    val question = step.question
    val ground = askingGround(LocalPalette.current)
    val need = card.need(LocalDensity.current, short)
    val limit = if (collapsed) 0.dp else if (need == null || need <= comfortable) comfortable else room
    // The answers stand still while the step scrolls. But nobody shall allow what they cannot read.
    val whole = collapsed || need == null || need > room
    val target = question?.own ?: step.instead
    val writing = card.writing && target != null
    val added = if (writing) 2 else if (step.moreChoices?.label == FEWER_CHOICES) 1 else 0
    val edge = with(LocalDensity.current) { (inset(short) * 1.5f).roundToPx() }
    LaunchedEffect(card, added) {
        val opened = card.addedBefore?.let { it < added } == true
        card.addedBefore = added
        if (!opened) return@LaunchedEffect
        // It is measured in the next frame, and after that the card has its new height.
        repeat(3) { withFrameNanos {} }
        card.added.bringIntoView()
        // To the very end when only the card's own edge is left, or it would say that there is more.
        if (card.scroll.maxValue - card.scroll.value <= edge) card.scroll.scrollTo(card.scroll.maxValue)
    }
    Surface(
        modifier = Modifier
            .alpha(if (collapsed) 0f else 1f)
            .fillMaxWidth()
            .heightIn(max = limit)
            .then(if (collapsed) Modifier.clearAndSetSemantics {} else Modifier),
        shape = RoundedCornerShape(topStart = Radius.bubble, topEnd = Radius.bubble, bottomStart = Radius.bubble, bottomEnd = Radius.tail),
        color = ground,
    ) {
        val scrolls = Modifier.softEnds(card.scroll, ground).verticalScroll(card.scroll)
        Box {
            Column(
                Modifier.then(if (whole) scrolls else Modifier).padding(inset(short)),
                verticalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                Box(if (whole) Modifier else Modifier.weight(1f, fill = false)) {
                    Column(
                        if (whole) Modifier else scrolls,
                        verticalArrangement = Arrangement.spacedBy(Space.small),
                    ) {
                        Column(Modifier.onSizeChanged { card.head = it.height }, verticalArrangement = Arrangement.spacedBy(Space.small)) {
                            val title = Modifier.onSizeChanged { card.title = it.height }
                            if (question != null) Loud(question.heading ?: "The helper has a question", question.text, title)
                            else {
                                Loud("Needs your OK", waitingTitle(step), title)
                                Exactly(step.what)
                            }
                        }
                        if (question == null) AboutTheStep(step, busy, press)
                    }
                    if (!whole && card.scroll.canScrollForward) MoreBelow(ground)
                }
                // As tall as they are, also while there is less room: that is how the card learns that it needs more.
                Box(Modifier.wrapContentHeight(Alignment.Top, unbounded = true).onSizeChanged { card.answers = it.height }) {
                    val first = Modifier.onSizeChanged { card.firstAnswer = it.height }
                    val opened = Modifier.bringIntoViewRequester(card.added)
                    if (writing) OwnAnswer(card, question != null, busy, opened, first) { reply(target, it) }
                    else if (question != null) QuestionAnswers(question, busy, press, first) { card.writing = true }
                    else StepAnswers(step, busy, press, first, opened) { card.writing = true }
                }
            }
            if (whole && card.scroll.canScrollForward) MoreBelow(ground)
        }
    }
}

/** The end of what shows can fall between two lines, and then nothing there is cut to tell that it goes on. */
@Composable
private fun BoxScope.MoreBelow(ground: Color) = Box(
    Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(MORE_BELOW).background(Brush.verticalGradient(0.4f to ground.copy(alpha = 0f), 0.75f to ground)),
    contentAlignment = Alignment.BottomCenter,
) { SIcon(SovraIcons.Chevron, null, Modifier.padding(bottom = Space.hair).rotate(90f), tint = LocalPalette.current.secondaryText, size = 14.dp) }

@Composable
private fun Loud(eyebrow: String, title: String, modifier: Modifier) = Column(modifier, verticalArrangement = Arrangement.spacedBy(Space.compact)) {
    SText(eyebrow, style = Type.label, tone = TextTone.Warning)
    // A question can be a whole paragraph: then it is read as one.
    SText(title, Modifier.semantics { heading() }, style = if (title.length > 120) Type.body else Type.title.copy(fontSize = 21.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold))
}

/** Why it asks, and all that the computer has to show about it. */
@Composable
private fun AboutTheStep(step: CodeEntry.Step, busy: Boolean, press: (UiElement) -> Unit) {
    // The red of a problem is too faint on this ground: the one that marks a removed line reads on it.
    val p = LocalPalette.current
    step.note?.let { SText(it, style = Type.caption.copy(color = if (step.refused) p.removedText else p.secondaryText)) }
    step.details?.let { toggle ->
        SButton(toggle.label, { press(toggle.element) }, variant = ButtonVariant.Ghost, compact = true, enabled = !busy, says = toggle.element.label)
    }
    step.exactStep?.let { Exactly(it) }
    if (step.changes.isNotEmpty()) OnTheCanvas { step.changes.forEach { ChangeView(it, tall = true) } }
    step.changeWarning?.let { SText(it, style = Type.caption, tone = TextTone.Warning) }
    step.output?.takeIf { it.isNotBlank() && step.change == null }?.let { OnTheCanvas { Output(it) } }
}

/** The computer's own words for the step, all of them. */
@Composable
private fun Exactly(words: String) = OnTheCanvas {
    SelectionContainer { SText(words, Modifier.padding(horizontal = 14.dp, vertical = 12.dp), style = Type.label.copy(fontFamily = Mono.fontFamily, fontWeight = FontWeight.Normal)) }
}

@Composable
private fun OnTheCanvas(content: @Composable () -> Unit) =
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(Space.medium)).background(LocalPalette.current.canvas)) { content() }

@Composable
private fun OwnAnswer(own: AskingCard, question: Boolean, busy: Boolean, modifier: Modifier, first: Modifier, onSend: (String) -> Unit) {
    val send: () -> Unit = {
        val text = own.words.trim()
        if (text.isNotEmpty() && !busy) {
            own.end()
            onSend(text)
        }
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Space.small)) {
        SearchBox(
            own.words, { own.words = it }, if (question) "Your answer" else "What should the helper do instead?", first,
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
private fun QuestionAnswers(question: CodeQuestion, busy: Boolean, press: (UiElement) -> Unit, first: Modifier, onOwn: () -> Unit) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.small), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        question.options.forEachIndexed { at, option ->
            SButton(option.label, { press(option.element) }, if (at == 0) first else Modifier, enabled = !busy, hint = "Answer: ${option.label}")
        }
        question.sendAnswers?.let { all -> SButton("Send answers", { press(all) }, variant = ButtonVariant.Primary, enabled = !busy && all.disabled != true) }
        question.own?.let { SButton("Type your own answer", onOwn, variant = ButtonVariant.Ghost, enabled = !busy) }
        question.skip?.let { skip -> SButton("Skip", { press(skip) }, variant = ButtonVariant.Ghost, enabled = !busy, hint = "Skip this question") }
    }

@Composable
private fun StepAnswers(step: CodeEntry.Step, busy: Boolean, press: (UiElement) -> Unit, first: Modifier, more: Modifier, onInstead: () -> Unit) =
    Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
        val main = step.answers.filter { it.label == "Allow" || it.label == "Decline" }
        val broader = step.answers.filter { it.label == "Always allow" || it.label == "Allow all edits" }
        AllowOrNot(main, busy, press, first)
        // An answer that only a newer computer has, under its own name.
        (step.answers - main - broader).forEach { answer ->
            SButton(answer.label, { press(answer.element) }, Modifier.fillMaxWidth(), enabled = !busy, pill = true, hint = "${answer.label}: ${step.what}")
        }
        if (step.moreChoices != null || step.instead != null || broader.isNotEmpty()) Column(more, verticalArrangement = Arrangement.spacedBy(Space.small)) {
            step.moreChoices?.let { toggle ->
                SButton(toggle.label.orEmpty(), { press(toggle) }, Modifier.align(Alignment.CenterHorizontally), variant = ButtonVariant.Ghost, compact = true, enabled = !busy)
            }
            broader.forEach { answer ->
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
    }

/** The two answers, as large as each other: side by side while their words fit there. */
@Composable
private fun AllowOrNot(answers: List<CodeAnswer>, busy: Boolean, press: (UiElement) -> Unit, first: Modifier) {
    if (answers.isEmpty()) return
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val stacked = maxWidth < 240.dp * LocalDensity.current.fontScale
        val each = @Composable { answer: CodeAnswer, where: Modifier ->
            val allow = answer.label == "Allow"
            SButton(
                if (allow) "Allow" else "Don’t allow", { press(answer.element) }, where.then(if (answer == answers.first()) first else Modifier).heightIn(min = 52.dp), enabled = !busy, pill = true,
                variant = if (allow) ButtonVariant.Primary else ButtonVariant.Secondary,
                hint = if (allow) "Allow this step once" else "Refuse this step",
            )
        }
        if (stacked) Column(verticalArrangement = Arrangement.spacedBy(Space.small)) { answers.forEach { each(it, Modifier.fillMaxWidth()) } }
        else Row(horizontalArrangement = Arrangement.spacedBy(Space.small)) { answers.forEach { each(it, Modifier.weight(1f)) } }
    }
}
