/*
 * Projects and Artifacts, opened from More, and the column beside a project's chat. This file
 * holds where the person is, chooses the pages and lists the projects. One project's own page is
 * in ProjectPage.kt.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.data.MeetingNotebook
import ai.sovra.remote.data.NotebookState
import ai.sovra.remote.data.Phase
import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.protocol.LibraryItem
import ai.sovra.remote.protocol.LibraryKind
import ai.sovra.remote.protocol.LibraryProject
import ai.sovra.remote.protocol.LibraryQuery
import ai.sovra.remote.protocol.Outcome
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import kotlinx.coroutines.ensureActive

internal enum class StudioMode { Projects, Artifacts }

/**
 * Where the person is in Projects and Artifacts, and beside a project's chat. Held above every layout.
 *
 * @param notebook put away by [reset], so that More shows its list or the page a command opened.
 */
@Stable
internal class StudioState(notebook: MeetingNotebook? = null) {
    // Weakly, as the notebook knows its store and this is kept for as long as the store is.
    private val book = WeakReference(notebook)
    var active by mutableStateOf<StudioMode?>(null)
        private set
    var selectedProject by mutableStateOf<LibraryProject?>(null)
        private set
    var projectSearch by mutableStateOf("")
    /** Every project the computer named last; null before its first answer. */
    var projects by mutableStateOf<List<LibraryProject>?>(null)
    private val projectsScrolled = ListPlace()
    val projectScroll get() = projectsScrolled.list

    /** The project from whose page the open chat was reached. Back leads there, once. */
    var chatFrom by mutableStateOf<LibraryProject?>(null)
        private set
    /** This page was opened by the bar over a chat, so Back leads to that chat. */
    var fromChat by mutableStateOf(false)
        private set
    /** This page was opened by a result in Knowledge, so Back leads to that result. */
    var fromKnowledge by mutableStateOf(false)
        private set

    // Artifacts of all projects. A project's own page keeps its own search, type and open item.
    var artifactSearch by mutableStateOf("")
    var filter by mutableStateOf<LibraryKind?>(null)
    var artifactScope by mutableStateOf<LibraryProject?>(null)
    var selectedWork by mutableStateOf<SelectedWork?>(null)
        private set
    var readerOffsets by mutableStateOf(listOf(0L))
    var libraryNotice by mutableStateOf<String?>(null)
    var libraryRefresh by mutableIntStateOf(0)

    var chatSidebarShowingAllChats by mutableStateOf(false)

    // One page for the project opened here and one for the project of the chat; they may be the same.
    private val pages = mutableMapOf<String, ProjectPageState>()
    private var studioProject: String? = null
    private var chatProject: String? = null

    /** The page of the project that is open here. The one before it, with its searches, is gone. */
    fun studioPage(project: String): ProjectPageState {
        studioProject = project
        return pageOf(project)
    }

    /** The same for the project of the open chat. */
    fun chatPage(project: String): ProjectPageState {
        chatProject = project
        return pageOf(project)
    }

    private fun pageOf(project: String): ProjectPageState {
        pages.keys.retainAll(setOfNotNull(studioProject, chatProject))
        return pages.getOrPut(project) { ProjectPageState(project) }
    }

    fun reset() {
        active = null
        selectedProject = null
        projectSearch = ""
        artifactSearch = ""
        filter = null
        artifactScope = null
        selectWork(null)
        libraryNotice = null
        chatSidebarShowingAllChats = false
        pages.values.forEach { it.leave() }
        forgetWay()
        book.get()?.putAway()
    }

    /** The person went somewhere by themselves: Back leads nowhere special any more. */
    fun forgetWay() {
        chatFrom = null
        fromChat = false
        fromKnowledge = false
    }

    /** From the page of [project] to a chat. Back returns to the page as it is now. */
    fun toChat(project: LibraryProject) {
        studioPage(project.id).goToChat()
        reset()
        chatFrom = project
    }

    /** Back from the chat to the page it was opened from. */
    fun backToPage() {
        val project = chatFrom ?: return
        forgetWay()
        active = StudioMode.Projects
        selectedProject = project
        studioPage(project.id).comeBack(book.get()?.state?.value?.draft?.id)
    }

