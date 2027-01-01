package ai.sovra.remote.ui

import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.data.Tone
import ai.sovra.remote.protocol.*
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected as semanticsSelected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

internal enum class StudioMode { Projects, Artifacts }

internal enum class ProjectTab(val label: String) {
    Chats("Chats"),
    Boards("Boards"),
    Artifacts("Artifacts"),
    Meetings("Meetings"),
    Tools("Tools"),
}

internal data class SelectedWork(val item: LibraryItem, val page: LibraryQuery)

@Stable
internal class StudioState {
    var active by mutableStateOf<StudioMode?>(null)
    var selectedProject by mutableStateOf<LibraryProject?>(null)
    var projectTab by mutableStateOf(ProjectTab.Chats)
    var projectSearch by mutableStateOf("")
    var chatSearch by mutableStateOf("")
    var artifactSearch by mutableStateOf("")
    var filter by mutableStateOf<LibraryKind?>(null)
    var artifactScope by mutableStateOf<LibraryProject?>(null)
    var selectedWork by mutableStateOf<SelectedWork?>(null)
    var readerOffsets by mutableStateOf(listOf(0L))
    var chatSidebarTab by mutableStateOf(ProjectTab.Chats)
    var chatSidebarShowingAllChats by mutableStateOf(false)

    fun reset() {
        active = null
        selectedProject = null
        projectTab = ProjectTab.Chats
        projectSearch = ""
        chatSearch = ""
        artifactSearch = ""
        filter = null
        artifactScope = null
        selectedWork = null
        readerOffsets = listOf(0L)
        chatSidebarTab = ProjectTab.Chats
        chatSidebarShowingAllChats = false
    }

    fun open(mode: StudioMode, project: LibraryProject? = null, tab: ProjectTab = ProjectTab.Chats) {
        active = mode
        selectedProject = project
        projectTab = tab
        selectedWork = null
        readerOffsets = listOf(0L)
        if (mode == StudioMode.Artifacts && project == null) {
            artifactScope = null
        }
    }

