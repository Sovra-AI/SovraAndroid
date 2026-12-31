/*
 * One project: a single scrolling page of sections, and what is open from it. The page and the
 * open part stand side by side with room for both, and one over the other without. The column
 * beside a chat is the same page. What it shows and keeps is decided in ProjectItems.kt.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.data.NotebookState
import ai.sovra.remote.data.OpeningTask
import ai.sovra.remote.data.Phase
import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.data.TaskBook
import ai.sovra.remote.data.TaskBookState
import ai.sovra.remote.data.Tone
import ai.sovra.remote.protocol.BoardColumn
import ai.sovra.remote.protocol.LibraryProject
import ai.sovra.remote.protocol.matchChats
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp

/** What the rows, menus and buttons of a project do. */
private class ProjectActions(
    /** Opens a saved chat, or starts a new one for null. */
    val chat: (String?) -> Unit,
    val meeting: (id: String, overList: Boolean) -> Unit,
    /** Goes to the unsaved meeting, whichever project it belongs to. */
    val draft: () -> Unit,
    /** Opens a task, or a new one, from the page or from the board. */
    val task: (OpeningTask, overBoard: Boolean) -> Unit,
    val tick: (ListedTask) -> Unit,
    val run: (String) -> Unit,
    val stage: (String) -> Unit,
    val computer: () -> Unit,
    val refresh: () -> Unit,
)

/**
 * Two panes with bare space between them, or the one that is in front. Both keep their place when
 * the window changes. Side by side, the bird stands on the list.
 */
@Composable
internal fun ProjectPanes(split: Boolean, listWidth: Dp, open: Boolean, list: @Composable () -> Unit, detail: @Composable () -> Unit) {
    Row(Modifier.fillMaxSize()) {
        if (split || !open) Box((if (split) Modifier.width(listWidth) else Modifier.weight(1f)).fillMaxHeight()) { list() }
        if (split) Box(Modifier.width(PROJECT_GUTTER))
        if (split || open) Box(Modifier.weight(1f).fillMaxHeight()) {
            // One call for both cases: with two, what is open would start afresh when the phone folds.
            CompositionLocalProvider(LocalBird provides if (split) null else LocalBird.current, content = detail)
        }
    }
}

/**
 * @param back to the list of projects or to the chat, as [backLabel] says; null beside a chat, where there is none.
 * @param allChats beside a chat, the way to the chats outside this project.
 * @param toDraft shows the unsaved meeting in the notebook.
 */
