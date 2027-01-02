/*
 * The helper's work as it stands in the conversation: finished steps in one line that opens, a
 * step with its change or its output, the plan, and what it is doing now. The words come from
 * `protocol/CodeSteps.kt`; a screen reader also hears the computer's exact ones.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.protocol.CodeChange
import ai.sovra.remote.protocol.CodeEntry
import ai.sovra.remote.protocol.CodeLine
import ai.sovra.remote.protocol.CodeWorking
import ai.sovra.remote.protocol.PlanItem
import ai.sovra.remote.protocol.UiElement
import ai.sovra.remote.protocol.planStepNow
import ai.sovra.remote.protocol.planWords
import ai.sovra.remote.protocol.stepState
import ai.sovra.remote.protocol.stepWords
import ai.sovra.remote.protocol.workingWords
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** Finished steps in one line. Opening it only shows them here: nothing is pressed on the computer. */
@Composable
internal fun FoldedSteps(line: CodeLine.Folded, busy: Boolean, press: (UiElement) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Column {
        QuietLine(
            onClick = { open = !open }, hint = if (open) "Hide these steps" else "Show these steps",
            modifier = Modifier.semantics { stateDescription = if (open) "Open" else "Closed" },
        ) {
            SIcon(SovraIcons.Check, null, tint = LocalPalette.current.success, size = 18.dp)
            SText(line.says, Modifier.weight(1f, fill = false), tone = TextTone.Secondary)
            Turned(open)
        }
        if (open) Column(Modifier.padding(start = 28.dp)) { line.steps.forEach { StepLine(it, busy, press) } }
    }
}

/** A line that opens something, as tall as a finger needs and no louder than the words round it. */
@Composable
private fun QuietLine(onClick: (() -> Unit)?, hint: String?, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) = Row(
    Modifier
        .fillMaxWidth()
        .heightIn(min = Layout.control)
        .clip(RoundedCornerShape(Space.medium))
        .then(if (onClick != null) Modifier.clickable(enabled = enabled, role = Role.Button, onClickLabel = hint, onClick = onClick) else Modifier)
        .then(modifier)
        .padding(vertical = Space.snug),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(10.dp),
    content = content,
)

/** The arrow of something that opens in its place. */
@Composable
private fun Turned(open: Boolean) =
    SIcon(SovraIcons.Chevron, null, Modifier.rotate(if (open) 90f else 0f), tint = LocalPalette.current.mutedText, size = 15.dp)

/** One step: what it did, and its change or output when that is open on the computer. */
@Composable
internal fun StepLine(step: CodeEntry.Step, busy: Boolean, press: (UiElement) -> Unit) {
    val p = LocalPalette.current
    val opens = step.open != null && !step.waiting
    val state = stepState(step.state, step.waiting)
    Column {
        QuietLine(
            onClick = if (opens) ({ press(step.element) }) else null,
            hint = if (step.open == true) "Hide the details" else "Show what changed",
            enabled = !busy,
            modifier = Modifier.semantics(mergeDescendants = true) {
                contentDescription = "${step.what}. $state${step.hint?.let { ", $it" }.orEmpty()}"
            },
        ) {
            when {
                step.waiting -> SIcon(SovraIcons.Alert, null, tint = p.warning, size = 18.dp)
                step.failed -> SIcon(SovraIcons.Close, null, tint = p.danger, size = 18.dp)
                // Only the line above the message box turns: two that say the same would be one too many.
                step.running -> StillDot()
                else -> SIcon(SovraIcons.Check, null, tint = p.success, size = 18.dp)
            }
            val about = step.hint ?: state.takeIf { it != "Done" }
            val aside = @Composable { if (about != null) SText(about, style = Type.caption, tone = if (step.failed) TextTone.Danger else TextTone.Secondary, maxLines = 1) }
            // Large words need the whole line.
            val under = largeText()
            Column(Modifier.weight(1f)) {
                SText(stepWords(step.what, step.state), tone = if (step.state == "Done") TextTone.Secondary else TextTone.Primary, maxLines = 3)
                if (under) aside()
            }
            if (!under) aside()
            if (opens) Turned(step.open == true)
        }
        val output = step.output?.takeIf { it.isNotBlank() && step.change == null }
        if (!step.waiting && (step.note != null || step.change != null || output != null)) OneGround {
            step.note?.let { SText(it, Modifier.padding(horizontal = 14.dp, vertical = 10.dp), style = Type.caption, tone = if (step.refused) TextTone.Danger else TextTone.Secondary) }
            step.changes.forEach { ChangeView(it) }
            output?.let { Output(it) }
        }
    }
}

/**
 * A change as a code review shows it: one line per row, added and removed marked by their sign
 * and their colour. It has no ground of its own, so it can stand on a card or on the page.
 */