    fun selectWork(work: SelectedWork?) {
        selectedWork = work
        readerOffsets = listOf(0L)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProjectToolBar(
    selected: ProjectTab,
    onSelect: (ProjectTab) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalPalette.current
    val shape = RoundedCornerShape(Radius.pill)
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Space.small),
        verticalArrangement = Arrangement.spacedBy(Space.small),
    ) {
        ProjectTab.entries.forEach { tab ->
            val chosen = tab == selected
            Box(
                Modifier
                    .heightIn(min = Layout.control)
                    .clip(shape)
                    .background(if (chosen) p.selection else p.surfaceContainerHigh)
                    .border(0.5.dp, if (chosen) p.ring.copy(alpha = 0.45f) else p.hairline, shape)
                    .clickable(role = Role.Tab, onClickLabel = tab.label) { onSelect(tab) }
                    .semantics { semanticsSelected = chosen }
                    .padding(horizontal = 16.dp, vertical = Space.small),
                contentAlignment = Alignment.Center,
            ) {
                SText(
                    tab.label,
                    style = Type.label,
                    tone = if (chosen) TextTone.Link else TextTone.Secondary,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
internal fun ProjectStudio(
    store: RemoteStore,
    state: StudioState,
    disabled: Boolean,
    back: () -> Unit,
    chat: () -> Unit,
    computer: (StudioMode) -> Unit,
    onRunProjectCommand: (LibraryProject, String) -> Unit,
    onStageProjectDraft: (LibraryProject, String) -> Unit,
) {
    val p = LocalPalette.current
    val mode = state.active ?: StudioMode.Projects
    val selectedProject = state.selectedProject
    val selectedWork = state.selectedWork
    val notebook by store.meetings.state.collectAsState()
    val currentChatId = store.state.collectAsState().value.snapshot?.chatSession
    var opening by remember { mutableStateOf(false) }
    var libraryRefresh by remember(store) { mutableIntStateOf(0) }
    var libraryNotice by remember(store) { mutableStateOf<String?>(null) }
    var knownProjects by remember(store) { mutableStateOf<List<LibraryProject>>(emptyList()) }

    val openChat: (String, String?) -> Unit = { projectId, chatId ->
        if (!opening && !disabled) {
            opening = true
            store.launch {
                try {
                    if (store.openProjectChat(projectId, chatId)) chat()
                } finally {
                    opening = false
                }
            }
        }
    }

    val meetingDraftOpen = mode == StudioMode.Projects && selectedProject != null &&
        state.projectTab == ProjectTab.Meetings && notebook.draft != null

    BoxWithConstraints(Modifier.fillMaxSize().dismissKeyboardOnTap()) {
        val split = maxWidth >= 560.dp
        val expanded = maxWidth >= 840.dp
        val gutterHalf = if (expanded) 10.dp else 8.dp
        val leftFraction = if (expanded) 0.42f else 0.40f
        val leftWidth = (maxWidth * leftFraction).coerceIn(220.dp, 360.dp)
        val viewingProject = mode == StudioMode.Projects && selectedProject != null
        val viewingWork = selectedWork != null && (mode == StudioMode.Artifacts || state.projectTab == ProjectTab.Artifacts)

        val previous: () -> Unit = {
            when {
                viewingWork -> state.selectWork(null)
                !split && viewingProject -> {
                    state.selectedProject = null
                    state.selectWork(null)
                }
                else -> back()
            }
        }

        BackHandler(enabled = !viewingWork && !meetingDraftOpen) { previous() }

        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
            if (split || !viewingWork) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconAction(
                        SovraIcons.Back,
                        if (!split && viewingProject) "Back to projects" else "Back to More",
                        previous,
                    )
                    SText(
                        when {
                            !split && mode == StudioMode.Projects && selectedProject != null -> selectedProject.name
                            mode == StudioMode.Projects -> "Projects"
                            else -> "Artifacts"
                        },
                        Modifier.weight(1f).semantics { heading() },
                        style = Type.sectionTitle,
                        maxLines = 2,
                    )
                    IconAction(
                        SovraIcons.Computer,
                        "Open computer controls for ${if (mode == StudioMode.Projects) "Projects" else "Artifacts"}",
                        { computer(mode) },
                        enabled = !disabled,
                    )
                }
            }

            if (split) {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(gutterHalf)) {
                    Column(Modifier.width(leftWidth).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                        if (mode == StudioMode.Projects) {
                            ProjectListPane(
                                store = store,
                                search = state.projectSearch,
                                onSearchChange = { state.projectSearch = it },
                                selectedId = selectedProject?.id,
                                disabled = disabled,
                                computer = { computer(StudioMode.Projects) },
                                onProjectsLoaded = { knownProjects = it },
                                onSelect = { row ->
                                    if (state.selectedProject?.id != row.id) {
                                        state.selectedProject = row
                                        state.selectWork(null)
                                        libraryNotice = null
                                    }
                                },
                            )
                        } else {
                            LibraryBrowser(
                                store = store,
                                project = null,
                                search = state.artifactSearch,
                                onSearchChange = { state.artifactSearch = it },
                                filter = state.filter,
                                onFilterChange = { state.filter = it },
                                scope = state.artifactScope,
                                onScopeChange = { state.artifactScope = it },
                                selectedKey = selectedWork?.item?.key,
                                refresh = libraryRefresh,
                                onRefresh = { libraryNotice = null; libraryRefresh++ },
                                confirmation = libraryNotice,
                                onDismissConfirmation = { libraryNotice = null },
                                disabled = disabled,
                                computer = { computer(StudioMode.Artifacts) },
                                onProjectsLoaded = { knownProjects = it },
                                onSelect = { state.selectWork(it) },
                            )
                        }
                    }

                    Box(Modifier.width(0.5.dp).fillMaxHeight().background(p.hairline))

                    Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                        if (mode == StudioMode.Projects) {
                            if (selectedProject == null) {
                                Box(Modifier.fillMaxSize().padding(Space.medium), contentAlignment = Alignment.Center) {
                                    Card(subtle = true) {
                                        SText("Choose a project", Modifier.semantics { heading() }, style = Type.sectionTitle)
                                        SText(
                                            "Pick a project on the left to open its chats, boards, artifacts, meetings and quick tools.",
                                            tone = TextTone.Secondary,
                                        )
                                    }
                                }
                            } else {
                                ProjectWorkspacePane(
                                    store = store,
                                    project = selectedProject,
                                    tab = state.projectTab,
                                    onTabChange = {
                                        state.projectTab = it
                                        state.selectWork(null)
                                    },
                                    chatSearch = state.chatSearch,
                                    onChatSearchChange = { state.chatSearch = it },
                                    artifactSearch = state.artifactSearch,
                                    onArtifactSearchChange = { state.artifactSearch = it },
                                    filter = state.filter,
                                    onFilterChange = { state.filter = it },
                                    selectedWork = selectedWork,
                                    onSelectWork = { state.selectWork(it) },
                                    readerOffsets = state.readerOffsets,
                                    onOffsetsChange = { state.readerOffsets = it },
                                    knownProjects = knownProjects,
                                    onProjectsLoaded = { knownProjects = it },
                                    libraryRefresh = libraryRefresh,
                                    onLibraryRefresh = { libraryNotice = null; libraryRefresh++ },
                                    libraryNotice = libraryNotice,
                                    onDismissLibraryNotice = { libraryNotice = null },
                                    onLibraryChanged = { msg ->
                                        state.selectWork(null)
                                        libraryNotice = msg
                                        libraryRefresh++
                                    },
                                    currentChatId = currentChatId,
                                    opening = opening,
                                    disabled = disabled,
                                    onOpenChat = { id -> openChat(selectedProject.id, id) },
                                    computer = { computer(StudioMode.Projects) },
                                    onRunProjectCommand = { cmd -> onRunProjectCommand(selectedProject, cmd) },
                                    onStageProjectDraft = { text -> onStageProjectDraft(selectedProject, text) },
                                    showProjectHeading = true,
                                    readerEmbedded = true,
                                )
                            }
                        } else {
                            if (selectedWork == null) {
                                Box(Modifier.fillMaxSize().padding(Space.medium), contentAlignment = Alignment.Center) {
                                    Card(subtle = true) {
                                        SText("Select an artifact to read it here.", tone = TextTone.Secondary)
                                    }
                                }
                            } else {
                                WorkReader(
                                    store = store,
                                    selected = selectedWork,
                                    projects = knownProjects,
                                    disabled = disabled,
                                    close = { state.selectWork(null) },
                                    changed = { message ->
                                        state.selectWork(null)
                                        libraryNotice = message
                                        libraryRefresh++
                                    },
                                    embedded = true,
                                    savedOffsets = state.readerOffsets,
                                    onOffsetsChange = { state.readerOffsets = it },
                                )
                            }
                        }
                    }
                }
            } else {
                when {
                    mode == StudioMode.Projects && selectedProject == null -> ProjectListPane(
                        store = store,
                        search = state.projectSearch,
                        onSearchChange = { state.projectSearch = it },
                        selectedId = null,
                        disabled = disabled,
                        computer = { computer(StudioMode.Projects) },
                        onProjectsLoaded = { knownProjects = it },
                        onSelect = { row ->
                            state.selectedProject = row
                            state.selectWork(null)
                            libraryNotice = null
                        },
                    )
                    mode == StudioMode.Projects && selectedProject != null -> ProjectWorkspacePane(
                        store = store,
                        project = selectedProject,
                        tab = state.projectTab,
                        onTabChange = {
                            state.projectTab = it
                            state.selectWork(null)
                        },
                        chatSearch = state.chatSearch,
                        onChatSearchChange = { state.chatSearch = it },
                        artifactSearch = state.artifactSearch,
                        onArtifactSearchChange = { state.artifactSearch = it },
                        filter = state.filter,
                        onFilterChange = { state.filter = it },
                        selectedWork = selectedWork,
                        onSelectWork = { state.selectWork(it) },
                        readerOffsets = state.readerOffsets,
                        onOffsetsChange = { state.readerOffsets = it },
                        knownProjects = knownProjects,
                        onProjectsLoaded = { knownProjects = it },
                        libraryRefresh = libraryRefresh,
                        onLibraryRefresh = { libraryNotice = null; libraryRefresh++ },
                        libraryNotice = libraryNotice,
                        onDismissLibraryNotice = { libraryNotice = null },
                        onLibraryChanged = { msg ->
                            state.selectWork(null)
                            libraryNotice = msg
                            libraryRefresh++
                        },
                        currentChatId = currentChatId,
                        opening = opening,
                        disabled = disabled,
                        onOpenChat = { id -> openChat(selectedProject.id, id) },
                        computer = { computer(StudioMode.Projects) },
                        onRunProjectCommand = { cmd -> onRunProjectCommand(selectedProject, cmd) },
                        onStageProjectDraft = { text -> onStageProjectDraft(selectedProject, text) },
                        showProjectHeading = false,
                        readerEmbedded = false,
                    )
                    selectedWork != null -> WorkReader(
                        store = store,
                        selected = selectedWork,
                        projects = knownProjects,
                        disabled = disabled,
                        close = { state.selectWork(null) },
                        changed = { message ->
                            state.selectWork(null)
                            libraryNotice = message
                            libraryRefresh++
                        },
                        embedded = false,
                        savedOffsets = state.readerOffsets,
                        onOffsetsChange = { state.readerOffsets = it },
                    )
                    else -> LibraryBrowser(
                        store = store,
                        project = null,
                        search = state.artifactSearch,
                        onSearchChange = { state.artifactSearch = it },
                        filter = state.filter,
                        onFilterChange = { state.filter = it },
                        scope = state.artifactScope,
                        onScopeChange = { state.artifactScope = it },
                        selectedKey = null,
                        refresh = libraryRefresh,
                        onRefresh = { libraryNotice = null; libraryRefresh++ },
                        confirmation = libraryNotice,
                        onDismissConfirmation = { libraryNotice = null },
                        disabled = disabled,
                        computer = { computer(StudioMode.Artifacts) },
                        onProjectsLoaded = { knownProjects = it },
                        onSelect = { state.selectWork(it) },
                    )
                }
            }
        }
    }
}

