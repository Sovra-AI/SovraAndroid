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

import ai.sovra.remote.data.RemoteStore
import ai.sovra.remote.protocol.CodeEntry
import ai.sovra.remote.protocol.CodeGitPage
import ai.sovra.remote.protocol.CodeScreen
import ai.sovra.remote.protocol.GitAction
import ai.sovra.remote.protocol.GitOperation
import ai.sovra.remote.protocol.InspectResult
import ai.sovra.remote.protocol.UiElement
import ai.sovra.remote.protocol.closeCodeMore
import ai.sovra.remote.protocol.codeGitPage
import ai.sovra.remote.protocol.codeModelChoices
import ai.sovra.remote.protocol.codeMore
import ai.sovra.remote.protocol.codeScreen
import ai.sovra.remote.protocol.elsewhere
import ai.sovra.remote.protocol.folderOf
import ai.sovra.remote.protocol.hasProject
import ai.sovra.remote.protocol.offersFiles
import ai.sovra.remote.protocol.offersMore
import ai.sovra.remote.protocol.offersReview
import ai.sovra.remote.protocol.openCodeGitMap
import ai.sovra.remote.protocol.openCodeMore
import ai.sovra.remote.protocol.openCodePage
import ai.sovra.remote.protocol.openCodeProject
import ai.sovra.remote.protocol.openCodeReview
import ai.sovra.remote.protocol.pressInCode
import ai.sovra.remote.protocol.ref
import ai.sovra.remote.protocol.showCodeConversation
import ai.sovra.remote.protocol.showCodeFiles
import ai.sovra.remote.protocol.showCodeProjects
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

enum class CodePane { Talk, Projects, Files, File, Review, Git, Terminal, Live, More }

/** How far one way counts as reading on, as in Chat. */
private val READING_ON = 12.dp

