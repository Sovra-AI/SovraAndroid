/*
 * The sheets of Code: from the bottom of a phone, and as a panel in the middle of a wide window,
 * like the sheet behind the bird. Here is the one with everything in the project; the one behind
 * the message box's + is in `CodePlus.kt`.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.protocol.CodeAnswer
import ai.sovra.remote.protocol.SAVE_NAME
import ai.sovra.remote.protocol.SESSION_NAME
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.launch

/** @param content gets `choose`: it does one thing and closes the sheet. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CodeSheet(wide: Boolean, onClose: () -> Unit, content: @Composable ColumnScope.(choose: (() -> Unit) -> Unit) -> Unit) {
    // One choice closes it. A second tap while it slides away must not do something as well.
    var used by remember { mutableStateOf(false) }
    if (wide) {
        Dialog(onClose) {
            Column(
                Modifier.widthIn(max = 460.dp).fillMaxWidth().glass(RoundedCornerShape(Radius.sheet)).verticalScroll(rememberScrollState())
                    .padding(horizontal = Space.medium, vertical = Space.large),
            ) {
                content { action ->
                    if (!used) {
                        used = true
                        action()
                        onClose()
                    }
                }
            }
        }
        return
    }
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val shape = RoundedCornerShape(topStart = SHEET_CORNER, topEnd = SHEET_CORNER)
    ModalBottomSheet(
        onClose, sheetState = sheet, shape = shape, containerColor = Color.Transparent, contentColor = LocalPalette.current.text,
        // The sheet's own ground goes down behind the system's bar, and so its room is made inside of it.
        dragHandle = null, contentWindowInsets = { WindowInsets(0) },
    ) {
        Column(Modifier.fillMaxWidth().glass(shape).navigationBarsPadding()) {
            Box(Modifier.align(Alignment.CenterHorizontally).padding(vertical = 10.dp).size(36.dp, Space.compact).clip(RoundedCornerShape(Radius.pill)).background(LocalPalette.current.mutedText.copy(alpha = 0.5f)))
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(start = Space.medium, end = Space.medium, top = Space.small, bottom = Space.medium)) {
                content { action ->
                    if (!used) {
                        used = true
                        action()
                        scope.launch { sheet.hide() }.invokeOnCompletion { onClose() }
                    }
                }
            }
        }
    }
}

private val SHEET_CORNER = 32.dp

/** Everything in this project, each with a line in plain words. */
@Composable
internal fun ProjectSheet(
    wide: Boolean, project: String?, session: String?,
    /** Null when the computer does not offer it. */
    onRename: (() -> Unit)?, canRename: Boolean,
    runsOn: CodeAnswer?,
    onPart: (CodePart) -> Unit, onRunsOn: () -> Unit, onClose: () -> Unit,
) = CodeSheet(wide, onClose) { choose ->
    HeadingRow(
        Modifier.fillMaxWidth().padding(start = Space.small, bottom = Space.medium),
        lead = {},
        end = {
            if (onRename != null) SButton("Rename", { choose(onRename) }, enabled = canRename, pill = true, says = "Rename ${session.orEmpty()}".trim())
        },
        gap = 12.dp,
    ) {
        Column {
            SText(project ?: "This project", Modifier.semantics { heading() }, style = Type.title.copy(fontWeight = FontWeight.SemiBold))
            session?.let { SText(it, style = Type.label.copy(fontWeight = FontWeight.Normal), tone = TextTone.Secondary) }
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (largeText() || maxWidth < 280.dp) 1 else 2
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val across = with(density) { ((maxWidth - Space.small) / 2 - TILE_INSET * 2).roundToPx().coerceAtLeast(1) }
        Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
            CodePart.entries.chunked(columns).forEach { row ->
                // Tiles beside each other are as tall as the taller one.
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(Space.small)) {
                    // One name on two lines has the others in its row leave room for two, so that the lines under them start at one height.
                    val name = if (columns == 1) 0.dp else with(density) { row.maxOf { measurer.measure(it.title, TileName, constraints = Constraints(maxWidth = across)).size.height }.toDp() }
                    row.forEach { part -> PartTile(part, tall = columns > 1, name, Modifier.weight(1f).fillMaxHeight()) { choose { onPart(part) } } }
                }
            }
        }
    }
    runsOn?.let {
        SheetLine(SovraIcons.Chip, "Runs on ${boardName(it)}", "Change where it runs", chevron = true) { choose(onRunsOn) }
    }
}

