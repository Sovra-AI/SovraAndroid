/* The project's files, what changed in them, and the file that is open. */
package ai.sovra.remote.ui

import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.protocol.CodeDocument
import ai.sovra.remote.protocol.CodeFiles
import ai.sovra.remote.protocol.CodeViewer
import ai.sovra.remote.protocol.UiElement
import ai.sovra.remote.protocol.fillCodeBox
import ai.sovra.remote.protocol.ref
import ai.sovra.remote.protocol.showCodeFiles
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

@Composable
internal fun FilesPart(
    store: RemoteStore, place: PartPlace, files: CodeFiles?,
    /** The computer has a way to them. */
    offered: Boolean, busy: Boolean, press: (UiElement) -> Unit, onOpen: (UiElement) -> Unit,
) = PartPage(place) {
    var words by rememberSaveable { mutableStateOf("") }
    if (files == null) {
        if (!offered) NothingHere("No files to show right now", "Open a project on your computer to read its files here.")
        else CodeWaiting("Getting the files from your computer…", Modifier.padding(bottom = place.endRoom), spinning = busy) {
            SButton("Open the files", { store.launch { store.perform { showCodeFiles(it) } } }, pill = true, enabled = !busy)
        }
        return@PartPage
    }
    val p = LocalPalette.current
    files.search?.let { box ->
        SearchBox(words, { words = it }, "Find a file by name", onSearch = {
            val text = words
            store.launch { store.perform { fillCodeBox(it, box.ref(), text) } }
        })
    }
    files.problem?.let { SText(it, Modifier.padding(horizontal = Space.small), style = Type.caption, tone = TextTone.Danger) }
    LazyColumn(Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = maxOf(place.endRoom, Space.medium)), verticalArrangement = Arrangement.spacedBy(Space.hair)) {
        files.changed?.let { changed ->
            item(key = "changed") {
                PageRow(
                    { press(changed.element) }, if (changed.chosen) "Hide them" else "List them", chosen = changed.chosen, enabled = !busy,
                    lead = { SIcon(SovraIcons.Compose, null, tint = p.warning, size = 20.dp) },
                ) {
                    SText(changed.label, style = Type.label)
                    SText(if (changed.chosen) "Tap a file to see what changed" else "Tap to list them", style = Type.caption, tone = TextTone.Secondary)
                }
            }
            items(files.changes, key = { "change-${it.element.target}" }) { change ->
                FileRow(change.label, SovraIcons.Compose, 1, p.warning, !busy, "See the change to ${change.label}") { onOpen(change.element) }
            }
            item(key = "changed-end") { VSpace(Space.medium) }
        }
        if (files.rows.isEmpty()) item { SText("Nothing here yet.", Modifier.padding(Space.small), tone = TextTone.Secondary) }
        items(files.rows, key = { it.element.target }) { row ->
            FileRow(
                row.name, if (row.folder) SovraIcons.Folder else SovraIcons.Document, row.depth, if (row.open) p.link else p.text, !busy,
                if (row.folder) "Open or close the folder ${row.name}" else "Read ${row.name}",
            ) { if (row.folder) press(row.element) else onOpen(row.element) }
        }
    }
}

@Composable
private fun FileRow(name: String, icon: ImageVector, depth: Int, color: Color, enabled: Boolean, hint: String, onClick: () -> Unit) = PageRow(
    onClick, hint, Modifier.padding(start = Space.medium * depth), enabled = enabled,
    lead = { SIcon(icon, null, tint = LocalPalette.current.secondaryText, size = 18.dp) },
) { SText(name, style = Type.body.copy(color = color), maxLines = 2) }

/** What the open file is called, for the row on top. */
internal fun fileHead(viewer: CodeViewer?): PartHead {
    val path = viewer?.document?.path ?: viewer?.change?.path
    return PartHead(viewer?.tabs?.firstOrNull { it.chosen }?.label ?: path?.substringAfterLast('/') ?: "File", path, back = "Back to the files")
}

@Composable
internal fun FilePart(place: PartPlace, viewer: CodeViewer?, busy: Boolean, press: (UiElement) -> Unit) = PartPage(place) {
    if (viewer == null || viewer.empty) {
        CodeWaiting(if (viewer == null) "Opening the file on your computer…" else "Choose a file to read it here.", Modifier.padding(bottom = place.endRoom), spinning = viewer == null && busy)
        return@PartPage
    }
    if (viewer.tabs.size > 1) PillRow {
        viewer.tabs.forEach { tab -> ChoicePill(tab.label, tab.chosen, enabled = !busy, hint = "Show ${tab.label}") { if (!tab.chosen) press(tab.element) } }
    }
    if (viewer.switchBody != null || viewer.switchSource != null) PillRow {
        viewer.switchBody?.let { to -> SButton(if (to.label == "File") "Show the whole file" else "Show what changed", { press(to.element) }, compact = true, pill = true, enabled = !busy) }
        viewer.switchSource?.let { to -> SButton("Show as ${to.label.lowercase()}", { press(to.element) }, compact = true, pill = true, enabled = !busy) }
    }
    val change = viewer.change
    val document = viewer.document
    // Another file starts at its beginning.
    key(document?.path ?: change?.path) {
        Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = maxOf(place.endRoom, Space.medium))) {
            when {
                change != null -> OneGround { ChangeView(change, tall = true) }
                document != null -> Document(document)
                else -> SText("${viewer.drawing}. Pictures show on your computer; choose “Show as source” to read the text behind it.", Modifier.padding(Space.small), tone = TextTone.Secondary)
            }
        }
    }
}

@Composable
private fun Document(document: CodeDocument) {
    val p = LocalPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
        if (!document.more && document.path.substringAfterLast('.').lowercase() in setOf("html", "htm")) OpenWebsite(document.text)
        if (document.path.lowercase().endsWith(".md")) Markdown(document.text) else SelectionContainer {
            Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = p.codeBackground) {
                Box(Modifier.horizontalScroll(rememberScrollState())) {
                    androidx.compose.material3.Text(document.text, Modifier.padding(14.dp), color = p.text, style = Mono, softWrap = false)
                }
            }
        }
        if (document.more) SText("This is the start of a long file. The rest is on your computer.", style = Type.caption, tone = TextTone.Muted)
    }
}