/** The row on top, until it has been measured. */
private val ROW_ROOM = Space.small + Layout.control + 12.dp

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
    onProjectAgents: ((String) -> Unit)? = null,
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
    val busy = !live || state.working
    val press: (UiElement) -> Unit = { element -> store.launch { store.perform { pressInCode(it, element.ref()) } } }
    val density = LocalDensity.current
    val top = remember(snapshot.codeSession) { ChatTopState(with(density) { READING_ON.toPx() }) }
    val inset = over?.inset ?: 0.dp
    var rowRoom by remember { mutableStateOf(inset + ROW_ROOM) }
    val topRoom = maxOf(inset, rowRoom)

    // The Code tab always shows Code: open it on the computer when another page is showing.
    var opened by remember { mutableStateOf(false) }
    var outputReload by remember { mutableIntStateOf(0) }
    LaunchedEffect(code == null, live, state.working) {
        if (code != null) {
            opened = false
            return@LaunchedEffect
        }
        if (!live || state.working || opened) return@LaunchedEffect
        opened = true
        store.perform { openCodePage(it) }
    }
    if (code == null) return Box(Modifier.fillMaxSize()) {
        PullToUpdate({ store.pullScreen() }, Modifier.fillMaxSize(), topRoom) {
            CodeWaiting(
                if (opened && !state.working) "Code did not open on your computer. Make sure Sovra’s main window is open there." else "Opening Code on your computer…",
                Modifier.padding(top = topRoom, bottom = with(LocalDensity.current) { (over?.barRoom?.invoke() ?: 0).toDp() }), spinning = !opened || state.working,
            )
        }
        if (over != null) CodeTop(over, top, stay = true, buttons = true, onRoom = { rowRoom = it }, row = {}) {}
    }

    val openSession = snapshot.codeSession
    val git by store.agents.git.state.collectAsState()
    var otherGit by rememberSaveable(openSession) { mutableStateOf<String?>(null) }
    val gitPage = codeGitPage(board, tooOld = agents.agentsTooOld || (board == null && agents.problem != null), openSession, code.bar.project)
    val gitFolder = (gitPage as? CodeGitPage.Own)?.let { own -> otherGit?.takeIf { other -> board?.projects?.any { it.folder == other } == true } ?: own.folder }
    val gitReview = gitFolder?.let(git::mergeUnderReview)

    // More was opened here and is still to be closed there, with what is open in it.
    var moreIsOpen by rememberSaveable { mutableStateOf(false) }
    val inMore = remember { mutableStateOf(InMore()) }

    // Bring the part the phone shows to the front on the computer, once per change of part. What
    // the computer does not offer is not asked for, and its page says so.
    LaunchedEffect(pane, live, pane == CodePane.Git && gitPage == CodeGitPage.Mirror) {
        if (!live) return@LaunchedEffect
        if (pane == CodePane.More) moreIsOpen = true
        else if (moreIsOpen) {
            moreIsOpen = false
            val (chooser, modes) = inMore.value
            inMore.value = InMore()
            store.perform { closeCodeMore(it, chooser, modes) }
        }
        when (pane) {
            CodePane.Talk -> if (code.conversation == null && code.start == null) store.perform { showCodeConversation(it) }
            CodePane.Projects -> if (code.projects == null) store.perform { showCodeProjects(it) }
            CodePane.Files -> if (code.files == null && offersFiles(code, openSession)) store.perform { showCodeFiles(it) }
            CodePane.File -> Unit
            CodePane.Review -> if (code.review == null && offersReview(code, openSession)) store.perform { openCodeReview(it) }
            CodePane.Git -> if (gitPage == CodeGitPage.Mirror && code.gitMap == null && code.bar.git != null) store.perform { openCodeGitMap(it) }
            // Another page there has neither of them. Nothing is pressed when the session is in front already.
            CodePane.Terminal -> if (code.terminal == null && code.elsewhere) store.perform { showCodeConversation(it) }
            CodePane.Live -> if (code.liveOutput == null && code.elsewhere) store.perform { showCodeConversation(it) }
            CodePane.More -> if (code.more == null && offersMore(code, openSession)) store.perform { openCodeMore(it) }
        }
    }
    val back: () -> Unit = {
        when (pane) {
            CodePane.File -> pane = CodePane.Files
            // From one merge to the branches first.
            CodePane.Git -> if (gitReview != null && gitFolder != null && live && !git.waiting) store.launch {
                store.agents.git.run(GitOperation(gitFolder, GitAction.List), ask = store::ask)
            } else pane = CodePane.Talk
            CodePane.Review -> {
                code.review?.close?.let(press)
                pane = CodePane.Talk
            }
            else -> pane = CodePane.Talk
        }
    }
    val openPart: (CodePart) -> Unit = { part ->
        // Tapping the open one again closes it, whichever file is open in it.
        if (part.pane == CodePane.Files && pane == CodePane.File) pane = CodePane.Talk
        else if (part.pane == pane) back()
        else pane = part.pane
    }
    BackHandler(enabled = pane != CodePane.Talk, onBack = back)

    val project = currentAgent?.project?.ifBlank { null } ?: code.bar.project
    val session = code.sessionHeading?.title
    val rename = code.sessionHeading?.rename
    val onRename: () -> Unit = {
        rename?.let(press)
        pane = CodePane.More
    }
    val inProject = hasProject(code, openSession)
    val runsOn = code.bar.runsOn
    val canMove = !busy && runsOn?.element?.disabled != true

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
            ) { previews -> Talk(store, code, live, busy, snapshot.codeSession, previews, room, end, top, wide, press) { pane = it } }
        }
    }
    val talk = remember { movableContentOf<Dp, Dp, Boolean> { room, end, wide -> talkNow(room, end, wide) } }
    val head = if (pane == CodePane.Git && gitFolder != null) {
        if (gitReview != null) PartHead("Review merge", gitReview.source, back = "Back to branches")
        else PartHead(CodePart.Git.title, board?.projects?.firstOrNull { it.folder == gitFolder }?.name)
    } else partHead(pane, code, project, session ?: agent)
    val partNow by rememberUpdatedState<@Composable (Dp, Dp, Boolean) -> Unit> { room, end, titled ->
        val place = PartPlace(room, end, titled, head, back)
        kept.SaveableStateProvider("$pane of $project") {
            when (pane) {
                CodePane.Talk -> Unit
                CodePane.Projects -> ProjectsPart(
                    store, place, code.projects, currentAgent?.let { board.folderOf(it) }, code.start, busy, press, onProjectAgents,
                ) { title ->
                    pane = CodePane.Talk
                    store.launch { store.perform { openCodeProject(it, title) } }
                }
                CodePane.Files -> FilesPart(store, place, code.files, offersFiles(code, openSession), busy, press) { element ->
                    pane = CodePane.File
                    press(element)
                }
                CodePane.File -> {
                    var read by remember { mutableStateOf(false) }
                    // Its last tab can be closed on the computer as well.
                    val nothing = code.viewer?.empty != false
                    LaunchedEffect(nothing) { if (!nothing) read = true else if (read) pane = CodePane.Files }
                    FilePart(place, code.viewer, busy, press)
                }
                CodePane.Review -> ReviewPart(store, place, code.review, offersReview(code, openSession), busy, press) {
                    store.launch { store.perform { openCodeReview(it) } }
                }
                CodePane.Git -> if (gitFolder != null && board != null) OwnGitPart(store, place, board, gitFolder, live) { otherGit = it }
                else if (gitPage == CodeGitPage.NotKnown) PartPage(place) { CodeWaiting("Getting your projects from your computer…", Modifier.padding(bottom = end)) }
                else GitPart(store, place, code.gitMap, code.bar.git != null, busy, press) {
                    store.launch { store.perform { openCodeGitMap(it) } }
                }
                CodePane.Terminal -> TerminalPart(place, code.terminal, busy, press)
                CodePane.Live -> RunningPart(place, code.liveOutput, code.bar.seeRunning, busy, press)
                CodePane.More -> {
                    val group = code.more
                    var shown by remember { mutableStateOf(false) }
                    LaunchedEffect(group == null) {
                        if (group != null) shown = true else if (shown) pane = CodePane.Talk
                    }
                    if (group == null) PartPage(place) {
                        if (!offersMore(code, openSession)) NothingHere("No settings to show right now", "Open a project on your computer to choose how its sessions work here.")
                        else CodeWaiting("Opening this project’s settings…", Modifier.padding(bottom = end), spinning = busy) {
                            SButton("Open More", { store.launch { store.perform { openCodeMore(it) } } }, pill = true, enabled = !busy)
                        }
                    }
                    // It says the session's name itself, and that is what renames it.
                    else CodeMoreSheet(
                        store, PartPlace(room, end, titled = false, head, back), remember(snapshot) { codeMore(snapshot, group) },
                        remember(snapshot) { codeModelChoices(snapshot.elements) }, code.composer,
                        session = snapshot.codeSession, fallbackName = agentTitle ?: code.bar.project,
                        busy = busy, press = press, inside = inMore, onClose = if (titled) back else null,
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
            wide, project, session ?: agent, onRename = if (rename != null) onRename else null, canRename = !busy && rename?.disabled != true,
            runsOn = runsOn, canMove = canMove, onPart = { pane = it.pane }, onRunsOn = { runsOn?.let { press(it.element) } }, onClose = { everything = false },
        )
        if (wide) Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
            CodeStatus(code, busy, press)
            PullToUpdate(update, Modifier.weight(1f).fillMaxWidth()) {
                val split = pane != CodePane.Talk
                CodePanes(
                    Modifier.fillMaxSize(), hasDetail = split, split = split, detailLeading = true,
                    conversation = {
                        Column(Modifier.fillMaxSize()) {
                            if (row) TopOfTalk(
                                project, session, agent, rename = if (rename != null) onRename else null, canRename = !busy && rename?.disabled != true,
                                runsOn = runsOn, canMove = canMove, onRunsOn = { runsOn?.let { press(it.element) } },
                                onProjects = { pane = CodePane.Projects }, onPart = if (split || !inProject) null else openPart,
                            )
                            Box(Modifier.weight(1f).fillMaxWidth()) { talk(0.dp, 0.dp, true) }
                        }
                    },
                ) {
                    if (split) Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.medium)) {
                        if (row && inProject) PartSwitcher(pane, openPart, Modifier.fillMaxWidth())
                        Box(Modifier.weight(1f).fillMaxWidth()) { UnderGlass { part(0.dp, 0.dp, true) } }
                    }
                }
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
                    if (pane == CodePane.Talk) ProjectPill(project, session, agent, { pane = CodePane.Projects }, Modifier.weight(1f))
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
}
