/*
 * What is behind the bird: the computer this phone is on, how the connection is, and
 * everything else that is not about the page. From the bottom of a phone, and as a panel in
 * the middle of a wide window.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.data.ConnectionAction
import ai.sovra.remote.data.ConnectionProgress
import ai.sovra.remote.data.SavedDesktop
import ai.sovra.remote.data.RemoteState
import ai.sovra.remote.data.actionLabel
import ai.sovra.remote.data.linkOf
import ai.sovra.remote.data.modelNote
import ai.sovra.remote.data.offersTryNow
import ai.sovra.remote.data.sheetWords
import ai.sovra.remote.protocol.DesktopNotice
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.launch

/** What the sheet offers now. Null where this computer, or this moment, has nothing to open. */
data class BirdPlaces(
    /** Unread notifications. */
    val unread: Long?,
    /** Sessions that wait for the person, and which one in words. */
    val sessionsNeedYou: Long?,
    val sessionsNote: String?,
    /** The AI model in use, while another can be chosen. */
    val model: String?,
    /** What waits for the person, where the page behind the sheet has room for a few words about it only. */
    val waiting: List<DesktopNotice> = emptyList(),
    /** The goal of the one session that waits. */
    val goal: String? = null,
)

enum class BirdPlace { Waiting, Notifications, Sessions, Model, AddComputer, Settings }

/**
 * @param computers every paired computer, this one too.
 * @param onHide puts what waits aside without opening it. The sheet stays.
 * @param onTryNow skips the wait for the next try. The sheet stays, and says how it goes.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BirdSheet(
    state: RemoteState, places: BirdPlaces, computers: List<SavedDesktop>, wide: Boolean,
    onSwitch: (String) -> Unit, onOpen: (BirdPlace) -> Unit, onHide: () -> Unit, onTryNow: () -> Unit, onClose: () -> Unit,
) {
    val p = LocalPalette.current
    // One choice closes it. A second tap while it slides away must not do something as well.
    var used by remember { mutableStateOf(false) }
    if (wide) {
        fun choose(action: () -> Unit) {
            if (used) return
            used = true
            onClose()
            action()
        }
        Dialog(onClose) {
            Surface(Modifier.widthIn(max = 420.dp).fillMaxWidth(), shape = RoundedCornerShape(Radius.sheet), color = p.surface) {
                BirdSheetRows(state, places, computers, used, { choose { onSwitch(it) } }, { choose { onOpen(it) } }, onHide, onTryNow, Modifier.padding(top = Space.large))
            }
        }
        return
    }
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    fun choose(action: () -> Unit) {
        if (used) return
        used = true
        action()
        scope.launch { sheet.hide() }.invokeOnCompletion { onClose() }
    }
    ModalBottomSheet(
        onClose, sheetState = sheet, containerColor = p.surface, contentColor = p.text,
        shape = RoundedCornerShape(topStart = Radius.sheet, topEnd = Radius.sheet),
    ) { BirdSheetRows(state, places, computers, used, { choose { onSwitch(it) } }, { choose { onOpen(it) } }, onHide, onTryNow) }
}

/** @param used a choice was made and the sheet is going away: what it began must not change a row under the finger. */
@Composable
private fun BirdSheetRows(
    state: RemoteState, places: BirdPlaces, computers: List<SavedDesktop>, used: Boolean,
    onSwitch: (String) -> Unit, onOpen: (BirdPlace) -> Unit, onHide: () -> Unit, onTryNow: () -> Unit, modifier: Modifier = Modifier,
) {
    val p = LocalPalette.current
    val name = state.desktop?.name ?: "Your computer"
    val now = rememberNow() // the seconds to the next try
    // Scrolls when large words make it taller than the window.
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = Space.medium, end = Space.medium, bottom = Space.large)) {
        HeadingRow(
            Modifier.fillMaxWidth().padding(start = Space.small, end = Space.small, bottom = Space.medium),
            lead = { Bird(44.dp) },
            end = { SwitchButton(name, state.desktop?.address?.device, computers, onSwitch) { onOpen(BirdPlace.Settings) } },
            gap = 14.dp,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(Space.hair)) {
                SText(name, Modifier.semantics { heading() }, style = Type.title, maxLines = 2)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.snug)) {
                    ConnectionDot(linkOf(state), 10.dp, ground = p.surface)
                    SText(sheetWords(state, now), Modifier.weight(1f, fill = false), style = Type.caption.copy(fontSize = Type.label.fontSize), tone = TextTone.Secondary)
                    if (state.working) CircularProgressIndicator(Modifier.size(12.dp).clearAndSetSemantics {}, color = p.ring, strokeWidth = 2.dp)
                }
                // It keeps its place during a try, so the sheet does not change its height each time.
                if (offersTryNow(state, now)) {
                    SButton(actionLabel(ConnectionAction.TryNow), onTryNow, compact = true, enabled = state.progress?.step == ConnectionProgress.Step.Waiting)
                }
            }
        }
        if (places.waiting.isNotEmpty()) Box(Modifier.padding(bottom = Space.small)) {
            NeedsYouCard(places.waiting, { onOpen(BirdPlace.Waiting) }, onHide, places.goal, whole = true)
        }
        places.unread?.let { unread ->
            SheetRow(SovraIcons.Bell, "Notifications", null, unread, "$unread unread") { onOpen(BirdPlace.Notifications) }
        }
        places.sessionsNeedYou?.let { count ->
            // Said once: not here too where the same words are already above.
            val note = places.sessionsNote?.takeIf { words -> places.waiting.none { it.title == words } }
            SheetRow(SovraIcons.Sessions, "Sessions", note, count, if (count == 1L) "1 needs you" else "$count need you") { onOpen(BirdPlace.Sessions) }
        }
        places.model?.let { model ->
            val waits = state.working && !used
            SheetRow(SovraIcons.Chip, "AI model", modelNote(model, waits), enabled = !waits) { onOpen(BirdPlace.Model) }
        }
        SheetRow(SovraIcons.Computer, "Add a computer") { onOpen(BirdPlace.AddComputer) }
        SheetRow(SovraIcons.Settings, "Settings") { onOpen(BirdPlace.Settings) }
    }
}

