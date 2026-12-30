/* See it running: how the project runs on the computer, what can be pressed from here, and what must be done there. */
package ai.sovra.remote.ui

import ai.sovra.remote.protocol.CodeAnswer
import ai.sovra.remote.protocol.CodeLiveOutput
import ai.sovra.remote.protocol.UiElement
import ai.sovra.remote.protocol.isComputerOnlyLiveButton
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RunningPart(place: PartPlace, output: CodeLiveOutput?, seeRunning: CodeAnswer?, busy: Boolean, press: (UiElement) -> Unit) = ScrollingPartPage(place) {
    if (output == null) NothingHere("Not running right now", "Starting the project and opening it in a browser happens on your computer.")
    else Column(Modifier.padding(horizontal = Space.small), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        SText(output.heading ?: "Your project, running", Modifier.semantics { heading() }, style = Type.sectionTitle)
        output.status?.let { SText(it, tone = TextTone.Secondary) }
        val fromHere = output.buttons.filterNot { isComputerOnlyLiveButton(it.label) }
        if (fromHere.isNotEmpty()) FlowRow(
            Modifier.padding(top = Space.small), horizontalArrangement = Arrangement.spacedBy(Space.small), verticalArrangement = Arrangement.spacedBy(Space.small),
        ) {
            fromHere.forEach { button ->
                SButton(button.label, { press(button.element) }, variant = ButtonVariant.Primary, pill = true, enabled = !busy && button.element.disabled != true)
            }
        }
    }
    val there = (output?.computerOnlyButtons.orEmpty().map { it.label } + listOfNotNull(seeRunning?.label)).distinct()
    if (there.isEmpty()) return@ScrollingPartPage
    Column {
        GroupTitle("Do this at your computer")
        // Read, not pressed: they open a window or a browser there.
        there.forEach { label ->
            Row(
                Modifier.heightIn(min = Layout.control).padding(horizontal = 12.dp).semantics(mergeDescendants = true) {},
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SIcon(SovraIcons.Computer, null, tint = LocalPalette.current.secondaryText, size = 20.dp)
                SText(label)
            }
        }
        SText("These open a window or a browser there, so they can’t be started from here.", Modifier.padding(horizontal = 12.dp), style = Type.caption, tone = TextTone.Secondary)
    }
}
