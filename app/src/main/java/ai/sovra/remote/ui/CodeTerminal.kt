/* Terminal: what commands print on the computer. Typing always happens there. */
package ai.sovra.remote.ui

import ai.sovra.remote.protocol.CodeTerminalPanel
import ai.sovra.remote.protocol.UiElement
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun TerminalPart(place: PartPlace, terminal: CodeTerminalPanel?, busy: Boolean, press: (UiElement) -> Unit) = PartPage(place) {
    if (terminal == null) {
        NothingHere("Terminal isn’t open on your computer", "Open a terminal in this project on your computer to read its output here. Typing always happens on your computer.")
        return@PartPage
    }
    if (terminal.tabs.isNotEmpty() || terminal.openAnother != null) PillRow {
        terminal.tabs.forEach { tab ->
            ChoicePill("Terminal ${tab.number}", tab.showing, enabled = !busy && !tab.showing, hint = "Show terminal ${tab.number}") { press(tab.element) }
        }
        terminal.openAnother?.let { IconAction(SovraIcons.Add, "Open another terminal", { press(it) }, enabled = !busy && it.disabled != true) }
    }
    if (terminal.showingEarlier) HeadingRow(
        Modifier.fillMaxWidth().padding(start = Space.small), lead = { SIcon(SovraIcons.Alert, null, tint = LocalPalette.current.warning, size = 18.dp) },
        end = {
            terminal.backToNewest?.let { SButton("Back to newest", { press(it) }, compact = true, pill = true, enabled = !busy && it.disabled != true) }
        },
        gap = 10.dp,
    ) { SText(terminal.earlierStatus ?: "Showing earlier output.", style = Type.caption) }
    val p = LocalPalette.current
    Surface(Modifier.weight(1f).fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = p.codeBackground) {
        SelectionContainer {
            Box(Modifier.fillMaxSize().verticalScroll(rememberEndScroll()).horizontalScroll(rememberScrollState())) {
                androidx.compose.material3.Text(terminal.output ?: "No terminal output yet.", Modifier.padding(14.dp), color = p.text, style = Mono, softWrap = false)
            }
        }
    }
    SText("You can read here. Type commands on your computer.", Modifier.padding(start = Space.small, end = Space.small, bottom = place.bottomRoom + Space.small), style = Type.caption, tone = TextTone.Secondary)
}