@Composable
internal fun ChangeView(change: CodeChange, tall: Boolean = false, named: Boolean = true) {
    val p = LocalPalette.current
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(Space.small)) {
            SText(if (named) change.path else "What changed", Modifier.weight(1f), style = if (named) Mono else Type.caption, tone = TextTone.Secondary, maxLines = 2)
            SText("+${change.added}", style = Mono.copy(color = p.addedText))
            SText("−${change.removed}", style = Mono.copy(color = p.removedText))
        }
        if (tall) ChangedLines(change) else Box(Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState())) { ChangedLines(change) }
        if (change.more) SText("More lines changed than are shown. The rest is on your computer.", Modifier.padding(horizontal = 14.dp, vertical = 10.dp), style = Type.caption, tone = TextTone.Muted)
    }
}

/** Every line is as wide as the longest one, and at least as wide as the card: a band of colour that ends halfway looks cut off. */
@Composable
private fun ChangedLines(change: CodeChange) = SelectionContainer {
    val p = LocalPalette.current
    BoxWithConstraints {
        Column(Modifier.horizontalScroll(rememberScrollState()).widthIn(min = maxWidth).width(IntrinsicSize.Max).padding(bottom = Space.small)) {
            change.lines.forEach { line ->
                val (background, color) = when (line.mark) {
                    '+' -> p.addedBackground to p.addedText
                    '−' -> p.removedBackground to p.removedText
                    '⋯' -> Color.Transparent to p.mutedText
                    else -> Color.Transparent to p.text
                }
                androidx.compose.material3.Text(
                    "${line.mark} ${line.text}",
                    Modifier.fillMaxWidth().background(background).padding(horizontal = 14.dp),
                    color = color,
                    style = Mono,
                    softWrap = false,
                )
            }
        }
    }
}

/** What a command printed, opened on its newest lines. */
@Composable
internal fun Output(text: String) = SelectionContainer {
    Box(Modifier.fillMaxWidth().heightIn(max = 200.dp).verticalScroll(rememberEndScroll()).horizontalScroll(rememberScrollState())) {
        androidx.compose.material3.Text(text, Modifier.padding(horizontal = 14.dp, vertical = 12.dp), color = LocalPalette.current.secondaryText, style = Mono, softWrap = false)
    }
}

/** The helper's plan in one line, and its parts when that is opened. */
@Composable
internal fun PlanLine(items: List<PlanItem>) {
    val p = LocalPalette.current
    var open by rememberSaveable { mutableStateOf(false) }
    Column {
        QuietLine(
            onClick = { open = !open }, hint = if (open) "Hide the plan" else "Show the plan",
            modifier = Modifier.semantics { stateDescription = if (open) "Open" else "Closed" },
        ) {
            SIcon(SovraIcons.Chats, null, tint = p.secondaryText, size = 18.dp)
            SText(planWords(items), Modifier.weight(1f, fill = false), tone = TextTone.Secondary)
            Turned(open)
        }
        if (open) Column(Modifier.padding(start = 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items.forEach { item ->
                Row(
                    Modifier.semantics(mergeDescendants = true) { contentDescription = "${item.text}. ${item.state}" },
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(Modifier.padding(top = 3.dp).size(Space.medium), contentAlignment = Alignment.Center) {
                        when {
                            item.done -> SIcon(SovraIcons.Check, null, tint = p.success, size = Space.medium)
                            item.doing -> StillDot(Space.medium)
                            item.dropped -> SIcon(SovraIcons.Close, null, tint = p.mutedText, size = Space.medium)
                            else -> Box(Modifier.size(12.dp).border(1.5.dp, p.controlBorder, CircleShape))
                        }
                    }
                    SText(item.text, Modifier.weight(1f), tone = if (item.done || item.dropped) TextTone.Secondary else TextTone.Primary)
                }
            }
        }
    }
}

/**
 * What the helper is doing right now, so a long step is never a silent spinner.
 *
 * @param compact in a low window: one line, and nothing to open.
 */
@Composable
internal fun WorkingLine(working: CodeWorking, plan: List<PlanItem>, compact: Boolean) {
    var open by rememberSaveable { mutableStateOf(false) }
    val under = planStepNow(plan) ?: working.details.lastOrNull()
    val opens = !compact && working.details.any { it != under }
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(min = if (compact) 0.dp else Layout.control)
            .overThePage(LocalPalette.current)
            .then(if (opens) Modifier.clickable(role = Role.Button, onClickLabel = if (open) "Hide what it is doing" else "Show what it is doing") { open = !open } else Modifier)
            .padding(horizontal = Space.medium, vertical = Space.compact),
        verticalArrangement = Arrangement.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Spinner(if (compact) Space.medium else 20.dp)
            Column(Modifier.weight(1f)) {
                SText(workingWords(working.headline), style = Type.body.copy(fontWeight = FontWeight.Medium), maxLines = if (compact) 1 else 2)
                if (!compact && under != null) SText(under, style = Type.caption, tone = TextTone.Secondary, maxLines = 2)
            }
            working.elapsed?.let { SText(it, style = Type.caption, tone = TextTone.Secondary) }
            if (opens) Turned(open)
        }
        if (open && opens) Column(
            Modifier.padding(start = Space.extra, top = Space.snug).heightIn(max = 160.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(Space.compact),
        ) { working.details.filter { it != under }.forEach { SText(it, style = Type.caption, tone = TextTone.Secondary) } }
    }
}
