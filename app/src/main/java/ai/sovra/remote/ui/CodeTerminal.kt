/* Terminal: what commands print on the computer. Typing always happens there. */
package ai.sovra.remote.ui

import ai.sovra.remote.protocol.CodeTerminalPanel
import ai.sovra.remote.protocol.UiElement
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.layout.Layout as ComposeLayout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp

/** Less of the output than this is no use. In a window without the room for it the whole page scrolls. */
private val OUTPUT_LEAST = 160.dp

@Composable
internal fun TerminalPart(place: PartPlace, terminal: CodeTerminalPanel?, busy: Boolean, press: (UiElement) -> Unit) {
    if (terminal == null) return ScrollingPartPage(place) {
        NothingHere("Terminal isn’t open on your computer", "Open a terminal in this project on your computer to read its output here. Typing always happens on your computer.")
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val page = constraints.maxHeight
        ComposeLayout(
            content = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    PartTitle(place)
                    AboveTheOutput(terminal, busy, press)
                }
                TerminalOutput(terminal.output)
                SText("You can read here. Type commands on your computer.", Modifier.padding(start = Space.small, top = Space.small, end = Space.small), style = Type.caption, tone = TextTone.Secondary)
            },
            modifier = Modifier.verticalScroll(rememberScrollState()).padding(top = place.topRoom, bottom = place.endRoom),
        ) { (above, output, under), bounds ->
            val head = above.measure(bounds)
            val foot = under.measure(bounds)
            val gap = 12.dp.roundToPx()
            val at = head.height + if (head.height > 0) gap else 0
            val free = page - (place.topRoom + place.endRoom).roundToPx() - at - foot.height
            val text = output.measure(Constraints.fixed(bounds.maxWidth, maxOf(free, OUTPUT_LEAST.roundToPx())))
            layout(bounds.maxWidth, at + text.height + foot.height) {
                head.place(0, 0)
                text.place(0, at)
                foot.place(0, at + text.height)
            }
        }
    }
}

/** Which terminal, and the way back when it was scrolled on the computer. */
@Composable
private fun AboveTheOutput(terminal: CodeTerminalPanel, busy: Boolean, press: (UiElement) -> Unit) {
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
}

@Composable
private fun TerminalOutput(text: String?) {
    val p = LocalPalette.current
    Surface(shape = RoundedCornerShape(20.dp), color = p.codeBackground) {
        SelectionContainer {
            Box(Modifier.fillMaxSize().verticalScroll(rememberEndScroll()).horizontalScroll(rememberScrollState())) {
                androidx.compose.material3.Text(text ?: "No terminal output yet.", Modifier.padding(14.dp), color = p.text, style = Mono, softWrap = false)
            }
        }
    }
}
