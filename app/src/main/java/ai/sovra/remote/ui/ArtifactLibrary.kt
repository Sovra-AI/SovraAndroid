package ai.sovra.remote.ui

import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.data.Tone
import ai.sovra.remote.protocol.*
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

private enum class Picker { Project, Kind }

@Composable
internal fun LibraryBrowser(
    store: RemoteStore,
    project: String?,
    search: String,
    onSearchChange: (String) -> Unit,
    filter: LibraryKind?,
    onFilterChange: (LibraryKind?) -> Unit,
    scope: LibraryProject?,
    onScopeChange: (LibraryProject?) -> Unit,
    selectedKey: Any?,
    refresh: Int,
    onRefresh: () -> Unit,
    confirmation: String?,
    onDismissConfirmation: () -> Unit,
    disabled: Boolean,
    computer: () -> Unit,
    onProjectsLoaded: (List<LibraryProject>) -> Unit,
    onSelect: (SelectedWork) -> Unit,
) {
    var picker by remember { mutableStateOf<Picker?>(null) }
    val request = LibraryQuery(project ?: scope?.id, filter, search.trim())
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
                onProjectsLoaded(reply.value.projects)
                if (scope != null) {
                    val updated = reply.value.projects.firstOrNull { it.id == scope.id } ?: scope
                    if (updated != scope) onScopeChange(updated)
                }
                locations = (locations + reply.value.items.map { SelectedWork(it, next) }).distinctBy { it.item.key }
            }
            is Outcome.Failed -> problem = reply.message
        }
        loading = false
    }

    val projects = page?.projects.orEmpty()
    val names = remember(projects) { projects.associate { it.id to it.name } }

    Row(verticalAlignment = Alignment.CenterVertically) {
        SearchBox(
            search,
            { if (it.codePointCount(0, it.length) <= 128 && it.none(Char::isISOControl)) onSearchChange(it) },
            "Search artifacts",
            Modifier.weight(1f),
        )
        IconAction(SovraIcons.Refresh, "Refresh library", onRefresh, enabled = !disabled)
    }
    if (picker == Picker.Kind) {
        LibraryPicker("Type of work", dismiss = { picker = null }) {
            item { ListRow("All types", selected = filter == null) { onFilterChange(null); picker = null } }
            items(LibraryKind.entries) { kind ->
                ListRow(kind.label, selected = kind == filter) { onFilterChange(kind); picker = null }
            }
        }
    } else if (picker == Picker.Project) {
        LibraryPicker("Filter by project", dismiss = { picker = null }) {
            item { ListRow("All projects", selected = scope == null) { onScopeChange(null); picker = null } }
            items(projects) { row ->
                ListRow(row.name, selected = row.id == scope?.id) { onScopeChange(row); picker = null }
            }
        }
    }
    LazyColumn(Modifier.fillMaxSize(), state = list, verticalArrangement = Arrangement.spacedBy(0.dp)) {
        item {
            Row(Modifier.padding(bottom = Space.small), horizontalArrangement = Arrangement.spacedBy(Space.small)) {
                if (project == null) SButton(scope?.name ?: "All projects", { picker = Picker.Project }, Modifier.weight(1f), compact = true, pill = true)
                SButton(filter?.label ?: "All types", { picker = Picker.Kind }, Modifier.weight(1f), compact = true, pill = true)
            }
        }
        confirmation?.let { item { Box(Modifier.padding(bottom = Space.small)) { NoticeBanner(Tone.Info, it, onDismissConfirmation) } } }
        page?.notice?.let { item { Box(Modifier.padding(bottom = Space.small)) { NoticeBanner(Tone.Warning, it) } } }
        itemsIndexed(locations, key = { _, work -> work.item.key }) { index, work ->
            val row = work.item
            val hint = if (row.kind == LibraryKind.Recording) "Recording · Play on computer" else row.detail
            val subtitle = (listOf(hint) + row.projects.mapNotNull { names[it] }).joinToString(" · ")
            GroupedRow(
                title = row.title.ifBlank { row.kind.label },
                subtitle = subtitle,
                selected = selectedKey == row.key,
                icon = when (row.kind) {
                    LibraryKind.Recording -> SovraIcons.Lock
                    LibraryKind.Meeting -> SovraIcons.Calendar
                    LibraryKind.Folder -> SovraIcons.Folder
                    else -> SovraIcons.Document
                },
                chevron = true,
                position = groupPosition(index, locations.size),
                showDivider = index < locations.lastIndex,
            ) { onSelect(work) }
        }
        if (locations.isEmpty() && !loading && problem == null) item {
            SText(
                if (filter != null || search.isNotBlank()) "Nothing matches these filters." else "No artifacts yet. Save a reply or add files on your computer.",
                Modifier.padding(vertical = Space.small),
                tone = TextTone.Secondary,
            )
        }
        if (!loading && problem == null) page?.next?.let { next ->
            item { SButton("Show more", { offset = next }, Modifier.fillMaxWidth().padding(top = Space.small), enabled = !disabled) }
        }
        if (loading) item { SText("Loading…", Modifier.padding(vertical = Space.small), tone = TextTone.Secondary) }
        problem?.let { message ->
            item {
                Column(Modifier.padding(top = Space.small), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                    Retry(message, disabled, onRefresh)
                    SButton("Use computer controls", computer, enabled = !disabled)
                }
            }
        }
    }
}

