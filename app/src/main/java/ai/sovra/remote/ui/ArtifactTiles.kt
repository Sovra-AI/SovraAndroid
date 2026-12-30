/*
 * How the Artifacts gallery looks: tiles, rows beside a reader, and the tabs above them. Every
 * item has the same colours. Its preview or icon and the word under its title tell its kind.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.protocol.LibraryItem
import ai.sovra.remote.protocol.LibraryKind
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected as semanticsSelected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** What every tile and every row's icon stands on. Words on it are [Palette.text]. */
internal val Palette.artifactGround: Color get() = surface

/** Icons, tick boxes and step numbers on it. */
internal val Palette.artifactSign: Color get() = secondaryText

internal fun artifactIcon(kind: LibraryKind, detail: String): ImageVector = when (kind) {
    LibraryKind.Recording -> SovraIcons.Mic
    LibraryKind.Meeting -> SovraIcons.Calendar
    LibraryKind.Folder -> SovraIcons.Folder
    LibraryKind.Note -> SovraIcons.Book
    LibraryKind.File -> SovraIcons.Document
    LibraryKind.Saved -> when (detail) {
        "Table" -> SovraIcons.Table
        "Checklist" -> SovraIcons.Check
        "Workflow" -> SovraIcons.Workflow
        "Web page", "Website project" -> SovraIcons.Leaves
        "Picture" -> SovraIcons.Eye
        "Screen" -> SovraIcons.Computer
        "Code" -> SovraIcons.Code
        "Data" -> SovraIcons.Stack
        "Note" -> SovraIcons.Book
        else -> SovraIcons.Document
    }
}

private val PREVIEW_HEIGHT = 132.dp

/** Square corners at the bottom would show in the press ripple. Round ones would cut into the words. */
private val TILE_SHAPE = RoundedCornerShape(topStart = Radius.card, topEnd = Radius.card, bottomStart = Radius.button, bottomEnd = Radius.button)

@Composable
internal fun ArtifactTile(item: LibraryItem, caption: String, projects: String, lines: List<PreviewLine>, open: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(TILE_SHAPE)
            .clickable(role = Role.Button, onClickLabel = "Open", onClick = open),
        verticalArrangement = Arrangement.spacedBy(Space.hair),
    ) {
        PreviewPane(item, lines)
        Column(Modifier.padding(start = Space.compact, end = Space.compact, top = Space.small, bottom = Space.small)) {
            SText(item.title.ifBlank { item.kind.label }, style = Type.body.copy(fontWeight = FontWeight.SemiBold), maxLines = 2)
            ArtifactDetails(caption, projects)
        }
    }
}

@Composable
private fun ArtifactDetails(caption: String, projects: String) {
    SText(caption, style = Type.caption, tone = TextTone.Secondary, maxLines = 2)
    if (projects.isNotEmpty()) SText(projects, style = Type.caption, tone = TextTone.Secondary, maxLines = 2)
}

/** A glimpse for the eye. A screen reader gets the title and caption, not half a document. */
@Composable
private fun PreviewPane(item: LibraryItem, lines: List<PreviewLine>) {
    val p = LocalPalette.current
    Box(
        Modifier
            .fillMaxWidth()
            .height(PREVIEW_HEIGHT)
            .clip(RoundedCornerShape(Radius.card))
            .background(p.artifactGround)
            .clearAndSetSemantics {}
            .padding(Space.medium),
        contentAlignment = if (lines.isEmpty()) Alignment.Center else Alignment.TopStart,
    ) {
        if (lines.isEmpty()) SIcon(artifactIcon(item.kind, item.detail), null, size = 34.dp, tint = p.artifactSign)
        else Column(verticalArrangement = Arrangement.spacedBy(Space.hair)) {
            lines.take(previewLinesShown(LocalDensity.current.fontScale)).forEach { PreviewText(it) }
        }
    }
}

