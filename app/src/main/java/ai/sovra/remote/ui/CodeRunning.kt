/*
 * See it running: how the project runs on the computer, and the computer's own buttons for it. Some
 * open a window or a browser there, and that is said plainly. Only a tap on one presses it: opening
 * this part presses nothing.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.protocol.CodeAnswer
import ai.sovra.remote.protocol.CodeLiveOutput
import ai.sovra.remote.protocol.UiElement
import ai.sovra.remote.protocol.isComputerOnlyLiveButton
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** @param opener the button in the project's bar that starts or opens it. */
@Composable
internal fun RunningPart(place: PartPlace, output: CodeLiveOutput?, opener: CodeAnswer?, busy: Boolean, press: (UiElement) -> Unit) = ScrollingPartPage(place) {
    if (output == null) NothingHere("Not running right now", "Starting the project and opening it in a browser happens on your computer.")
    else Column(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(Space.snug)) {
        SText(output.heading ?: "Your project, running", Modifier.semantics { heading() }, style = Type.sectionTitle)
        output.status?.let { SText(it, tone = TextTone.Secondary) }
    }
    val row = @Composable { button: CodeAnswer, icon: ImageVector ->
        PageRow(
            { press(button.element) }, button.label, enabled = !busy && button.element.disabled != true,
            lead = { SIcon(icon, null, tint = LocalPalette.current.link, size = 20.dp) },
        ) { SText(button.label, style = Type.body.copy(fontWeight = FontWeight.Medium)) }
    }
    val (there, here) = output?.buttons.orEmpty().partition { isComputerOnlyLiveButton(it.label) }
    if (here.isNotEmpty()) Column { here.forEach { row(it, SovraIcons.Refresh) } }
    val opens = there + listOfNotNull(opener?.takeIf { one -> there.none { it.label == one.label } })
    if (opens.isNotEmpty()) Column {
        GroupTitle("On your computer")
        opens.forEach { row(it, SovraIcons.Computer) }
        SText(
            "These open a window or a browser there. Look at your computer after you tap one.",
            Modifier.padding(horizontal = 12.dp, vertical = Space.compact), style = Type.caption, tone = TextTone.Secondary,
        )
    }
}
