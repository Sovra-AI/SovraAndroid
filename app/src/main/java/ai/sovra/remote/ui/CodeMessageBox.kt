/*
 * The message box of Code and the few quiet things that stand right above it: what is attached,
 * Redo while it lasts, and how much the helper may do when that is more or less than usual.
 * Everything else is behind its + (`CodePlus.kt`).
 */
package ai.sovra.remote.ui

import ai.sovra.remote.protocol.CodeAnswer
import ai.sovra.remote.protocol.CodeComposer
import ai.sovra.remote.protocol.UiElement
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp

/** The mode a project starts with. Any other is worth seeing without looking for it. */
private const val USUAL_MODE = "Ask first"

private const val WHILE_IT_WORKS = "Add something while it works"

/**
 * @param pills the quiet things above the box: not where a low window has no room for them.
 * @param onReview there is no room for a request that waits. This is the way to it; it hides the keyboard first.
 * @param measured what is always there: the button for the request comes on top of that.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MessageBox(
    draft: String, onDraft: (String) -> Unit, composer: CodeComposer?, run: CodeAnswer?, deploy: CodeAnswer?,
    live: Boolean, busy: Boolean, canSend: Boolean, wide: Boolean, pills: Boolean, onReview: (() -> Unit)?,
    onSend: () -> Unit, onStop: () -> Unit, onModel: () -> Unit, onFocus: (Boolean) -> Unit, press: (UiElement) -> Unit,
    /** Closes the choices on the computer, also when they come up there only after they were left here. */
    closeModes: () -> Unit,
    measured: Modifier = Modifier,
) {
    var plus by rememberSaveable { mutableStateOf(false) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    val modeButton = composer?.modeButton
    val modesOpen = composer?.modes?.isNotEmpty() == true
    val showChoices: () -> Unit = {
        choosing = true
        if (!modesOpen) modeButton?.let(press)
    }
    if (plus || choosing) PlusSheet(
        wide, composer, run, deploy, busy, everything = plus, choosing = choosing, press = press,
        onChoices = showChoices,
        onMode = { choice ->
            choosing = false
            press(choice.element)
        },
        onModel = onModel,
        onClose = {
            if (choosing) closeModes()
            choosing = false
            plus = false
        },
    )
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val hideKeyboard: () -> Unit = { focus.clearFocus(); keyboard?.hide() }
    val review: (() -> Unit)? = onReview?.let { { hideKeyboard(); it() } }
    BoxWithConstraints {
        // On a narrow phone it has a line of its own, or the words would stand in a column of letters.
        val narrow = maxWidth < 420.dp
        Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
            if (narrow) review?.let { SButton("Review request", it, Modifier.fillMaxWidth(), variant = ButtonVariant.Primary, pill = true, hint = "See what needs your OK") }
            Column(measured, verticalArrangement = Arrangement.spacedBy(Space.small)) {
                if (pills) QuietPills(composer, busy, press, showChoices)
                TypingRow(
                    draft, onDraft, enabled = live && composer?.box != null, working = composer?.working == true, live = live, canSend = canSend, narrow = narrow,
                    onPlus = if (offersPlus(composer, run, deploy)) ({ plus = true }) else null,
                    onReview = review.takeUnless { narrow }, hideKeyboard = hideKeyboard, onSend = onSend, onStop = onStop, onFocus = onFocus,
                )
            }
        }
    }
}

/** Whether [QuietPills] has anything to show. */
internal fun offersPills(composer: CodeComposer?) =
    composer != null && (composer.attachments.isNotEmpty() || composer.redo != null || otherMode(composer) != null)

private fun otherMode(composer: CodeComposer) = composer.mode?.takeIf { it != USUAL_MODE && composer.modeButton != null }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuietPills(composer: CodeComposer?, busy: Boolean, press: (UiElement) -> Unit, onMode: () -> Unit) {
    if (composer == null || !offersPills(composer)) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.small), verticalArrangement = Arrangement.spacedBy(Space.compact)) {
        composer.attachments.forEach { file ->
            QuietPill(SovraIcons.Document, file.name, "Attached: ${file.name}. Tap to remove", "Remove ${file.name}", !busy && file.remove.disabled != true, removes = true) { press(file.remove) }
        }
        composer.redo?.let { QuietPill(SovraIcons.Refresh, "Redo", "Bring back what Go back took away", "Redo", !busy && it.disabled != true) { press(it) } }
        otherMode(composer)?.let { QuietPill(SovraIcons.Lock, it, "How much the helper may do: $it. Change it", "Change it", !busy, onClick = onMode) }
    }
}