@Composable
private fun LibraryPicker(title: String, dismiss: () -> Unit, entries: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    AlertDialog(
        onDismissRequest = dismiss,
        containerColor = LocalPalette.current.surface,
        title = { SText(title, style = Type.sectionTitle) },
        text = { LazyColumn(verticalArrangement = Arrangement.spacedBy(Space.small), content = entries) },
        confirmButton = { SButton("Cancel", dismiss) },
    )
}

@Composable
internal fun WorkReader(
    store: RemoteStore,
    selected: SelectedWork,
    projects: List<LibraryProject>,
    disabled: Boolean,
    close: () -> Unit,
    changed: (String) -> Unit,
    embedded: Boolean = false,
    savedOffsets: List<Long>? = null,
    onOffsetsChange: ((List<Long>) -> Unit)? = null,
) {
    val work = selected.item
    val clipboard = LocalClipboardManager.current
    var localOffsets by remember(work.key) { mutableStateOf(listOf(0L)) }
    val offsets = savedOffsets ?: localOffsets
    val setOffsets: (List<Long>) -> Unit = { next ->
        if (onOffsetsChange != null) onOffsetsChange(next) else localOffsets = next
    }
    val offset = offsets.lastOrNull() ?: 0L
    var retry by remember(work.key) { mutableIntStateOf(0) }
    var content by remember(work.key, offset, retry) { mutableStateOf<Outcome<LibraryText>?>(null) }
    var managing by remember(work.key) { mutableStateOf(false) }
    var confirm by remember(work.key) { mutableStateOf<LibraryProject?>(null) }
    var changing by remember(work.key) { mutableStateOf(false) }
    var linkError by remember(work.key) { mutableStateOf<String?>(null) }
    var copied by remember(work.key, offset) { mutableStateOf(false) }
    val recording = work.kind == LibraryKind.Recording

    LaunchedEffect(work.key, offset, retry) {
        if (!recording) {
            content = null
            content = store.libraryItem(selected.item, offset, selected.page.project)
        }
    }

    BackHandler { if (!changing) close() }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconAction(SovraIcons.Back, "Back to artifacts", close, enabled = !changing)
            SText(work.title, Modifier.weight(1f).semantics { heading() }, style = Type.sectionTitle, maxLines = 2)
        }
        key(work.key, offset) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                SText(
                    (listOf(work.detail) + projects.filter { it.id in work.projects }.map { it.name }).joinToString(" · "),
                    tone = TextTone.Secondary,
                )
                if (recording) {
                    SText("Play on computer", style = Type.sectionTitle)
                    SText("Open Artifacts → Recordings on your computer. Audio and video stay there.")
                    return@Column
                }
                if (work.kind == LibraryKind.Saved && projects.isNotEmpty()) {
                    SButton(
                        if (changing) "Updating…" else if (work.projects.isEmpty()) "Add to project" else "Manage projects",
                        { managing = true },
                        enabled = !disabled && !changing,
                    )
                }
                linkError?.let { message ->
                    NoticeBanner(Tone.Warning, message) { linkError = null }
                    SButton("Refresh library", { changed("Refreshed library.") }, enabled = !disabled && !changing)
                }
                when (val result = content) {
                    null -> SText("Opening…", tone = TextTone.Secondary)
                    is Outcome.Failed -> Retry(result.message, disabled) { retry++ }
                    is Outcome.Ok -> {
                        val text = result.value.text
                        if (offsets.size > 1 || result.value.next != null) {
                            SText("Part ${offsets.size}", style = Type.caption, tone = TextTone.Secondary)
                        }
                        if (text.isNotBlank() && !text.contains("sovra://remote-control", ignoreCase = true)) {
                            SButton(
                                "Copy text",
                                {
                                    runCatching {
                                        clipboard.setText(AnnotatedString(text))
                                        copied = true
                                    }
                                },
                                variant = ButtonVariant.Ghost,
                                compact = true,
                            )
                        }
                        if (copied) {
                            NoticeBanner(Tone.Success, "Copied to clipboard.") { copied = false }
                        }
                        if (offsets.size > 1) {
                            SButton("Previous part", { setOffsets(offsets.dropLast(1)) })
                        }
                        SelectionContainer { SText(text.ifEmpty { "No text to show." }) }
                        result.value.next?.let { next ->
                            SButton("Next part", { setOffsets(offsets + next) }, enabled = !disabled)
                        }
                    }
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
                ListRow(
                    project.name,
                    when {
                        origin -> "Saved here · Always included"
                        linked -> "Remove link"
                        else -> "Add to project"
                    },
                    enabled = !origin,
                    selected = linked,
                    chevron = !origin,
                ) {
                    managing = false
                    confirm = project
                }
            }
        }
    }
    confirm?.let { project ->
        val add = project.id !in work.projects
        AlertDialog(
            onDismissRequest = { confirm = null },
            containerColor = LocalPalette.current.surface,
            title = { SText(if (add) "Add to ${project.name}?" else "Remove from ${project.name}?", style = Type.sectionTitle) },
            text = {
                SText(
                    if (add) "Chats in this project will be able to use “${work.title}”."
                    else "This removes the link to “${work.title}”. Your saved work stays in Artifacts.",
                )
            },
            dismissButton = { SButton("Cancel", { confirm = null }) },
            confirmButton = {
                SButton(
                    if (add) "Add to project" else "Remove link",
                    {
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
                    },
                    variant = ButtonVariant.Primary,
                    enabled = !disabled && !changing,
                )
            },
        )
    }
}
