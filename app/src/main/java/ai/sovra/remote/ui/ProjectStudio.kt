package ai.sovra.remote.ui

import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.data.Tone
import ai.sovra.remote.protocol.*
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal data class StudioRoute(
    val projects: Boolean, val id: String? = null, val name: String? = null, val artifacts: Boolean = false,
)

@Composable
internal fun ProjectStudio(
    store: RemoteStore, route: StudioRoute, disabled: Boolean, back: () -> Unit,
    chat: () -> Unit, computer: () -> Unit,
) {
    var project by remember(route) { mutableStateOf(route.id) }
    var name by remember(route) { mutableStateOf(route.name) }
    var artifacts by remember(route) { mutableStateOf(route.artifacts) }
    var opening by remember { mutableStateOf(false) }
    val listing = route.projects && project == null
    val history = route.projects && !listing && !artifacts
    val title = if (!route.projects) "Artifacts" else name ?: "Projects"
    val previous = {
        if (route.projects && project != null) {
            project = null
            name = null
            artifacts = false
        } else back()
    }
    BackHandler { previous() }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconAction(SovraIcons.Back, if (route.projects && !listing) "Back to projects" else "Back to More", previous)
            SText(title, Modifier.weight(1f).semantics { heading() }, style = Type.sectionTitle, maxLines = 2)
            IconAction(SovraIcons.Computer, "Open computer controls for ${if (route.projects) "Projects" else "Artifacts"}",
                computer, enabled = !disabled)
        }
        if (route.projects && !listing) {
            Segmented(listOf("Chats", "Artifacts"), if (artifacts) 1 else 0, { artifacts = it == 1 })
        }
        val current = project
        if (history && current != null) {
            ProjectHistory(store, current, disabled || opening) { id ->
                if (!opening) {
                    opening = true
                    store.launch {
                        try {
                            if (store.openProjectChat(current, id)) chat()
                        } finally {
                            opening = false
                        }
                    }
                }
            }
        } else key(current, listing) {
            LibraryBrowser(store, current, listing, disabled, computer) { selected ->
                project = selected.id
                name = selected.name
            }
        }
    }
}

@Composable
private fun ProjectHistory(store: RemoteStore, project: String, disabled: Boolean, open: (String?) -> Unit) {
    var records by remember(project) { mutableStateOf<Outcome<ChatList>?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var query by remember(project) { mutableStateOf("") }
    LaunchedEffect(project, refresh) {
        records = null
        records = store.projectChats(project)
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        SearchBox(query, { query = it }, "Search project chats", Modifier.weight(1f))
        IconAction(SovraIcons.Refresh, "Refresh project chats", { refresh++ }, enabled = !disabled)
    }
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        when (val result = records) {
            null -> item { SText("Loading chats…") }
            is Outcome.Failed -> item { Retry(result.message, disabled) { refresh++ } }
            is Outcome.Ok -> {
                item { SButton("New project chat", { open(null) }, Modifier.fillMaxWidth(), ButtonVariant.Primary, enabled = !disabled) }
                val chats = matchChats(result.value.chats, query)
                if (chats.isEmpty()) item {
                    SText(if (query.isBlank()) "Start a conversation about this project." else "No matching chats.", tone = TextTone.Secondary)
                }
                items(chats, key = { it.id }) { row ->
                    ListRow(row.title.ifBlank { "New chat" }, row.preview, enabled = !disabled,
                        selected = row.id == result.value.open, badge = if (row.pinned) "Pinned" else null) { open(row.id) }
                }
                if (result.value.total > result.value.chats.size) item {
                    SText("Search covers the latest ${result.value.chats.size} project chats. Older chats are on your computer.", tone = TextTone.Secondary)
                }
            }
        }
    }
}

@Composable
private fun Retry(message: String, disabled: Boolean, retry: () -> Unit) {
    NoticeBanner(Tone.Warning, message)
    SButton("Try again", retry, enabled = !disabled)
}

private enum class Picker { Project, Kind }
private data class SelectedWork(val item: LibraryItem, val page: LibraryQuery)

