/*
 * What is behind the + in Code's message box: files, putting things back, running the project,
 * and how much the helper may do without asking. Opening it presses nothing. The choices are the
 * computer's own list, which it opens there only when the person asks for them here.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.protocol.CodeAnswer
import ai.sovra.remote.protocol.CodeChoice
import ai.sovra.remote.protocol.CodeComposer
import ai.sovra.remote.protocol.UiElement
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

internal const val PLUS_SAYS = "Attach, undo, and how much it may do"
internal const val HOW_MUCH = "How much may it do without asking?"

/**
 * What the button that starts the project is called behind the +. The command after its name,
 * `Run (npm run dev)`, is what a press at the computer runs. From a phone the helper is asked to start it.
 */
internal fun runName(run: CodeAnswer) = "${run.label.substringBefore(" (")} the project"

/** Whether anything is behind the +. */
internal fun offersPlus(composer: CodeComposer?, run: CodeAnswer?, deploy: CodeAnswer?) =
    run != null || deploy != null || composer != null &&
        listOf(composer.attach, composer.undo, composer.redo, composer.setup, composer.modeButton).any { it != null }

/**
 * @param everything all that is behind the +. Without it only the choices: they were asked for by name.
 * @param choosing the choices are asked for, and may still be on their way from the computer.
 */
@Composable
internal fun PlusSheet(
    wide: Boolean, composer: CodeComposer?, run: CodeAnswer?, deploy: CodeAnswer?, busy: Boolean, everything: Boolean, choosing: Boolean,
    press: (UiElement) -> Unit, onChoices: () -> Unit, onMode: (CodeChoice) -> Unit, onModel: () -> Unit, onClose: () -> Unit,
) = CodeSheet(wide, onClose) { choose ->
    // What was chosen stays on the sheet while it slides away.
    var chose by remember { mutableStateOf(false) }
    fun ready(element: UiElement) = !busy && element.disabled != true
    if (everything) {
        composer?.attach?.let { SheetLine(SovraIcons.Document, "Attach pictures or files", "From your computer", ready(it)) { choose { press(it) } } }
        composer?.undo?.let {
            SheetLine(SovraIcons.Undo, "Undo the last change", "Puts the files back as they were", ready(it)) { choose { press(it) } }
        }
        composer?.redo?.let { SheetLine(SovraIcons.Refresh, "Bring back what Go back took away", null, ready(it)) { choose { press(it) } } }
        run?.let { SheetLine(SovraIcons.Play, runName(it), "On your computer", ready(it.element)) { choose { press(it.element) } } }
        deploy?.let { SheetLine(SovraIcons.Up, it.label, null, ready(it.element)) { choose { press(it.element) } } }
        composer?.setup?.let { SheetLine(SovraIcons.Chip, "AI model", it.label, chevron = true) { choose(onModel) } }
    }
    if (composer?.modeButton == null) return@CodeSheet
    SText(HOW_MUCH, Modifier.padding(start = 12.dp, top = if (everything) 14.dp else 0.dp, bottom = Space.small).semantics { heading() }, style = Type.label, tone = TextTone.Secondary)
    if (choosing || chose) ModeChoices(composer, busy) { choice ->
        chose = true
        choose { onMode(choice) }
    } else SheetLine(
        SovraIcons.Lock, composer.mode ?: "See the choices", "Tap to change it", !busy,
        says = "How much the helper may do${composer.mode?.let { ": $it" }.orEmpty()}. Change it", chevron = true, onClick = onChoices,
    )
}

/** The computer's choices for how much the helper may do, each with what it means. Also in More. */
@Composable
internal fun ModeChoices(composer: CodeComposer, busy: Boolean, onChoose: (CodeChoice) -> Unit) {
    val p = LocalPalette.current
    if (composer.modes.isEmpty()) Row(
        Modifier.heightIn(min = Layout.control).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.small),
    ) {
        Spinner()
        SText("Getting the choices from your computer…", style = Type.caption, tone = TextTone.Secondary)
    }
    composer.modes.forEach { choice ->
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 54.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(if (choice.chosen) p.hover else Color.Transparent)
                .clickable(enabled = !busy, role = Role.RadioButton, onClickLabel = "Choose ${choice.label}") { onChoose(choice) }
                .semantics { selected = choice.chosen }
                .padding(horizontal = 14.dp, vertical = Space.small),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                SText(choice.label, style = Type.label)
                choice.meaning?.let { SText(it, style = Type.caption, tone = TextTone.Secondary) }
            }
            if (choice.chosen) SIcon(SovraIcons.Check, "Chosen", tint = p.link, size = 20.dp)
        }
    }
}