    /** From the bar over a chat to its project. The chat keeps its own way back. */
    fun openFromChat(project: LibraryProject, tab: ProjectTab) {
        open(StudioMode.Projects, project, tab)
        fromChat = true
    }

    /** From a result in Knowledge to the project's page. */
    fun openFromKnowledge(project: LibraryProject) {
        open(StudioMode.Projects)
        selectedProject = project
        fromKnowledge = true
    }

    /** Back from there to the chat. */
    fun backToChat() {
        val from = chatFrom
        reset()
        chatFrom = from
    }

    /** The screen is gone, and with it everything of it that the lists held. */
    fun letGo() {
        projectsScrolled.letGo()
        pages.values.forEach { it.letGo() }
    }

    /** Opens Projects or Artifacts. A project opens on its page, at the section that took the place of [tab]. */
    fun open(mode: StudioMode, project: LibraryProject? = null, tab: ProjectTab = ProjectTab.Boards) {
        active = mode
        fromChat = false
        fromKnowledge = false
        selectWork(null)
        if (mode == StudioMode.Artifacts && project == null) artifactScope = null
        selectedProject = project
        if (project != null) studioPage(project.id).home(tab.section)
    }

    /** Chosen in the list of projects. The same project is as it was left. */
    fun choose(project: LibraryProject) {
        selectedProject = project
    }

    fun toProjects() {
        selectedProject = null
        fromChat = false
        fromKnowledge = false
    }

    /** To the unsaved meeting in the notebook, in the project it belongs to. */
    fun toDraft(book: NotebookState) {
        val draft = book.draft ?: return
        active = StudioMode.Projects
        if (selectedProject?.id != draft.project) {
            fromChat = false
            fromKnowledge = false
        }
        selectedProject = selectedProject?.takeIf { it.id == draft.project }
            ?: projects?.firstOrNull { it.id == draft.project }
            ?: LibraryProject(draft.project, book.shownProject, 1L)
        studioPage(draft.project).openMeeting(draft.id, overList = false, opening = false)
    }

    fun selectWork(work: SelectedWork?) {
        selectedWork = work
        readerOffsets = listOf(0L)
    }

    /** [item] was linked or unlinked, so the list is read again. Something else opened meanwhile stays open. */
    fun libraryChanged(item: LibraryItem, message: String) {
        if (selectedWork?.item?.key == item.key) selectWork(null)
        libraryNotice = message
        libraryRefresh++
    }
}

/** Keyed weakly, and holding nothing of the store or of a screen that is gone. */
private val studios = WeakHashMap<RemoteStore, StudioState>()

/** Where the person is with [store]'s computer, also after Android made the screen anew or Settings took its place. */
internal fun studioState(store: RemoteStore): StudioState = studios.getOrPut(store) { StudioState(store.meetings) }

/** The projects that fit what was typed. */
internal fun matching(projects: List<LibraryProject>, search: String): List<LibraryProject> =
    projects.filter { it.name.contains(search.trim(), true) }.distinctBy { it.id }

/** What stands beside the list of projects in a wide window: never to pick from a list that has nothing in it. */
internal enum class BesideProjects { Pick, WhatFor, Nothing }

internal fun besideProjects(projects: List<LibraryProject>?, search: String): BesideProjects = when {
    projects == null -> BesideProjects.Nothing
    projects.isEmpty() -> BesideProjects.WhatFor
    matching(projects, search).isEmpty() -> BesideProjects.Nothing
    else -> BesideProjects.Pick
}

/**
 * @param chat a chat of the project was opened from its page.
 * @param backToChat to the chat whose bar opened the page.
 * @param backToKnowledge to the result that opened the page.
 */
