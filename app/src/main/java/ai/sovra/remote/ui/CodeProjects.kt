/*
 * Projects: every project on the computer and what is open now. Which list there is depends on
 * how new Sovra on the computer is; each keeps its own rows and its own way to a new project.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.protocol.AgentBoard
import ai.sovra.remote.protocol.AgentRequest
import ai.sovra.remote.protocol.CodeOpenProject
import ai.sovra.remote.protocol.CodeProjectEntry
import ai.sovra.remote.protocol.CodeProjectLine
import ai.sovra.remote.protocol.CodeProjects
import ai.sovra.remote.protocol.Outcome
import ai.sovra.remote.protocol.UiElement
import ai.sovra.remote.protocol.agentsIn
import ai.sovra.remote.protocol.codeProjectLines
import ai.sovra.remote.protocol.fillCodeBox
import ai.sovra.remote.protocol.projectLabel
import ai.sovra.remote.protocol.projectAt
import ai.sovra.remote.protocol.ref
import ai.sovra.remote.protocol.startIsBehind
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
internal fun ProjectsPart(
    store: RemoteStore, place: PartPlace, projects: CodeProjects?,
    /** The folder of the project that is open. */
    open: String?,
    /** A request waits on the computer for its project, so that is chosen there. */
    requestWaits: Boolean, busy: Boolean, press: (UiElement) -> Unit,
    /** Brings the list to the front on the computer. */
    onShow: () -> Unit,
    /** Shows the sessions of a project here. Nothing is pressed on the computer for it. */
    onSessions: ((String?) -> Unit)?,
    /** This project is open on the computer now. */
    onOpened: (CodeOpenProject) -> Unit,
    /** The computer's own way to a new project. */
    onStart: (UiElement) -> Unit,
    /** Chooses the project with this name on the computer. */
    onChoose: (String, UiElement) -> Unit,
) {
    var words by rememberSaveable { mutableStateOf("") }
    var browsing by rememberSaveable { mutableStateOf(false) }
    var removing by remember { mutableStateOf<CodeProjectEntry?>(null) }
    val agents by store.agents.state.collectAsState()
    val board = agents.board.takeIf { onSessions != null }
    if (browsing && onSessions != null) return Box(Modifier.fillMaxSize().padding(top = place.topRoom, bottom = place.endRoom)) {
        FolderPicker(store, live = !busy, madeLater = false, onClose = { browsing = false }) { chosen ->
            when (val result = store.ask(AgentRequest.OpenProject(chosen.folder.path, chosen.newFolder))) {
                is Outcome.Failed -> result.message
                is Outcome.Ok -> {
                    browsing = false
                    onOpened(projectAt(chosen.path))
                    onSessions(chosen.path)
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
        if (projects == null) return@PartPage CodeWaiting("Getting your projects from your computer…", Modifier.padding(bottom = place.endRoom), spinning = busy) {
            SButton("Open the projects", onShow, pill = true, enabled = !busy)
        }
        val archived = projects.archived?.chosen == true
        val all = codeProjectLines(projects, board, words)
        // Where the computer keeps projects and sessions apart, a session of no known folder is only offered to go on with a request that waits.
        val apart = projects.separateProjects && board != null && !archived
        val (sessions, folders) = all.partition { apart && it.session != null && it.listed == null }

        val box = projects.search
        if (box != null) SearchBox(words, { words = it }, "Find a project", onSearch = {
            val text = words
            store.launch { store.perform { fillCodeBox(it, box.ref(), text) } }
        }) else if (all.size > 5 || words.isNotEmpty()) SearchBox(words, { words = it }, "Find a project")
        val filters = listOfNotNull(projects.recent, projects.archived)
        if (filters.size == 2) Segmented(filters.map { it.label }, if (archived) 1 else 0, { index -> press(filters[index].element) })
        // Choosing a project there does not send the request. Older lists hold sessions, and there it does.
        if (requestWaits) SText(
            if (projects.projectEntries.isEmpty()) "Your request goes to the project that you choose." else REQUEST_WAITS_ON,
            Modifier.padding(horizontal = Space.small), style = Type.caption, tone = TextTone.Secondary,
        )
        // A new project comes from this app's own list of folders where the computer opens one for it.
        // A request that waits is on the Start page: its way there is back, as the button on the
        // computer would leave that page and drop the request into the session before.
        val start: (() -> Unit)? = when {
            requestWaits || (board == null && startIsBehind(projects)) -> place.onBack
            board != null -> ({ browsing = true })
            else -> projects.startNew?.let { { onStart(it) } }
        }
        val row = @Composable { line: CodeProjectLine ->
            // While a request waits, the project is chosen on the computer: its words go to the message box there.
            val folder = line.listed?.folder?.takeUnless { board == null || requestWaits && line.element != null }
            ProjectLine(line, board, open, folder != null, busy, onRemove = { removing = it }) {
                if (folder != null) onSessions?.invoke(folder) else line.element?.let { onChoose(line.name, it) }
            }
        }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(), contentPadding = PaddingValues(bottom = maxOf(if (start == null) place.endRoom else 0.dp, Space.medium)),
            verticalArrangement = Arrangement.spacedBy(Space.compact),
        ) {
            if (folders.isEmpty()) item {
                NoProject(
                    when {
                        archived -> "No archived projects."
                        words.isNotEmpty() -> "No matching projects."
                        start != null -> "No projects yet. Tap New project to choose a folder."
                        else -> "No projects yet."
                    },
                )
            }
            items(folders, key = { it.key }) { row(it) }
            projects.showAllProjects?.let { all ->
                item(key = "show-all") {
                    SButton(projects.moreProjectsCount?.let { "Show all projects ($it more)" } ?: "Show all projects", { press(all) }, variant = ButtonVariant.Ghost, enabled = !busy)
                }
            }
            projects.showFewerProjects?.let { fewer ->
                item(key = "show-fewer") { SButton("Show fewer projects", { press(fewer) }, variant = ButtonVariant.Ghost, enabled = !busy) }
            }
            if (requestWaits && sessions.isNotEmpty()) {
                item(key = "sessions") { GroupTitle("Continue a session") }
                items(sessions, key = { it.key }) { row(it) }
            }
        }
        start?.let {
            SButton(
                "New project", it, Modifier.fillMaxWidth().padding(bottom = maxOf(place.endRoom, Space.small)), enabled = !busy,
                hint = if (requestWaits) "Choose a folder for your request" else "Choose or make a folder on your computer", pill = true,
            )
        }
    }
}

/** What there is to say about a project: where it is, what is saved in it, and first of all what waits there. */
@Composable
private fun ProjectLine(
    line: CodeProjectLine, board: AgentBoard?, open: String?,
    /** Its sessions open here. */
    sessions: Boolean, busy: Boolean, onRemove: (CodeProjectEntry) -> Unit, onClick: () -> Unit,
) {
    val entry = line.entry
    val session = line.session
    val listed = line.listed
    val name = if (entry != null || session != null || listed == null) line.name else board?.projectLabel(listed) ?: listed.name
    val chosen = entry?.showing ?: session?.open ?: (listed != null && listed.folder == open)
    val says = entry?.summary.orEmpty().split(", ", " · ").filter(String::isNotBlank)
    val waits = says.firstOrNull { it.endsWith(" needs you") || it.endsWith(" need you") }
    val about = when {
        entry != null -> listOfNotNull("Open now".takeIf { entry.showing }) + (says - listOfNotNull(waits).toSet())
        session != null -> listOfNotNull(
            when {
                session.archived -> "Archived. Tap to bring it back"
                session.working -> "The helper is working here"
                session.open -> "Open now"
                else -> null
            },
        )
        else -> listOfNotNull(listed?.folder?.takeUnless { it == name }, listed?.let { sessionCount(board?.agentsIn(it.folder)?.size ?: 0) })
    }.joinToString(" · ").ifEmpty { null }
    val hint = when {
        sessions -> "See the sessions in $name"
        session?.archived == true -> "Restore $name"
        else -> "Open $name"
    }
    PageRow(
        onClick, hint, chosen = chosen, enabled = sessions || !busy,
        lead = { SIcon(SovraIcons.Folder, null, tint = LocalPalette.current.link, size = 20.dp) },
        end = {
            if (entry?.remove != null) IconAction(SovraIcons.Close, "Remove $name from the projects list", { onRemove(entry) }, enabled = !busy, tint = LocalPalette.current.secondaryText)
            else if (sessions) SIcon(SovraIcons.Chevron, null, Modifier.padding(end = 12.dp), tint = LocalPalette.current.mutedText, size = Space.medium)
        },
    ) {
        SText(name, style = Type.body.copy(fontWeight = FontWeight.Medium), maxLines = 2)
        if (waits != null) SText(if (waits.startsWith("1 ")) "Needs you" else waits, style = Type.caption.copy(fontWeight = FontWeight.SemiBold), tone = TextTone.Warning)
        about?.let { SText(it, style = Type.caption, tone = TextTone.Secondary, maxLines = 2) }
    }
}

/** What becomes of a request while a project is chosen that is there already. */
internal const val REQUEST_WAITS_ON = "Choosing a project doesn’t send your request. It waits in the message box on your computer, in the session you open next."

@Composable
private fun NoProject(text: String) = SText(text, Modifier.padding(Space.small), tone = TextTone.Secondary)

@Composable
private fun RemoveProject(name: String, onCancel: () -> Unit, onRemove: () -> Unit) = AlertDialog(
    onDismissRequest = onCancel,
    containerColor = LocalPalette.current.surface,
    title = { SText("Remove $name from the list?", style = Type.sectionTitle) },
    text = { SText("It leaves the list of projects on your computer. Its files stay where they are.") },
    dismissButton = { SButton("Cancel", onCancel, variant = ButtonVariant.Ghost) },
    confirmButton = { SButton("Remove", onRemove, variant = ButtonVariant.Danger, pill = true) },
)