@Composable
internal fun ProjectWorkspace(
    store: RemoteStore,
    project: LibraryProject,
    page: ProjectPageState,
    split: Boolean,
    listWidth: Dp,
    currentChatId: String?,
    disabled: Boolean,
    back: (() -> Unit)?,
    backLabel: String,
    allChats: (() -> Unit)?,
    chat: () -> Unit,
    computer: () -> Unit,
    run: (String) -> Unit,
    stage: (String) -> Unit,
    toDraft: () -> Unit,
) {
    val book by store.meetings.state.collectAsState()
    val connected = store.state.collectAsState().value.phase == Phase.Connected
    val tasks = remember(store, project.id) { store.tasks(project.id) }
    val todo by tasks.state.collectAsState()
    val showing = page.showing(book.draft?.id, todo)
    val own = book.list?.takeIf { it.project == project.id }

    LaunchedEffect(page, page.refresh, connected, currentChatId) {
        if (connected || page.chats == null) page.readChats { store.projectChats(it) }
    }
    LaunchedEffect(page, page.refresh, connected) {
        if (connected || !page.itemsComplete) page.readItems { store.library(it) }
    }
    LaunchedEffect(page, page.refresh, connected) {
        val now = store.meetings.state.value
        if (connected || now.list?.project != project.id) {
            store.meetings.reloadMeetings(project, shown = page.showing(now.draft?.id) == ProjectDetail.Meeting)
        }
    }
    // Asked last, as a computer too old for it may end the connection over it.
    LaunchedEffect(page, tasks, page.refresh, connected) { if (connected || !tasks.state.value.loaded) tasks.refresh() }
    // Another project's meeting that was shown here has been closed, or the notebook was put away.
    val needed = showing != ProjectDetail.Meeting && meetingsNeeded(book, project.id)
    LaunchedEffect(page, needed) {
        if (needed && meetingsNeeded(store.meetings.state.value, project.id)) store.meetings.showMeetings(project)
    }

    val ask = rememberDraftGate(store.meetings, toDraft)
    val openMeeting: (String, Boolean) -> Unit = { id, overList ->
        val now = store.meetings.state.value
        val draft = now.draft
        when {
            page.openingMeeting && page.meeting == id -> Unit
            // The notebook holds one meeting. The list says whose it is and leads there.
            now.otherDraft(project.id) -> page.openList(ProjectDetail.Meetings)
            draft != null && now.unsaved && (draft.id == id || id == NEW_MEETING && draft.revision == 0L) ->
                page.openMeeting(draft.id, overList, opening = false)
            else -> ask {
                page.openMeeting(id, overList, opening = true)
                store.launch {
                    store.meetings.openMeeting(project, id) { page.meeting == id && page.openingMeeting }
                    page.meetingArrived(id, store.meetings.state.value)
                }
            }
        }
    }
    val openTask: (OpeningTask, Boolean) -> Unit = { wanted, overBoard ->
        if (tasks.begin(wanted)) page.openTask(overBoard)
        else if (tasks.state.value.holdsUnsavedTask) page.askedTask = wanted to overBoard
    }
    page.askedTask?.let { (wanted, overBoard) ->
        DiscardDialog(
            "Another task in this project has words you have not saved.", busy = todo.savingTask,
            dismiss = { page.askedTask = null },
            keep = {
                page.askedTask = null
                page.openTask(overBoard)
            },
            discard = {
                page.askedTask = null
                tasks.discardTask()
                openTask(wanted, overBoard)
            },
        )
    }
    val actions = ProjectActions(
        chat = { id ->
            if (!page.openingChat && !disabled) {
                page.openingChat = true
                store.launch {
                    try {
                        if (store.openProjectChat(project.id, id)) chat()
                    } finally {
                        page.openingChat = false
                    }
                }
            }
        },
        meeting = openMeeting,
        draft = toDraft,
        task = openTask,
        tick = { task -> page.tick(task) { key, column -> tasks.move(key.board, key.id, column) } },
        run = run,
        stage = stage,
        computer = computer,
        refresh = {
            page.notice = null
            page.refresh++
        },
    )

    // The reader and whatever is written in answer Back themselves, as they may have to ask first.
    val asksItself = showing == ProjectDetail.Work || showing == ProjectDetail.Task || showing == ProjectDetail.BoardName ||
        showing == ProjectDetail.Meeting && !page.openingMeeting && page.meetingProblem == null
    BackHandler(enabled = !asksItself && (showing != ProjectDetail.Page || back != null)) {
        if (showing == ProjectDetail.Page) back?.invoke() else page.close(showing)
    }

    val otherDraft = book.otherDraft(project.id)
    val meetings = PagePart(
        own != null,
        if (book.draft != null) book.listProblem.takeIf { !otherDraft } else book.error.takeIf { !book.busy && page.meetingProblem == null },
    )
    val parts = listOf(
        PagePart(page.chats != null, page.chatsProblem),
        PagePart(page.items != null, page.itemsProblem),
        meetings,
    ) + if (todo.offered == false) emptyList() else listOf(PagePart(todo.loaded, todo.listProblem))
    val now = rememberNow(60_000)
    val lines = projectLines(
        chats = page.chats, chatsFailed = page.chatsProblem != null, openChat = currentChatId,
        items = page.items, itemsFailed = page.itemsProblem != null,
        meetings = own?.meetings, meetingsFailed = meetings.problem != null,
        ownDraft = book.ownDraft(project.id), editing = book.draft?.id.takeIf { book.ownDraft(project.id) != null },
        otherDraft = otherDraft, saidAbove = nothingRead(parts),
        tasks = remember(todo, page.ticked, now) { tasksOnPage(todo, page.ticked.keys) },
    )
    val problem = pageProblem(parts)
    val meeting = hiddenMeeting(book, project.id, onScreen = showing == ProjectDetail.Meeting)
    // What was done is said where it was done, and not again on the page the person goes to next.
    var before by remember(page) { mutableStateOf(showing) }
    LaunchedEffect(tasks, showing) {
        if (before != showing && (before == ProjectDetail.Page || before == ProjectDetail.Tasks)) tasks.dismissNotice()
        before = showing
    }
    // What is being written says itself how its save went, beside the button.
    val said = if (showing == ProjectDetail.Task || showing == ProjectDetail.BoardName) null else taskWords(todo)
    val notices: @Composable (Boolean) -> Unit = { inList ->
        ProjectNotices(
            page, problem, meeting, said, disabled, actions, inList,
            closeMeeting = { store.meetings.reloadMeetings(project, shown = false) },
            closeTasks = {
                tasks.dismissNotice()
                tasks.dismissProblem()
            },
        )
    }

    ProjectPanes(
        split, listWidth, open = showing != ProjectDetail.Page,
        list = {
            Readable(Modifier.fillMaxHeight()) {
                ProjectOverview(
                    project, page, lines, book, todo, showing, now, disabled, back, backLabel, allChats,
                    said = listOfNotNull(problem, page.notice?.text, meeting?.text, said?.text), notices, actions,
                )
            }
        },
        // Beside the page, the page says it.
        detail = { ProjectOpenPart(store, project, page, book, tasks, todo, showing, split, currentChatId, disabled, actions) { if (!split) notices(false) } },
    )
}

