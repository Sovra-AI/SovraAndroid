/*
 * Code on the phone: the conversation with the helper in the open project, and round it the parts
 * of that project, each in a file of its own (`Code*.kt`). Everything mirrors what the computer
 * shows, read by `codeScreen`; every button presses the computer's own.
 *
 * On a phone one part has the page and a single row floats over it. In a wide window a part opens
 * beside the conversation. Which part is open, what is typed, what is unfolded and how far was read
 * stay when the window turns, folds or gets another size, and nothing is pressed again for it.
 */
package ai.sovra.remote.ui

import ai.sovra.remote.data.CodeVisits
import ai.sovra.remote.data.Notice
import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.data.Tone
import ai.sovra.remote.protocol.CodeAsk
import ai.sovra.remote.protocol.CodeEntry
import ai.sovra.remote.protocol.CodeFolderDraft
import ai.sovra.remote.protocol.CodeGitPage
import ai.sovra.remote.protocol.CodeOpenProject
import ai.sovra.remote.protocol.CodeScreen
import ai.sovra.remote.protocol.CodeWayBack
import ai.sovra.remote.protocol.ErrorCode
import ai.sovra.remote.protocol.GOING_BACK
import ai.sovra.remote.protocol.GitAction
import ai.sovra.remote.protocol.GitOperation
import ai.sovra.remote.protocol.InspectResult
import ai.sovra.remote.protocol.NOT_BACK
import ai.sovra.remote.protocol.Outcome
import ai.sovra.remote.protocol.PLACE_FIRST
import ai.sovra.remote.protocol.RemoteClient
import ai.sovra.remote.protocol.UiElement
import ai.sovra.remote.protocol.closeCodeConnect
import ai.sovra.remote.protocol.closeCodeMore
import ai.sovra.remote.protocol.closeCodeReview
import ai.sovra.remote.protocol.codeElsewhere
import ai.sovra.remote.protocol.codeGitPage
import ai.sovra.remote.protocol.codeInstead
import ai.sovra.remote.protocol.codeModelChoices
import ai.sovra.remote.protocol.codeMore
import ai.sovra.remote.protocol.codeOpenProject
import ai.sovra.remote.protocol.codeScreen
import ai.sovra.remote.protocol.comesBack
import ai.sovra.remote.protocol.covered
import ai.sovra.remote.protocol.hasProject
import ai.sovra.remote.protocol.keepsPrivate
import ai.sovra.remote.protocol.offersConnect
import ai.sovra.remote.protocol.offersFiles
import ai.sovra.remote.protocol.offersMore
import ai.sovra.remote.protocol.offersReview
import ai.sovra.remote.protocol.ok
import ai.sovra.remote.protocol.openCodeConnect
import ai.sovra.remote.protocol.openCodeFolder
import ai.sovra.remote.protocol.openCodeGitMap
import ai.sovra.remote.protocol.openCodeMore
import ai.sovra.remote.protocol.openCodePage
import ai.sovra.remote.protocol.openCodeProject
import ai.sovra.remote.protocol.openCodeReview
import ai.sovra.remote.protocol.pressInCode
import ai.sovra.remote.protocol.projectAt
import ai.sovra.remote.protocol.projectNamed
import ai.sovra.remote.protocol.ref
import ai.sovra.remote.protocol.renameCodeSession
import ai.sovra.remote.protocol.showCodeConversation
import ai.sovra.remote.protocol.showCodeFiles
import ai.sovra.remote.protocol.showCodeProjects
import ai.sovra.remote.protocol.showCodeStart
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

enum class CodePane { Talk, Projects, Files, File, Review, Git, Terminal, Live, More, Connect }

/** How far one way counts as reading on, as in Chat. */
private val READING_ON = 12.dp

