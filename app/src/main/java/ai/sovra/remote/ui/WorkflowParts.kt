/*
 * The pieces the workflow pages share: somebody else's words set apart from Sovra's, a state as
 * a word with a sign, what came of a press, and a sheet that opens halfway and drags to full
 * height. Touch targets here are 48 dp.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.data.PressState
import ai.sovra.remote.data.Pressed
import ai.sovra.remote.data.Tone
import ai.sovra.remote.protocol.Quoted
import ai.sovra.remote.protocol.Rows
import ai.sovra.remote.protocol.Workflow
import ai.sovra.remote.protocol.WorkflowCanDo
import ai.sovra.remote.protocol.WorkflowMark
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

internal fun WorkflowSign.icon(): ImageVector? = when (this) {
    WorkflowSign.NeedsYou -> SovraIcons.Alert
    WorkflowSign.Running -> SovraIcons.Play
    WorkflowSign.Done -> SovraIcons.Check
    WorkflowSign.Wrong -> SovraIcons.Close
    WorkflowSign.Unsure -> SovraIcons.Question
    WorkflowSign.Waiting -> SovraIcons.Hourglass
    WorkflowSign.Ahead -> SovraIcons.Ahead
    WorkflowSign.Passed -> SovraIcons.Minus
    WorkflowSign.SaidNo -> SovraIcons.ThumbDown
    WorkflowSign.NoReply -> SovraIcons.NoReply
    WorkflowSign.Back -> SovraIcons.Undo
    WorkflowSign.Computer -> SovraIcons.Computer
    WorkflowSign.Edit -> SovraIcons.Compose
    WorkflowSign.OnlyShown -> SovraIcons.Eye
    WorkflowSign.Leaves -> SovraIcons.Leaves
    WorkflowSign.None -> null
}

/**
 * Somebody else's words: a block of their own with a line down the side, never inside a
 * sentence of Sovra's or the app's. A screen reader hears [whose] first. Plain text only: no
 * Markdown and no links.
 */
@Composable
internal fun QuotedWords(words: Quoted, whose: String, modifier: Modifier = Modifier, style: TextStyle = Type.body, heading: Boolean = false) {
    val p = LocalPalette.current
    Row(
        modifier.height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(Space.small),
    ) {
        Box(Modifier.width(3.dp).fillMaxHeight().clip(RoundedCornerShape(Radius.small)).background(p.controlBorder))
        Column(Modifier.weight(1f, fill = false)) {
            // Said on the text itself and not on a group around it: a group would be read apart
            // from the card or the choice it names, which would then have no name.
            SText(words.text, Modifier.semantics { contentDescription = "$whose. ${words.text}"; if (heading) heading() }, style = style)
            if (words.cut) SText("This is shortened here. All of it is on your computer.", style = Type.caption, tone = TextTone.Secondary)
        }
    }
}

/** A workflow's name in a line of its own. It can be empty when Sovra no longer has the version. */
@Composable
internal fun WorkflowName(name: Quoted, style: TextStyle = Type.label, heading: Boolean = false) {
    if (name.text.isBlank()) SText("A workflow", if (heading) Modifier.semantics { heading() } else Modifier, style = style)
    else QuotedWords(name, "The workflow’s name", style = style, heading = heading)
}

/** A state as a word, with a sign that only repeats it. */
@Composable
internal fun StateWordView(word: StateWord, modifier: Modifier = Modifier, style: TextStyle = Type.caption) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(Space.compact)) {
        word.sign.icon()?.let { FirstLineIcon(it, toneColor(word.tone), if (style == Type.sectionTitle) 18 else 14, style) }
        SText(word.words, style = style, tone = word.tone)
    }
}

/** A sign beside the first line of its words, which grows with them. */
@Composable
internal fun FirstLineIcon(icon: ImageVector, tint: Color, size: Int, style: TextStyle) {
    val (line, side) = with(LocalDensity.current) { style.lineHeight.toDp() to size.sp.toDp() }
    Box(Modifier.height(line), contentAlignment = Alignment.Center) { SIcon(icon, null, tint = tint, size = side) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StateWords(words: List<StateWord>, modifier: Modifier = Modifier) {
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(Space.compact)) {
        words.forEach { StateWordView(it) }
    }
}

internal fun markWord(mark: WorkflowMark) = when (mark.mark) {
    "cannot_be_undone" -> StateWord(mark.words, TextTone.Danger, WorkflowSign.NeedsYou)
    "leaves_this_computer" -> StateWord(mark.words, TextTone.Warning, WorkflowSign.Leaves)
    "asks_you_first" -> StateWord(mark.words, TextTone.Link, WorkflowSign.Unsure)
    else -> StateWord(mark.words, TextTone.Secondary)
}

@Composable
internal fun Marks(marks: Rows<WorkflowMark>) {
    if (marks.items.isNotEmpty()) StateWords(marks.items.map(::markWord))
    MoreOnComputer(marks.unreadable)
}

/** Rows the computer left out or this version could not read: counted, never passed over in silence. */
@Composable
internal fun MoreOnComputer(count: Number, of: String? = null) {
    if (count.toLong() > 0) SText(moreOnComputer(count, of), style = Type.caption, tone = TextTone.Secondary)
}

/** Whole sentences of Sovra's, one under the other. None is cut. */
@Composable
internal fun Sentences(lines: Rows<String>, none: String? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(Space.compact)) {
        lines.items.forEach { line ->
            Row(horizontalArrangement = Arrangement.spacedBy(Space.small)) {
                SText("•", tone = TextTone.Secondary)
                SText(line, Modifier.weight(1f))
            }
        }
        if (lines.isEmpty && none != null) SText(none, tone = TextTone.Secondary)
        MoreOnComputer(lines.unreadable)
    }
}