@Composable
private fun PreviewText(line: PreviewLine) {
    val sign = LocalPalette.current.artifactSign
    val style = Type.caption
    val strong = style.copy(fontWeight = FontWeight.Bold)
    Row(horizontalArrangement = Arrangement.spacedBy(Space.small), verticalAlignment = Alignment.CenterVertically) {
        when (line.look) {
            PreviewLook.Heading -> SText(line.text, style = strong, maxLines = 1)
            PreviewLook.Body -> SText(line.text, style = style, maxLines = 1)
            PreviewLook.Done, PreviewLook.ToDo -> {
                val shape = RoundedCornerShape(Space.compact)
                val box = Modifier.size(12.dp).clip(shape)
                Box(if (line.look == PreviewLook.Done) box.background(sign) else box.border(1.5.dp, sign, shape))
                SText(line.text, style = style, maxLines = 1)
            }
            PreviewLook.Step -> {
                SText("${line.number}", style = strong.copy(color = sign), maxLines = 1)
                SText(line.text, style = style, maxLines = 1)
            }
            PreviewLook.Cells -> {
                SText(line.text, Modifier.weight(1f), style = style, maxLines = 1)
                if (line.value.isNotEmpty()) SText(line.value, Modifier.weight(1f, fill = false), style = style, maxLines = 1)
            }
        }
    }
}

@Composable
internal fun ArtifactRow(item: LibraryItem, caption: String, projects: String, selected: Boolean, open: () -> Unit) {
    val p = LocalPalette.current
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Layout.control)
            .clip(RoundedCornerShape(Radius.control))
            .background(if (selected) p.selection else Color.Transparent)
            .clickable(role = Role.Button, onClickLabel = "Open", onClick = open)
            .semantics { semanticsSelected = selected }
            .padding(Space.small),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(42.dp).clip(RoundedCornerShape(Radius.button)).background(p.artifactGround), contentAlignment = Alignment.Center) {
            SIcon(artifactIcon(item.kind, item.detail), null, size = 20.dp, tint = p.artifactSign)
        }
        Column(Modifier.weight(1f)) {
            SText(item.title.ifBlank { item.kind.label }, style = Type.label, maxLines = 2)
            ArtifactDetails(caption, projects)
        }
    }
}

/** In the order a person looks for things, not the wire's. */
private val TABS = listOf(
    null, LibraryKind.Saved, LibraryKind.File, LibraryKind.Note, LibraryKind.Folder, LibraryKind.Meeting, LibraryKind.Recording,
)

@Composable
internal fun ArtifactTabs(chosen: LibraryKind?, scroll: ScrollState, choose: (LibraryKind?) -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().horizontalScroll(scroll).selectableGroup()) {
        TABS.forEach { kind ->
            val selected = kind == chosen
            Box(
                Modifier
                    .heightIn(min = Layout.control)
                    .widthIn(min = Layout.control)
                    .clip(RoundedCornerShape(Radius.control))
                    .background(if (selected) p.selection else Color.Transparent)
                    .selectable(selected, role = Role.Tab) { choose(kind) }
                    .semantics { contentDescription = kind?.label ?: "All types" }
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                SText(kind?.label ?: "All", style = Type.label, tone = if (selected) TextTone.Primary else TextTone.Secondary, maxLines = 1)
            }
        }
    }
}

/** Something to do with the open item: a word on the phone's bottom bar, an icon beside the list. */
internal data class ReaderAction(
    val icon: ImageVector,
    val label: String,
    val says: String,
    val enabled: Boolean,
    val run: () -> Unit,
)

@Composable
internal fun ReaderBar(actions: List<ReaderAction>, stacked: Boolean) {
    val p = LocalPalette.current
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.sheet)).background(p.surfaceContainerHigh).padding(Space.compact),
        horizontalArrangement = Arrangement.spacedBy(Space.compact),
    ) {
        actions.forEach { action ->
            val button = Modifier
                .weight(1f)
                .heightIn(min = Layout.control)
                .clip(RoundedCornerShape(Radius.card))
                .clickable(enabled = action.enabled, role = Role.Button, onClickLabel = action.says, onClick = action.run)
                .semantics { contentDescription = action.says }
                .padding(horizontal = Space.small, vertical = Space.small)
            val content: @Composable () -> Unit = {
                val tone = if (action.enabled) TextTone.Primary else TextTone.Muted
                SIcon(action.icon, null, tint = toneColor(tone))
                SText(action.label, style = Type.label, tone = tone, maxLines = 1)
            }
            if (stacked) Column(button, Arrangement.spacedBy(Space.compact, Alignment.CenterVertically), Alignment.CenterHorizontally) { content() }
            else Row(button, Arrangement.spacedBy(Space.small, Alignment.CenterHorizontally), Alignment.CenterVertically) { content() }
        }
    }
}