/** The row on top, until it has been measured. */
private val ROW_ROOM = Space.small + Layout.control + Layout.glassGap

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CodePanel(
    store: RemoteStore,
    snapshot: InspectResult,
    live: Boolean,
    onScroll: (UiElement, Int) -> Unit,
    /** Test and gallery hook: which part opens first. */
    startPane: CodePane = CodePane.Talk,
    /** Which session the open conversation belongs to ("Session 2 · Fix login · Claude"), when the computer's list holds it. */
    agent: String? = null,
    /** The open agent's own name, for More when the computer does not say it there. */
    agentTitle: String? = null,
    /** Shows the sessions of the project in this folder here, or all of them. */
    onProjectAgents: ((String?) -> Unit)? = null,
    /** What the person asked of Code. The computer's page is turned only for that. */
    visits: CodeVisits = remember { CodeVisits.first() },
    /** On a phone: the bird and the words that share the floating row, and the status bar the page runs under. */
    over: OverCode? = null,
) {
    val state by store.state.collectAsState()
    val agents by store.agents.state.collectAsState()
    val board = agents.board
    val currentAgent = board?.agents?.firstOrNull { it.id == snapshot.codeSession }
    val code = remember(snapshot) { codeScreen(snapshot) }
    var pane by rememberSaveable { mutableStateOf(startPane) }
    var everything by rememberSaveable { mutableStateOf(false) }
    val go: (CodePane) -> Unit = {
        pane = it
        visits.came()
    }
    // The project whose Git shows. The page stays, and a review on it too, when the computer stops saying which one is open.
    var lastGit by rememberSaveable { mutableStateOf<String?>(null) }
    // The computer shows something private, and nothing of its window can be seen or pressed from here.
    val closed = live && keepsPrivate(state.detail)
    val busy = !live || closed || state.working
    val press: (UiElement) -> Unit = { element -> store.launch { store.perform { pressInCode(it, element.ref()) } } }
    val density = LocalDensity.current
    val top = remember(snapshot.codeSession) { ChatTopState(with(density) { READING_ON.toPx() }) }
    val inset = over?.inset ?: 0.dp
    var rowRoom by remember { mutableStateOf(inset + ROW_ROOM) }
    val topRoom = maxOf(inset, rowRoom)

    // Opening Code here shows it on the computer. When somebody there goes to another tab while Code is
    // in view here, it is shown there again: the one page that the phone turns without being asked.
    var opened by remember { mutableStateOf(false) }
    var cameUp by remember { mutableStateOf(false) }
    var outputReload by remember { mutableIntStateOf(0) }
    var arrived by rememberSaveable { mutableIntStateOf(visits.arrivals) }
    LaunchedEffect(visits.arrivals) {
        if (visits.arrivals == arrived) return@LaunchedEffect
        arrived = visits.arrivals
        pane = CodePane.Talk
    }
    LaunchedEffect(code == null, live, closed, state.working, visits.now.asks) {
        if (code != null) {
            opened = false
            cameUp = true
            return@LaunchedEffect
        }
        if (!live || state.working || opened) return@LaunchedEffect
        if (closed || visits.now.due(System.currentTimeMillis()) == null) visits.now = visits.now.answered()
        if (closed || (visits.now.asked == null && !cameUp)) return@LaunchedEffect
        opened = true
        store.perform { openCodePage(it) }
    }
    val hidden = with(LocalDensity.current) { (over?.barRoom?.invoke() ?: 0).toDp() }
    if (code == null) return Box(Modifier.fillMaxSize()) {
        PullToUpdate({ store.pullScreen() }, Modifier.fillMaxSize(), topRoom) {
            val where = Modifier.padding(top = topRoom, bottom = clearOf(hidden))
            val asked = visits.now.asked != null || cameUp
            if (closed) ComputerIsClosed(where) { store.launch { store.pullScreen() } }
            else CodeWaiting(
                when {
                    !asked -> "Your computer is showing another page of Sovra."
                    opened && !state.working -> "Code did not open on your computer. Make sure Sovra’s main window is open there."
                    else -> "Opening Code on your computer…"
                },
                where, spinning = asked && (!opened || state.working),
            ) {
                if (!asked || opened && !state.working) SButton(if (asked) "Try again" else "Show Code there", {
                    opened = false
                    visits.came()
                }, variant = ButtonVariant.Primary, pill = true, enabled = !busy)
            }
        }
        if (over != null) CodeTop(over, top, stay = true, buttons = true, onRoom = { rowRoom = it }, row = {}) {}
    }

    // The computer goes on naming the session that was open when another project was chosen there, so
    // while it does, nothing leads back to it by itself.
    val now = visits.look(snapshot, code)
    LaunchedEffect(now) { visits.now = visits.look(snapshot, code) }
    val left = now.left
    LaunchedEffect(code.conversation == null && code.start == null) { if (code.conversation != null || code.start != null) visits.failed = null }
    val openSession = snapshot.codeSession.takeIf { left == null }
    val open = codeOpenProject(code, board, openSession) ?: left?.project?.let { name ->
        (board?.projects?.firstOrNull { it.folder == left.folder } ?: board?.projectNamed(name))?.let { CodeOpenProject(it.name, it.folder) } ?: CodeOpenProject(name)
    }

    val git by store.agents.git.state.collectAsState()
    var otherGit by rememberOwned<String?>(snapshot.codeSession) { null }
    val gitPage = codeGitPage(board, tooOld = agents.agentsTooOld || (board == null && agents.problem != null), open)
    fun known(folder: String?) = folder?.takeIf { board?.projects?.any { project -> project.folder == it } == true }
    val gitFolder = when (gitPage) {
        is CodeGitPage.Own -> known(otherGit) ?: gitPage.folder
        is CodeGitPage.Choose -> known(otherGit) ?: known(lastGit)
        CodeGitPage.Mirror, CodeGitPage.NotKnown -> null
    }
    LaunchedEffect(pane, gitFolder) { if (pane != CodePane.Git) lastGit = null else if (gitFolder != null) lastGit = gitFolder }
    val gitReview = gitFolder?.let(git::mergeUnderReview)

    val inMore = remember { mutableStateOf(InMore()) }

    // Another page has the computer's window, and the parts of the project are reached from the conversation.
    val comes = comesBack(code, openSession, now)
    // All but the files show only beside the conversation, or in its place.
    val covered = comes || (code.covered && !openSession.isNullOrBlank())
    val away = when (pane) {
        CodePane.Files -> comes && code.files == null
        CodePane.Review -> covered && code.review == null
        CodePane.More -> covered && code.more == null
        CodePane.Connect -> covered && code.whereRuns == null
        CodePane.Terminal -> covered && code.terminal == null
        CodePane.Live -> covered && code.liveOutput == null
        else -> false
    }

    /**
     * What it takes to bring the part that is open here to the front on the computer. Null when it
     * is there, and when the computer does not offer it: then its page here says so.
     */
    fun wayFor(ask: CodeAsk): (suspend (RemoteClient, CodeWayBack) -> Outcome<InspectResult>)? {
        val opens = ask is CodeAsk.Opened
        val stays = left != null && !opens
        val talk: suspend (RemoteClient, CodeWayBack) -> Outcome<InspectResult> = { client, back -> showCodeConversation(client, stays, back) }
        return when (pane) {
            CodePane.Talk -> talk.takeIf { opens || (code.conversation == null && (code.start == null || comes)) }
            CodePane.Projects -> if (code.projects == null) ({ client, _ -> showCodeProjects(client) }) else null
            CodePane.Files -> if (code.files == null && offersFiles(code, comes)) ::showCodeFiles else null
            CodePane.File -> null
            CodePane.Review -> if (code.review == null && offersReview(code, comes)) ::openCodeReview else null
            CodePane.Git -> if (gitPage == CodeGitPage.Mirror && code.gitMap == null && code.bar.git != null) ({ client, _ -> openCodeGitMap(client) }) else null
            // Nothing is pressed for them when the session is in front already.
            CodePane.Terminal -> talk.takeIf { away }
            // The page can be under what covers the conversation.
            CodePane.Live -> if (away) ({ client, back -> showCodeConversation(client, stays, back) { !opens && it.liveOutput != null } }) else null
            CodePane.More -> if (code.more == null && offersMore(code, comes)) ::openCodeMore else null
            CodePane.Connect -> if (code.whereRuns == null && offersConnect(code, comes)) ::openCodeConnect else null
        }
    }

    // The connection went on the way there. It goes on when the connection is back, which can be at once.
    var cut by remember { mutableStateOf(false) }
    LaunchedEffect(cut) {
        if (cut) delay(1_000)
        cut = false
    }

    /** It goes on in the store, also when the person leaves Code meanwhile. */
    fun walk(ask: CodeAsk) {
        val number = visits.now.asks
        val way = wayFor(ask)
        if (way == null) {
            visits.now = visits.now.answered(ask, number)
            return
        }
        visits.goes(ask)
        store.launch {
            val back = CodeWayBack(ask, visits.now.startedFor) { visits.now = visits.now.copy(startedFor = it) }
            var came: Outcome<InspectResult>? = null
            try {
                // Its page here says it when the conversation does not come, with the button that tries again.
                // That a new project needs its place first is no failure either.
                store.perform { client -> way(client, back).also { came = it }.let { if (it is Outcome.Failed && (it.message == NOT_BACK || back.placeFirst)) ok(Unit) else it } }
            } finally {
                val end = came
                if (end == null || (end is Outcome.Failed && end.code == ErrorCode.Unreachable)) cut = true
                else visits.now = visits.now.answered(ask, number)
                if (end is Outcome.Failed && end.message == NOT_BACK) visits.failed = ask
                if (end is Outcome.Ok && back.astray) {
                    visits.now = visits.now.strayed(end.value.codeSession, back.front)
                    visits.arrive()
                }
                if (back.placeFirst) store.setNotice(Notice(Tone.Info, PLACE_FIRST))
                if (end is Outcome.Ok && back.carried) store.setNotice(Notice(Tone.Info, "Your request waits in the message box on your computer."))
                visits.ended((end as? Outcome.Ok)?.value, shown = store.state.value.snapshot)
            }
        }
    }

    // Bring the part that was asked for here to the front on the computer, and close there what was left here.
    LaunchedEffect(pane, live, closed, visits.now.asks, visits.walking == null, cut, pane == CodePane.Git && gitPage == CodeGitPage.NotKnown) {
        // It is seen when the person has left what is private there, and nothing is made up for then.
        if (closed) visits.now = visits.now.answered()
        if (!live || closed || cut || visits.walking != null) return@LaunchedEffect
        if (pane == CodePane.More) visits.moreIsOpen = true
        else if (visits.moreIsOpen) {
            val (chooser, modes) = inMore.value
            visits.closedAt = System.currentTimeMillis()
            store.perform { closeCodeMore(it, chooser, modes) }
            inMore.value = InMore()
            visits.moreIsOpen = false
        }
        if (pane == CodePane.Review) visits.reviewIsOpen = true
        else if (visits.reviewIsOpen) {
            visits.closedAt = System.currentTimeMillis()
            store.perform { closeCodeReview(it) }
            visits.reviewIsOpen = false
        }
        if (pane == CodePane.Connect) visits.connectIsOpen = true
        else if (visits.connectIsOpen) {
            visits.closedAt = System.currentTimeMillis()
            store.perform { closeCodeConnect(it) }
            visits.connectIsOpen = false
        }
        if (pane == CodePane.Git && gitPage == CodeGitPage.NotKnown) return@LaunchedEffect
        if (visits.now.due(System.currentTimeMillis()) == null) visits.now = visits.now.answered()
        visits.now.asked?.let(::walk)
    }
    // A part that closes on the computer closes here too, and the last file goes back to the files.
    // What somebody opened there instead is not taken away again.
    val there = when (pane) {
        CodePane.More -> code.more != null
        CodePane.Review -> code.review != null
        CodePane.Connect -> code.whereRuns != null
        CodePane.File -> code.viewer?.empty == false
        else -> false
    }
    var wasThere by remember(pane) { mutableStateOf(false) }
    LaunchedEffect(pane, there) {
        if (there) wasThere = true
        else if (wasThere) when {
            pane == CodePane.File -> pane = CodePane.Files
            // It was closed from here a moment ago, which shows only now, and the person has opened it again since.
            visits.closesLate() -> visits.came()
            else -> pane = CodePane.Talk
        }
    }
    val allClosed = code.more == null && code.review == null && code.whereRuns == null
    LaunchedEffect(allClosed) { if (allClosed) visits.closedAt = 0L }
    // What is chosen there leads to another project, and the session that was open is not brought back over it.
    val leaveFor: (CodeOpenProject, (suspend (RemoteClient) -> Outcome<*>)?) -> Unit = { project, way ->
        val before = visits.now.left
        visits.now = visits.now.chose(project, snapshot.codeSession)
        otherGit = null
        pane = CodePane.Talk
        if (way != null) store.launch {
            var refused = false
            store.perform { client -> way(client).also { refused = it is Outcome.Failed && it.code != ErrorCode.OutcomeUnknown } }
            // Then nothing was chosen, and what was open there still is.
            if (refused) visits.now = visits.now.copy(left = before)
        }
    }
    val back: () -> Unit = {
        when (pane) {
            CodePane.File -> go(CodePane.Files)
            // From one merge to the branches first.
            CodePane.Git -> if (gitReview != null && live && !git.waiting) store.launch {
                store.agents.git.run(GitOperation(gitFolder, GitAction.List), ask = store::ask)
            } else go(CodePane.Talk)
            else -> go(CodePane.Talk)
        }
    }
    val openPart: (CodePart) -> Unit = { part ->
        // Tapping the open one again closes it, whichever file is open in it.
        if (part.pane == CodePane.Files && pane == CodePane.File) go(CodePane.Talk)
        else if (part.pane == pane) back()
        else go(part.pane)
    }
    BackHandler(enabled = pane != CodePane.Talk, onBack = back)

    val project = open?.name
    val session = code.sessionHeading?.title
    // The computer's list of sessions can be the one of another project by now, and what waits for a project is of none yet.
    val line = agent.takeUnless { left != null || code.overview != null || code.start != null || project == null || now.waits != null }
    val rename = code.sessionHeading?.rename
    var naming by rememberOwned(snapshot.codeSession) { false }
    // While its box is open there, the computer shows neither the name nor its button.
    val onRename = if (rename != null || code.naming != null) ({ naming = true }) else null
    val canRename = !busy && rename?.disabled != true
    val inProject = hasProject(code)
    val runsOn = code.bar.runsOn
    val onRunsOn = { go(if (pane == CodePane.Connect) CodePane.Talk else CodePane.Connect) }

    // Each part keeps its place, its folds and its words while another one is open; and the same
    // part, not a new one, moves beside the conversation when the window gets wide enough.
    val kept = rememberSaveableStateHolder()
    val talkNow by rememberUpdatedState<@Composable (Dp, Dp, Boolean) -> Unit> { room, end, wide ->
        kept.SaveableStateProvider("talk") {
            ProjectOutputs(
                store, snapshot.codeSession,
                settled = live && code.conversation?.working == null && code.conversation?.waiting == null,
                revision = code.conversation?.entries?.size,
                livePreview = code.conversation?.entries?.asReversed()?.takeWhile { it !is CodeEntry.Request }
                    ?.filterIsInstance<CodeEntry.Note>()?.firstOrNull { live && it.text.startsWith("Visual preview · step ") }?.text,
                externalReload = outputReload, inConversation = true,
            ) { previews ->
                if (closed) ComputerIsClosed(Modifier.padding(top = room, bottom = clearOf(end))) { store.launch { store.pullScreen() } }
                else Talk(
                    store, code, live, busy, snapshot.codeSession, snapshot.connection, previews, room, end, top, wide, press,
                    back = CodeReturn(
                        instead = codeInstead(code, now, visits.goingTo(snapshot), visits.failed != null, openSession),
                        sessions = onProjectAgents?.let { show -> { show(open?.folder ?: left?.folder) } },
                        kept = { visits.now = visits.now.copy(left = null) },
                        open = { path, request ->
                            leaveFor(projectAt(path)) { client ->
                                openCodeFolder(client, path).also { if (it is Outcome.Ok) CodeFolderDraft(store.drafts, request).folder = null }
                            }
                        },
                    ) {
                        pane = CodePane.Talk
                        visits.again()
                    },
                    onPart = go,
                )
            }
        }
    }
    val talk = remember { movableContentOf<Dp, Dp, Boolean> { room, end, wide -> talkNow(room, end, wide) } }
    val head = if (pane == CodePane.Git && gitFolder != null) {
        if (gitReview != null) PartHead("Review merge", gitReview.source, back = "Back to branches")
        else PartHead(CodePart.Git.title, board?.projects?.firstOrNull { it.folder == gitFolder }?.name)
    } else partHead(pane, code, project, session ?: line)
    val partNow by rememberUpdatedState<@Composable (Dp, Dp, Boolean) -> Unit> { room, end, titled ->
        val place = PartPlace(room, end, titled, head, snapshot.codeSession, back)
        kept.SaveableStateProvider("$pane of ${currentAgent?.project?.ifBlank { null } ?: code.bar.project}") {
            val again: () -> Unit = { visits.again() }
            if (closed && (pane != CodePane.Git || gitFolder == null)) PartPage(place) { ComputerIsClosed(Modifier.padding(bottom = place.endRoom)) { store.launch { store.pullScreen() } } }
            else if (away) PartPage(place) {
                val failed = visits.failed != null || now.leftBehind(code, openSession)
                CodeWaiting(
                    if (visits.goingTo(snapshot) != null) GOING_BACK else if (failed) NOT_BACK else codeElsewhere(code) + " The conversation comes back there first.",
                    Modifier.padding(bottom = place.endRoom), spinning = busy,
                ) {
                    val label = when (pane) {
                        CodePane.Files -> "Open the files"
                        CodePane.Review -> "Open Review changes"
                        CodePane.More -> "Open More"
                        else -> "Show the conversation"
                    }
                    SButton(if (failed) "Try again" else label, again, pill = true, enabled = !busy)
                }
            } else when (pane) {
                CodePane.Talk -> Unit
                CodePane.Projects -> ProjectsPart(
                    store, place, code.projects, open?.folder, waits = now.waits, busy, press, onShow = again,
                    // The list is still here when the person comes back from them.
                    onSessions = onProjectAgents,
                    onOpened = { leaveFor(it, null) },
                    onStart = {
                        pane = CodePane.Talk
                        visits.now = visits.now.copy(startedFor = null)
                        store.launch { store.perform { showCodeStart(it) } }
                    },
                ) { name, element -> leaveFor(CodeOpenProject(name)) { openCodeProject(it, name, element.target) } }
                CodePane.Files -> FilesPart(store, place, code.files, offersFiles(code, comes), busy, press) { element ->
                    go(CodePane.File)
                    press(element)
                }
                CodePane.File -> FilePart(place, code.viewer, busy, press)
                CodePane.Review -> ReviewPart(store, place, code.review, offersReview(code, comes), busy, press, again)
                CodePane.Git -> if (gitFolder != null && board != null) OwnGitPart(store, place, board, gitFolder, live) { otherGit = it }
                else if (gitPage is CodeGitPage.Choose && board != null) ChooseGitPart(place, board, gitPage.projects) { otherGit = it }
                else if (gitPage == CodeGitPage.NotKnown) PartPage(place) { CodeWaiting("Getting your projects from your computer…", Modifier.padding(bottom = end)) }
                else GitPart(store, place, code.gitMap, code.bar.git != null, busy, press, again)
                CodePane.Terminal -> TerminalPart(place, code.terminal, busy, press)
                CodePane.Live -> RunningPart(place, code.liveOutput, code.bar.seeRunning, code.runsAt, code.bar.run, busy, press)
                CodePane.Connect -> ConnectPart(store, place, code.whereRuns, code.bar.runsOn?.let(::boardName), offersConnect(code, comes), busy, again)
                CodePane.More -> {
                    val group = code.more
                    if (group == null) PartPage(place) {
                        if (!offersMore(code, comes)) NothingHere("No settings to show right now", "Open a project on your computer to choose how its sessions work here.")
                        else CodeWaiting("Opening this project’s settings…", Modifier.padding(bottom = end), spinning = busy) {
                            SButton("Open More", again, pill = true, enabled = !busy)
                        }
                    }
                    // It says the session's name itself, and that is what renames it.
                    else CodeMoreSheet(
                        store, PartPlace(room, end, titled = false, head, snapshot.codeSession, back), remember(snapshot) { codeMore(snapshot, group) },
                        remember(snapshot) { codeModelChoices(snapshot.elements) }, code.composer,
                        session = snapshot.codeSession, fallbackName = agentTitle ?: code.bar.project,
                        busy = busy, press = press, inside = inMore, runsOn = runsOn, onRunsOn = onRunsOn, onClose = if (titled) back else null,
                    )
                }
            }
        }
    }
    val part = remember { movableContentOf<Dp, Dp, Boolean> { room, end, titled -> partNow(room, end, titled) } }
    val update: suspend () -> Unit = {
        store.pullScreen()
        outputReload += 1
    }

    BoxWithConstraints(Modifier.fillMaxSize().imePadding().runsOn(over?.runsOn ?: 0.dp)) {
        val wide = over == null && maxWidth >= CODE_SPLIT_WIDTH
        val bottomRoom = if (over == null) 0.dp else over.runsOn + with(LocalDensity.current) { over.barRoom().toDp() }
        // In a low window the row leaves, except where nothing else carries the bird or the way back.
        // Typing has the whole height: the row is back when the keyboard closes.
        val row = maxHeight - bottomRoom - inset >= Layout.control * 4.5f || (!WindowInsets.isImeVisible && (over != null || pane != CodePane.Talk))
        if (everything) ProjectSheet(
            wide, project, session ?: line, onRename = onRename, canRename = canRename,
            runsOn = runsOn, onPart = { go(it.pane) }, onRunsOn = onRunsOn, onClose = { everything = false },
        )
        if (naming) RenameDialog(
            session ?: agentTitle.orEmpty(), open = code.naming != null, busy,
            onSave = { name ->
                naming = false
                store.launch { store.perform { renameCodeSession(it, snapshot.codeSession, name) } }
            },
        ) {
            naming = false
            code.naming?.cancel?.let(press)
        }
        if (wide) Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
            CodeStatus(code, busy, press)
            PullToUpdate(update, Modifier.weight(1f).fillMaxWidth()) {
                CodeWide(
                    switcher = if (row && inProject) ({ PartSwitcher(pane, openPart) }) else null,
                    head = if (!row) null else ({
                        TopOfTalk(
                            project, session, line, rename = onRename, canRename = canRename,
                            runsOn = runsOn, onRunsOn = onRunsOn, onProjects = { go(CodePane.Projects) },
                        )
                    }),
                    part = if (pane == CodePane.Talk) null else ({ UnderGlass { part(0.dp, 0.dp, true) } }),
                ) { talk(0.dp, 0.dp, true) }
            }
        } else {
            val canvas = LocalPalette.current.canvas
            PullToUpdate(
                update,
                Modifier.fillMaxSize().drawWithContent {
                    drawContent()
                    if (over?.dimmed == true) drawRect(canvas.copy(alpha = 0.5f))
                },
                topRoom,
            ) { if (pane == CodePane.Talk) talk(topRoom, bottomRoom, false) else UnderGlass(top, bottomRoom) { part(topRoom, bottomRoom, false) } }
            CodeTop(
                over, top,
                // What the person may need now does not go away while they read.
                stay = rememberAssisted() || !live || pane != CodePane.Talk || code.busy != null || code.problem != null || code.conversation?.waiting != null || code.conversation == null,
                buttons = row, onRoom = { rowRoom = it },
                row = {
                    if (pane == CodePane.Talk) ProjectPill(project, session, line, { go(CodePane.Projects) }, Modifier.weight(1f))
                    else PartPill(head, back, Modifier.weight(1f))
                    if (inProject) EverythingButton { everything = true }
                },
            ) { CodeStatus(code, busy, press) }
        }
    }
}