/**
 * What just happened in the project, or went wrong, wherever the person is in it. It stands under
 * the way back and the title of the page, never over them.
 *
 * @param inList it scrolls with the page, as high as it is. Standing still, it leaves room for the
 *   page: long words scroll then, and the button under them stays in sight.
 */
@Composable
private fun ProjectNotices(
    page: ProjectPageState,
    problem: String?,
    meeting: MeetingWords?,
    tasks: TaskWords?,
    disabled: Boolean,
    actions: ProjectActions,
    inList: Boolean,
    closeMeeting: () -> Unit,
    closeTasks: () -> Unit,
) {
    val opening = page.openingChat && !inList
    if (!opening && problem == null && page.notice == null && meeting == null && tasks == null) return
    Column(if (inList) Modifier.padding(bottom = Space.small) else Modifier.atMostHalf(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        val each = if (inList) Modifier else Modifier.weight(1f, fill = false)
        if (opening) ProjectWaiting(OPENING_CHAT)
        if (problem != null) ProjectNote(
            Tone.Danger, problem, each, scrolls = !inList,
            action = "Try again", enabled = !disabled && !page.reading, onAction = actions.refresh,
        )
        page.notice?.let { ProjectNote(it.tone, it.text, each, scrolls = !inList, onDismiss = { page.notice = null }) }
        if (meeting != null) ProjectNote(
            meeting.tone, meeting.text, each, scrolls = !inList,
            action = if (meeting.opens) "Go to the meeting" else null,
            onDismiss = if (meeting.opens) null else closeMeeting,
            onAction = actions.draft,
        )
        if (tasks != null) ProjectNote(
            tasks.tone, tasks.text, each, scrolls = !inList,
            action = "Refresh".takeIf { tasks.refreshes }, enabled = !disabled && !page.reading,
            onDismiss = closeTasks.takeIf { !tasks.refreshes }, onAction = actions.refresh,
        )
    }
}

private const val OPENING_CHAT = "Opening chat…"

/** What is said above a page takes at most half of the height, so that it never covers the page itself. */
private fun Modifier.atMostHalf(): Modifier = layout { measurable, room ->
    val words = measurable.measure(if (room.hasBoundedHeight) room.copy(minHeight = 0, maxHeight = room.maxHeight / 2) else room)
    layout(words.width, words.height) { words.place(0, 0) }
}

@Composable
private fun ProjectOverview(
    project: LibraryProject,
    page: ProjectPageState,
    lines: List<PageLine>,
    book: NotebookState,
    todo: TaskBookState,
    showing: ProjectDetail,
    now: Long,
    disabled: Boolean,
    back: (() -> Unit)?,
    backLabel: String,
    allChats: (() -> Unit)?,
    said: List<String>,
    notices: @Composable (inList: Boolean) -> Unit,
    actions: ProjectActions,
) {
    val header: @Composable () -> Unit = {
        ProjectHeader(
            project.name, back = if (back == null) null else backLabel, onBack = { back?.invoke() },
            working = page.reading && page.chats != null || todo.saving, main = true,
        ) {
            MenuButton(
                SovraIcons.Add, "Add",
                listOf(
                    MenuChoice("New chat", enabled = !disabled && !page.openingChat) { actions.chat(null) },
                    MenuChoice("Meeting notes") { actions.meeting(NEW_MEETING, false) },
                    // On an older computer the chat still takes one.
                    if (todo.loaded) MenuChoice("A task", enabled = !disabled) { actions.task(OpeningTask.New(BoardColumn.ToDo), false) }
                    else MenuChoice("A task", enabled = !disabled) { actions.stage(TASK_DRAFT) },
                    MenuChoice("A note", enabled = !disabled) { actions.stage(NOTE_DRAFT) },
                    MenuChoice("Files or a folder", "Opens on your computer", enabled = !disabled) { actions.computer() },
                ),
            )
            MenuButton(
                ProjectIcons.Dots, "More choices",
                listOf(
                    MenuChoice("Refresh", enabled = !disabled) { actions.refresh() },
                    MenuChoice(OPEN_ON_COMPUTER, "Rename, share, instructions, delete", enabled = !disabled) { actions.computer() },
                ),
            )
        }
    }
    LaunchedEffect(page) {
        page.scroll.interactionSource.interactions.collect { if (it is DragInteraction.Start) page.jump = null }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val fixed = fixedParts(maxHeight, LocalDensity.current.fontScale)
        val still = newsStays(maxHeight, LocalDensity.current.fontScale)
        val inList = !still && said.isNotEmpty()
        val before = listOf(!fixed.top, inList, allChats != null).count { it }

        StayAtTop(page.scroll, joined = !fixed.top && page.jump == null)
        // In the list it would be missed by whoever has scrolled on, but only the first time it is said.
        LaunchedEffect(page, said, still, page.jump == null) {
            if (page.jump == null && page.news(said) && !still) page.scroll.scrollToItem(0)
        }
        // Brought to the section another screen asked for, and again when rows arrive above it.
        // The person's own scrolling ends that.
        LaunchedEffect(page, page.jump, lines) {
            val section = page.jump ?: return@LaunchedEffect
            val at = lines.indexOfFirst { it is PageLine.Title && it.section == section }
            page.scroll.scrollToItem(if (at <= 0) 0 else at + before)
            if (lines.none { it is PageLine.Loading }) page.jump = null
        }

        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
            if (fixed.top) header()
            if (still) notices(false)
            // Above the button the words fade out, as they do beside what floats in Chat.
            val fades = if (fixed.bottom) Modifier.underGlass(fadeBottom = { Space.compact }) else Modifier
            LazyColumn(Modifier.weight(1f).fillMaxWidth().then(fades), state = page.scroll, contentPadding = PaddingValues(bottom = Space.medium)) {
                if (!fixed.top) item(key = "header") { header() }
                if (inList) item(key = "notices") { notices(true) }
                if (allChats != null) item(key = "all-chats") {
                    SButton("All chats", allChats, compact = true, variant = ButtonVariant.Ghost, hint = "Shows the chats outside this project too")
                }
                items(lines, key = { it.key }, contentType = { it::class }) { line ->
                    ProjectLine(line, page, book, todo, showing, now, disabled, actions)
                }
                if (!fixed.bottom) item(key = "ask") { AskAboutProject(page, disabled, actions) }
            }
            if (!still && page.openingChat) ProjectWaiting(OPENING_CHAT)
            if (fixed.bottom) AskAboutProject(page, disabled, actions)
        }
    }
}

