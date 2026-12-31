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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected as semanticsSelected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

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
    /** Opens an ordinary new chat with the start of a sentence. */
    make: (Make) -> Unit,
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

    BoxWithConstraints(Modifier.fillMaxSize()) {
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
                                make = make,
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
                        make = make,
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
internal fun Retry(message: String, disabled: Boolean, retry: () -> Unit) {
    NoticeBanner(Tone.Warning, message)
    SButton("Try again", retry, enabled = !disabled)
}
