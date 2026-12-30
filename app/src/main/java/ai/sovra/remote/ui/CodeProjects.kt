/*
 * Projects: every project on the computer and what is open now. Which list there is depends on
 * how new Sovra on the computer is; each keeps its own rows and its own way to a new project.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.protocol.AgentBoard
import ai.sovra.remote.protocol.AgentRequest
import ai.sovra.remote.protocol.CodeProjectEntry
import ai.sovra.remote.protocol.CodeProjects
import ai.sovra.remote.protocol.CodeStart
import ai.sovra.remote.protocol.Outcome
import ai.sovra.remote.protocol.UiElement
import ai.sovra.remote.protocol.agentsIn
import ai.sovra.remote.protocol.fillCodeBox
import ai.sovra.remote.protocol.ref
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
internal fun ProjectsPart(
    store: RemoteStore, place: PartPlace, projects: CodeProjects?, currentFolder: String?, starting: CodeStart?, busy: Boolean,
    press: (UiElement) -> Unit, onProjectAgents: ((String) -> Unit)?, onOpen: (String) -> Unit,
) {
    var words by rememberSaveable { mutableStateOf("") }
    var browsing by rememberSaveable { mutableStateOf(false) }
    var removing by remember { mutableStateOf<CodeProjectEntry?>(null) }
    val agents by store.agents.state.collectAsState()
    val board = agents.board
    if (browsing && onProjectAgents != null) return Box(Modifier.fillMaxSize().padding(top = place.topRoom, bottom = place.bottomRoom)) {
        FolderPicker(store, live = !busy, madeLater = false, onClose = { browsing = false }) { chosen ->
            when (val result = store.ask(AgentRequest.OpenProject(chosen.folder.path, chosen.newFolder))) {
                is Outcome.Failed -> result.message
                is Outcome.Ok -> {
                    browsing = false
                    onProjectAgents(chosen.path)
                    null
                }
            }
        }
    }
    removing?.let { entry ->
        RemoveProject(entry.name, onCancel = { removing = null }) {
            removing = null
            entry.remove?.let(press)
        }
    }
    PartPage(place) {
        val search: (UiElement) -> Unit = { box ->
            val text = words
            store.launch { store.perform { fillCodeBox(it, box.ref(), text) } }
        }
        when {
            projects == null -> CodeWaiting("Getting your projects from your computer…", Modifier.padding(bottom = place.bottomRoom))
            projects.projectEntries.isNotEmpty() -> {
                projects.search?.let { box -> SearchBox(words, { words = it }, "Find a project", onSearch = { search(box) }) }
                ProjectList(if (projects.startNew == null) place.bottomRoom else 0.dp) {
                    entryRows(projects, words, busy, press, onRemove = { removing = it }) { press(it.element); place.onBack() }
                }
                projects.startNew?.let { NewProject(place, !busy, main = true) { place.onBack(); press(it) } }
            }
            projects.separateProjects && board != null && onProjectAgents != null -> {
                if (board.projects.size > 5 || words.isNotEmpty()) SearchBox(words, { words = it }, "Find a project")
                ProjectList(0.dp) { boardRows(board, projects, words, currentFolder, starting, busy, onProjectAgents, onOpen) }
                NewProject(place, !busy) { if (starting?.request != null) place.onBack() else browsing = true }
            }
            else -> {
                projects.search?.let { box -> SearchBox(words, { words = it }, "Find a project", onSearch = { search(box) }) }
                val recent = projects.recent
                val archived = projects.archived
                if (recent != null && archived != null) Segmented(
                    listOf("Recent", "Archived"), if (archived.chosen) 1 else 0, { index -> press(if (index == 0) recent.element else archived.element) },
                )
                ProjectList(if (projects.startNew == null) place.bottomRoom else 0.dp) { olderRows(projects, busy, onOpen) }
                projects.startNew?.let { NewProject(place, !busy, hint = "Open another folder") { place.onBack(); press(it) } }
            }
        }
    }
}

/** @param end how much of its end the tabs stand over: nothing while [NewProject] stands under it. */
@Composable
private fun ColumnScope.ProjectList(end: Dp, rows: LazyListScope.() -> Unit) = LazyColumn(
    Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = end + Space.medium), verticalArrangement = Arrangement.spacedBy(Space.compact), content = rows,
)

@Composable
private fun NewProject(place: PartPlace, enabled: Boolean, main: Boolean = false, hint: String? = null, onClick: () -> Unit) = SButton(
    "New project", onClick, Modifier.fillMaxWidth().padding(bottom = place.bottomRoom + Space.small),
    variant = if (main) ButtonVariant.Primary else ButtonVariant.Secondary, enabled = enabled, hint = hint, pill = true,
)