@Composable
internal fun ProjectChatSidePane(
    store: RemoteStore,
    project: LibraryProject,
    state: StudioState,
    currentChatId: String?,
    disabled: Boolean,
    chat: () -> Unit,
    computer: (StudioMode) -> Unit,
    onRunProjectCommand: (LibraryProject, String) -> Unit,
    onStageProjectDraft: (LibraryProject, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalPalette.current
    var opening by remember(project.id) { mutableStateOf(false) }
    var libraryRefresh by remember(project.id) { mutableIntStateOf(0) }
    var libraryNotice by remember(project.id) { mutableStateOf<String?>(null) }
    var knownProjects by remember(project.id) { mutableStateOf<List<LibraryProject>>(emptyList()) }

    LaunchedEffect(project.id) {
        state.selectWork(null)
    }

    val openChat: (String?) -> Unit = { chatId ->
        if (!opening && !disabled) {
            opening = true
            store.launch {
                try {
                    if (store.openProjectChat(project.id, chatId)) chat()
                } finally {
                    opening = false
                }
            }
        }
    }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(Space.small)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.small)) {
            SIcon(SovraIcons.Folder, null, tint = p.link, size = 20.dp)
            SText(project.name, Modifier.weight(1f).semantics { heading() }, style = Type.sectionTitle, maxLines = 1)
            SButton(
                "All chats",
                { state.chatSidebarShowingAllChats = true },
                compact = true,
                variant = ButtonVariant.Ghost,
            )
        }
        ProjectWorkspacePane(
            store = store,
            project = project,
            tab = state.chatSidebarTab,
            onTabChange = {
                state.chatSidebarTab = it
                state.selectWork(null)
            },
            chatSearch = state.chatSearch,
            onChatSearchChange = { state.chatSearch = it },
            artifactSearch = state.artifactSearch,
            onArtifactSearchChange = { state.artifactSearch = it },
            filter = state.filter,
            onFilterChange = { state.filter = it },
            selectedWork = state.selectedWork,
            onSelectWork = { state.selectWork(it) },
            readerOffsets = state.readerOffsets,
            onOffsetsChange = { state.readerOffsets = it },
            knownProjects = knownProjects,
            onProjectsLoaded = { knownProjects = it },
            libraryRefresh = libraryRefresh,
            onLibraryRefresh = { libraryNotice = null; libraryRefresh++ },
            libraryNotice = libraryNotice,
            onDismissLibraryNotice = { libraryNotice = null },
            onLibraryChanged = { msg ->
                state.selectWork(null)
                libraryNotice = msg
                libraryRefresh++
            },
            currentChatId = currentChatId,
            opening = opening,
            disabled = disabled,
            onOpenChat = openChat,
            computer = { computer(StudioMode.Projects) },
            onRunProjectCommand = { cmd -> onRunProjectCommand(project, cmd) },
            onStageProjectDraft = { text -> onStageProjectDraft(project, text) },
            showProjectHeading = false,
            readerEmbedded = true,
        )
    }
}