/** **What this can do**: all four lists, whole, also the empty ones. */
@Composable
internal fun CanDo(can: WorkflowCanDo?) {
    if (can == null) {
        SText(CANNOT_SHOW_PART, tone = TextTone.Warning)
        return
    }
    canDoLists(can).forEach { list ->
        Column(verticalArrangement = Arrangement.spacedBy(Space.compact)) {
            SText(list.title, style = Type.label)
            Sentences(list.lines, list.none)
        }
    }
}

/** Always in view above a try and everything of it. [means] is null where the page says it by itself. */
@Composable
internal fun SimulatedBanner(means: String? = SIMULATED_MEANS) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(Radius.button)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(p.selection).border(1.dp, p.ring, shape).padding(horizontal = 12.dp, vertical = Space.small)
            .semantics(mergeDescendants = true) { heading() },
        horizontalArrangement = Arrangement.spacedBy(Space.small),
    ) {
        FirstLineIcon(SovraIcons.Eye, p.link, 18, Type.label)
        Column(Modifier.weight(1f)) {
            SText(SIMULATED, style = Type.label, tone = TextTone.Link)
            means?.let { SText(it, style = Type.caption) }
        }
    }
}

/** The title of a page with its way back. */
@Composable
internal fun PageTop(title: String, back: String?, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.compact)) {
        if (back != null) IconAction(SovraIcons.Back, back, onBack, size = Layout.touch)
        SText(title, Modifier.weight(1f).semantics { heading() }, style = Type.sectionTitle)
    }
}

/** A heading with what belongs under it, on a surface of its own. */
@Composable
internal fun Part(title: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Card(modifier.fillMaxWidth()) {
        SText(title, Modifier.semantics { heading() }, style = Type.sectionTitle)
        content()
    }
}

/** A full-width button, with every reason under it while it cannot be pressed. */
@Composable
internal fun ActButton(
    label: String, onClick: () -> Unit, variant: ButtonVariant = ButtonVariant.Secondary,
    enabled: Boolean = true, reasons: List<String> = emptyList(), says: String? = null,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Space.compact)) {
        SButton(label, onClick, Modifier.fillMaxWidth().heightIn(min = Layout.touch), variant = variant, enabled = enabled, says = says, whyNot = reasons.joinToString(" ").ifEmpty { "Not available right now" })
        reasons.forEach { SText(it, Modifier.padding(horizontal = Space.compact), style = Type.caption, tone = TextTone.Secondary) }
    }
}

/** Buttons beside each other at the same size, or one under the other when their words need the room. */
@Composable
internal fun SameSize(first: @Composable (Modifier) -> Unit, second: @Composable (Modifier) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val each = Modifier.heightIn(min = Layout.touch)
        if (maxWidth >= 200.dp) {
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Space.small)) {
                first(each.weight(1f).fillMaxHeight())
                second(each.weight(1f).fillMaxHeight())
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
                first(each.fillMaxWidth())
                second(each.fillMaxWidth())
            }
        }
    }
}

/**
 * What came of a press, where it was pressed. After a lost answer it offers **Try again**,
 * which is the person's to press: nothing here is sent by itself.
 *
 * @param offer what a refusal leads to: a label and what pressing it does.
 * @param workflow the one that was pressed, where it is one.
 */