@Composable
private fun QuietPill(icon: ImageVector, label: String, says: String, hint: String, enabled: Boolean, removes: Boolean = false, onClick: () -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier
            .heightIn(min = Layout.control)
            .clip(RoundedCornerShape(Radius.field))
            .background(p.surface)
            .alpha(if (enabled) 1f else 0.5f)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = hint, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = says }
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.small),
    ) {
        SIcon(icon, null, tint = p.link, size = Space.medium)
        SText(label, Modifier.weight(1f, fill = false), style = Type.label, maxLines = 1)
        if (removes) SIcon(SovraIcons.Close, null, tint = p.secondaryText, size = 14.dp)
    }
}

/** One round box: the +, the words, and Send or Stop. Its buttons are plain tones, as the box itself is what floats. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TypingRow(
    draft: String, onDraft: (String) -> Unit, enabled: Boolean, working: Boolean, live: Boolean, canSend: Boolean, narrow: Boolean,
    onPlus: (() -> Unit)?, onReview: (() -> Unit)?, hideKeyboard: () -> Unit, onSend: () -> Unit, onStop: () -> Unit, onFocus: (Boolean) -> Unit,
) {
    val p = LocalPalette.current
    var focused by remember { mutableStateOf(false) }
    val typing = focused && WindowInsets.isImeVisible
    // What is typed while the helper works goes to it as well, so Send stands beside Stop.
    val sends = !working || draft.isNotBlank()
    // On a narrow phone the words keep their room: the + waits until the keyboard is gone.
    val plus = onPlus.takeIf { !(typing && narrow && working && sends) }
    Row(
        Modifier.fillMaxWidth().glass(RoundedCornerShape(30.dp)).padding(Space.snug),
        verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(Space.hair),
    ) {
        plus?.let { IconAction(SovraIcons.Add, PLUS_SAYS, it, tint = p.glassQuiet) }
        BoxWithConstraints(
            Modifier.weight(1f).heightIn(min = Layout.control).padding(start = if (plus != null) Space.compact else 12.dp, top = 10.dp, bottom = 10.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            val room = constraints.maxWidth
            // From one edge, so that the cursor stands on the first line of a hint that needs two.
            Box {
                if (draft.isEmpty()) {
                    val measurer = rememberTextMeasurer()
                    val fits = measurer.measure(WHILE_IT_WORKS, Type.body, softWrap = false).size.width <= room
                    SText(if (!working) "Ask for a change" else if (fits) WHILE_IT_WORKS else "Add something", style = Type.body.copy(color = p.glassQuiet), maxLines = 2)
                }
                BasicTextField(
                    draft,
                    onDraft,
                    Modifier.fillMaxWidth().heightIn(max = 140.dp).onFocusChanged {
                        focused = it.isFocused
                        onFocus(it.isFocused)
                    }.semantics { contentDescription = "Request for the coding helper" },
                    enabled = enabled,
                    textStyle = Type.body.copy(color = p.text),
                    cursorBrush = SolidColor(p.glassLink),
                )
            }
        }
        if (onReview != null) SButton("Review request", onReview, compact = true, hint = "See what needs your OK")
        else if (typing) IconAction(SovraIcons.Keyboard, "Hide keyboard", hideKeyboard, tint = p.glassQuiet)
        if (working) IconAction(SovraIcons.Stop, "Stop the helper", onStop, enabled = live, background = p.stopBackground, tint = p.primaryForeground)
        if (sends) IconAction(
            SovraIcons.Send, "Send", onSend, enabled = canSend,
            background = if (canSend) p.sendReadyBackground else p.hover,
            tint = if (canSend) p.sendReadyForeground else p.mutedText,
        )
    }
}