@Composable
private fun ProjectWorkspacePane(
    store: RemoteStore,
    project: LibraryProject,
    tab: ProjectTab,
    onTabChange: (ProjectTab) -> Unit,
    chatSearch: String,
    onChatSearchChange: (String) -> Unit,
    artifactSearch: String,
    onArtifactSearchChange: (String) -> Unit,
    filter: LibraryKind?,
    onFilterChange: (LibraryKind?) -> Unit,
    selectedWork: SelectedWork?,
    onSelectWork: (SelectedWork?) -> Unit,
    readerOffsets: List<Long>,
    onOffsetsChange: (List<Long>) -> Unit,
    knownProjects: List<LibraryProject>,
    onProjectsLoaded: (List<LibraryProject>) -> Unit,
    libraryRefresh: Int,
    onLibraryRefresh: () -> Unit,
    libraryNotice: String?,
    onDismissLibraryNotice: () -> Unit,
    onLibraryChanged: (String) -> Unit,
    currentChatId: String?,
    opening: Boolean,
    disabled: Boolean,
    onOpenChat: (String?) -> Unit,
    computer: () -> Unit,
    onRunProjectCommand: (String) -> Unit,
    onStageProjectDraft: (String) -> Unit,
    showProjectHeading: Boolean,
    readerEmbedded: Boolean,
) {
    val viewingArtifact = tab == ProjectTab.Artifacts && selectedWork != null
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        if (readerEmbedded || !viewingArtifact) {
            if (showProjectHeading) {
                SText(project.name, Modifier.semantics { heading() }, style = Type.sectionTitle, maxLines = 2)
            }
            ProjectToolBar(tab, onTabChange)
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (tab) {
                ProjectTab.Chats -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                    ProjectHistory(
                        store = store,
                        project = project.id,
                        query = chatSearch,
                        onQueryChange = onChatSearchChange,
                        currentOpen = currentChatId,
                        disabled = disabled || opening,
                        open = onOpenChat,
                    )
                }
                ProjectTab.Boards -> ProjectBoardsPane(
                    store = store,
                    project = project,
                    disabled = disabled,
                )
                ProjectTab.Artifacts -> {
                    if (selectedWork != null) {
                        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                            WorkReader(
                                store = store,
                                selected = selectedWork,
                                projects = knownProjects,
                                disabled = disabled,
                                close = { onSelectWork(null) },
                                changed = onLibraryChanged,
                                embedded = readerEmbedded,
                                savedOffsets = readerOffsets,
                                onOffsetsChange = onOffsetsChange,
                            )
                        }
                    } else {
                        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                            key(project.id) {
                                LibraryBrowser(
                                    store = store,
                                    project = project.id,
                                    search = artifactSearch,
                                    onSearchChange = onArtifactSearchChange,
                                    filter = filter,
                                    onFilterChange = onFilterChange,
                                    scope = null,
                                    onScopeChange = {},
                                    selectedKey = null,
                                    refresh = libraryRefresh,
                                    onRefresh = onLibraryRefresh,
                                    confirmation = libraryNotice,
                                    onDismissConfirmation = onDismissLibraryNotice,
                                    disabled = disabled,
                                    computer = computer,
                                    onProjectsLoaded = onProjectsLoaded,
                                    onSelect = onSelectWork,
                                )
                            }
                        }
                    }
                }
                ProjectTab.Meetings -> {
                    val notebook by store.meetings.state.collectAsState()
                    LaunchedEffect(project.id) {
                        store.meetings.openProject(project.id, project.name)
                    }
                    Meetings(store.meetings, notebook, connected = !disabled, embedded = true)
                }
                ProjectTab.Tools -> ProjectToolsPane(
                    disabled = disabled,
                    onRunCommand = onRunProjectCommand,
                    onStageDraft = onStageProjectDraft,
                    computer = computer,
                )
            }
        }
    }
}

