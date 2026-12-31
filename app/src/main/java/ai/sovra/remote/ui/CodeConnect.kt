/* Where the open project runs: which board or computer, and its address. For a project that is for a board. */
package ai.sovra.remote.ui

import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.protocol.CodeWhereRuns
import ai.sovra.remote.protocol.UiElement
import ai.sovra.remote.protocol.WHERE_RUNS_ADDRESS
import ai.sovra.remote.protocol.WHERE_RUNS_COMBO
import ai.sovra.remote.protocol.chooseInCode
import ai.sovra.remote.protocol.ref
import ai.sovra.remote.protocol.setBoardAddress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

internal const val WHERE_IT_RUNS = "Where this project runs"
internal const val OPENING_WHERE = "Opening where this project runs on your computer…"
internal const val OPEN_WHERE = "Open it"
internal const val BOARD_NAME = "Board name"
internal const val BOARD_NAMES = "For example Raspberry Pi, Arduino or NVIDIA Jetson. Write No board to use only your computer."
internal const val SET_ADDRESS = "Set the address"

/**
 * @param offered the computer has a button that opens it there, which [onShow] presses once more.
 * @param runsOn `Pi 5 · pi@kitchen.local`: the list there has a fixed name and does not say what is chosen in it. Null without a board.
 */
@Composable
internal fun ConnectPart(store: RemoteStore, place: PartPlace, where: CodeWhereRuns?, runsOn: String?, offered: Boolean, busy: Boolean, onShow: () -> Unit) {
    if (where == null) return PartPage(place) {
        CodeWaiting(OPENING_WHERE, Modifier.padding(bottom = place.endRoom), spinning = busy) {
            if (offered) SButton(OPEN_WHERE, onShow, pill = true, enabled = !busy)
        }
    }
    ScrollingPartPage(place) {
        where.target?.let { WhichBoard(store, it, where.targetValue ?: runsOn, place.session, busy) }
        // The computer takes no address without a board.
        where.address?.let { ItsAddress(store, it, runsOn != null, place.session, busy) }
    }
}

/** The computer keeps its list of boards to itself, so the name is typed. */
@Composable
private fun WhichBoard(store: RemoteStore, picker: UiElement, value: String?, session: String?, busy: Boolean) = GroupedSection {
    var picking by rememberOwned(session) { false }
    var words by rememberOwned(session) { "" }
    GroupedRow(
        title = WHERE_RUNS_COMBO, subtitle = value ?: "Tap to choose", icon = SovraIcons.Chip, chevron = true,
        enabled = !busy && picker.disabled != true, hint = "Change where this project runs",
        onClick = {
            words = ""
            picking = !picking
        },
    )
    if (!picking) return@GroupedSection
    val choose = {
        val name = words
        // The box stays with what was typed when the computer does not know that name.
        if (name.isNotBlank() && store.isFree(busy)) store.launch { if (store.perform { chooseInCode(it, picker.ref(), name) }) picking = false }
    }
    Column(Modifier.padding(start = Space.medium, end = Space.medium, top = Space.small, bottom = Space.medium), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        SearchBox(words, { words = it }, BOARD_NAME, icon = SovraIcons.Chip, clearLabel = "Clear", onSearch = choose)
        SText(BOARD_NAMES, style = Type.caption, tone = TextTone.Secondary)
        Row(horizontalArrangement = Arrangement.spacedBy(Space.small)) {
            SButton("Choose", choose, Modifier.weight(1f), variant = ButtonVariant.Primary, enabled = !busy && words.isNotBlank(), pill = true)
            SButton("Cancel", { picking = false }, Modifier.weight(1f), variant = ButtonVariant.Ghost, enabled = !busy, pill = true)
        }
    }
}

@Composable
private fun ItsAddress(store: RemoteStore, box: UiElement, forABoard: Boolean, session: String?, busy: Boolean) = Column(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(Space.small)) {
    var address by rememberOwned(session) { "" }
    val ready = forABoard && !busy && box.disabled != true
    val set = {
        val words = address
        if (words.isNotBlank() && store.isFree(busy)) store.launch { store.perform { setBoardAddress(it, box.ref(), words) } }
    }
    SText(WHERE_RUNS_ADDRESS, style = Type.caption, tone = TextTone.Secondary)
    SearchBox(address, { address = it }, "pi@raspberrypi.local", icon = SovraIcons.Link, clearLabel = "Clear address", enabled = ready, onSearch = set)
    SButton(SET_ADDRESS, set, Modifier.fillMaxWidth(), enabled = ready && address.isNotBlank(), pill = true)
}