@Composable
internal fun ProjectStudio(
    store: RemoteStore,
    state: StudioState,
    disabled: Boolean,
    back: () -> Unit,
    chat: (LibraryProject) -> Unit,
    backToChat: () -> Unit,
    backToKnowledge: () -> Unit,
    computer: (StudioMode) -> Unit,
    onRunProjectCommand: (LibraryProject, String) -> Unit,
    onStageProjectDraft: (LibraryProject, String) -> Unit,
    /** Goes to Chat with the start of a sentence, in an ordinary chat. */
    make: (Make) -> Unit,
) {
    val project = state.selectedProject
    val currentChatId = store.state.collectAsState().value.snapshot?.chatSession

    val toDraft = { state.toDraft(store.meetings.state.value) }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val split = maxWidth >= PROJECT_SPLIT_WIDTH
        val listWidth = projectListWidth(maxWidth)
        when {
            state.active == StudioMode.Artifacts -> ArtifactStudio(
                store, state, split, listWidth, disabled, back, computer = { computer(StudioMode.Artifacts) }, make,
            )
            project == null -> ProjectPanes(
                split, listWidth, open = false,
                list = {
                    Readable(Modifier.fillMaxHeight()) {
                        ProjectList(store, state, disabled, back, computer = { computer(StudioMode.Projects) })
                    }
                },
                detail = {
                    when (besideProjects(state.projects, state.projectSearch)) {
                        BesideProjects.Pick -> Quiet("Pick a project on the left to open it.", title = "Choose a project")
                        BesideProjects.WhatFor -> Quiet(
                            "It keeps the boards, chats, files and notes, meetings and artifacts of one piece of work together, on one page.",
                            title = "What a project is for",
                        )
                        BesideProjects.Nothing -> Unit
                    }
                },
            )
            else -> {
                val page = remember(state, project.id) { state.studioPage(project.id) }
                LaunchedEffect(page) { page.closeOthersMeeting(store.meetings.state.value) }
                ProjectWorkspace(
                    store = store,
                    project = project,
                    page = page,
                    split = split,
                    listWidth = listWidth,
                    currentChatId = currentChatId,
                    disabled = disabled,
                    back = when {
                        state.fromChat -> backToChat
                        state.fromKnowledge -> backToKnowledge
                        else -> state::toProjects
                    },
                    backLabel = when {
                        state.fromChat -> "Back to chat"
                        state.fromKnowledge -> "Back to Knowledge"
                        else -> "Back to projects"
                    },
                    allChats = null,
                    chat = { chat(project) },
                    computer = { computer(StudioMode.Projects) },
                    run = { onRunProjectCommand(project, it) },
                    stage = { onStageProjectDraft(project, it) },
                    toDraft = toDraft,
                )
            }
        }
    }
}

/** The project of the open chat, beside it: the same page as in Projects, always as one stack. */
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
    val page = remember(state, project.id) { state.chatPage(project.id) }
    DisposableEffect(page) {
        onDispose { store.meetings.leaveChatPage(page) }
    }
    Box(modifier) {
        ProjectWorkspace(
            store = store,
            project = project,
            page = page,
            split = false,
            listWidth = Dp.Unspecified,
            currentChatId = currentChatId,
            disabled = disabled,
            back = null,
            backLabel = "",
            allChats = { state.chatSidebarShowingAllChats = true },
            chat = chat,
            computer = { computer(StudioMode.Projects) },
            run = { onRunProjectCommand(project, it) },
            stage = { onStageProjectDraft(project, it) },
            // Another project's meeting opens here too: the chat beside it stays where it is.
            toDraft = { store.meetings.state.value.draft?.let { page.openMeeting(it.id, overList = false, opening = false) } },
        )
    }
}

