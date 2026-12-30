/*
 * See it running: how the project runs on the computer, and the computer's own buttons for it. Some
 * answer only a person there. Those are named and are no buttons here. Opening this part presses
 * nothing.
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * @param opener the button in the project's bar that opens the page there, while the project starts or runs.
 * @param at where it runs, when the computer says so.
 * @param run the button that has the helper start it.
 */
@Composable
internal fun RunningPart(
    place: PartPlace, output: CodeLiveOutput?, opener: CodeAnswer?, at: String?, run: CodeAnswer?, busy: Boolean, press: (UiElement) -> Unit,
) = ScrollingPartPage(place) {
    when {
        output != null -> HowItRuns(output.heading ?: "Your project, running", output.status)
        // Until it runs the computer names no address.
        opener != null -> HowItRuns(if (at != null) "Your project is running on your computer." else "Your project is starting or running on your computer.", at)
        run != null -> NothingHere("Not running right now", howToStart(runName(run)))
        else -> NothingHere("Not running right now", "Starting the project and opening it in a browser happens on your computer.")
    }
    val (there, here) = output?.buttons.orEmpty().partition { isComputerOnlyLiveButton(it.label) }
    if (here.isNotEmpty()) Column {
        here.forEach { button ->
            PageRow(
                { press(button.element) }, button.label, enabled = !busy && button.element.disabled != true,
                lead = { SIcon(iconOf(button.label), null, tint = LocalPalette.current.link, size = 20.dp) },
            ) { SText(button.label, style = Type.body.copy(fontWeight = FontWeight.Medium)) }
        }
    }
    // Its page is open there already: then its button closes it.
    val only = there.map { it.label } + listOfNotNull(opener?.label?.substringBefore(": ")?.takeIf { output == null })
    if (only.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
        GroupTitle("On your computer")
        only.forEach { SText(it, Modifier.padding(horizontal = 12.dp)) }
        SText(
            if (only.size == 1) "This answers only at your computer." else "These answer only at your computer.",
            Modifier.padding(horizontal = 12.dp), style = Type.caption, tone = TextTone.Secondary,
        )
    }
}

/** @param run what its button behind the + is called. */
internal fun howToStart(run: String) = "To start it, tap + in the message box, then “$run”. The helper starts it and asks first if it has to."

@Composable
private fun HowItRuns(title: String, about: String?) = Column(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(Space.snug)) {
    SText(title, Modifier.semantics { heading() }, style = Type.sectionTitle)
    about?.takeIf { it.isNotBlank() }?.let { SText(it, tone = TextTone.Secondary) }
}

private fun iconOf(label: String) = when {
    label.startsWith("Stop") -> SovraIcons.Stop
    label.startsWith("Load") -> SovraIcons.Refresh
    label.startsWith("Close") -> SovraIcons.Close
    else -> SovraIcons.Computer
}
