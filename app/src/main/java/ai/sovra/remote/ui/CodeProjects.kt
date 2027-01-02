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
import ai.sovra.remote.protocol.CodeWaits
import ai.sovra.remote.protocol.Outcome
import ai.sovra.remote.protocol.UiElement
import ai.sovra.remote.protocol.agentsIn
import ai.sovra.remote.protocol.codeProjectLines
import ai.sovra.remote.protocol.fillCodeBox
import ai.sovra.remote.protocol.projectLabel
import ai.sovra.remote.protocol.projectAt
import ai.sovra.remote.protocol.ref
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProjectsPart(
    store: RemoteStore, place: PartPlace, projects: CodeProjects?,
    /** The folder of the project that is open. */
    open: String?,
    /** Something waits on the computer for its project, so that is chosen there. */
    waits: CodeWaits?, busy: Boolean, press: (UiElement) -> Unit,
    /** Brings the list to the front on the computer. */
    onShow: () -> Unit,
    /** Shows the sessions of a project here. Nothing is pressed on the computer for it. */
    onSessions: ((String?) -> Unit)?,
    /** This project is open on the computer now. */
    onOpened: (CodeOpenProject) -> Unit,
    /** The computer's own page for a new project. */
    onStart: () -> Unit,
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
            SButton(SHOW_PROJECTS, onShow, pill = true, enabled = !busy)
        }
        val archived = projects.archived?.chosen == true
        val all = codeProjectLines(projects, board, words)
        // Where the computer keeps projects and sessions apart, a session of no known folder is only offered to go on with a request that waits.
        val apart = projects.separateProjects && board != null && !archived
        val (sessions, folders) = all.partition { apart && it.session != null && it.listed == null }

        val box = projects.search
        val searches = box != null || all.size > 5 || words.isNotEmpty()
        val filters = listOfNotNull(projects.recent, projects.archived)
        val find = @Composable {
            if (searches) SearchBox(words, { words = it }, FIND_PROJECT, onSearch = box?.let {
                {
                    val text = words
                    if (store.isFree(busy)) store.launch { store.perform { client -> fillCodeBox(client, it.ref(), text) } }
                }
            })
            if (filters.size == 2) Segmented(filters.map { it.label }, if (archived) 1 else 0, { index -> press(filters[index].element) })
        }
        val note = @Composable { text: String -> SText(text, Modifier.padding(horizontal = Space.small, vertical = Space.compact), style = Type.caption, tone = TextTone.Secondary) }
        // A new project comes from this app's own list of folders where the computer opens one for it.
        // What waits for a project needs the computer's own page.
        val start: (() -> Unit)? = when {
            waits != null -> onStart
            board != null -> ({ browsing = true })
            else -> onStart.takeIf { projects.startNew != null }
        }
        val row = @Composable { line: CodeProjectLine ->
            // While a request waits, the project is chosen on the computer: its words go to the message box there.
            val folder = line.listed?.folder?.takeUnless { board == null || waits != null && line.element != null }
            ProjectLine(line, board, open, folder != null, busy, onRemove = { removing = it }) {
                if (folder != null) onSessions?.invoke(folder) else line.element?.let { onChoose(line.name, it) }
            }
        }
        val begin = @Composable {
            start?.let {
                SButton(
                    "New project", it, Modifier.fillMaxWidth(), enabled = !busy,
                    hint = if (waits != null) "Choose a folder for your request" else "Choose or make a folder on your computer", pill = true,
                )
            }
        }
        val list = rememberLazyListState()
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            // Where it is low, or the words are large, the projects come first and everything scrolls with them.
            // Not told anew for the keyboard: the box that is typed in would go to another place and lose it.
            val height = maxHeight - place.endRoom
            val told = remember { mutableStateOf(height) }
            if (!WindowInsets.isImeVisible) SideEffect { told.value = height }
            val low = (if (WindowInsets.isImeVisible) told.value else height) < LIST_ALONE * LocalDensity.current.fontScale
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!low) find()
                LazyColumn(
                    Modifier.weight(1f).fillMaxWidth().softEnds(list, LocalPalette.current.canvas), list,
                    PaddingValues(bottom = maxOf(if (start == null || low) place.endRoom else 0.dp, Space.medium)),
                    verticalArrangement = Arrangement.spacedBy(Space.compact),
                ) {
                    if (low && (searches || filters.size == 2)) item(key = "find") { Column(verticalArrangement = Arrangement.spacedBy(Space.small)) { find() } }
                    // Choosing a project there does not send the request. Older lists hold sessions, and there it does.
                    // What was found comes first where there is no room for both.
                    if (waits == CodeWaits.Request && !(low && words.isNotEmpty())) item(key = "waits") { note(if (projects.projectEntries.isEmpty()) "Your request goes to the project that you choose." else if (low) REQUEST_STAYS else REQUEST_WAITS_ON) }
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
                    if (waits != null && sessions.isNotEmpty()) {
                        item(key = "sessions") { GroupTitle("Continue a session") }
                        items(sessions, key = { it.key }) { row(it) }
                    }
                    if (low && waits == CodeWaits.Request && projects.projectEntries.isNotEmpty()) item(key = "waits-where") { note("Your request $IS_WHERE") }
                    if (low && start != null) item(key = "start") { begin() }
                }
                if (!low && start != null) Box(Modifier.padding(bottom = maxOf(place.endRoom, Space.small))) { begin() }
            }
        }
    }
}

/** With less height than this for the list, its search box and **New project** at the usual text size, only the list keeps its place. */
private val LIST_ALONE = 320.dp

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
                session.working -> PROJECT_WORKS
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

internal const val FIND_PROJECT = "Find a project"
internal const val SHOW_PROJECTS = "Show the projects"
internal const val PROJECT_WORKS = "Working"
internal fun removeProject(name: String) = "Remove $name from the list?"
internal const val REMOVED_PROJECT = "It leaves your projects list on the computer. Its files stay there."

/** What becomes of a request while a project is chosen that is there already. */
internal const val REQUEST_STAYS = "Choosing a project doesn’t send your request."
private const val IS_WHERE = "waits in the message box on your computer, in the session you open next."
internal const val REQUEST_WAITS_ON = "$REQUEST_STAYS It $IS_WHERE"

@Composable
private fun NoProject(text: String) = SText(text, Modifier.padding(Space.small), tone = TextTone.Secondary)

@Composable
private fun RemoveProject(name: String, onCancel: () -> Unit, onRemove: () -> Unit) = AlertDialog(
    onDismissRequest = onCancel,
    containerColor = LocalPalette.current.surface,
    title = { SText(removeProject(name), style = Type.sectionTitle) },
    text = { SText(REMOVED_PROJECT) },
    dismissButton = { SButton("Cancel", onCancel, variant = ButtonVariant.Ghost) },
    confirmButton = { SButton("Remove", onRemove, variant = ButtonVariant.Danger, pill = true) },
)