@Composable
private fun ProjectListPane(
    store: RemoteStore,
    search: String,
    onSearchChange: (String) -> Unit,
    selectedId: String?,
    disabled: Boolean,
    computer: () -> Unit,
    onProjectsLoaded: (List<LibraryProject>) -> Unit,
    onSelect: (LibraryProject) -> Unit,
) {
    var refresh by remember { mutableIntStateOf(0) }
    var projects by remember { mutableStateOf<List<LibraryProject>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    LaunchedEffect(refresh) {
        loading = true
        problem = null
        when (val reply = store.library(LibraryQuery(filter = LibraryKind.Saved, search = ""))) {
            is Outcome.Ok -> {
                projects = reply.value.projects
                onProjectsLoaded(reply.value.projects)
                loaded = true
            }
            is Outcome.Failed -> problem = reply.message
        }
        loading = false
    }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SearchBox(
                search,
                { if (it.codePointCount(0, it.length) <= 128 && it.none(Char::isISOControl)) onSearchChange(it) },
                "Search projects",
                Modifier.weight(1f),
            )
            IconAction(SovraIcons.Refresh, "Refresh projects", { refresh++ }, enabled = !disabled)
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(0.dp)) {
            val choices = projects.filter { it.name.contains(search.trim(), true) }
            itemsIndexed(choices, key = { _, row -> row.id }) { index, row ->
                GroupedRow(
                    title = row.name,
                    subtitle = "Chats and artifacts",
                    icon = SovraIcons.Folder,
                    selected = row.id == selectedId,
                    chevron = true,
                    position = groupPosition(index, choices.size),
                    showDivider = index < choices.lastIndex,
                ) { onSelect(row) }
            }
            if (loaded && choices.isEmpty()) item {
                SText(
                    if (projects.isEmpty()) "Create a project on your computer, then refresh here." else "No matching projects.",
                    Modifier.padding(vertical = Space.small),
                    tone = TextTone.Secondary,
                )
            }
            if (loading) item { SText("Loading…", Modifier.padding(vertical = Space.small), tone = TextTone.Secondary) }
            problem?.let { message ->
                item {
                    Column(Modifier.padding(top = Space.small), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                        Retry(message, disabled) { refresh++ }
                        SButton("Use computer controls", computer, enabled = !disabled)
                    }
                }
            }
        }
        SButton(
            "Project controls on computer",
            computer,
            Modifier.fillMaxWidth(),
            variant = ButtonVariant.Ghost,
            enabled = !disabled,
        )
    }
}