/** The computer's own list of projects, with what is saved in each and which one needs the person. */
private fun LazyListScope.entryRows(
    projects: CodeProjects, words: String, busy: Boolean, press: (UiElement) -> Unit, onRemove: (CodeProjectEntry) -> Unit, onOpen: (CodeProjectEntry) -> Unit,
) {
    val found = projects.projectEntries.filter { words.isBlank() || it.name.contains(words, true) || it.summary?.contains(words, true) == true }
    if (found.isEmpty()) item { NoProject("No matching projects") }
    items(found, key = { it.element.target }) { entry ->
        val saved = if (entry.savedCount > 0) "${entry.savedCount} saved" else null
        ProjectRow(
            entry.name, listOfNotNull(entry.summary, saved).distinct().joinToString(" · ").ifEmpty { null }, SovraIcons.Folder,
            chosen = entry.showing, enabled = !busy, hint = "Open ${entry.name}", needsYou = entry.needsYou,
            onRemove = entry.remove?.let { { onRemove(entry) } },
        ) { onOpen(entry) }
    }
    projects.showAllProjects?.let { all ->
        item(key = "show-all") {
            SButton(projects.moreProjectsCount?.let { "Show all projects ($it more)" } ?: "Show all projects", { press(all) }, variant = ButtonVariant.Ghost, enabled = !busy)
        }
    }
    projects.showFewerProjects?.let { fewer ->
        item(key = "show-fewer") { SButton("Show fewer projects", { press(fewer) }, variant = ButtonVariant.Ghost, enabled = !busy) }
    }
}

/** The projects of the sessions board: each opens its sessions. A request that waits can also go on in an earlier session. */
private fun LazyListScope.boardRows(
    board: AgentBoard, projects: CodeProjects, words: String, currentFolder: String?, starting: CodeStart?, busy: Boolean,
    onProject: (String) -> Unit, onOpen: (String) -> Unit,
) {
    val folders = board.projects.filter { it.name.contains(words, true) || it.folder.contains(words, true) }
    if (folders.isEmpty()) item { NoProject(if (words.isNotEmpty()) "No matching projects" else "No projects yet") }
    items(folders, key = { it.folder }) { project ->
        ProjectRow(
            project.name, "${project.folder} · ${sessionCount(board.agentsIn(project.folder).size)}", SovraIcons.Folder,
            chosen = project.folder == currentFolder, enabled = true, hint = "Open ${project.name}",
        ) { onProject(project.folder) }
    }
    val sessions = if (starting?.request != null) projects.rows.filter { it.title.contains(words, true) } else emptyList()
    if (sessions.isEmpty()) return
    item(key = "sessions") { GroupTitle("Continue a session") }
    items(sessions, key = { it.element.target }) { row ->
        ProjectRow(row.title, null, SovraIcons.Sessions, chosen = false, enabled = !busy, hint = "Continue ${row.title}") { onOpen(row.title) }
    }
}

/** An older computer: one list, recent or archived. */
private fun LazyListScope.olderRows(projects: CodeProjects, busy: Boolean, onOpen: (String) -> Unit) {
    if (projects.rows.isEmpty()) item {
        NoProject(if (projects.archived?.chosen == true) "No archived projects." else "No projects yet. Start one in a folder from the Start page.")
    }
    items(projects.rows, key = { it.element.target }) { row ->
        ProjectRow(
            row.title,
            when {
                row.archived -> "Archived. Tap to bring it back"
                row.working -> "The helper is working here"
                row.open -> "Open now"
                else -> null
            },
            SovraIcons.Folder, chosen = row.open, enabled = !busy, hint = if (row.archived) "Restore ${row.title}" else "Open ${row.title}",
        ) { onOpen(row.title) }
    }
}

@Composable
private fun NoProject(text: String) = SText(text, Modifier.padding(Space.small), tone = TextTone.Secondary)

@Composable
private fun ProjectRow(
    name: String, about: String?, icon: ImageVector, chosen: Boolean, enabled: Boolean, hint: String,
    needsYou: Boolean = false, onRemove: (() -> Unit)? = null, onClick: () -> Unit,
) = PageRow(
    onClick, hint, chosen = chosen, enabled = enabled,
    lead = { SIcon(icon, null, tint = LocalPalette.current.link, size = 20.dp) },
    end = { onRemove?.let { IconAction(SovraIcons.Close, "Remove $name from the projects list", it, enabled = enabled, tint = LocalPalette.current.secondaryText) } },
) {
    SText(name, style = Type.body.copy(fontWeight = FontWeight.Medium), maxLines = 2)
    if (needsYou) SText("Needs you", style = Type.caption.copy(fontWeight = FontWeight.SemiBold), tone = TextTone.Warning)
    about?.let { SText(it, style = Type.caption, tone = TextTone.Secondary, maxLines = 2) }
}

@Composable
private fun RemoveProject(name: String, onCancel: () -> Unit, onRemove: () -> Unit) = AlertDialog(
    onDismissRequest = onCancel,
    containerColor = LocalPalette.current.surface,
    title = { SText("Remove $name from the list?", style = Type.sectionTitle) },
    text = { SText("It leaves the list of projects on your computer. Its files stay where they are.") },
    dismissButton = { SButton("Cancel", onCancel, variant = ButtonVariant.Ghost) },
    confirmButton = { SButton("Remove", onRemove, variant = ButtonVariant.Danger, pill = true) },
)