/** The page is [by] taller than its place: it goes on behind the system's own bar. */
private fun Modifier.runsOn(by: Dp) = layout { page, bounds ->
    val tall = bounds.maxHeight + by.roundToPx()
    val it = page.measure(bounds.copy(minHeight = tall, maxHeight = tall))
    layout(it.width, bounds.maxHeight) { it.place(0, 0) }
}

/** What the open part is called, and what it is about right now. */
private fun partHead(pane: CodePane, code: CodeScreen, project: String?, session: String?) = when (pane) {
    CodePane.Talk -> PartHead("")
    CodePane.Projects -> PartHead("Projects", project?.let { "Open now: $it" })
    CodePane.Files -> PartHead(CodePart.Files.title, project)
    CodePane.File -> fileHead(code.viewer)
    // How far a review is stands in full on its page, where a pill would cut it.
    CodePane.Review -> PartHead(CodePart.Review.title)
    CodePane.Git -> PartHead(if (code.gitMap?.reviewMode == true) "Review Git changes" else CodePart.Git.title, "Branches and history")
    CodePane.Terminal -> PartHead(CodePart.Terminal.title, "Read-only output")
    CodePane.Live -> PartHead(CodePart.Running.title, project)
    CodePane.More -> PartHead(CodePart.More.title, session)
    CodePane.Connect -> PartHead(WHERE_IT_RUNS, project)
}