@Composable
internal fun PressNote(
    pressed: Pressed?, live: Boolean, onAgain: () -> Unit, onDismiss: () -> Unit, offer: Pair<String, () -> Unit>? = null, workflow: Workflow? = null,
) {
    // The button can be at the end of a page whose top says what came of it. News comes into
    // view by itself. A page that only opens again stays where it was.
    val place = remember { BringIntoViewRequester() }
    val known = remember { arrayOf(pressed?.news) }
    LaunchedEffect(pressed?.news) {
        if (known[0] != pressed?.news) {
            known[0] = pressed?.news
            if (pressed != null) place.bringIntoView()
        }
    }
    if (pressed == null) return
    Box(Modifier.fillMaxWidth().bringIntoViewRequester(place)) {
        when (val state = pressed.state) {
            PressState.Sending -> Row(
                Modifier.fillMaxWidth().heightIn(min = Layout.touch).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.small),
            ) {
                CircularProgressIndicator(Modifier.size(18.dp), color = LocalPalette.current.ring, strokeWidth = 2.dp)
                SText("Asking Sovra…", tone = TextTone.Secondary)
            }
            is PressState.Done -> Note(Tone.Success, state.outcome.words, onDismiss) {
                state.outcome.notStopped.items.forEach { SText("Not stopped: ${it.why}", tone = TextTone.Warning) }
                MoreOnComputer(state.outcome.notStopped.unreadable + state.outcome.moreNotStopped, "Not stopped")
            }
            is PressState.Refused -> Note(Tone.Warning, state.outcome.reason, onDismiss) {
                state.outcome.toFix.forEach { SText("• $it", style = Type.caption) }
                refusalHelp(state.outcome.kind)?.let { SText(it, style = Type.caption, tone = TextTone.Secondary) }
                offer?.let { (label, act) -> SButton(label, act, Modifier.fillMaxWidth().heightIn(min = Layout.touch), enabled = live) }
            }
            is PressState.NothingDone -> Note(Tone.Warning, nothingDoneWords(state), onDismiss) {}
            is PressState.NoAnswer -> Note(Tone.Warning, NOT_HEARD, null) {
                SText(pressedWords(pressed.request, workflow), style = Type.caption, tone = TextTone.Secondary)
                SText(notHeardWords(state.lookedAgain))
                SameSize(
                    { SButton("Try again", onAgain, it, enabled = live && state.lookedAgain, whyNot = "Sovra is reading how things are now") },
                    { SButton("Leave it", onDismiss, it, variant = ButtonVariant.Ghost) },
                )
            }
        }
    }
}

@Composable
private fun Note(tone: Tone, title: String, onDismiss: (() -> Unit)?, content: @Composable () -> Unit) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(Radius.card)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(p.surface).border(2.dp, if (tone == Tone.Success) p.success else p.warning, shape)
            .padding(start = Space.medium, top = Space.compact, end = Space.compact, bottom = Space.small),
        verticalArrangement = Arrangement.spacedBy(Space.small),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SText(title, Modifier.weight(1f).padding(vertical = Space.small).semantics { liveRegion = LiveRegionMode.Polite }, style = Type.label)
            if (onDismiss != null) IconAction(SovraIcons.Close, "Hide this", onDismiss, size = Layout.touch)
        }
        Column(Modifier.padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(Space.small)) { content() }
    }
}

/** One short question before a press. The name of the workflow stands in a line of its own. */
@Composable
internal fun AskFirst(title: String, about: Quoted?, words: String, yes: String, danger: Boolean, onYes: () -> Unit, onNo: () -> Unit) {
    AlertDialog(
        onDismissRequest = onNo, containerColor = LocalPalette.current.surface,
        title = { SText(title, style = Type.sectionTitle) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                about?.let { WorkflowName(it) }
                SText(words)
            }
        },
        confirmButton = { SButton(yes, onYes, Modifier.heightIn(min = Layout.touch), variant = if (danger) ButtonVariant.Danger else ButtonVariant.Primary) },
        dismissButton = { SButton("Not now", onNo, Modifier.heightIn(min = Layout.touch), variant = ButtonVariant.Ghost) },
    )
}

/** Opens at half height and drags to full. Back, a swipe down and the button all close it. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DetailSheet(title: String, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val p = LocalPalette.current
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    val scope = rememberCoroutineScope()
    ModalBottomSheet(onDismissRequest = onClose, sheetState = sheet, containerColor = p.surface, contentColor = p.text) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.padding(start = Space.medium, end = Space.small), verticalAlignment = Alignment.CenterVertically) {
                SText(title, Modifier.weight(1f).semantics { heading() }, style = Type.sectionTitle)
                IconAction(SovraIcons.Close, "Close", { scope.launch { sheet.hide() }.invokeOnCompletion { onClose() } }, size = Layout.touch)
            }
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = Space.medium, end = Space.medium, top = Space.small, bottom = Space.large),
                verticalArrangement = Arrangement.spacedBy(Space.medium), content = content,
            )
        }
    }
}

/** Something is on its way, or there is nothing to show: said in the middle of the page. */
@Composable
internal fun Quiet(words: String, busy: Boolean = false, icon: ImageVector? = null, title: String? = null, content: @Composable () -> Unit = {}) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Space.medium),
        verticalArrangement = Arrangement.spacedBy(Space.medium, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (busy) CircularProgressIndicator(color = LocalPalette.current.ring)
        icon?.let { SIcon(it, null, tint = LocalPalette.current.link, size = 36.dp) }
        title?.let { SText(it, Modifier.semantics { heading() }, style = Type.sectionTitle.copy(textAlign = TextAlign.Center)) }
        SText(words, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = Type.body.copy(textAlign = TextAlign.Center), tone = TextTone.Secondary)
        content()
    }
}