@Composable
private fun ProjectToolsPane(
    disabled: Boolean,
    onRunCommand: (String) -> Unit,
    onStageDraft: (String) -> Unit,
    computer: () -> Unit,
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(Space.medium),
    ) {
        GroupedSection(
            header = "Quick lookups",
            footer = "Opens your project chat and runs a built-in lookup — works even without an AI model.",
        ) {
            GroupedRow("Project board", subtitle = "View tasks and reminders", enabled = !disabled, icon = SovraIcons.Stack, chevron = true, hint = "Run Show board") {
                onRunCommand("Show board")
            }
            GroupedRow("Project status", subtitle = "Overview of files, notes and tasks", enabled = !disabled, icon = SovraIcons.Check, chevron = true, hint = "Run Show project status") {
                onRunCommand("Show project status")
            }
            GroupedRow("Files & sources", subtitle = "See what Sovra can use in chats", enabled = !disabled, icon = SovraIcons.Document, chevron = true, hint = "Run Show sources") {
                onRunCommand("Show sources")
            }
            GroupedRow("Project notes", subtitle = "List notes saved in this project", enabled = !disabled, icon = SovraIcons.Book, chevron = true, hint = "Run Show notes") {
                onRunCommand("Show notes")
            }
            GroupedRow("Reminders", subtitle = "Check upcoming task reminders", enabled = !disabled, icon = SovraIcons.Bell, chevron = true, hint = "Run List reminders") {
                onRunCommand("List reminders")
            }
            GroupedRow("Recordings", subtitle = "See saved meeting recordings", enabled = !disabled, icon = SovraIcons.Lock, chevron = true, showDivider = false, hint = "Run Show recordings") {
                onRunCommand("Show recordings")
            }
        }

        GroupedSection(
            header = "Quick drafts",
            footer = "Prepares a message for you to review — never sends automatically.",
        ) {
            GroupedRow("Add a to-do", subtitle = "Draft a task with an optional reminder", enabled = !disabled, icon = SovraIcons.Add, chevron = true, hint = "Stage Add todo draft") {
                onStageDraft("Add todo to ")
            }
            GroupedRow("Write a quick note", subtitle = "Draft a note to save in this project", enabled = !disabled, icon = SovraIcons.Compose, chevron = true, showDivider = false, hint = "Stage Add note draft") {
                onStageDraft("Add note ")
            }
        }

        Card(Modifier.fillMaxWidth(), subtle = true) {
            SText("On your computer", Modifier.semantics { heading() }, style = Type.label)
            SText(
                "Create projects, add files or folders, edit instructions, share with a group, record meetings, or restore deleted projects on your computer.",
                style = Type.caption,
                tone = TextTone.Secondary,
            )
            SButton(
                "Open project controls on computer",
                computer,
                Modifier.fillMaxWidth(),
                enabled = !disabled,
            )
        }
    }
}