/** Artifacts of every project. The gallery has the whole width until something is read beside it. */
@Composable
private fun ArtifactStudio(
    store: RemoteStore,
    state: StudioState,
    split: Boolean,
    listWidth: Dp,
    disabled: Boolean,
    back: () -> Unit,
    computer: () -> Unit,
    make: (Make) -> Unit,
) {
    val work = state.selectedWork
    BackHandler(enabled = work == null, onBack = back)
    ProjectPanes(
        split = split && work != null, listWidth = listWidth, open = work != null,
        list = {
            ProjectColumn(
                header = {
                    ProjectHeader("Artifacts", "Back to More", back, main = true) {
                        IconAction(SovraIcons.Computer, OPEN_ON_COMPUTER, computer, enabled = !disabled)
                    }
                },
            ) {
                // What stands over the items comes and goes with the reader. A new browser takes up the
                // place without it; one that stays would keep its first item and hide it under the bar.
                key(work != null) {
                    LibraryBrowser(
                        store = store,
                        project = null,
                        search = state.artifactSearch,
                        onSearchChange = { state.artifactSearch = it },
                        filter = state.filter,
                        onFilterChange = { state.filter = it },
                        scope = state.artifactScope,
                        onScopeChange = { state.artifactScope = it },
                        selectedKey = work?.item?.key,
                        refresh = state.libraryRefresh,
                        onRefresh = {
                            state.libraryNotice = null
                            state.libraryRefresh++
                        },
                        confirmation = state.libraryNotice,
                        onDismissConfirmation = { state.libraryNotice = null },
                        disabled = disabled,
                        computer = computer,
                        onProjectsLoaded = { state.projects = it },
                        make = make,
                        onSelect = { state.selectWork(it) },
                    )
                }
            }
        },
        detail = {
            if (work != null) WorkReader(
                store = store,
                selected = work,
                projects = state.projects.orEmpty(),
                disabled = disabled,
                close = { state.selectWork(null) },
                changed = { state.libraryChanged(work.item, it) },
                embedded = split,
                savedOffsets = state.readerOffsets,
                onOffsetsChange = { state.readerOffsets = it },
            )
        },
    )
}

@Composable
private fun ProjectList(store: RemoteStore, state: StudioState, disabled: Boolean, back: () -> Unit, computer: () -> Unit) {
    val book by store.meetings.state.collectAsState()
    val connected = store.state.collectAsState().value.phase == Phase.Connected
    val projects = state.projects
    var refresh by remember { mutableIntStateOf(0) }
    var problem by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    LaunchedEffect(refresh, connected) {
        if (!connected && state.projects != null) {
            loading = false
            return@LaunchedEffect
        }
        loading = true
        val reply = store.library(LibraryQuery(filter = LibraryKind.Saved, search = ""))
        // The store answers a read that was given up as if the computer were away.
        ensureActive()
        when (reply) {
            is Outcome.Ok -> {
                state.projects = reply.value.projects
                problem = null
            }
            is Outcome.Failed -> problem = reply.message
        }
        loading = false
    }
    BackHandler(onBack = back)
    StayAtTop(state.projectScroll, joined = problem != null)
    val fontScale = LocalDensity.current.fontScale
    val onComputer: @Composable () -> Unit = {
        SButton(OPEN_ON_COMPUTER, computer, Modifier.fillMaxWidth(), variant = ButtonVariant.Ghost, enabled = !disabled)
    }
    ProjectColumn(
        header = {
            ProjectHeader("Projects", "Back to More", back, main = true, working = loading && projects != null) {
                IconAction(SovraIcons.Refresh, "Refresh projects", { refresh++ }, enabled = !disabled && !loading)
            }
        },
    ) { height ->
        val fixed = fixedParts(height, fontScale).top
        SearchBox(
            state.projectSearch,
            { if (it.codePointCount(0, it.length) <= 128 && it.none(Char::isISOControl)) state.projectSearch = it },
            "Search projects",
            Modifier.fillMaxWidth(),
        )
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = state.projectScroll, contentPadding = PaddingValues(bottom = Space.medium)) {
            val choices = matching(projects.orEmpty(), state.projectSearch)
            problem?.let { item(key = "problem") { Retry(it, disabled || loading) { refresh++ } } }
            if (projects == null) {
                if (loading) item(key = "waiting") { ProjectWaiting("Loading…") }
            } else if (choices.isEmpty()) item(key = "none") {
                ProjectHint(if (projects.isEmpty()) "Create a project on your computer, then refresh here." else "No matching projects.")
            }
            items(choices, key = { "project-${it.id}" }) { row ->
                val holdsDraft = book.unsaved && book.draft?.project == row.id
                ProjectRow(
                    row.name, if (holdsDraft) "Meeting not saved yet" else null, SovraIcons.Folder,
                    subtitleTone = TextTone.Warning, hint = "Open this project",
                ) { state.choose(row) }
            }
            if (!fixed) item(key = "computer") { onComputer() }
        }
        if (fixed) onComputer()
    }
}