/** The other computers this phone is paired with, and where they are managed. */
@Composable
private fun SwitchButton(name: String, device: String?, computers: List<SavedDesktop>, onSwitch: (String) -> Unit, onManage: () -> Unit) {
    val p = LocalPalette.current
    var open by remember { mutableStateOf(false) }
    Box {
        SButton("Switch", { open = true }, compact = true, says = "Switch computers", hint = "See the computers this phone is paired with")
        DropdownMenu(open, { open = false }, containerColor = p.surfaceContainerHigh, shape = RoundedCornerShape(Radius.control)) {
            SText("Selected · $name", Modifier.padding(Space.medium), style = Type.label)
            computers.filter { it.address.device != device }.forEach { other ->
                DropdownMenuItem(text = { SText("Switch to ${other.name}") }, onClick = { open = false; onSwitch(other.address.device) })
            }
            DropdownMenuItem(text = { SText("Manage computers") }, onClick = { open = false; onManage() })
        }
    }
}

/**
 * @param counted [count] in words, for a screen reader.
 * @param enabled false while it waits. [note] says why, so it alone is not dimmed.
 */
@Composable
private fun SheetRow(icon: ImageVector, title: String, note: String? = null, count: Long = 0, counted: String = "", enabled: Boolean = true, onClick: () -> Unit) {
    val p = LocalPalette.current
    val dim = Modifier.alpha(if (enabled) 1f else 0.5f)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .clip(RoundedCornerShape(Radius.control))
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = "Open $title", onClick = onClick)
            .then(if (count > 0) Modifier.semantics { stateDescription = counted } else Modifier)
            .padding(horizontal = Space.small, vertical = Space.small),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Space.medium),
    ) {
        SIcon(icon, null, dim, tint = p.link, size = 23.dp)
        Column(Modifier.weight(1f)) {
            SText(title, dim, style = Type.body.copy(fontSize = 16.5.sp, fontWeight = FontWeight.Medium))
            note?.let { SText(it, style = Type.caption.copy(fontSize = Type.label.fontSize), tone = TextTone.Secondary, maxLines = 2) }
        }
        if (count > 0) CountBadge(count) else SIcon(SovraIcons.Chevron, null, dim, tint = p.mutedText, size = 18.dp)
    }
}