@Composable
private fun ProjectHistory(
    store: RemoteStore,
    project: String,
    query: String,
    onQueryChange: (String) -> Unit,
    currentOpen: String?,
    disabled: Boolean,
    open: (String?) -> Unit,
) {
    var records by remember(project) { mutableStateOf<Outcome<ChatList>?>(null) }
    var refresh by remember(project) { mutableIntStateOf(0) }
    LaunchedEffect(project, refresh) {
        records = null
        records = store.projectChats(project)
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        SearchBox(query, onQueryChange, "Search project chats", Modifier.weight(1f))
        IconAction(SovraIcons.Refresh, "Refresh project chats", { refresh++ }, enabled = !disabled)
    }
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(0.dp)) {
        when (val result = records) {
            null -> item { SText("Loading chats…", Modifier.padding(vertical = Space.small), tone = TextTone.Secondary) }
            is Outcome.Failed -> item { Retry(result.message, disabled) { refresh++ } }
            is Outcome.Ok -> {
                item {
                    SButton(
                        "New project chat",
                        { open(null) },
                        Modifier.fillMaxWidth().padding(bottom = Space.small),
                        ButtonVariant.Primary,
                        enabled = !disabled,
                    )
                }
                val chats = matchChats(result.value.chats, query)
                if (chats.isEmpty()) item {
                    SText(if (query.isBlank()) "Start a conversation about this project." else "No matching chats.", Modifier.padding(vertical = Space.small), tone = TextTone.Secondary)
                }
                itemsIndexed(chats, key = { _, row -> row.id }) { index, row ->
                    GroupedRow(
                        title = row.title.ifBlank { "New chat" },
                        subtitle = row.preview,
                        enabled = !disabled,
                        selected = row.id == currentOpen || row.id == result.value.open,
                        badge = if (row.pinned) "Pinned" else null,
                        chevron = true,
                        position = groupPosition(index, chats.size),
                        showDivider = index < chats.lastIndex,
                    ) { open(row.id) }
                }
                if (result.value.total > result.value.chats.size) item {
                    SText("Search covers the latest ${result.value.chats.size} project chats. Older chats are on your computer.", Modifier.padding(top = Space.small), tone = TextTone.Secondary)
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

@Composable
private fun LibraryBrowser(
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