@Composable
private fun LibraryBrowser(
    store: RemoteStore, project: String?, listing: Boolean, disabled: Boolean,
    computer: () -> Unit, choose: (LibraryProject) -> Unit,
) {
    var search by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf<LibraryKind?>(null) }
    var selectedProject by remember { mutableStateOf<LibraryProject?>(null) }
    var picker by remember { mutableStateOf<Picker?>(null) }
    var detail by remember { mutableStateOf<SelectedWork?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var confirmation by remember { mutableStateOf<String?>(null) }
    val request = LibraryQuery(project ?: selectedProject?.id, if (listing) LibraryKind.Saved else filter, if (listing) "" else search.trim())
    var offset by remember(request, refresh) { mutableLongStateOf(0L) }
    var locations by remember(request, refresh) { mutableStateOf(emptyList<SelectedWork>()) }
    var page by remember(request, refresh) { mutableStateOf<LibraryPage?>(null) }
    var problem by remember(request, refresh, offset) { mutableStateOf<String?>(null) }
    var loading by remember(request, refresh, offset) { mutableStateOf(true) }
    val list = rememberLazyListState()
    LaunchedEffect(request, refresh, offset) {
        if (offset == 0L) list.scrollToItem(0)
        if (request.search.isNotBlank() && offset == 0L) delay(300)
        val next = request.copy(offset = offset)
        when (val reply = store.library(next)) {
            is Outcome.Ok -> {
                page = reply.value
                selectedProject = selectedProject?.let { current ->
                    reply.value.projects.firstOrNull { it.id == current.id } ?: current
                }
                locations = (locations + reply.value.items.map { SelectedWork(it, next) }).distinctBy { it.item.key }
            }
            is Outcome.Failed -> problem = reply.message
        }
        loading = false
    }

    val projects = page?.projects.orEmpty()
    val names = remember(projects) { projects.associate { it.id to it.name } }
    val selected = detail
    if (selected != null) {
        WorkReader(store, selected, projects, disabled, close = { detail = null }) { message ->
            detail = null
            confirmation = message
            refresh++
        }
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        SearchBox(search, { if (it.codePointCount(0, it.length) <= 128 && it.none(Char::isISOControl)) search = it },
            if (listing) "Search projects" else "Search artifacts", Modifier.weight(1f))
        IconAction(SovraIcons.Refresh, "Refresh library", { confirmation = null; refresh++ }, enabled = !disabled)
    }
    if (picker == Picker.Kind) {
        LibraryPicker("Type of work", dismiss = { picker = null }) {
            item { ListRow("All types", selected = filter == null) { filter = null; picker = null } }
            items(LibraryKind.entries) { kind ->
                ListRow(kind.label, selected = kind == filter) { filter = kind; picker = null }
            }
        }
    } else if (picker == Picker.Project) {
        LibraryPicker("Filter by project", dismiss = { picker = null }) {
            item { ListRow("All projects", selected = selectedProject == null) { selectedProject = null; picker = null } }
            items(projects) { row ->
                ListRow(row.name, selected = row.id == selectedProject?.id) { selectedProject = row; picker = null }
            }
        }
    }
    LazyColumn(Modifier.fillMaxSize(), state = list, verticalArrangement = Arrangement.spacedBy(Space.small)) {
        if (!listing) item {
            Row(horizontalArrangement = Arrangement.spacedBy(Space.small)) {
                if (project == null) SButton(selectedProject?.name ?: "All projects", { picker = Picker.Project }, Modifier.weight(1f), compact = true)
                SButton(filter?.label ?: "All types", { picker = Picker.Kind }, Modifier.weight(1f), compact = true)
            }
        }
        confirmation?.let { item { NoticeBanner(Tone.Info, it) { confirmation = null } } }
        page?.notice?.let { item { NoticeBanner(Tone.Warning, it) } }
        if (listing) {
            val choices = projects.filter { it.name.contains(search.trim(), true) }
            items(choices, key = { it.id }) { row ->
                ListRow(row.name, "Chats and artifacts", icon = SovraIcons.Folder) { choose(row) }
            }
            if (page != null && choices.isEmpty()) item {
                SText(if (projects.isEmpty()) "Create a project on your computer, then refresh here." else "No matching projects.")
            }
        } else {
            items(locations, key = { it.item.key }) { work ->
                val row = work.item
                val hint = if (row.kind == LibraryKind.Recording) "Recording · Play on computer" else row.detail
                val subtitle = (listOf(hint) + row.projects.mapNotNull { names[it] }).joinToString(" · ")
                ListRow(row.title.ifBlank { row.kind.label }, subtitle, icon = when (row.kind) {
                    LibraryKind.Recording -> SovraIcons.Lock
                    LibraryKind.Meeting -> SovraIcons.Calendar
                    LibraryKind.Folder -> SovraIcons.Folder
                    else -> SovraIcons.Document
                }) { detail = work }
            }
            if (locations.isEmpty() && !loading && problem == null) item {
                SText(if (filter != null || search.isNotBlank()) "Nothing matches these filters." else "No artifacts yet. Save a reply or add files on your computer.")
            }
            if (!loading && problem == null) page?.next?.let { next -> item {
                SButton("Show more", { offset = next }, Modifier.fillMaxWidth(), enabled = !disabled)
            } }
        }
        if (loading) item { SText("Loading…", tone = TextTone.Secondary) }
        problem?.let { message -> item {
            Retry(message, disabled) { refresh++ }
            SButton("Use computer controls", computer, enabled = !disabled)
        } }
    }
}