/** The one main button of a project, always in reach. */
@Composable
private fun AskAboutProject(page: ProjectPageState, disabled: Boolean, actions: ProjectActions) = SButton(
    "Ask about this project", { actions.chat(null) }, Modifier.fillMaxWidth(), ButtonVariant.Primary,
    enabled = !disabled && !page.openingChat, hint = "Starts a new chat in this project",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProjectLine(
    line: PageLine,
    page: ProjectPageState,
    book: NotebookState,
    todo: TaskBookState,
    showing: ProjectDetail,
    now: Long,
    disabled: Boolean,
    actions: ProjectActions,
) {
    when (line) {
        is PageLine.Title -> ProjectSectionTitle(line.section.title, line.all, line.says) {
            when (line.section) {
                ProjectSection.Chats -> page.openList(ProjectDetail.Chats)
                ProjectSection.Meetings -> page.openList(ProjectDetail.Meetings)
                ProjectSection.Artifacts -> page.openLibrary(null)
                ProjectSection.Tasks -> page.openList(ProjectDetail.Tasks)
                ProjectSection.Files, ProjectSection.Ask -> Unit
            }
        }
        is PageLine.Chat -> ProjectRow(
            line.chat.title.ifBlank { "New chat" }, chatLine(line.chat, line.open, now), SovraIcons.Chat,
            selected = line.open, enabled = !disabled && !page.openingChat, hint = "Open this project chat",
        ) { actions.chat(line.chat.id) }
        is PageLine.Work -> {
            val item = line.work.item
            ProjectRow(
                item.title.ifBlank { item.kind.label }, workLine(item, now), kindIcon(item.kind),
                selected = showing == ProjectDetail.Work && page.work?.item?.key == item.key, hint = "Read in Sovra",
            ) { page.openWork(line.work, overList = false) }
        }
        is PageLine.Meeting -> ProjectRow(
            line.meeting.title, meetingLine(line.meeting, now), SovraIcons.Calendar,
            selected = showing == ProjectDetail.Meeting && page.meeting == line.meeting.id, enabled = !disabled, hint = "Open these meeting notes",
        ) { actions.meeting(line.meeting.id, false) }
        is PageLine.OwnDraft -> ProjectRow(
            line.title, "Not saved yet", SovraIcons.Compose,
            selected = showing == ProjectDetail.Meeting && page.meeting == book.draft?.id, hint = "Go back to what you were writing",
            subtitleTone = TextTone.Warning, onClick = actions.draft,
        )
        is PageLine.Task -> TaskRow(
            line.task.card.title, line.task.detail, line.task.done, ready = !disabled && todo.ready,
            selected = showing == ProjectDetail.Task && todo.task?.saved?.id == line.task.card.id, struck = line.task.done,
            tick = { actions.tick(line.task) }, open = { actions.task(OpeningTask.Saved(line.task.card.id), false) },
        )
        is PageLine.OwnTask -> ProjectRow(
            line.title, "Not saved yet", SovraIcons.Compose, selected = showing == ProjectDetail.Task,
            hint = "Go back to what you were writing", subtitleTone = TextTone.Warning,
        ) { page.openTask(overBoard = false) }
        is PageLine.NoTasks -> Column {
            ProjectHint(if (line.allDone) "Everything on the board is done." else NO_TASKS)
            SButton(
                "Add a task", { actions.task(OpeningTask.New(BoardColumn.ToDo), false) }, compact = true, variant = ButtonVariant.Ghost,
                enabled = !disabled && todo.ready,
            )
        }
        is PageLine.Question -> ProjectRow(
            line.question.label, "Sovra answers in the chat", questionIcon(line.question),
            enabled = !disabled, hint = "Opens the project chat and asks for you",
        ) { actions.run(line.question.command) }
        is PageLine.Kinds -> FlowRow(Modifier.fillMaxWidth()) {
            line.kinds.forEach { kind ->
                SButton("All ${kind.label.lowercase()}", { page.openLibrary(kind) }, compact = true, variant = ButtonVariant.Ghost)
            }
        }
        is PageLine.Empty -> Column {
            ProjectHint(
                when (line.section) {
                    ProjectSection.Chats -> "No chats yet."
                    ProjectSection.Files -> "Nothing added yet. Add files on your computer."
                    ProjectSection.Meetings -> "Take notes and turn follow-ups into tasks."
                    ProjectSection.Artifacts -> "Saved replies and recordings appear here."
                    ProjectSection.Tasks, ProjectSection.Ask -> ""
                },
            )
            if (line.section == ProjectSection.Meetings) {
                SButton("New meeting", { actions.meeting(NEW_MEETING, false) }, compact = true, variant = ButtonVariant.Ghost)
            }
            if (line.section == ProjectSection.Files) {
                SButton(OPEN_ON_COMPUTER, actions.computer, compact = true, variant = ButtonVariant.Ghost, enabled = !disabled)
            }
        }
        is PageLine.Loading -> ProjectWaiting("Loading…")
        is PageLine.Failed -> {
            val why = when (line.section) {
                ProjectSection.Chats -> page.chatsProblem
                ProjectSection.Files, ProjectSection.Artifacts -> page.itemsProblem ?: page.items?.problem
                ProjectSection.Meetings -> book.listProblem ?: book.error
                ProjectSection.Tasks -> todo.listProblem
                ProjectSection.Ask -> null
            }
            if (line.saidAbove || why == null) ProjectHint("Not loaded yet.") else Retry(why, disabled || page.reading, actions.refresh)
        }
        is PageLine.Told -> ProjectNote(Tone.Warning, line.words)
        PageLine.OtherDraft -> ProjectNote(
            Tone.Warning, otherDraftWords(book.shownProject), action = "Go to ${book.shownProject}", onAction = actions.draft,
        )
    }
}

private fun questionIcon(question: ProjectQuestion): ImageVector = when (question.command) {
    "Show board" -> ProjectIcons.Tasks
    "List reminders" -> SovraIcons.Bell
    "Show sources" -> SovraIcons.Folder
    "Show notes" -> ProjectIcons.Note
    "Show recordings" -> SovraIcons.Mic
    else -> SovraIcons.Question
}

// ---------------------------------------------------------------------------------------
// What is open from the page
// ---------------------------------------------------------------------------------------

/**
 * A full list, an item or a meeting: over the page on a phone, beside it on a wide screen.
 *
 * @param notices what is said under the title of each.
 */
@Composable
private fun ProjectOpenPart(
    store: RemoteStore,
    project: LibraryProject,
    page: ProjectPageState,
    book: NotebookState,
    tasks: TaskBook,
    todo: TaskBookState,
    showing: ProjectDetail,
    split: Boolean,
    currentChatId: String?,
    disabled: Boolean,
    actions: ProjectActions,
    notices: @Composable () -> Unit,
) {
    val back = if (split) "Close" else "Back to ${project.name}"
    val icon = if (split) SovraIcons.Close else SovraIcons.Back
    val close = { page.close(showing) }
    when (showing) {
        ProjectDetail.Page -> Quiet("Choose something in ${project.name} to see it here.", title = "Nothing open yet")
        ProjectDetail.Chats -> Readable(Modifier.fillMaxHeight()) {
            ProjectChats(page, currentChatId, disabled, back, icon, close, actions, main = !split, notices)
        }
        // The browser measures its own space, so it gets all there is.
        ProjectDetail.Library -> ProjectColumn(header = {
            ProjectHeader(page.filter?.label ?: "Artifacts", back, close, icon)
            notices()
        }) {
            LibraryBrowser(
                store = store,
                project = project.id,
                search = page.librarySearch,
                onSearchChange = { page.librarySearch = it },
                filter = page.filter,
                onFilterChange = { page.filter = it },
                scope = null,
                onScopeChange = {},
                selectedKey = null,
                refresh = page.refresh,
                onRefresh = actions.refresh,
                // Said above, where it also shows on the project's other parts.
                confirmation = null,
                onDismissConfirmation = {},
                disabled = disabled,
                computer = actions.computer,
                onProjectsLoaded = { page.projects = it },
                onSelect = { page.openWork(it, overList = true) },
            )
        }
        ProjectDetail.Meetings -> Readable(Modifier.fillMaxHeight()) {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                ProjectHeader("Meetings", back, close, icon, working = book.busy && book.list?.project == project.id) {
                    IconAction(SovraIcons.Refresh, "Refresh meetings", actions.refresh, enabled = !disabled && !book.busy)
                }
                notices()
                if (book.otherDraft(project.id)) ProjectNote(
                    Tone.Warning,
                    "${otherDraftWords(book.shownProject)} Save or discard it before opening meetings for ${project.name}.",
                    action = "Go to ${book.shownProject}", onAction = actions.draft,
                ) else MeetingRows(
                    list = book.list?.takeIf { it.project == project.id },
                    busy = book.busy,
                    connected = !disabled,
                    // Without a list the reason belongs here. With one it stands above, over the rows that are left.
                    problem = if (book.draft != null) book.listProblem else book.error.takeIf { book.list?.project != project.id },
                    retry = actions.refresh,
                    scroll = page.meetingScroll,
                    main = !split,
                    create = { actions.meeting(NEW_MEETING, true) },
                    open = { actions.meeting(it, true) },
                    unsaved = book.ownDraft(project.id),
                    editing = book.draft?.id,
                    toUnsaved = { book.draft?.let { page.openMeeting(it.id, overList = true, opening = false) } },
                )
            }
        }
        ProjectDetail.Tasks -> ProjectTasks(
            tasks, todo, page, connected = !disabled, back, icon, close,
            TaskWays(
                task = { actions.task(it, true) },
                name = {
                    tasks.beginName(it)
                    page.openBoardName()
                },
            ),
            notices,
        )
        ProjectDetail.Task -> Readable(Modifier.fillMaxHeight()) {
            val board = page.overBoard
            TaskEditor(tasks, todo, connected = !disabled, if (board) BACK_TO_BOARD else back, if (board) SovraIcons.Back else icon, close, notices)
        }
        ProjectDetail.BoardName -> Readable(Modifier.fillMaxHeight()) {
            BoardNameForm(tasks, todo, connected = !disabled, BACK_TO_BOARD, SovraIcons.Back, close, notices)
        }
        ProjectDetail.Work -> page.work?.let { work ->
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                Box(Modifier.weight(1f)) {
                    WorkReader(
                        store = store,
                        selected = work,
                        projects = page.projects,
                        disabled = disabled,
                        close = close,
                        changed = { page.changed(work.item, it) },
                        embedded = split,
                        savedOffsets = page.readerOffsets,
                        onOffsetsChange = { page.readerOffsets = it },
                        // An item chosen in the full list goes back to that list.
                        backLabel = if (page.list == ProjectDetail.Library) "Back to ${(page.filter?.label ?: "Artifacts").lowercase()}" else back,
                    )
                }
                // The reader's title is its own, so this stands under all of it.
                notices()
            }
        }
        ProjectDetail.Meeting -> Readable(Modifier.fillMaxHeight()) {
            val backWords = if (page.meetingFromList && !split) "Back to meetings" else back
            val problem = page.meetingProblem
            val asked = page.meeting
            if (page.openingMeeting || problem != null) {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                    ProjectHeader(if (asked == NEW_MEETING) "New meeting" else "Meeting", backWords, close, icon)
                    notices()
                    if (problem == null) ProjectWaiting("Opening meeting…")
                    else Retry(problem, disabled) { if (asked != null) actions.meeting(asked, page.meetingFromList) }
                }
            } else {
                MeetingEditor(
                    store.meetings, book, connected = !disabled, back = backWords, backIcon = icon, notices = notices,
                    // The words stay in the notebook. A row of this page and one of More lead back to them.
                    later = {
                        page.closeMeeting()
                        store.meetings.putAway()
                    },
                    onClosed = {
                        page.closeMeeting()
                        store.meetings.reloadMeetings(project, shown = false)
                    },
                )
            }
        }
    }
}