private val TileName = Type.body.copy(lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
private val TILE_INSET = 14.dp

@Composable
private fun PartTile(part: CodePart, tall: Boolean, name: Dp, modifier: Modifier, onClick: () -> Unit) {
    val p = LocalPalette.current
    val picture = @Composable {
        val tone = p.tiles[part.tone]
        Box(Modifier.size(38.dp).clip(RoundedCornerShape(13.dp)).background(tone.fill), contentAlignment = Alignment.Center) {
            SIcon(part.icon, null, tint = tone.ink, size = 20.dp)
        }
    }
    val words = @Composable {
        Column {
            SText(part.title, Modifier.heightIn(min = name), style = TileName)
            SText(part.about, style = Type.caption, tone = TextTone.Secondary)
        }
    }
    val ground = modifier
        .clip(RoundedCornerShape(22.dp))
        .background(p.hover)
        .clickable(role = Role.Button, onClickLabel = "Open ${part.title}", onClick = onClick)
        .semantics(mergeDescendants = true) { contentDescription = "${part.title}. ${part.about}" }
        .padding(TILE_INSET)
    // From the top, so that pictures, names and lines of tiles beside each other stand at one height.
    if (tall) Column(ground.heightIn(min = 84.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        picture()
        words()
    } else Row(ground, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        picture()
        words()
    }
}

/**
 * One line of a sheet: a picture, what it does and a line about it.
 *
 * @param says instead of the two lines, for a screen reader.
 */
@Composable
internal fun SheetLine(icon: ImageVector, title: String, about: String?, enabled: Boolean = true, says: String? = null, chevron: Boolean = false, onClick: () -> Unit) = Row(
    Modifier
        .fillMaxWidth()
        .heightIn(min = 56.dp)
        .clip(RoundedCornerShape(Radius.control))
        .alpha(if (enabled) 1f else 0.5f)
        .clickable(enabled = enabled, role = Role.Button, onClickLabel = title, onClick = onClick)
        .semantics(mergeDescendants = true) { if (says != null) contentDescription = says }
        .padding(horizontal = 12.dp, vertical = Space.small),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(Space.medium),
) {
    SIcon(icon, null, tint = LocalPalette.current.link, size = 21.dp)
    Column(Modifier.weight(1f)) {
        SText(title, style = Type.body.copy(fontWeight = FontWeight.Medium))
        about?.let { SText(it, style = Type.caption, tone = TextTone.Secondary) }
    }
    if (chevron) SIcon(SovraIcons.Chevron, null, tint = LocalPalette.current.mutedText, size = 18.dp)
}

/** Where the project runs, without the words round its name. */
internal fun boardName(runsOn: CodeAnswer) = runsOn.label.removePrefix("Runs on ").removeSuffix(". Change where it runs").trim().ifEmpty { "Board" }

/**
 * Another name for the open session, over whichever page is open. Nothing is pressed on the computer
 * before it is saved.
 *
 * @param open the box for it is open there already. Then **Cancel** closes that too.
 */
@Composable
internal fun RenameDialog(name: String, open: Boolean, busy: Boolean, onSave: (String) -> Unit, onCancel: () -> Unit) {
    var words by rememberSaveable { mutableStateOf(name) }
    val save = { if (!busy && words.isNotBlank()) onSave(words) }
    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = LocalPalette.current.surface,
        title = { SText(RENAME_SESSION, style = Type.sectionTitle) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
                SearchBox(words, { words = it }, SESSION_NAME, icon = SovraIcons.Compose, clearLabel = "Clear the name", onSearch = save)
                if (!open) SText(RENAME_THERE, style = Type.caption, tone = TextTone.Secondary)
            }
        },
        dismissButton = { SButton("Cancel", onCancel, variant = ButtonVariant.Ghost) },
        confirmButton = { SButton(SAVE_NAME, save, variant = ButtonVariant.Primary, pill = true, enabled = !busy && words.isNotBlank()) },
    )
}

internal const val RENAME_SESSION = "Rename session"
internal const val RENAME_THERE = "Opens the rename field on your computer and saves this name."
