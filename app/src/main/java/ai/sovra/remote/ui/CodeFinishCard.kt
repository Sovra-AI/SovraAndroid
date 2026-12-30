/*
 * The end of a turn: what was made, how much changed, and the next things to do about it. When it
 * ends is decided in `protocol/CodeSteps.kt`; the result itself comes from `ProjectOutputs.kt`.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.protocol.CodeFinish
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * @param pictured whether the result's picture goes here: not when the conversation or a pane
 *   beside it already shows one.
 * @param onChanges null when the computer has no list of changes to open.
 * @param onUndo null when there is nothing to put back.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FinishCard(finish: CodeFinish, result: NewestResult?, pictured: Boolean, busy: Boolean, onChanges: (() -> Unit)?, onUndo: (() -> Unit)?) {
    val p = LocalPalette.current
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(Radius.bubble), color = p.surface) {
        Column(Modifier.padding(Space.small)) {
            if (pictured) result?.picture?.invoke(Modifier.fillMaxWidth().height(178.dp))
            Column(Modifier.padding(start = 10.dp, end = 10.dp, top = 12.dp, bottom = Space.small), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                FlowRow(
                    Modifier.fillMaxWidth().clearAndSetSemantics {
                        heading()
                        contentDescription = finish.spoken
                    },
                    horizontalArrangement = Arrangement.spacedBy(10.dp), itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                        SIcon(SovraIcons.Check, null, tint = p.success, size = 19.dp)
                        SText("${finish.title}. ${finish.says}", style = Type.body.copy(fontWeight = FontWeight.SemiBold))
                    }
                    if (finish.lines != null) Row(horizontalArrangement = Arrangement.spacedBy(Space.snug)) {
                        SText("+${finish.added}", style = Type.caption, tone = TextTone.Success)
                        SText("−${finish.removed}", style = Type.caption, tone = TextTone.Danger)
                    }
                }
                if (result != null || onChanges != null || onUndo != null) FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(Space.small), verticalArrangement = Arrangement.spacedBy(Space.small),
                ) {
                    result?.let { ResultButtons(it) }
                    onChanges?.let { SButton("See changes", it, pill = true, hint = "Every file that is different") }
                    onUndo?.let { SButton("Undo", it, pill = true, enabled = !busy, says = "Undo changes", hint = "Put every file the last request changed back the way it was") }
                }
            }
        }
    }
}

internal const val OPEN_RESULT = "Open it"
internal const val MORE_RESULTS = "More results"

/** The newest result when no finished turn stands for it: at the end of the conversation or beside it, without a card. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ResultRow(result: NewestResult) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.small), verticalArrangement = Arrangement.spacedBy(Space.small)) { ResultButtons(result) }

@Composable
private fun ResultButtons(result: NewestResult) {
    SButton(OPEN_RESULT, result.open, variant = ButtonVariant.Primary, pill = true, says = result.says)
    result.openMore?.let { SButton(MORE_RESULTS, it, pill = true) }
}