private const val BACK_TO_BOARD = "Back to the board"

/** All of the project's chats that the computer sent, with a search over them. */
@Composable
private fun ProjectChats(
    page: ProjectPageState,
    currentChatId: String?,
    disabled: Boolean,
    back: String,
    backIcon: ImageVector,
    close: () -> Unit,
    actions: ProjectActions,
    main: Boolean,
    notices: @Composable () -> Unit,
) {
    val list = page.chats
    val fontScale = LocalDensity.current.fontScale
    ProjectColumn(
        header = {
            ProjectHeader("Chats", back, close, backIcon, working = page.reading && list != null) {
                IconAction(SovraIcons.Refresh, "Refresh project chats", actions.refresh, enabled = !disabled && !page.reading)
            }
            notices()
        },
    ) { height ->
        // The search box is above the rows already. With little height left, they get the button's place.
        val fixed = fixedParts(height, fontScale).top
        SearchBox(page.chatSearch, { page.chatSearch = it }, "Search project chats", Modifier.fillMaxWidth())
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = page.chatScroll, contentPadding = PaddingValues(bottom = Space.medium)) {
            val problem = page.chatsProblem
            if (list == null) item(key = "waiting") {
                if (problem != null) Retry(problem, disabled || page.reading, actions.refresh) else ProjectWaiting("Loading chats…")
            } else {
                val found = matchChats(list.chats, page.chatSearch).distinctBy { it.id }
                if (found.isEmpty()) item(key = "none") { ProjectHint(if (list.chats.isEmpty()) "No chats yet." else "No matching chats.") }
                items(found, key = { "chat-${it.id}" }) { chat ->
                    val open = chat.id == (currentChatId ?: list.open)
                    ProjectRow(
                        chat.title.ifBlank { "New chat" },
                        listOfNotNull("Pinned".takeIf { chat.pinned }, "Open now".takeIf { open }, chat.preview.ifBlank { null }).joinToString(" · "),
                        SovraIcons.Chat, selected = open, enabled = !disabled && !page.openingChat, hint = "Open this project chat",
                    ) { actions.chat(chat.id) }
                }
                if (list.total > list.chats.size) item(key = "older") {
                    ProjectHint("Search covers the latest ${list.chats.size} project chats. Older chats are on your computer.")
                }
            }
            if (main && !fixed) item(key = "ask") { AskAboutProject(page, disabled, actions) }
        }
        if (main && fixed) AskAboutProject(page, disabled, actions)
    }
}