@Composable
private fun LibraryPicker(title: String, dismiss: () -> Unit, entries: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    AlertDialog(
        onDismissRequest = dismiss, containerColor = LocalPalette.current.surface,
        title = { SText(title, style = Type.sectionTitle) },
        text = { LazyColumn(verticalArrangement = Arrangement.spacedBy(Space.small), content = entries) },
        confirmButton = { SButton("Cancel", dismiss) },
    )
}

@Composable
private fun WorkReader(
    store: RemoteStore, selected: SelectedWork, projects: List<LibraryProject>, disabled: Boolean,
    close: () -> Unit, changed: (String) -> Unit,
) {
    val work = selected.item
    var offsets by remember { mutableStateOf(listOf(0L)) }
    val offset = offsets.last()
    var retry by remember { mutableIntStateOf(0) }
    var content by remember(offset, retry) { mutableStateOf<Outcome<LibraryText>?>(null) }
    var managing by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<LibraryProject?>(null) }
    var changing by remember { mutableStateOf(false) }
    var linkError by remember { mutableStateOf<String?>(null) }
    val recording = work.kind == LibraryKind.Recording
    LaunchedEffect(offset, retry) {
        if (!recording) content = store.libraryItem(work, offset, selected.page.project)
    }
    BackHandler { if (!changing) close() }
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconAction(SovraIcons.Back, "Back to artifacts", close, enabled = !changing)
        SText(work.title, Modifier.weight(1f).semantics { heading() }, style = Type.sectionTitle, maxLines = 2)
    }
    key(offset) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.small)) {
            SText((listOf(work.detail) + projects.filter { it.id in work.projects }.map { it.name }).joinToString(" · "),
                tone = TextTone.Secondary)
            if (recording) {
                SText("Play on computer", style = Type.sectionTitle)
                SText("Open Artifacts → Recordings on your computer. Audio and video stay there.")
                return@Column
            }
            if (work.kind == LibraryKind.Saved && projects.isNotEmpty()) {
                SButton(if (changing) "Updating…" else if (work.projects.isEmpty()) "Add to project" else "Manage projects",
                    { managing = true }, enabled = !disabled && !changing)
            }
            linkError?.let { message ->
                NoticeBanner(Tone.Warning, message) { linkError = null }
                SButton("Refresh library", { changed("Refreshed library.") }, enabled = !disabled && !changing)
            }
            when (val result = content) {
                null -> SText("Opening…", tone = TextTone.Secondary)
                is Outcome.Failed -> Retry(result.message, disabled) { retry++ }
                is Outcome.Ok -> {
                    if (offsets.size > 1) SButton("Previous part", { offsets = offsets.dropLast(1) })
                    SelectionContainer { SText(result.value.text.ifEmpty { "No text to show." }) }
                    result.value.next?.let { next -> SButton("Next part", { offsets = offsets + next }, enabled = !disabled) }
                }
            }
        }
    }
    if (managing) {
        var search by remember { mutableStateOf("") }
        LibraryPicker("Manage projects", dismiss = { managing = false }) {
            item { SearchBox(search, { search = it }, "Find a project") }
            items(projects.filter { it.name.contains(search.trim(), true) }) { project ->
                val origin = project.id == work.origin
                val linked = project.id in work.projects
                ListRow(project.name, when {
                    origin -> "Saved here · Always included"
                    linked -> "Remove link"
                    else -> "Add to project"
                }, enabled = !origin, selected = linked, chevron = !origin) {
                    managing = false
                    confirm = project
                }
            }
        }
    }
    confirm?.let { project ->
        val add = project.id !in work.projects
        AlertDialog(
            onDismissRequest = { confirm = null }, containerColor = LocalPalette.current.surface,
            title = { SText(if (add) "Add to ${project.name}?" else "Remove from ${project.name}?", style = Type.sectionTitle) },
            text = {
                SText(if (add) "Chats in this project will be able to use “${work.title}”."
                    else "This removes the link to “${work.title}”. Your saved work stays in Artifacts.")
            },
            dismissButton = { SButton("Cancel", { confirm = null }) },
            confirmButton = {
                SButton(if (add) "Add to project" else "Remove link", {
                    confirm = null
                    linkError = null
                    changing = true
                    store.launch {
                        val result = store.linkWork(selected.page, work, project, add)
                        changing = false
                        when (result) {
                            is Outcome.Ok -> changed(if (add) "Added to ${project.name}." else "Removed from ${project.name}.")
                            is Outcome.Failed -> linkError = result.message
                        }
                    }
                }, variant = ButtonVariant.Primary, enabled = !disabled && !changing)
            },
        )
    }
}
